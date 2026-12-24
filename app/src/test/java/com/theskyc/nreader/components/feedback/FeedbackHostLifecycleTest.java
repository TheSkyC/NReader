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
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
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
        ScrollView messageScroll = findScrollView((View) message.getParent());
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
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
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
    public void veryShortWindowKeepsInformationalFeedbackScrollable() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(300 * density);
        int height = Math.round(36 * density);
        String message = "One\nTwo\nThree\nFour\nFive\nSix";
        FeedbackCenter.show(activity, new FeedbackMessage(message, FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "tiny-notice", 5000, false, null, null));
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        ScrollView scroll = findScrollView(content);
        assertNotNull(scroll);
        assertTrue(scroll.canScrollVertically(1));
        scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
        TextView text = findText(scroll, message);
        Rect visible = new Rect();
        assertNotNull(text);
        assertTrue(text.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(text).bottom, visible.bottom);
    }

    @Test
    @Config(qualifiers = "w300dp-h220dp")
    public void compactSearchFeedbackKeepsImeAndInputFocus() {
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
        assertTrue("Feedback should leave the keyboard visible",
            inputMethodShadow.isSoftInputVisible());
        assertTrue("Feedback should retain search focus", input.hasFocus());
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
    public void randomScreenFeedbackFitsShortWindow() {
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
        assertTrue(card.getBottom() <= host.getHeight());
        int originalTop = card.getTop();
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, Math.round(400 * density));
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertEquals(originalTop, card.getTop());
        for (int pass = 0; pass < 8; pass++) {
            layout(content, width, height);
            content.getViewTreeObserver().dispatchOnGlobalLayout();
        }
        assertTrue(card.getBottom() <= host.getHeight());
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
    public void nonHomeFeedbackStaysAnchoredWhenPageControlMoves() {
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
        assertTrue(Rect.intersects(screenBounds(card), screenBounds(control)));
        assertTrue(screenBounds(card).top >= screenBounds(activity.findViewById(R.id.toolbar)).bottom);
        Rect originalBounds = screenBounds(card);
        control.setTranslationY(controlHeight * 4f);
        content.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(content, content.getWidth(), content.getHeight());
        assertFalse(Rect.intersects(screenBounds(card), screenBounds(control)));
        assertEquals(originalBounds, screenBounds(card));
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
        TextView message = findText(content, "One\nTwo\nThree\nFour\nFive\nSix\nSeven\nEight");
        ScrollView scroll = findScrollView((View) message.getParent());
        ScrollView outerScroll = findScrollView(content);
        if (outerScroll.canScrollVertically(1)) scroll = outerScroll;
        assertTrue(scroll.canScrollVertically(1));
        scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
        Rect visible = new Rect();
        assertTrue(message.getGlobalVisibleRect(visible));
        assertEquals(screenBounds(message).bottom, visible.bottom);
        scroll.scrollTo(0, 0);
        assertTrue(action.getGlobalVisibleRect(visible));
        action.performClick();
        assertEquals(1, actionCalls.get());
    }

    @Test
    public void actionableFeedbackAdaptsToWidthWithoutReplacingItsControls() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        float density = activity.getResources().getDisplayMetrics().density;
        int wide = Math.round(400 * density);
        int narrow = Math.round(240 * density);
        int height = Math.round(600 * density);
        String label = "Download stopped";
        FeedbackCenter.show(activity, new FeedbackMessage(label, FeedbackMessage.Category.WARNING,
            FeedbackMessage.Priority.NORMAL, "stopped", 5000, false, "Undo", ignored -> { }));
        layout(content, wide, height);
        content.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(content, wide, height);

        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        TextView message = findText(card, label);
        MaterialButton action = findAction(card);
        View close = findDescription(card, activity.getString(R.string.feedback_dismiss));
        assertEquals(1, message.getLayout().getLineCount());
        assertEquals(screenBounds(close).centerY(), screenBounds(action).centerY(), 1);
        assertTrue(screenBounds(action).right <= screenBounds(close).left);
        assertTrue(action.getHeight() >= Math.round(48 * density));
        assertTrue(action.requestFocus());
        int inlineHeight = card.getHeight();

        layout(content, narrow, height);
        content.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(content, narrow, height);
        assertTrue(screenBounds(action).top >= screenBounds(close).bottom);
        assertTrue(screenBounds(action).top >= screenBounds(message).bottom);
        assertTrue(card.getHeight() > inlineHeight);
        assertTrue(action.hasFocus());

        int textWidth = message.getWidth() - message.getCompoundPaddingLeft() - message.getCompoundPaddingRight();
        int lineCount = message.getLineCount();
        int shorter = Math.round(400 * density);
        layout(content, narrow, shorter);
        content.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(content, narrow, shorter);
        assertEquals(textWidth, message.getLayout().getWidth());
        assertEquals(lineCount, message.getLineCount());

        layout(content, wide, height);
        content.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(content, wide, height);
        assertEquals(inlineHeight, card.getHeight());
        assertEquals(screenBounds(close).centerY(), screenBounds(action).centerY(), 1);
        assertTrue(action.hasFocus());

        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(content, wide, height);
        assertTrue(screenBounds(close).right <= screenBounds(action).left);
        assertTrue(screenBounds(action).right <= screenBounds(message).left);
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
    public void swipeAcrossActionDismissesWithoutInvokingActionAndDrainsQueue() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        layout(content);
        AtomicInteger actions = new AtomicInteger();
        AtomicInteger dismissals = new AtomicInteger();
        FeedbackCenter.show(activity, new FeedbackMessage("Download stopped", FeedbackMessage.Category.WARNING,
            FeedbackMessage.Priority.NORMAL, "stopped", 5000, false, "Undo",
            ignored -> actions.incrementAndGet(), dismissals::incrementAndGet));
        FeedbackCenter.show(activity, new FeedbackMessage("Next", FeedbackMessage.Category.NEUTRAL,
            FeedbackMessage.Priority.NORMAL, "next", 5000, false, null, null));
        layout(content);
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        Rect action = screenBounds(findAction(card));
        Rect bounds = screenBounds(card);
        float startX = action.centerX() - bounds.left;
        float startY = action.centerY() - bounds.top;

        float distance = -card.getWidth() * 0.6f;
        dragCard(card, startX, startY, distance, distance, MotionEvent.ACTION_UP);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(0, actions.get());
        assertEquals(1, dismissals.get());
        assertNull(findText(host, "Download stopped"));
        assertNotNull(findText(host, "Next"));
    }

    @Test
    public void reversedAndCancelledSwipesSettleBeforeRightSwipeDismisses() {
        ActivityController<TestFeedbackActivity> activityController =
            Robolectric.buildActivity(TestFeedbackActivity.class);
        controller = activityController;
        TestFeedbackActivity activity = activityController.setup().get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        layout(content);
        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "saved", 5000, false, null, null));
        layout(content);
        ViewGroup host = (ViewGroup) content.getChildAt(content.getChildCount() - 1);
        View card = host.getChildAt(0);
        float startX = card.getWidth() / 2f;
        float startY = card.getHeight() / 2f;
        float distance = card.getWidth() * 0.6f;

        dragCard(card, startX, startY, distance, card.getWidth() / 16f, MotionEvent.ACTION_UP);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS);
        assertEquals(0f, card.getTranslationX(), 0.01f);
        assertNotNull(findText(host, "Saved"));

        dragCard(card, startX, startY, distance, distance, MotionEvent.ACTION_CANCEL);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS);
        assertEquals(0f, card.getTranslationX(), 0.01f);
        assertNotNull(findText(host, "Saved"));

        dragCard(card, startX, startY, distance, distance, MotionEvent.ACTION_UP);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS);
        assertEquals(0, host.getChildCount());
    }

    private static void dragCard(View card, float startX, float startY, float distance, float endDistance,
                                 int terminalEvent) {
        View host = (View) card.getParent();
        startX += card.getX();
        startY += card.getY();
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, startX, startY, 0);
        MotionEvent firstMove = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_MOVE,
            startX + distance / 2f, startY, 0);
        MotionEvent secondMove = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_MOVE,
            startX + distance, startY, 0);
        MotionEvent end = MotionEvent.obtain(now, now + 60, terminalEvent, startX + endDistance, startY, 0);
        try {
            assertTrue(host.dispatchTouchEvent(down));
            assertTrue(host.dispatchTouchEvent(firstMove));
            assertTrue(host.dispatchTouchEvent(secondMove));
            assertEquals(distance, card.getTranslationX(), 0.01f);
            assertTrue(host.dispatchTouchEvent(end));
        } finally {
            down.recycle();
            firstMove.recycle();
            secondMove.recycle();
            end.recycle();
        }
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
        assertNotNull(findText(root, "Removed from favorites"));
        FeedbackCenter.cancel(activity, "favorite");
        layout(root);
        assertEquals(originalTop, gallery.getTop());
        assertEquals(originalHeight, gallery.getHeight());
    }

    @Test
    public void bottomFeedbackStaysAbovePaginationAndNextCardReturnsToTop() {
        ActivityController<HomeFeedbackActivity> activityController =
            Robolectric.buildActivity(HomeFeedbackActivity.class);
        controller = activityController;
        HomeFeedbackActivity activity = activityController.setup().get();
        FrameLayout slot = activity.findViewById(R.id.feedback_host_slot);
        View pageSwitcher = activity.findViewById(R.id.page_switcher);
        pageSwitcher.setVisibility(View.VISIBLE);
        View root = activity.findViewById(R.id.master_layout);

        FeedbackCenter.show(activity, new FeedbackMessage("Too many requests", FeedbackMessage.Category.ERROR,
            FeedbackMessage.Priority.IMPORTANT, "rate-limit", 5000, false, "Retry", ignored -> { }, true));
        layout(root);
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(root);

        ViewGroup host = (ViewGroup) slot.getChildAt(0);
        View card = host.getChildAt(0);
        int gap = Math.round(8 * activity.getResources().getDisplayMetrics().density);
        assertEquals(gap, host.getHeight() - card.getBottom());
        assertTrue(screenBounds(card).bottom <= screenBounds(pageSwitcher).top);

        FeedbackCenter.show(activity, new FeedbackMessage("Saved", FeedbackMessage.Category.SUCCESS,
            FeedbackMessage.Priority.NORMAL, "saved-after-limit", 5000, false, null, null));
        findDescription(host, activity.getString(R.string.feedback_dismiss)).performClick();
        layout(root);

        assertSame(host, slot.getChildAt(0));
        assertEquals(gap, host.getChildAt(0).getTop());
        assertNotNull(findText(host, "Saved"));
    }

    @Test
    public void shortHomePageErrorCanScrollToRetry() {
        ActivityController<FavoriteLayoutFeedbackActivity> activityController =
            Robolectric.buildActivity(FavoriteLayoutFeedbackActivity.class);
        controller = activityController;
        FavoriteLayoutFeedbackActivity activity = activityController.setup().get();
        FrameLayout content = activity.findViewById(android.R.id.content);
        activity.findViewById(R.id.favorite_search_bar).setVisibility(View.GONE);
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
    public void homeFeedbackStaysInPlaceWhenCacheControlMoves() {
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
        Rect originalBounds = screenBounds(card);
        View control = activity.findViewById(R.id.cached_content_indicator_button);
        control.setX(card.getLeft());
        control.setY(card.getTop());
        root.getViewTreeObserver().dispatchOnPreDraw();
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        layout(root);

        assertTrue(Rect.intersects(screenBounds(card), screenBounds(control)));
        assertEquals(originalBounds, screenBounds(card));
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
