package com.theskyc.nreader;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class GalleryReadingActionsDeviceTest {
    private static final int GALLERY_ID = 987654319;
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

    @Test public void resumeAndRestartReachDifferentReaderPositions() throws Exception {
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Global.initFromShared(context);
        new DatabaseHelper(context).getWritableDatabase();
        File folder = Files.createTempDirectory(context.getCacheDir().toPath(), "reading-actions-").toFile();
        GalleryActivity activity = null;
        try {
            Files.createFile(new File(folder, "." + GALLERY_ID).toPath());
            Bitmap image = Bitmap.createBitmap(180, 240, Bitmap.Config.ARGB_8888);
            image.eraseColor(0xff51728c);
            try {
                for (int page = 1; page <= 4; page++) {
                    try (FileOutputStream stream = new FileOutputStream(new File(folder, page + ".png"))) {
                        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, stream));
                    }
                }
            } finally {
                image.recycle();
            }
            LocalGallery gallery = new LocalGallery(folder, true);
            assertEquals(GALLERY_ID, gallery.getId());
            Queries.ReadingProgressTable.insert(GALLERY_ID, new ReadingPosition(4, 0.4f));
            Intent intent = new Intent(context, GalleryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.putExtra(context.getPackageName() + ".GALLERY", gallery);
            intent.putExtra(context.getPackageName() + ".ISLOCAL", true);
            GalleryActivity detail = (GalleryActivity) instrumentation.startActivitySync(intent);
            activity = detail;
            CountDownLatch positionLoaded = new CountDownLatch(1);
            ReadingProgress.load(GALLERY_ID, ignored -> positionLoaded.countDown());
            assertTrue(positionLoaded.await(5, TimeUnit.SECONDS));
            instrumentation.waitForIdleSync();

            MaterialButton primary = detail.findViewById(R.id.gallery_read);
            MaterialButton secondary = detail.findViewById(R.id.gallery_read_secondary);
            assertNotNull(primary);
            assertNotNull(secondary);
            instrumentation.runOnMainSync(() -> {
                assertTrue(primary.isEnabled());
                assertEquals(detail.getString(R.string.gallery_continue_page, 4), primary.getContentDescription());
                assertEquals(detail.getString(R.string.gallery_read_from_start), secondary.getText().toString());
                assertEquals(primary.getHeight(), secondary.getHeight());
                int minTarget = Math.round(48 * detail.getResources().getDisplayMetrics().density);
                assertTrue(primary.getHeight() >= minTarget);
                assertTrue(secondary.getWidth() >= minTarget);
            });
            tapAndCheckPosition(primary, 4, 0.4f);
            tapAndCheckPosition(secondary, 1, 0f);
        } finally {
            if (activity != null) {
                GalleryActivity detail = activity;
                instrumentation.runOnMainSync(detail::finish);
            }
            instrumentation.waitForIdleSync();
            Global.recursiveDelete(folder);
        }
    }

    private void tapAndCheckPosition(View button, int page, float offset) {
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(ZoomActivity.class.getName(), null, false);
        try {
            Rect bounds = new Rect();
            instrumentation.runOnMainSync(() -> assertTrue(button.getGlobalVisibleRect(bounds)));
            long down = SystemClock.uptimeMillis();
            sendTouch(down, MotionEvent.ACTION_DOWN, bounds);
            sendTouch(down, MotionEvent.ACTION_UP, bounds);
            ZoomActivity reader = (ZoomActivity) monitor.waitForActivityWithTimeout(5000);
            assertNotNull(reader);
            try {
                String prefix = reader.getPackageName();
                assertEquals(page, reader.getIntent().getIntExtra(prefix + ".PAGE", -1));
                assertEquals(offset, reader.getIntent().getFloatExtra(prefix + ".OFFSET", -1f), 0f);
            } finally {
                instrumentation.runOnMainSync(reader::finish);
                instrumentation.waitForIdleSync();
            }
        } finally {
            instrumentation.removeMonitor(monitor);
        }
    }

    private void sendTouch(long down, int action, Rect bounds) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
            bounds.centerX(), bounds.centerY(), 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            instrumentation.sendPointerSync(event);
        } finally {
            event.recycle();
        }
    }
}
