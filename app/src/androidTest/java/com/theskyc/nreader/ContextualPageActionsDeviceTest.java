package com.theskyc.nreader;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.bumptech.glide.Priority;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.reader.ReaderPageLoadState;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.components.views.ZoomFragment;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.DebugImageMask;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

/** Runs only in the isolated benchmark package, using generated local images. */
@RunWith(AndroidJUnit4.class)
public class ContextualPageActionsDeviceTest {
    private static final int GALLERY_ID = 987654321;
    private Instrumentation instrumentation;
    private Context context;
    private ZoomActivity activity;
    private File folder;
    private File exports;
    private File previousExportFolder;
    private boolean previousMask;
    private Boolean previousTapZonePreviewSeen;

    @Before public void setUp() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        new DatabaseHelper(context).getWritableDatabase();
        SharedPreferences preferences = context.getSharedPreferences("Settings", 0);
        if (preferences.contains(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY)) {
            previousTapZonePreviewSeen = preferences.getBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, false);
        }
        preferences.edit().putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true).commit();
        Global.initFromShared(context);
        previousMask = DebugImageMask.isEnabled(context);
        DebugImageMask.setEnabled(context, false);
        previousExportFolder = Global.SCREENFOLDER;
        folder = Files.createTempDirectory(context.getCacheDir().toPath(), "contextual-pages-").toFile();
        exports = Files.createTempDirectory(context.getCacheDir().toPath(), "contextual-exports-").toFile();
        Files.write(new File(folder, "." + GALLERY_ID).toPath(), new byte[0]);
        for (int page = 1; page <= 3; page++) {
            Bitmap image = Bitmap.createBitmap(300, 420, Bitmap.Config.ARGB_8888);
            image.eraseColor(page == 1 ? 0xff3f6b91 : page == 2 ? 0xff6a8a49 : 0xffbd6e43);
            try (FileOutputStream stream = new FileOutputStream(new File(folder, page + ".png"))) {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, stream));
            }
            image.recycle();
        }
        Queries.ReaderBookmarkTable.deleteForGallery(GALLERY_ID);
        Queries.ResumeTable.insert(GALLERY_ID, 1);
    }

    @After public void tearDown() {
        if (activity != null) instrumentation.runOnMainSync(activity::finish);
        instrumentation.waitForIdleSync();
        DebugImageMask.setEnabled(context, previousMask);
        Global.SCREENFOLDER = previousExportFolder;
        Queries.ReaderBookmarkTable.deleteForGallery(GALLERY_ID);
        SharedPreferences.Editor editor = context.getSharedPreferences("Settings", 0).edit()
            .remove("reader_mode_" + GALLERY_ID).remove("reader_spread_mode_" + GALLERY_ID);
        if (previousTapZonePreviewSeen == null) editor.remove(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY);
        else editor.putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, previousTapZonePreviewSeen);
        editor.commit();
        if (folder != null) Global.recursiveDelete(folder);
        if (exports != null) Global.recursiveDelete(exports);
    }

    @Test public void pagedLongPressKeepsItsReleaseAndSavesOriginalAndBookmark() throws Exception {
        launch(false, false, 2);
        View image = pageImage(1);
        longPress(image);
        Object session = awaitSession(2);
        assertTrue(sheet(session).isShowing());
        assertTrue(Queries.ReaderBookmarkTable.getForGallery(GALLERY_ID).isEmpty());
        await(() -> onMain(() -> ((View) field(session, "bookmark")).isEnabled()));
        instrumentation.runOnMainSync(() -> ((View) field(session, "bookmark")).performClick());
        instrumentation.waitForIdleSync();
        AlertDialog editor = field(session, "editor");
        assertNotNull(editor);
        instrumentation.runOnMainSync(() -> {
            ((EditText) editor.findViewById(R.id.reader_bookmark_title)).setText("Captured page two");
            editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        await(() -> !Queries.ReaderBookmarkTable.getForGallery(GALLERY_ID).isEmpty());
        assertEquals(2, Queries.ReaderBookmarkTable.getForGallery(GALLERY_ID).get(0).page);
        assertEquals(1, Queries.ResumeTable.pageFromId(GALLERY_ID));
        await(() -> onMain(() -> !sheet(session).isShowing()));
        longPress(image);
        Object exportSession = awaitSession(2);
        instrumentation.runOnMainSync(() -> ((View) field(exportSession, "save")).performClick());
        await(() -> exports.listFiles() != null && exports.listFiles().length == 1
            && !exports.listFiles()[0].getName().endsWith(".part"));
        File output = exports.listFiles()[0];
        assertTrue(output.getName().startsWith("reader-page-" + GALLERY_ID + "-2-"));
        assertArrayEquals(Files.readAllBytes(new File(folder, "2.png").toPath()), Files.readAllBytes(output.toPath()));
    }

    @Test public void spreadLongPressTargetsTheTouchedLogicalPage() throws Exception {
        launch(false, true, 2);
        longPress(pageImage(2));
        Object session = awaitSession(3);
        instrumentation.runOnMainSync(() -> sheet(session).dismiss());
        await(() -> onMain(() -> !sheet(session).isShowing()));
        instrumentation.waitForIdleSync();
        longPress(pageImage(1));
        awaitSession(2);
    }

    @Test public void continuousDragCancelsLongPressAndAStationaryPressTargetsItsRow() throws Exception {
        launch(true, false, 1);
        RecyclerView recycler = field(activity, "continuousReader");
        await(() -> onMain(() -> recycler.findViewHolderForAdapterPosition(1) != null));
        AtomicReference<View> row = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> row.set(recycler.findViewHolderForAdapterPosition(1).itemView));
        Rect bounds = bounds(row.get());
        long down = SystemClock.uptimeMillis();
        pointer(down, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY());
        pointer(down, MotionEvent.ACTION_MOVE, bounds.centerX() + 90, bounds.centerY());
        SystemClock.sleep(800);
        pointer(down, MotionEvent.ACTION_UP, bounds.centerX() + 90, bounds.centerY());
        instrumentation.waitForIdleSync();
        assertNull(field(field(activity, "pageActions"), "session"));
        longPress(row.get());
        awaitSession(1);
    }

    @Test public void pageActionsOpenByAccessibilityAndAnchorStaysReachable() throws Exception {
        launch(false, false, 2);
        View image = pageImage(1);
        assertTrue(onMain(() -> image.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)));
        Object session = awaitSession(2);
        instrumentation.runOnMainSync(() -> {
            android.view.ViewGroup rows = sheet(session).findViewById(R.id.sheet_actions);
            assertTrue(rows.getChildCount() >= 4);
            for (int index = 0; index < rows.getChildCount(); index++) {
                TextView action = (TextView) rows.getChildAt(index);
                assertFalse(action.getText().toString().isEmpty());
            }
        });
        instrumentation.runOnMainSync(() -> sheet(session).dismiss());
        await(() -> onMain(() -> !sheet(session).isShowing()));
        instrumentation.waitForIdleSync();
        assertTrue(onMain(() -> image.isShown() && image.isEnabled()
            && image.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)));
        awaitSession(2);
    }

    private void launch(boolean continuous, boolean spread, int page) {
        context.getSharedPreferences("Settings", 0).edit()
            .putBoolean("reader_mode_" + GALLERY_ID, continuous)
            .putInt("reader_spread_mode_" + GALLERY_ID, spread ? 1 : 0).commit();
        Intent intent = new Intent(context, ZoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(context.getPackageName() + ".GALLERY", new LocalGallery(folder))
            .putExtra(context.getPackageName() + ".PAGE", page);
        activity = (ZoomActivity) instrumentation.startActivitySync(intent);
        Global.SCREENFOLDER = exports;
        instrumentation.waitForIdleSync();
    }

    private View pageImage(int page) throws Exception {
        Method method = ZoomActivity.class.getDeclaredMethod("getActualFragment", int.class);
        method.setAccessible(true);
        AtomicReference<ZoomFragment> fragment = new AtomicReference<>();
        long deadline = SystemClock.uptimeMillis() + 15000;
        while (SystemClock.uptimeMillis() < deadline) {
            boolean ready = onMain(() -> {
                try { fragment.set((ZoomFragment) method.invoke(activity, page)); }
                catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                if (fragment.get() == null) return false;
                if (fragment.get().getPageLoadState() != ReaderPageLoadState.READY)
                    fragment.get().loadImage(Priority.IMMEDIATE);
                return fragment.get().getPageLoadState() == ReaderPageLoadState.READY;
            });
            if (ready) return fragment.get().requireView().findViewById(R.id.image);
            SystemClock.sleep(30);
        }
        throw new AssertionError("Page " + page + " did not load: " + onMainValue(() -> {
            ZoomFragment current = fragment.get();
            return current == null ? "no fragment" : current.getPageLoadState();
        }));
    }

    private Object awaitSession(int page) {
        AtomicReference<Object> value = new AtomicReference<>();
        await(() -> onMain(() -> {
            value.set(field(field(activity, "pageActions"), "session"));
            return value.get() != null && sheet(value.get()).isShowing()
                && sheet(value.get()).findViewById(R.id.sheet_actions).getWidth() > 0;
        }));
        assertEquals(activity.getString(R.string.context_page_actions, page),
            onMainText(sheet(value.get()).findViewById(R.id.sheet_title)));
        instrumentation.runOnMainSync(() -> {
            android.view.ViewGroup rows = sheet(value.get()).findViewById(R.id.sheet_actions);
            assertTrue(rows.getWidth() > 0);
            for (int index = 0; index < rows.getChildCount(); index++) {
                TextView action = (TextView) rows.getChildAt(index);
                assertTrue(action.getWidth() <= rows.getWidth());
                if (action.getLayout() != null) {
                    for (int line = 0; line < action.getLayout().getLineCount(); line++)
                        assertEquals("Action labels must wrap without truncation", 0, action.getLayout().getEllipsisCount(line));
                }
            }
        });
        return value.get();
    }

    private String onMainText(TextView view) {
        AtomicReference<String> value = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> value.set(view.getText().toString()));
        return value.get();
    }

    private ContextActionSheet sheet(Object session) { return field(session, "sheet"); }

    private void longPress(View view) {
        Rect bounds = bounds(view);
        long down = SystemClock.uptimeMillis();
        pointer(down, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY());
        SystemClock.sleep(800);
        pointer(down, MotionEvent.ACTION_UP, bounds.centerX(), bounds.centerY());
        instrumentation.waitForIdleSync();
    }

    private Rect bounds(View view) {
        Rect bounds = new Rect();
        instrumentation.runOnMainSync(() -> assertTrue(view.getGlobalVisibleRect(bounds)));
        return bounds;
    }

    private void pointer(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        instrumentation.sendPointerSync(event);
        event.recycle();
    }

    private boolean onMain(BooleanSupplier condition) {
        java.util.concurrent.atomic.AtomicBoolean result = new java.util.concurrent.atomic.AtomicBoolean();
        instrumentation.runOnMainSync(() -> result.set(condition.getAsBoolean()));
        return result.get();
    }

    private <T> T onMainValue(java.util.function.Supplier<T> supplier) {
        java.util.concurrent.atomic.AtomicReference<T> result = new java.util.concurrent.atomic.AtomicReference<>();
        instrumentation.runOnMainSync(() -> result.set(supplier.get()));
        return result.get();
    }

    private void await(BooleanSupplier condition) {
        long deadline = SystemClock.uptimeMillis() + 15000;
        while (!condition.getAsBoolean() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(30);
        assertTrue("Condition did not become true", condition.getAsBoolean());
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return (T) field.get(owner);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
}
