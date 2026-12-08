// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.views;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.core.widget.NestedScrollView;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.enums.TitleType;
import com.theskyc.nreader.settings.DownloadPreferences;
import com.theskyc.nreader.settings.Global;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Locale;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class RangeSelectorTest {
    @Before
    public void usePrettyTitles() {
        ReflectionHelpers.setStaticField(Global.class, "titleType", TitleType.PRETTY);
    }

    @Test
    public void loadingOpensWithoutZipForAnAnonymousAccountAndValidatesRangeInPlace() throws Exception {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Activity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            activity.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit()
                .putString("default_gallery_download_method", "zip").apply();
            Gallery gallery = new Gallery(null, "{\"id\":124,\"num_pages\":54,\"title\":{\"pretty\":\"Sample\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            RangeSelector sheet = new RangeSelector(activity, "Sample");
            sheet.show();
            try {
                TextView submit = sheet.findViewById(R.id.download_submit);
                assertEquals(View.GONE, submit.getVisibility());
                sheet.bindGallery(gallery);
                assertFalse(sheet.findViewById(R.id.download_mode_archive).isEnabled());
                assertTrue(DownloadPreferences.showOptions(activity));
                sheet.findViewById(R.id.download_hide_options).performClick();
                assertEquals(View.VISIBLE, sheet.findViewById(R.id.download_hide_options_summary).getVisibility());
                assertEquals(activity.getResources().getQuantityString(R.plurals.download_all_count, 54, 54),
                    submit.getText().toString());
                sheet.findViewById(R.id.download_scope_selected).performClick();
                EditText firstPage = sheet.findViewById(R.id.download_first_page);
                EditText lastPage = sheet.findViewById(R.id.download_last_page);
                firstPage.setText("30");
                lastPage.setText("20");
                assertFalse(submit.isEnabled());
                assertEquals(View.VISIBLE, sheet.findViewById(R.id.download_range_error).getVisibility());
                lastPage.setText("35");
                assertTrue(submit.isEnabled());
                assertEquals(activity.getResources().getQuantityString(R.plurals.download_selected_count, 6, 6),
                    submit.getText().toString());
                assertEquals("zip", activity.getSharedPreferences("Settings", Context.MODE_PRIVATE)
                    .getString("default_gallery_download_method", null));
            } finally {
                sheet.dismiss();
            }
            assertTrue(DownloadPreferences.showOptions(activity));
            DownloadPreferences.setShowOptions(activity, false);
            RangeSelector explicitOptions = new RangeSelector(activity, gallery);
            assertEquals(View.GONE, explicitOptions.findViewById(R.id.download_hide_options).getVisibility());
            assertTrue(DownloadPreferences.prefersZip(activity));
        }
    }

    @Test
    @Config(qualifiers = "ar-rSA")
    public void pageRangeAcceptsArabicAndAsciiInputWithAnEnglishDeviceLocale() throws Exception {
        Locale original = Locale.getDefault();
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Locale.setDefault(Locale.US);
            Activity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            Gallery gallery = new Gallery(null, "{\"id\":124,\"num_pages\":54,\"title\":{\"pretty\":\"Sample\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
            RangeSelector sheet = new RangeSelector(activity, gallery);
            sheet.show();
            try {
                sheet.findViewById(R.id.download_scope_selected).performClick();
                EditText firstPage = sheet.findViewById(R.id.download_first_page);
                EditText lastPage = sheet.findViewById(R.id.download_last_page);
                TextView submit = sheet.findViewById(R.id.download_submit);
                assertEquals("١", firstPage.getText().toString());
                assertEquals("٥٤", lastPage.getText().toString());
                assertEquals(InputType.TYPE_CLASS_NUMBER, firstPage.getInputType());
                assertEquals(InputType.TYPE_CLASS_NUMBER, lastPage.getInputType());
                firstPage.getText().replace(0, firstPage.length(), "٣٠");
                lastPage.getText().replace(0, lastPage.length(), "٢٠");
                assertEquals("٣٠", firstPage.getText().toString());
                assertEquals("٢٠", lastPage.getText().toString());
                assertFalse(submit.isEnabled());
                lastPage.getText().replace(0, lastPage.length(), "٣٥");
                assertTrue(submit.isEnabled());
                assertEquals(activity.getResources().getQuantityString(R.plurals.download_selected_count, 6, 6),
                    submit.getText().toString());
                firstPage.getText().replace(0, firstPage.length(), "31");
                lastPage.getText().replace(0, lastPage.length(), "36");
                assertEquals("31", firstPage.getText().toString());
                assertEquals("36", lastPage.getText().toString());
                assertTrue(submit.isEnabled());
                lastPage.getText().replace(0, lastPage.length(), "٥٥");
                assertFalse(submit.isEnabled());
            } finally {
                sheet.dismiss();
            }
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    public void rangeOptionsScrollWhileTheFooterRemainsVisibleInAShortWindow() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        activity.setTheme(R.style.AppTheme_Material3);
        Gallery gallery = new Gallery(null, "{\"id\":126,\"num_pages\":3,"
            + "\"title\":{\"pretty\":\"A gallery title that wraps in a narrow window\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        RangeSelector sheet = new RangeSelector(activity, gallery);
        View footer = (View) sheet.findViewById(R.id.download_submit).getParent();
        View content = (View) footer.getParent();
        sheet.findViewById(R.id.download_scope_selected).performClick();
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(264 * density);
        int height = Math.round(220 * density);
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, width, height);
        NestedScrollView scroll = sheet.findViewById(R.id.sheet_scroll);
        assertTrue(scroll.getChildAt(0).getHeight() > scroll.getHeight());
        scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
        assertTrue(scroll.getScrollY() > 0);
        assertEquals(height, footer.getBottom());
    }
}
