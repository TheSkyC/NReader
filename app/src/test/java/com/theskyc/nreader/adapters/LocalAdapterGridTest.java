// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.theskyc.nreader.LocalActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.classes.MultichoiceAdapter;
import com.theskyc.nreader.components.widgets.CustomGridLayoutManager;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Collections;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class LocalAdapterGridTest {
    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void bindingAndSelectingPreserveSharedCardMargins() throws Exception {
        LocalActivity activity = Robolectric.buildActivity(LocalActivity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        Global.initFromShared(activity);
        LocalGallery gallery = new LocalGallery(temporaryFolder.newFolder("download"), true);
        try (DatabaseHelper database = new DatabaseHelper(activity)) {
            database.getWritableDatabase();
            assertSelectionMargins(activity, gallery);
        } finally {
            Queries.setDb(null);
        }
    }

    private void assertSelectionMargins(LocalActivity activity, LocalGallery gallery) {
        LocalAdapter adapter = new LocalAdapter(activity, new ArrayList<>(Collections.singletonList(gallery)));
        try {
            RecyclerView parent = new RecyclerView(activity);
            parent.setLayoutManager(new CustomGridLayoutManager(activity, 2));
            MultichoiceAdapter.MultichoiceViewHolder<LocalAdapter.ViewHolder> holder =
                adapter.createViewHolder(parent, 0);
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) holder.itemView.getLayoutParams();
            int top = margins.topMargin;
            int bottom = margins.bottomMargin;
            assertTrue(top > 0);
            assertTrue(bottom > 0);
            adapter.bindViewHolder(holder, 0);
            assertEquals(top, margins.topMargin);
            assertEquals(bottom, margins.bottomMargin);
            assertEquals(View.VISIBLE, holder.itemView.getVisibility());
            View overlay = (View) holder.itemView.findViewById(R.id.censor).getParent();
            assertEquals(View.GONE, overlay.getVisibility());

            adapter.selectAll();
            adapter.bindViewHolder(holder, 0);
            assertEquals(top, margins.topMargin);
            assertEquals(bottom, margins.bottomMargin);
            assertEquals(View.VISIBLE, overlay.getVisibility());
        } finally {
            adapter.removeObserver();
        }
    }

    @Test
    public void localAndTaskRowsUseTheSameCoverCardForWidthFallback() {
        LocalActivity activity = Robolectric.buildActivity(LocalActivity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        Global.initFromShared(activity);
        LocalAdapter adapter = new LocalAdapter(activity, new ArrayList<>());
        try {
            RecyclerView parent = new RecyclerView(activity);
            parent.setLayoutManager(new CustomGridLayoutManager(activity, 2));
            for (int type : new int[]{0, 1}) {
                MultichoiceAdapter.MultichoiceViewHolder<LocalAdapter.ViewHolder> holder = adapter.onCreateViewHolder(parent, type);
                View card = holder.itemView;
                assertTrue(card.findViewById(R.id.gallery_cover) instanceof MaterialCardView);
                assertNotNull(card.findViewById(R.id.gallery_favorite));
                assertNotNull(card.findViewById(R.id.gallery_local_files));
                assertNotNull(card.findViewById(R.id.gallery_download_progress));
                assertNotNull(card.findViewById(R.id.censor));
                assertNull(card.findViewById(R.id.cancelButton));
                assertNull(findDescription(card, activity.getString(R.string.context_gallery_actions)));
            }
        } finally {
            adapter.removeObserver();
        }
    }

    private static View findDescription(View view, String description) {
        if (description.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription()))
            return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = findDescription(group.getChildAt(index), description);
                if (found != null) return found;
            }
        }
        return null;
    }
}
