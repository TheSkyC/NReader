package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Method;

@RunWith(AndroidJUnit4.class)
public class FeedbackWindowCoordinatesDeviceTest {
    @Test public void visibleBoundsMatchScreenCoordinatesInOffsetWindow() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Global.initFromShared(context);
        SettingsActivity activity = (SettingsActivity) instrumentation.startActivitySync(
            new Intent(context, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Dialog[] dialog = new Dialog[1];
        View[] child = new View[1];
        View[] clippedChild = new View[1];
        FrameLayout[] viewport = new FrameLayout[1];
        try {
            instrumentation.runOnMainSync(() -> {
                dialog[0] = new Dialog(activity);
                FrameLayout content = new FrameLayout(activity);
                child[0] = new View(activity);
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(120, 100);
                params.leftMargin = 20;
                params.topMargin = 30;
                content.addView(child[0], params);
                viewport[0] = new FrameLayout(activity);
                FrameLayout.LayoutParams viewportParams = new FrameLayout.LayoutParams(160, 80);
                viewportParams.leftMargin = 180;
                viewportParams.topMargin = 30;
                content.addView(viewport[0], viewportParams);
                clippedChild[0] = new View(activity);
                FrameLayout.LayoutParams clippedParams = new FrameLayout.LayoutParams(120, 100);
                clippedParams.leftMargin = 10;
                clippedParams.topMargin = 40;
                viewport[0].addView(clippedChild[0], clippedParams);
                dialog[0].setContentView(content);
                dialog[0].show();
                Window window = dialog[0].getWindow();
                window.setLayout(400, 300);
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                int[] root = new int[2];
                int[] location = new int[2];
                child[0].getRootView().getLocationOnScreen(root);
                child[0].getLocationOnScreen(location);
                assertTrue("The test window must be offset", root[0] != 0 || root[1] != 0);
                Rect bounds = new Rect();
                try {
                    Class<?> host = Class.forName("com.theskyc.nreader.components.feedback.FeedbackHostView");
                    Method method = host.getDeclaredMethod("visibleBoundsOnScreen", View.class, Rect.class);
                    method.setAccessible(true);
                    assertTrue((boolean) method.invoke(null, child[0], bounds));
                    int[] clippedLocation = new int[2];
                    int[] viewportLocation = new int[2];
                    clippedChild[0].getLocationOnScreen(clippedLocation);
                    viewport[0].getLocationOnScreen(viewportLocation);
                    Rect clippedBounds = new Rect();
                    assertTrue((boolean) method.invoke(null, clippedChild[0], clippedBounds));
                    assertEquals(new Rect(clippedLocation[0], clippedLocation[1],
                        clippedLocation[0] + clippedChild[0].getWidth(),
                        viewportLocation[1] + viewport[0].getHeight()), clippedBounds);
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
                assertEquals(new Rect(location[0], location[1], location[0] + child[0].getWidth(),
                    location[1] + child[0].getHeight()), bounds);
            });
        } finally {
            instrumentation.runOnMainSync(() -> {
                if (dialog[0] != null) dialog[0].dismiss();
                activity.finishAndRemoveTask();
            });
        }
    }
}
