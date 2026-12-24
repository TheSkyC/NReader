// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ContinuousZoomViewportTest {
    @Test
    public void tappingTheViewportKeepsAutoScrollActiveButDraggingPausesIt() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ContinuousZoomViewport viewport = new ContinuousZoomViewport(activity, null);
        viewport.setLayoutManager(new LinearLayoutManager(activity));
        activity.setContentView(viewport);
        layoutViewport(viewport);
        java.util.concurrent.atomic.AtomicInteger taps = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger pauses = new java.util.concurrent.atomic.AtomicInteger();
        viewport.setOnAutoScrollTapListener(taps::incrementAndGet);
        viewport.setOnManualGestureListener(() -> {
            pauses.incrementAndGet();
            viewport.setOnAutoScrollTapListener(null);
        });
        long now = SystemClock.uptimeMillis();
        dispatchPointers(viewport, now, MotionEvent.ACTION_DOWN, 300, 200, 0, 0, 1);
        dispatchPointers(viewport, now + 10, MotionEvent.ACTION_UP, 300, 200, 0, 0, 1);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ViewConfiguration.getDoubleTapTimeout(),
            java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals(1, taps.get());
        assertEquals(0, pauses.get());

        now = SystemClock.uptimeMillis() + 20;
        dispatchPointers(viewport, now, MotionEvent.ACTION_DOWN, 300, 200, 0, 0, 1);
        dispatchPointers(viewport, now + 30, MotionEvent.ACTION_MOVE, 300, 360, 0, 0, 1);
        dispatchPointers(viewport, now + 60, MotionEvent.ACTION_UP, 300, 360, 0, 0, 1);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ViewConfiguration.getDoubleTapTimeout(),
            java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals(1, taps.get());
        assertEquals(1, pauses.get());
    }

    @Test
    public void resizingKeepsImagePointUnderTheFocus() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ContinuousZoomViewport viewport = new ContinuousZoomViewport(activity, null);
        RecyclerView reader = viewport;
        LinearLayoutManager layout = new LinearLayoutManager(activity);
        reader.setLayoutManager(layout);
        reader.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @NonNull
            @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                FrameLayout page = new FrameLayout(activity);
                page.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
                ImageView image = new ImageView(activity);
                image.setId(R.id.continuous_page_image);
                image.setAdjustViewBounds(true);
                image.setImageDrawable(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)));
                page.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
                View status = new View(activity);
                status.setId(R.id.continuous_page_status);
                status.setVisibility(View.GONE);
                page.addView(status);
                return new RecyclerView.ViewHolder(page) {};
            }
            @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {}
            @Override public int getItemCount() { return 3; }
        });
        activity.setContentView(viewport);
        layoutViewport(viewport);
        assertNotNull(layout.findViewByPosition(0));
        View initialPage = layout.findViewByPosition(0);
        View initialImage = initialPage.findViewById(R.id.continuous_page_image);
        assertEquals(600, initialImage.getWidth());
        assertEquals(1200, initialImage.getHeight());
        assertTrue(viewport.beginScale(300, 200));
        assertTrue(viewport.scaleTo(2f, 300, 200));
        assertEquals(600, reader.getWidth());
        assertEquals(1200, initialPage.getLayoutParams().width);
        assertEquals(-300f, initialPage.getTranslationX(), 0.001f);
        assertEquals(2f, viewport.currentScale(), 0.001f);
        viewport.endScale();
        assertFalse(viewport.scaleTo(3f, 300, 200));

        dispatchPointers(viewport, 100, MotionEvent.ACTION_DOWN, 260, 200, 0, 0, 1);
        dispatchPointers(viewport, 120, MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            260, 200, 340, 200, 2);
        dispatchPointers(viewport, 140, MotionEvent.ACTION_MOVE, 220, 200, 380, 200, 2);
        dispatchPointers(viewport, 160, MotionEvent.ACTION_MOVE, 150, 200, 450, 200, 2);
        dispatchPointers(viewport, 170, MotionEvent.ACTION_MOVE, 100, 200, 500, 200, 2);
        layoutViewport(viewport);
        assertTrue(viewport.currentScale() > 2f);
        dispatchPointers(viewport, 180, MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            150, 200, 450, 200, 2);
        dispatchPointers(viewport, 200, MotionEvent.ACTION_UP, 150, 200, 0, 0, 1);

        float previousOffset = viewport.currentContentOffset();
        dispatchPointers(viewport, 300, MotionEvent.ACTION_DOWN, 300, 250, 0, 0, 1);
        dispatchPointers(viewport, 320, MotionEvent.ACTION_MOVE, 500, 250, 0, 0, 1);
        assertTrue(viewport.currentContentOffset() > previousOffset);
        assertTrue(viewport.currentContentOffset() <= 0f);
        dispatchPointers(viewport, 340, MotionEvent.ACTION_UP, 500, 250, 0, 0, 1);

        previousOffset = viewport.currentContentOffset();
        dispatchPointers(viewport, 400, MotionEvent.ACTION_DOWN, 300, 250, 0, 0, 1);
        dispatchPointers(viewport, 420, MotionEvent.ACTION_MOVE, 300, 100, 0, 0, 1);
        assertEquals(previousOffset, viewport.currentContentOffset(), 0.001f);
        dispatchPointers(viewport, 440, MotionEvent.ACTION_UP, 300, 100, 0, 0, 1);

        viewport.resetZoom();
        assertEquals(1f, viewport.currentScale(), 0.001f);
        assertEquals(0f, viewport.currentContentOffset(), 0.001f);
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, initialPage.getLayoutParams().width);
        assertEquals(0f, initialPage.getTranslationX(), 0.001f);
    }

    @Test
    public void doubleTapToResetKeepsTheFocusedImagePoint() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ContinuousZoomViewport viewport = new ContinuousZoomViewport(activity, null);
        LinearLayoutManager layout = new LinearLayoutManager(activity);
        viewport.setLayoutManager(layout);
        viewport.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @NonNull
            @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                FrameLayout page = new FrameLayout(activity);
                page.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
                ImageView image = new ImageView(activity);
                image.setId(R.id.continuous_page_image);
                image.setAdjustViewBounds(true);
                image.setImageDrawable(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(100, 400, Bitmap.Config.ARGB_8888)));
                page.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
                View status = new View(activity);
                status.setId(R.id.continuous_page_status);
                status.setVisibility(View.GONE);
                page.addView(status);
                return new RecyclerView.ViewHolder(page) {};
            }
            @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {}
            @Override public int getItemCount() { return 3; }
        });
        activity.setContentView(viewport);
        layoutOffsetViewport(viewport);
        View initialPage = layout.findViewByPosition(0);
        assertNotNull(initialPage);
        ImageView initialImage = initialPage.findViewById(R.id.continuous_page_image);
        float initialPoint = (200f - initialPage.getTop() - initialImage.getTop()) / initialImage.getHeight();
        viewport.toggleDoubleTapZoom(300, 200);
        ReaderZoomTestSupport.advance(viewport, 120);
        layoutOffsetViewport(viewport);
        assertTrue("scale=" + viewport.currentScale(), viewport.currentScale() > 1f && viewport.currentScale() < 2f);
        initialPage = layout.findViewByPosition(0);
        initialImage = initialPage.findViewById(R.id.continuous_page_image);
        assertEquals(initialPoint, (200f - initialPage.getTop() - initialImage.getTop()) / initialImage.getHeight(), 0.002f);
        ReaderZoomTestSupport.finish(viewport);
        layoutOffsetViewport(viewport);
        initialPage = layout.findViewByPosition(0);
        assertNotNull(initialPage);
        initialImage = initialPage.findViewById(R.id.continuous_page_image);
        assertEquals(initialPoint, (200f - initialPage.getTop() - initialImage.getTop()) / initialImage.getHeight(), 0.002f);
        layout.scrollToPositionWithOffset(1, -1600);
        layoutOffsetViewport(viewport);
        View page = layout.findViewByPosition(1);
        assertNotNull(page);
        ImageView image = page.findViewById(R.id.continuous_page_image);
        float before = (200f - page.getTop() - image.getTop()) / image.getHeight();
        viewport.toggleDoubleTapZoom(300, 200);
        ReaderZoomTestSupport.advance(viewport, 120);
        layoutOffsetViewport(viewport);
        page = layout.findViewByPosition(1);
        image = page.findViewById(R.id.continuous_page_image);
        assertEquals(before, (200f - page.getTop() - image.getTop()) / image.getHeight(), 0.002f);
        ReaderZoomTestSupport.finish(viewport);
        layoutOffsetViewport(viewport);
        page = layout.findViewByPosition(1);
        assertNotNull(page);
        image = page.findViewById(R.id.continuous_page_image);
        float after = (200f - page.getTop() - image.getTop()) / image.getHeight();
        assertEquals(1f, viewport.currentScale(), 0.001f);
        assertEquals(before, after, 0.002f);
    }

    @Test
    public void doubleTapZoomTogglesBetweenDefaultAndFocusedScale() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ContinuousZoomViewport viewport = new ContinuousZoomViewport(activity, null);
        LinearLayoutManager layout = new LinearLayoutManager(activity);
        viewport.setLayoutManager(layout);
        viewport.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @NonNull
            @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                FrameLayout page = new FrameLayout(activity);
                page.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 400));
                ImageView image = new ImageView(activity);
                image.setId(R.id.continuous_page_image);
                image.setImageDrawable(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)));
                page.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 400));
                View status = new View(activity);
                status.setId(R.id.continuous_page_status);
                status.setVisibility(View.GONE);
                page.addView(status);
                return new RecyclerView.ViewHolder(page) {};
            }
            @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {}
            @Override public int getItemCount() { return 1; }
        });
        activity.setContentView(viewport);
        layoutViewport(viewport);
        assertTrue(viewport.beginScale(300, 200));
        viewport.endScale();
        viewport.toggleDoubleTapZoom(300, 200);
        ReaderZoomTestSupport.advance(viewport, 120);
        assertTrue("scale=" + viewport.currentScale(), viewport.currentScale() > 1f && viewport.currentScale() < 2f);
        layoutViewport(viewport);
        viewport.toggleDoubleTapZoom(300, 200);
        ReaderZoomTestSupport.finish(viewport);
        assertEquals(1f, viewport.currentScale(), 0.001f);
        layoutViewport(viewport);
        viewport.toggleDoubleTapZoom(300, 200);
        ReaderZoomTestSupport.advance(viewport, 120);
        float interruptedScale = viewport.currentScale();
        dispatchPointers(viewport, 300, MotionEvent.ACTION_DOWN, 300, 200, 0, 0, 1);
        assertFalse(ReaderZoomTestSupport.isRunning(viewport));
        assertEquals(interruptedScale, viewport.currentScale(), 0.001f);
        dispatchPointers(viewport, 320, MotionEvent.ACTION_UP, 300, 200, 0, 0, 1);
        viewport.resetZoom();
        assertEquals(1f, viewport.currentScale(), 0.001f);
        layoutViewport(viewport);
        viewport.toggleDoubleTapZoom(300, 200);
        ReaderZoomTestSupport.finish(viewport);
        assertEquals(2f, viewport.currentScale(), 0.001f);
        layoutViewport(viewport);
        viewport.toggleDoubleTapZoom(300, 200);
        ReaderZoomTestSupport.finish(viewport);
        assertEquals(1f, viewport.currentScale(), 0.001f);
    }

    private void dispatchPointers(View view, long time, int action, float x1, float y1,
                                  float x2, float y2, int count) {
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coordinates = new MotionEvent.PointerCoords[count];
        for (int index = 0; index < count; index++) {
            properties[index] = new MotionEvent.PointerProperties();
            properties[index].id = index;
            properties[index].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coordinates[index] = new MotionEvent.PointerCoords();
            coordinates[index].x = index == 0 ? x1 : x2;
            coordinates[index].y = index == 0 ? y1 : y2;
            coordinates[index].pressure = 1f;
            coordinates[index].size = 1f;
        }
        MotionEvent event = MotionEvent.obtain(100, time, action, count, properties, coordinates,
            0, 0, 1f, 1f, 0, 0, 0, 0);
        view.dispatchTouchEvent(event);
        event.recycle();
    }

    private void layoutViewport(View viewport) {
        viewport.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY));
        viewport.layout(0, 0, 600, 500);
    }

    private void layoutOffsetViewport(View viewport) {
        viewport.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY));
        viewport.layout(40, 100, 640, 600);
    }
}
