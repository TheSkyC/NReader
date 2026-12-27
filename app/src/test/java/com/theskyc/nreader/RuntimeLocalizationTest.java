// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Looper;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceViewHolder;

import com.google.android.material.slider.Slider;
import com.theskyc.nreader.async.database.export.Exporter;
import com.theskyc.nreader.components.views.MaterialSliderPreference;
import com.theskyc.nreader.settings.DefaultDialogs;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.utility.LocalizedDateTime;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class RuntimeLocalizationTest {
    @Test
    public void datesUseTheInterfaceLanguageWithAnEnglishProcessLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            Application application = RuntimeEnvironment.getApplication();
            Configuration configuration = new Configuration(application.getResources().getConfiguration());
            configuration.setLocale(Locale.FRANCE);
            Context french = application.createConfigurationContext(configuration);
            long now = Instant.parse("2026-12-15T12:00:00Z").toEpochMilli();

            assertTrue(LocalizedDateTime.formatDeadline(french, now).contains("déc."));
            long fiveMinutesAgo = now - 5 * DateUtils.MINUTE_IN_MILLIS;
            assertEquals("il y a 5 minutes", LocalizedDateTime.formatRelative(french, fiveMinutesAgo, now));
            assertEquals("dans 5 minutes",
                LocalizedDateTime.formatRelative(french, now + 5 * DateUtils.MINUTE_IN_MILLIS, now));
            assertTrue(LocalizedDateTime.formatRelative(french, now - DateUtils.WEEK_IN_MILLIS, now)
                .contains("déc."));
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    public void commentLengthLimitsUseLocalizedDigits() {
        Application application = RuntimeEnvironment.getApplication();
        Configuration configuration = new Configuration(application.getResources().getConfiguration());
        configuration.setLocale(Locale.forLanguageTag("ar-SA"));
        Context arabic = application.createConfigurationContext(configuration);
        String message = arabic.getString(R.string.comment_length_error, 10, 1000);

        assertTrue(message, message.contains("١٠") && message.contains("١٠٠٠"));
    }

    @Test
    public void tagLanguageNamesUseTheInterfaceLocaleAndKeepScriptCodes() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            Application application = RuntimeEnvironment.getApplication();
            for (String language : new String[]{"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR",
                    "it-IT", "ja-JP", "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"}) {
                Locale uiLocale = Locale.forLanguageTag(language);
                Configuration configuration = new Configuration(application.getResources().getConfiguration());
                configuration.setLocale(uiLocale);
                Context context = application.createConfigurationContext(configuration);
                String simplified = TagLanguage.displayName(context, "zh-Hans");
                String traditional = TagLanguage.displayName(context, "zh-Hant");
                assertTrue(language, simplified.contains(Locale.forLanguageTag("zh-Hans").getDisplayName(uiLocale)));
                assertTrue(language, traditional.contains(Locale.forLanguageTag("zh-Hant").getDisplayName(uiLocale)));
                assertTrue(language, simplified.contains("zh-Hans"));
                assertTrue(language, traditional.contains("zh-Hant"));
            }
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @Config(qualifiers = "ar-rSA")
    public void integerPreferenceSliderUsesResourceLocaleWithAnEnglishDeviceLocale() {
        Locale original = Locale.getDefault();
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Locale.setDefault(Locale.US);
            Activity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            MaterialSliderPreference preference = new MaterialSliderPreference(activity, null);
            preference.setPersistent(false);
            View row = LayoutInflater.from(activity).inflate(R.layout.preference_material_slider, null);
            preference.onBindViewHolder(PreferenceViewHolder.createInstanceForTests(row));
            Slider slider = row.findViewById(R.id.preference_slider);
            TextView value = row.findViewById(R.id.preference_slider_value);
            assertEquals("٠", value.getText().toString());
            slider.setValue(12);
            assertEquals("١٢", value.getText().toString());
            slider.setValue(37);
            assertEquals("٣٧", value.getText().toString());
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @Config(qualifiers = "ar-rSA")
    public void arabicPageDialogDisplaysLocalDigitsAndAcceptsBothDigitSets() {
        Locale original = Locale.getDefault();
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Locale.setDefault(Locale.US);
            Activity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            AtomicInteger selected = new AtomicInteger(-1);
            DefaultDialogs.pageChangerDialog(new DefaultDialogs.Builder(activity)
                .setTitle(R.string.from_page).setMin(1).setMax(200).setActual(12)
                .setDialogs(new DefaultDialogs.CustomDialogResults() {
                    @Override public void positive(int actual) {
                        selected.set(actual);
                    }
                }));
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            EditText entry = dialog.findViewById(R.id.edit_page);
            Slider slider = dialog.findViewById(R.id.page_slider);
            assertEquals("١٢", entry.getText().toString());
            assertEquals("٢٠٠", ((TextView) dialog.findViewById(R.id.page)).getText().toString());
            assertEquals(InputType.TYPE_CLASS_NUMBER, entry.getInputType());
            dialog.findViewById(R.id.next).performClick();
            assertEquals("١٣", entry.getText().toString());
            dialog.findViewById(R.id.prev).performClick();
            assertEquals("١٢", entry.getText().toString());
            entry.getText().replace(0, entry.length(), "37");
            assertEquals(36f, slider.getValue(), 0f);
            entry.getText().replace(0, entry.length(), "٤٢");
            assertEquals("٤٢", entry.getText().toString());
            assertEquals(41f, slider.getValue(), 0f);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(42, selected.get());
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    public void backupFileNameRetainsAnAsciiTimestampWithArabicDeviceLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-SA"));
            SettingsActivity activity = Robolectric.buildActivity(SettingsActivity.class).get();
            String filename = Exporter.defaultExportName(activity);
            assertTrue(filename, filename.matches("Backup_[0-9]{8}_[0-9]{6}\\.zip"));
        } finally {
            Locale.setDefault(original);
        }
    }
}
