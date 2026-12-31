// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.app.Activity;
import android.app.Application;
import android.graphics.Paint;
import android.os.Looper;
import android.os.Parcel;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.OnlineFavoriteClient;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.components.TagList;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.components.widgets.CustomGridLayoutManager;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.GalleryStateRepository;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.AccountRuntimeTestScope;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.TagDisplayMode;
import com.theskyc.nreader.settings.TagLanguage;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryStateBadgeTest {
    @Rule public final AccountRuntimeTestScope accountRuntimeScope = new AccountRuntimeTestScope();
    private static final byte[] PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9ZkAAAAASUVORK5CYII=");
    private ActivityController<Activity> controller;
    private Activity activity;
    private DatabaseHelper database;
    private File root;

    @Before
    public void setUp() throws Exception {
        controller = Robolectric.buildActivity(Activity.class);
        activity = controller.get();
        activity.setTheme(R.style.AppTheme_Material3);
        controller.setup();
        activity.deleteDatabase("Entries.db");
        database = new DatabaseHelper(activity);
        database.getWritableDatabase();
        Global.initFromShared(activity);
        root = Files.createTempDirectory(activity.getCacheDir().toPath(), "badge-test").toFile();
        Global.DOWNLOADFOLDER = root;
        GalleryStateRepository.invalidateLocalFiles();
    }

    @After
    public void tearDown() {
        controller.pause().stop().destroy();
        database.close();
        AuthStore.clear(activity);
        Global.recursiveDelete(root);
        Global.DOWNLOADFOLDER = null;
        GalleryStateRepository.invalidateLocalFiles();
    }

    @Test
    public void creditsPreferArtistsAndClearGroupStateWhenRecycled() throws Exception {
        for (int layout : new int[]{R.layout.entry_layout, R.layout.entry_layout_single}) {
            View card = LayoutInflater.from(activity).inflate(layout, null);
            activity.setContentView(card);
            GalleryStateBadge badge = new GalleryStateBadge(card);
            TextView author = card.findViewById(R.id.gallery_author);
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(null, new JSONObject(
                "{\"id\":119,\"media_id\":\"1\",\"english_title\":\"Credit test\"}"));
            TagList tags = gallery.getTags();
            tags.addTag(creditTag(1, TagType.GROUP, " Circle A "));
            tags.addTag(creditTag(2, TagType.GROUP, "Circle A"));
            tags.addTag(creditTag(3, TagType.GROUP, "Circle B"));
            tags.addTag(creditTag(4, TagType.ARTIST, " \t\n"));
            tags.addTag(creditTag(5, TagType.ARTIST, null));
            badge.bind(gallery);
            awaitCredit(author, "Circle A, Circle B");
            assertEquals(View.VISIBLE, author.getVisibility());
            assertTrue(author.isClickable());
            assertEquals(0, author.getPaintFlags() & Paint.UNDERLINE_TEXT_FLAG);
            assertNotNull(author.getCompoundDrawablesRelative()[0]);
            assertNull(author.getCompoundDrawablesRelative()[2]);
            assertEquals(activity.getString(R.string.cover_group_credit, "Circle A, Circle B"),
                author.getContentDescription());
            assertEquals(author.getContentDescription(), author.getTooltipText());
            int iconSize = Math.round(14 * activity.getResources().getDisplayMetrics().density);
            assertEquals(iconSize, author.getCompoundDrawablesRelative()[0].getBounds().width());

            tags.addTag(creditTag(6, TagType.ARTIST, " Artist A "));
            tags.addTag(creditTag(7, TagType.ARTIST, "Artist A"));
            tags.addTag(creditTag(8, TagType.ARTIST, "Artist B"));
            badge.bind(gallery);
            awaitCredit(author, "Artist A, Artist B");
            assertEquals(View.VISIBLE, author.getVisibility());
            assertTrue(author.isClickable());
            assertEquals(0, author.getPaintFlags() & Paint.UNDERLINE_TEXT_FLAG);
            assertNull(author.getCompoundDrawablesRelative()[0]);
            assertEquals("Artist A, Artist B", author.getContentDescription());
            assertEquals(author.getContentDescription(), author.getTooltipText());

            tags.retrieveForType(TagType.ARTIST).clear();
            badge.bind(gallery);
            awaitCredit(author, "Circle A, Circle B");
            assertNotNull(author.getCompoundDrawablesRelative()[0]);
            tags.retrieveForType(TagType.GROUP).clear();
            tags.addTag(creditTag(9, TagType.GROUP, " \t"));
            badge.bind(gallery);
            assertEmptyCredit(author);

            Parcel parcel = Parcel.obtain();
            try {
                gallery.writeToParcel(parcel, 0);
                parcel.setDataPosition(0);
                badge.bind(SimpleGallery.CREATOR.createFromParcel(parcel));
                assertEmptyCredit(author);
            } finally {
                parcel.recycle();
            }
        }
    }

    @Test
    public void coverCreditsRefreshFromInstalledTranslationsAndDisplaySettings() throws Exception {
        Tag artist = creditTag(501001, TagType.ARTIST, "Artist A");
        Tag group = creditTag(501002, TagType.GROUP, "Circle A");
        Queries.TagTable.insert(artist);
        Queries.TagTable.insert(group);
        TagLanguage.select(activity, "zh-Hans");

        SimpleGallery online = SimpleGallery.fromV2ListItem(null,
            new JSONObject("{\"id\":119,\"media_id\":\"1\",\"english_title\":\"Credit test\"}"));
        online.getTags().addTag(artist);
        online.getTags().addTag(creditTag(501003, TagType.ARTIST, "Artist B"));
        online.getTags().addTag(group);
        LocalGallery local = gallery(120, "{}");
        local.getGalleryData().getTags().addTag(group);

        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        GalleryStateBadge badge = new GalleryStateBadge(card);
        TextView author = card.findViewById(R.id.gallery_author);
        badge.bind(online);
        assertEquals("Artist A, Artist B", author.getText().toString());
        awaitCredit(author, "Artist A, Artist B");

        String artistTranslation = "\u753b\u5e08\u7532";
        String groupTranslation = "\u793e\u56e2\u7532";
        String pack = "{\"schemaVersion\":2,\"locale\":\"zh-Hans\",\"revision\":1,\"entries\":["
            + "{\"id\":501001,\"name\":\"" + artistTranslation + "\"},"
            + "{\"id\":501002,\"name\":\"" + groupTranslation + "\"}]}";
        assertTrue(TagTranslationCatalog.apply(database.getWritableDatabase(),
            new ByteArrayInputStream(pack.getBytes(StandardCharsets.UTF_8)), root, () -> false));
        awaitCredit(author, artistTranslation + ", Artist B");
        assertEquals(author.getText(), author.getTooltipText());
        assertNull(author.getCompoundDrawablesRelative()[0]);

        online.getTags().addTag(creditTag(501004, TagType.ARTIST, "Artist C"));
        badge.bind(online);
        assertEquals(artistTranslation + ", Artist B, Artist C", author.getText().toString());
        awaitCredit(author, artistTranslation + ", Artist B, Artist C");

        badge.bind(local);
        assertEquals("Circle A", author.getText().toString());
        awaitCredit(author, groupTranslation);
        assertNotNull(author.getCompoundDrawablesRelative()[0]);
        assertEquals(activity.getString(R.string.cover_group_credit, groupTranslation),
            author.getContentDescription());
        assertEquals(author.getContentDescription(), author.getTooltipText());

        activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
            .putString(activity.getString(R.string.preference_key_tag_display_format), TagDisplayMode.BILINGUAL)
            .apply();
        awaitCredit(author, activity.getString(R.string.tag_translation_display_pair, groupTranslation, "Circle A"));

        Gallery queued = new Gallery(activity,
            "{\"id\":122,\"media_id\":1,\"num_pages\":1,\"title\":{\"pretty\":\"Queued\"},"
                + "\"pages\":[{\"path\":\"galleries/122/1.png\"}]}", null, false);
        queued.getGalleryData().getTags().addTag(artist);
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(activity, queued, 1, 1);
        badge.bindDownload(downloader);
        String bilingualArtist = activity.getString(R.string.tag_translation_display_pair, artistTranslation, "Artist A");
        awaitCredit(author, bilingualArtist);
        assertNull(author.getCompoundDrawablesRelative()[0]);
        badge.bindDownload(downloader);
        assertEquals(bilingualArtist, author.getText().toString());

        TagLanguage.select(activity, "ja");
        awaitCredit(author, "Artist A");
    }

    @Test
    public void localCreditsUseTheSameFallbackAndPreserveRowHeight() throws Exception {
        LocalGallery gallery = gallery(120, "{}");
        gallery.getGalleryData().getTags().addTag(creditTag(10, TagType.GROUP, "Local Circle"));
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        GalleryStateBadge badge = new GalleryStateBadge(card);
        TextView author = card.findViewById(R.id.gallery_author);
        badge.bind(gallery);
        awaitCredit(author, "Local Circle");
        assertNotNull(author.getCompoundDrawablesRelative()[0]);
        int width = Math.round(116 * activity.getResources().getDisplayMetrics().density);
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = card.getMeasuredHeight();
        badge.bind(gallery(121, "{}"));
        assertEmptyCredit(author);
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        assertEquals(height, card.getMeasuredHeight());
    }

    private static Tag creditTag(int id, TagType type, String name) {
        return new Tag(name, 0, id, type, TagStatus.DEFAULT);
    }

    private static void assertEmptyCredit(TextView author) {
        assertEquals(author.getContext().getString(R.string.unknown), author.getText().toString());
        assertEquals(View.VISIBLE, author.getVisibility());
        assertFalse(author.isClickable());
        assertNull(author.getCompoundDrawablesRelative()[0]);
    }

    private static void awaitCredit(TextView author, String expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (expected.contentEquals(author.getText())) return;
            Thread.sleep(10);
        }
        fail("Expected credit " + expected + ", got " + author.getText());
    }

    @Test
    public void localProgressUsesMetadataTotalAndRebindingClearsPreviousFacts() throws Exception {
        for (int layout : new int[]{R.layout.entry_layout, R.layout.entry_layout_single}) {
            View card = LayoutInflater.from(activity).inflate(layout, null);
            activity.setContentView(card);
            GalleryStateBadge badge = new GalleryStateBadge(card);
            Queries.ReadingProgressTable.insert(111, new ReadingPosition(12, 0));
            Queries.ReadingProgressTable.insert(112, new ReadingPosition(3, 0));
            database.getWritableDatabase().execSQL("INSERT OR REPLACE INTO Favorite VALUES (111, 1)");
            GalleryStateRepository.invalidate();
            badge.bind(gallery(111, "{\"num_pages\":16}"));
            awaitProgress(card, "12/16");
            assertEquals(View.VISIBLE, card.findViewById(R.id.gallery_favorite).getVisibility());
            assertTrue(card.findViewById(R.id.gallery_favorite).isSelected());
            assertEquals(activity.getString(R.string.state_reading_page_total, 12, 16),
                card.findViewById(R.id.gallery_reading_progress).getContentDescription());

            badge.bind(gallery(112, "{}"));
            awaitProgress(card, "3/?");
            assertEquals(View.VISIBLE, card.findViewById(R.id.gallery_favorite).getVisibility());
            assertFalse(card.findViewById(R.id.gallery_favorite).isSelected());
            ImageButton localFiles = card.findViewById(R.id.gallery_local_files);
            awaitDownloadBadge(localFiles, R.string.state_download_unverified);
            assertTrue(localFiles.performClick());
            assertNotNull(ShadowDialog.getLatestDialog());
            TextView message = ShadowDialog.getLatestDialog().findViewById(R.id.sheet_detail);
            long inspectionDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (activity.getString(R.string.reader_page_loading).contentEquals(message.getText())
                && System.nanoTime() < inspectionDeadline) {
                shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            assertEquals(activity.getString(R.string.state_download_unverified_help), message.getText().toString());
            ShadowDialog.getLatestDialog().dismiss();

            badge.bind(gallery(113, "{}"));
            awaitProgress(card, null);
            assertEquals(View.GONE, card.findViewById(R.id.gallery_reading_progress).getVisibility());
        }
    }

    @Test
    public void completeLocalDownloadHidesCoverIconButKeepsFileActions() throws Exception {
        File directory = new File(root, "120");
        assertTrue(directory.mkdir());
        assertTrue(new File(directory, ".120").createNewFile());
        File metadata = new File(directory, ".nomedia");
        Files.write(metadata.toPath(), "{\"num_pages\":1}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(directory, "001.png").toPath(), PNG);
        GalleryStateRepository.invalidateLocalFiles();

        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        new GalleryStateBadge(card).bind(new LocalGallery(directory));

        ImageButton localFiles = card.findViewById(R.id.gallery_local_files);
        awaitDownloadBadge(localFiles, R.string.state_download_complete);
        assertNull(localFiles.getDrawable());
        assertTrue(localFiles.isEnabled());
        assertTrue(localFiles.performClick());
        assertNotNull(ShadowDialog.getLatestDialog());
    }

    private LocalGallery gallery(int id, String metadata) throws Exception {
        File directory = new File(root, Integer.toString(id));
        assertTrue(directory.isDirectory() || directory.mkdir());
        new File(directory, "." + id).createNewFile();
        Files.write(new File(directory, ".nomedia").toPath(), metadata.getBytes(StandardCharsets.UTF_8));
        // A local page count of one must not become the original total.
        Files.write(new File(directory, "001.png").toPath(), new byte[]{1, 2, 3});
        GalleryStateRepository.invalidateLocalFiles();
        return new LocalGallery(directory);
    }

    @Test
    public void onlineProgressBadgeHandlesUnknownTotalsAndRecycling() throws Exception {
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        GalleryStateBadge badge = new GalleryStateBadge(card);
        Queries.ReadingProgressTable.insert(181, new ReadingPosition(3, 0));
        GalleryStateRepository.invalidate();
        SimpleGallery known = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":180,\"media_id\":\"1\",\"english_title\":\"Known\",\"num_pages\":16}"));
        SimpleGallery reading = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":181,\"media_id\":\"1\",\"english_title\":\"Reading\"}"));
        SimpleGallery unknown = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":182,\"media_id\":\"1\",\"english_title\":\"Unknown\"}"));
        TextView progress = card.findViewById(R.id.gallery_reading_progress);

        badge.bind(known);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 16, 16));
        badge.bind(unknown);
        assertEquals(View.GONE, progress.getVisibility());
        awaitProgress(card, null);
        assertNull(progress.getContentDescription());
        badge.bind(reading);
        awaitProgress(card, "3/?");
        int width = Math.round(116 * activity.getResources().getDisplayMetrics().density);
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        assertTrue(progress.getWidth() >= Math.round(36 * activity.getResources().getDisplayMetrics().density));
        assertEquals("3/?", progress.getText().toString());
        assertEquals(activity.getString(R.string.state_reading_page_unknown, 3), progress.getContentDescription());
    }

    @Test
    public void narrowCardKeepsLargeProgressAndIconsInsideTheStateStrip() throws Exception {
        android.content.res.Configuration configuration = new android.content.res.Configuration(
            activity.getResources().getConfiguration());
        configuration.fontScale = 1.5f;
        activity.getResources().updateConfiguration(configuration, activity.getResources().getDisplayMetrics());
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        Queries.ReadingProgressTable.insert(114, new ReadingPosition(9999, 0));
        database.getWritableDatabase().execSQL("INSERT INTO Favorite VALUES (114, 1)");
        database.getWritableDatabase().execSQL("INSERT INTO Status VALUES ('Reading later', 12345)");
        database.getWritableDatabase().execSQL("INSERT INTO StatusManga VALUES (114, 'Reading later', 1)");
        new GalleryStateBadge(card).bind(gallery(114, "{\"num_pages\":10000}"));
        awaitProgress(card, "9999/10000");
        int width = Math.round(104 * activity.getResources().getDisplayMetrics().density);
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        shadowOf(Looper.getMainLooper()).idle();
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        View strip = card.findViewById(R.id.gallery_state);
        for (int id : new int[]{R.id.gallery_favorite, R.id.gallery_online_favorite,
            R.id.gallery_local_files, R.id.gallery_reading_progress}) {
            View child = card.findViewById(id);
            assertTrue(child.getLeft() >= 0);
            assertTrue(child.getRight() <= strip.getWidth());
            assertTrue(child.getBottom() <= strip.getHeight());
        }
        TextView progress = card.findViewById(R.id.gallery_reading_progress);
        TextView status = card.findViewById(R.id.gallery_custom_status);
        assertEquals(View.VISIBLE, status.getVisibility());
        assertEquals(progress.getTop(), status.getTop());
        assertEquals(progress.getHeight(), status.getHeight());
        assertTrue(status.getRight() <= progress.getLeft());
        assertEquals(1, progress.getMaxLines());
        assertEquals(15f, progress.getTextSize(), 0f);
        assertTrue(progress.getHeight() <= Math.round(48 * activity.getResources().getDisplayMetrics().density));
        View cover = card.findViewById(R.id.gallery_cover);
        assertTrue(card.findViewById(R.id.title).getTop() >= cover.getBottom());
        assertTrue(progress.getBottom() <= card.findViewById(R.id.gallery_favorite).getTop());
        assertTrue(progress.getRight() <= strip.getWidth());
        assertTrue(card.findViewById(R.id.gallery_favorite).getRight()
            <= card.findViewById(R.id.gallery_local_files).getLeft());
        assertTrue(card.findViewById(R.id.gallery_online_favorite).getLeft()
            >= card.findViewById(R.id.gallery_favorite).getLeft());
        assertTrue(card.findViewById(R.id.gallery_online_favorite).getRight()
            <= card.findViewById(R.id.gallery_favorite).getRight());
        assertEquals(activity.getString(R.string.state_reading_page_total, 9999, 10000), progress.getContentDescription());
    }

    @Test
    public void downloadRetryDetailShowsThePersistedEarliestRetryTime() {
        GalleryDownloaderV2 downloader = new GalleryDownloaderV2(activity, "Retry", null, 190);
        long deadline = System.currentTimeMillis() + 60_000;
        org.robolectric.util.ReflectionHelpers.setField(downloader, "status",
            GalleryDownloaderV2.Status.NOT_STARTED);
        org.robolectric.util.ReflectionHelpers.setField(downloader, "retryAt", deadline);

        String expectedTime = com.theskyc.nreader.utility.LocalizedDateTime.formatDeadline(activity, deadline);
        assertEquals(activity.getString(R.string.download_waiting_retry_until, expectedTime),
            GalleryCardActions.retryDetail(activity, downloader));
    }

    @Test
    public void unreadCardShowsOriginalPageTotalWithoutChangingReadingPosition() throws Exception {
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        new GalleryStateBadge(card).bind(gallery(115, "{\"num_pages\":16}"));
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 16, 16));
        assertNull(Queries.ReadingProgressTable.fromId(115));
        TextView title = card.findViewById(R.id.title);
        assertEquals(2, title.getMaxLines());
    }

    @Test
    public void topCoverBadgesAlignOnWideCardsAndCanAppearIndependently() throws Exception {
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        GalleryStateBadge badge = new GalleryStateBadge(card);
        database.getWritableDatabase().execSQL("INSERT INTO Status VALUES ('Reading later', 12345)");
        database.getWritableDatabase().execSQL("INSERT INTO StatusManga VALUES (116, 'Reading later', 1)");
        database.getWritableDatabase().execSQL("INSERT INTO StatusManga VALUES (117, 'Reading later', 2)");
        TextView status = card.findViewById(R.id.gallery_custom_status);
        TextView progress = card.findViewById(R.id.gallery_reading_progress);
        String pageTotal = activity.getResources().getQuantityString(R.plurals.page_count_format, 28, 28);
        int width = Math.round(220 * activity.getResources().getDisplayMetrics().density);
        int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);

        badge.bind(gallery(116, "{\"num_pages\":28}"));
        awaitProgress(card, pageTotal);
        card.measure(widthSpec, heightSpec);
        card.layout(0, 0, width, card.getMeasuredHeight());
        int top = status.getTop();
        int height = status.getHeight();
        assertEquals(View.VISIBLE, status.getVisibility());
        assertTrue(height > 0);
        assertEquals(top, progress.getTop());
        assertEquals(height, progress.getHeight());

        status.setMinHeight(height + 8);
        card.measure(widthSpec, heightSpec);
        card.layout(0, 0, width, card.getMeasuredHeight());
        assertEquals(height + 8, status.getHeight());
        assertEquals(status.getHeight(), progress.getHeight());
        status.setMinHeight(0);

        badge.bind(gallery(117, "{}"));
        awaitProgress(card, null);
        card.measure(widthSpec, heightSpec);
        card.layout(0, 0, width, card.getMeasuredHeight());
        assertEquals(View.VISIBLE, status.getVisibility());
        assertEquals(top, status.getTop());
        assertEquals(height, status.getHeight());

        badge.bind(gallery(118, "{\"num_pages\":28}"));
        awaitProgress(card, pageTotal);
        card.measure(widthSpec, heightSpec);
        card.layout(0, 0, width, card.getMeasuredHeight());
        assertEquals(View.GONE, status.getVisibility());
        assertEquals(top, progress.getTop());
        assertEquals(height, progress.getHeight());
    }

    @Test
    public void onlineFavoriteActionRequiresValidatedApiKeyAndKeepsLocalFavoriteIndependent() throws Exception {
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":123,\"media_id\":\"1\",\"english_title\":\"Favorite state\",\"num_pages\":4}"));
        GalleryStateBadge badge = new GalleryStateBadge(card);
        badge.bind(gallery);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 4, 4));
        View local = card.findViewById(R.id.gallery_favorite);
        View online = card.findViewById(R.id.gallery_online_favorite);
        assertEquals(View.INVISIBLE, online.getVisibility());

        AuthStore.saveApiKey(activity, "synthetic-test-key", true);
        badge.bind(gallery);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 4, 4));
        assertEquals(View.VISIBLE, online.getVisibility());
        assertFalse(online.isClickable());
        assertFalse(online.isSelected());
        assertTrue(online.getTranslationY() > 0);
        assertEquals(.55f, online.getAlpha(), .001f);
        assertEquals(activity.getString(R.string.cover_online_favorite_unknown),
            androidx.core.view.ViewCompat.getStateDescription(local));
        OnlineFavoriteClient.rememberState(activity, 123, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(activity.getString(R.string.cover_online_favorite_unselected),
            androidx.core.view.ViewCompat.getStateDescription(local));
        assertEquals(1f, online.getAlpha(), .001f);
        OnlineFavoriteClient.rememberState(activity, 123, true);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(activity.getString(R.string.cover_online_favorite_selected),
            androidx.core.view.ViewCompat.getStateDescription(local));
        OnlineFavoriteClient.rememberState(activity, 123, false);
        shadowOf(Looper.getMainLooper()).idle();
        local.performClick();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!Queries.FavoriteTable.isFavorite(123) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue(Queries.FavoriteTable.isFavorite(123));
        assertEquals(View.VISIBLE, online.getVisibility());
        assertFalse(online.isSelected());
    }

    @Test
    public void favoriteOverlayDoesNotInterceptPrimaryTouch() throws Exception {
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":124,\"media_id\":\"1\",\"english_title\":\"Touch zones\",\"num_pages\":2}"));
        activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
            .putString(activity.getString(R.string.preference_key_favorite_action_mode), "local").apply();
        AuthStore.saveApiKey(activity, "touch-zone-test-key", true);
        new GalleryStateBadge(card).bind(gallery);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
        int width = Math.round(240 * activity.getResources().getDisplayMetrics().density);
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        View online = card.findViewById(R.id.gallery_online_favorite);
        View favorite = card.findViewById(R.id.gallery_favorite);
        assertEquals(View.VISIBLE, online.getVisibility());
        assertFalse(online.isClickable());

        long downTime = android.os.SystemClock.uptimeMillis();
        float x = favorite.getWidth() / 2f;
        float y = favorite.getHeight() / 2f;
        android.view.MotionEvent down = android.view.MotionEvent.obtain(downTime, downTime,
            android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        android.view.MotionEvent up = android.view.MotionEvent.obtain(downTime, downTime + 20,
            android.view.MotionEvent.ACTION_UP, x, y, 0);
        try {
            favorite.dispatchTouchEvent(down);
            favorite.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!Queries.FavoriteTable.isFavorite(124) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue(Queries.FavoriteTable.isFavorite(124));
    }

    @Test
    public void starPrimaryDisplaysBothStatesAndLongPressChangesLocalFavorite() throws Exception {
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":126,\"media_id\":\"1\",\"english_title\":\"Star primary\",\"num_pages\":2}"));
        activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
            .putString(activity.getString(R.string.preference_key_favorite_action_mode), "online").apply();
        AuthStore.saveApiKey(activity, "star-primary-test-key", true);
        OnlineFavoriteClient.rememberState(activity, 126, true);
        GalleryStateBadge badge = new GalleryStateBadge(card);
        badge.bind(gallery);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
        View primary = card.findViewById(R.id.gallery_favorite);
        View secondary = card.findViewById(R.id.gallery_online_favorite);
        assertTrue(primary.isSelected());
        assertFalse(secondary.isSelected());
        assertTrue(secondary.getTranslationY() > 0);
        assertEquals(activity.getString(R.string.cover_online_favorite_remove), primary.getContentDescription());
        assertEquals(activity.getString(R.string.cover_local_favorite_unselected),
            androidx.core.view.ViewCompat.getStateDescription(primary));
        assertTrue(primary.performLongClick());
        String selected = activity.getString(R.string.cover_local_favorite_selected);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (selected.equals(androidx.core.view.ViewCompat.getStateDescription(primary))) break;
            Thread.sleep(10);
        }
        assertEquals(selected, androidx.core.view.ViewCompat.getStateDescription(primary));
        assertTrue(Queries.FavoriteTable.isFavorite(126));
        assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(activity, 126));

        AuthStore.clear(activity);
        badge.bind(gallery);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
        assertEquals(View.INVISIBLE, secondary.getVisibility());
        assertNull(androidx.core.view.ViewCompat.getStateDescription(primary));
        assertEquals(activity.getString(R.string.cover_remove_favorite), primary.getContentDescription());
    }

    @Test
    public void secondaryFavoriteScalesWithCardWidth() {
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        new GalleryStateBadge(card);
        float density = activity.getResources().getDisplayMetrics().density;
        View secondary = card.findViewById(R.id.gallery_online_favorite);
        for (int width : new int[]{116, 180}) {
            int pixels = Math.round(width * density);
            card.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
            assertEquals(width == 116 ? 1f : 14f / 12f, secondary.getScaleX(), .001f);
            assertEquals(secondary.getScaleX(), secondary.getScaleY(), .001f);
            assertEquals((width == 116 ? 6 : 9) * density, secondary.getTranslationX(), .001f);
            assertEquals(secondary.getTranslationX(), secondary.getTranslationY(), .001f);
        }
    }

    @Test
    public void heartBadgeUsesSmallerScaleThanStarBadgeAcrossCardWidths() throws Exception {
        AuthStore.saveApiKey(activity, "badge-scale-test-key", true);
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        GalleryStateBadge badge = new GalleryStateBadge(card);
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":132,\"media_id\":\"1\",\"english_title\":\"Badge scale\",\"num_pages\":2}"));
        View secondary = card.findViewById(R.id.gallery_online_favorite);
        float density = activity.getResources().getDisplayMetrics().density;
        for (int width : new int[]{116, 145, 180}) {
            int pixels = Math.round(width * density);
            card.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
            for (String mode : new String[]{"online", "local"}) {
                activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
                    .putString(activity.getString(R.string.preference_key_favorite_action_mode), mode).apply();
                badge.bind(gallery);
                awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
                card.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
                float expected = "online".equals(mode) ? (width <= 160 ? 8f : 11f) / 12f
                    : (width <= 140 ? 1f : 14f / 12f);
                assertEquals(expected, secondary.getScaleX(), .001f);
                assertEquals(expected, secondary.getScaleY(), .001f);
                int padding = Math.round(16 * density);
                assertEquals(padding, card.findViewById(R.id.gallery_favorite).getPaddingLeft());
            }
        }
    }

    @Test
    public void secondaryFavoriteKeepsItsSizeBeforeStateLoads() throws Exception {
        AuthStore.saveApiKey(activity, "layout-test-key", true);
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        GalleryStateBadge badge = new GalleryStateBadge(card);
        int width = Math.round(116 * activity.getResources().getDisplayMetrics().density);
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        View secondary = card.findViewById(R.id.gallery_online_favorite);
        assertEquals(View.INVISIBLE, secondary.getVisibility());
        assertTrue(secondary.getWidth() > 0);
        badge.bind(SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":131,\"media_id\":\"1\",\"english_title\":\"Layout test\",\"num_pages\":2}")));
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
        assertEquals(View.VISIBLE, secondary.getVisibility());
        assertTrue(secondary.getWidth() > 0);
    }

    @Test
    public void downloadedGalleryWithIdShowsBothFavoriteStatesInEitherMode() throws Exception {
        AuthStore.saveApiKey(activity, "local-card-test-key", true);
        LocalGallery local = gallery(129, "{\"num_pages\":1}");
        OnlineFavoriteClient.rememberState(activity, 129, true);
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        GalleryStateBadge badge = new GalleryStateBadge(card);
        for (String mode : new String[]{"local", "online"}) {
            activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
                .putString(activity.getString(R.string.preference_key_favorite_action_mode), mode).apply();
            badge.bind(local);
            awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 1, 1));
            View primary = card.findViewById(R.id.gallery_favorite);
            View secondary = card.findViewById(R.id.gallery_online_favorite);
            assertEquals(View.VISIBLE, secondary.getVisibility());
            assertTrue(secondary.getTranslationY() > 0);
            assertEquals("online".equals(mode), primary.isSelected());
            assertEquals("local".equals(mode), secondary.isSelected());
        }
    }

    @Test
    public void downloadedGalleryCanChangeOnlineFavoriteWithoutChangingLocalFavorite() throws Exception {
        AuthStore.saveApiKey(activity, "local-online-action-key", true);
        activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
            .putString(activity.getString(R.string.preference_key_favorite_action_mode), "local").apply();
        LocalGallery local = gallery(130, "{\"num_pages\":1}");
        OnlineFavoriteClient.rememberState(activity, 130, false);
        okhttp3.OkHttpClient previous = Global.client;
        try {
            Global.client = new okhttp3.OkHttpClient.Builder()
                .addInterceptor(new com.theskyc.nreader.settings.ApiAuthInterceptor(activity))
                .addInterceptor(chain -> new okhttp3.Response.Builder().request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                    .body(okhttp3.ResponseBody.create("{\"favorited\":true}", null)).build()).build();
            View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
            activity.setContentView(card);
            new GalleryStateBadge(card).bind(local);
            awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 1, 1));
            assertTrue(card.findViewById(R.id.gallery_favorite).performLongClick());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!Boolean.TRUE.equals(OnlineFavoriteClient.cachedState(activity, 130)) && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(activity, 130));
            assertFalse(Queries.FavoriteTable.isFavorite(130));
        } finally {
            Global.client = previous;
        }
    }

    @Test
    public void galleryMenuChecksOnlineFavoriteAndClosesAfterAConfirmedChange() throws Exception {
        AuthStore.saveApiKey(activity, "menu-lookup-test-key", true);
        activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
            .putString(activity.getString(R.string.preference_key_favorite_action_mode), "local").apply();
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":8135,\"media_id\":\"1\",\"english_title\":\"Favorite lookup\",\"num_pages\":2}"));
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        new GalleryStateBadge(card).bind(gallery);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
        View badge = card.findViewById(R.id.gallery_online_favorite);
        assertFalse(badge.isSelected());

        List<String> requests = new CopyOnWriteArrayList<>();
        AtomicBoolean favorited = new AtomicBoolean(true);
        OkHttpClient previous = Global.client;
        Global.client = new OkHttpClient.Builder()
            .addInterceptor(new ApiAuthInterceptor(activity))
            .addInterceptor(chain -> {
                String method = chain.request().method();
                requests.add(method);
                boolean failFirst = requests.size() == 1;
                if ("DELETE".equals(method)) favorited.set(false);
                if ("POST".equals(method)) favorited.set(true);
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(failFirst ? 500 : 200).message(failFirst ? "Error" : "OK")
                    .body(ResponseBody.create(failFirst ? "{}" : "{\"favorited\":" + favorited.get() + "}", null)).build();
            }).build();
        try {
            GalleryActionSheet.bind(card, gallery);
            assertTrue(card.performLongClick());
            ContextActionSheet menu = (ContextActionSheet) ShadowDialog.getLatestDialog();
            TextView online = lastAction(menu);
            assertEquals(activity.getString(R.string.context_online_favorites_checking), online.getText());
            assertFalse(online.isEnabled());

            awaitMenuAction(online, R.string.context_online_favorites);
            assertNull(OnlineFavoriteClient.cachedState(activity, gallery.getId()));
            assertTrue(online.performClick());
            awaitMenuAction(online, R.string.cover_online_favorite_remove);
            assertTrue(menu.isShowing());
            assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(activity, gallery.getId()));
            assertTrue(badge.isSelected());
            menu.dismiss();

            assertTrue(card.performLongClick());
            ContextActionSheet reopened = (ContextActionSheet) ShadowDialog.getLatestDialog();
            assertEquals(activity.getString(R.string.cover_online_favorite_remove), lastAction(reopened).getText());
            assertTrue(lastAction(reopened).isEnabled());
            assertEquals(List.of("GET", "GET"), requests);

            assertTrue(lastAction(reopened).performClick());
            awaitMenuDismissal(reopened);
            assertEquals(Boolean.FALSE, OnlineFavoriteClient.cachedState(activity, gallery.getId()));
            assertFalse(badge.isSelected());

            assertTrue(card.performLongClick());
            ContextActionSheet addMenu = (ContextActionSheet) ShadowDialog.getLatestDialog();
            assertEquals(activity.getString(R.string.cover_online_favorite_add), lastAction(addMenu).getText());
            assertTrue(lastAction(addMenu).performClick());
            awaitMenuDismissal(addMenu);
            assertEquals(Boolean.TRUE, OnlineFavoriteClient.cachedState(activity, gallery.getId()));
            assertTrue(badge.isSelected());
            assertEquals(List.of("GET", "GET", "GET", "DELETE", "GET", "POST"), requests);
        } finally {
            GalleryActionSheet.clear(card);
            Global.client = previous;
        }
    }

    private static TextView lastAction(ContextActionSheet menu) {
        ViewGroup actions = menu.findViewById(R.id.sheet_actions);
        return (TextView) actions.getChildAt(actions.getChildCount() - 1);
    }

    private void awaitMenuAction(TextView action, int label) throws InterruptedException {
        String expected = activity.getString(label);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (action.isEnabled() && expected.contentEquals(action.getText())) return;
            Thread.sleep(10);
        }
        assertEquals(expected, action.getText().toString());
        assertTrue(action.isEnabled());
    }

    private static void awaitMenuDismissal(ContextActionSheet menu) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (menu.isShowing() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (menu.isShowing()) Thread.sleep(10);
        }
        assertFalse(menu.isShowing());
    }

    @Test
    public void onlineChangesRefreshVisibleCopiesAndReattachedCards() throws Exception {
        activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
            .putString(activity.getString(R.string.preference_key_favorite_action_mode), "local").apply();
        AuthStore.saveApiKey(activity, "observer-test-key", true);
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":127,\"media_id\":\"1\",\"english_title\":\"Duplicate card\",\"num_pages\":2}"));
        android.widget.LinearLayout container = new android.widget.LinearLayout(activity);
        View first = LayoutInflater.from(activity).inflate(R.layout.entry_layout, container, false);
        View second = LayoutInflater.from(activity).inflate(R.layout.entry_layout, container, false);
        GalleryStateBadge firstBadge = new GalleryStateBadge(first);
        GalleryStateBadge secondBadge = new GalleryStateBadge(second);
        container.addView(first);
        container.addView(second);
        activity.setContentView(container);
        firstBadge.bind(gallery);
        secondBadge.bind(gallery);
        awaitProgress(first, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
        awaitProgress(second, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
        View firstStar = first.findViewById(R.id.gallery_online_favorite);
        View secondStar = second.findViewById(R.id.gallery_online_favorite);
        OnlineFavoriteClient.rememberState(activity, 127, true);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(firstStar.isSelected());
        assertTrue(secondStar.isSelected());

        container.removeView(second);
        OnlineFavoriteClient.rememberState(activity, 127, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(firstStar.isSelected());
        assertTrue(secondStar.isSelected());
        container.addView(second);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (secondStar.isSelected() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertFalse(secondStar.isSelected());

        OnlineFavoriteClient.rememberState(activity, 127, true);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(firstStar.isSelected());
        assertTrue(secondStar.isSelected());
        AuthStore.saveApiKey(activity, "another-observer-key", true);
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(firstStar.isSelected());
        assertFalse(secondStar.isSelected());
        OnlineFavoriteClient.rememberState(activity, 127, true);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(firstStar.isSelected());
        AuthStore.setApiKeyValidation(activity, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(View.INVISIBLE, firstStar.getVisibility());
        assertEquals(View.INVISIBLE, secondStar.getVisibility());
        AuthStore.saveApiKey(activity, "third-observer-key", true);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(View.VISIBLE, firstStar.getVisibility());
        assertFalse(firstStar.isSelected());
        AuthStore.clear(activity);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(View.INVISIBLE, firstStar.getVisibility());
    }

    @Test
    public void evictedOnlineStateReturnsVisibleCardToUnknown() throws Exception {
        activity.getSharedPreferences("Settings", Activity.MODE_PRIVATE).edit()
            .putString(activity.getString(R.string.preference_key_favorite_action_mode), "local").apply();
        AuthStore.saveApiKey(activity, "eviction-test-key", true);
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":128,\"media_id\":\"1\",\"english_title\":\"Evicted card\",\"num_pages\":2}"));
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        new GalleryStateBadge(card).bind(gallery);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 2, 2));
        View star = card.findViewById(R.id.gallery_online_favorite);
        OnlineFavoriteClient.rememberState(activity, 128, true);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(star.isSelected());
        for (int id = 1000; id < 1512; id++) OnlineFavoriteClient.rememberState(activity, id, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(OnlineFavoriteClient.cachedState(activity, 128));
        assertFalse(star.isSelected());
    }

    @Test
    public void absentOnlineFavoriteFieldRemainsUnknownAcrossParcelTransfer() throws Exception {
        Gallery gallery = new Gallery(activity,
            "{\"id\":125,\"num_pages\":2,\"title\":{\"pretty\":\"Unknown favorite\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},"
                + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1},"
                + "{\"path\":\"galleries/1/2.png\",\"width\":1,\"height\":1}]}", null, (Boolean) null);
        android.os.Parcel parcel = android.os.Parcel.obtain();
        try {
            gallery.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            Gallery restored = Gallery.CREATOR.createFromParcel(parcel);
            assertNull(restored.isOnlineFavorite());
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void listCardPreservesOriginalTotalAcrossParcelTransfer() throws Exception {
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":116,\"media_id\":\"1\",\"english_title\":\"List test\",\"num_pages\":180}"));
        assertEquals(180, gallery.getPageCount());
        Parcel parcel = Parcel.obtain();
        try {
            gallery.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            assertEquals(180, SimpleGallery.CREATOR.createFromParcel(parcel).getPageCount());
        } finally {
            parcel.recycle();
        }
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        new GalleryStateBadge(card).bind(gallery);
        awaitProgress(card, activity.getResources().getQuantityString(R.plurals.page_count_format, 180, 180));
    }

    @Test
    public void relatedGalleryPrefersFullCreditsOverCachedTagIds() throws Exception {
        SimpleGallery related = SimpleGallery.fromV2ListItem(activity, new JSONObject(
            "{\"id\":122,\"media_id\":\"1\",\"english_title\":\"Related test\","
                + "\"tag_ids\":[999],\"tags\":["
                + "{\"id\":901,\"name\":\"Circle from response\",\"type\":\"group\"},"
                + "{\"id\":902,\"name\":\"Artist from response\",\"type\":\"artist\"}]}"));
        assertEquals(1, related.getTags().getCount(TagType.GROUP));
        assertEquals("Circle from response", related.getTags().getTag(TagType.GROUP, 0).getName());
        assertEquals(1, related.getTags().getCount(TagType.ARTIST));
        assertEquals("Artist from response", related.getTags().getTag(TagType.ARTIST, 0).getName());
        Parcel parcel = Parcel.obtain();
        try {
            related.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            SimpleGallery restored = SimpleGallery.CREATOR.createFromParcel(parcel);
            assertEquals(1, restored.getTags().getCount(TagType.GROUP));
            assertEquals(1, restored.getTagIds().size());
            assertEquals(Integer.valueOf(999), restored.getTagIds().get(0));
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void favoriteMutationFinishesAfterItsCardIsRecycled() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":117,\"num_pages\":1,\"title\":{\"pretty\":\"Favorite test\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        Queries.GalleryTable.insert(gallery);
        View card = LayoutInflater.from(activity).inflate(R.layout.entry_layout, null);
        activity.setContentView(card);
        AtomicBoolean callback = new AtomicBoolean();
        GalleryCardActions.favorite(card, gallery.toSimpleGallery(), false, () -> false, () -> callback.set(true));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!Queries.FavoriteTable.isFavorite(117) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue(Queries.FavoriteTable.isFavorite(117));
        assertEquals(1, Queries.GalleryTable.galleryFromId(activity, 117).getPageCount());
        assertFalse(callback.get());
    }

    @Test
    public void favoriteChangesUpdateStateWithoutSuccessFeedback() throws Exception {
        Gallery gallery = new Gallery(null, "{\"id\":118,\"num_pages\":1,\"title\":{\"pretty\":\"Undo test\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        Queries.FavoriteTable.addFavorite(gallery);
        try (ActivityController<FeedbackActivity> feedbackController =
                 Robolectric.buildActivity(FeedbackActivity.class).create()) {
            FeedbackActivity feedbackActivity = feedbackController.get();
            View card = LayoutInflater.from(feedbackActivity).inflate(R.layout.entry_layout, null);
            feedbackActivity.setContentView(card);
            feedbackController.start().resume().visible();
            AtomicBoolean callback = new AtomicBoolean();
            GalleryCardActions.favorite(card, gallery, true, () -> true, () -> callback.set(true));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!callback.get() && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            assertTrue(callback.get());
            assertFalse(Queries.FavoriteTable.isFavorite(118));
            assertNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                feedbackActivity.findViewById(android.R.id.content), feedbackActivity.getString(R.string.cover_favorite_removed)));
            callback.set(false);
            GalleryCardActions.favorite(card, gallery, false, () -> true, () -> callback.set(true));
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!callback.get() && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            assertTrue(callback.get());
            assertTrue(Queries.FavoriteTable.isFavorite(118));
            assertNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                feedbackActivity.findViewById(android.R.id.content), feedbackActivity.getString(R.string.cover_favorite_added)));
        }
    }

    public static class FeedbackActivity extends GeneralActivity { }

    @Test
    public void galleryGridLimitsColumnsToKeepActionTargetsSeparate() {
        RecyclerView recycler = new RecyclerView(activity);
        CustomGridLayoutManager manager = new CustomGridLayoutManager(activity, 4);
        recycler.setLayoutManager(manager);
        recycler.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                return new RecyclerView.ViewHolder(LayoutInflater.from(activity).inflate(R.layout.entry_layout, parent, false)) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {}
            @Override public int getItemCount() { return 4; }
        });
        GenericAdapter.prepareGalleryGrid(recycler);
        activity.setContentView(recycler);
        float density = activity.getResources().getDisplayMetrics().density;
        for (int width : new int[]{390, 600}) {
            int pixels = Math.round(width * density);
            recycler.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.round(900 * density), View.MeasureSpec.EXACTLY));
            recycler.layout(0, 0, pixels, Math.round(900 * density));
            assertEquals(width == 390 ? 3 : 4, manager.getSpanCount());
            View card = recycler.getChildAt(0);
            assertTrue(card.findViewById(R.id.gallery_favorite).getRight()
                + Math.round(8 * density) <= card.findViewById(R.id.gallery_local_files).getLeft());
        }
    }

    private void awaitDownloadBadge(ImageButton button, int label) throws InterruptedException {
        String expected = activity.getString(label);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (button.getVisibility() == View.VISIBLE
                && expected.equals(button.getContentDescription())) return;
            Thread.sleep(10);
        }
        assertEquals(expected, button.getContentDescription());
        assertEquals(View.VISIBLE, button.getVisibility());
    }

    private void awaitProgress(View card, String expected) throws Exception {
        TextView progress = card.findViewById(R.id.gallery_reading_progress);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (card.findViewById(R.id.gallery_state).getVisibility() == View.VISIBLE
                && (expected == null ? progress.getVisibility() == View.GONE
                    : expected.contentEquals(progress.getText()))) return;
            Thread.sleep(10);
        }
        fail("Expected progress " + expected + ", got " + progress.getText());
    }
}
