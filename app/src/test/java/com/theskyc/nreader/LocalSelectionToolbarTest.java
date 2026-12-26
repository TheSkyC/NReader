package com.theskyc.nreader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import com.google.android.material.appbar.AppBarLayout;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.adapters.LocalAdapter;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.Before;
import org.junit.After;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class LocalSelectionToolbarTest {
    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    private DatabaseHelper database;

    @Before public void openDatabase() {
        database = new DatabaseHelper(org.robolectric.RuntimeEnvironment.getApplication());
        database.getWritableDatabase();
    }

    @After public void closeDatabase() {
        database.close();
        Queries.setDb(null);
    }

    @Test public void enteringSelectionClosesSearchAndExpandsToolbar() throws Exception {
        Global.initFromShared(org.robolectric.RuntimeEnvironment.getApplication());
        try (ActivityController<LocalActivity> controller =
                 Robolectric.buildActivity(LocalActivity.class).setup()) {
            LocalActivity activity = controller.get();
            LocalGallery gallery = new LocalGallery(temporaryFolder.newFolder("selection"), true);
            LocalAdapter adapter = new LocalAdapter(activity, new ArrayList<>(Collections.singletonList(gallery)));
            activity.setAdapter(adapter);
            InlineSearchBar search = activity.findViewById(R.id.toolbar);
            AppBarLayout appBar = activity.findViewById(R.id.local_app_bar);
            search.show();
            assertTrue(search.isEditing());
            CharSequence description = activity.getText(androidx.appcompat.R.string.abc_action_bar_up_description);
            View back = null;
            for (int index = 0; index < search.getChildCount(); index++) {
                View child = search.getChildAt(index);
                if (description.equals(child.getContentDescription())) {
                    back = child;
                    break;
                }
            }
            assertNotNull(back);
            View decor = activity.getWindow().getDecorView();
            decor.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, 1080, 1920);
            int[] buttonLocation = new int[2];
            back.getLocationOnScreen(buttonLocation);
            float x = buttonLocation[0] + back.getWidth() / 2f;
            float y = buttonLocation[1] + back.getHeight() / 2f;
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
            try {
                activity.dispatchTouchEvent(down);
                assertTrue(search.isEditing());
            } finally {
                down.recycle();
            }
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, x, y, 0);
            activity.dispatchTouchEvent(cancel);
            cancel.recycle();
            assertTrue(back.performClick());
            assertFalse(search.isEditing());
            assertFalse(activity.isFinishing());
            search.show();
            appBar.setExpanded(false, false);

            adapter.selectAll();

            assertFalse(search.isEditing());
            int pendingAction = ReflectionHelpers.callInstanceMethod(appBar, "getPendingAction");
            assertTrue((pendingAction & 1) != 0);
            assertTrue(back.performClick());
            assertTrue(adapter.getSelected().isEmpty());
            assertFalse(activity.isFinishing());
            assertTrue(back.performClick());
            assertTrue(activity.isFinishing());
            adapter.removeObserver();
        }
    }
}
