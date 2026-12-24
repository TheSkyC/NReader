// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.utility.network;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.Shadows;

import android.os.Looper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class NetworkUtilTest {
    @Test
    public void classifiesOnlyValidatedNetworksAndSeparatesMeteredWifi() {
        assertEquals(NetworkUtil.ConnectionType.UNKNOWN, NetworkUtil.classifyCapabilities(null));
        assertEquals(NetworkUtil.ConnectionType.UNKNOWN, NetworkUtil.classifyCapabilities(
            true, false, false, true, false, true));
        assertEquals(NetworkUtil.ConnectionType.WIFI, NetworkUtil.classifyCapabilities(
            true, true, false, true, false, true));
        assertEquals(NetworkUtil.ConnectionType.METERED, NetworkUtil.classifyCapabilities(
            true, true, false, true, false, false));
        assertEquals(NetworkUtil.ConnectionType.CELLULAR, NetworkUtil.classifyCapabilities(
            true, true, true, false, false, false));
    }

    @Test
    public void deliversOrderedChangesOnlyToCurrentRegistration() {
        NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
        List<NetworkUtil.ConnectionType> events = new ArrayList<>();
        Consumer<NetworkUtil.ConnectionType> observer = events::add;
        NetworkUtil.observe(observer);
        try {
            NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
            NetworkUtil.removeObserver(observer);
            NetworkUtil.observe(observer);
            NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
            NetworkUtil.setType(NetworkUtil.ConnectionType.CELLULAR);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(Arrays.asList(NetworkUtil.ConnectionType.UNKNOWN, NetworkUtil.ConnectionType.CELLULAR), events);
            NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
            NetworkUtil.removeObserver(observer);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, events.size());
        } finally {
            NetworkUtil.removeObserver(observer);
            NetworkUtil.setType(NetworkUtil.ConnectionType.UNKNOWN);
        }
    }
}
