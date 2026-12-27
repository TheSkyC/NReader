// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.GalleryActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.settings.Global;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryRefreshTest {
    private SimpleGallery gallery(int id, String title) throws Exception {
        return SimpleGallery.fromV2ListItem(null, new JSONObject()
            .put("id", id).put("media_id", "1").put("english_title", title)
            .put("thumbnail", "galleries/1/thumb.jpg").put("num_pages", 10));
    }

    @Test public void anchorUsesGalleryIdentityAfterInsertionAndRemoval() throws Exception {
        List<SimpleGallery> refreshed = Arrays.asList(gallery(9, "New"), gallery(2, "Second"), gallery(1, "First"));
        assertEquals(1, ListAdapter.positionOfGallery(refreshed, 2));
        assertEquals(2, ListAdapter.positionOfGallery(refreshed, 1));
        assertEquals(RecyclerView.NO_POSITION, ListAdapter.positionOfGallery(refreshed, 3));
    }

    @Test public void unchangedResultsDoNotRebindButChangedMetadataDoes() throws Exception {
        Global.initFromShared(RuntimeEnvironment.getApplication());
        try (DatabaseHelper database = new DatabaseHelper(RuntimeEnvironment.getApplication())) {
            database.getWritableDatabase();
            GalleryActivity activity = Robolectric.buildActivity(GalleryActivity.class).get();
            ListAdapter adapter = new ListAdapter(activity);
            final int[] changes = {0};
            adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
                @Override public void onItemRangeChanged(int positionStart, int itemCount) { changes[0] += itemCount; }
            });
            SimpleGallery first = gallery(1, "First");
            SimpleGallery same = gallery(1, "First");
            SimpleGallery changed = gallery(1, "Changed");
            assertTrue(ListAdapter.sameGallery(first, same));
            assertFalse(ListAdapter.sameGallery(first, changed));
            adapter.restartDataset(Collections.<GenericGallery>singletonList(first));
            adapter.restartDataset(Collections.<GenericGallery>singletonList(same));
            assertEquals(0, changes[0]);
            adapter.restartDataset(Collections.<GenericGallery>singletonList(changed));
            assertEquals(1, changes[0]);
            adapter.close();
        }
    }

    @Test public void movedAnchorRetainsItsScreenOffset() throws Exception {
        Global.initFromShared(RuntimeEnvironment.getApplication());
        try (DatabaseHelper database = new DatabaseHelper(RuntimeEnvironment.getApplication())) {
            database.getWritableDatabase();
            GalleryActivity activity = Robolectric.buildActivity(GalleryActivity.class).get();
            activity.setTheme(R.style.AppTheme_Material3);
            RecyclerView recycler = new RecyclerView(activity);
            LinearLayoutManager layout = new LinearLayoutManager(activity);
            recycler.setLayoutManager(layout);
            ListAdapter adapter = new ListAdapter(activity);
            recycler.setAdapter(adapter);
            List<GenericGallery> initial = new ArrayList<>();
            for (int id = 1; id <= 12; id++) initial.add(gallery(id, "Gallery " + id));
            adapter.restartDataset(initial);
            measure(recycler);
            layout.scrollToPositionWithOffset(4, -30);
            measure(recycler);
            View before = layout.findViewByPosition(4);
            int offset = layout.getDecoratedTop(before) - ((RecyclerView.LayoutParams) before.getLayoutParams()).topMargin;
            List<GenericGallery> updated = new ArrayList<>(initial);
            updated.add(0, gallery(13, "New"));
            adapter.restartDataset(updated);
            measure(recycler);
            View after = layout.findViewByPosition(5);
            assertEquals(offset, layout.getDecoratedTop(after)
                - ((RecyclerView.LayoutParams) after.getLayoutParams()).topMargin);
            adapter.close();
        }
    }

    private static void measure(RecyclerView recycler) {
        recycler.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        recycler.layout(0, 0, 600, 800);
    }
}
