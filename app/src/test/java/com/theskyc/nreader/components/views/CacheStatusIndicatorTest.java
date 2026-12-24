package com.theskyc.nreader.components.views;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityManager;

import androidx.appcompat.app.AlertDialog;

import com.theskyc.nreader.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.android.controller.ActivityController;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class CacheStatusIndicatorTest {
    private Application app;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("cache_status_position", 0).edit().clear().commit();
    }

    @After public void tearDown() {
        app.getSharedPreferences("cache_status_position", 0).edit().clear().commit();
    }

    @Test public void transientStatusDisappearsButFailedStatusRemains() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            indicator.showStatus(false, "Cached content");
            assertEquals(View.VISIBLE, button.getVisibility());
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
            assertEquals(View.GONE, button.getVisibility());
            indicator.showStatus(true, "Refresh failed");
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30));
            assertEquals(View.VISIBLE, button.getVisibility());
            indicator.clearStatus();
            assertEquals(View.GONE, button.getVisibility());
        }
    }

    @Test public void cachedStatusIsShownWhenWindowBecomesVisibleAgain() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            indicator.showStatus(false, "Cached content");
            indicator.onWindowVisibilityChanged(View.INVISIBLE);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
            indicator.onWindowVisibilityChanged(View.VISIBLE);
            assertEquals(View.VISIBLE, button.getVisibility());
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
            assertEquals(View.GONE, button.getVisibility());
        }
    }

    @Test public void enablingTouchExplorationRestoresHiddenStatus() {
        AccessibilityManager manager = (AccessibilityManager) app.getSystemService(Context.ACCESSIBILITY_SERVICE);
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            indicator.showStatus(false, "Cached content");
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
            assertEquals(View.GONE, button.getVisibility());
            Shadows.shadowOf(manager).setTouchExplorationEnabled(true);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(View.VISIBLE, button.getVisibility());
            assertEquals(1f, button.getAlpha(), 0f);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
            assertEquals(View.VISIBLE, button.getVisibility());
            Shadows.shadowOf(manager).setTouchExplorationEnabled(false);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
            assertEquals(View.GONE, button.getVisibility());
        } finally {
            Shadows.shadowOf(manager).setTouchExplorationEnabled(false);
        }
    }

    @Test public void defaultPositionKeepsCenteredIconInsideBottomRightContentCorner() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            indicator.showStatus(false, "Cached content");
            layout(indicator, 600, 900);

            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            float density = app.getResources().getDisplayMetrics().density;
            float margin = 12 * density;
            assertEquals(48 * density, button.getWidth(), 0f);
            assertEquals(48 * density, button.getHeight(), 0f);
            assertEquals(12 * density, button.getPaddingLeft(), 0f);
            assertEquals(12 * density, button.getPaddingTop(), 0f);
            assertEquals(indicator.getWidth() - button.getWidth() - margin, button.getX(), 0f);
            assertEquals(indicator.getHeight() - button.getHeight() - margin, button.getY(), 0f);
            assertTrue(button.getX() + button.getWidth() <= indicator.getWidth() - margin + 1f);
            assertTrue(button.getY() + button.getHeight() <= indicator.getHeight() - margin + 1f);
        }
    }

    @Test public void longPressDragRemembersPositionAcrossResizeAndRecreation() {
        float storedX;
        float storedY;
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            indicator.showStatus(false, "Cached content");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            layout(indicator, 600, 900);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            float originalX = button.getX();
            float originalY = button.getY();
            long down = SystemClock.uptimeMillis();
            dispatch(button, down, down, MotionEvent.ACTION_DOWN, 200, 200);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 50));
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 30, 0);
            assertTrue(button.getX() < originalX);
            assertTrue(button.getY() < originalY);
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 30, 0);
            storedX = app.getSharedPreferences("cache_status_position", 0).getFloat("x", -1f);
            storedY = app.getSharedPreferences("cache_status_position", 0).getFloat("y", -1f);
            assertTrue(storedX >= 0f && storedX < 1f);
            assertTrue(storedY >= 0f && storedY < 1f);
        }
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            indicator.showStatus(false, "Cached content");
            layout(indicator, 900, 600);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            float margin = 12 * app.getResources().getDisplayMetrics().density;
            assertEquals(margin + storedX * (900 - button.getWidth() - 2 * margin), button.getX(), 1f);
            assertEquals(margin + storedY * (600 - button.getHeight() - 2 * margin), button.getY(), 1f);
        }
    }

    @Test public void cancelledDragRestoresPositionWithoutSaving() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            indicator.showStatus(false, "Cached content");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            layout(indicator, 600, 900);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            float originalX = button.getX();
            long down = SystemClock.uptimeMillis();
            dispatch(button, down, down, MotionEvent.ACTION_DOWN, 200, 200);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 50));
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 20, 20);
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 20, 20);
            assertEquals(originalX, button.getX(), 0.01f);
            assertFalse(app.getSharedPreferences("cache_status_position", 0).contains("x"));
        }
    }

    @Test public void secondPointerCancelsDragWithoutSavingOrClicking() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            AtomicInteger clicks = new AtomicInteger();
            indicator.setOnStatusClickListener(view -> clicks.incrementAndGet());
            indicator.showStatus(false, "Cached content");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            layout(indicator, 600, 900);
            float originalX = button.getX();
            long down = SystemClock.uptimeMillis();
            dispatch(button, down, down, MotionEvent.ACTION_DOWN, 200, 200);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 50));
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 20, 20);
            MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[2];
            MotionEvent.PointerCoords[] coordinates = new MotionEvent.PointerCoords[2];
            for (int index = 0; index < 2; index++) {
                properties[index] = new MotionEvent.PointerProperties();
                properties[index].id = index;
                properties[index].toolType = MotionEvent.TOOL_TYPE_FINGER;
                coordinates[index] = new MotionEvent.PointerCoords();
                coordinates[index].x = 20 + index * 10;
                coordinates[index].y = 20;
                coordinates[index].pressure = 1f;
                coordinates[index].size = 1f;
            }
            MotionEvent pointerDown = MotionEvent.obtain(down, SystemClock.uptimeMillis(),
                MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0);
            button.dispatchTouchEvent(pointerDown);
            pointerDown.recycle();
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 20, 20);
            assertEquals(originalX, button.getX(), 0.01f);
            assertFalse(app.getSharedPreferences("cache_status_position", 0).contains("x"));
            assertEquals(0, clicks.get());
        }
    }

    @Test public void splitPointerDownCannotStartGestureUntilMultiTouchSequenceEnds() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            AtomicInteger clicks = new AtomicInteger();
            indicator.setOnStatusClickListener(view -> clicks.incrementAndGet());
            indicator.showStatus(true, "Refresh failed");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            layout(indicator, 600, 900);
            float originalX = button.getX();
            indicator.setMultiTouchSequence(true);
            long down = SystemClock.uptimeMillis();
            dispatch(button, down, down, MotionEvent.ACTION_DOWN, 200, 200);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 50));
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 20, 20);
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 20, 20);
            assertEquals(originalX, button.getX(), 0.01f);
            assertFalse(app.getSharedPreferences("cache_status_position", 0).contains("x"));
            assertEquals(0, clicks.get());

            indicator.setMultiTouchSequence(false);
            down = SystemClock.uptimeMillis();
            dispatch(button, down, down, MotionEvent.ACTION_DOWN, 10, 10);
            dispatch(button, down, down + 10, MotionEvent.ACTION_UP, 10, 10);
            assertEquals(1, clicks.get());
        }
    }

    @Test public void coveredStatusKeepsItsDisplayTimeUntilContentReturns() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            indicator.showStatus(false, "Cached content");
            indicator.setContentObscured(true);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
            assertEquals(View.VISIBLE, button.getVisibility());
            indicator.setContentObscured(false);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
            assertEquals(View.VISIBLE, button.getVisibility());
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertEquals(View.GONE, button.getVisibility());
            indicator.setContentObscured(true);
            indicator.setContentObscured(false);
            assertEquals(View.GONE, button.getVisibility());
        }
    }

    @Test public void tapOpensStatusAndDoesNotSavePosition() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            AtomicInteger clicks = new AtomicInteger();
            indicator.setOnStatusClickListener(view -> clicks.incrementAndGet());
            indicator.showStatus(false, "Cached content");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            long down = SystemClock.uptimeMillis();
            dispatch(button, down, down, MotionEvent.ACTION_DOWN, 10, 10);
            dispatch(button, down, down + 10, MotionEvent.ACTION_UP, 10, 10);
            assertEquals(1, clicks.get());
            assertFalse(app.getSharedPreferences("cache_status_position", 0).contains("x"));
        }
    }

    @Test public void openDialogAndOngoingTouchPauseHideTimer() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            indicator.showStatus(false, "Cached content");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            indicator.setDialogOpen(true);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
            assertEquals(View.VISIBLE, button.getVisibility());
            indicator.setDialogOpen(false);
            long down = SystemClock.uptimeMillis();
            dispatch(button, down, down, MotionEvent.ACTION_DOWN, 10, 10);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
            assertEquals(View.VISIBLE, button.getVisibility());
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 10, 10);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
            assertEquals(View.GONE, button.getVisibility());
        }
    }

    @Test public void accessibilityLongClickOffersPersistentCornerSelection() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            indicator.showStatus(false, "Cached content");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null));
            AlertDialog dialog = (AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
            assertEquals(View.VISIBLE, button.getVisibility());
            dialog.getListView().performItemClick(dialog.getListView().getChildAt(0), 0,
                dialog.getListView().getAdapter().getItemId(0));
            assertEquals(0f, app.getSharedPreferences("cache_status_position", 0).getFloat("x", -1f), 0f);
            assertEquals(0f, app.getSharedPreferences("cache_status_position", 0).getFloat("y", -1f), 0f);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
            assertEquals(View.GONE, button.getVisibility());
        }
    }

    @Test public void touchesOutsideIndicatorReachUnderlyingAction() {
        try (ActivityController<Activity> controller = activity()) {
            Activity activity = controller.get();
            View root = activity.findViewById(R.id.master_layout);
            View state = activity.findViewById(R.id.content_state);
            View action = activity.findViewById(R.id.content_state_action);
            CacheStatusIndicator indicator = activity.findViewById(R.id.cached_content_indicator);
            AtomicInteger clicks = new AtomicInteger();
            state.setVisibility(View.VISIBLE);
            action.setVisibility(View.VISIBLE);
            action.setOnClickListener(view -> clicks.incrementAndGet());
            indicator.showStatus(true, "Refresh failed");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            int[] rootLocation = new int[2];
            int[] actionLocation = new int[2];
            root.getLocationOnScreen(rootLocation);
            action.getLocationOnScreen(actionLocation);
            float x = actionLocation[0] - rootLocation[0] + action.getWidth() / 2f;
            float y = actionLocation[1] - rootLocation[1] + action.getHeight() / 2f;
            assertTrue("root width=" + root.getWidth() + ", action width=" + action.getWidth(),
                root.getWidth() > 0 && action.getWidth() > 0);
            long down = SystemClock.uptimeMillis();
            dispatch(root, down, down, MotionEvent.ACTION_DOWN, x, y);
            dispatch(root, down, down + 10, MotionEvent.ACTION_UP, x, y);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, clicks.get());
        }
    }

    @Test public void resizeDuringDragKeepsIndicatorInsideNewBounds() {
        try (ActivityController<Activity> controller = activity()) {
            CacheStatusIndicator indicator = controller.get().findViewById(R.id.cached_content_indicator);
            indicator.showStatus(false, "Cached content");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            layout(indicator, 600, 900);
            View button = indicator.findViewById(R.id.cached_content_indicator_button);
            long down = SystemClock.uptimeMillis();
            dispatch(button, down, down, MotionEvent.ACTION_DOWN, 10, 10);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 50));
            layout(indicator, 300, 400);
            assertTrue(button.getX() + button.getWidth() <= indicator.getWidth());
            assertTrue(button.getY() + button.getHeight() <= indicator.getHeight());
            float resizedX = button.getX();
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, -20, 10);
            assertEquals(resizedX - 30f, button.getX(), 0.01f);
            dispatch(button, down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, -20, 10);
            assertTrue(button.getX() + button.getWidth() <= indicator.getWidth());
            assertTrue(button.getY() + button.getHeight() <= indicator.getHeight());
        }
    }

    private ActivityController<Activity> activity() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).create().start().resume().visible();
        controller.get().setTheme(R.style.AppTheme_Material3);
        controller.get().setContentView(R.layout.content_main);
        return controller;
    }

    private static void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static void dispatch(View view, long down, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, time, action, x, y, 0);
        view.dispatchTouchEvent(event);
        event.recycle();
    }
}
