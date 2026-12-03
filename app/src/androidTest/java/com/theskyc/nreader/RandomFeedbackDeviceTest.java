package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

@RunWith(AndroidJUnit4.class)
public class RandomFeedbackDeviceTest {
    @Test public void feedbackKeepsRandomControlsClearAndShuffleTouchable() {
        verifyRandomControls(false);
    }

    @Test public void compactWindowKeepsRandomControlsClearAndShuffleTouchable() {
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
            Rect shuffleBounds = new Rect();
            int[] root = new int[2];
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
                for (int id : new int[]{R.id.shuffle, R.id.favorite, R.id.share}) {
                    Rect bounds = new Rect();
                    assertTrue(activity.findViewById(id).getGlobalVisibleRect(bounds));
                    assertFalse("Feedback must not cover random controls", Rect.intersects(cardBounds, bounds));
                }
                View shuffle = activity.findViewById(R.id.shuffle);
                assertTrue(shuffle.getGlobalVisibleRect(shuffleBounds));
                shuffle.getRootView().getLocationOnScreen(root);
            });
            float x = shuffleBounds.centerX() + root[0];
            float y = shuffleBounds.centerY() + root[1];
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
            SystemClock.sleep(300);
            assertEquals(1, clicks.get());
            Rect retryBounds = new Rect();
            instrumentation.runOnMainSync(() -> {
                View retry = findText(activity.findViewById(android.R.id.content), "Retry fixture");
                assertNotNull(retry);
                assertTrue(retry.getGlobalVisibleRect(retryBounds));
                assertEquals("Retry must not be clipped horizontally", retry.getWidth(), retryBounds.width());
                assertEquals("Retry must not be clipped vertically", retry.getHeight(), retryBounds.height());
                retry.getRootView().getLocationOnScreen(root);
            });
            x = retryBounds.centerX() + root[0];
            y = retryBounds.centerY() + root[1];
            now = SystemClock.uptimeMillis();
            down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
            up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, x, y, 0);
            try {
                instrumentation.sendPointerSync(down);
                instrumentation.sendPointerSync(up);
            } finally {
                down.recycle();
                up.recycle();
            }
            SystemClock.sleep(300);
            assertEquals(1, retries.get());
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
