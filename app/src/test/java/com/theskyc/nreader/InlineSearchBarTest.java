package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.ActionMenuView;

import com.theskyc.nreader.components.widgets.InlineSearchBar;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class InlineSearchBarTest {
    @Test
    public void editorKeepsItsBoundsAndTextWhenEditing() {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            InlineSearchBar bar = new InlineSearchBar(activity, null);
            bar.setNavigationIcon(R.drawable.ic_arrow_back);
            bar.getMenu().add("Action").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            activity.setContentView(bar);
            EditText editor = bar.getEditText();
            bar.setQuery("fixture");

            for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
                bar.setLayoutDirection(direction);
                for (int width : new int[]{480, 800}) {
                    layout(bar, width);
                    View container = (View) editor.getParent();
                    int left = container.getLeft() + editor.getLeft();
                    int right = container.getLeft() + editor.getRight();
                    assertTrue(right > left);
                    for (int i = 0; i < bar.getChildCount(); i++) {
                        View child = bar.getChildAt(i);
                        if ((child instanceof ActionMenuView || child instanceof ImageButton) && child.getWidth() > 0) {
                            assertTrue("Editor " + left + ".." + right + " overlaps toolbar control "
                                + child.getLeft() + ".." + child.getRight() + " at width " + width
                                + " direction " + direction, right <= child.getLeft() || left >= child.getRight());
                        }
                    }
                    bar.show();
                    layout(bar, width);
                    assertTrue(bar.isEditing());
                    assertSame(container, editor.getParent());
                    assertEquals(left, container.getLeft() + editor.getLeft());
                    assertEquals(right, container.getLeft() + editor.getRight());
                    assertEquals("fixture", editor.getText().toString());
                    bar.hide();
                    assertFalse(bar.isEditing());
                }
            }
        }
    }

    private static void layout(View view, int width) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, 120);
    }
}
