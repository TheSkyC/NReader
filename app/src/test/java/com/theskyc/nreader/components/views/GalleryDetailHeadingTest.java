package com.theskyc.nreader.components.views;

import android.app.Application;
import android.content.ClipboardManager;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "en-rUS")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GalleryDetailHeadingTest {
    public static class Host extends AppCompatActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_Material3);
            super.onCreate(state);
        }
    }

    @Test public void expandedTitleFlowsBelowCoverAndMetadataInEitherLayoutDirection() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
                View header = host.getLayoutInflater().inflate(R.layout.gallery_detail_header, null);
                header.setLayoutDirection(direction);
                host.setContentView(header);
                View cover = header.findViewById(R.id.gallery_cover);
                View flag = header.findViewById(R.id.gallery_shell_language);
                TextView id = header.findViewById(R.id.id_num);
                GalleryTitleView title = header.findViewById(R.id.gallery_title);
                View readActions = (View) header.findViewById(R.id.gallery_read).getParent();
                flag.setVisibility(View.VISIBLE);
                id.setText("ID 123456");
                AtomicInteger idClicks = new AtomicInteger();
                id.setOnClickListener(view -> idClicks.incrementAndGet());
                float titleSize = title.getTextSize();
                float idSize = id.getTextSize();
                boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
                for (float scale : new float[]{1f, 2f}) {
                    title.setTextSize(TypedValue.COMPLEX_UNIT_PX, titleSize * scale);
                    id.setTextSize(TypedValue.COMPLEX_UNIT_PX, idSize * scale);
                    title.bindTitle("Short");
                    measureHeader(header);
                    assertFalse(title.isClickable());
                    int collapsedReadTop = readActions.getTop();

                    String fullTitle = (scale == 1f ? "A long gallery title with several words "
                        : "A long multilingual gallery title 漫画标题 ").repeat(12).trim();
                    title.bindTitle(fullTitle);
                    measureHeader(header);
                    assertEquals(collapsedReadTop, readActions.getTop());
                    assertTrue(id.getTop() >= cover.getBottom());
                    assertTrue(id.getLeft() >= cover.getLeft() && id.getRight() <= cover.getRight());
                    if (scale == 1f) {
                        assertTrue(id.getBottom() > flag.getTop() && flag.getBottom() > id.getTop());
                    } else {
                        assertTrue(id.getTop() >= flag.getBottom());
                    }
                    assertEquals(0, title.getTop());
                    assertTrue(title.getBottom() <= Math.max(cover.getBottom(), id.getBottom()));
                    Layout collapsed = title.getLayout();
                    int collapsedLastLine = collapsed.getLineCount() - 1;
                    assertTrue(collapsed.getHeight() <= title.getHeight());
                    assertTrue(collapsed.getEllipsisCount(collapsedLastLine) > 0);
                    if (scale == 1f) assertTrue(collapsed.getLineCount() >= 4);
                    assertTrue(title.performClick());

                    measureHeader(header);
                    Layout expanded = title.getLayout();
                    int expandedLastLine = expanded.getLineCount() - 1;
                    assertEquals(expanded.getHeight(), title.getHeight());
                    for (int line = 0; line < collapsedLastLine; line++) {
                        assertEquals(collapsed.getLineEnd(line), expanded.getLineEnd(line));
                    }
                    assertEquals(0, expanded.getEllipsisCount(expandedLastLine));
                    assertEquals(fullTitle.length(), expanded.getLineEnd(expandedLastLine));
                    assertTrue(readActions.getTop() > collapsedReadTop);
                    int coverEdge = rtl ? cover.getLeft() : cover.getRight();
                    boolean usedWidthBelowCover = false;
                    for (int line = 0; line < expanded.getLineCount(); line++) {
                        int lineStart = expanded.getLineStart(line);
                        // Stay inside this line so the path only covers the selected glyphs.
                        int lineEnd = Math.min(expanded.getLineVisibleEnd(line), expanded.getLineEnd(line) - 1);
                        if (lineEnd <= lineStart) continue;
                        Path selection = new Path();
                        expanded.getSelectionPath(lineStart, lineEnd, selection);
                        RectF bounds = new RectF();
                        selection.computeBounds(bounds, true);
                        float start = title.getLeft() + bounds.left;
                        float end = title.getLeft() + bounds.right;
                        if (expanded.getLineTop(line) < id.getBottom()) {
                            assertTrue("Line " + line + " spans " + start + "–" + end
                                    + " at " + scale + "x with cover edge " + coverEdge + ", RTL=" + rtl,
                                rtl ? end <= coverEdge : start >= coverEdge);
                        } else if (rtl ? end > coverEdge : start < coverEdge) {
                            usedWidthBelowCover = true;
                        }
                    }
                    assertTrue(usedWidthBelowCover);
                    int previousClicks = idClicks.get();
                    tapId(id);
                    assertEquals(previousClicks + 1, idClicks.get());
                    assertTrue(title.isExpanded());

                    assertTrue(title.performAccessibilityAction(AccessibilityNodeInfo.ACTION_COLLAPSE, null));
                    measureHeader(header);
                    assertEquals(collapsedReadTop, readActions.getTop());
                    assertEquals("Collapse at " + scale + "x, RTL=" + rtl + ", maxLines=" + title.getMaxLines()
                            + ", layout=" + title.getLayout().getClass().getSimpleName(),
                        collapsedLastLine, title.getLayout().getLineCount() - 1);
                }
                assertTrue(title.performClick());
                title.bindTitle("Short");
                measureHeader(header);
                assertFalse(title.isClickable());
            }
        }
    }

    @Test public void longPressExpandsAndSelectsThePressedWordThenCopiesAcrossCover() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            View header = host.getLayoutInflater().inflate(R.layout.gallery_detail_header, null);
            host.setContentView(header);
            GalleryTitleView title = header.findViewById(R.id.gallery_title);
            View cover = header.findViewById(R.id.gallery_cover);
            String fullTitle = ("A gallery title with enough words to wrap\n"
                + "Another gallery paragraph with many words on multiple lines ").repeat(5).trim();
            title.bindTitle(fullTitle);
            measureHeader(header);
            int word = fullTitle.indexOf("gallery");
            long downTime = pressTitle(title, word + 1);
            assertTrue(title.isExpanded());
            measureHeader(header);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(word, title.getSelectionStart());
            assertEquals(word + "gallery".length(), title.getSelectionEnd());

            Layout layout = title.getLayout();
            int belowCover = layout.getLineForVertical(cover.getBottom()) + 2;
            int end = layout.getLineStart(belowCover) + 4;
            float x = title.getLeft() + layout.getPrimaryHorizontal(end);
            float y = title.getTop() + (layout.getLineTop(belowCover) + layout.getLineBottom(belowCover)) / 2f;
            dispatchTitleTouch(title, downTime, MotionEvent.ACTION_MOVE, x, y);
            assertEquals(word, title.getSelectionStart());
            assertEquals(end, title.getSelectionEnd());
            dispatchTitleTouch(title, downTime, MotionEvent.ACTION_UP, x, y);
            assertTrue(title.onTextContextMenuItem(android.R.id.copy));
            ClipboardManager clipboard = host.getSystemService(ClipboardManager.class);
            assertEquals(fullTitle.substring(word, end),
                clipboard.getPrimaryClip().getItemAt(0).getText().toString());
            assertTrue(title.isExpanded());
            assertTrue(title.performClick());
            measureHeader(header);
            assertFalse(title.isExpanded());
        }
    }

    @Test public void shortTitleSupportsNativeSelectionWithoutExpanding() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            Host host = controller.get();
            View header = host.getLayoutInflater().inflate(R.layout.gallery_detail_header, null);
            host.setContentView(header);
            GalleryTitleView title = header.findViewById(R.id.gallery_title);
            title.bindTitle("Short title");
            measureHeader(header);
            long downTime = pressTitle(title, 1);
            dispatchTitleTouch(title, downTime, MotionEvent.ACTION_UP, title.getLeft() + 10, title.getTop() + 10);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(title.isExpanded());
            assertEquals(0, title.getSelectionStart());
            assertEquals("Short".length(), title.getSelectionEnd());
        }
    }

    private static long pressTitle(GalleryTitleView title, int offset) {
        Layout layout = title.getLayout();
        int line = layout.getLineForOffset(offset);
        float x = (layout.getPrimaryHorizontal(offset) + layout.getPrimaryHorizontal(offset + 1)) / 2;
        float y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f;
        long now = SystemClock.uptimeMillis();
        dispatchTitleTouch(title, now, MotionEvent.ACTION_DOWN, title.getLeft() + x, title.getTop() + y);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ViewConfiguration.getLongPressTimeout() + 50L,
            TimeUnit.MILLISECONDS);
        return now;
    }

    private static void dispatchTitleTouch(GalleryTitleView title, long downTime, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0);
        ((View) title.getParent()).dispatchTouchEvent(event);
        event.recycle();
    }

    private static void measureHeader(View header) {
        int width = Math.round(320 * header.getResources().getDisplayMetrics().density);
        header.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        header.layout(0, 0, header.getMeasuredWidth(), header.getMeasuredHeight());
    }

    private static void tapId(View id) {
        View heading = (View) id.getParent();
        float x = (id.getLeft() + id.getRight()) / 2f;
        float y = (id.getTop() + id.getBottom()) / 2f;
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(0, 10, action, x, y, 0);
            heading.dispatchTouchEvent(event);
            event.recycle();
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
