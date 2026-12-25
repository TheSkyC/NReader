package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.adapters.HistoryAdapter;
import com.theskyc.nreader.components.views.ContextActionMenu;
import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w280dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SearchHistoryRowTest {
    @Test public void advancedSummaryWrapsWithoutOverlappingTheEditAction() {
        SearchActivity activity = Robolectric.buildActivity(SearchActivity.class).get();
        for (Locale locale : new Locale[]{Locale.ENGLISH, new Locale("ar", "SA")}) {
            Configuration config = new Configuration(activity.getResources().getConfiguration());
            config.setLocale(locale);
            config.setLayoutDirection(locale);
            config.fontScale = 1.5f;
            Context context = activity.createConfigurationContext(config);
            context.setTheme(R.style.AppTheme_Material3);
            View row = LayoutInflater.from(context).inflate(R.layout.entry_history, null, false);
            TextView text = row.findViewById(R.id.text);
            TextView summary = row.findViewById(R.id.summary);
            ImageButton edit = row.findViewById(R.id.edit);
            text.setText("fixture");
            summary.setVisibility(View.VISIBLE);
            summary.setText("artist: example · Included: 2 · Excluded: 1 · Pages 10–20");
            int width = Math.round(280 * context.getResources().getDisplayMetrics().density);
            row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST));
            row.layout(0, 0, width, row.getMeasuredHeight());
            assertEquals(1, text.getLayout().getLineCount());
            assertTrue(text.getLayout().getHeight() <= text.getHeight());
            assertTrue(text.getRight() <= edit.getLeft() || text.getLeft() >= edit.getRight());
            assertTrue(summary.getRight() <= edit.getLeft() || summary.getLeft() >= edit.getRight());
            assertTrue(edit.getHeight() >= Math.round(48 * context.getResources().getDisplayMetrics().density));
        }
    }
}
