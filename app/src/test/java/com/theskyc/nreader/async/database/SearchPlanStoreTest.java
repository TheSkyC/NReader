package com.theskyc.nreader.async.database;

import android.app.Application;
import android.content.ContentValues;

import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.settings.Login;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SearchPlanStoreTest {
    @Test public void popularHomePlanStoresAnEmptyQueryWithItsSortAndPage() {
        InspectorV3 inspector = InspectorV3.savedHomeInspector(RuntimeEnvironment.getApplication(),
            2, SortType.POPULAR_WEEKLY, null);
        ContentValues plan = new ContentValues();
        plan.put("name", "Popular");
        plan.put("pinned", 0);
        SearchPlanStore.setPortableSearch(plan, inspector);
        assertTrue(SearchPlanStore.isValid(plan, false));
        assertEquals("", plan.getAsString("query"));
        assertEquals("popular-week", plan.getAsString("sort"));
        assertEquals(Integer.valueOf(2), plan.getAsInteger("page"));
    }

    @Test public void explicitPinPreservesNewerQueryAndName() {
        try (DatabaseHelper helper = new DatabaseHelper(RuntimeEnvironment.getApplication())) {
            helper.getWritableDatabase();
            ContentValues plan = new ContentValues();
            plan.put("name", "Original");
            plan.put("query", "original");
            plan.put("sort", "");
            plan.put("page", 1);
            plan.put("pinned", 0);
            long id = SearchPlanStore.insert(plan);
            plan.put("name", "Updated");
            plan.put("query", "updated");
            assertTrue(SearchPlanStore.update(id, plan));
            assertTrue(SearchPlanStore.setPinned(id, true));
            assertTrue(SearchPlanStore.setPinned(id, true));
            plan.put("name", "Edited after pin");
            assertTrue(SearchPlanStore.updateEditable(id, plan));
            ContentValues saved = SearchPlanStore.list().stream()
                .filter(row -> row.getAsLong("id") == id).findFirst().get();
            assertEquals("Edited after pin", saved.getAsString("name"));
            assertEquals("updated", saved.getAsString("query"));
            assertEquals(Integer.valueOf(1), saved.getAsInteger("pinned"));
            long generation = Login.onlineTagsRestoreGeneration();
            Login.beginOnlineTagsRestore();
            Login.endOnlineTagsRestore();
            assertFalse(SearchPlanStore.writeIfCurrent(generation, () -> SearchPlanStore.setPinned(id, false)));
            assertEquals(Integer.valueOf(1), SearchPlanStore.list().stream()
                .filter(row -> row.getAsLong("id") == id).findFirst().get().getAsInteger("pinned"));
            assertTrue(SearchPlanStore.delete(id));
            assertFalse(SearchPlanStore.setPinned(id, false));
        }
    }
}
