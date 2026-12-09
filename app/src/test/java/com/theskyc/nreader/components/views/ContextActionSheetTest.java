package com.theskyc.nreader.components.views;

import static org.junit.Assert.*;

import android.app.Application;
import android.os.Bundle;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.theskyc.nreader.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ContextActionSheetTest {
    public static class Host extends AppCompatActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_Material3);
            super.onCreate(state);
        }
    }

    private ActivityController<Host> controller;
    private View anchor;
    private ContextActionSheet sheet;

    @Before public void open() {
        controller = Robolectric.buildActivity(Host.class).setup().visible();
        anchor = new View(controller.get());
        controller.get().setContentView(anchor);
    }

    @After public void close() {
        if (sheet != null) sheet.dismiss();
        controller.pause().stop().destroy();
    }

    @Test public void keyboardOpeningDoesNotRequireATouchRelease() {
        AtomicInteger actions = new AtomicInteger();
        sheet = new ContextActionSheet(anchor, "Target");
        View action = sheet.action(R.string.context_read, actions::incrementAndGet);
        sheet.show();
        action.performClick();
        assertEquals(1, actions.get());
    }

    @Test public void releasingOpeningTouchOutsideDoesNotDismissOrSelect() {
        anchor.setPressed(true);
        AtomicInteger actions = new AtomicInteger();
        sheet = new ContextActionSheet(anchor, "Target");
        sheet.action(R.string.context_read, actions::incrementAndGet);
        sheet.show();
        MotionEvent release = MotionEvent.obtain(0, 500, MotionEvent.ACTION_UP, -1, -1, 0);
        try { assertTrue(sheet.dispatchTouchEvent(release)); }
        finally { release.recycle(); }
        assertTrue(sheet.isShowing());
        assertEquals(0, actions.get());
    }

    @Test public void stoppingTheHostCancelsItsMenuLifetimeOnce() {
        AtomicInteger canceled = new AtomicInteger();
        sheet = new ContextActionSheet(anchor, "Target");
        sheet.onClosed(canceled::incrementAndGet);
        sheet.show();
        controller.pause().stop();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(sheet.isShowing());
        assertEquals(1, canceled.get());
        controller.start().resume();
    }

    @Test public void dismissIsSynchronouslyTerminalAndCannotReopenFromAQueuedCallback() {
        AtomicInteger canceled = new AtomicInteger();
        sheet = new ContextActionSheet(anchor, "Target");
        sheet.onClosed(canceled::incrementAndGet);
        sheet.show();
        sheet.hide();
        sheet.dismiss();
        assertEquals(1, canceled.get());
        sheet.show();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(sheet.isShowing());
        assertEquals(1, canceled.get());
    }
}
