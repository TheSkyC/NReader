package com.theskyc.nreader.components.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.tabs.TabLayout;
import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w540dp-h320dp-land")
public class TagSearchResultsLayoutTest {
    @Test public void landscapeTagRowKeepsAccessibleTouchTargetInCompactViewport() {
        Configuration config = new Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration());
        config.fontScale = 1.5f;
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication().createConfigurationContext(config),
            R.style.AppTheme_Material3);
        View row = LayoutInflater.from(context).inflate(R.layout.entry_tag_compact_layout, null, false);
        View target = row.findViewById(R.id.master_layout);
        TextView title = row.findViewById(R.id.title);
        title.setText("Localized tag name");
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(240 * density);
        int height = Math.round(160 * density);

        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        row.layout(0, 0, width, row.getMeasuredHeight());

        assertTrue(target.getMeasuredHeight() >= Math.round(48 * density));
        assertTrue(row.getMeasuredHeight() <= height);
        assertTrue(title.getMeasuredHeight() >= Math.round(48 * density));
        assertTrue(target.isClickable());
    }

    @Test public void tagRowsDoNotShowASeparateActionsButton() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Material3);
        for (int layout : new int[]{R.layout.entry_tag_layout, R.layout.entry_tag_compact_layout}) {
            ViewGroup row = (ViewGroup) LayoutInflater.from(context).inflate(layout, null, false);
            ViewGroup content = row.findViewById(R.id.master_layout);
            for (int index = 0; index < content.getChildCount(); index++) {
                assertFalse(content.getChildAt(index).isClickable());
            }
        }
    }

    @Test public void tagNamesAndCountsStayVerticallyCenteredInTheirCards() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Material3);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(176 * density);
        for (int layout : new int[]{R.layout.entry_tag_layout, R.layout.entry_tag_compact_layout}) {
            View row = LayoutInflater.from(context).inflate(layout, null, false);
            View content = row.findViewById(R.id.master_layout);
            TextView title = row.findViewById(R.id.title);
            TextView count = row.findViewById(R.id.count);
            count.setText("997");
            for (String name : new String[]{"Artist", "Localized\nOriginal"}) {
                title.setText(name);
                row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int naturalHeight = row.getMeasuredHeight();
                row.layout(0, 0, width, naturalHeight);
                assertTextCentered(row, content, title);
                assertTextCentered(row, content, count);

                measure(row, width, naturalHeight + Math.round(16 * density));
                assertTextCentered(row, content, title);
                assertTextCentered(row, content, count);
            }
        }
    }

    @Test public void ruleMarkerUsesOnlyTheSpaceBetweenTheNameAndCount() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Material3);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(176 * density);
        int height = Math.round(64 * density);
        for (int layout : new int[]{R.layout.entry_tag_layout, R.layout.entry_tag_compact_layout}) {
            for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
                View row = LayoutInflater.from(context).inflate(layout, null, false);
                row.setLayoutDirection(direction);
                TextView title = row.findViewById(R.id.title);
                TextView count = row.findViewById(R.id.count);
                View ruleIcon = row.findViewById(R.id.tag_rule_icon);
                title.setText("Artist name");
                count.setText("997");

                measure(row, width, height);
                assertEquals(direction, ruleIcon.getLayoutDirection());
                assertEquals(View.GONE, ruleIcon.getVisibility());
                int unmarkedWidth = title.getWidth();
                boolean rtl = direction == View.LAYOUT_DIRECTION_RTL;
                int titleStart = rtl ? title.getRight() : title.getLeft();
                int countEnd = rtl ? count.getLeft() : count.getRight();

                ruleIcon.setVisibility(View.VISIBLE);
                measure(row, width, height);
                assertEquals(titleStart, rtl ? title.getRight() : title.getLeft());
                assertEquals(countEnd, rtl ? count.getLeft() : count.getRight());
                assertTrue(unmarkedWidth - title.getWidth() >= ruleIcon.getWidth());
                if (rtl) {
                    assertTrue(count.getRight() < ruleIcon.getLeft() && ruleIcon.getRight() < title.getLeft());
                } else {
                    assertTrue(title.getRight() < ruleIcon.getLeft() && ruleIcon.getRight() < count.getLeft());
                }
            }
        }
    }

    @Test public void shortLandscapeKeepsCategoriesAndResultsVisibleAndRestoresTheNormalLayout() {
        Configuration config = new Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration());
        config.fontScale = 1.5f;
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication().createConfigurationContext(config),
            R.style.AppTheme_Material3);
        float density = context.getResources().getDisplayMetrics().density;
        TagSearchResultsLayout layout = new TagSearchResultsLayout(context, null);
        layout.setOrientation(LinearLayout.VERTICAL);
        TabLayout tabs = new TabLayout(context);
        tabs.setId(R.id.tabs);
        tabs.setTabMode(TabLayout.MODE_SCROLLABLE);
        tabs.addTab(tabs.newTab().setText("Tags"));
        layout.addView(tabs, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView results = new TextView(context);
        results.setId(R.id.container);
        results.setText("No matching tags.");
        layout.addView(results, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        int width = Math.round(540 * density);
        int shortHeight = Math.round(52 * density);
        measure(layout, width, shortHeight);
        assertEquals(LinearLayout.HORIZONTAL, layout.getOrientation());
        assertTrue(tabs.getWidth() > 0);
        assertTrue(tabs.getHeight() >= Math.round(48 * density));
        assertTrue(results.getWidth() > tabs.getWidth());
        assertEquals(shortHeight, results.getHeight());

        measure(layout, width, Math.round(200 * density));
        assertEquals(LinearLayout.VERTICAL, layout.getOrientation());
        assertEquals(width, tabs.getWidth());
        assertTrue(results.getHeight() > 0);
    }

    private static void assertTextCentered(View row, View content, TextView text) {
        float textCenter = content.getTop() + text.getTop() + text.getTotalPaddingTop()
            + text.getLayout().getHeight() / 2f;
        assertEquals(text.getText().toString(), row.getHeight() / 2f, textCenter, 1.5f);
    }

    private static void measure(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }
}
