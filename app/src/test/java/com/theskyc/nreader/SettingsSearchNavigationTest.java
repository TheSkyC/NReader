package com.theskyc.nreader;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.View;

import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SettingsSearchNavigationTest {
    @Test
    public void resultOpensOriginalNestedScreenAndRecreationKeepsTheQuery() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        Intent intent = new Intent(application, SettingsActivity.class)
            .putExtra("settings_screen", "settings_screen_reader");
        try (ActivityController<SettingsActivity> controller =
                 Robolectric.buildActivity(SettingsActivity.class, intent).setup()) {
            SettingsActivity activity = controller.get();
            Toolbar toolbar = activity.findViewById(R.id.toolbar);
            drainUi();
            assertTrue(toolbar.getMenu().performIdentifierAction(R.id.open_settings_search, 0));
            InlineSearchBar search = activity.findViewById(R.id.settings_search_bar);
            search.setQuery(application.getString(R.string.title_image_cache_quota));
            RecyclerView results = activity.findViewById(R.id.settings_search_results);
            await(() -> results.getAdapter().getItemCount() > 0);
            results.measure(View.MeasureSpec.makeMeasureSpec(440, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY));
            results.layout(0, 0, 440, 640);
            RecyclerView.ViewHolder result = results.findViewHolderForAdapterPosition(0);
            assertNotNull(result);
            assertTrue(result.itemView.performClick());
            Intent destination = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(destination);
            assertEquals("settings_screen_image_cache", destination.getStringExtra("settings_screen"));
            assertEquals(application.getString(R.string.preference_key_image_cache_quota),
                destination.getStringExtra("settings_target"));

            controller.recreate();
            InlineSearchBar recreatedSearch = controller.get().findViewById(R.id.settings_search_bar);
            assertEquals(application.getString(R.string.title_image_cache_quota), recreatedSearch.getQuery().toString());
            controller.get().getOnBackPressedDispatcher().onBackPressed();
            assertEquals(View.VISIBLE, controller.get().findViewById(R.id.toolbar).getVisibility());
            assertEquals("settings_screen_reader", controller.get().fragment.getPreferenceScreen().getKey());
        }
    }

    private static void await(BooleanSupplier ready) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!ready.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(10);
            drainUi();
        }
        assertTrue("Search results did not load", ready.getAsBoolean());
    }

    private static void drainUi() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
