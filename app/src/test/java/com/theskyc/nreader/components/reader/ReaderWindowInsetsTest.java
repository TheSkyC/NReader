// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.app.Activity;
import android.app.Application;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.DisplayCutoutCompat;
import androidx.core.view.WindowInsetsCompat;

import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 32, application = Application.class)
public class ReaderWindowInsetsTest {
    @Test
    public void overlayUsesCutoutInsetsAtEdgesAndCanRestoreSystemBarInsets() {
        Activity activity = createActivity();
        View root = activity.getWindow().getDecorView();
        ReaderStatusOverlayView overlay = activity.findViewById(R.id.reader_status_overlay);
        overlay.setTimeValue("21:38");
        overlay.setBatteryValue(76, false);
        overlay.setHostState(true, false, false, false, false, false);
        WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 100, 40, 80))
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, 30, 0, 0))
            .build();
        ReaderWindowInsets.apply(root, insets);
        layout(root, 1080, 1920);
        int edge = Math.round(10 * activity.getResources().getDisplayMetrics().density);
        assertEquals(30 + edge, overlay.getChildAt(ReaderStatusSettings.ITEM_TIME).getY(), 0.01f);

        activity.getSharedPreferences("Settings", 0).edit()
            .putBoolean(ReaderStatusSettings.KEY_NEAR_EDGES, false).apply();
        overlay.setSettings(ReaderStatusSettings.load(activity.getSharedPreferences("Settings", 0)));
        layout(root, 1080, 1920);
        assertEquals(100 + edge, overlay.getChildAt(ReaderStatusSettings.ITEM_TIME).getY(), 0.01f);
    }

    @Test
    public void centeredCutoutLeavesTopRightAvailableAndAvoidsItemsMovedToTheCenter() {
        Activity activity = createActivity();
        View root = activity.getWindow().getDecorView();
        ReaderStatusOverlayView overlay = activity.findViewById(R.id.reader_status_overlay);
        DisplayCutoutCompat cutout = new DisplayCutoutCompat(new Rect(0, 96, 0, 0),
            Collections.singletonList(new Rect(470, 0, 610, 96)));
        WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 96, 0, 0))
            .setVisible(WindowInsetsCompat.Type.statusBars(), false)
            .setDisplayCutout(cutout)
            .build();
        ReaderWindowInsets.apply(root, insets);
        overlay.setTimeValue("21:38");
        overlay.setBatteryValue(76, false);
        overlay.setHostState(true, false, false, false, false, false);
        layout(root, 1080, 1920);

        int edge = Math.round(10 * activity.getResources().getDisplayMetrics().density);
        int time = ReaderStatusSettings.ITEM_TIME;
        assertEquals(edge, overlay.getChildAt(time).getY(), 0.01f);
        assertEquals(edge, overlay.getChildAt(ReaderStatusSettings.ITEM_BATTERY).getY(), 0.01f);

        ReaderStatusOverlayView preview = new ReaderStatusOverlayView(activity);
        overlay.copyPreviewStateTo(preview, null);
        layout(preview, 540, 960);
        int previewEdge = Math.round(6 * activity.getResources().getDisplayMetrics().density);
        assertEquals(previewEdge, preview.getChildAt(time).getY(), 0.01f);
        preview.setPosition(time, 0.5f, 0f);
        assertEquals(48f, preview.getChildAt(time).getY(), 0.01f);

        overlay.setEditorMode(true, null);
        overlay.setPosition(time, 0.5f, 0f);
        assertEquals(96f, overlay.getChildAt(time).getY(), 0.01f);

        activity.getSharedPreferences("Settings", 0).edit()
            .putBoolean(ReaderStatusSettings.KEY_NEAR_EDGES, false).apply();
        overlay.setSettings(ReaderStatusSettings.load(activity.getSharedPreferences("Settings", 0)));
        layout(root, 1080, 1920);
        assertEquals(96 + edge, overlay.getChildAt(time).getY(), 0.01f);
    }

    @Test
    public void systemBarVisibilityKeepsBothReaderBoundsStable() {
        Activity activity = createActivity();
        View root = activity.getWindow().getDecorView();
        View pager = activity.findViewById(R.id.container);
        View continuous = activity.findViewById(R.id.continuous_reader);
        continuous.setVisibility(View.VISIBLE);
        root.setPadding(0, 24, 0, 48);
        ReaderWindowInsets.apply(root, insets(Insets.of(0, 24, 0, 48), true));
        layout(root, 1080, 1920);
        Rect pagerBounds = bounds(pager);
        Rect continuousBounds = bounds(continuous);
        View toolbar = activity.findViewById(R.id.reader_toolbar_container);
        View controls = activity.findViewById(R.id.master_layout);
        for (boolean visible : new boolean[]{false, true, false}) {
            toolbar.setVisibility(visible ? View.VISIBLE : View.GONE);
            controls.setVisibility(visible ? View.VISIBLE : View.GONE);
            ReaderWindowInsets.apply(root, insets(Insets.of(0, 24, 0, 48), visible));
            layout(root, 1080, 1920);
            assertEquals(pagerBounds, bounds(pager));
            assertEquals(continuousBounds, bounds(continuous));
        }
        assertEquals(new Rect(0, 0, 1080, 1920), pagerBounds);
        assertEquals(pagerBounds, continuousBounds);
    }

    @Test
    public void controlsRespectLandscapeBarsAndCutoutWithoutShrinkingTheImage() {
        Activity activity = createActivity();
        View root = activity.getWindow().getDecorView();
        WindowInsetsCompat landscape = new WindowInsetsCompat.Builder()
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 0, 48, 0))
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout(), Insets.of(72, 0, 0, 0))
            .build();
        ReaderWindowInsets.apply(root, landscape);
        layout(root, 1920, 1080);
        View toolbar = activity.findViewById(R.id.toolbar);
        View toolbarContainer = activity.findViewById(R.id.reader_toolbar_container);
        View controls = activity.findViewById(R.id.master_layout);
        View controlsContent = activity.findViewById(R.id.page_switcher);
        assertEquals(0, toolbarContainer.getLeft());
        assertEquals(1920, toolbarContainer.getRight());
        assertEquals(72, toolbar.getLeft());
        assertEquals(1920 - 48, toolbar.getRight());
        assertEquals(0, controls.getLeft());
        assertEquals(1920, controls.getRight());
        assertEquals(72, controlsContent.getLeft());
        assertEquals(1920 - 48, controlsContent.getRight());
        assertEquals(new Rect(0, 0, 1920, 1080), bounds(activity.findViewById(R.id.container)));

        ReaderWindowInsets.apply(root, insets(Insets.of(0, 24, 0, 48), false));
        layout(root, 1080, 1920);
        assertEquals(0, toolbar.getLeft());
        assertEquals(1080, toolbar.getRight());
        assertEquals(24, toolbar.getTop());
        assertEquals(0, toolbarContainer.getTop());
        assertEquals(1080, toolbarContainer.getWidth());
        assertTrue(toolbarContainer.getBackground().getOpacity() == android.graphics.PixelFormat.OPAQUE);
        assertEquals(toolbar.getBottom(), toolbarContainer.getBottom());
        assertEquals(1920, controls.getBottom());
        assertEquals(1920 - 48, controls.getTop() + controlsContent.getBottom());
        assertEquals(0, controls.getLeft());
        assertEquals(1080, controls.getRight());
        assertTrue(controls.getBackground().getOpacity() == android.graphics.PixelFormat.OPAQUE);
    }

    @Test
    public void hiddenControlsRotateAndReturnWithoutLeavingViewportMargins() {
        Activity activity = createActivity();
        View root = activity.getWindow().getDecorView();
        View toolbar = activity.findViewById(R.id.reader_toolbar_container);
        View controls = activity.findViewById(R.id.master_layout);
        View continuous = activity.findViewById(R.id.continuous_reader);
        continuous.setVisibility(View.VISIBLE);
        ReaderWindowInsets.apply(root, insets(Insets.of(0, 24, 0, 48), true));
        layout(root, 1080, 1920);
        toolbar.setVisibility(View.GONE);
        controls.setVisibility(View.GONE);
        ReaderWindowInsets.apply(root, insets(Insets.of(0, 24, 0, 48), false));
        layout(root, 1080, 1920);
        assertEquals(new Rect(0, 0, 1080, 1920), bounds(continuous));

        ReaderWindowInsets.apply(root, insets(Insets.of(32, 0, 48, 0), false));
        layout(root, 1920, 1080);
        assertEquals(new Rect(0, 0, 1920, 1080), bounds(continuous));
        toolbar.setVisibility(View.VISIBLE);
        controls.setVisibility(View.VISIBLE);
        ReaderWindowInsets.apply(root, insets(Insets.of(32, 0, 48, 0), true));
        layout(root, 1920, 1080);
        assertEquals(0, toolbar.getLeft());
        assertEquals(1920, toolbar.getRight());
        assertEquals(32, activity.findViewById(R.id.toolbar).getLeft());
        assertEquals(1920 - 48, activity.findViewById(R.id.toolbar).getRight());
        assertEquals(new Rect(0, 0, 1920, 1080), bounds(continuous));
        assertEquals(new Rect(0, 0, 1920, 1080), bounds(activity.findViewById(R.id.container)));
    }

    @Test
    public void controlsAndPageIndicatorAreDrawnAboveBothReaderModes() {
        Activity activity = createActivity();
        View pager = activity.findViewById(R.id.container);
        View continuous = activity.findViewById(R.id.continuous_reader);
        ViewGroup parent = (ViewGroup) pager.getParent();
        for (int id : new int[]{R.id.reader_toolbar_container, R.id.master_layout, R.id.reader_status_overlay}) {
            View overlay = activity.findViewById(id);
            assertTrue(parent.indexOfChild(overlay) > parent.indexOfChild(pager));
            assertTrue(parent.indexOfChild(overlay) > parent.indexOfChild(continuous));
        }
    }

    private Activity createActivity() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.AppTheme_Material3);
        activity.setContentView(R.layout.activity_zoom);
        return activity;
    }

    private WindowInsetsCompat insets(Insets safe, boolean visible) {
        return new WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), visible ? safe : Insets.NONE)
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars(), safe)
            .setVisible(WindowInsetsCompat.Type.systemBars(), visible)
            .build();
    }

    private void layout(View root, int width, int height) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private Rect bounds(View view) {
        return new Rect(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
    }
}
