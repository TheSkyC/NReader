package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.graphics.Rect;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ScaleDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class OnboardingProgressTest {
    @Test
    public void partialFillScalesFromTheStartInBothDirections() {
        ContextThemeWrapper context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
            R.style.AppTheme_Material3);
        LayerDrawable segment = (LayerDrawable) context.getDrawable(R.drawable.onboarding_progress_segment);
        ScaleDrawable fill = (ScaleDrawable) segment.getDrawable(1);
        segment.setBounds(0, 0, 80, 4);

        segment.setLevel(2_500);
        assertEquals(new Rect(0, 0, 20, 4), fill.getDrawable().getBounds());
        assertEquals(new Rect(0, 0, 80, 4), segment.getDrawable(0).getBounds());

        segment.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        segment.setLevel(7_500);
        assertEquals(new Rect(20, 0, 80, 4), fill.getDrawable().getBounds());

        segment.setLevel(10_000);
        assertEquals(new Rect(0, 0, 80, 4), fill.getDrawable().getBounds());
    }

    @Test
    public void emptySegmentHidesFillEvenWhenItsBoundsWerePreviouslyFull() {
        ContextThemeWrapper context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
            R.style.AppTheme_Material3);
        LayerDrawable segment = (LayerDrawable) context.getDrawable(R.drawable.onboarding_progress_segment).mutate();
        segment.setBounds(0, 0, 80, 4);

        OnboardingActivity.setProgressLevel(segment, 10_000);
        OnboardingActivity.setProgressLevel(segment, 0);
        assertEquals(0, segment.getDrawable(1).getAlpha());
        assertEquals(255, segment.getDrawable(0).getAlpha());

        OnboardingActivity.setProgressLevel(segment, 5_000);
        assertEquals(255, segment.getDrawable(1).getAlpha());
    }
}
