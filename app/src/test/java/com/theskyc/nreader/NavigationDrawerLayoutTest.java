package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.core.widget.NestedScrollView;

import com.google.android.material.navigation.NavigationView;
import com.theskyc.nreader.components.views.DrawerVersionFooter;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w320dp-h640dp")
public class NavigationDrawerLayoutTest {
    @Test public void footerAnchorsInTallDrawerAndScrollsWithMenuInShortDrawer() {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        ContextThemeWrapper context = new ContextThemeWrapper(activity, R.style.AppTheme_Material3);
        NavigationView navigation = navigation(context);
        NestedScrollView scroll = navigation.findViewById(R.id.drawer_scroll);
        DrawerVersionFooter footer = navigation.findViewById(R.id.drawer_version_footer);
        float density = context.getResources().getDisplayMetrics().density;
        footer.bind("1.0.0-beta.11", view -> {});
        footer.showUpdate(R.string.drawer_update_available);

        layout(navigation, Math.round(300 * density), Math.round(880 * density));
        assertEquals(scroll.getHeight(), footer.getBottom());
        assertFalse(scroll.canScrollVertically(1));
        View status = footer.findViewById(R.id.drawer_update_status);
        assertTrue(status.getHeight() >= Math.round(48 * density));

        layout(navigation, Math.round(264 * density), Math.round(360 * density));
        assertTrue(footer.getBottom() > scroll.getHeight());
        assertTrue(scroll.canScrollVertically(1));
        scroll.scrollTo(0, footer.getBottom());
        assertEquals(scroll.getHeight(), footer.getBottom() - scroll.getScrollY());
    }

    @Test public void footerStacksWithoutLosingVersionAtLargeTextSize() {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        Configuration configuration = new Configuration(activity.getResources().getConfiguration());
        configuration.fontScale = 2f;
        ContextThemeWrapper context = new ContextThemeWrapper(
            activity.createConfigurationContext(configuration), R.style.AppTheme_Material3);
        float density = context.getResources().getDisplayMetrics().density;
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            NavigationView navigation = navigation(context);
            navigation.setLayoutDirection(direction);
            DrawerVersionFooter footer = navigation.findViewById(R.id.drawer_version_footer);
            footer.bind("1.0.0-beta.11", view -> {});
            footer.showUpdate(R.string.drawer_update_ready);
            TextView version = footer.findViewById(R.id.drawer_installed_version);
            TextView status = footer.findViewById(R.id.drawer_update_status);
            // Make the two labels exceed the available width under Robolectric's font metrics.
            version.setMinWidth(Math.round(90 * density));
            status.setMinWidth(Math.round(100 * density));
            layout(navigation, Math.round(200 * density), Math.round(800 * density));

            assertEquals("1.0.0-beta.11", version.getText().toString());
            assertEquals(0, version.getLayout().getEllipsisCount(version.getLayout().getLineCount() - 1));
            assertTrue("The update action should start below the installed version",
                version.getBottom() <= status.getTop());
            assertTrue(status.getRight() <= footer.getWidth());
            assertTrue(status.getHeight() >= Math.round(48 * density));
        }
    }

    @Test public void menuLabelsWrapAtLargeTextSizeInBothDirections() {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        Configuration configuration = new Configuration(activity.getResources().getConfiguration());
        configuration.fontScale = 1.5f;
        ContextThemeWrapper context = new ContextThemeWrapper(
            activity.createConfigurationContext(configuration), R.style.AppTheme_Material3);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(264 * density);
        int height = Math.round(640 * density);
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            NavigationView navigation = navigation(context);
            navigation.setLayoutDirection(direction);
            navigation.getMenu().findItem(R.id.downloaded)
                .setTitle("Downloaded galleries\nLocal items");
            layout(navigation, width, height);
            View item = navigation.findViewById(R.id.downloaded);
            assertNotNull(item);
            TextView title = item.findViewById(com.google.android.material.R.id.design_menu_item_text);
            assertNotNull(title);
            assertTrue(title.getLayout().getLineCount() > 1);
            assertEquals(0, title.getLayout().getEllipsisCount(title.getLayout().getLineCount() - 1));
            assertTrue(item.getHeight() >= Math.round(48 * density));
            assertTrue(title.getBottom() <= item.getHeight());
        }
    }

    private static NavigationView navigation(ContextThemeWrapper context) {
        View root = LayoutInflater.from(context).inflate(R.layout.activity_main, null, false);
        return root.findViewById(R.id.nav_view);
    }

    private static void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }
}
