// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class OnboardingStateTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        SharedPreferences preferences = context.getSharedPreferences("Onboarding", Context.MODE_PRIVATE);
        preferences.edit().clear().commit();
    }

    @Test
    public void freshInstallShowsOnboardingOnlyForLauncherEntry() {
        OnboardingState.initialize(context, false);

        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Intent main = new Intent(Intent.ACTION_MAIN);
        Intent shared = new Intent(Intent.ACTION_SEND);

        assertTrue(OnboardingActivity.shouldLaunch(context, launcher));
        assertFalse(OnboardingActivity.shouldLaunch(context, main));
        assertFalse(OnboardingActivity.shouldLaunch(context, shared));
    }

    @Test
    public void upgradeBypassesOnboardingAndInitializationDoesNotChangeEligibility() {
        OnboardingState.initialize(context, true);

        assertFalse(OnboardingState.shouldShow(context));
        OnboardingState.initialize(context, false);
        assertFalse(OnboardingState.shouldShow(context));
    }

    @Test
    public void pageAndThemeDraftResumeUntilCompletion() {
        OnboardingState.initialize(context, false);
        OnboardingState.setPage(context, 2);
        OnboardingState.setDraftTheme(context, "black");

        assertEquals(2, OnboardingState.page(context));
        assertEquals("black", OnboardingState.draftTheme(context));
        assertTrue(OnboardingState.shouldShow(context));

        OnboardingState.complete(context);

        assertFalse(OnboardingState.shouldShow(context));
        assertEquals(0, OnboardingState.page(context));
    }
}
