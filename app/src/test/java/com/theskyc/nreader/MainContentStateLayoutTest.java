package com.theskyc.nreader;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import androidx.constraintlayout.widget.ConstraintLayout;
import com.google.android.material.button.MaterialButton;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MainContentStateLayoutTest {
    @Test
    public void contentStateStartsHiddenWithMaterialRetryAction() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.AppTheme_Material3);
        View root = LayoutInflater.from(activity).inflate(R.layout.content_main, null, false);

        View noticeSlot = root.findViewById(R.id.account_notice_slot);
        assertEquals(View.GONE, noticeSlot.getVisibility());
        ConstraintLayout.LayoutParams feedbackParams =
            (ConstraintLayout.LayoutParams) root.findViewById(R.id.feedback_host_slot).getLayoutParams();
        assertEquals(R.id.explore_sections_scroll, feedbackParams.topToBottom);
        assertEquals(R.id.page_switcher, feedbackParams.bottomToTop);
        View feedbackSlot = root.findViewById(R.id.feedback_host_slot);
        assertEquals(View.GONE, feedbackSlot.getVisibility());
        for (int id : new int[] {R.id.refresher, R.id.content_state}) {
            ConstraintLayout.LayoutParams params =
                (ConstraintLayout.LayoutParams) root.findViewById(id).getLayoutParams();
            assertEquals(R.id.explore_sections_scroll, params.topToBottom);
        }
        ConstraintLayout.LayoutParams cachedParams =
            (ConstraintLayout.LayoutParams) root.findViewById(R.id.cached_content_indicator).getLayoutParams();
        assertEquals(R.id.account_notice_slot, cachedParams.topToBottom);
        assertEquals(View.GONE, root.findViewById(R.id.content_state).getVisibility());
        View action = root.findViewById(R.id.content_state_action);
        assertTrue(action instanceof MaterialButton);
        assertEquals(activity.getString(R.string.retry), ((MaterialButton) action).getText().toString());
    }
}
