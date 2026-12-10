package com.theskyc.nreader.components.views;

import android.app.Application;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;

import com.theskyc.nreader.ContextMenuTestSupport;
import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ContextActionMenuTest {
    public static class Host extends AppCompatActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_Material3);
            super.onCreate(state);
        }
    }

    @Test public void placementPrefersAboveAndFallsBackInsteadOfClipping() {
        Rect window = new Rect(10, 30, 400, 700);
        assertEquals(192, ContextActionMenu.placementY(window, new Rect(20, 300, 200, 350), 100, 8));
        assertEquals(108, ContextActionMenu.placementY(window, new Rect(20, 40, 200, 100), 200, 8));
        assertEquals(Integer.MIN_VALUE,
            ContextActionMenu.placementY(window, new Rect(20, 300, 200, 350), 500, 8));
    }

    @Test public void popupWidthAdaptsToContentWithinMinimumAndWindowLimit() {
        assertEquals(176, ContextActionMenu.popupWidth(176, 160, 320));
        assertEquals(160, ContextActionMenu.popupWidth(120, 160, 320));
        assertEquals(240, ContextActionMenu.popupWidth(300, 160, 240));
        assertEquals(180, ContextActionMenu.popupWidth(300, 200, 180));
    }

    @Test public void openingReleaseIsConsumedAndASeparateClickRunsOnlyOnce() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            FrameLayout root = new FrameLayout(controller.get());
            View anchor = new View(controller.get());
            root.addView(anchor, new FrameLayout.LayoutParams(200, 60));
            controller.get().setContentView(root);
            root.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 500, 800);
            anchor.setPressed(true);
            AtomicInteger calls = new AtomicInteger();
            ContextActionMenu menu = new ContextActionMenu(anchor, "Target")
                .action(R.string.edit, calls::incrementAndGet);
            menu.show();
            MotionEvent up = MotionEvent.obtain(0, 500, MotionEvent.ACTION_UP, -1, -1, 0);
            try { assertTrue(menu.consumeOpeningTouch(up)); } finally { up.recycle(); }
            View action = ContextMenuTestSupport.actions(anchor).get(0);
            action.performClick();
            action.performClick();
            assertEquals(1, calls.get());
        }
    }

    @Test public void rebindingAnchorDismissesWithoutRunningAnAction() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup().visible()) {
            View anchor = new View(controller.get());
            controller.get().setContentView(anchor);
            anchor.layout(0, 0, 300, 500);
            AtomicInteger calls = new AtomicInteger();
            new ContextActionMenu(anchor, "Target").action(R.string.edit, calls::incrementAndGet).show();
            View action = ContextMenuTestSupport.actions(anchor).get(0);
            ContextActionMenu.clear(anchor);
            action.performClick();
            assertEquals(0, calls.get());
            assertNull(anchor.getTag(R.id.contextual_popup_owner));
        }
    }
}
