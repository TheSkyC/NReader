// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.ProxyConfiguration;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ProxyDialogConnectionTest {
    @Test public void changingDraftCancelsTestAndClearsProgress() throws Exception {
        assumeTrue(!BuildConfig.PROXY_TEST_ENDPOINT.isEmpty());
        okhttp3.HttpUrl endpoint = okhttp3.HttpUrl.get(BuildConfig.PROXY_TEST_ENDPOINT);
        String authority = (endpoint.host().contains(":") ? "[" + endpoint.host() + "]" : endpoint.host())
            + ":" + endpoint.port();
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        ProxyConfiguration previous = Global.getProxyConfiguration(app);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class,
                 new Intent(app, SettingsActivity.class).putExtra("settings_screen", "settings_screen_downloads")).setup()) {
            proxy.setSoTimeout(5000);
            Preference preference = controller.get().fragment.findPreference(app.getString(R.string.preference_key_proxy));
            assertNotNull(preference);
            preference.performClick();
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            List<View> views = new ArrayList<>();
            collect(dialog.getWindow().getDecorView(), views);
            Spinner mode = null;
            List<EditText> fields = new ArrayList<>();
            for (View view : views) {
                if (view instanceof Spinner) mode = (Spinner) view;
                if (view instanceof EditText) fields.add((EditText) view);
            }
            assertNotNull(mode);
            assertTrue(fields.size() >= 4);
            mode.setSelection(2);
            mode.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
            mode.layout(0, 0, 400, 100);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            fields.get(0).setText("127.0.0.1");
            fields.get(1).setText(Integer.toString(proxy.getLocalPort()));
            Button test = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            assertNotNull(test);
            test.performClick();
            assertEquals(app.getString(R.string.proxy_test_cancel), test.getText().toString());
            TextView status = null;
            for (View view : views) {
                if (view instanceof TextView && ((TextView) view).getText().toString()
                    .equals(app.getString(R.string.proxy_test_running))) status = (TextView) view;
            }
            assertNotNull(status);
            CountDownLatch connected = new CountDownLatch(1);
            Future<Boolean> canceled = worker.submit(() -> {
                try (Socket connection = proxy.accept()) {
                    connection.setSoTimeout(5000);
                    BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                    assertTrue(input.readLine().startsWith("CONNECT " + authority + " "));
                    String line;
                    while ((line = input.readLine()) != null && !line.isEmpty()) { }
                    connected.countDown();
                    return input.readLine() == null;
                }
            });
            // Wait for CONNECT before changing the draft so cancellation reaches an active call.
            assertTrue(connected.await(5, TimeUnit.SECONDS));
            fields.get(0).setText("localhost");
            assertTrue(canceled.get(5, TimeUnit.SECONDS));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(app.getString(R.string.proxy_test), test.getText().toString());
            assertEquals(View.GONE, status.getVisibility());
            assertSame(previous, Global.getProxyConfiguration(app));
            dialog.dismiss();
        } finally {
            worker.shutdownNow();
            SettingsTestSupport.awaitDatabaseWork();
        }
    }

    private static void collect(View view, List<View> result) {
        result.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), result);
        }
    }
}
