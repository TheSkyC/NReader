// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.theskyc.nreader.R;
import com.theskyc.nreader.SettingsActivity;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.views.GeneralPreferenceFragment;
import com.theskyc.nreader.components.status.Status;
import com.theskyc.nreader.components.status.StatusManager;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class ProxyDialogPresentationTest {
    @Test public void localizedDialogKeepsFieldsAndActionsAccessible() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Bundle arguments = InstrumentationRegistry.getArguments();
        String locale = arguments.getString("proxyLocale", "en");
        boolean dark = Boolean.parseBoolean(arguments.getString("proxyDark", "false"));
        boolean landscape = Boolean.parseBoolean(arguments.getString("proxyLandscape", "false"));
        String caseName = locale + (dark ? "-dark" : "-light") + (landscape ? "-landscape" : "-portrait");
        ProxyConfiguration previous = Global.getProxyConfiguration(context);
        SQLiteDatabase previousDatabase = Database.getDatabase();
        List<Status> previousStatuses = StatusManager.toList();
        SQLiteDatabase database = SQLiteDatabase.create(null);
        DatabaseHelper helper = new DatabaseHelper(context);
        int previousNight = AppCompatDelegate.getDefaultNightMode();
        LocaleListCompat previousLocales = Build.VERSION.SDK_INT >= 33
            ? LocaleListCompat.wrap(context.getSystemService(android.app.LocaleManager.class).getApplicationLocales())
            : AppCompatDelegate.getApplicationLocales();
        AtomicReference<SettingsActivity> activity = new AtomicReference<>();
        AtomicReference<AlertDialog> dialog = new AtomicReference<>();
        try {
            helper.onCreate(database);
            Database.setDatabase(database);
            Global.initFromShared(context);
            Global.saveProxyConfiguration(context, ProxyConfiguration.http("proxy.invalid", 8080, "fixture-user", "fixture-password", 0));
            instrumentation.runOnMainSync(() -> {
                AppCompatDelegate.setDefaultNightMode(dark ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
                if (Build.VERSION.SDK_INT >= 33)
                    context.getSystemService(android.app.LocaleManager.class).setApplicationLocales(android.os.LocaleList.forLanguageTags(locale));
                else AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(locale));
            });
            activity.set((SettingsActivity) instrumentation.startActivitySync(new Intent(context, SettingsActivity.class)
                .putExtra("settings_screen", "settings_screen_downloads").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            instrumentation.runOnMainSync(() -> {
                activity.get().setRequestedOrientation(landscape
                    ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            });
            int expectedOrientation = landscape ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
            long deadline = SystemClock.elapsedRealtime() + 10000;
            AtomicReference<SettingsActivity> ready = new AtomicReference<>();
            while (ready.get() == null && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync(() -> {
                    for (android.app.Activity candidate : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) {
                        if (candidate instanceof SettingsActivity && candidate.getResources().getConfiguration().orientation == expectedOrientation
                            && matchesLocale(locale, candidate.getResources().getConfiguration().getLocales().get(0))) {
                            SettingsActivity screen = (SettingsActivity) candidate;
                            GeneralPreferenceFragment fragment = (GeneralPreferenceFragment) screen.getSupportFragmentManager().findFragmentById(R.id.fragment);
                            if (fragment != null && fragment.findPreference(screen.getString(R.string.preference_key_proxy)) != null) {
                                ready.set(screen);
                                fragment.findPreference(screen.getString(R.string.preference_key_proxy)).performClick();
                                try {
                                    java.lang.reflect.Field field = GeneralPreferenceFragment.class.getDeclaredField("proxyDialog");
                                    field.setAccessible(true);
                                    dialog.set((AlertDialog) field.get(fragment));
                                } catch (ReflectiveOperationException exception) { throw new AssertionError(exception); }
                                break;
                            }
                        }
                    }
                });
                SystemClock.sleep(50);
            }
            assertNotNull("Settings did not reach the requested orientation", ready.get());
            activity.set(ready.get());
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                SettingsActivity screen = activity.get();
                Configuration configuration = screen.getResources().getConfiguration();
                assertTrue(matchesLocale(locale, configuration.getLocales().get(0)));
                assertEquals(dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO,
                    configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK);
            });
            instrumentation.waitForIdleSync();
            SystemClock.sleep(500);
            capture(instrumentation, context, dialog.get(), caseName + "-initial");
            instrumentation.runOnMainSync(() -> {
                View root = dialog.get().getWindow().getDecorView();
                List<EditText> fields = new ArrayList<>();
                collect(root, EditText.class, fields);
                assertEquals(4, fields.size());
                int[] hints = { R.string.proxy_host, R.string.proxy_port, R.string.proxy_username, R.string.proxy_password };
                for (int index = 0; index < fields.size(); index++) {
                    assertEquals(activity.get().getString(hints[index]), fields.get(index).getHint().toString());
                    assertTrue(fields.get(index).isEnabled());
                    assertTrue("HTTP field is hidden", fields.get(index).isShown());
                }
                EditText passwordField = fields.get(3);
                passwordField.setText("new-fixture-password");
                assertTrue(passwordField.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod);
                String rendered = passwordField.getTransformationMethod().getTransformation(passwordField.getText(), passwordField).toString();
                assertTrue("Typed proxy password is displayed without masking", !rendered.contains("new-fixture-password"));
                AccessibilityNodeInfo password = fields.get(3).createAccessibilityNodeInfo();
                assertTrue("Password accessibility flag is missing; inputType=" + fields.get(3).getInputType()
                    + ", transformation=" + fields.get(3).getTransformationMethod(), password.isPassword());
                password.recycle();
                List<Spinner> modes = new ArrayList<>();
                collect(root, Spinner.class, modes);
                assertEquals(2, modes.get(0).getSelectedItemPosition());
                assertTrue(modes.get(0).getId() != View.NO_ID);
                assertVisible(dialog.get().getButton(AlertDialog.BUTTON_POSITIVE));
                assertVisible(dialog.get().getButton(AlertDialog.BUTTON_NEGATIVE));
                root.clearFocus();
                ((InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(root.getWindowToken(), 0);
            });
            SystemClock.sleep(500);
            capture(instrumentation, context, dialog.get(), caseName + "-top");
            instrumentation.runOnMainSync(() -> {
                List<ScrollView> scrolls = new ArrayList<>();
                collect(dialog.get().getWindow().getDecorView(), ScrollView.class, scrolls);
                scrolls.get(0).fullScroll(View.FOCUS_DOWN);
            });
            SystemClock.sleep(300);
            capture(instrumentation, context, dialog.get(), caseName + "-bottom");
            List<EditText> reachableFields = new ArrayList<>();
            instrumentation.runOnMainSync(() -> collect(dialog.get().getWindow().getDecorView(), EditText.class, reachableFields));
            for (EditText field : reachableFields) {
                instrumentation.runOnMainSync(() -> field.requestRectangleOnScreen(new Rect(0, 0, field.getWidth(), field.getHeight()), true));
                instrumentation.waitForIdleSync();
                instrumentation.runOnMainSync(() -> assertVisible(field));
            }
            ProxyConfiguration beforeCancel = Global.getProxyConfiguration(context);
            instrumentation.runOnMainSync(() -> {
                assertVisible(dialog.get().getButton(AlertDialog.BUTTON_POSITIVE));
                assertVisible(dialog.get().getButton(AlertDialog.BUTTON_NEGATIVE));
                reachableFields.get(0).setText("discarded.invalid");
                dialog.get().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> assertTrue("Cancel did not dismiss the dialog", !dialog.get().isShowing()));
            org.junit.Assert.assertSame(beforeCancel, Global.getProxyConfiguration(context));
        } finally {
            instrumentation.runOnMainSync(() -> {
                if (dialog.get() != null) dialog.get().dismiss();
                if (activity.get() != null) activity.get().finishAndRemoveTask();
                if (Build.VERSION.SDK_INT >= 33)
                    context.getSystemService(android.app.LocaleManager.class).setApplicationLocales(android.os.LocaleList.forLanguageTags(previousLocales.toLanguageTags()));
                else AppCompatDelegate.setApplicationLocales(previousLocales);
                AppCompatDelegate.setDefaultNightMode(previousNight);
            });
            try {
                Global.saveProxyConfiguration(context, previous);
            } finally {
                if (previousDatabase != null) Database.setDatabase(previousDatabase);
                else {
                    java.lang.reflect.Field databaseField = Database.class.getDeclaredField("database");
                    databaseField.setAccessible(true);
                    databaseField.set(null, null);
                    Queries.setDb(null);
                }
                StatusManager.replaceAll(previousStatuses);
                helper.close();
                database.close();
            }
        }
    }

    private static boolean matchesLocale(String requested, Locale actual) {
        Locale expected = Locale.forLanguageTag(requested);
        return expected.getLanguage().equals(actual.getLanguage())
            && (expected.getCountry().isEmpty() || expected.getCountry().equals(actual.getCountry()));
    }

    private static void assertVisible(View view) {
        Rect visible = new Rect();
        assertTrue("Dialog action is not visible", view.getGlobalVisibleRect(visible));
        assertEquals(view.getHeight(), visible.height());
        assertEquals(view.getWidth(), visible.width());
    }

    private static <T extends View> void collect(View view, Class<T> type, List<T> found) {
        if (type.isInstance(view)) found.add(type.cast(view));
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) collect(group.getChildAt(index), type, found);
        }
    }

    private static void capture(Instrumentation instrumentation, Context context, AlertDialog dialog, String name) throws Exception {
        File directory = new File(context.getExternalFilesDir(null), "proxy-ui");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        AtomicReference<Bitmap> captured = new AtomicReference<>();
        AtomicInteger status = new AtomicInteger(-1);
        CountDownLatch completed = new CountDownLatch(1);
        instrumentation.runOnMainSync(() -> {
            View root = dialog.getWindow().getDecorView();
            Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            captured.set(bitmap);
            PixelCopy.request(dialog.getWindow(), bitmap, result -> {
                status.set(result);
                completed.countDown();
            }, new Handler(Looper.getMainLooper()));
        });
        assertTrue("Dialog capture timed out", completed.await(10, TimeUnit.SECONDS));
        assertEquals(PixelCopy.SUCCESS, status.get());
        Bitmap bitmap = captured.get();
        try (FileOutputStream output = new FileOutputStream(new File(directory, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            bitmap.recycle();
        }
    }
}
