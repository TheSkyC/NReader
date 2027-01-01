// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import android.app.Application;
import android.os.Looper;
import android.os.Parcel;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.settings.Global;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryCardActionsTest {
    private static final int READING_GALLERY_ID = 460;
    private DatabaseHelper helper;

    @Before
    public void setUp() {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        application.deleteDatabase("Entries.db");
        helper = new DatabaseHelper(application);
        helper.getWritableDatabase();
    }

    @After
    public void tearDown() {
        helper.close();
    }

    @Test
    public void simpleGalleryCanBeFavoritedWithoutResolvingNetworkDetails() throws Exception {
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(RuntimeEnvironment.getApplication(), new JSONObject()
            .put("id", 456)
            .put("media_id", "789")
            .put("thumbnail", "abc/1.jpg")
            .put("english_title", "Offline gallery")
            .put("num_pages", 4));
        Queries.FavoriteTable.addFavorite(gallery);
        assertTrue(Queries.FavoriteTable.isFavorite(456));
        Gallery stored = Queries.GalleryTable.galleryFromId(RuntimeEnvironment.getApplication(), 456);
        assertTrue(stored.getGalleryData().isIncomplete());
        assertFalse(stored.getGalleryData().hasUpdatedInfo());
        assertEquals(4, stored.getPageCount());
        assertEquals(gallery.getThumbnail(), stored.getThumbnail());
        assertEquals(0, stored.getGalleryData().getPages().size());

        Parcel parcel = Parcel.obtain();
        stored.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        Gallery restored = Gallery.CREATOR.createFromParcel(parcel);
        parcel.recycle();
        assertTrue(restored.getGalleryData().isIncomplete());
        assertEquals(4, restored.getPageCount());

        Queries.FavoriteTable.removeFavorite(456);
        helper.getWritableDatabase().delete("Gallery", "idGallery=?", new String[]{"456"});
        Queries.FavoriteTable.addFavorite((GenericGallery) stored);
        assertTrue(Queries.FavoriteTable.isFavorite(456));
        assertEquals(4, Queries.GalleryTable.galleryFromId(RuntimeEnvironment.getApplication(), 456).getPageCount());
    }

    @Test
    public void completeGallerySavedThroughGenericReferenceKeepsItsDetails() throws Exception {
        GenericGallery gallery = new Gallery(null, "{\"id\":457,\"num_pages\":1,\"title\":{\"pretty\":\"Full\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\"}]}", null, false);
        Queries.FavoriteTable.addFavorite(gallery);
        Gallery stored = Queries.GalleryTable.galleryFromId(RuntimeEnvironment.getApplication(), 457);
        assertTrue(Queries.FavoriteTable.isFavorite(457));
        assertFalse(stored.getGalleryData().isIncomplete());
        assertEquals(1, stored.getGalleryData().getPages().size());
    }

    @Test
    public void previouslySavedMinimalRecordRetainsItsPageCount() throws Exception {
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(RuntimeEnvironment.getApplication(), new JSONObject()
            .put("id", 458).put("media_id", "789").put("thumbnail", "abc/1.jpg")
            .put("english_title", "Earlier favorite").put("num_pages", 4));
        Queries.FavoriteTable.addFavorite(gallery);
        String image = gallery.getThumbnail().toString();
        helper.getWritableDatabase().execSQL("UPDATE Gallery SET pages = ? WHERE idGallery = ?",
            new Object[]{"4;" + image + ";" + image + ";", 458});
        Gallery stored = Queries.GalleryTable.galleryFromId(RuntimeEnvironment.getApplication(), 458);
        assertTrue(stored.getGalleryData().isIncomplete());
        assertEquals(4, stored.getPageCount());
        assertFalse(stored.getGalleryData().hasUpdatedInfo());
    }

    @Test
    public void failedFavoriteWriteRollsBackNewGallery() throws Exception {
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(RuntimeEnvironment.getApplication(), new JSONObject()
            .put("id", 459).put("media_id", "789").put("thumbnail", "abc/1.jpg")
            .put("english_title", "Rollback test").put("num_pages", 4));
        helper.getWritableDatabase().execSQL("CREATE TRIGGER fail_favorite BEFORE INSERT ON Favorite "
            + "BEGIN SELECT RAISE(ABORT, 'test failure'); END");
        try {
            Queries.FavoriteTable.addFavorite(gallery);
            fail("Expected a failed favorite write");
        } catch (android.database.SQLException expected) {
            assertFalse(Queries.FavoriteTable.isFavorite(459));
            assertNull(Queries.GalleryTable.galleryFromId(RuntimeEnvironment.getApplication(), 459));
        } finally {
            helper.getWritableDatabase().execSQL("DROP TRIGGER fail_favorite");
        }
    }

    @Test
    public void coveredCardLongPressOpensActionsAndKeepsTheCoverMasked() throws Exception {
        try (ActivityController<CardActivity> controller = Robolectric.buildActivity(CardActivity.class)) {
            CardActivity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            FrameLayout parent = new FrameLayout(activity);
            activity.setContentView(parent);
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject()
                .put("id", 461)
                .put("media_id", "789")
                .put("english_title", "Covered fixture"));
            ReflectionHelpers.setField(gallery, "coverBlurred", true);
            ListAdapter adapter = new ListAdapter(activity);
            try {
                adapter.restartDataset(Collections.singletonList(gallery));
                GenericAdapter.ViewHolder holder = adapter.createViewHolder(parent, 0);
                parent.addView(holder.itemView);
                adapter.bindViewHolder(holder, 0);

                assertEquals(View.VISIBLE, holder.overlay.getVisibility());
                assertTrue(holder.overlay.performLongClick());
                ContextActionSheet sheet = (ContextActionSheet) ShadowDialog.getLatestDialog();
                try {
                    assertTrue(sheet.isShowing());
                    TextView heading = sheet.findViewById(R.id.sheet_title);
                    assertEquals(activity.getText(R.string.blocking_covered_title), heading.getText());
                    ViewGroup actions = sheet.findViewById(R.id.sheet_actions);
                    for (int index = 0; index < actions.getChildCount(); index++) {
                        assertFalse(activity.getText(R.string.viewer_view_cover)
                            .equals(((TextView) actions.getChildAt(index)).getText()));
                    }
                    assertEquals(View.VISIBLE, holder.overlay.getVisibility());
                } finally {
                    sheet.dismiss();
                }
                assertTrue(holder.overlay.performClick());
                assertEquals(View.GONE, holder.overlay.getVisibility());
                assertEquals(gallery.getTitle(), holder.title.getText());
            } finally {
                adapter.close();
            }
        }
    }

    public static final class CardActivity extends BaseActivity {
        @Override protected int getPortraitColumnCount() { return 1; }
        @Override protected int getLandscapeColumnCount() { return 1; }
    }

    @Test
    public void unreadGalleryDoesNotReserveARestartRow() throws Exception {
        assertReadingMenu(R.string.gallery_start_reading, View.GONE);
    }

    @Test
    public void savedProgressOffersResumeAndRestart() throws Exception {
        Queries.ReadingProgressTable.insert(READING_GALLERY_ID, new ReadingPosition(3, 0.5f));
        assertReadingMenu(R.string.gallery_continue_page, View.VISIBLE, 3);
    }

    @Test
    public void failedProgressLookupStillOffersRestart() throws Exception {
        helper.getWritableDatabase().execSQL("DROP TABLE ReadingProgress");
        assertReadingMenu(R.string.context_read, View.VISIBLE);
    }

    private void assertReadingMenu(int primaryLabel, int restartVisibility, Object... labelArgs) throws Exception {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            View anchor = new View(activity);
            activity.setContentView(anchor);
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject()
                .put("id", READING_GALLERY_ID)
                .put("media_id", "789")
                .put("thumbnail", "abc/1.jpg")
                .put("english_title", "Reading menu")
                .put("num_pages", 4));
            GalleryActionSheet.bind(anchor, gallery);
            assertTrue(anchor.performLongClick());
            ContextActionSheet sheet = (ContextActionSheet) ShadowDialog.getLatestDialog();
            try {
                CountDownLatch loaded = new CountDownLatch(1);
                ReadingProgress.loadSnapshot(-1, snapshot -> loaded.countDown());
                assertTrue(loaded.await(5, TimeUnit.SECONDS));
                Shadows.shadowOf(Looper.getMainLooper()).idle();

                ViewGroup actions = sheet.findViewById(R.id.sheet_actions);
                TextView read = (TextView) actions.getChildAt(0);
                TextView restart = (TextView) actions.getChildAt(1);
                assertEquals(activity.getString(primaryLabel, labelArgs), read.getText().toString());
                assertEquals(activity.getString(R.string.gallery_read_from_start), restart.getText().toString());
                assertEquals(restartVisibility, restart.getVisibility());
            } finally {
                sheet.dismiss();
            }
        }
    }
}
