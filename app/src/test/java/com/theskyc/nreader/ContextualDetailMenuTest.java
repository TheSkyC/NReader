package com.theskyc.nreader;

import android.app.Application;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.os.Looper;
import android.util.JsonReader;
import android.util.TypedValue;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.adapters.CommentAdapter;
import com.theskyc.nreader.api.comments.Comment;
import com.theskyc.nreader.components.views.GalleryTitleMenu;
import com.theskyc.nreader.components.views.GalleryTitleView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ContextualDetailMenuTest {
    public static class Host extends AppCompatActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_Material3);
            super.onCreate(state);
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test public void detailHeaderFitsLongTitlesBesideTheCoverAndExpandsInPlaceOnTap() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            View header = host.getLayoutInflater().inflate(R.layout.gallery_detail_header, null);
            host.setContentView(header);
            View cover = header.findViewById(R.id.gallery_cover);
            View readActions = (View) header.findViewById(R.id.gallery_read).getParent();
            GalleryTitleView title = header.findViewById(R.id.gallery_title);
            TextView id = header.findViewById(R.id.id_num);
            View titleColumn = (View) title.getParent();
            View metadata = (View) id.getParent();
            id.setText("ID 123456");
            title.bindTitle("Short title");
            measureHeader(header);
            int readTop = readActions.getTop();
            assertFalse(title.isClickable());

            float titleSize = title.getTextSize();
            float idSize = id.getTextSize();
            for (float fontScale : new float[]{1f, 2f}) {
                String fullTitle = (fontScale == 1f ? "A long gallery title with several words "
                    : "A long multilingual gallery title 漫画标题 ").repeat(9).trim();
                title.setTextSize(TypedValue.COMPLEX_UNIT_PX, titleSize * fontScale);
                id.setTextSize(TypedValue.COMPLEX_UNIT_PX, idSize * fontScale);
                title.bindTitle(fullTitle);
                measureHeader(header);

                assertEquals(cover.getBottom(), titleColumn.getBottom());
                assertEquals(titleColumn.getHeight(), metadata.getBottom());
                assertEquals(readTop, readActions.getTop());
                int lastLine = title.getLayout().getLineCount() - 1;
                assertTrue("Title should be ellipsized at font scale " + fontScale,
                    title.getLayout().getEllipsisCount(lastLine) > 0);
                if (fontScale == 1f) {
                    assertTrue("Expected at least four title lines, got " + (lastLine + 1)
                        + " in " + title.getHeight() + " px, line height " + title.getLineHeight(), lastLine >= 3);
                }
                assertTrue("Truncated title should be clickable at font scale " + fontScale, title.isClickable());
                assertTrue("At font scale " + fontScale + " the title uses " + title.getLayout().getHeight()
                    + " px in " + title.getHeight() + " px with " + title.getLayout().getLineCount()
                    + "/" + title.getMaxLines() + " lines and line height " + title.getLineHeight(),
                    title.getLayout().getHeight() <= title.getHeight());

                assertTrue(title.performClick());
                measureHeader(header);
                int expandedLastLine = title.getLayout().getLineCount() - 1;
                assertTrue(expandedLastLine > lastLine);
                assertEquals(0, title.getLayout().getEllipsisCount(expandedLastLine));
                assertEquals(fullTitle.length(), title.getLayout().getLineEnd(expandedLastLine));
                assertTrue(title.getLayout().getHeight() <= title.getHeight());
                assertTrue(title.isClickable());
                assertTrue(readActions.getTop() > readTop);

                assertTrue(title.performAccessibilityAction(AccessibilityNodeInfo.ACTION_COLLAPSE, null));
                measureHeader(header);
                assertEquals(readTop, readActions.getTop());
                assertEquals(cover.getBottom(), titleColumn.getBottom());
                assertEquals(lastLine, title.getLayout().getLineCount() - 1);
            }

            assertTrue(title.performClick());
            title.bindTitle("Short title");
            measureHeader(header);
            assertFalse(title.isClickable());
            assertEquals(readTop, readActions.getTop());
        }
    }

    private static void measureHeader(View header) {
        int width = Math.round(320 * header.getResources().getDisplayMetrics().density);
        header.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        header.layout(0, 0, header.getMeasuredWidth(), header.getMeasuredHeight());
    }

    @Test public void titleMenuCopiesTitleGalleryIdAndSharesOnlyWhenAvailable() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            View anchor = attach(host);
            AtomicInteger shares = new AtomicInteger();

            GalleryTitleMenu.show(anchor, "Sample title", 42, shares::incrementAndGet);
            List<MaterialButton> actions = ContextMenuTestSupport.actions(anchor);
            assertEquals(3, actions.size());
            assertEquals(host.getString(R.string.context_copy_title), actions.get(0).getText().toString());
            assertEquals(host.getString(R.string.context_copy_gallery_id), actions.get(1).getText().toString());
            assertEquals(host.getString(R.string.context_share_link), actions.get(2).getText().toString());
            actions.get(0).performClick();
            assertEquals("Sample title", clipboard(host));

            GalleryTitleMenu.show(anchor, "Sample title", 42, shares::incrementAndGet);
            ContextMenuTestSupport.actions(anchor).get(1).performClick();
            assertEquals("42", clipboard(host));

            GalleryTitleMenu.show(anchor, "Sample title", 42, shares::incrementAndGet);
            ContextMenuTestSupport.actions(anchor).get(2).performClick();
            assertEquals(1, shares.get());
        }
    }

    @Test public void localTitleMenuOmitsLinkActions() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            View anchor = attach(host);
            GalleryTitleMenu.show(anchor, "Local title", -1, null);
            assertEquals(1, ContextMenuTestSupport.actions(anchor).size());
        }
    }

    @Test public void commentMenuCopiesAndDeletesOnlyForItsOwner() throws Exception {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            List<Comment> comments = new ArrayList<>();
            comments.add(comment(7, "Full comment body"));
            CommentAdapter adapter = new CommentAdapter(host, comments);
            AtomicInteger deleted = new AtomicInteger();
            adapter.setCommentActions(() -> 7, comment -> deleted.incrementAndGet());
            View row = bindRow(host, adapter, 1);

            assertTrue(row.performLongClick());
            List<MaterialButton> actions = ContextMenuTestSupport.actions(row);
            assertEquals(2, actions.size());
            assertEquals(host.getString(R.string.context_copy_comment), actions.get(0).getText().toString());
            assertEquals(host.getString(R.string.context_delete_comment), actions.get(1).getText().toString());
            actions.get(0).performClick();
            assertEquals("Full comment body", clipboard(host));

            assertTrue(row.performLongClick());
            ContextMenuTestSupport.actions(row).get(1).performClick();
            assertEquals(1, deleted.get());
        }
    }

    @Test public void foreignCommentKeepsCopyWithoutDelete() throws Exception {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            List<Comment> comments = new ArrayList<>();
            comments.add(comment(8, "Someone else"));
            CommentAdapter adapter = new CommentAdapter(host, comments);
            AtomicInteger deleted = new AtomicInteger();
            adapter.setCommentActions(() -> 7, comment -> deleted.incrementAndGet());
            View row = bindRow(host, adapter, 1);

            assertTrue(row.performLongClick());
            List<MaterialButton> actions = ContextMenuTestSupport.actions(row);
            assertEquals(1, actions.size());
            assertEquals(host.getString(R.string.context_copy_comment), actions.get(0).getText().toString());
        }
    }

    @Test public void readOnlyCommentWithoutOwnerActionIsNotDeletable() throws Exception {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            List<Comment> comments = new ArrayList<>();
            comments.add(comment(7, "Read only body"));
            CommentAdapter adapter = new CommentAdapter(host, comments, true);
            View row = bindRow(host, adapter, 1);

            assertTrue(row.performLongClick());
            assertEquals(1, ContextMenuTestSupport.actions(row).size());
        }
    }

    private static View attach(Host host) {
        FrameLayout root = new FrameLayout(host);
        View anchor = new View(host);
        root.addView(anchor, new FrameLayout.LayoutParams(300, 60));
        host.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 500, 800);
        return anchor;
    }

    private static View bindRow(Host host, CommentAdapter adapter, int rows) {
        RecyclerView list = new RecyclerView(host);
        list.setLayoutManager(new LinearLayoutManager(host));
        list.setAdapter(adapter);
        host.setContentView(list);
        list.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 500, 2000);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(rows, list.getChildCount());
        View row = list.getChildAt(0).findViewById(R.id.master_layout);
        assertNotNull(row);
        return row;
    }

    private static Comment comment(int posterId, String body) throws Exception {
        String json = "{\"id\":11,\"post_date\":1700000000,\"body\":" + quote(body)
            + ",\"poster\":{\"id\":" + posterId + ",\"username\":\"reader\"}}";
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            return new Comment(reader);
        }
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String clipboard(Host host) {
        ClipboardManager manager = (ClipboardManager) host.getSystemService(ClipboardManager.class);
        assertNotNull(manager);
        assertNotNull(manager.getPrimaryClip());
        return manager.getPrimaryClip().getItemAt(0).getText().toString();
    }
}
