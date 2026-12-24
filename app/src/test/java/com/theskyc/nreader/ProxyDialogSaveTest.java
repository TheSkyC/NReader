// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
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

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ProxyDialogSaveTest {
    @Test public void recreationKeepsDraftUntilCanceled() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        Intent intent = new Intent(app, SettingsActivity.class)
            .putExtra("settings_screen", "settings_screen_downloads");
        try (ActivityController<SettingsActivity> controller =
                 Robolectric.buildActivity(SettingsActivity.class, intent).setup()) {
            Preference preference = controller.get().fragment.findPreference(
                app.getString(R.string.preference_key_proxy));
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
            boolean hasModeLabel = false;
            for (View view : views) {
                if (view instanceof TextView && view.getLabelFor() == mode.getId()
                    && app.getString(R.string.proxy_mode).contentEquals(((TextView) view).getText())) {
                    hasModeLabel = true;
                }
            }
            assertTrue(hasModeLabel);
            assertEquals(4, fields.size());
            mode.setSelection(2);
            fields.get(0).setText("proxy.example");
            fields.get(1).setText("8080");
            fields.get(2).setText("user");
            fields.get(3).setText("test-password");
            controller.recreate();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            AlertDialog restored = (AlertDialog) ShadowDialog.getLatestDialog();
            assertTrue(restored.isShowing());
            views.clear();
            fields.clear();
            collect(restored.getWindow().getDecorView(), views);
            for (View view : views) {
                if (view instanceof Spinner) mode = (Spinner) view;
                if (view instanceof EditText) fields.add((EditText) view);
            }
            assertEquals(2, mode.getSelectedItemPosition());
            assertEquals(4, fields.size());
            assertEquals("proxy.example", fields.get(0).getText().toString());
            assertEquals("8080", fields.get(1).getText().toString());
            assertEquals("user", fields.get(2).getText().toString());
            assertEquals("test-password", fields.get(3).getText().toString());
            restored.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            controller.recreate();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(restored.isShowing());
            assertFalse(((AlertDialog) ShadowDialog.getLatestDialog()).isShowing());
        } finally {
            SettingsTestSupport.awaitDatabaseWork();
        }
    }

    @Test public void delayedSelectionDoesNotUnlockFieldsAndFailedSaveRestoresThem() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        Field configurationField = Global.class.getDeclaredField("proxyConfiguration");
        configurationField.setAccessible(true);
        ProxyConfiguration previous = (ProxyConfiguration) configurationField.get(null);
        Field workerField = Global.class.getDeclaredField("PROXY_WORKER");
        workerField.setAccessible(true);
        ExecutorService worker = (ExecutorService) workerField.get(null);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        worker.execute(() -> {
            started.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        try {
            configurationField.set(null, ProxyConfiguration.direct(Long.MAX_VALUE - 1));
            Intent intent = new Intent(app, SettingsActivity.class)
                .putExtra("settings_screen", "settings_screen_downloads");
            try (ActivityController<SettingsActivity> controller =
                     Robolectric.buildActivity(SettingsActivity.class, intent).setup()) {
                Preference preference = controller.get().fragment.findPreference(
                    app.getString(R.string.preference_key_proxy));
                assertNotNull(preference);
                preference.performClick();
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                List<View> views = new ArrayList<>();
                collect(dialog.getWindow().getDecorView(), views);
                Spinner mode = null;
                CheckBox clear = null;
                List<EditText> fields = new ArrayList<>();
                for (View view : views) {
                    if (view instanceof Spinner) mode = (Spinner) view;
                    if (view instanceof CheckBox) clear = (CheckBox) view;
                    if (view instanceof EditText) fields.add((EditText) view);
                }
                assertNotNull(mode);
                assertNotNull(clear);
                assertTrue(fields.size() >= 4);
                mode.setSelection(2);
                mode.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
                mode.layout(0, 0, 400, 100);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                fields.get(0).setText("proxy.example");
                fields.get(1).setText("8080");
                configurationField.set(null, ProxyConfiguration.direct(Long.MAX_VALUE));
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertFalse(mode.isEnabled());
                for (EditText field : fields) assertFalse(field.isEnabled());
                mode.getOnItemSelectedListener().onItemSelected(mode, null, 2, 2);
                for (EditText field : fields) assertFalse(field.isEnabled());
                controller.recreate();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(dialog.isShowing());
                views.clear();
                fields.clear();
                collect(dialog.getWindow().getDecorView(), views);
                for (View view : views) {
                    if (view instanceof Spinner) mode = (Spinner) view;
                    if (view instanceof CheckBox) clear = (CheckBox) view;
                    if (view instanceof EditText) fields.add((EditText) view);
                }
                assertFalse(mode.isEnabled());
                for (EditText field : fields) assertFalse(field.isEnabled());
                assertEquals("proxy.example", fields.get(0).getText().toString());
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!mode.isEnabled() && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertTrue(mode.isEnabled());
                for (EditText field : fields) assertTrue(field.isEnabled());
                assertTrue(clear.isEnabled());
                dialog.dismiss();
            }
        } finally {
            release.countDown();
            worker.submit(() -> { }).get(5, TimeUnit.SECONDS);
            configurationField.set(null, previous);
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
