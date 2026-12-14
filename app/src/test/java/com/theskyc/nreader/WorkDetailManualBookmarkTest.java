package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;

import androidx.appcompat.widget.Toolbar;
import androidx.viewpager2.widget.ViewPager2;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class WorkDetailManualBookmarkTest {
    private static final String DETAIL = "{\"id\":117,\"media_id\":1,\"num_pages\":2,"
        + "\"title\":{\"pretty\":\"Test\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
        + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
        + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1},"
        + "{\"path\":\"galleries/1/2.png\",\"width\":1,\"height\":1}]}";

    @Test
    public void standaloneNhManualBookmarkOpensSharedReaderAtSavedPage() throws Exception {
        Application application = org.robolectric.RuntimeEnvironment.getApplication();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            Queries.setDb(database.getWritableDatabase());
            Global.initFromShared(application);
            Queries.ResumeTable.insert(117, 2);
            WorkKey workKey = new WorkKey(SourceId.NHENTAI, "117");
            Intent intent = new Intent(application, WorkDetailHostActivity.class);
            new WorkDetailRoute(workKey, null, null).writeTo(intent);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new Gallery(application, DETAIL, null, false));

            try (ActivityController<WorkDetailHostActivity> controller =
                     Robolectric.buildActivity(WorkDetailHostActivity.class, intent).setup()) {
                WorkDetailHostActivity activity = controller.get();
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
                while (activity.findViewById(R.id.work_detail_state).getVisibility() == android.view.View.VISIBLE
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }

                Menu menu = ((Toolbar) activity.findViewById(R.id.work_detail_toolbar)).getMenu();
                activity.onCreateOptionsMenu(menu);
                activity.onPrepareOptionsMenu(menu);
                assertTrue(menu.findItem(R.id.manual_bookmark).isVisible());
                assertTrue(activity.onOptionsItemSelected(menu.findItem(R.id.manual_bookmark)));

                Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
                assertNotNull(opened);
                assertEquals(ReaderActivity.class.getName(), opened.getComponent().getClassName());
                WorkDetailRoute readerRoute = WorkDetailRoute.readFrom(opened);
                assertNotNull(readerRoute);
                assertEquals(UnitKey.defaultUnit(workKey), readerRoute.requestedUnit());
                assertEquals(Integer.valueOf(2), readerRoute.requestedPage());

                try (ActivityController<ReaderActivity> readerController =
                         Robolectric.buildActivity(ReaderActivity.class, opened).setup()) {
                    ReaderActivity reader = readerController.get();
                    Menu readerMenu = ((Toolbar) reader.findViewById(R.id.reader_toolbar)).getMenu();
                    reader.onCreateOptionsMenu(readerMenu);
                    MenuItem bookmark = readerMenu.findItem(R.id.reader_manual_bookmark);
                    assertNotNull(bookmark);
                    assertTrue(bookmark.isVisible());
                    java.lang.reflect.Field ready = ReaderActivity.class.getDeclaredField("pageProgressReady");
                    ready.setAccessible(true);
                    ready.setBoolean(reader, true);
                    reader.toggleManualBookmarkAtPage(2);
                    assertEquals(-1, Queries.ResumeTable.pageFromId(117));
                    reader.toggleManualBookmarkAtPage(3);
                    assertEquals(3, Queries.ResumeTable.pageFromId(117));
                }
            }
        }
    }

    @Test
    public void standaloneNhManualBookmarkIsHiddenWithoutSavedPage() throws Exception {
        Application application = org.robolectric.RuntimeEnvironment.getApplication();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            Queries.setDb(database.getWritableDatabase());
            Global.initFromShared(application);
            WorkKey workKey = new WorkKey(SourceId.NHENTAI, "117");
            Intent intent = new Intent(application, WorkDetailHostActivity.class);
            new WorkDetailRoute(workKey, null, null).writeTo(intent);
            intent.putExtra(application.getPackageName() + ".GALLERY",
                new Gallery(application, DETAIL, null, false));

            try (ActivityController<WorkDetailHostActivity> controller =
                     Robolectric.buildActivity(WorkDetailHostActivity.class, intent).setup()) {
                WorkDetailHostActivity activity = controller.get();
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
                while (activity.findViewById(R.id.work_detail_state).getVisibility() == android.view.View.VISIBLE
                    && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }

                Menu menu = ((Toolbar) activity.findViewById(R.id.work_detail_toolbar)).getMenu();
                activity.onCreateOptionsMenu(menu);
                activity.onPrepareOptionsMenu(menu);
                assertFalse(menu.findItem(R.id.manual_bookmark).isVisible());
            }
        }
    }

    @Test
    public void manualNhBookmarkIsHiddenForAnotherSourceWithSameNativeId() throws Exception {
        Application application = org.robolectric.RuntimeEnvironment.getApplication();
        try (DatabaseHelper database = new DatabaseHelper(application)) {
            Queries.setDb(database.getWritableDatabase());
            Global.initFromShared(application);
            Queries.ResumeTable.insert(117, 2);
            WorkKey workKey = new WorkKey(SourceId.JMCOMIC, "117");
            Intent intent = new Intent(application, WorkDetailHostActivity.class);
            new WorkDetailRoute(workKey, null, null).writeTo(intent);
            intent.putExtra(WorkDetailHostActivity.EXTRA_WORK_ID, workKey.nativeId());

            try (ActivityController<WorkDetailHostActivity> controller =
                     Robolectric.buildActivity(WorkDetailHostActivity.class, intent).setup()) {
                WorkDetailHostActivity activity = controller.get();
                Menu menu = ((Toolbar) activity.findViewById(R.id.work_detail_toolbar)).getMenu();
                activity.onCreateOptionsMenu(menu);
                activity.onPrepareOptionsMenu(menu);
                assertFalse(menu.findItem(R.id.manual_bookmark).isVisible());
            }
        }
    }

    @Test
    public void jmDetailUsesSharedDownloadMenuAction() throws Exception {
        Application application = org.robolectric.RuntimeEnvironment.getApplication();
        WorkKey workKey = new WorkKey(SourceId.JMCOMIC, "117");
        Intent intent = new Intent(application, WorkDetailHostActivity.class);
        new WorkDetailRoute(workKey, null, null).writeTo(intent);

        try (ActivityController<WorkDetailHostActivity> controller =
                 Robolectric.buildActivity(WorkDetailHostActivity.class, intent).setup()) {
            WorkDetailHostActivity activity = controller.get();
            Menu menu = ((Toolbar) activity.findViewById(R.id.work_detail_toolbar)).getMenu();
            activity.onCreateOptionsMenu(menu);

            MenuItem downloadUnits = menu.findItem(R.id.work_detail_download_units);
            assertNotNull(downloadUnits);

            java.lang.reflect.Field workShape = WorkDetailHostActivity.class.getDeclaredField("workShape");
            workShape.setAccessible(true);
            workShape.set(activity, DirectorySnapshot.WorkShape.SERIALIZED);
            activity.onPrepareOptionsMenu(menu);
            assertEquals(application.getString(R.string.work_detail_download_units),
                downloadUnits.getTitle().toString());

            workShape.set(activity, DirectorySnapshot.WorkShape.STANDALONE);
            activity.onPrepareOptionsMenu(menu);
            assertEquals(application.getString(R.string.download_gallery),
                downloadUnits.getTitle().toString());
        }
    }
}
