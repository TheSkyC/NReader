package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.DebugImageMask;
import com.theskyc.nreader.utility.ImageDownloadUtility;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class BlockingCoverDeviceTest {
    @Test public void coverBlursAndClearsOnTheSameImageView() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        boolean previousDebugMask = DebugImageMask.isEnabled(context);
        File file = File.createTempFile("blocking-cover", ".png", context.getCacheDir());
        Bitmap stripes = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
        for (int x = 0; x < stripes.getWidth(); x++) {
            int color = (x / 8) % 2 == 0 ? Color.BLACK : Color.WHITE;
            for (int y = 0; y < stripes.getHeight(); y++) stripes.setPixel(x, y, color);
        }
        try (FileOutputStream stream = new FileOutputStream(file)) {
            assertTrue(stripes.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally {
            stripes.recycle();
        }
        DebugImageMask.setEnabled(context, false);
        Global.initFromShared(context);
        SettingsActivity activity = (SettingsActivity) instrumentation.startActivitySync(
            new Intent(context, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ImageView[] image = new ImageView[1];
        try {
            instrumentation.runOnMainSync(() -> {
                FrameLayout frame = new FrameLayout(activity);
                assertAccessibleOverlay(activity, frame, R.layout.entry_layout, R.id.overlay);
                assertAccessibleOverlay(activity, frame, R.layout.activity_random, R.id.censor);
                image[0] = new ImageView(activity);
                image[0].setScaleType(ImageView.ScaleType.FIT_XY);
                frame.addView(image[0], new FrameLayout.LayoutParams(192, 192, Gravity.CENTER));
                activity.setContentView(frame);
            });
            Uri uri = Uri.fromFile(file);
            int original = coverContrast(instrumentation, activity, image[0], uri, false);
            int covered = coverContrast(instrumentation, activity, image[0], uri, true);
            int revealed = coverContrast(instrumentation, activity, image[0], uri, false);
            assertTrue("Original contrast: " + original, original > 160);
            assertTrue("Covered contrast: " + covered, covered < 40);
            assertTrue("Revealed contrast: " + revealed, revealed > 160);
        } finally {
            instrumentation.runOnMainSync(activity::finish);
            DebugImageMask.setEnabled(context, previousDebugMask);
            file.delete();
        }
    }

    private static void assertAccessibleOverlay(SettingsActivity activity, FrameLayout frame, int layout, int id) {
        View overlay = activity.getLayoutInflater().inflate(layout, frame, false).findViewById(id);
        assertTrue(!(overlay instanceof TextView));
        assertTrue(overlay.isFocusable());
        assertEquals(activity.getText(R.string.blocking_reveal_cover), overlay.getContentDescription());
    }

    private static int coverContrast(Instrumentation instrumentation, SettingsActivity activity,
                                     ImageView image, Uri uri, boolean blurred) throws Exception {
        instrumentation.runOnMainSync(() -> ImageDownloadUtility.loadGalleryCover(activity, uri, image, blurred));
        int[] ready = new int[1];
        long deadline = SystemClock.uptimeMillis() + 5000;
        do {
            instrumentation.runOnMainSync(() -> ready[0] = image.getDrawable() instanceof BitmapDrawable
                && image.getWidth() == 192 ? 1 : 0);
            if (ready[0] == 0) SystemClock.sleep(40);
        } while (ready[0] == 0 && SystemClock.uptimeMillis() < deadline);
        assertEquals(1, ready[0]);
        SystemClock.sleep(100);

        Bitmap rendered = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
        try {
            CountDownLatch copied = new CountDownLatch(1);
            AtomicInteger status = new AtomicInteger();
            instrumentation.runOnMainSync(() -> {
                int[] location = new int[2];
                image.getLocationInWindow(location);
                Rect area = new Rect(location[0], location[1], location[0] + 192, location[1] + 192);
                PixelCopy.request(activity.getWindow(), area, rendered, result -> {
                    status.set(result);
                    copied.countDown();
                }, new Handler(Looper.getMainLooper()));
            });
            assertTrue(copied.await(5, TimeUnit.SECONDS));
            assertEquals(PixelCopy.SUCCESS, status.get());
            int darkest = 255;
            int brightest = 0;
            for (int x = 64; x < 128; x++) {
                int red = Color.red(rendered.getPixel(x, 96));
                darkest = Math.min(darkest, red);
                brightest = Math.max(brightest, red);
            }
            return brightest - darkest;
        } finally {
            rendered.recycle();
        }
    }
}
