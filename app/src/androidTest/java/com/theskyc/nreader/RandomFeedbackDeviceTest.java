package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.card.MaterialCardView;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@RunWith(AndroidJUnit4.class)
public class RandomFeedbackDeviceTest {
    @Test public void feedbackIsAnchoredUnderRandomToolbar() {
        verifyRandomControls(false);
    }

    @Test public void compactWindowKeepsRetryTouchable() {
        verifyRandomControls(true);
    }

    private void verifyRandomControls(boolean compact) {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        RandomActivity activity = (RandomActivity) instrumentation.startActivitySync(
            new Intent(context, RandomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicInteger clicks = new AtomicInteger();
        AtomicInteger retries = new AtomicInteger();
        try {
            instrumentation.runOnMainSync(() -> {
                if (compact) activity.getWindow().setLayout(800, 600);
                activity.findViewById(R.id.shuffle).setEnabled(true);
                activity.findViewById(R.id.shuffle).setOnClickListener(view -> clicks.incrementAndGet());
                FeedbackCenter.show(activity, new FeedbackMessage("Unable to load gallery",
                    FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                    "device-random-error", 30000, false, "Retry fixture", ignored -> retries.incrementAndGet()));
            });
            SystemClock.sleep(1500);
            instrumentation.runOnMainSync(() -> {
                if (compact) {
                    assertEquals(800, activity.getWindow().getDecorView().getWidth());
                    assertEquals(600, activity.getWindow().getDecorView().getHeight());
                }
                View text = findText(activity.findViewById(android.R.id.content), "Unable to load gallery");
                assertNotNull(text);
                View card = text;
                while (card.getParent() instanceof View && !(card instanceof MaterialCardView)) {
                    card = (View) card.getParent();
                }
                assertTrue(card instanceof MaterialCardView);
                Rect cardBounds = new Rect();
                assertTrue(card.getGlobalVisibleRect(cardBounds));
                Rect toolbarBounds = new Rect();
                assertTrue(activity.findViewById(R.id.toolbar).getGlobalVisibleRect(toolbarBounds));
                assertTrue(cardBounds.top >= toolbarBounds.bottom);
            });
            tap(instrumentation, () ->
                findText(activity.findViewById(android.R.id.content), "Retry fixture"));
            SystemClock.sleep(300);
            assertEquals(1, retries.get());
            tap(instrumentation, () -> activity.findViewById(R.id.shuffle));
            instrumentation.waitForIdleSync();
            assertEquals(1, clicks.get());
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    private static void tap(Instrumentation instrumentation, Supplier<View> target) {
        Rect bounds = new Rect();
        instrumentation.runOnMainSync(() -> {
            View view = target.get();
            assertNotNull(view);
            assertTrue(view.getGlobalVisibleRect(bounds));
            assertEquals(view.getWidth(), bounds.width());
            assertEquals(view.getHeight(), bounds.height());
            int[] root = new int[2];
            view.getRootView().getLocationOnScreen(root);
            bounds.offset(root[0], root[1]);
        });
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0);
        MotionEvent up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, bounds.centerX(), bounds.centerY(), 0);
        try {
            instrumentation.sendPointerSync(down);
            instrumentation.sendPointerSync(up);
        } finally {
            down.recycle();
            up.recycle();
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
