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
