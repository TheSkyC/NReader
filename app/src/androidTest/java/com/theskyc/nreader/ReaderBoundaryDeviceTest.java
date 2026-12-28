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
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.viewpager2.widget.ViewPager2;

import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.reader.ContinuousPageAdapter;
import com.theskyc.nreader.components.reader.ContinuousReaderNavigation;
import com.theskyc.nreader.components.reader.ContinuousReaderView;
import com.theskyc.nreader.components.reader.ReaderPageLoadState;
import com.theskyc.nreader.components.views.ZoomFragment;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class ReaderBoundaryDeviceTest {
    private static final int GALLERY_ID = 987654322;
    private static final String DIRECTION_KEY = "zoomScrollType";
    private static final String MODE_KEY = "reader_mode_" + GALLERY_ID;
    private static final String SPREAD_KEY = "reader_spread_mode_" + GALLERY_ID;

    private Instrumentation instrumentation;
    private Context context;
    private SharedPreferences preferences;
    private String rtlKey;
    private boolean previousRtl;
    private int previousDirection;
    private File folder;
    private ZoomActivity activity;

    @Before
    public void setUp() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        new DatabaseHelper(context).getWritableDatabase();
        preferences = context.getSharedPreferences("Settings", 0);
        rtlKey = context.getString(R.string.preference_key_use_rtl);
        previousRtl = preferences.getBoolean(rtlKey, false);
        previousDirection = preferences.getInt(DIRECTION_KEY, ViewPager2.ORIENTATION_HORIZONTAL);
        folder = Files.createTempDirectory(context.getCacheDir().toPath(), "reader-boundary-").toFile();
        Files.write(new File(folder, "." + GALLERY_ID).toPath(), new byte[0]);
        for (int page = 1; page <= 3; page++) writePage(page, 380);
    }

    private void writePage(int page, int height) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(240, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xff386783 + page * 0x181701);
        try (FileOutputStream output = new FileOutputStream(new File(folder, page + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            bitmap.recycle();
        }
    }

    @After
    public void tearDown() {
        closeReader();
        if (preferences != null) {
            preferences.edit().putBoolean(rtlKey, previousRtl).putInt(DIRECTION_KEY, previousDirection)
                .remove(MODE_KEY).remove(SPREAD_KEY).commit();
            Global.initFromShared(context);
        }
        if (folder != null) Global.recursiveDelete(folder);
    }

    @Test
    public void horizontalSwipesRevealBoundariesInBothDirections() {
        verifyPagedBoundaries(false, false);
        closeReader();
        verifyPagedBoundaries(false, true);
    }

    @Test
    public void verticalSwipesRevealBoundaries() {
        verifyPagedBoundaries(true, false);
    }

    @Test
    public void manualContinuousScrollRevealsBoundariesAndKeepsContentProgress() throws Exception {
        writePage(3, 1200);
        launch(true, true, false, 1);
        ContinuousReaderView first = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(first, 0));
        assertFalse(onMain(() -> boundaryVisible(first, R.string.reader_boundary_start)));
        swipe(first, true, true);
        await(() -> onMain(() -> boundaryVisible(first, R.string.reader_boundary_start)));
        assertPage(1);
        closeReader();

        launch(true, true, false, 3);
        ContinuousReaderView last = activity.findViewById(R.id.continuous_reader);
        await(() -> pageReady(last, 2));
        assertFalse(onMain(() -> boundaryVisible(last, R.string.reader_boundary_end)));
        Field field = ZoomActivity.class.getDeclaredField("readerNavigation");
        field.setAccessible(true);
        ContinuousReaderNavigation navigation = (ContinuousReaderNavigation) field.get(activity);
        ReadingPosition atEnd = onMain(() -> {
            int remaining = navigation.forwardContentScrollRemaining();
            assertTrue(remaining > last.getHeight());
            last.scrollBy(0, remaining);
            assertEquals(0, navigation.forwardContentScrollRemaining());
            assertFalse(boundaryVisible(last, R.string.reader_boundary_end));
            return navigation.currentPosition();
        });
        swipe(last, true, false);
        await(() -> onMain(() -> boundaryVisible(last, R.string.reader_boundary_end)));
        assertPage(3);
        assertEquals(3, navigation.pageCount());
        assertEquals(atEnd.offset, onMain(navigation::currentPosition).offset, 0.001f);
    }

    private void verifyPagedBoundaries(boolean vertical, boolean rtl) {
        launch(false, vertical, rtl, 1);
        ViewPager2 pager = activity.findViewById(R.id.container);
        boolean previousPositive = !rtl;
        awaitPagedImage(1);
        swipe(pager, vertical, previousPositive);
        await(() -> onMain(() -> pagerIdleAt(pager, 0) && boundaryVisible(pager, R.string.reader_boundary_start)));
        assertPage(1);
        swipe(pager, vertical, !previousPositive);
        await(() -> onMain(() -> pagerIdleAt(pager, 1)));
        assertPage(1);
        closeReader();

        launch(false, vertical, rtl, 3);
        ViewPager2 last = activity.findViewById(R.id.container);
        assertPage(3);
        awaitPagedImage(3);
        swipe(last, vertical, !previousPositive);
        await(() -> onMain(() -> pagerIdleAt(last, 4) && boundaryVisible(last, R.string.reader_boundary_end)));
        assertPage(3);
        swipe(last, vertical, previousPositive);
        await(() -> onMain(() -> pagerIdleAt(last, 3)));
        assertPage(3);
    }

    private boolean pagerIdleAt(ViewPager2 pager, int position) {
        return pager.getCurrentItem() == position && pager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE;
    }

    private void awaitPagedImage(int page) {
        await(() -> onMain(() -> {
            Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag("f" + (page - 1));
            return fragment instanceof ZoomFragment
                && ((ZoomFragment) fragment).getPageLoadState() == ReaderPageLoadState.READY;
        }));
    }

    private void launch(boolean continuous, boolean vertical, boolean rtl, int page) {
        preferences.edit().putBoolean(MODE_KEY, continuous).putInt(SPREAD_KEY, 0)
            .putBoolean(rtlKey, rtl).putInt(DIRECTION_KEY, vertical ? 1 : 0).commit();
        Global.initFromShared(context);
        Intent intent = new Intent(context, ZoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(context.getPackageName() + ".GALLERY", new LocalGallery(folder))
            .putExtra(context.getPackageName() + ".PAGE", page);
        activity = (ZoomActivity) instrumentation.startActivitySync(intent);
        instrumentation.waitForIdleSync();
    }

    private void closeReader() {
        if (activity == null) return;
        instrumentation.runOnMainSync(activity::finish);
        instrumentation.waitForIdleSync();
        activity = null;
    }

    private void assertPage(int page) {
        assertEquals(activity.getString(R.string.page_format, page, 3),
            onMain(() -> ((TextView) activity.findViewById(R.id.pages)).getText().toString()));
    }

    private boolean pageReady(ContinuousReaderView reader, int page) {
        return onMain(() -> {
            ContinuousPageAdapter adapter = reader.getPageAdapter();
            if (adapter == null) return false;
            RecyclerView.ViewHolder holder = adapter.findPageHolder(page);
            return holder != null && adapter.pageLoadState(holder) == ReaderPageLoadState.READY;
        });
    }

    private boolean boundaryVisible(View view, @StringRes int label) {
        if (view.getId() == R.id.reader_boundary_label && view instanceof TextView) {
            return activity.getString(label).contentEquals(((TextView) view).getText())
                && view.getGlobalVisibleRect(new Rect());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                if (boundaryVisible(group.getChildAt(index), label)) return true;
            }
        }
        return false;
    }

    private void swipe(View viewport, boolean vertical, boolean positive) {
        Rect bounds = onMain(() -> {
            Rect rect = new Rect();
            assertTrue(viewport.getGlobalVisibleRect(rect));
            return rect;
        });
        float distance = (vertical ? bounds.height() : bounds.width()) * 0.8f;
        float start = (vertical ? bounds.centerY() : bounds.centerX()) + (positive ? -distance : distance) / 2f;
        long down = SystemClock.uptimeMillis();
        for (int step = 0; step <= 20; step++) {
            float value = start + step * (positive ? distance : -distance) / 20f;
            int action = step == 0 ? MotionEvent.ACTION_DOWN : step == 20 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                vertical ? bounds.centerX() : value, vertical ? value : bounds.centerY(), 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            instrumentation.sendPointerSync(event);
            event.recycle();
            SystemClock.sleep(16);
        }
    }

    private <T> T onMain(Supplier<T> action) {
        AtomicReference<T> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> result.set(action.get()));
        return result.get();
    }

    private void await(Supplier<Boolean> condition) {
        long deadline = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition.get()) return;
            SystemClock.sleep(40);
        }
        assertTrue("Reader did not reach the expected state", condition.get());
    }
}
