// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.utility;

import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;

import androidx.core.content.FileProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ImageShareTest {
    @Test
    public void unsupportedImageReportsFailureWithoutLaunchingChooser() {
        Application application = RuntimeEnvironment.getApplication();

        assertFalse(Utility.sendImage(application, new ColorDrawable(Color.RED), null));
        assertNull(Shadows.shadowOf(application).getNextStartedActivity());
    }

    @Test
    public void bitmapShareCreatesAReadableContentUri() {
        // Reattach the manifest provider so it resolves roots from this test's application.
        Robolectric.setupContentProvider(FileProvider.class);
        // FileProvider checks Android path separators, which do not match Windows paths in Robolectric.
        assumeFalse(java.io.File.separatorChar == '\\');
        Application application = RuntimeEnvironment.getApplication();
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);

        assertTrue(Utility.sendImage(application, new BitmapDrawable(application.getResources(), bitmap), null));
        Intent chooser = Shadows.shadowOf(application).getNextStartedActivity();
        assertNotNull(chooser);
        Intent share = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertNotNull(share);
        android.net.Uri uri = share.getParcelableExtra(Intent.EXTRA_STREAM);
        assertNotNull(uri);
        assertEquals("content", uri.getScheme());
        assertTrue((share.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        try (java.io.InputStream input = application.getContentResolver().openInputStream(uri)) {
            assertNotNull(input);
            assertTrue(input.read() >= 0);
        } catch (java.io.IOException exception) {
            throw new AssertionError(exception);
        }
    }
}
