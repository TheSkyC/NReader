package com.theskyc.nreader;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.SwitchPreferenceCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.theskyc.nreader.adapters.SettingsSearchAdapter;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.search.SettingsSearchCatalog;
import com.theskyc.nreader.settings.search.SettingsSearchHistory;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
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
            View examples = activity.findViewById(R.id.settings_search_examples);
            await(() -> examples.getVisibility() == View.VISIBLE);
            InlineSearchBar search = activity.findViewById(R.id.settings_search_bar);
            search.setQuery(application.getString(R.string.title_image_cache_quota));
            RecyclerView results = activity.findViewById(R.id.settings_search_results);
            await(() -> results.getAdapter().getItemCount() > 0);
            results.measure(View.MeasureSpec.makeMeasureSpec(440, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY));
            results.layout(0, 0, 440, 640);
            RecyclerView.ViewHolder result = results.findViewHolderForAdapterPosition(0);
            assertNotNull(result);
            assertTrue(result.itemView.findViewById(R.id.settings_result_action).performClick());
            Intent destination = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(destination);
            assertEquals("settings_screen_image_cache", destination.getStringExtra("settings_screen"));
            assertEquals(application.getString(R.string.preference_key_image_cache_quota),
                destination.getStringExtra("settings_target"));
            SettingsSearchHistory history = new SettingsSearchHistory(application);
            assertEquals(List.of(search.getQuery().toString()), history.queries());
            assertEquals(1, history.recent().size());

            controller.recreate();
            InlineSearchBar recreatedSearch = controller.get().findViewById(R.id.settings_search_bar);
            assertEquals(application.getString(R.string.title_image_cache_quota), recreatedSearch.getQuery().toString());
            controller.get().getOnBackPressedDispatcher().onBackPressed();
            assertEquals(View.VISIBLE, controller.get().findViewById(R.id.toolbar).getVisibility());
            assertEquals("settings_screen_reader", controller.get().fragment.getPreferenceScreen().getKey());
        }
    }

    @Test
    @Config(qualifiers = "en-rUS")
    public void committedQueriesReplayAndClearRequiresTwoTaps() throws InterruptedException {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        SettingsSearchHistory history = new SettingsSearchHistory(application);
        try (ActivityController<SettingsActivity> controller =
                 Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            drainUi();
            Toolbar toolbar = activity.findViewById(R.id.toolbar);
            assertTrue(toolbar.getMenu().performIdentifierAction(R.id.open_settings_search, 0));
            InlineSearchBar search = activity.findViewById(R.id.settings_search_bar);
            RecyclerView results = activity.findViewById(R.id.settings_search_results);
            View examples = activity.findViewById(R.id.settings_search_examples);
            await(() -> examples.getVisibility() == View.VISIBLE);

            search.setQuery("zxqvv");
            search.getEditText().onEditorAction(EditorInfo.IME_ACTION_SEARCH);
            assertTrue(history.queries().isEmpty());
            search.setQuery("proxy");
            await(() -> results.getAdapter().getItemCount() > 0);
            assertTrue(history.queries().isEmpty());
            search.getEditText().onEditorAction(EditorInfo.IME_ACTION_SEARCH);
            assertEquals(List.of("proxy"), history.queries());
            assertTrue(history.recent().isEmpty());

            String proxyId = SettingsSearchCatalog.load(activity.getResources()).stream()
                .filter(entry -> entry.titleResource == R.string.proxy_title).findFirst().orElseThrow().id();
            history.recordSearch(null, proxyId);
            assertTrue(history.pin(proxyId));
            search.setQuery("");
            await(() -> results.getAdapter().getItemCount() == 4);
            layoutPreferences(results);
            ChipGroup chips = results.findViewById(R.id.settings_history_chips);
            assertNotNull(chips);
            Chip saved = (Chip) chips.getChildAt(0);
            assertEquals("proxy", saved.getText().toString());
            assertTrue(saved.performClick());
            assertEquals("proxy", search.getQuery().toString());
            assertFalse(search.isEditing());

            search.setQuery("");
            await(() -> results.getAdapter().getItemCount() == 4);
            layoutPreferences(results);
            TextView clear = historyClearButton(results, 0);
            TextView clearRecent = historyClearButton(results, 3);
            View pinnedHeading = results.findViewHolderForAdapterPosition(1).itemView;
            TextView pinnedTitle = pinnedHeading.findViewById(R.id.settings_history_title);
            assertEquals(activity.getString(R.string.settings_search_pinned), pinnedTitle.getText().toString());
            assertEquals(View.GONE, historyClearButton(results, 1).getVisibility());
            View recentHeading = results.findViewHolderForAdapterPosition(3).itemView;
            TextView recentTitle = recentHeading.findViewById(R.id.settings_history_title);
            assertEquals(recentTitle.getTextSize(), pinnedTitle.getTextSize(), 0f);
            assertEquals(recentTitle.getCurrentTextColor(), pinnedTitle.getCurrentTextColor());
            assertEquals(recentTitle.getPaddingStart(), pinnedTitle.getPaddingStart());
            assertEquals(View.VISIBLE, recentHeading.findViewById(R.id.settings_history_all_recent_pinned).getVisibility());
            assertEquals("", clear.getText().toString());
            assertTrue(clear.performClick());
            assertEquals(List.of("proxy"), history.queries());
            assertEquals(List.of(proxyId), history.recent());
            awaitConfirmation(results, clear, true);

            MotionEvent outsideDown = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1, 1, 0);
            try {
                activity.dispatchTouchEvent(outsideDown);
            } finally {
                outsideDown.recycle();
            }
            awaitConfirmation(results, clear, false);
            assertTrue(clear.performClick());
            awaitConfirmation(results, clear, true);
            activity.getOnBackPressedDispatcher().onBackPressed();
            awaitConfirmation(results, clear, false);

            assertTrue(clear.performClick());
            awaitConfirmation(results, clear, true);
            assertTrue(clearRecent.performClick());
            awaitConfirmation(results, clearRecent, true);
            assertEquals("", clear.getText().toString());
            assertEquals(List.of("proxy"), history.queries());
            assertEquals(List.of(proxyId), history.recent());

            assertTrue(clearRecent.performClick());
            assertEquals(List.of("proxy"), history.queries());
            assertTrue(history.recent().isEmpty());
            assertEquals(List.of(proxyId), history.pinned());
            await(() -> results.getAdapter().getItemCount() == 3);
            assertTrue(historyUndoAction(activity, R.string.settings_search_recent_cleared).performClick());
            assertEquals(List.of("proxy"), history.queries());
            assertEquals(List.of(proxyId), history.recent());
            await(() -> results.getAdapter().getItemCount() == 4);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
            assertTrue(feedbackViews(activity, R.string.search_editor_undo).isEmpty());

            assertTrue(clear.performClick());
            awaitConfirmation(results, clear, true);
            assertTrue(clear.performClick());
            assertTrue(history.queries().isEmpty());
            assertEquals(List.of(proxyId), history.recent());
            assertEquals(List.of(proxyId), history.pinned());
            await(() -> results.getAdapter().getItemCount() == 3);
            assertTrue(historyUndoAction(activity, R.string.settings_search_history_cleared).performClick());
            assertEquals(List.of("proxy"), history.queries());
            assertEquals(List.of(proxyId), history.recent());
            await(() -> results.getAdapter().getItemCount() == 4);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);

            layoutPreferences(results);
            clear = historyClearButton(results, 0);
            assertTrue(clear.performClick());
            awaitConfirmation(results, clear, true);
            assertTrue(clear.performClick());
            View replacedUndo = historyUndoAction(activity, R.string.settings_search_history_cleared);
            await(() -> results.getAdapter().getItemCount() == 3);
            layoutPreferences(results);
            clearRecent = historyClearButton(results, 2);
            assertTrue(clearRecent.performClick());
            awaitConfirmation(results, clearRecent, true);
            assertTrue(clearRecent.performClick());
            replacedUndo.performClick();
            assertTrue(history.queries().isEmpty());
            assertTrue(history.recent().isEmpty());
            assertTrue(historyUndoAction(activity, R.string.settings_search_recent_cleared).performClick());
            assertTrue(history.queries().isEmpty());
            assertEquals(List.of(proxyId), history.recent());
            assertEquals(List.of(proxyId), history.pinned());
        }
    }

    private static TextView historyClearButton(RecyclerView results, int position) {
        RecyclerView.ViewHolder holder = results.findViewHolderForAdapterPosition(position);
        assertNotNull(holder);
        TextView button = holder.itemView.findViewById(R.id.settings_history_clear);
        assertNotNull(button);
        return button;
    }

    private static void awaitConfirmation(RecyclerView results, TextView button, boolean expanded)
        throws InterruptedException {
        await(() -> {
            layoutPreferences(results);
            return (button.getText().length() > 0) == expanded;
        });
    }

    private static View historyUndoAction(SettingsActivity activity, int messageId) {
        assertEquals(1, feedbackViews(activity, messageId).size());
        List<View> actions = feedbackViews(activity, R.string.search_editor_undo);
        assertEquals(1, actions.size());
        return actions.get(0);
    }

    private static List<View> feedbackViews(SettingsActivity activity, int textId) {
        ArrayList<View> matches = new ArrayList<>();
        activity.findViewById(android.R.id.content).findViewsWithText(
            matches, activity.getString(textId), View.FIND_VIEWS_WITH_TEXT);
        return matches;
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    public void emptyHistoryExamplesSearchForTheirLocalizedLabels() throws InterruptedException {
        Global.initFromShared(RuntimeEnvironment.getApplication());
        try (ActivityController<SettingsActivity> controller =
                 Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            Toolbar toolbar = activity.findViewById(R.id.toolbar);
            drainUi();
            assertTrue(toolbar.getMenu().performIdentifierAction(R.id.open_settings_search, 0));
            View examples = activity.findViewById(R.id.settings_search_examples);
            ChipGroup chips = activity.findViewById(R.id.settings_search_example_chips);
            InlineSearchBar search = activity.findViewById(R.id.settings_search_bar);
            RecyclerView results = activity.findViewById(R.id.settings_search_results);
            await(() -> examples.getVisibility() == View.VISIBLE);

            List<Integer> titles = List.of(R.string.settings_turning, R.string.change_theme,
                R.string.settings_cache_management);
            assertEquals(titles.size(), chips.getChildCount());
            for (int index = 0; index < titles.size(); index++) {
                Chip chip = (Chip) chips.getChildAt(index);
                String title = activity.getString(titles.get(index));
                assertEquals(title, chip.getText().toString());
                assertTrue(chip.performClick());
                assertEquals(title, search.getQuery().toString());
                assertEquals(View.GONE, examples.getVisibility());
                assertFalse(search.isEditing());
                await(() -> results.getAdapter().getItemCount() > 0);

                search.setQuery("");
                assertEquals(View.VISIBLE, examples.getVisibility());
                await(() -> results.getAdapter().getItemCount() == 0);
            }
        }
    }

    @Test
    public void revealPositionsAnOffscreenPreferenceAndReplacesItsHighlight() {
        Application application = RuntimeEnvironment.getApplication();
        Global.initFromShared(application);
        Intent intent = new Intent(application, SettingsActivity.class)
            .putExtra("settings_screen", "settings_screen_reader");
        try (ActivityController<SettingsActivity> controller =
                 Robolectric.buildActivity(SettingsActivity.class, intent).setup()) {
            SettingsActivity activity = controller.get();
            RecyclerView list = activity.fragment.getListView();
            drainUi();
            layoutPreferences(list);
            Preference target = activity.fragment.findPreference(
                application.getString(R.string.preference_key_reader_wait_metrics));
            assertNotNull(target);
            int position = ((PreferenceGroup.PreferencePositionCallback) list.getAdapter())
                .getPreferenceAdapterPosition(target);
            assertTrue(position > 0);
            assertNull(list.findViewHolderForAdapterPosition(position));
            int originalDecorations = list.getItemDecorationCount();

            activity.fragment.revealSearchPreference(target);
            list.getViewTreeObserver().dispatchOnPreDraw();
            layoutPreferences(list);
            list.getViewTreeObserver().dispatchOnPreDraw();

            RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
            assertNotNull(holder);
            TextView title = holder.itemView.findViewById(android.R.id.title);
            assertEquals(target.getTitle().toString(), title.getText().toString());
            assertTrue(holder.itemView.getTop() >= list.getPaddingTop());
            assertTrue(holder.itemView.getTop() + title.getHeight() <= list.getHeight() - list.getPaddingBottom());
            assertEquals(originalDecorations + 1, list.getItemDecorationCount());

            Preference nextTarget = activity.fragment.findPreference("category_settings_turning");
            assertNotNull(nextTarget);
            activity.fragment.revealSearchPreference(nextTarget);
            assertEquals(originalDecorations, list.getItemDecorationCount());
        }
    }

    private static void layoutPreferences(RecyclerView list) {
        list.measure(View.MeasureSpec.makeMeasureSpec(440, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 440, 320);
    }

    @Test
    @Config(qualifiers = "en-rUS")
    public void repeatedMissesReuseEmptyRowsAndUpdateTheSpellingSuggestion() throws InterruptedException {
        Global.initFromShared(RuntimeEnvironment.getApplication());
        try (ActivityController<SettingsActivity> controller =
                 Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            Toolbar toolbar = activity.findViewById(R.id.toolbar);
            drainUi();
            assertTrue(toolbar.getMenu().performIdentifierAction(R.id.open_settings_search, 0));
            InlineSearchBar search = activity.findViewById(R.id.settings_search_bar);
            RecyclerView results = activity.findViewById(R.id.settings_search_results);
            SettingsSearchAdapter adapter = (SettingsSearchAdapter) results.getAdapter();
            TextView message = activity.findViewById(R.id.settings_search_message);
            TextView suggestion = activity.findViewById(R.id.settings_search_suggestion);

            search.setQuery("proxy");
            await(() -> adapter.getItemCount() > 0);
            search.setQuery("zxqvv");
            await(() -> adapter.getItemCount() == 0);
            List<?> emptyRows = adapter.getCurrentList();
            assertEquals(activity.getString(R.string.settings_search_empty), message.getText().toString());
            assertEquals(View.GONE, suggestion.getVisibility());

            search.setQuery("proxv");
            drainUi();
            assertSame(emptyRows, adapter.getCurrentList());
            assertEquals(View.VISIBLE, suggestion.getVisibility());
            assertEquals(activity.getString(R.string.settings_search_suggestion, "proxy"), suggestion.getText().toString());
            search.setQuery("zxqvv");
            drainUi();
            assertSame(emptyRows, adapter.getCurrentList());
            assertEquals(View.GONE, suggestion.getVisibility());

            search.setQuery("proxv");
            assertTrue(suggestion.performClick());
            await(() -> adapter.getItemCount() > 0);
            assertEquals("proxy", search.getQuery().toString());
            assertEquals(View.GONE, message.getVisibility());
            assertEquals(View.GONE, suggestion.getVisibility());
        }
    }

    @Test
    public void quickSwitchUsesTheSamePreferenceAndReaderStateAsTheSettingsRow() {
        Application application = RuntimeEnvironment.getApplication();
        SharedPreferences preferences = application.getSharedPreferences("Settings", 0);
        String key = application.getString(R.string.preference_key_disable_lock);
        preferences.edit().remove(key).apply();
        Global.initFromShared(application);
        try (ActivityController<SettingsActivity> controller =
                 Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            SettingsSearchCatalog.Entry keepAwake = SettingsSearchCatalog.load(activity.getResources()).stream()
                .filter(entry -> key.equals(entry.key)).findFirst().orElseThrow();
            assertEquals(Boolean.FALSE, activity.searchSwitchChecked(keepAwake));
            assertTrue(activity.toggleSearchSwitch(keepAwake));
            assertTrue(preferences.getBoolean(key, false));
            assertTrue(Global.isLockScreen());

            SwitchPreferenceCompat original = activity.fragment.findPreference(key);
            assertNotNull(original);
            original.performClick();
            assertEquals(Boolean.FALSE, activity.searchSwitchChecked(keepAwake));
            assertFalse(preferences.getBoolean(key, true));
            assertFalse(Global.isLockScreen());

            original.setOnPreferenceChangeListener((preference, value) -> false);
            assertFalse(activity.toggleSearchSwitch(keepAwake));
            assertEquals(Boolean.FALSE, activity.searchSwitchChecked(keepAwake));
            assertFalse(Global.isLockScreen());
        } finally {
            preferences.edit().remove(key).apply();
            Global.initFromShared(application);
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
