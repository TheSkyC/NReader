package com.theskyc.nreader.components;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.ViewGroup;

import org.robolectric.android.controller.ActivityController;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.theskyc.nreader.settings.SourceSelectionStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28, application = android.app.Application.class)
public class SourceManagementActivityTest {
    @Before
    public void resetSourcePreferences() {
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("source_selection", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit();
    }

    @Test
    public void togglingSourceUpdatesStateAndLastEnabledSourceCannotBeDisabled() {
        try (ActivityController<SourceManagementActivity> controller =
                 org.robolectric.Robolectric.buildActivity(SourceManagementActivity.class).setup()) {
            SourceManagementActivity activity = controller.get();
            List<MaterialSwitch> switches = new ArrayList<>();
            collectSwitches(activity.getWindow().getDecorView(), switches);
            assertEquals(2, switches.size());
            MaterialSwitch nhentai = switches.get(0);
            MaterialSwitch jmcomic = switches.get(1);
            assertTrue(jmcomic.isChecked());

            jmcomic.performClick();

            assertFalse(jmcomic.isChecked());
            assertFalse(SourceSelectionStore.isEnabled(activity, BundledSources.registry(),
                BundledSources.registry().find(com.theskyc.nreader.api.source.SourceId.JMCOMIC)));
            assertEquals(Boolean.FALSE, jmcomic.getTag(com.theskyc.nreader.R.string.source_management_enabled));

            nhentai.performClick();

            assertTrue(nhentai.isChecked());
            assertTrue(SourceSelectionStore.isEnabled(activity, BundledSources.registry(),
                BundledSources.registry().find(com.theskyc.nreader.api.source.SourceId.NHENTAI)));
        }
    }

    private static void collectSwitches(android.view.View view, List<MaterialSwitch> result) {
        if (view instanceof MaterialSwitch) result.add((MaterialSwitch) view);
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int index = 0; index < group.getChildCount(); index++)
            collectSwitches(group.getChildAt(index), result);
    }
}
