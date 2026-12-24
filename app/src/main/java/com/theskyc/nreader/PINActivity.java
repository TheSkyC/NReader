package com.theskyc.nreader;

import static androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK;
import static androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import com.theskyc.nreader.components.activities.GeneralActivity;

import java.util.concurrent.Executor;

public class PINActivity extends GeneralActivity {
    @Override
    protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    private static final int FORWARDED_URI_GRANT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION
        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
    private SharedPreferences preferences;
    private boolean authSuccess = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        //Global.initActivity(this);
        setContentView(R.layout.activity_pin);
        preferences = getSharedPreferences("Settings", 0);
        if (!hasPin()) {
            finish();
            return;
        }
        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt biometricPrompt = new BiometricPrompt(this,
            executor, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationError(int errorCode,
                                              @NonNull CharSequence errString) {
                super.onAuthenticationError(errorCode, errString);
                Toast.makeText(getApplicationContext(),
                        getString(R.string.auth_error),
                        Toast.LENGTH_SHORT)
                    .show();
            }

            @Override
            public void onAuthenticationSucceeded(
                @NonNull BiometricPrompt.AuthenticationResult result) {
                super.onAuthenticationSucceeded(result);
                authSuccess = true;
                finish();
            }

            @Override
            public void onAuthenticationFailed() {
                super.onAuthenticationFailed();
                Toast.makeText(getApplicationContext(),
                        getString(R.string.auth_error),
                        Toast.LENGTH_SHORT)
                    .show();
            }
        });

        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.auth_title))
            .setSubtitle(getString(R.string.auth_subtitle))
            .setAllowedAuthenticators(BIOMETRIC_WEAK | DEVICE_CREDENTIAL)
            .build();

        Button unlockButton = findViewById(R.id.unlockButton);
        unlockButton.setOnClickListener(view -> biometricPrompt.authenticate(promptInfo));
        unlockButton.performClick();
    }

    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    private boolean hasPin() {
        return preferences.getBoolean(getString(R.string.preference_key_has_credentials), false);
    }

    @Override
    public void finish() {
        Intent i = createMainIntent(getIntent(), this);
        if (!hasPin() || authSuccess) {
            if (OnboardingActivity.shouldLaunch(this, i)) startActivity(OnboardingActivity.createIntent(this, i));
            else startActivity(i);
        }
        authSuccess = false;
        super.finish();
    }

    static Intent createMainIntent(Intent source, android.content.Context context) {
        Intent target = new Intent(source);
        target.setClass(context, MainActivity.class);
        target.setFlags(source.getFlags() & FORWARDED_URI_GRANT_FLAGS);
        return target;
    }
}
