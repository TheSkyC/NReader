package com.theskyc.nreader.components.views;

import android.app.Application;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import androidx.constraintlayout.widget.ConstraintLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SelectionCardLayoutTest {
    @Test public void selectionInterceptsReboundControlsAndRestoresAccessibility() {
        org.robolectric.android.controller.ActivityController<android.app.Activity> controller =
            org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible();
        SelectionCardLayout card = new SelectionCardLayout(controller.get(), null);
        controller.get().setContentView(card);
        Button child = new Button(card.getContext());
        child.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        card.addView(child, new ConstraintLayout.LayoutParams(200, 100));
        card.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        card.layout(0, 0, 200, 100);
        AtomicInteger childClicks = new AtomicInteger();
        AtomicInteger selections = new AtomicInteger();
        card.setOnClickListener(view -> selections.incrementAndGet());
        child.setOnClickListener(view -> childClicks.incrementAndGet());
        card.setFocusableInTouchMode(true);
        child.setFocusableInTouchMode(true);
        assertTrue(child.requestFocus());
        card.setSelecting(true);
        assertSame(card, card.findFocus());
        child.setOnClickListener(view -> childClicks.addAndGet(10));
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, child.getImportantForAccessibility());
        touch(card);
        assertEquals(1, selections.get());
        assertEquals(0, childClicks.get());
        card.setSelecting(false);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, child.getImportantForAccessibility());
        child.setFocusableInTouchMode(false);
        touch(card);
        assertEquals(10, childClicks.get());
        controller.pause().stop().destroy();
    }

    private static void touch(View view) {
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(0, 10, action, 30, 30, 0);
            view.dispatchTouchEvent(event);
            event.recycle();
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }
}
