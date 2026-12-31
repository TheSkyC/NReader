package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import com.theskyc.nreader.components.views.SearchHistorySummaryView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w280dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SearchHistoryRowTest {
    @Test public void advancedSummaryFitsWithoutOverlappingTheEditAction() {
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
            SearchHistorySummaryView summary = row.findViewById(R.id.summary);
            ImageButton edit = row.findViewById(R.id.edit);
            text.setText("fixture");
            summary.setVisibility(View.VISIBLE);
            summary.setConditions(Arrays.asList("Artist: example", "Exclude: sample", "Pages 10–20"), true);
            int width = Math.round(280 * context.getResources().getDisplayMetrics().density);
            row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST));
            row.layout(0, 0, width, row.getMeasuredHeight());
            assertEquals(1, text.getLayout().getLineCount());
            assertTrue(text.getLayout().getHeight() <= text.getHeight());
            assertTrue(text.getRight() <= edit.getLeft() || text.getLeft() >= edit.getRight());
            assertTrue(summary.getRight() <= edit.getLeft() || summary.getLeft() >= edit.getRight());
            assertEquals(1, summary.getLayout().getLineCount());
            assertEquals(0, summary.getLayout().getEllipsisCount(0));
            String exactLabel = context.getString(R.string.search_exact_tags);
            assertNotNull(summary.getCompoundDrawablesRelative()[0]);
            assertFalse(summary.getText().toString().contains(exactLabel));
            assertTrue(summary.getContentDescription().toString().startsWith(exactLabel));
            assertTrue(summary.getContentDescription().toString().contains("Exclude: sample"));
            assertTrue(edit.getHeight() >= Math.round(48 * context.getResources().getDisplayMetrics().density));

            summary.setConditions(Collections.singletonList("Weekly popular"), false);
            assertNull(summary.getCompoundDrawablesRelative()[0]);
            assertEquals("Weekly popular", summary.getContentDescription().toString());
        }
    }

    @Test public void summaryDropsWholeConditionsAndRestoresThemWhenThereIsRoom() {
        SearchActivity activity = Robolectric.buildActivity(SearchActivity.class).get();
        Configuration config = new Configuration(activity.getResources().getConfiguration());
        config.setLocale(Locale.ENGLISH);
        Context context = activity.createConfigurationContext(config);
        context.setTheme(R.style.AppTheme_Material3);
        View row = LayoutInflater.from(context).inflate(R.layout.entry_history, null, false);
        SearchHistorySummaryView summary = row.findViewById(R.id.summary);
        summary.setVisibility(View.VISIBLE);
        summary.setConditions(Arrays.asList("English", "Exclude: an unusually long label", "Pages 10–20"), false);
        int narrow = (int) Math.ceil(summary.getPaint().measureText("English · +2")) + 1;
        int wide = (int) Math.ceil(summary.getPaint().measureText(
            "English · Exclude: an unusually long label · Pages 10–20")) + 8;
        summary.measure(View.MeasureSpec.makeMeasureSpec(narrow, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        assertEquals("English · +2", summary.getText().toString());

        summary.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        assertEquals("English · Exclude: an unusually long label · Pages 10–20", summary.getText().toString());

        summary.setConditions(Collections.singletonList("Weekly popular"), false);
        summary.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        assertEquals("Weekly popular", summary.getText().toString());
    }
}
