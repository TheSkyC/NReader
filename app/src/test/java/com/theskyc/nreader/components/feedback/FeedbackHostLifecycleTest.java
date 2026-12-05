package com.theskyc.nreader.components.feedback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.content.ContextWrapper;
import android.content.Context;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.tabs.TabLayout;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.views.CacheStatusIndicator;
import com.theskyc.nreader.components.widgets.InlineSearchBar;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FeedbackHostLifecycleTest {
    private ActivityController<?> controller;
    private android.content.res.Resources changedResources;
    private android.content.res.Configuration originalConfiguration;

    @Before
    public void clearFeedback() {
        FeedbackCenter.onProcessBackground();
    }

    @After
    public void clearFeedbackAfterTest() {
        if (changedResources != null) {
            changedResources.updateConfiguration(originalConfiguration, changedResources.getDisplayMetrics());
            changedResources = null;
            originalConfiguration = null;
        }
        if (controller != null) controller.pause().stop().destroy();
        FeedbackCenter.onProcessBackground();
        controller = null;
    }

    @Test
    public void searchInputRemainsInSearchBarAcrossFocusTransitions() {
        ActivityController<SearchLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(SearchLayoutFeedbackActivity.class);
        controller = activityController;
        SearchLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        layout(content);
        InlineSearchBar search = activity.findViewById(R.id.toolbar);
        View searchBar = activity.findViewById(R.id.toolbar);
        EditText input = search.getEditText();
        input.setText("same input");

        assertSame(searchBar, ((View) input.getParent()).getParent());
        assertFalse(search.isEditing());
        search.show();
        assertTrue(search.isEditing());
        assertSame(searchBar, ((View) input.getParent()).getParent());
        assertEquals("same input", input.getText().toString());

        search.hide();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(search.isEditing());
        assertSame(searchBar, ((View) input.getParent()).getParent());
        assertEquals("same input", input.getText().toString());
    }

    @Test
    public void activeScreenShowsAccessibleCardAndInvokesActionOnceWithoutMovingFocus() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        EditText input = new EditText(activity);
        ((ViewGroup) content.getChildAt(0)).addView(input);
        layout(content);
        assertTrue(input.requestFocus());
        assertEquals(input, content.findFocus());
        AtomicInteger actionCalls = new AtomicInteger();
        FeedbackCenter.show(new ContextWrapper(activity), new FeedbackMessage("Favorite removed",
            FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.NORMAL,
            "favorite", 5000, false, "Undo", ignored -> actionCalls.incrementAndGet()));

        FeedbackHostView host = null;
        for (int index = 0; index < content.getChildCount(); index++) {
            if (content.getChildAt(index) instanceof FeedbackHostView) {
                host = (FeedbackHostView) content.getChildAt(index);
            }
        }
        assertNotNull(host);
        assertFalse(host.isFocusable());
        assertTrue(host.getChildCount() > 0);
        assertEquals(input, content.findFocus());

        MaterialButton action = findAction(host);
        assertNotNull(action);
        action.performClick();
        action.performClick();

        assertEquals(1, actionCalls.get());
        assertEquals(input, content.findFocus());
    }

    @Test
    public void inlineSearchKeepsPageAndFeedbackAccessibleWithoutMovingFocus() {
        ActivityController<SearchLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(SearchLayoutFeedbackActivity.class);
        controller = activityController;
        SearchLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        layout(content);
        InlineSearchBar search = activity.findViewById(R.id.toolbar);
        search.show();
        assertTrue(search.getEditText().hasFocus());
        FeedbackCenter.show(activity, new FeedbackMessage("Problem", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "search-inline", 5000, false, "Retry", ignored -> { }));
        View host = content.getChildAt(content.getChildCount() - 1);
        assertTrue(accessiblePath(host));
        assertTrue(accessiblePath(search.getEditText()));
        assertTrue(accessiblePath(activity.findViewById(R.id.search_submit)));
        assertTrue(search.getEditText().hasFocus());
        FeedbackCenter.detach(activity);
        FeedbackCenter.attach(activity, true);
        assertTrue(accessiblePath(content.getChildAt(content.getChildCount() - 1)));
        assertTrue(accessiblePath(search.getEditText()));
        assertTrue(search.getEditText().hasFocus());
    }

    private static boolean accessiblePath(View view) {
        for (View current = view; current != null; ) {
            if (current.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                return false;
            }
            android.view.ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return true;
    }

    @Test
    public void galleryFeedbackDoesNotCoverTabs() {
        ActivityController<GalleryLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(GalleryLayoutFeedbackActivity.class);
        controller = activityController;
        GalleryLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        TabLayout tabs = activity.findViewById(R.id.gallery_tabs);
        layout(content, 1080, 1920);
        FeedbackCenter.show(activity, new FeedbackMessage("Problem", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "gallery-tabs", 5000, false, null, null));
        for (int pass = 0; pass < 4; pass++) {
            layout(content, 1080, 1920);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        FeedbackHostView host = null;
        for (int index = 0; index < content.getChildCount(); index++) {
            if (content.getChildAt(index) instanceof FeedbackHostView) {
                host = (FeedbackHostView) content.getChildAt(index);
            }
        }
        assertNotNull(host);
        assertTrue(tabs.getHeight() > 0);
        assertTrue("Feedback overlaps gallery tabs", screenBounds(host.getChildAt(0)).top >= screenBounds(tabs).bottom);
    }

    @Test
    public void expandedTagSearchKeepsFeedbackBelowSearchToolbar() {
        ActivityController<TagSearchFeedbackActivity> activityController =
            Robolectric.buildActivity(TagSearchFeedbackActivity.class);
        controller = activityController;
        TagSearchFeedbackActivity activity = activityController.setup().get();
        InlineSearchBar search = activity.findViewById(R.id.toolbar);
        ViewGroup content = activity.findViewById(android.R.id.content);
        search.show();
        layout(content, 1080, 1920);
        FeedbackCenter.show(activity, new FeedbackMessage("Problem", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "search-position", 5000, false, null, null));
        for (int pass = 0; pass < 4; pass++) {
            layout(content, 1080, 1920);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        FeedbackHostView host = null;
        for (int index = 0; index < content.getChildCount(); index++) {
            if (content.getChildAt(index) instanceof FeedbackHostView) {
                host = (FeedbackHostView) content.getChildAt(index);
            }
        }
        assertNotNull(host);
        assertTrue(search.isEditing());
        assertSame(search, search.getEditText().getParent().getParent());
        int[] toolbarPosition = new int[2];
        int[] cardPosition = new int[2];
        View toolbar = activity.findViewById(R.id.toolbar);
        toolbar.getLocationOnScreen(toolbarPosition);
        host.getChildAt(0).getLocationOnScreen(cardPosition);
        assertTrue("Feedback overlaps the expanded search toolbar: card="
                + screenBounds(host.getChildAt(0)) + " toolbar=" + screenBounds(toolbar),
            cardPosition[1] >= toolbarPosition[1] + toolbar.getHeight());
    }

    @Test
    public void favoriteSearchMovesActiveFeedbackAndRestoresAccessibility() {
        ActivityController<FavoriteLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(FavoriteLayoutFeedbackActivity.class);
        controller = activityController;
        FavoriteLayoutFeedbackActivity activity = activityController.setup().get();
        InlineSearchBar search = activity.findViewById(R.id.favorite_search_bar);
        View results = activity.findViewById(R.id.master_layout);
        ViewGroup originalParent = (ViewGroup) results.getParent();
        View page = activity.findViewById(R.id.refresher);
        FrameLayout slot = activity.findViewById(R.id.feedback_host_slot);
        FeedbackCenter.show(activity, new FeedbackMessage("Problem", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "favorite-search", 5000, false, "Retry", ignored -> { }));
        View host = slot.getChildAt(0);

        search.show();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertSame(originalParent, results.getParent());
        assertSame(activity.findViewById(R.id.favorite_search_bar), search.getEditText().getParent().getParent());
        assertTrue(accessiblePath(host));
        assertTrue(accessiblePath(page));
        assertTrue(accessiblePath(activity.findViewById(R.id.toolbar)));
        FeedbackCenter.detach(activity);
        FeedbackCenter.attach(activity, true);
        assertTrue(accessiblePath(slot.getChildAt(0)));
        assertTrue(accessiblePath(page));
        assertSame(originalParent, results.getParent());

        search.hide();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(originalParent, results.getParent());
        assertTrue(accessiblePath(slot.getChildAt(0)));
        assertTrue(accessiblePath(activity.findViewById(R.id.toolbar)));
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, page.getImportantForAccessibility());
    }

    @Test
    public void shortNonHomeWindowKeepsFeedbackControlsVisible() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        FrameLayout content = activity.findViewById(android.R.id.content);
        View toolbar = new View(activity);
        toolbar.setId(R.id.toolbar);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int height = Math.round(220 * density);
        ((ViewGroup) content.getChildAt(0)).addView(toolbar, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.round(56 * density)));
        layout(content, width, height);
        String messageText = "One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight";
        AtomicInteger actionCalls = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage(messageText, FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "short-non-home", 5000, false, "Retry",
            ignored -> actionCalls.incrementAndGet()));
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        layout(content, width, height);
        MaterialButton action = findAction(content);
        View close = findDescription(content, activity.getString(R.string.feedback_dismiss));
        assertNotNull(action);
        assertNotNull(close);
        Rect visible = new Rect();
        assertTrue(close.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(close), visible);
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        TextView message = findText(content, messageText);
        assertNotNull(message);
        assertTrue(message.getGlobalVisibleRect(visible));
        assertTrue(visible.height() >= message.getCompoundPaddingTop() + message.getLayout().getLineBottom(0));
        ScrollView messageScroll = findScrollView((View) message.getParent().getParent());
        assertNotNull(messageScroll);
        messageScroll.fullScroll(View.FOCUS_DOWN);
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        assertTrue(message.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(message).bottom, visible.bottom);
        int tallerHeight = Math.round(280 * density);
        for (int pass = 0; pass < 4; pass++) {
            layout(content, width, tallerHeight);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        View card = (View) messageScroll.getParent().getParent();
        int expandedHeight = Math.round(800 * density);
        for (int pass = 0; pass < 4; pass++) {
            layout(content, width, expandedHeight);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue("Compact feedback should not fill an expanded window",
            card.getHeight() < expandedHeight / 2);
        action.performClick();
        action.performClick();
        assertEquals(1, actionCalls.get());
    }

    @Test
    @Config(qualifiers = "w300dp-h220dp")
    public void cancellingSearchFeedbackRestoresPageSpace() {
        ActivityController<SearchLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(SearchLayoutFeedbackActivity.class);
        controller = activityController;
        SearchLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        View page = activity.findViewById(R.id.search_page);
        android.view.ViewParent originalParent = page.getParent();
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int height = Math.round(220 * density);
        layout(content, width, height);
        FeedbackCenter.show(activity, new FeedbackMessage("Unable to load tags",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "cancel-search-error", 5000,
            false, "Retry", ignored -> { }));
        for (int pass = 0; pass < 3; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        FeedbackCenter.cancel(activity, "cancel-search-error");
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        layout(content, width, height);
        content.getViewTreeObserver().dispatchOnPreDraw();
        assertSame(originalParent, page.getParent());
        assertEquals(View.GONE, activity.findViewById(R.id.search_feedback_space).getVisibility());
    }

    @Test
    @Config(qualifiers = "w240dp-h220dp")
    public void searchFallbackKeepsLongActionScrollableAndRestoresExpandedPage() {
        ActivityController<SearchLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(SearchLayoutFeedbackActivity.class);
        controller = activityController;
        SearchLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(240 * density);
        int height = Math.round(220 * density);
        layout(content, width, height);
        FeedbackCenter.show(activity, new FeedbackMessage("Unable to load tags",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "long-search-error", 5000,
            false, "Retry\nthe\noperation", ignored -> { }));
        for (int pass = 0; pass < 16; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
            content.getViewTreeObserver().dispatchOnPreDraw();
        }
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        ViewGroup card = (ViewGroup) host.getChildAt(0);
        MaterialButton action = findAction(card);
        assertNotNull(action);
        assertEquals(3, action.getLayout().getLineCount());
        assertEquals(0, action.getLayout().getEllipsisCount(2));
        assertTrue(card.getChildAt(0) instanceof ScrollView);
        InlineSearchBar search = activity.findViewById(R.id.toolbar);
        View page = activity.findViewById(R.id.search_page);
        assertTrue(page.getParent() instanceof androidx.core.widget.NestedScrollView);
        View searchContent = activity.findViewById(R.id.search_results_scroll);
        search.show();
        View close = findDescription(card, activity.getString(R.string.feedback_dismiss));
        assertNotNull(close);
        close.performClick();
        assertEquals(View.GONE, activity.findViewById(R.id.search_feedback_space).getVisibility());
        search.hide();
        assertEquals(page, searchContent.getParent());
    }

    @Test
    @Config(qualifiers = "w300dp-h220dp")
    public void searchFeedbackAndSubmitRemainAccessibleInShortWindow() {
        ActivityController<SearchLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(SearchLayoutFeedbackActivity.class);
        controller = activityController;
        SearchLayoutFeedbackActivity activity = activityController.setup().get();
        changedResources = activity.getResources();
        originalConfiguration = new android.content.res.Configuration(changedResources.getConfiguration());
        android.content.res.Configuration configuration = new android.content.res.Configuration(originalConfiguration);
        configuration.fontScale = 1.5f;
        changedResources.updateConfiguration(configuration, changedResources.getDisplayMetrics());
        ViewGroup content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int height = Math.round(220 * density);
        layout(content, width, height);
        AtomicInteger actionCalls = new AtomicInteger();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        layout(content, width, height);
        View toolbar = activity.findViewById(R.id.toolbar);
        toolbar.setFocusableInTouchMode(true);
        assertTrue(toolbar.requestFocus());
        AccessibilityManager accessibilityManager = (AccessibilityManager) activity.getSystemService(
            Context.ACCESSIBILITY_SERVICE);
        org.robolectric.Shadows.shadowOf(accessibilityManager).setEnabled(true);
        org.robolectric.Shadows.shadowOf(accessibilityManager).setTouchExplorationEnabled(true);
        assertTrue(toolbar.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
        FeedbackCenter.show(activity, new FeedbackMessage("Unable to load tags",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "search-error", 5000,
            false, "Retry\noperation", ignored -> actionCalls.incrementAndGet()));
        assertTrue("Showing feedback should retain accessibility focus", toolbar.isAccessibilityFocused());
        for (int pass = 0; pass < 16; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
            content.getViewTreeObserver().dispatchOnPreDraw();
        }
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        View submit = activity.findViewById(R.id.search_submit);
        View page = activity.findViewById(R.id.search_page);
        assertTrue(page.getParent() instanceof androidx.core.widget.NestedScrollView);
        assertEquals(View.INVISIBLE, activity.findViewById(R.id.search_feedback_space).getVisibility());
        assertTrue("Search input should retain focus during fallback", toolbar.hasFocus());
        assertTrue("Search input should retain accessibility focus during fallback", toolbar.isAccessibilityFocused());
        androidx.core.widget.NestedScrollView pageScroll = (androidx.core.widget.NestedScrollView) page.getParent();
        MaterialButton action = findAction(card);
        View close = findDescription(card, activity.getString(R.string.feedback_dismiss));
        Rect visible = new Rect();
        assertNotNull(action);
        assertNotNull(close);
        assertTrue(close.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(close), visible);
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        assertTrue(action.getLayout().getLineCount() > 1);
        assertEquals(0, action.getLayout().getEllipsisCount(action.getLayout().getLineCount() - 1));
        assertTrue("Action height=" + action.getHeight() + " text=" + action.getLayout().getHeight()
            + " padding=" + action.getCompoundPaddingTop() + "," + action.getCompoundPaddingBottom()
            + " card=" + screenBounds(card), action.getHeight() >= action.getLayout().getHeight()
            + action.getCompoundPaddingTop() + action.getCompoundPaddingBottom());
        TextView message = findText(card, "Unable to load tags");
        assertNotNull(message);
        assertTrue("Feedback message must be visible", message.getGlobalVisibleRect(visible));
        for (int pass = 0; pass < 12; pass++) {
            layout(content, Math.round(240 * density), height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        assertTrue("Action text must fit after narrowing", action.getHeight() >= action.getLayout().getHeight()
            + action.getCompoundPaddingTop() + action.getCompoundPaddingBottom());
        for (int pass = 0; pass < 12; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        pageScroll.setSmoothScrollingEnabled(false);
        pageScroll.fullScroll(View.FOCUS_DOWN);
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue(submit.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(submit), visible);
        assertFalse(Rect.intersects(screenBounds(card), screenBounds(submit)));
        pageScroll.fullScroll(View.FOCUS_UP);
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        activity.findViewById(R.id.search_actions).setVisibility(View.GONE);
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, Math.round(400 * density));
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        activity.findViewById(R.id.search_actions).setVisibility(View.VISIBLE);
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        InlineSearchBar expandedSearch = activity.findViewById(R.id.toolbar);
        androidx.core.widget.NestedScrollView searchContent = activity.findViewById(R.id.search_results_scroll);
        expandedSearch.show();
        assertTrue(expandedSearch.isEditing());
        assertTrue(accessiblePath(host));
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue("Feedback action should remain visible in expanded search", action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        pageScroll.setSmoothScrollingEnabled(false);
        pageScroll.fullScroll(View.FOCUS_DOWN);
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue("Search submit should be reachable after expanded results scroll: page="
                + ((androidx.core.widget.NestedScrollView) page.getParent()).getScrollY()
                + " results=" + searchContent.getScrollY()
                + "/" + searchContent.getChildAt(0).getHeight() + " viewport=" + searchContent.getHeight()
                + " submit=" + screenBounds(submit), submit.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(submit), visible);
        assertFalse("Expanded search submit must not be covered by feedback",
            Rect.intersects(screenBounds(card), screenBounds(submit)));
        Rect clip = card.getClipBounds();
        assertNotNull(clip);
        Rect pageVisible = new Rect();
        assertTrue(pageScroll.getGlobalVisibleRect(pageVisible));
        Rect clippedCard = screenBounds(card);
        clippedCard.top += clip.top;
        clippedCard.bottom = screenBounds(card).top + clip.bottom;
        assertTrue("Feedback clip should stay inside its page viewport: page=" + pageVisible + " card="
                + screenBounds(card) + " clip=" + clip + " clipped=" + clippedCard,
            clip.isEmpty() || pageVisible.contains(clippedCard));
        card.setTranslationY(0f);
        content.getViewTreeObserver().dispatchOnGlobalLayout();
        clip = card.getClipBounds();
        clippedCard = screenBounds(card);
        clippedCard.top += clip.top;
        clippedCard.bottom = screenBounds(card).top + clip.bottom;
        assertTrue("Settled feedback clip should stay inside its page viewport: page=" + pageVisible + " card="
                + screenBounds(card) + " clip=" + clip + " clipped=" + clippedCard,
            clip.isEmpty() || pageVisible.contains(clippedCard));
        if (clip.top > 0) {
            android.view.MotionEvent down = android.view.MotionEvent.obtain(0, 0,
                android.view.MotionEvent.ACTION_DOWN, 1, 0, 0);
            assertFalse("Clipped feedback must not intercept input", card.dispatchTouchEvent(down));
            down.recycle();
        }
        pageScroll.fullScroll(View.FOCUS_UP);
        expandedSearch.hide();
        assertEquals(page, searchContent.getParent());
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        View focusedBeforeAction = content.findFocus();
        action.performClick();
        assertEquals(1, actionCalls.get());
        assertSame(pageScroll, page.getParent());
        assertEquals(View.GONE, activity.findViewById(R.id.search_feedback_space).getVisibility());
        assertSame("Dismissing feedback should not change search focus", focusedBeforeAction, content.findFocus());
    }

    @Test
    @Config(qualifiers = "w300dp-h220dp")
    public void searchFallbackActivatesWhenFeedbackAppearsAfterExpansion() {
        ActivityController<SearchLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(SearchLayoutFeedbackActivity.class);
        controller = activityController;
        SearchLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int height = Math.round(220 * density);
        InlineSearchBar search = activity.findViewById(R.id.toolbar);
        layout(content, width, height);
        search.show();
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        AtomicInteger actionCalls = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("Unable to load tags",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "expanded-search-error", 5000,
            false, "Retry operation", ignored -> actionCalls.incrementAndGet()));
        for (int pass = 0; pass < 16; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        assertNotNull(findAction(card));
        assertEquals(View.INVISIBLE, activity.findViewById(R.id.search_feedback_space).getVisibility());
        androidx.core.widget.NestedScrollView results = activity.findViewById(R.id.search_page_scroll);
        results.setSmoothScrollingEnabled(false);
        long now = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down = android.view.MotionEvent.obtain(now, now,
            android.view.MotionEvent.ACTION_DOWN, 10, 20, 0);
        android.view.MotionEvent move = android.view.MotionEvent.obtain(now, now + 20,
            android.view.MotionEvent.ACTION_MOVE, 10, -80, 0);
        android.view.MotionEvent up = android.view.MotionEvent.obtain(now, now + 40,
            android.view.MotionEvent.ACTION_UP, 10, -80, 0);
        card.dispatchTouchEvent(down);
        card.dispatchTouchEvent(move);
        card.dispatchTouchEvent(up);
        down.recycle();
        move.recycle();
        up.recycle();
        assertTrue("Dragging the feedback header should scroll search results: scroll=" + results.getScrollY()
                + " range=" + results.getChildAt(0).getHeight() + " viewport=" + results.getHeight()
                + " card=" + screenBounds(card) + " clip=" + card.getClipBounds(), results.getScrollY() > 0);
        assertEquals("Dragging must not invoke the action", 0, actionCalls.get());
        results.fullScroll(View.FOCUS_DOWN);
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        View submit = activity.findViewById(R.id.search_submit);
        Rect visible = new Rect();
        assertTrue(submit.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(submit), visible);
        assertFalse(Rect.intersects(screenBounds(card), screenBounds(submit)));
        results.scrollTo(0, 0);
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        MaterialButton action = findAction(card);
        Rect cardBounds = screenBounds(card);
        Rect actionBounds = screenBounds(action);
        Rect actionVisible = new Rect();
        assertTrue("Action must be visible after returning to the top: card=" + cardBounds
            + " action=" + actionBounds, action.getGlobalVisibleRect(actionVisible));
        assertEquals("Action must be fully visible after returning to the top", actionBounds, actionVisible);
        float tapX = actionBounds.centerX() - cardBounds.left;
        float tapY = actionBounds.centerY() - cardBounds.top;
        long tapTime = android.os.SystemClock.uptimeMillis();
        MotionEvent tapDown = MotionEvent.obtain(tapTime, tapTime, MotionEvent.ACTION_DOWN, tapX, tapY, 0);
        MotionEvent tapUp = MotionEvent.obtain(tapTime, tapTime + 20, MotionEvent.ACTION_UP, tapX, tapY, 0);
        card.dispatchTouchEvent(tapDown);
        assertTrue("Action should receive the touch down", action.isPressed());
        card.dispatchTouchEvent(tapUp);
        tapDown.recycle();
        tapUp.recycle();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Action should work after a canceled drag", 1, actionCalls.get());
        assertEquals(View.GONE, activity.findViewById(R.id.search_feedback_space).getVisibility());
        search.hide();
        assertSame(activity.findViewById(R.id.search_page), results.getChildAt(0));
    }

    @Test
    @Config(qualifiers = "w300dp-h220dp")
    public void compactSearchFeedbackDismissesImeWhenNoCardViewportRemains() {
        ActivityController<SearchLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(SearchLayoutFeedbackActivity.class);
        controller = activityController;
        SearchLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int fullHeight = Math.round(220 * density);
        int resizedHeight = Math.round(140 * density);
        layout(content, width, fullHeight);
        InlineSearchBar search = activity.findViewById(R.id.toolbar);
        search.show();
        EditText input = search.getEditText();
        input.requestFocus();
        InputMethodManager inputMethodManager = (InputMethodManager) activity.getSystemService(
            Context.INPUT_METHOD_SERVICE);
        inputMethodManager.showSoftInput(input, 0);
        org.robolectric.shadows.ShadowInputMethodManager inputMethodShadow =
            org.robolectric.Shadows.shadowOf(inputMethodManager);
        assertTrue(inputMethodShadow.isSoftInputVisible());
        View decor = activity.getWindow().getDecorView().getRootView();
        decor.setPadding(decor.getPaddingLeft(), decor.getPaddingTop(), decor.getPaddingRight(),
            Math.round(180 * density));
        layout(content, width, resizedHeight);
        content.getViewTreeObserver().dispatchOnGlobalLayout();
        FeedbackCenter.show(activity, new FeedbackMessage("Unable to load tags",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "ime-search-error", 5000,
            false, "Retry", ignored -> { }));
        for (int pass = 0; pass < 12; pass++) {
            layout(content, width, resizedHeight);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertFalse("The keyboard should yield when it leaves no readable feedback viewport",
            inputMethodShadow.isSoftInputVisible());
        assertTrue("Dismissing the keyboard should retain search focus", input.hasFocus());
        decor.setPadding(decor.getPaddingLeft(), decor.getPaddingTop(), decor.getPaddingRight(), 0);
        layout(content, width, fullHeight);
        for (int pass = 0; pass < 12; pass++) {
            layout(content, width, fullHeight);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        Rect visible = new Rect();
        assertTrue(findAction(card).getGlobalVisibleRect(visible));
        assertEquals("Action must be fully visible after restoring the window height",
            screenBounds(findAction(card)), visible);
    }

    @Test
    @Config(qualifiers = "w300dp-h220dp")
    public void longSearchFeedbackHandsTheSameDragToThePageAtItsEdge() {
        ActivityController<SearchLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(SearchLayoutFeedbackActivity.class);
        controller = activityController;
        SearchLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int height = Math.round(220 * density);
        InlineSearchBar search = activity.findViewById(R.id.toolbar);
        layout(content, width, height);
        search.show();
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        FeedbackCenter.show(activity, new FeedbackMessage(
            "One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight\nNine\nTen\nEleven\nTwelve\n"
                + "Thirteen\nFourteen\nFifteen\nSixteen\nSeventeen\nEighteen\nNineteen\nTwenty\n"
                + "Twenty one\nTwenty two\nTwenty three\nTwenty four",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "long-search-error", 120000,
            false, "Retry", ignored -> { }));
        for (int pass = 0; pass < 16; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        ScrollView messageScroll = findScrollView(card);
        assertNotNull(messageScroll);
        assertTrue("Long feedback must have its own scrolling region: child="
                + messageScroll.getChildAt(0).getHeight() + " viewport=" + messageScroll.getHeight()
                + " scrollY=" + messageScroll.getScrollY() + " card=" + screenBounds(card),
            messageScroll.canScrollVertically(1));
        messageScroll.scrollTo(0, Math.max(0, messageScroll.getChildAt(0).getHeight()
            - messageScroll.getHeight() - Math.round(10 * density)));
        androidx.core.widget.NestedScrollView results = activity.findViewById(R.id.search_page_scroll);
        Rect visible = new Rect();
        assertTrue(messageScroll.getGlobalVisibleRect(visible));
        Rect cardBounds = screenBounds(card);
        long now = SystemClock.uptimeMillis();
        float x = visible.centerX();
        float y = visible.centerY();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        down.offsetLocation(-cardBounds.left, -cardBounds.top);
        card.dispatchTouchEvent(down);
        down.recycle();
        MotionEvent firstMove = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_MOVE, x, y - 40 * density, 0);
        firstMove.offsetLocation(-cardBounds.left, -cardBounds.top);
        card.dispatchTouchEvent(firstMove);
        firstMove.recycle();
        assertFalse("Message must be at its lower edge", messageScroll.canScrollVertically(1));
        MotionEvent move = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_MOVE, x, y - 80 * density, 0);
        move.offsetLocation(-cardBounds.left, -cardBounds.top);
        card.dispatchTouchEvent(move);
        move.recycle();
        assertTrue("The same drag should continue scrolling the search results", results.getScrollY() > 0);
        int pagePosition = results.getScrollY();
        MotionEvent.PointerProperties first = new MotionEvent.PointerProperties();
        first.id = 0;
        first.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerProperties second = new MotionEvent.PointerProperties();
        second.id = 1;
        second.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords firstPosition = new MotionEvent.PointerCoords();
        firstPosition.x = x;
        firstPosition.y = y - 80 * density;
        firstPosition.pressure = 1;
        firstPosition.size = 1;
        MotionEvent.PointerCoords secondPosition = new MotionEvent.PointerCoords();
        secondPosition.x = x;
        secondPosition.y = y - 50 * density;
        secondPosition.pressure = 1;
        secondPosition.size = 1;
        MotionEvent.PointerProperties[] pointers = {first, second};
        MotionEvent.PointerCoords[] positions = {firstPosition, secondPosition};
        MotionEvent pointerDown = MotionEvent.obtain(now, now + 30,
            MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            2, pointers, positions, 0, 0, 1, 1, 0, 0, 0, 0);
        pointerDown.offsetLocation(-cardBounds.left, -cardBounds.top);
        card.dispatchTouchEvent(pointerDown);
        pointerDown.recycle();
        MotionEvent pointerUp = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_POINTER_UP,
            2, pointers, positions, 0, 0, 1, 1, 0, 0, 0, 0);
        pointerUp.offsetLocation(-cardBounds.left, -cardBounds.top);
        card.dispatchTouchEvent(pointerUp);
        pointerUp.recycle();
        MotionEvent stationaryMove = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_MOVE,
            x, y - 50 * density, 0);
        stationaryMove.offsetLocation(-cardBounds.left, -cardBounds.top);
        card.dispatchTouchEvent(stationaryMove);
        stationaryMove.recycle();
        assertEquals("Switching fingers should not jump the page", pagePosition, results.getScrollY());
        MotionEvent up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, y - 50 * density, 0);
        up.offsetLocation(-cardBounds.left, -cardBounds.top);
        card.dispatchTouchEvent(up);
        up.recycle();
    }

    @Test
    public void randomScreenFeedbackDoesNotCoverShuffleInShortWindow() {
        ActivityController<RandomLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(RandomLayoutFeedbackActivity.class);
        controller = activityController;
        RandomLayoutFeedbackActivity activity = activityController.setup().get();
        changedResources = activity.getResources();
        originalConfiguration = new android.content.res.Configuration(changedResources.getConfiguration());
        android.content.res.Configuration configuration = new android.content.res.Configuration(originalConfiguration);
        configuration.fontScale = 1.5f;
        changedResources.updateConfiguration(configuration, changedResources.getDisplayMetrics());
        ViewGroup content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int height = Math.round(220 * density);
        layout(content, width, height);
        AtomicInteger actionCalls = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("Unable to load gallery",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "random-error", 5000,
            false, "Retry", ignored -> actionCalls.incrementAndGet()));
        for (int pass = 0; pass < 10; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        assertFalse("Feedback covers the shuffle control",
            Rect.intersects(screenBounds(card), screenBounds(activity.findViewById(R.id.shuffle))));
        int compactHeight = card.getHeight();
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, Math.round(400 * density));
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue("Feedback should expand when more space is available", card.getHeight() > compactHeight);
        assertFalse(Rect.intersects(screenBounds(card), screenBounds(activity.findViewById(R.id.shuffle))));
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertFalse(Rect.intersects(screenBounds(card), screenBounds(activity.findViewById(R.id.shuffle))));
        ScrollView scroll = findScrollView(card);
        assertNotNull(scroll);
        scroll.setSmoothScrollingEnabled(false);
        scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
        MaterialButton action = findAction(card);
        Rect visible = new Rect();
        assertNotNull(action);
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals("card=" + screenBounds(card) + " scroll=" + screenBounds(scroll), screenBounds(action), visible);
        action.performClick();
        assertEquals(1, actionCalls.get());
    }

    @Test
    public void nonHomeFeedbackMovesBelowVisiblePrimaryAction() {
        ActivityController<RandomLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(RandomLayoutFeedbackActivity.class);
        controller = activityController;
        RandomLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        androidx.constraintlayout.widget.ConstraintLayout page =
            (androidx.constraintlayout.widget.ConstraintLayout) content.getChildAt(0);
        View control = new View(activity);
        control.setId(R.id.content_state_action);
        int controlWidth = Math.round(140 * activity.getResources().getDisplayMetrics().density);
        int controlHeight = Math.round(48 * activity.getResources().getDisplayMetrics().density);
        int controlTop = Math.round(88 * activity.getResources().getDisplayMetrics().density);
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams controlParams =
            new androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(controlWidth, controlHeight);
        controlParams.leftToLeft = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        controlParams.topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        controlParams.topMargin = controlTop;
        page.addView(control, controlParams);
        layout(content, Math.round(400 * activity.getResources().getDisplayMetrics().density),
            Math.round(800 * activity.getResources().getDisplayMetrics().density));

        FeedbackCenter.show(activity, new FeedbackMessage("Unable to load gallery",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "random-control", 5000,
            false, "Retry", ignored -> { }));
        for (int pass = 0; pass < 8; pass++) {
            layout(content, content.getWidth(), content.getHeight());
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }

        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        assertFalse("Feedback should move below the visible page action",
            Rect.intersects(screenBounds(card), screenBounds(control)));
        assertTrue("Feedback should preserve the safe top inset",
            screenBounds(card).top >= screenBounds(activity.findViewById(R.id.toolbar)).bottom);
    }

    @Test
    public void nonHomeFeedbackIgnoresAnActionClippedOutsideItsContainer() {
        ActivityController<RandomLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(RandomLayoutFeedbackActivity.class);
        controller = activityController;
        RandomLayoutFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        androidx.constraintlayout.widget.ConstraintLayout page =
            (androidx.constraintlayout.widget.ConstraintLayout) content.getChildAt(0);
        float density = activity.getResources().getDisplayMetrics().density;
        FrameLayout viewport = new FrameLayout(activity);
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams viewportParams =
            new androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(
                Math.round(300 * density), Math.round(8 * density));
        viewportParams.leftToLeft = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        viewportParams.topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        viewportParams.topMargin = Math.round(72 * density);
        page.addView(viewport, viewportParams);
        View control = new View(activity);
        control.setId(R.id.content_state_action);
        FrameLayout.LayoutParams controlParams = new FrameLayout.LayoutParams(
            Math.round(300 * density), Math.round(180 * density));
        controlParams.topMargin = Math.round(8 * density);
        viewport.addView(control, controlParams);
        int width = Math.round(400 * density);
        int height = Math.round(800 * density);
        layout(content, width, height);
        assertFalse(control.getGlobalVisibleRect(new Rect()));

        FeedbackCenter.show(activity, new FeedbackMessage("Unable to load gallery",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "clipped-control", 5000,
            false, "Retry", ignored -> { }));
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }

        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        int toolbarBottom = screenBounds(activity.findViewById(R.id.toolbar)).bottom;
        assertTrue("Invisible control must not push feedback down",
            screenBounds(card).top <= toolbarBottom + Math.round(24 * density));
    }

    @Test
    public void compactNonHomeActionFitsLargeText() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        changedResources = activity.getResources();
        originalConfiguration = new android.content.res.Configuration(changedResources.getConfiguration());
        android.content.res.Configuration configuration = new android.content.res.Configuration(
            activity.getResources().getConfiguration());
        configuration.fontScale = 1.5f;
        android.util.DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        activity.getResources().updateConfiguration(configuration, metrics);
        FrameLayout content = activity.findViewById(android.R.id.content);
        View toolbar = new View(activity);
        toolbar.setId(R.id.toolbar);
        int width = Math.round(300 * metrics.density);
        int height = Math.round(220 * metrics.density);
        ((ViewGroup) content.getChildAt(0)).addView(toolbar, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.round(56 * metrics.density)));
        layout(content, width, height);
        FeedbackCenter.show(activity, new FeedbackMessage("One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "large-action", 5000,
            false, "Retry\noperation", ignored -> { }));
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        MaterialButton action = findAction(content);
        assertNotNull(action);
        assertEquals(2, action.getLayout().getLineCount());
        assertTrue("Action text must fit its button", action.getHeight() >= action.getLayout().getHeight()
            + action.getCompoundPaddingTop() + action.getCompoundPaddingBottom());
        Rect visible = new Rect();
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        View close = findDescription(content, activity.getString(R.string.feedback_dismiss));
        assertNotNull(close);
        assertTrue(close.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(close), visible);
        TextView message = findText(content, "One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight");
        assertNotNull(message);
        assertTrue(message.getGlobalVisibleRect(visible));
        assertTrue(visible.height() >= message.getCompoundPaddingTop() + message.getLayout().getLineBottom(0));
    }

    @Test
    public void compactNonHomeLongActionRemainsReadable() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        FrameLayout content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        View toolbar = new View(activity);
        toolbar.setId(R.id.toolbar);
        ((ViewGroup) content.getChildAt(0)).addView(toolbar, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.round(56 * density)));
        int width = Math.round(300 * density);
        int height = Math.round(220 * density);
        layout(content, width, height);
        String label = "Retry this operation\nwith a longer translated action\nand a third line";
        AtomicInteger actionCalls = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "long-compact-action", 5000,
            false, label, ignored -> actionCalls.incrementAndGet()));
        for (int pass = 0; pass < 12; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        MaterialButton action = findAction(content);
        assertNotNull(action);
        assertTrue(action.getLayout().getLineCount() >= 3);
        for (int line = 0; line < action.getLayout().getLineCount(); line++)
            assertEquals(0, action.getLayout().getEllipsisCount(line));
        assertTrue(action.getHeight() >= action.getLayout().getHeight()
            + action.getCompoundPaddingTop() + action.getCompoundPaddingBottom());
        assertEquals(label.length(), action.getLayout().getLineEnd(action.getLayout().getLineCount() - 1));
        ScrollView scroll = (ScrollView) action.getParent().getParent().getParent();
        scroll.fullScroll(View.FOCUS_DOWN);
        TextView message = findText(content, "One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight");
        Rect visible = new Rect();
        assertTrue(message.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(message).bottom, visible.bottom);
        scroll.fullScroll(View.FOCUS_UP);
        assertTrue(action.getGlobalVisibleRect(visible));
        action.performClick();
        assertEquals(1, actionCalls.get());
    }

    @Test
    public void longFeedbackActionFitsWithoutClipping() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        FeedbackCenter.show(activity, new FeedbackMessage("Problem", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "long-action", 5000, false,
            "Retry this operation\nwith a longer translated action label", ignored -> { }));
        View root = activity.findViewById(R.id.master_layout);
        for (int pass = 0; pass < 4; pass++) {
            layout(root);
            root.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        layout(root);
        MaterialButton action = findAction(activity.findViewById(R.id.feedback_host_slot));
        assertNotNull(action);
        assertTrue(action.getLayout().getLineCount() > 1);
        assertEquals(action.getText().length(), action.getLayout().getLineEnd(action.getLayout().getLineCount() - 1));
        assertTrue(action.getHeight() >= action.getLayout().getHeight()
            + action.getCompoundPaddingTop() + action.getCompoundPaddingBottom());
    }

    @Test
    public void actionCanReplaceItsOwnFeedbackWithoutDismissingReplacement() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        FeedbackCenter.show(activity, new FeedbackMessage("Retry failed", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "request", 5000, false, "Retry", host ->
                FeedbackCenter.show(host, new FeedbackMessage("Still unavailable", FeedbackMessage.Category.ERROR,
                    FeedbackMessage.Priority.NORMAL, "request", 5000, false, null, null))));

        ViewGroup content = activity.findViewById(android.R.id.content);
        MaterialButton action = findAction(content);
        assertNotNull(action);
        action.performClick();
        action.performClick();

        assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(content, "Still unavailable"));
        assertNull(findAction(content));
    }

    @Test
    @Config(sdk = 29)
    public void dismissButtonUsesInteractiveAccessibilityTimeoutWithoutAnAction() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        AccessibilityManager manager = (AccessibilityManager) activity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        org.robolectric.Shadows.shadowOf(manager).setInteractiveUiTimeout(10000);
        assertEquals(10000, manager.getRecommendedTimeoutMillis(1000,
            AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS));

        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "saved", 1000, false, null, null));
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);

        assertEquals(View.VISIBLE, activity.findViewById(R.id.feedback_host_slot).getVisibility());
        assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(
            activity.findViewById(android.R.id.content), "Saved"));
    }

    @Test
    public void holdingCardBodyPausesAndThenResumesTimeout() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "saved", 1000, false, null, null));
        View root = activity.findViewById(android.R.id.content);
        layout(root);
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        View card = host.getChildAt(0);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        long downTime = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 1, 1, 0);
        assertTrue(card.dispatchTouchEvent(down));
        down.recycle();

        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);
        assertEquals(View.VISIBLE, slot.getVisibility());
        MotionEvent up = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 1, 1, 0);
        assertTrue(card.dispatchTouchEvent(up));
        up.recycle();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
        assertEquals(View.GONE, slot.getVisibility());
    }

    @Test
    public void cancelledCardPressResumesTimeoutWithoutInvokingAction() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        AtomicInteger actionCalls = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("Unavailable", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "retry", 1000, false, "Retry",
            ignored -> actionCalls.incrementAndGet()));
        View root = activity.findViewById(android.R.id.content);
        layout(root);
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        View card = host.getChildAt(0);
        assertNotNull(findAction(card));
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        long downTime = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 1, 1, 0);
        assertTrue(card.dispatchTouchEvent(down));
        down.recycle();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);
        assertEquals(View.VISIBLE, slot.getVisibility());
        MotionEvent cancel = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 1, 1, 0);
        card.dispatchTouchEvent(cancel);
        cancel.recycle();
        assertEquals(0, actionCalls.get());
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
        assertEquals(View.GONE, slot.getVisibility());
        assertEquals(0, actionCalls.get());
    }

    @Test
    public void touchFromReplacedCardDoesNotPauseReplacementTimeout() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        FeedbackCenter.show(activity, new FeedbackMessage("First", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "same", 1000, false, null, null));
        View root = activity.findViewById(android.R.id.content);
        layout(root);
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        View oldCard = host.getChildAt(0);
        FeedbackCenter.show(activity, new FeedbackMessage("Replacement", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "same", 1000, false, null, null));

        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 1, 1, 0);
        oldCard.dispatchTouchEvent(down);
        down.recycle();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);

        assertEquals(View.GONE, slot.getVisibility());
    }

    @Test
    public void replacementRemovesCardStillExiting() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        FeedbackCenter.show(activity, new FeedbackMessage("First", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "same", 5000, false, null, null));
        View root = activity.findViewById(R.id.master_layout);
        layout(root);
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        FeedbackHostView host = (FeedbackHostView) slot.getChildAt(0);
        View oldCard = host.getChildAt(0);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(host, "dismiss");
        assertEquals(host, oldCard.getParent());

        FeedbackCenter.show(activity, new FeedbackMessage("Replacement", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "same", 5000, false, null, null));

        assertNull(oldCard.getParent());
        assertEquals(1, host.getChildCount());
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
        assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(host, "Replacement"));
    }

    @Test
    public void dismissedPortableFeedbackDoesNotReappearAfterImmediateNavigation() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("Dismissed", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "portable", 5000, true, null, null, completed::incrementAndGet));
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        FeedbackHostView host = (FeedbackHostView) slot.getChildAt(0);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(host, "dismiss");
        FeedbackCenter.detach(activity);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, completed.get());

        try (ActivityController<HomeFeedbackActivity> nextController = Robolectric.buildActivity(HomeFeedbackActivity.class)) {
            HomeFeedbackActivity next = nextController.setup().get();
            assertEquals(View.GONE, next.findViewById(R.id.feedback_host_slot).getVisibility());
            assertNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                next.findViewById(android.R.id.content), "Dismissed"));
        }
    }

    @Test
    public void readerScreenDoesNotAttachFeedbackOverlay() {
        ActivityController<ReaderTestActivity> activityController =
            Robolectric.buildActivity(ReaderTestActivity.class);
        controller = activityController;
        ReaderTestActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);

        for (int index = 0; index < content.getChildCount(); index++) {
            assertFalse(content.getChildAt(index) instanceof FeedbackHostView);
        }
    }

    @Test
    public void reservedFeedbackSlotBecomesVisibleAndIsReleasedWhenHostDetaches() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        FrameLayout slot = activity.findViewById(R.id.feedback_host_slot);
        assertEquals(View.GONE, slot.getVisibility());

        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.ROUTINE, "saved", 3000, false, null, null));

        assertEquals(View.VISIBLE, slot.getVisibility());
        assertTrue(slot.getChildAt(0) instanceof FeedbackHostView);
        FeedbackCenter.detach(activity);
        assertEquals(View.GONE, slot.getVisibility());
    }

    @Test
    public void homeFeedbackDoesNotResizeOrMoveGalleryContent() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        View root = activity.findViewById(R.id.master_layout);
        View gallery = activity.findViewById(R.id.refresher);
        layout(root);
        int originalTop = gallery.getTop();
        int originalHeight = gallery.getHeight();

        FeedbackCenter.show(activity, new FeedbackMessage("Removed from favorites",
            FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.NORMAL,
            "favorite", 5000, false, "Undo", ignored -> { }));
        layout(root);

        assertEquals(View.VISIBLE, activity.findViewById(R.id.feedback_host_slot).getVisibility());
        assertEquals(originalTop, gallery.getTop());
        assertEquals(originalHeight, gallery.getHeight());
    }

    @Test
    public void overlayFeedbackMovesHostToActivityContentWithoutUsingReservedSlot() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        FrameLayout slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup content = activity.findViewById(android.R.id.content);

        FeedbackCenter.show(activity, new FeedbackMessage("Too many requests", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.IMPORTANT, "rate-limit", 5000, false, "Retry", ignored -> { }, true));

        View host = content.getChildAt(content.getChildCount() - 1);
        assertTrue(host instanceof FeedbackHostView);
        assertEquals(content, host.getParent());
        assertEquals(View.GONE, slot.getVisibility());

        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "saved-after-limit", 5000, false, null, null));

        findDescription(host, activity.getString(R.string.feedback_dismiss)).performClick();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(slot, host.getParent());
        assertEquals(View.VISIBLE, slot.getVisibility());
    }

    @Test
    public void visibleBoundsIncludeWindowOffsetForScreenCoordinates() {
        Context context = RuntimeEnvironment.getApplication();
        View root = new View(context) {
            @Override public void getLocationOnScreen(int[] location) {
                location[0] = 30;
                location[1] = 90;
            }
        };
        View viewport = new View(context) {
            @Override public View getRootView() { return root; }
            @Override public boolean getGlobalVisibleRect(Rect bounds, Point offset) {
                bounds.set(10, 20, 210, 220);
                return true;
            }
        };
        Rect bounds = new Rect();
        assertTrue(FeedbackHostView.visibleBoundsOnScreen(viewport, bounds));
        assertEquals(new Rect(40, 110, 240, 310), bounds);
        assertTrue(bounds.contains(50, 300));
        assertFalse(bounds.contains(50, 100));
    }

    @Test
    public void homeFeedbackMovesBelowVisibleGalleryControls() {
        assertEquals(new Point(50, 8), FeedbackHostView.findAvailablePosition(400, 800, 300, 120, 16, 8,
            Collections.singletonList(new Rect(0, 300, 400, 348)), false));
        assertEquals(new Point(50, 156), FeedbackHostView.findAvailablePosition(400, 800, 300, 120, 16, 8,
            Arrays.asList(new Rect(0, 100, 400, 148), new Rect(0, 400, 400, 448)), false));
        assertEquals(new Point(50, 306), FeedbackHostView.findAvailablePosition(400, 800, 300, 120, 16, 8,
            Arrays.asList(new Rect(0, 100, 400, 148), new Rect(0, 250, 400, 298)), false));
    }

    @Test
    public void compactFeedbackUsesSideGapWhenThereIsNoVerticalGap() {
        java.util.List<Rect> controls = Collections.singletonList(new Rect(400, 100, 500, 148));
        assertNull(FeedbackHostView.findAvailablePosition(900, 260, 300, 200, 16, 8, controls, false));
        assertEquals(new Point(92, 8), FeedbackHostView.findAvailablePosition(
            900, 260, 300, 200, 16, 8, controls, true));
        assertNull(FeedbackHostView.findAvailablePosition(320, 180, 300, 200, 8, 8, controls, true));
    }

    @Test
    public void homeFeedbackReservesScrollableSpaceOnlyWhenNoGapExists() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        View root = activity.findViewById(R.id.master_layout);
        View state = activity.findViewById(R.id.content_state);
        activity.findViewById(R.id.refresher).setVisibility(View.GONE);
        state.setVisibility(View.VISIBLE);
        activity.findViewById(R.id.content_state_action).setVisibility(View.VISIBLE);
        activity.findViewById(R.id.page_switcher).setVisibility(View.VISIBLE);
        layout(root, 300, 400);
        int originalStateTop = state.getTop();
        AtomicInteger actionCalls = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage(
            "One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight\nNine\nTen\nEleven\nTwelve",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "tall", 5000,
            false, "Retry", ignored -> actionCalls.incrementAndGet()));

        for (int pass = 0; pass < 16; pass++) {
            layout(root, 300, 400);
            root.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        layout(root, 300, 400);
        View space = activity.findViewById(R.id.feedback_fallback_space);
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        ViewGroup card = (ViewGroup) host.getChildAt(0);
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        assertFalse("Fallback layout should settle", card.isLayoutRequested());
        assertEquals(View.INVISIBLE, space.getVisibility());
        assertTrue(space.getHeight() > 0);
        assertTrue(screenBounds(card).bottom <= screenBounds(state).top);
        assertTrue(screenBounds(card).bottom <= screenBounds(activity.findViewById(R.id.page_switcher)).top);
        View pageRetry = activity.findViewById(R.id.content_state_action);
        Rect retryVisible = new Rect();
        assertTrue(pageRetry.getGlobalVisibleRect(retryVisible));
        assertEquals(screenBounds(pageRetry), retryVisible);
        View close = findDescription(card, activity.getString(R.string.feedback_dismiss));
        assertNotNull(close);
        Rect closeVisible = new Rect();
        assertTrue(close.getGlobalVisibleRect(closeVisible));
        assertEquals(screenBounds(close), closeVisible);
        MaterialButton action = findAction(card);
        assertNotNull(action);
        Rect actionVisible = new Rect();
        assertTrue(action.getGlobalVisibleRect(actionVisible));
        assertEquals(screenBounds(action), actionVisible);
        ScrollView scroll = findScrollView(card);
        assertNotNull(scroll);
        assertTrue(scroll.getChildAt(0).getHeight() > scroll.getHeight());
        scroll.fullScroll(View.FOCUS_DOWN);
        assertTrue(scroll.getScrollY() > 0);
        scroll.fullScroll(View.FOCUS_UP);
        action.performClick();
        assertEquals(1, actionCalls.get());
        assertEquals(View.GONE, space.getVisibility());
        layout(root, 300, 400);
        assertEquals(originalStateTop, state.getTop());
        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "next", 5000, false, null, null));
        for (int pass = 0; pass < 8; pass++) {
            layout(root, 300, 400);
            root.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertEquals(View.GONE, space.getVisibility());
        assertEquals(originalStateTop, state.getTop());
    }

    @Test
    public void shortHomePageErrorCanScrollToRetry() {
        ActivityController<CompactHomeFeedbackActivity> activityController =
            Robolectric.buildActivity(CompactHomeFeedbackActivity.class);
        controller = activityController;
        CompactHomeFeedbackActivity activity = activityController.setup().get();
        FrameLayout content = activity.findViewById(android.R.id.content);
        activity.findViewById(R.id.refresher).setVisibility(View.GONE);
        ViewGroup state = activity.findViewById(R.id.content_state);
        state.setVisibility(View.VISIBLE);
        ((TextView) activity.findViewById(R.id.content_state_message)).setText(
            "Unable to connect to the site");
        View retry = activity.findViewById(R.id.content_state_action);
        retry.setVisibility(View.VISIBLE);
        activity.findViewById(R.id.page_switcher).setVisibility(View.VISIBLE);
        float density = activity.getResources().getDisplayMetrics().density;
        layout(content, Math.round(300 * density), Math.round(220 * density));
        ScrollView scroll = (ScrollView) state.getChildAt(0);
        assertTrue(scroll.getChildAt(0).getHeight() > scroll.getHeight());
        scroll.fullScroll(View.FOCUS_DOWN);
        Rect visible = new Rect();
        assertTrue(retry.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(retry), visible);
    }

    @Test
    public void shortHomeFallbackKeepsControlsVisibleAndPreservesAccessibilityFocus() {
        ActivityController<CompactHomeFeedbackActivity> activityController =
            Robolectric.buildActivity(CompactHomeFeedbackActivity.class);
        controller = activityController;
        CompactHomeFeedbackActivity activity = activityController.setup().get();
        changedResources = activity.getResources();
        originalConfiguration = new android.content.res.Configuration(changedResources.getConfiguration());
        android.content.res.Configuration configuration = new android.content.res.Configuration(originalConfiguration);
        configuration.fontScale = 1.5f;
        changedResources.updateConfiguration(configuration, changedResources.getDisplayMetrics());
        FrameLayout content = activity.findViewById(android.R.id.content);
        activity.findViewById(R.id.refresher).setVisibility(View.GONE);
        activity.findViewById(R.id.content_state).setVisibility(View.VISIBLE);
        View pageRetry = activity.findViewById(R.id.content_state_action);
        pageRetry.setVisibility(View.VISIBLE);
        activity.findViewById(R.id.page_switcher).setVisibility(View.VISIBLE);
        EditText input = new EditText(activity);
        content.addView(input, new FrameLayout.LayoutParams(1, 1,
            android.view.Gravity.TOP | android.view.Gravity.END));
        AccessibilityManager accessibilityManager = (AccessibilityManager) activity.getSystemService(
            Context.ACCESSIBILITY_SERVICE);
        org.robolectric.Shadows.shadowOf(accessibilityManager).setEnabled(true);
        org.robolectric.Shadows.shadowOf(accessibilityManager).setTouchExplorationEnabled(true);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int height = Math.round(220 * density);
        layout(content, width, height);
        input.setFocusableInTouchMode(true);
        assertTrue(input.requestFocus());
        assertEquals(input, content.findFocus());
        assertTrue(input.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
        assertTrue(input.isAccessibilityFocused());
        AtomicInteger actionCalls = new AtomicInteger();
        String messageText = "One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight\nNine\nTen";
        FeedbackCenter.show(activity, new FeedbackMessage(
            messageText,
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "short-window", 5000,
            false, "Retry this operation\nwith a longer translated label", ignored -> actionCalls.incrementAndGet()));
        for (int pass = 0; pass < 16; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        layout(content, width, height);
        assertEquals(View.INVISIBLE, activity.findViewById(R.id.feedback_fallback_space).getVisibility());
        assertEquals(input, content.findFocus());
        assertTrue(input.isAccessibilityFocused());
        View toolbar = activity.findViewById(R.id.toolbar);
        Rect toolbarVisible = new Rect();
        assertTrue(toolbar.getGlobalVisibleRect(toolbarVisible));
        assertEquals(screenBounds(toolbar), toolbarVisible);
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        ViewGroup card = (ViewGroup) host.getChildAt(0);
        FrameLayout.LayoutParams cardParams = (FrameLayout.LayoutParams) card.getLayoutParams();
        assertTrue("Fallback card and top margin exceed the host",
            cardParams.topMargin + card.getHeight() <= host.getHeight());
        assertTrue("Fallback card extends beyond its host",
            screenBounds(card).bottom <= screenBounds(host).bottom);
        View close = findDescription(card, activity.getString(R.string.feedback_dismiss));
        MaterialButton action = findAction(card);
        assertNotNull(close);
        assertNotNull(action);
        Rect visible = new Rect();
        assertTrue(close.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(close), visible);
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        assertTrue(action.getLayout().getLineCount() > 1);
        assertTrue("Action text must fit its button", action.getHeight() >= action.getLayout().getHeight()
            + action.getCompoundPaddingTop() + action.getCompoundPaddingBottom());
        for (int line = 0; line < action.getLayout().getLineCount(); line++) {
            assertEquals("Action text must not be ellipsized", 0, action.getLayout().getEllipsisCount(line));
        }
        TextView message = findText(card, messageText);
        assertNotNull(message);
        ScrollView scroll = findScrollView(card);
        assertNotNull(scroll);
        scroll.setSmoothScrollingEnabled(false);
        scroll.fullScroll(View.FOCUS_DOWN);
        assertTrue(message.getGlobalVisibleRect(visible));
        assertTrue("Fallback message should show its last line", visible.bottom >= screenBounds(message).bottom);
        scroll.fullScroll(View.FOCUS_UP);
        View pageSwitcher = activity.findViewById(R.id.page_switcher);
        assertTrue(pageSwitcher.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(pageSwitcher), visible);
        assertTrue("Feedback overlaps the page switcher",
            screenBounds(card).bottom <= screenBounds(pageSwitcher).top);
        int narrowWidth = Math.round(240 * density);
        for (int pass = 0; pass < 16; pass++) {
            layout(content, narrowWidth, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        layout(content, narrowWidth, height);
        content.getViewTreeObserver().dispatchOnGlobalLayout();
        assertFalse("Fallback layout should settle after resizing", card.isLayoutRequested());
        assertTrue(input.isAccessibilityFocused());
        assertTrue(close.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(close), visible);
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        assertTrue("Action text must fit after resizing", action.getHeight() >= action.getLayout().getHeight()
            + action.getCompoundPaddingTop() + action.getCompoundPaddingBottom());
        for (int line = 0; line < action.getLayout().getLineCount(); line++) {
            assertEquals("Action text must not be ellipsized after resizing", 0,
                action.getLayout().getEllipsisCount(line));
        }
        scroll.fullScroll(View.FOCUS_DOWN);
        assertTrue(message.getGlobalVisibleRect(visible));
        assertTrue("Fallback message should remain scrollable after resizing",
            visible.bottom >= screenBounds(message).bottom);
        scroll.fullScroll(View.FOCUS_UP);
        for (int pass = 0; pass < 16; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        layout(content, width, height);
        assertFalse("Fallback layout should settle after expanding", card.isLayoutRequested());
        assertTrue(input.isAccessibilityFocused());
        assertTrue(action.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(action), visible);
        action.performClick();
        assertEquals(1, actionCalls.get());
        assertEquals(View.GONE, activity.findViewById(R.id.feedback_fallback_space).getVisibility());
    }

    @Test
    @Config(qualifiers = "w900dp-h260dp")
    public void homeFeedbackFindsAnIntermediateWidthBesideAControl() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        View root = activity.findViewById(R.id.master_layout);
        activity.findViewById(R.id.refresher).setVisibility(View.GONE);
        activity.findViewById(R.id.content_state).setVisibility(View.VISIBLE);
        View control = activity.findViewById(R.id.content_state_action);
        control.setVisibility(View.VISIBLE);
        float density = activity.getResources().getDisplayMetrics().density;
        ((ViewGroup) control.getParent()).removeView(control);
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams controlParams =
            new androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(
                Math.round(100 * density), Math.round(48 * density));
        controlParams.startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        controlParams.endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        controlParams.topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        controlParams.topMargin = Math.round(100 * density);
        ((ViewGroup) root).addView(control, controlParams);
        int width = Math.round(900 * density);
        int height = Math.round(260 * density);
        layout(root, width, height);
        FeedbackCenter.show(activity, new FeedbackMessage("One\nTwo\nThree\nFour",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "error", 5000,
            false, "Retry", ignored -> { }));

        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        View card = ((ViewGroup) slot.getChildAt(0)).getChildAt(0);
        boolean deferredDraw = false;
        for (int pass = 0; pass < 12; pass++) {
            layout(root, width, height);
            root.getViewTreeObserver().dispatchOnGlobalLayout();
            if (card.isLayoutRequested()) {
                assertTrue("A pending card layout must defer drawing", root.getViewTreeObserver().dispatchOnPreDraw());
                deferredDraw = true;
            }
        }
        layout(root, width, height);
        Rect visibleControl = new Rect();
        assertTrue("The fixture control must be visible: " + screenBounds(control),
            control.getGlobalVisibleRect(visibleControl));
        assertEquals(control.getWidth(), visibleControl.width());
        assertEquals(control.getHeight(), visibleControl.height());
        assertTrue("The width search should request a new layout", deferredDraw);
        assertTrue("The widest clear position should be tried before 320dp", card.getWidth() > 320 * density);
        assertTrue("The initial 640dp card cannot fit beside the control", card.getWidth() < 640 * density);
        assertFalse(Rect.intersects(screenBounds(card), screenBounds(control)));
    }

    @Test
    public void homeFeedbackAvoidsVisibleCacheControl() {
        RuntimeEnvironment.getApplication().getSharedPreferences("cache_status_position", Context.MODE_PRIVATE)
            .edit().putFloat("x", 0f).putFloat("y", 0f).commit();
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        View root = activity.findViewById(R.id.master_layout);
        View control = activity.findViewById(R.id.cached_content_indicator_button);
        ((CacheStatusIndicator) activity.findViewById(R.id.cached_content_indicator)).showStatus(true, "Cache");
        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "saved", 5000, false, null, null));

        try {
            assertHomeFeedbackAvoidsControl(activity, root, control);
        } finally {
            activity.getSharedPreferences("cache_status_position", Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    @Test
    public void homeFeedbackRepositionsWhenCacheControlMovesWithoutLayout() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        View root = activity.findViewById(R.id.master_layout);
        CacheStatusIndicator indicator = activity.findViewById(R.id.cached_content_indicator);
        indicator.showStatus(true, "Cache");
        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "saved", 5000, false, null, null));
        for (int pass = 0; pass < 4; pass++) {
            layout(root);
            root.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        View card = host.getChildAt(0);
        root.getViewTreeObserver().dispatchOnPreDraw();
        int originalTop = ((FrameLayout.LayoutParams) card.getLayoutParams()).topMargin;

        View control = activity.findViewById(R.id.cached_content_indicator_button);
        control.setX(12);
        control.setY(12);
        assertTrue(Rect.intersects(screenBounds(card), screenBounds(control)));
        assertTrue(root.getViewTreeObserver().dispatchOnPreDraw());

        int movedTop = ((FrameLayout.LayoutParams) card.getLayoutParams()).topMargin;
        assertTrue("Feedback must move below the translated control", movedTop > originalTop);
        host.measure(View.MeasureSpec.makeMeasureSpec(host.getWidth(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(host.getHeight(), View.MeasureSpec.EXACTLY));
        host.layout(host.getLeft(), host.getTop(), host.getRight(), host.getBottom());
        assertFalse(Rect.intersects(screenBounds(card), screenBounds(control)));
        assertFalse(root.getViewTreeObserver().dispatchOnPreDraw());
    }

    @Test
    public void homeFeedbackAvoidsPageRetryWhenGalleryIsHidden() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        View root = activity.findViewById(R.id.master_layout);
        activity.findViewById(R.id.refresher).setVisibility(View.GONE);
        activity.findViewById(R.id.content_state).setVisibility(View.VISIBLE);
        View control = activity.findViewById(R.id.content_state_action);
        control.setVisibility(View.VISIBLE);
        layout(root);
        int[] controlLocation = new int[2];
        int[] rootLocation = new int[2];
        control.getLocationOnScreen(controlLocation);
        root.getLocationOnScreen(rootLocation);
        control.setTranslationY(rootLocation[1] + 30 - controlLocation[1]);
        FeedbackCenter.show(activity, new FeedbackMessage(
            "A longer message that wraps across multiple lines to exercise placement alongside the page retry action. "
                + "The message remains readable and the retry button remains available. "
                + "Additional details wrap across several lines to reach the page action. "
                + "This checks that even an expanded message can avoid the existing control.",
            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL, "error", 5000, false, null, null));

        assertHomeFeedbackAvoidsControl(activity, root, control);
    }

    private static void assertHomeFeedbackAvoidsControl(HomeFeedbackActivity activity, View root, View control) {
        for (int pass = 0; pass < 4; pass++) {
            layout(root);
            root.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        layout(root);
        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        View card = host.getChildAt(0);
        Rect cardBounds = screenBounds(card);
        Rect controlBounds = screenBounds(control);
        int[] hostLocation = new int[2];
        host.getLocationOnScreen(hostLocation);
        int originalLeft = hostLocation[0] + (host.getWidth() - card.getWidth()) / 2;
        int originalTop = hostLocation[1] + Math.round(8 * host.getResources().getDisplayMetrics().density);
        assertTrue("Original card and control " + cardBounds + " " + controlBounds, Rect.intersects(new Rect(originalLeft, originalTop, originalLeft + card.getWidth(),
            originalTop + card.getHeight()), controlBounds));
        assertFalse("Card and control " + cardBounds + " " + controlBounds, Rect.intersects(cardBounds, controlBounds));
    }

    private static Rect screenBounds(View view) {
        assertTrue(view.isShown());
        assertTrue(view.getWidth() > 0 && view.getHeight() > 0);
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        return new Rect(location[0], location[1], location[0] + view.getWidth(), location[1] + view.getHeight());
    }

    @Test
    public void homeFeedbackCentersCorrectlyInRightToLeftLayout() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        View root = activity.findViewById(R.id.master_layout);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "saved", 5000, false, null, null));
        layout(root);
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(root);
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(root);

        ViewGroup slot = activity.findViewById(R.id.feedback_host_slot);
        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        View card = host.getChildAt(0);
        assertTrue(host.getWidth() > 0);
        assertTrue(card.getWidth() > 0);
        assertEquals((host.getWidth() - card.getWidth()) / 2, card.getLeft(), 1);
    }

    @Test
    public void cancellationRemovesPendingRetryAndLeavesOtherFeedbackVisible() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        FrameLayout slot = activity.findViewById(R.id.feedback_host_slot);
        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "save", 5000, false, null, null));
        FeedbackCenter.show(activity, new FeedbackMessage("Retry", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.IMPORTANT, "request", 5000, false, "Retry", ignored -> { }));

        FeedbackCenter.cancel(activity, "request");
        assertEquals(View.VISIBLE, slot.getVisibility());
        assertNull(findAction(slot));
        FeedbackCenter.cancel(activity, "save");
        assertEquals(View.GONE, slot.getVisibility());
    }

    @Test
    public void backgroundCallbacksDoNotQueueFeedbackForNextResume() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        FeedbackCenter.onProcessBackground();
        FeedbackCenter.show(activity, new FeedbackMessage("Late local result", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "local", 5000, false, null, null));
        FeedbackCenter.show(activity, new FeedbackMessage("Late portable result", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.NORMAL, "portable", 5000, true, null, null));

        FeedbackCenter.attach(activity, true);

        assertEquals(View.GONE, activity.findViewById(R.id.feedback_host_slot).getVisibility());
    }

    @Test
    public void portableFeedbackCanCrossForegroundActivityTransition() {
        ActivityController<SlotFeedbackActivity> firstController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = firstController;
        SlotFeedbackActivity first = firstController.setup().get();
        FeedbackCenter.detach(first);
        FeedbackCenter.show(first, new FeedbackMessage("Copied", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "copy", 5000, true, null, null));

        try (ActivityController<SlotFeedbackActivity> nextController =
                 Robolectric.buildActivity(SlotFeedbackActivity.class)) {
            SlotFeedbackActivity next = nextController.setup().get();
            assertEquals(View.VISIBLE, next.findViewById(R.id.feedback_host_slot).getVisibility());
            assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                next.findViewById(android.R.id.content), "Copied"));
        }
    }

    @Test
    public void portableFeedbackSurvivesOverlappingResumedHosts() {
        ActivityController<SlotFeedbackActivity> firstController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = firstController;
        SlotFeedbackActivity first = firstController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.show(first, new FeedbackMessage("Copied", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "copy", 5000, true, null, null, completed::incrementAndGet));

        try (ActivityController<SlotFeedbackActivity> nextController =
                 Robolectric.buildActivity(SlotFeedbackActivity.class)) {
            SlotFeedbackActivity next = nextController.setup().get();
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(0, completed.get());
            assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                next.findViewById(android.R.id.content), "Copied"));
            FeedbackCenter.detach(first);
            assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                next.findViewById(android.R.id.content), "Copied"));
            FeedbackCenter.cancel(next, "copy");
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, completed.get());
        }
    }

    @Test
    public void overlappingHostTransferDoesNotRefreshPortableFeedbackLifetime() {
        ActivityController<SlotFeedbackActivity> firstController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = firstController;
        SlotFeedbackActivity first = firstController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.show(first, new FeedbackMessage("Copied", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "copy", 2000, true, null, null, completed::incrementAndGet));
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);

        try (ActivityController<SlotFeedbackActivity> nextController =
                 Robolectric.buildActivity(SlotFeedbackActivity.class)) {
            SlotFeedbackActivity next = nextController.setup().get();
            assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                next.findViewById(android.R.id.content), "Copied"));
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(1100, TimeUnit.MILLISECONDS);
            assertNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                next.findViewById(android.R.id.content), "Copied"));
            assertEquals(1, completed.get());
        }
    }

    @Test
    public void portableFeedbackExpiresBeforeTheNextActivityResumes() {
        ActivityController<SlotFeedbackActivity> firstController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = firstController;
        SlotFeedbackActivity first = firstController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.show(first, new FeedbackMessage("Copied", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "copy", 1000, true, null, null, completed::incrementAndGet));
        FeedbackCenter.detach(first);

        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);
        assertEquals(1, completed.get());

        try (ActivityController<SlotFeedbackActivity> nextController =
                 Robolectric.buildActivity(SlotFeedbackActivity.class)) {
            SlotFeedbackActivity next = nextController.setup().get();
            assertEquals(View.GONE, next.findViewById(R.id.feedback_host_slot).getVisibility());
            assertNull(com.theskyc.nreader.FeedbackTestSupport.findText(
                next.findViewById(android.R.id.content), "Copied"));
            FeedbackCenter.onProcessBackground();
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, completed.get());
        }
    }

    @Test
    public void queuedFeedbackExpiresEvenWhileAnotherCardRemainsVisible() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("Active", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "active", 5000, false, null, null));
        FeedbackCenter.show(activity, new FeedbackMessage("Pending", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "pending", 1000, false, null, null, completed::incrementAndGet));

        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);

        assertEquals(1, completed.get());
        assertNotNull(com.theskyc.nreader.FeedbackTestSupport.findText(
            activity.findViewById(android.R.id.content), "Active"));
        FeedbackCenter.onProcessBackground();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, completed.get());
    }

    @Test
    public void successfulActionSuppressesCompletionWhenItReplacesItsCard() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("Stopped", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "operation", 5000, false, "Undo", host ->
                FeedbackCenter.show(host, new FeedbackMessage("Resumed", FeedbackMessage.Category.SUCCESS,
                    FeedbackMessage.Priority.NORMAL, "operation", 5000, false, null, null)), completed::incrementAndGet));

        findAction(activity.findViewById(android.R.id.content)).performClick();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(0, completed.get());
    }

    @Test
    public void backgroundRejectionCompletesFeedbackWithoutShowingIt() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.onProcessBackground();
        FeedbackCenter.show(activity, new FeedbackMessage("Stopped", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "stop", 5000, false, null, null, completed::incrementAndGet));
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, completed.get());
    }

    @Test
    public void portableFeedbackCompletesOnlyAfterItsNextHostDismissesIt() {
        ActivityController<SlotFeedbackActivity> firstController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = firstController;
        SlotFeedbackActivity first = firstController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.show(first, new FeedbackMessage("Pending", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "portable", 5000, true, null, null, completed::incrementAndGet));
        FeedbackCenter.detach(first);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, completed.get());

        try (ActivityController<SlotFeedbackActivity> nextController = Robolectric.buildActivity(SlotFeedbackActivity.class)) {
            SlotFeedbackActivity next = nextController.setup().get();
            FeedbackCenter.cancel(next, "portable");
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, completed.get());
            FeedbackCenter.onProcessBackground();
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, completed.get());
        }
    }

    @Test
    public void failedActionStillCompletesWhenItsCardWasReplaced() {
        ActivityController<SlotFeedbackActivity> activityController =
            Robolectric.buildActivity(SlotFeedbackActivity.class);
        controller = activityController;
        SlotFeedbackActivity activity = activityController.setup().get();
        AtomicInteger completed = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("Stopped", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "operation", 5000, false, "Undo", host -> {
                FeedbackCenter.show(host, new FeedbackMessage("Failed", FeedbackMessage.Category.ERROR,
                    FeedbackMessage.Priority.NORMAL, "operation", 5000, false, null, null));
                throw new IllegalStateException("Test failure");
            }, completed::incrementAndGet));

        findAction(activity.findViewById(android.R.id.content)).performClick();
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(1, completed.get());
    }

    private static void layout(View root) {
        layout(root, 400, 800);
    }

    private static void layout(View root, int width, int height) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private static MaterialButton findAction(View view) {
        if (view instanceof MaterialButton) return (MaterialButton) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                MaterialButton found = findAction(group.getChildAt(index));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static View findDescription(View view, String description) {
        if (description.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = findDescription(group.getChildAt(index), description);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static TextView findText(View view, CharSequence text) {
        if (view instanceof TextView && text.equals(((TextView) view).getText())) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                TextView found = findText(group.getChildAt(index), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static ScrollView findScrollView(View view) {
        if (view instanceof ScrollView) return (ScrollView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                ScrollView found = findScrollView(group.getChildAt(index));
                if (found != null) return found;
            }
        }
        return null;
    }

    public static class TestFeedbackActivity extends GeneralActivity {
        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            setContentView(new FrameLayout(this));
        }
    }

    public static class SearchLayoutFeedbackActivity extends GeneralActivity {
        @Override protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            setContentView(R.layout.activity_search);
            findViewById(R.id.search_actions).setVisibility(View.VISIBLE);
        }
    }

    public static class RandomLayoutFeedbackActivity extends GeneralActivity {
        @Override protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            setContentView(R.layout.activity_random);
        }
    }

    public static class ReaderTestActivity extends TestFeedbackActivity {
        @Override
        protected boolean supportsFeedback() {
            return false;
        }
    }

    public static class SlotFeedbackActivity extends GeneralActivity {
        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            FrameLayout root = new FrameLayout(this);
            FrameLayout slot = new FrameLayout(this);
            slot.setId(R.id.feedback_host_slot);
            slot.setVisibility(View.GONE);
            root.addView(slot, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            setContentView(root);
        }
    }

    public static class HomeFeedbackActivity extends GeneralActivity {
        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            setContentView(R.layout.content_main);
        }
    }

    public static class CompactHomeFeedbackActivity extends GeneralActivity {
        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            setContentView(R.layout.app_bar_favorites);
        }
    }

    public static class GalleryLayoutFeedbackActivity extends GeneralActivity {
        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            setContentView(R.layout.app_bar_gallery);
            TabLayout tabs = findViewById(R.id.gallery_tabs);
            tabs.addTab(tabs.newTab().setText("Details"));
            tabs.addTab(tabs.newTab().setText("Pages"));
        }
    }

    public static class FavoriteLayoutFeedbackActivity extends GeneralActivity {
        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            setContentView(R.layout.app_bar_favorites);
            findViewById(R.id.favorite_search_bar).setVisibility(View.VISIBLE);
        }
    }

    public static class TagSearchFeedbackActivity extends GeneralActivity {
        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setTheme(R.style.AppTheme_Material3);
            setContentView(R.layout.activity_tag_filter);
            View toolbar = findViewById(R.id.toolbar);
            int height = getResources().getDimensionPixelSize(R.dimen.tag_search_toolbar_height);
            toolbar.setMinimumHeight(height);
            toolbar.getLayoutParams().height = height;
        }
    }
}
