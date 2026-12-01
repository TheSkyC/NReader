// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.utility;

import android.app.Application;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ImageShareTest {
    @Test
    public void unsupportedImageReportsFailureWithoutLaunchingChooser() {
        Application application = RuntimeEnvironment.getApplication();

        assertFalse(Utility.sendImage(application, new ColorDrawable(Color.RED), null));
        assertNull(Shadows.shadowOf(application).getNextStartedActivity());
    }
}
