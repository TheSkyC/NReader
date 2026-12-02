package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.ImageButton;

import androidx.appcompat.widget.ActionMenuView;

import com.google.android.material.search.SearchBar;
import com.google.android.material.search.SearchView;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.Shadows;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class LocalSearchMaterial3Test {
    @Test
    public void searchBarCentersNavigationAndActionsWhenTallerThanItsMinimum() {
        Application app = org.robolectric.RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        try (ActivityController<LocalActivity> controller =
                 Robolectric.buildActivity(LocalActivity.class).setup()) {
            SearchBar bar = controller.get().findViewById(R.id.toolbar);
            bar.setNavigationIcon(R.drawable.ic_arrow_back);
            bar.getMenu().add("Action").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            int height = bar.getMinimumHeight() + 40;
            bar.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            bar.layout(0, 0, 1000, height);

            boolean foundNavigation = false;
            boolean foundMenu = false;
            for (int i = 0; i < bar.getChildCount(); i++) {
                View child = bar.getChildAt(i);
                if (child instanceof ImageButton || child instanceof ActionMenuView) {
                    assertTrue(Math.abs(2 * child.getTop() + child.getHeight() - height) <= 1);
                    foundNavigation |= child instanceof ImageButton;
                    foundMenu |= child instanceof ActionMenuView;
                }
            }
            assertTrue(foundNavigation);
            assertTrue(foundMenu);
        }
    }

    @Test
    public void searchKeepsTheSameEditorInTheToolbarAndRestoresItsQuery() {
        Application app = org.robolectric.RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        try (ActivityController<LocalActivity> controller =
                 Robolectric.buildActivity(LocalActivity.class).setup()) {
            LocalActivity activity = controller.get();
            SearchBar searchBar = activity.findViewById(R.id.toolbar);
            SearchView searchView = activity.findViewById(R.id.search_view);
            EditText input = searchView.getEditText();
            assertFalse(searchView.isShowing());
            assertSame(searchBar, input.getParent());
            assertEquals(null, input.getBackground());
            assertEquals(searchBar.getTextView().getTextSize(), input.getTextSize(), 0f);
            int textColor = input.getCurrentTextColor();
            int hintColor = input.getHintTextColors().getDefaultColor();

            searchBar.performClick();
            assertTrue(searchView.isShowing());
            View content = activity.findViewById(R.id.master_layout);
            assertSame(input, searchView.getEditText());
            assertSame(searchBar, input.getParent());
            assertEquals(null, input.getBackground());
            assertEquals(textColor, input.getCurrentTextColor());
            assertEquals(hintColor, input.getHintTextColors().getDefaultColor());
            assertEquals(searchBar.getTextView().getTextSize(), input.getTextSize(), 0f);
            assertEquals(1f, ((View) content.getParent()).getAlpha(), 0f);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(searchView.isShowing());
            assertSame(input, searchView.getEditText());
            assertSame(searchBar, input.getParent());
            searchView.setText("local fixture");

            controller.recreate();
            LocalActivity restored = controller.get();
            SearchBar restoredBar = restored.findViewById(R.id.toolbar);
            SearchView restoredView = restored.findViewById(R.id.search_view);
            assertTrue(restoredView.isShowing());
            assertSame(restoredBar, restoredView.getEditText().getParent());
            assertEquals("local fixture", restored.getQuery());
            assertEquals("local fixture", restoredView.getEditText().getText().toString());

            restored.getOnBackPressedDispatcher().onBackPressed();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(restoredView.isShowing());
            assertFalse(restored.isFinishing());
            assertSame(restoredBar, restoredView.getEditText().getParent());
            assertEquals("local fixture", restoredView.getEditText().getText().toString());
            View root = restored.findViewById(android.R.id.content);
            View results = restored.findViewById(R.id.master_layout);
            for (int[] size : new int[][]{{864, 1536}, {1536, 864}}) {
                root.measure(View.MeasureSpec.makeMeasureSpec(size[0], View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(size[1], View.MeasureSpec.EXACTLY));
                root.layout(0, 0, size[0], size[1]);
                int bottom = results.getHeight();
                for (View view = results; view != root; view = (View) view.getParent()) bottom += view.getTop();
                assertTrue("download results extend below the viewport: " + bottom, bottom <= root.getHeight());
            }
            restoredBar.performClick();
            assertSame(restoredBar, restoredView.getEditText().getParent());
            assertEquals(1f, ((View) restored.findViewById(R.id.master_layout).getParent()).getAlpha(), 0f);
            assertEquals("local fixture", restoredView.getText().toString());
        }
    }

    private boolean isInside(View view, View ancestor) {
        for (ViewParent parent = view.getParent(); parent instanceof View; parent = parent.getParent())
            if (parent == ancestor) return true;
        return false;
    }
}
