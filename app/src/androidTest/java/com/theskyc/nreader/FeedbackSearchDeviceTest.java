package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class FeedbackSearchDeviceTest {
    @Test public void talkBackHardwareGestureActivatesFeedbackAction() {
        String session = InstrumentationRegistry.getArguments().getString("feedbackGestureSession");
        assumeTrue("Run through the emulator gesture script", session != null && session.matches("[a-f0-9]{16}"));
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        AccessibilityManager accessibility = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        assertTrue("TalkBack touch exploration must be enabled", accessibility.isTouchExplorationEnabled());
        boolean talkBackEnabled = false;
        for (AccessibilityServiceInfo service : accessibility.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_SPOKEN)) {
            if ("com.google.android.marvin.talkback".equals(service.getResolveInfo().serviceInfo.packageName)) {
                talkBackEnabled = true;
                break;
            }
        }
        assertTrue("TalkBack must be enabled", talkBackEnabled);
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicInteger calls = new AtomicInteger();
        try {
            instrumentation.runOnMainSync(() -> FeedbackCenter.show(activity, new FeedbackMessage(
                "Unable to load tags", FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                "hardware-gesture", 120000, false, "Retry fixture", ignored -> calls.incrementAndGet())));
            SystemClock.sleep(2000);
            instrumentation.runOnMainSync(() -> {
                View action = findText(activity.findViewById(android.R.id.content), "Retry fixture");
                assertNotNull(action);
                Rect bounds = new Rect();
                assertTrue(action.getGlobalVisibleRect(bounds));
                int[] root = new int[2];
                action.getRootView().getLocationOnScreen(root);
                Log.i("FeedbackGestureTest", session + " EXPLORE "
                    + (bounds.centerX() + root[0]) + " " + (bounds.centerY() + root[1]));
            });
            SystemClock.sleep(10000);
            assertEquals("Exploration must not activate the action", 0, calls.get());
            instrumentation.runOnMainSync(() -> {
                View action = findText(activity.findViewById(android.R.id.content), "Retry fixture");
                assertNotNull(action);
                assertTrue("Exploration should focus the action", action.isAccessibilityFocused());
            });
            Log.i("FeedbackGestureTest", session + " DOUBLE");
            SystemClock.sleep(10000);
            assertEquals("Double tap should activate the action once", 1, calls.get());
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    @Test public void cancelledFeedbackActionPressDoesNotInvokeAction() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger downs = new AtomicInteger();
        AtomicInteger cancels = new AtomicInteger();
        int duration = 3000;
        AccessibilityManager accessibility = context.getSystemService(AccessibilityManager.class);
        int timeout = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && accessibility != null
            ? accessibility.getRecommendedTimeoutMillis(duration,
                AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS)
            : duration;
        try {
            instrumentation.runOnMainSync(() -> FeedbackCenter.show(activity, new FeedbackMessage(
                "Unable to load tags", FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                "device-cancel-action", duration, false, "Retry fixture", ignored -> calls.incrementAndGet())));
            SystemClock.sleep(1500);
            Rect bounds = new Rect();
            int[] root = new int[2];
            instrumentation.runOnMainSync(() -> {
                View action = findText(activity.findViewById(android.R.id.content), "Retry fixture");
                assertNotNull(action);
                assertTrue(action.getGlobalVisibleRect(bounds));
                action.getRootView().getLocationOnScreen(root);
                action.setOnTouchListener((view, event) -> {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) downs.incrementAndGet();
                    if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) cancels.incrementAndGet();
                    return false;
                });
            });
            float x = bounds.centerX() + root[0];
            float y = bounds.centerY() + root[1];
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
            try {
                instrumentation.sendPointerSync(down);
                SystemClock.sleep(timeout + 500L);
                instrumentation.runOnMainSync(() -> assertNotNull("Pressed feedback must remain visible",
                    findText(activity.findViewById(android.R.id.content), "Unable to load tags")));
                MotionEvent cancel = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y, 0);
                try {
                    instrumentation.sendPointerSync(cancel);
                } finally {
                    cancel.recycle();
                }
            } finally {
                down.recycle();
            }
            instrumentation.waitForIdleSync();
            assertEquals("Action must receive the press", 1, downs.get());
            assertEquals("Action must receive cancellation", 1, cancels.get());
            assertEquals("Cancelled action must not run", 0, calls.get());
            SystemClock.sleep(timeout + 500L);
            instrumentation.runOnMainSync(() -> assertNull("Feedback should expire after cancellation",
                findText(activity.findViewById(android.R.id.content), "Unable to load tags")));
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    @Test public void talkBackFocusedFeedbackActionSupportsAccessibilityClick() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        AccessibilityManager accessibility = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        assumeTrue("Touch exploration must be enabled for this test", accessibility.isTouchExplorationEnabled());
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicInteger calls = new AtomicInteger();
        try {
            instrumentation.runOnMainSync(() -> FeedbackCenter.show(activity, new FeedbackMessage(
                "Unable to load tags", FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                "device-talkback-action", 30000, false, "Retry fixture", ignored -> calls.incrementAndGet())));
            SystemClock.sleep(1500);
            instrumentation.runOnMainSync(() -> {
                View action = findText(activity.findViewById(android.R.id.content), "Retry fixture");
                assertNotNull(action);
                assertTrue(action.getGlobalVisibleRect(new Rect()));
                assertTrue(action.isAccessibilityFocused()
                    || action.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
                assertTrue(action.isAccessibilityFocused());
                assertTrue(action.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
            });
            instrumentation.waitForIdleSync();
            assertEquals("Accessibility click should invoke the action once", 1, calls.get());
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    @Test public void feedbackActionRemainsUsableWithKeyboardVisible() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicInteger calls = new AtomicInteger();
        try {
            instrumentation.runOnMainSync(() -> {
                InlineSearchBar search = activity.findViewById(R.id.toolbar);
                search.show();
                View input = search.getEditText();
                input.requestFocus();
                input.post(() -> ((InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE))
                    .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT));
            });
            long deadline = SystemClock.elapsedRealtime() + 10000;
            AtomicReference<Boolean> keyboardVisible = new AtomicReference<>(false);
            do {
                instrumentation.runOnMainSync(() -> {
                    WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(activity.findViewById(android.R.id.content));
                    keyboardVisible.set(insets != null && insets.isVisible(WindowInsetsCompat.Type.ime()));
                });
                if (keyboardVisible.get()) break;
                SystemClock.sleep(100);
            } while (SystemClock.elapsedRealtime() < deadline);
            assertTrue("Keyboard must actually be visible", keyboardVisible.get());
            instrumentation.runOnMainSync(() -> FeedbackCenter.show(activity, new FeedbackMessage(
                "Unable to load tags", FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                "device-ime-error", 30000, false, "Retry fixture", ignored -> calls.incrementAndGet())));
            SystemClock.sleep(1500);
            instrumentation.waitForIdleSync();
            Rect bounds = new Rect();
            int[] root = new int[2];
            instrumentation.runOnMainSync(() -> {
                View input = ((InlineSearchBar) activity.findViewById(R.id.toolbar)).getEditText();
                assertTrue("Search input should retain focus", input.hasFocus());
                WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(activity.findViewById(android.R.id.content));
                assertTrue("Keyboard should remain visible", insets != null && insets.isVisible(WindowInsetsCompat.Type.ime()));
                View action = findText(activity.findViewById(android.R.id.content), "Retry fixture");
                assertNotNull(action);
                assertTrue("Feedback action must be visible", action.getGlobalVisibleRect(bounds));
                assertEquals("Feedback action must not be clipped horizontally", action.getWidth(), bounds.width());
                assertEquals("Feedback action must not be clipped vertically", action.getHeight(), bounds.height());
                action.getRootView().getLocationOnScreen(root);
            });
            float x = bounds.centerX() + root[0];
            float y = bounds.centerY() + root[1];
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
            MotionEvent up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, x, y, 0);
            try {
                instrumentation.sendPointerSync(down);
                instrumentation.sendPointerSync(up);
            } finally {
                down.recycle();
                up.recycle();
            }
            instrumentation.waitForIdleSync();
            assertEquals(1, calls.get());
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    @Test public void feedbackPreservesAccessibilityFocusInCompactSearch() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        AccessibilityManager accessibility = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        assumeTrue("Touch exploration must be enabled for this test", accessibility.isTouchExplorationEnabled());
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            instrumentation.runOnMainSync(() -> {
                activity.getWindow().setLayout(800, 600);
                InlineSearchBar searchBar = activity.findViewById(R.id.toolbar);
                assertTrue(searchBar.getMenu().performIdentifierAction(R.id.view_groups, 0));
                searchBar.show();
            });
            SystemClock.sleep(1500);
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                View input = ((InlineSearchBar) activity.findViewById(R.id.toolbar)).getEditText();
                assertTrue("Accessibility focus must be available",
                    input.isAccessibilityFocused()
                        || input.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
                assertTrue(input.isAccessibilityFocused());
                FeedbackCenter.show(activity, new FeedbackMessage("Unable to load tags",
                    FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "device-accessibility-error",
                    30000, false, "Retry fixture", ignored -> { }));
            });
            SystemClock.sleep(1500);
            instrumentation.runOnMainSync(() -> {
                View input = ((InlineSearchBar) activity.findViewById(R.id.toolbar)).getEditText();
                assertNotNull(findText(activity.findViewById(android.R.id.content), "Unable to load tags"));
                assertTrue("Feedback must preserve accessibility focus", input.isAccessibilityFocused());
            });
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    @Test public void draggingLongFeedbackScrollsOnlyTheCard() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        String message = "One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight\nNine\nTen\nEleven\nTwelve";
        try {
            instrumentation.runOnMainSync(() -> {
                float density = activity.getResources().getDisplayMetrics().density;
                activity.getWindow().setLayout(Math.round(300 * density), Math.round(230 * density));
                InlineSearchBar searchBar = activity.findViewById(R.id.toolbar);
                assertTrue(searchBar.getMenu().performIdentifierAction(R.id.view_groups, 0));
                activity.findViewById(R.id.search_page).setMinimumHeight(Math.round(480 * density));
                FeedbackCenter.show(activity, new FeedbackMessage(message,
                    FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "device-scroll-error",
                    30000, false, "Retry fixture", ignored -> { }));
            });
            SystemClock.sleep(2000);
            instrumentation.waitForIdleSync();
            NestedScrollView page = activity.findViewById(R.id.groups);
            AtomicReference<Rect> target = new AtomicReference<>();
            AtomicReference<ScrollView> scroll = new AtomicReference<>();
            instrumentation.runOnMainSync(() -> {
                View text = findText(activity.findViewById(android.R.id.content), message);
                assertNotNull(text);
                View parent = text;
                while (parent.getParent() instanceof View && !(parent instanceof ScrollView)) {
                    parent = (View) parent.getParent();
                }
                assertTrue(parent instanceof ScrollView);
                scroll.set((ScrollView) parent);
                assertTrue(scroll.get().canScrollVertically(1));
                assertTrue(page.canScrollVertically(1));
                Rect bounds = new Rect();
                assertTrue(text.getGlobalVisibleRect(bounds));
                int[] root = new int[2];
                text.getRootView().getLocationOnScreen(root);
                bounds.offset(root[0], root[1]);
                target.set(bounds);
            });
            Rect bounds = target.get();
            float x = bounds.centerX();
            float startY = bounds.centerY();
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, startY, 0);
            MotionEvent move = MotionEvent.obtain(now, now + 100, MotionEvent.ACTION_MOVE, x, startY - 100, 0);
            MotionEvent up = MotionEvent.obtain(now, now + 150, MotionEvent.ACTION_UP, x, startY - 100, 0);
            try {
                instrumentation.sendPointerSync(down);
                instrumentation.sendPointerSync(move);
                instrumentation.sendPointerSync(up);
            } finally {
                down.recycle();
                move.recycle();
                up.recycle();
            }
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                assertTrue(scroll.get().getScrollY() > 0);
                assertEquals(0, page.getScrollY());
            });
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    @Test public void horizontalSwipeStartingOnActionDismissesWithoutInvokingIt() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicInteger actions = new AtomicInteger();
        AtomicInteger dismissals = new AtomicInteger();
        try {
            instrumentation.runOnMainSync(() -> FeedbackCenter.show(activity,
                new FeedbackMessage("Swipe fixture", FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                    "device-swipe", 30000, false, "Retry fixture", ignored -> actions.incrementAndGet(),
                    dismissals::incrementAndGet)));
            SystemClock.sleep(400);
            Rect bounds = new Rect();
            float distance = 160 * context.getResources().getDisplayMetrics().density;
            instrumentation.runOnMainSync(() -> {
                View action = findText(activity.findViewById(android.R.id.content), "Retry fixture");
                assertNotNull(action);
                assertTrue(action.getGlobalVisibleRect(bounds));
                int[] root = new int[2];
                action.getRootView().getLocationOnScreen(root);
                bounds.offset(root[0], root[1]);
            });
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN,
                bounds.centerX(), bounds.centerY(), 0);
            MotionEvent move = MotionEvent.obtain(now, now + 100, MotionEvent.ACTION_MOVE,
                bounds.centerX() - distance, bounds.centerY(), 0);
            MotionEvent up = MotionEvent.obtain(now, now + 150, MotionEvent.ACTION_UP,
                bounds.centerX() - distance, bounds.centerY(), 0);
            try {
                instrumentation.sendPointerSync(down);
                instrumentation.sendPointerSync(move);
                instrumentation.sendPointerSync(up);
            } finally {
                down.recycle();
                move.recycle();
                up.recycle();
            }
            SystemClock.sleep(250);
            instrumentation.waitForIdleSync();
            assertEquals(0, actions.get());
            assertEquals(1, dismissals.get());
            instrumentation.runOnMainSync(() ->
                assertNull(findText(activity.findViewById(android.R.id.content), "Swipe fixture")));
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    @Test public void shortActionSharesMessageRowAndLongMessageWrapsAboveAction() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        String shortMessage = "Stopped";
        String longMessage = "Too many requests.\nTry again on or after December 7 at 12:16 PM.";
        try {
            instrumentation.runOnMainSync(() -> FeedbackCenter.show(activity, new FeedbackMessage(shortMessage,
                FeedbackMessage.Category.NEUTRAL, FeedbackMessage.Priority.NORMAL, "device-layout",
                30000, false, "Undo", ignored -> { })));
            SystemClock.sleep(400);
            instrumentation.runOnMainSync(() -> {
                View content = activity.findViewById(android.R.id.content);
                TextView message = (TextView) findText(content, shortMessage);
                View action = findText(content, "Undo");
                assertNotNull(message);
                assertNotNull(action);
                Rect textBounds = new Rect();
                Rect actionBounds = new Rect();
                assertTrue(message.getGlobalVisibleRect(textBounds));
                assertTrue(action.getGlobalVisibleRect(actionBounds));
                assertEquals(1, message.getLineCount());
                assertEquals(textBounds.centerY(), actionBounds.centerY(), 2);
                assertTrue(textBounds.right <= actionBounds.left);
                FeedbackCenter.show(activity, new FeedbackMessage(longMessage, FeedbackMessage.Category.ERROR,
                    FeedbackMessage.Priority.NORMAL, "device-layout", 30000, false, "Retry fixture", ignored -> { }));
            });
            SystemClock.sleep(400);
            instrumentation.runOnMainSync(() -> {
                View content = activity.findViewById(android.R.id.content);
                TextView message = (TextView) findText(content, longMessage);
                View action = findText(content, "Retry fixture");
                assertNotNull(message);
                assertNotNull(action);
                Rect textBounds = new Rect();
                Rect actionBounds = new Rect();
                assertTrue(message.getGlobalVisibleRect(textBounds));
                assertTrue(action.getGlobalVisibleRect(actionBounds));
                assertTrue(message.getLineCount() > 1);
                assertTrue(actionBounds.top >= textBounds.bottom);
            });
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    @Test public void actionIsTouchableInCompactSearchWindow() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicInteger calls = new AtomicInteger();
        try {
            instrumentation.runOnMainSync(() -> {
                activity.getWindow().setLayout(800, 600);
                InlineSearchBar search = activity.findViewById(R.id.toolbar);
                search.show();
                FeedbackCenter.show(activity, new FeedbackMessage("Unable to load tags",
                    FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "device-search-error",
                    30000, false, "Retry fixture", ignored -> calls.incrementAndGet()));
            });
            AtomicReference<View> action = new AtomicReference<>();
            Rect bounds = new Rect();
            long deadline = SystemClock.elapsedRealtime() + 10000;
            do {
                instrumentation.runOnMainSync(() -> {
                    action.set(findText(activity.findViewById(android.R.id.content), "Retry fixture"));
                    bounds.setEmpty();
                    if (action.get() != null && action.get().isShown()) action.get().getGlobalVisibleRect(bounds);
                });
                if (!bounds.isEmpty()) break;
                SystemClock.sleep(50);
            } while (SystemClock.elapsedRealtime() < deadline);
            assertNotNull("Feedback action should appear", action.get());
            assertTrue("Feedback action should be visible", !bounds.isEmpty());
            SystemClock.sleep(1500);
            instrumentation.waitForIdleSync();
            int[] root = new int[2];
            instrumentation.runOnMainSync(() -> {
                assertTrue("Feedback action should remain visible", action.get().getGlobalVisibleRect(bounds));
                action.get().getRootView().getLocationOnScreen(root);
            });
            float x = bounds.centerX() + root[0];
            float y = bounds.centerY() + root[1];
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
            MotionEvent up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, x, y, 0);
            try {
                instrumentation.sendPointerSync(down);
                instrumentation.sendPointerSync(up);
            } finally {
                down.recycle();
                up.recycle();
            }
            instrumentation.waitForIdleSync();
            assertEquals(1, calls.get());
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    private static View findText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                View result = findText(group.getChildAt(index), text);
                if (result != null) return result;
            }
        }
        return null;
    }
}
