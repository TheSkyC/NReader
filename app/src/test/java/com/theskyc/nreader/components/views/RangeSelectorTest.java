// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.views;

import android.app.Activity;
import android.app.Application;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.slider.Slider;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class RangeSelectorTest {
    @Test
    public void rangeContentCanScrollInAShortWindow() {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(264 * density);
        int height = Math.round(200 * density);
        ScrollView content = (ScrollView) LayoutInflater.from(activity)
            .inflate(R.layout.range_selector, null, false);
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, width, height);
        assertTrue(content.getChildAt(0).getHeight() > content.getHeight());
        content.scrollTo(0, content.getChildAt(0).getHeight());
        assertTrue(content.getScrollY() > 0);
    }

    @Test
    public void downloadRangeShowsOnlyRangeControlsAndKeepsBothSelectorsFunctional() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        Gallery gallery = new Gallery(activity, "{\"id\":124,\"num_pages\":3,"
            + "\"title\":{\"pretty\":\"Range test\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        AlertDialog dialog = new RangeSelector(activity, gallery).create();
        dialog.show();
        for (int id : new int[]{R.id.layout1, R.id.layout2}) {
            View selector = dialog.findViewById(id);
            assertNotNull(selector);
            assertEquals(View.GONE, selector.findViewById(R.id.reader_page_preview).getVisibility());
            assertEquals(View.GONE, selector.findViewById(R.id.reader_settings).getVisibility());
            assertEquals(View.GONE, selector.findViewById(R.id.reader_auto_scroll).getVisibility());
            assertEquals(View.VISIBLE, selector.findViewById(R.id.prev).getVisibility());
            assertEquals(View.VISIBLE, selector.findViewById(R.id.next).getVisibility());
            assertFalse(selector.findViewById(R.id.pages).isFocusable());
            assertFalse(selector.findViewById(R.id.pages).isClickable());
        }
        View first = dialog.findViewById(R.id.layout1);
        View last = dialog.findViewById(R.id.layout2);
        Slider firstSlider = first.findViewById(R.id.page_slider);
        Slider lastSlider = last.findViewById(R.id.page_slider);
        assertEquals(0f, firstSlider.getValue(), 0f);
        assertEquals(2f, lastSlider.getValue(), 0f);
        assertEquals(activity.getString(R.string.page_format, 1, 3),
            ((TextView) first.findViewById(R.id.pages)).getText().toString());
        assertEquals(activity.getString(R.string.page_format, 3, 3),
            ((TextView) last.findViewById(R.id.pages)).getText().toString());
        first.findViewById(R.id.next).performClick();
        last.findViewById(R.id.prev).performClick();
        assertEquals(1f, firstSlider.getValue(), 0f);
        assertEquals(1f, lastSlider.getValue(), 0f);
        assertEquals(activity.getString(R.string.page_format, 2, 3),
            ((TextView) first.findViewById(R.id.pages)).getText().toString());
        first.findViewById(R.id.prev).performClick();
        last.findViewById(R.id.next).performClick();
        assertEquals(0f, firstSlider.getValue(), 0f);
        assertEquals(2f, lastSlider.getValue(), 0f);
        dialog.dismiss();
    }

    @Test
    public void singlePageGalleryDisablesBothRangeSliders() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        Gallery gallery = new Gallery(activity, "{\"id\":125,\"num_pages\":1,"
            + "\"title\":{\"pretty\":\"Single page range test\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        AlertDialog dialog = new RangeSelector(activity, gallery).create();
        dialog.show();
        Slider start = dialog.findViewById(R.id.layout1).findViewById(R.id.page_slider);
        Slider end = dialog.findViewById(R.id.layout2).findViewById(R.id.page_slider);
        assertFalse(start.isEnabled());
        assertFalse(end.isEnabled());
        assertEquals(0f, start.getValue(), 0f);
        assertEquals(0f, end.getValue(), 0f);
        for (int id : new int[]{R.id.layout1, R.id.layout2}) {
            TextView pages = dialog.findViewById(id).findViewById(R.id.pages);
            assertEquals(activity.getString(R.string.page_format, 1, 1), pages.getText().toString());
        }
        dialog.dismiss();
    }

    @Test
    public void selectedRangeForcesPageModeAndRestoresArchiveForAllPages() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        Gallery gallery = new Gallery(activity, "{\"id\":126,\"num_pages\":3,"
            + "\"title\":{\"pretty\":\"Download mode test\"},\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        AlertDialog dialog = new RangeSelector(activity, gallery).create();
        dialog.show();

        RadioGroup scope = dialog.findViewById(R.id.download_scope_group);
        RadioGroup modes = dialog.findViewById(R.id.download_mode_group);
        ViewGroup sections = (ViewGroup) scope.getParent();
        assertTrue(sections.indexOfChild(scope) < sections.indexOfChild(modes));
        View archive = dialog.findViewById(R.id.download_mode_archive);
        View range = dialog.findViewById(R.id.download_range_group);
        TextView hint = dialog.findViewById(R.id.download_mode_hint);

        assertEquals(R.id.download_scope_all, scope.getCheckedRadioButtonId());
        assertEquals(R.id.download_mode_pages, modes.getCheckedRadioButtonId());
        assertEquals(View.VISIBLE, archive.getVisibility());
        assertTrue(archive.isEnabled());
        assertEquals(View.GONE, range.getVisibility());
        assertEquals(activity.getString(R.string.download_mode_pages_hint), hint.getText().toString());

        modes.check(R.id.download_mode_archive);
        assertEquals(activity.getString(R.string.download_mode_archive_hint), hint.getText().toString());

        scope.check(R.id.download_scope_selected);
        assertEquals(R.id.download_mode_pages, modes.getCheckedRadioButtonId());
        assertFalse(archive.isEnabled());
        assertEquals(View.VISIBLE, range.getVisibility());
        assertEquals(activity.getString(R.string.download_mode_range_hint), hint.getText().toString());

        scope.check(R.id.download_scope_all);
        assertTrue(archive.isEnabled());
        assertEquals(View.GONE, range.getVisibility());
        modes.check(R.id.download_mode_archive);
        assertEquals(activity.getString(R.string.download_mode_archive_hint), hint.getText().toString());

        scope.check(R.id.download_scope_selected);
        assertEquals(R.id.download_mode_pages, modes.getCheckedRadioButtonId());
        dialog.findViewById(R.id.download_manage_accounts).performClick();
        assertTrue(dialog.isShowing());
        assertEquals(R.id.download_scope_selected, scope.getCheckedRadioButtonId());
        assertEquals(R.id.download_mode_pages, modes.getCheckedRadioButtonId());
        assertEquals(View.VISIBLE, range.getVisibility());
        dialog.dismiss();
    }
}
