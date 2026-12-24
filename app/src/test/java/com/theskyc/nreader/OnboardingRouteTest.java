package com.theskyc.nreader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class OnboardingRouteTest {
    @Test
    public void acceptsSupportedFirstLaunchLinks() {
        assertTrue(MainActivity.isValidFirstLaunchLink(Uri.parse("https://nhentai.net/")));
        assertTrue(MainActivity.isValidFirstLaunchLink(Uri.parse("https://nhentai.net/tag/full-color")));
        assertTrue(MainActivity.isValidFirstLaunchLink(Uri.parse("https://nhentai.net/search?q=cat")));
        assertTrue(MainActivity.isValidFirstLaunchLink(Uri.parse("https://nhentai.net/favorites")));
    }

    @Test
    public void rejectsUnsupportedOrIncompleteFirstLaunchLinks() {
        assertFalse(MainActivity.isValidFirstLaunchLink(Uri.parse("https://nhentai.net/unknown")));
        assertFalse(MainActivity.isValidFirstLaunchLink(Uri.parse("https://nhentai.net/search")));
        assertFalse(MainActivity.isValidFirstLaunchLink(Uri.parse("https://nhentai.net/tag/")));
        assertFalse(MainActivity.isValidFirstLaunchLink(Uri.parse("https://example.com/tag/full-color")));
    }
}
