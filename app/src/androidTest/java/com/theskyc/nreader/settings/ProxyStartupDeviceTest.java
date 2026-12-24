// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Spinner;
import android.widget.CheckBox;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.theskyc.nreader.R;
import com.theskyc.nreader.SettingsActivity;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.views.GeneralPreferenceFragment;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.OkHttpClient;
import okhttp3.Request;

@RunWith(AndroidJUnit4.class)
public class ProxyStartupDeviceTest {
    @Test public void proxyDialogDraftSurvivesSettingsActivityRecreation() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        SQLiteDatabase previousDatabase = Database.getDatabase();
        SQLiteDatabase database = SQLiteDatabase.create(null);
        DatabaseHelper helper = new DatabaseHelper(context);
        SettingsActivity[] initial = { null };
        AtomicReference<AlertDialog> firstDialog = new AtomicReference<>();
        AtomicReference<SettingsActivity> resumedActivity = new AtomicReference<>();
        try {
            helper.onCreate(database);
            Database.setDatabase(database);
            Global.initFromShared(context);
            initial[0] = (SettingsActivity) instrumentation.startActivitySync(new Intent(context, SettingsActivity.class)
                .putExtra("settings_screen", "settings_screen_downloads").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            instrumentation.runOnMainSync(() -> {
                GeneralPreferenceFragment fragment = (GeneralPreferenceFragment) initial[0].getSupportFragmentManager()
                    .findFragmentById(R.id.fragment);
                fragment.findPreference(context.getString(R.string.preference_key_proxy)).performClick();
                try {
                    java.lang.reflect.Field field = GeneralPreferenceFragment.class.getDeclaredField("proxyDialog");
                    field.setAccessible(true);
                    AlertDialog dialog = (AlertDialog) field.get(fragment);
                    firstDialog.set(dialog);
                    findSpinner(dialog.getWindow().getDecorView()).setSelection(2);
                    java.util.List<EditText> fields = new java.util.ArrayList<>();
                    collectFields(dialog.getWindow().getDecorView(), fields);
                    fields.get(0).setText("draft-proxy.invalid");
                    fields.get(1).setText("8123");
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(initial[0]::recreate);

            long deadline = SystemClock.elapsedRealtime() + 10000;
            while (resumedActivity.get() == null && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync(() -> {
                    for (android.app.Activity candidate : ActivityLifecycleMonitorRegistry.getInstance()
                        .getActivitiesInStage(Stage.RESUMED)) {
                        if (candidate instanceof SettingsActivity) resumedActivity.set((SettingsActivity) candidate);
                    }
                });
                SystemClock.sleep(25);
            }
            assertTrue("SettingsActivity was not recreated", resumedActivity.get() != null);
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                GeneralPreferenceFragment fragment = (GeneralPreferenceFragment) resumedActivity.get()
                    .getSupportFragmentManager().findFragmentById(R.id.fragment);
                try {
                    java.lang.reflect.Field field = GeneralPreferenceFragment.class.getDeclaredField("proxyDialog");
                    field.setAccessible(true);
                    AlertDialog dialog = (AlertDialog) field.get(fragment);
                    assertTrue("Proxy dialog was not restored", dialog != null && dialog.isShowing());
                    assertEquals(2, findSpinner(dialog.getWindow().getDecorView()).getSelectedItemPosition());
                    java.util.List<EditText> fields = new java.util.ArrayList<>();
                    collectFields(dialog.getWindow().getDecorView(), fields);
                    assertEquals("draft-proxy.invalid", fields.get(0).getText().toString());
                    assertEquals("8123", fields.get(1).getText().toString());
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
            });
            assertEquals(previous.mode, Global.getProxyConfiguration(context).mode);
            if (previous.mode == ProxyConfiguration.Mode.HTTP) {
                assertEquals(previous.host, Global.getProxyConfiguration(context).host);
                assertEquals(previous.port, Global.getProxyConfiguration(context).port);
            }
        } finally {
            SettingsActivity screen = resumedActivity.get() == null ? initial[0] : resumedActivity.get();
            instrumentation.runOnMainSync(() -> {
                if (firstDialog.get() != null && firstDialog.get().isShowing()) firstDialog.get().dismiss();
                screen.finishAndRemoveTask();
            });
            Global.saveProxyConfiguration(context, previous);
            java.lang.reflect.Field databaseField = Database.class.getDeclaredField("database");
            databaseField.setAccessible(true);
            databaseField.set(null, previousDatabase);
            Queries.setDb(previousDatabase);
            helper.close();
            database.close();
        }
    }

    @Test public void settingsRetainsAndClearsSavedProxyAuthentication() throws Exception {
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        SQLiteDatabase previousDatabase = Database.getDatabase();
        SQLiteDatabase database = SQLiteDatabase.create(null);
        DatabaseHelper helper = new DatabaseHelper(context);
        SettingsActivity activity = null;
        try {
            helper.onCreate(database);
            Database.setDatabase(database);
            Global.initFromShared(context);
            Global.saveProxyConfiguration(context,
                ProxyConfiguration.http("proxy.invalid", 8080, "fixture-user", "fixture-password", 0));
            activity = (SettingsActivity) instrumentation.startActivitySync(new Intent(context, SettingsActivity.class)
                .putExtra("settings_screen", "settings_screen_downloads").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SettingsActivity screen = activity;
            java.util.concurrent.atomic.AtomicReference<AlertDialog> opened = new java.util.concurrent.atomic.AtomicReference<>();
            instrumentation.runOnMainSync(() -> {
                GeneralPreferenceFragment fragment = (GeneralPreferenceFragment) screen.getSupportFragmentManager()
                    .findFragmentById(R.id.fragment);
                fragment.findPreference(context.getString(R.string.preference_key_proxy)).performClick();
                try {
                    java.lang.reflect.Field field = GeneralPreferenceFragment.class.getDeclaredField("proxyDialog");
                    field.setAccessible(true);
                    AlertDialog dialog = (AlertDialog) field.get(fragment);
                    opened.set(dialog);
                    java.util.List<EditText> fields = new java.util.ArrayList<>();
                    collectFields(dialog.getWindow().getDecorView(), fields);
                    assertEquals(4, fields.size());
                    assertEquals("fixture-user", fields.get(2).getText().toString());
                    assertEquals("", fields.get(3).getText().toString());
                    fields.get(0).setText("other-proxy.invalid");
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                assertEquals(2, findSpinner(opened.get().getWindow().getDecorView()).getSelectedItemPosition());
                java.util.List<EditText> fields = new java.util.ArrayList<>();
                collectFields(opened.get().getWindow().getDecorView(), fields);
                opened.get().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertTrue(opened.get().isShowing());
                assertTrue(fields.get(3).getError() != null);
                assertEquals("proxy.invalid", Global.getProxyConfiguration(context).host);
                fields.get(0).setText("PROXY.INVALID");
                fields.get(1).setText("8081");
                opened.get().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertTrue(opened.get().isShowing());
                assertEquals(8080, Global.getProxyConfiguration(context).port);
                fields.get(1).setText("8080");
                opened.get().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            });
            long deadline = SystemClock.elapsedRealtime() + 10000;
            while (opened.get().isShowing() && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.waitForIdleSync();
                SystemClock.sleep(20);
            }
            ProxyConfiguration retained = new ProxyStore(context).load();
            assertEquals("proxy.invalid", retained.host);
            assertEquals("fixture-user", retained.username());
            assertEquals("fixture-password", retained.password());
            deadline = SystemClock.elapsedRealtime() + 10000;
            while (opened.get().isShowing() && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.waitForIdleSync();
                SystemClock.sleep(20);
            }
            assertFalse(opened.get().isShowing());
            instrumentation.runOnMainSync(() -> {
                GeneralPreferenceFragment fragment = (GeneralPreferenceFragment) screen.getSupportFragmentManager()
                    .findFragmentById(R.id.fragment);
                fragment.findPreference(context.getString(R.string.preference_key_proxy)).performClick();
                try {
                    java.lang.reflect.Field field = GeneralPreferenceFragment.class.getDeclaredField("proxyDialog");
                    field.setAccessible(true);
                    AlertDialog dialog = (AlertDialog) field.get(fragment);
                    opened.set(dialog);
                    CheckBox clear = findCheckBox(dialog.getWindow().getDecorView());
                    assertTrue(clear.isShown());
                    clear.setChecked(true);
                    java.util.List<EditText> fields = new java.util.ArrayList<>();
                    collectFields(dialog.getWindow().getDecorView(), fields);
                    assertFalse(fields.get(2).isEnabled());
                    assertFalse(fields.get(3).isEnabled());
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                assertEquals(2, findSpinner(opened.get().getWindow().getDecorView()).getSelectedItemPosition());
                opened.get().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            });
            deadline = SystemClock.elapsedRealtime() + 10000;
            while (Global.getProxyConfiguration(context).username() != null
                && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(20);
            ProxyConfiguration cleared = new ProxyStore(context).load();
            assertEquals("proxy.invalid", cleared.host);
            assertNull(cleared.username());
            assertNull(cleared.password());
        } finally {
            if (activity != null) {
                SettingsActivity screen = activity;
                instrumentation.runOnMainSync(screen::finishAndRemoveTask);
            }
            Global.saveProxyConfiguration(context, previous);
            java.lang.reflect.Field databaseField = Database.class.getDeclaredField("database");
            databaseField.setAccessible(true);
            databaseField.set(null, previousDatabase);
            Queries.setDb(previousDatabase);
            helper.close();
            database.close();
        }
    }

    private static void collectFields(View view, java.util.List<EditText> fields) {
        if (view instanceof EditText) fields.add((EditText) view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectFields(group.getChildAt(i), fields);
        }
    }

    private static CheckBox findCheckBox(View view) {
        if (view instanceof CheckBox) return (CheckBox) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                CheckBox found = findCheckBox(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void lostKeyBlocksUntilExplicitRecovery() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        java.lang.reflect.Field initialized = Global.class.getDeclaredField("proxyInitialized");
        initialized.setAccessible(true);
        assumeFalse("Run this test in a fresh instrumentation process", initialized.getBoolean(null));
        ProxyStore store = new ProxyStore(context);
        ProxyConfiguration previous = store.load();
        try {
            store.save(ProxyConfiguration.http("proxy.invalid", 8080, "user", "test-password", 42));
            KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
            keys.load(null);
            assertTrue(keys.containsAlias("nreader.proxy.v1"));
            keys.deleteEntry("nreader.proxy.v1");
            assertThrows(IOException.class, store::load);

            assertEquals(ProxyConfiguration.Mode.UNAVAILABLE, Global.getProxyConfiguration(context).mode);
            IOException blocked = assertThrows(IOException.class, () -> Global.getClient(context)
                .newCall(new Request.Builder().url("https://example.invalid/").build()).execute());
            assertEquals("Proxy configuration unavailable", blocked.getMessage());
            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0));
            assertEquals(ProxyConfiguration.Mode.DIRECT, new ProxyStore(context).load().mode);
        } finally {
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void damagedConfigurationCanBeRecoveredInSettings() throws Exception {
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        java.lang.reflect.Field initialized = Global.class.getDeclaredField("proxyInitialized");
        initialized.setAccessible(true);
        assumeFalse("Run this test in a fresh instrumentation process", initialized.getBoolean(null));
        ProxyStore store = new ProxyStore(context);
        ProxyConfiguration previous = store.load();
        SQLiteDatabase previousDatabase = Database.getDatabase();
        SettingsActivity activity = null;
        SQLiteDatabase database = SQLiteDatabase.create(null);
        DatabaseHelper helper = new DatabaseHelper(context);
        try {
            helper.onCreate(database);
            Database.setDatabase(database);
            store.save(ProxyConfiguration.http("proxy.invalid", 8080, null, null, 42));
            try (FileOutputStream output = new FileOutputStream(new File(context.getNoBackupFilesDir(), "proxy.v1"))) {
                output.write(new byte[] { 'N', 'R', 'P', 1, 0 });
            }
            Global.initFromShared(context);
            assertEquals(ProxyConfiguration.Mode.UNAVAILABLE, Global.getProxyConfiguration(context).mode);
            activity = (SettingsActivity) instrumentation.startActivitySync(new Intent(context, SettingsActivity.class)
                .putExtra("settings_screen", "settings_screen_downloads").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SettingsActivity screen = activity;
            java.util.concurrent.atomic.AtomicReference<AlertDialog> opened = new java.util.concurrent.atomic.AtomicReference<>();
            instrumentation.runOnMainSync(() -> {
                GeneralPreferenceFragment fragment = (GeneralPreferenceFragment) screen.getSupportFragmentManager()
                    .findFragmentById(R.id.fragment);
                Preference preference = fragment.findPreference(context.getString(R.string.preference_key_proxy));
                assertEquals(context.getString(R.string.proxy_configuration_unavailable), preference.getSummary().toString());
                preference.performClick();
                try {
                    java.lang.reflect.Field field = GeneralPreferenceFragment.class.getDeclaredField("proxyDialog");
                    field.setAccessible(true);
                    AlertDialog dialog = (AlertDialog) field.get(fragment);
                    opened.set(dialog);
                    Spinner mode = findSpinner(dialog.getWindow().getDecorView());
                    assertEquals(3, mode.getSelectedItemPosition());
                    mode.setSelection(1);
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                assertEquals(1, findSpinner(opened.get().getWindow().getDecorView()).getSelectedItemPosition());
                opened.get().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            });
            long deadline = SystemClock.elapsedRealtime() + 10000;
            while (Global.getProxyConfiguration(context).mode != ProxyConfiguration.Mode.DIRECT
                && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(20);
            assertEquals(ProxyConfiguration.Mode.DIRECT, Global.getProxyConfiguration(context).mode);
            assertEquals(ProxyConfiguration.Mode.DIRECT, new ProxyStore(context).load().mode);
        } finally {
            if (activity != null) {
                SettingsActivity screen = activity;
                instrumentation.runOnMainSync(screen::finishAndRemoveTask);
            }
            Global.saveProxyConfiguration(context, previous);
            java.lang.reflect.Field databaseField = Database.class.getDeclaredField("database");
            databaseField.setAccessible(true);
            databaseField.set(null, previousDatabase);
            Queries.setDb(previousDatabase);
            helper.close();
            database.close();
        }
    }

    private static Spinner findSpinner(View view) {
        if (view instanceof Spinner) return (Spinner) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                Spinner found = findSpinner(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void damagedStoredConfigurationBlocksStartupUntilExplicitRecovery() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        java.lang.reflect.Field initialized = Global.class.getDeclaredField("proxyInitialized");
        initialized.setAccessible(true);
        assumeFalse("Run this test in a fresh instrumentation process", initialized.getBoolean(null));
        ProxyStore store = new ProxyStore(context);
        ProxyConfiguration previous = store.load();
        try (ServerSocket origin = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            origin.setSoTimeout(300);
            store.save(ProxyConfiguration.http("proxy.invalid", 8080, null, null, 42));
            try (FileOutputStream output = new FileOutputStream(new File(context.getNoBackupFilesDir(), "proxy.v1"))) {
                output.write(new byte[] { 'N', 'R', 'P', 1, 0 });
            }
            String url = "https://127.0.0.1:" + origin.getLocalPort() + "/startup";
            OkHttpClient blocked = Global.getClient(context);
            assertEquals(ProxyConfiguration.Mode.UNAVAILABLE, Global.getProxyConfiguration(context).mode);
            IOException failure = assertThrows(IOException.class,
                () -> blocked.newCall(new Request.Builder().url(url).build()).execute());
            assertEquals("Proxy configuration unavailable", failure.getMessage());
            assertThrows(SocketTimeoutException.class, origin::accept);

            Global.saveProxyConfiguration(context, ProxyConfiguration.direct(0));
            okhttp3.Call call = Global.getClient(context).newCall(new Request.Builder().url(url).build());
            call.enqueue(new okhttp3.Callback() {
                @Override public void onFailure(okhttp3.Call ignored, IOException exception) { }
                @Override public void onResponse(okhttp3.Call ignored, okhttp3.Response response) { response.close(); }
            });
            origin.setSoTimeout(5000);
            try (Socket connection = origin.accept()) {
                assertTrue(connection.isConnected());
                call.cancel();
            }
        } finally {
            Global.saveProxyConfiguration(context, previous);
        }
    }

    @Test public void firstClientLoadsStoredRouteAndUninitializedClientsFailClosed() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        java.lang.reflect.Field initialized = Global.class.getDeclaredField("proxyInitialized");
        initialized.setAccessible(true);
        assumeFalse("Run this test in a fresh instrumentation process", initialized.getBoolean(null));
        ProxyStore store = new ProxyStore(context);
        ProxyConfiguration previous = store.load();
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket origin = new ServerSocket(0, 1, loopback);
             ServerSocket proxy = new ServerSocket(0, 1, loopback)) {
            origin.setSoTimeout(300);
            proxy.setSoTimeout(5000);
            store.save(ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), null, null, 42));
            String url = "https://127.0.0.1:" + origin.getLocalPort() + "/startup";
            OkHttpClient early = Global.applyProxy(new OkHttpClient.Builder()).callTimeout(2, TimeUnit.SECONDS).build();
            IOException earlyFailure = assertThrows(IOException.class,
                () -> early.newCall(new Request.Builder().url(url).build()).execute());
            assertEquals("Proxy configuration unavailable", earlyFailure.getMessage());
            assertThrows(SocketTimeoutException.class, origin::accept);

            OkHttpClient client = Global.getClient(context);
            assertEquals(proxy.getLocalPort(), ((java.net.InetSocketAddress) client.proxy().address()).getPort());
            okhttp3.Call call = client.newCall(new Request.Builder().url(url).build());
            call.enqueue(new okhttp3.Callback() {
                @Override public void onFailure(okhttp3.Call ignored, IOException exception) { }
                @Override public void onResponse(okhttp3.Call ignored, okhttp3.Response response) { response.close(); }
            });
            try (Socket connection = proxy.accept()) {
                connection.setSoTimeout(5000);
                BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                assertTrue(input.readLine().startsWith("CONNECT 127.0.0.1:" + origin.getLocalPort() + " "));
                call.cancel();
            }
            assertThrows(SocketTimeoutException.class, origin::accept);
        } finally {
            store.save(previous);
        }
    }
}
