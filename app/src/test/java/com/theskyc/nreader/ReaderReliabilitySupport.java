// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.app.Application;
import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Menu;
import android.view.MenuItem;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.load.resource.bitmap.Rotate;
import com.bumptech.glide.request.BaseRequestOptions;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.target.ImageViewTarget;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.async.database.ReaderPrefetchStatsStore;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.reader.ReaderNavigation;
import com.theskyc.nreader.components.reader.ContinuousReaderNavigation;
import com.theskyc.nreader.components.reader.ReaderPageRotations;
import com.theskyc.nreader.components.reader.ReaderPageLoadState;
import com.theskyc.nreader.components.reader.ReaderVisibleWaitTracker;
import com.theskyc.nreader.components.reader.ReaderPrefetchQueue;
import com.theskyc.nreader.components.reader.ReaderScaleMode;
import com.theskyc.nreader.components.reader.SpreadReaderNavigation;
import com.theskyc.nreader.components.views.DoublePageFragment;
import com.theskyc.nreader.components.views.ZoomFragment;
import com.theskyc.nreader.files.PageFile;
import com.theskyc.nreader.github.chrisbanes.photoview.OnViewTapListener;
import com.theskyc.nreader.github.chrisbanes.photoview.PhotoView;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.network.NetworkUtil;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import android.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

abstract class ReaderReliabilitySupport {
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

    protected void runPendingMainTasks() {
        AtomicReference<Boolean> reached = new AtomicReference<>(false);
        new android.os.Handler(Looper.getMainLooper()).post(() -> reached.set(true));
        for (int task = 0; task < 100 && !reached.get(); task++) {
            Shadows.shadowOf(Looper.getMainLooper()).runOneTask();
        }
        assertTrue("Main queue did not reach the posted marker", reached.get());
    }

    protected void selectDialogChoice(AlertDialog dialog, int index) {
        android.widget.ScrollView scroll = findChoiceScrollView(dialog.getWindow().getDecorView());
        assertNotNull(scroll);
        ((android.widget.RadioGroup) scroll.getChildAt(0)).getChildAt(index).performClick();
    }

    private android.widget.ScrollView findChoiceScrollView(View view) {
        if (view instanceof android.widget.ScrollView
            && ((android.widget.ScrollView) view).getChildAt(0) instanceof android.widget.RadioGroup) {
            return (android.widget.ScrollView) view;
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                android.widget.ScrollView found = findChoiceScrollView(group.getChildAt(index));
                if (found != null) return found;
            }
        }
        return null;
    }

    protected void assertPrefetchRespectsStoragePressureAndRecoversOnlyWhenResumed() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().commit();
        Global.initFromShared(application);
        NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
        Intent lowStorage = new Intent(Intent.ACTION_DEVICE_STORAGE_LOW);
        application.sendStickyBroadcast(lowStorage);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                List<Integer> started = new ArrayList<>();
                assertTrue("Storage observer registration failed",
                    (boolean) ReflectionHelpers.getField(activity, "readerStorageReceiverRegistered"));
                ReaderPrefetchQueue queue = new ReaderPrefetchQueue((page, key, complete) -> {
                    started.add(page);
                    return () -> true;
                });
                ReflectionHelpers.setField(activity, "prefetchQueue", queue);
                ReflectionHelpers.callInstanceMethod(activity, "updateReaderPrefetch",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(int.class, 0));
                assertTrue(started.isEmpty());

                BroadcastReceiver receiver = ReflectionHelpers.getField(activity, "readerStorageReceiver");
                receiver.onReceive(activity, new Intent(Intent.ACTION_DEVICE_STORAGE_OK));
                assertFalse(started.isEmpty());
                receiver.onReceive(activity, lowStorage);
                assertEquals(0, queue.activeCount());
                int beforeRecovery = started.size();
                controller.pause();
                receiver.onReceive(activity, new Intent(Intent.ACTION_DEVICE_STORAGE_OK));
                assertEquals(beforeRecovery, started.size());
                controller.resume();
                assertTrue(started.size() > beforeRecovery);

                activity.onLowMemory();
                int beforeMemoryRecovery = started.size();
                receiver.onReceive(activity, lowStorage);
                receiver.onReceive(activity, new Intent(Intent.ACTION_DEVICE_STORAGE_OK));
                assertEquals(beforeMemoryRecovery, started.size());
            }
        } finally {
            application.removeStickyBroadcast(lowStorage);
            NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
        }
    }

    protected PhotoView preparePhoto(ZoomFragment fragment) {
        PhotoView photo = fragment.requireView().findViewById(R.id.image);
        photo.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY));
        photo.layout(0, 0, 300, 500);
        photo.setImageDrawable(new BitmapDrawable(fragment.getResources(), Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)));
        return photo;
    }

    protected void assertAppearance(ZoomFragment fragment) {
        assertNotNull(fragment);
        assertEquals(ReaderScaleMode.FIT_WIDTH, (int) ReflectionHelpers.getField(fragment, "scaleMode"));
        assertEquals(2, (int) ReflectionHelpers.getField(fragment, "filterMode"));
        assertTrue(ReflectionHelpers.getField(fragment, "autoCrop"));
        assertEquals(10, (int) ReflectionHelpers.getField(fragment, "brightness"));
        assertEquals(20, (int) ReflectionHelpers.getField(fragment, "contrast"));
        assertEquals(-30, (int) ReflectionHelpers.getField(fragment, "saturation"));
    }

    protected ReadingPosition loadProgress(int id) throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<ReadingPosition> position = new AtomicReference<>();
        ReadingProgress.load(id, result -> {
            position.set(result);
            finished.countDown();
        });
        assertTrue(finished.await(5, TimeUnit.SECONDS));
        assertNotNull(position.get());
        return position.get();
    }

    protected void layoutActivity(ZoomActivity activity) {
        View content = activity.findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, 1080, 1920);
        // Repeated layout callbacks can keep Robolectric's main queue from becoming idle.
        for (int task = 0; task < 20; task++) {
            Shadows.shadowOf(Looper.getMainLooper()).runOneTask();
        }
    }

    protected File galleryFolder() throws Exception {
        File folder = temporaryFolder.newFolder();
        byte[] image = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAADwAAAB4CAIAAAAhVwZfAAAA0ElEQVR4nNXOQREAIADDsFL/nocHPlyjIGcbNRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQRIkQf4OvLiuwQPt4CorZgAAAABJRU5ErkJggg==", Base64.DEFAULT);
        for (int page = 1; page <= 3; page++) {
            try (FileOutputStream output = new FileOutputStream(new File(folder, page + ".png"))) {
                output.write(image);
            }
        }
        return folder;
    }

    protected Intent readerIntent(Application application, File folder) {
        Intent intent = new Intent(application, ZoomActivity.class);
        intent.putExtra(application.getPackageName() + ".GALLERY", new LocalGallery(folder, true));
        return intent;
    }
}
