package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import android.os.Parcel;

import com.theskyc.nreader.api.BlockingPolicy;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class BlockingRulesTest {
    private SQLiteDatabase database;
    private final Tag rain = new Tag("rain", 0, 42, TagType.TAG, TagStatus.AVOIDED);

    @Before public void openDatabase() {
        database = SQLiteDatabase.create(null);
        Queries.TagTable.createTables(database);
        Queries.setDb(database);
    }

    @After public void closeDatabase() {
        Queries.setDb(null);
        database.close();
    }

    @Test public void existingIgnoreDefaultsToQueryAndExplicitActionsSurviveStatusReapplication() {
        assertTrue(Queries.TagTable.storeRule(rain, TagStatus.AVOIDED));
        assertEquals(BlockingRules.Action.QUERY, BlockingRules.read(null).get(0).action());
        assertTrue(Queries.TagTable.storeRule(rain, TagStatus.AVOIDED, BlockingRules.Action.BLUR));
        assertTrue(Queries.TagTable.storeRule(rain, TagStatus.AVOIDED));
        assertEquals(BlockingRules.Action.BLUR, BlockingRules.read(null).get(0).action());
        assertTrue(Queries.TagTable.storeRule(rain, TagStatus.ACCEPTED));
        assertTrue(BlockingRules.read(null).isEmpty());
    }

    @Test public void accountRemovalOnlyPrunesOverridesForThatAccount() {
        Queries.TagTable.replaceOnlineTags(Collections.singletonList(rain), "first");
        assertTrue(BlockingRules.storeAccountOverride(database, "first", rain, BlockingRules.Action.BLUR));
        assertTrue(BlockingRules.storeAccountOverride(database, "second", rain, BlockingRules.Action.HIDE));
        Queries.TagTable.replaceOnlineTags(Collections.emptyList(), "first");
        assertTrue(BlockingRules.readTagActions(database, "first").isEmpty());
        assertEquals(BlockingRules.Action.HIDE, BlockingRules.readTagActions(database, "second").get(rain.getId()));
    }

    @Test public void keywordRulesUseLiteralNormalizedIdentity() {
        assertTrue(BlockingRules.storeKeyword(database, null, "  Rain + Night  ", BlockingRules.Action.HIDE));
        assertFalse(BlockingRules.storeKeyword(database, null, "rain + night", BlockingRules.Action.BLUR));
        assertFalse(BlockingRules.storeKeyword(database, null, "Rain", BlockingRules.Action.QUERY));
        assertEquals("Rain + Night", BlockingRules.read(null).get(0).keyword);
        assertEquals(1, BlockingRules.removeKeyword(database, "rain + night"));
    }

    @Test public void matchesOriginalTitlesAndPreservesExplicitTagChoices() throws Exception {
        assertTrue(Queries.TagTable.storeRule(rain, TagStatus.AVOIDED, BlockingRules.Action.BLUR));
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(null, new JSONObject(
            "{\"id\":12,\"media_id\":\"4\",\"english_title\":\"Night\",\"japanese_title\":\"雨の夜\",\"tag_ids\":[42]}"));
        BlockingPolicy policy = BlockingPolicy.read(false, Collections.emptySet());
        assertFalse(policy.hideOrMark(gallery));
        assertTrue(gallery.isCoverBlurred());
        assertFalse(BlockingPolicy.read(false, Collections.singleton(42)).hideOrMark(gallery));
        assertFalse(gallery.isCoverBlurred());
        assertTrue(BlockingRules.storeKeyword(database, null, "雨の夜", BlockingRules.Action.HIDE));
        assertTrue(BlockingPolicy.read(false, Collections.emptySet()).hideOrMark(gallery));
    }

    @Test public void relatedCardKeepsCoverAndOriginalTitlesAcrossParceling() throws Exception {
        assertTrue(BlockingRules.storeKeyword(database, null, "雨の夜", BlockingRules.Action.BLUR));
        BlockingPolicy policy = BlockingPolicy.read(false, Collections.emptySet());
        SimpleGallery gallery = SimpleGallery.fromV2ListItem(null, new JSONObject(
            "{\"id\":12,\"media_id\":\"4\",\"english_title\":\"Night\",\"japanese_title\":\"雨の夜\"}"));
        assertFalse(policy.hideOrMark(gallery));
        Parcel parcel = Parcel.obtain();
        try {
            gallery.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            SimpleGallery restored = SimpleGallery.CREATOR.createFromParcel(parcel);
            assertTrue(restored.isCoverBlurred());
            assertEquals(BlockingRules.Action.BLUR, policy.actionFor(restored));
        } finally {
            parcel.recycle();
        }
    }
}
