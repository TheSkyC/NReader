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
import com.theskyc.nreader.components.widgets.InlineSearchBar;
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
            InlineSearchBar searchBar = activity.findViewById(R.id.toolbar);
            InlineSearchBar searchView = searchBar;
            EditText input = searchView.getEditText();
            assertFalse(searchView.isEditing());
            assertTrue(isInside(input, searchBar));
            assertEquals(null, input.getBackground());
            assertEquals(searchBar.getTextView().getTextSize(), input.getTextSize(), 0f);
            int textColor = input.getCurrentTextColor();
            int hintColor = input.getHintTextColors().getDefaultColor();

            searchBar.performClick();
            assertTrue(searchView.isEditing());
            View content = activity.findViewById(R.id.master_layout);
            assertSame(input, searchView.getEditText());
            assertTrue(isInside(input, searchBar));
            assertEquals(null, input.getBackground());
            assertEquals(textColor, input.getCurrentTextColor());
            assertEquals(hintColor, input.getHintTextColors().getDefaultColor());
            assertEquals(searchBar.getTextView().getTextSize(), input.getTextSize(), 0f);
            assertEquals(1f, ((View) content.getParent()).getAlpha(), 0f);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(searchView.isEditing());
            assertSame(input, searchView.getEditText());
            assertTrue(isInside(input, searchBar));
            searchView.setQuery("local fixture");

            controller.recreate();
            LocalActivity restored = controller.get();
            InlineSearchBar restoredBar = restored.findViewById(R.id.toolbar);
            InlineSearchBar restoredView = restoredBar;
            assertTrue(restoredView.isEditing());
            assertTrue(isInside(restoredView.getEditText(), restoredBar));
            assertEquals("local fixture", restored.getQuery());
            assertEquals("local fixture", restoredView.getEditText().getText().toString());

            restored.getOnBackPressedDispatcher().onBackPressed();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(restoredView.isEditing());
            assertFalse(restored.isFinishing());
            assertTrue(isInside(restoredView.getEditText(), restoredBar));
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
            assertTrue(isInside(restoredView.getEditText(), restoredBar));
            assertEquals(1f, ((View) restored.findViewById(R.id.master_layout).getParent()).getAlpha(), 0f);
            assertEquals("local fixture", restoredView.getQuery().toString());
        }
    }

    private boolean isInside(View view, View ancestor) {
        for (ViewParent parent = view.getParent(); parent instanceof View; parent = parent.getParent())
            if (parent == ancestor) return true;
        return false;
    }
}
