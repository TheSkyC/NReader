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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ReaderReliabilityPart2Test extends ReaderReliabilitySupport {
    @Test
    public void pageLabelIsAnAccessiblePageSelector() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                TextView pages = activity.findViewById(R.id.pages);
                assertTrue(pages.isFocusable());
                assertTrue(pages.isClickable());
                AccessibilityNodeInfoCompat node = AccessibilityNodeInfoCompat.wrap(pages.createAccessibilityNodeInfo());
                assertEquals("android.widget.Button", node.getClassName());
                assertTrue(node.getActionList().stream().anyMatch(action ->
                    action.getId() == AccessibilityNodeInfo.ACTION_CLICK
                        && activity.getString(R.string.change_page).contentEquals(action.getLabel())));

                assertTrue(pages.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                ((EditText) dialog.findViewById(R.id.edit_page)).setText("2");
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                ViewPager2 pager = activity.findViewById(R.id.container);
                for (int task = 0; task < 100 && pager.getCurrentItem() != 2; task++) {
                    Shadows.shadowOf(Looper.getMainLooper()).runOneTask();
                }
                assertEquals(2, pager.getCurrentItem());
            }
        }
    }

    @Test
    public void repeatedPageRequestsKeepTheActiveLoadButRotationReplacesIt() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment fragment = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "active-request-test").commitNow();
                ImageViewTarget<?> target = ReflectionHelpers.getField(fragment, "target");
                com.bumptech.glide.Glide.with(activity).clear(target);
                java.util.concurrent.atomic.AtomicInteger cleared = new java.util.concurrent.atomic.AtomicInteger();
                Request active = (Request) java.lang.reflect.Proxy.newProxyInstance(
                    Request.class.getClassLoader(), new Class<?>[]{Request.class}, (proxy, method, arguments) -> {
                        if (method.getName().equals("isRunning")) return true;
                        if (method.getName().equals("clear")) { cleared.incrementAndGet(); return null; }
                        if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                        if (method.getName().equals("equals")) return proxy == arguments[0];
                        if (method.getReturnType() == boolean.class) return false;
                        return null;
                    });
                target.setRequest(active);
                fragment.loadImage();
                fragment.loadImage(com.bumptech.glide.Priority.IMMEDIATE);
                assertSame(active, target.getRequest());
                assertEquals(0, cleared.get());
                fragment.cancelRequest();
                assertEquals(1, cleared.get());
                target.setRequest(active);
                fragment.rotate();
                assertEquals(2, cleared.get());
                assertNotNull(target.getRequest());
                assertFalse(target.getRequest() == active);
                BaseRequestOptions<?> options = ReflectionHelpers.getField(target.getRequest(), "requestOptions");
                assertEquals(new Rotate(270), options.getTransformations().get(Bitmap.class));
                com.bumptech.glide.Glide.with(activity).clear(target);
                target.setRequest(active);
                fragment.setAutoCrop(true);
                assertEquals(3, cleared.get());
                assertFalse(target.getRequest() == active);
            }
        }
    }

    @Test
    public void switchingDirectionKeepsTheCurrentPageWithoutVisitingAnother() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear().putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            Intent intent = readerIntent(application, folder);
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, intent).setup()) {
                ZoomActivity activity = controller.get();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.reader_page_preview).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.reader_settings).getVisibility());
                ViewPager2 pager = activity.findViewById(R.id.container);
                pager.setCurrentItem(2, false);
                List<Integer> selected = new ArrayList<>();
                pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                    @Override public void onPageSelected(int position) { selected.add(position); }
                });
                ReflectionHelpers.callInstanceMethod(activity, "changeScrollTypeDialog");
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                dialog.getListView().performItemClick(dialog.getListView().getChildAt(1), 1, 1);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(ViewPager2.ORIENTATION_VERTICAL, pager.getOrientation());
                assertEquals(2, pager.getCurrentItem());
                assertFalse(selected.contains(3));
                assertEquals(ViewPager2.ORIENTATION_VERTICAL,
                    application.getSharedPreferences("Settings", 0).getInt("zoomScrollType", -1));
            }
        }
    }

    @Test
    public void rotatingLoadedPageRequestsRotationAndRecreatedViewLoadsAgain() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ZoomFragment fragment = ZoomFragment.newInstance(new LocalGallery(folder, true), 0, new LocalGallery(folder, true).getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction().add(android.R.id.content, fragment, "test-page").commitNow();
                ReflectionHelpers.setField(fragment, "completedDownload", true);
                fragment.rotate();
                ImageViewTarget<?> target = ReflectionHelpers.getField(fragment, "target");
                Request request = target.getRequest();
                assertNotNull(request);
                BaseRequestOptions<?> options = ReflectionHelpers.getField(request, "requestOptions");
                assertEquals(new Rotate(270), options.getTransformations().get(Bitmap.class));
                ReflectionHelpers.setField(fragment, "completedDownload", true);

                activity.getSupportFragmentManager().beginTransaction().detach(fragment).commitNow();
                assertFalse(ReflectionHelpers.getField(fragment, "completedDownload"));
                activity.getSupportFragmentManager().beginTransaction().attach(fragment).commitNow();
                ImageViewTarget<?> recreatedTarget = ReflectionHelpers.getField(fragment, "target");
                assertNotNull(recreatedTarget.getRequest());
            }
        }
    }

    @Test
    public void restoredPageKeepsTapActionsAndZoomDoesNotDisableSwiping() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit()
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment first = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder());
                ZoomFragment second = ZoomFragment.newInstance(gallery, 1, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, first, "f0").add(android.R.id.content, second, "f1").commitNow();
                PhotoView firstPhoto = preparePhoto(first);
                PhotoView secondPhoto = preparePhoto(second);
                ViewPager2 pager = activity.findViewById(R.id.container);

                OnViewTapListener inactiveTap = ReflectionHelpers.getField(secondPhoto.getAttacher(), "mViewTapListener");
                inactiveTap.onViewTap(secondPhoto, 150, 250);
                assertTrue(ReflectionHelpers.getField(activity, "isHidden"));

                secondPhoto.setScale(2f, false);
                assertTrue(pager.isUserInputEnabled());
                firstPhoto.setScale(2f, false);
                assertTrue(pager.isUserInputEnabled());
                firstPhoto.setScale(1f, false);
                assertTrue(pager.isUserInputEnabled());

                controller.recreate();
                activity = controller.get();
                first = (ZoomFragment) activity.getSupportFragmentManager().findFragmentByTag("f0");
                assertNotNull(first);
                firstPhoto = preparePhoto(first);
                OnViewTapListener tap = ReflectionHelpers.getField(firstPhoto.getAttacher(), "mViewTapListener");
                assertNotNull(tap);
                tap.onViewTap(firstPhoto, firstPhoto.getWidth() / 2f, firstPhoto.getHeight() / 2f);
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));
                firstPhoto.setScale(2f, false);
                assertTrue(((ViewPager2) activity.findViewById(R.id.container)).isUserInputEnabled());
            }
        }
    }

    @Test
    public void edgeTapPansUntilTheEdgeAndThenTurnsThePage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit()
            .putBoolean(ZoomActivity.TAP_ZONE_PREVIEW_SEEN_KEY, true)
            .putBoolean("change_page_buttons", true)
            .putBoolean("instant_page_turn", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment first = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder());
                activity.getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, first, "f0").commitNow();
                PhotoView photo = preparePhoto(first);
                ReflectionHelpers.setField(first, "pageLoadState", ReaderPageLoadState.READY);
                OnViewTapListener tap = ReflectionHelpers.getField(photo.getAttacher(), "mViewTapListener");
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                photo.setScale(2f, 0f, 0f, false);
                float right = photo.getDisplayRect().right;

                tap.onViewTap(photo, 150f, 250f);
                assertFalse(ReflectionHelpers.getField(activity, "isHidden"));
                assertEquals(right, photo.getDisplayRect().right, 0.5f);
                tap.onViewTap(photo, 299f, 250f);
                assertEquals(0, navigation.currentPage());
                assertEquals(300f, photo.getDisplayRect().right, 0.5f);
                tap.onViewTap(photo, 299f, 250f);
                assertEquals(1, navigation.currentPage());
            }
        }
    }

    @Test
    public void pagedScaleModeRecalculatesALoadedImage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                LocalGallery gallery = new LocalGallery(folder, true);
                ZoomFragment fragment = ZoomFragment.newInstance(gallery, 0, gallery.getGalleryFolder(),
                    ReaderScaleMode.FIT_WIDTH);
                controller.get().getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, fragment, "scale-page").commitNow();
                PhotoView photo = preparePhoto(fragment);
                fragment.setScaleMode(ReaderScaleMode.FIT_WIDTH);
                assertEquals(1.2f, photo.getScale(), 0.01f);
                fragment.setScaleMode(ReaderScaleMode.FIT_SCREEN);
                assertEquals(1f, photo.getScale(), 0.01f);
            }
        }
    }

    @Test
    public void doublePageFragmentHostsBothPagesAndAnOddFinalPage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                LocalGallery gallery = new LocalGallery(folder, true);
                DoublePageFragment spread = DoublePageFragment.newInstance(gallery, 1, 2,
                    gallery.getGalleryFolder(), ReaderScaleMode.SMART);
                controller.get().getSupportFragmentManager().beginTransaction()
                    .add(android.R.id.content, spread, "double-spread").commitNow();
                assertNotNull(spread.pageFragment(1));
                assertNotNull(spread.pageFragment(2));

                DoublePageFragment last = DoublePageFragment.newInstance(gallery, 2, -1,
                    gallery.getGalleryFolder(), ReaderScaleMode.SMART);
                controller.get().getSupportFragmentManager().beginTransaction()
                    .replace(android.R.id.content, last, "double-last").commitNow();
                assertNotNull(last.pageFragment(2));
                assertNull(last.pageFragment(1));
            }
        }
    }

    @Test
    public void doublePageModeUsesSpreadNavigationAndCanReturnToSinglePage() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        File folder = galleryFolder();
        application.getSharedPreferences("Settings", 0).edit().clear()
            .putBoolean("reader_double_page", true).commit();
        Global.initFromShared(application);
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            database.getWritableDatabase();
            try (ActivityController<ZoomActivity> controller = Robolectric.buildActivity(
                ZoomActivity.class, readerIntent(application, folder)).setup()) {
                ZoomActivity activity = controller.get();
                ReaderNavigation navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertTrue(navigation instanceof SpreadReaderNavigation);
                assertEquals(0, navigation.currentPage());
                assertEquals(4, ((ViewPager2) activity.findViewById(R.id.container)).getAdapter().getItemCount());
                ReflectionHelpers.callInstanceMethod(activity, "setDoublePageMode",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
                navigation = ReflectionHelpers.getField(activity, "readerNavigation");
                assertFalse(navigation instanceof SpreadReaderNavigation);
                assertEquals(3, navigation.pageCount());
            }
        }
    }
}
