package com.theskyc.nreader;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputLayout;
import com.theskyc.nreader.api.ApiRateLimiter;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.loginapi.User;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;

public class ApiKeyActivity extends GeneralActivity {
    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    private static final String KEY_EDITED = "api_key_edited";
    public static final String EXTRA_ADD_ACCOUNT = "add_account";
    public static final String EXTRA_ACCOUNT_ID = "account_id";

    private TextView statusText;
    private TextView validationError;
    private LinearLayout inputGroup;
    private EditText apiKeyInput;
    private TextInputLayout apiKeyInputLayout;
    private ProgressBar progressBar;
    private MaterialButton openApiKeyPage;
    private MaterialButton clearApiKey;
    private MaterialButton validateApiKey;
    private boolean validationInFlight = false;
    private boolean addAccount;
    private boolean keyEdited;
    private boolean updatingKey;
    @Nullable private String targetAccountId;
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final AtomicReference<Call> validationCall = new AtomicReference<>();
    private final AtomicInteger validationState = new AtomicInteger();
    private final Runnable identityObserver = this::loadSavedApiKey;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_api_key);
        addAccount = getIntent().getBooleanExtra(EXTRA_ADD_ACCOUNT, false);
        targetAccountId = getIntent().getStringExtra(EXTRA_ACCOUNT_ID);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setTitle(R.string.title_activity_api_key);
        assert getSupportActionBar() != null;
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setDisplayShowTitleEnabled(true);

        statusText = findViewById(R.id.api_key_status_text);
        validationError = findViewById(R.id.api_key_validation_error);
        inputGroup = findViewById(R.id.api_key_input_group);
        apiKeyInputLayout = findViewById(R.id.api_key_input_layout);
        apiKeyInput = findViewById(R.id.api_key_input);
        keyEdited = savedInstanceState != null && savedInstanceState.getBoolean(KEY_EDITED, false);
        apiKeyInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                if (!updatingKey) keyEdited = true;
                if (!updatingKey) validationError.setVisibility(View.GONE);
                if (apiKeyInputLayout.isErrorEnabled()) {
                    apiKeyInputLayout.setError(null);
                    apiKeyInputLayout.setErrorEnabled(false);
                }
            }
            @Override public void afterTextChanged(android.text.Editable text) { }
        });
        progressBar = findViewById(R.id.login_progress);
        openApiKeyPage = findViewById(R.id.open_api_key_page);
        clearApiKey = findViewById(R.id.clear_api_key);
        validateApiKey = findViewById(R.id.validate_api_key);

        setInputVisible(true);
        openApiKeyPage.setOnClickListener(v -> openApiKeyPage());
        clearApiKey.setOnClickListener(v -> clearSavedApiKey());
        validateApiKey.setOnClickListener(v -> validateAndSaveApiKey());
        loadSavedApiKey();
    }

    @Override
    protected void onStart() {
        super.onStart();
        AuthStore.observeIdentityChanges(identityObserver);
        loadSavedApiKey();
    }

    @Override
    protected void onStop() {
        AuthStore.removeIdentityObserver(identityObserver);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadSavedApiKey();
    }

    private void openApiKeyPage() {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Utility.getBaseUrl() + "user/settings#apikeys")));
    }

    private void updateStatusMessage(@NonNull String message) {
        statusText.setText(message);
    }

    private void setInputVisible(boolean visible) {
        inputGroup.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void setLoading(boolean loading) {
        validationInFlight = loading;
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        apiKeyInput.setEnabled(!loading);
        openApiKeyPage.setEnabled(!loading);
        clearApiKey.setEnabled(!loading && AuthStore.hasApiKey(this));
        validateApiKey.setEnabled(!loading);
        updateStatusMessage(getStatusMessage());
    }

    private void loadSavedApiKey() {
        AccountVault.Account target = targetAccount();
        String apiKey = targetAccountId != null ? (target == null ? null : target.apiKey)
            : addAccount ? null : AuthStore.getApiKey(this);
        if (apiKey != null && !validationInFlight && !keyEdited) {
            updatingKey = true;
            apiKeyInput.setText(apiKey);
            updatingKey = false;
        }
        clearApiKey.setEnabled(!addAccount && !validationInFlight && AuthStore.hasApiKey(this));
        clearApiKey.setVisibility(addAccount || targetAccountId != null ? View.GONE : View.VISIBLE);
        updateStatusMessage(getStatusMessage());
    }

    @NonNull
    private String getStatusMessage() {
        if (targetAccountId != null) {
            AccountVault.Account account = targetAccount();
            if (account == null) {
                AccountRepository repository = AccountRuntime.repository();
                return getString(repository != null && !repository.isOpen() && AccountRuntime.openError() == null
                    ? R.string.accounts_loading : R.string.account_storage_error);
            }
            return getString(account.rejected ? R.string.login_status_api_key_invalid : R.string.login_status_api_key_saved);
        }
        if (addAccount) return getString(R.string.login_api_key_intro_message);
        if (AuthStore.hasValidApiKey(this)) return getString(R.string.login_status_api_key_saved);
        if (AuthStore.hasApiKey(this)) return getString(R.string.login_status_api_key_invalid);
        return getString(R.string.login_api_key_intro_message);
    }

    @Nullable
    private AccountVault.Account targetAccount() {
        AccountRepository repository = AccountRuntime.repository();
        AccountVault.State state = repository == null ? null : repository.snapshot();
        if (targetAccountId == null || state == null) return null;
        for (AccountVault.Account account : state.accounts) {
            if (targetAccountId.equals(account.id) && account.type == AccountVault.Type.API_KEY) return account;
        }
        return null;
    }

    private void clearSavedApiKey() {
        AccountRepository repository = AccountRuntime.repository();
        if (repository != null) {
            AccountVault.Account account = AccountRuntime.activeAccount();
            if (account == null || account.type != AccountVault.Type.API_KEY) return;
            setLoading(true);
            AccountRuntime.execute(store -> store.remove(account.id), error -> {
                if (isFinishing() || isDestroyed()) return;
                setLoading(false);
                if (error != null) {
                    showAccountFeedback(getString(AccountRuntime.errorMessage(error)), FeedbackMessage.Category.ERROR,
                        "api-key-remove", 4500, false);
                    return;
                }
                Login.updateUser(null);
                apiKeyInput.setText("");
                loadSavedApiKey();
                showAccountFeedback(getString(R.string.login_api_key_removed), FeedbackMessage.Category.SUCCESS,
                    "api-key-remove", 2800, false);
            });
            return;
        }
        AuthStore.clear(this);
        Login.updateUser(null);
        apiKeyInput.setText("");
        clearApiKey.setEnabled(false);
        updateStatusMessage(getStatusMessage());
        showAccountFeedback(getString(R.string.login_api_key_removed), FeedbackMessage.Category.SUCCESS,
            "api-key-remove", 2800, false);
    }

    private void validateAndSaveApiKey() {
        validationError.setVisibility(View.GONE);
        String apiKey = apiKeyInput.getText().toString().trim();
        if (apiKey.isEmpty()) {
            apiKeyInputLayout.setError(getString(R.string.login_api_key_empty));
            apiKeyInput.requestFocus();
            return;
        }
        String candidateId = ApiAuthInterceptor.fingerprint(apiKey);

        setLoading(true);
        AccountRepository repository = AccountRuntime.repository();
        long generation = repository == null ? -1 : repository.identityGeneration();
        if (repository != null && generation < 0) {
            setLoading(false);
            showAccountFeedback(getString(R.string.account_storage_error), FeedbackMessage.Category.ERROR,
                "account-storage", 4500, false);
            return;
        }
        Request request = new Request.Builder()
            .url(Utility.getApiBaseUrl() + "user")
            .header("Authorization", "Key " + apiKey)
            .build();
        Call pending = Global.getClient(this).newCall(request);
        validationState.set(1);
        validationCall.set(pending);
        pending.enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                validationCall.compareAndSet(call, null);
                validationState.compareAndSet(1, 0);
                if (stopped.get()) return;
                String rateLimitMessage = e instanceof ApiRateLimitException
                    ? rateLimitMessage(((ApiRateLimitException) e).getRetryAfterMillis()) : null;
                if (rateLimitMessage == null) LogUtility.e("API key validation failed", e);
                runOnUiThread(() -> {
                    if (stopped.get() || isFinishing() || isDestroyed()) return;
                    setLoading(false);
                    if (rateLimitMessage == null) showValidationError(R.string.unable_to_connect_to_the_site);
                    else showValidationError(rateLimitMessage);
                });
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                try (response) {
                    if (stopped.get()) return;
                    User profile = readValidatedProfile(response);
                    if (profile != null) {
                        if (!validationState.compareAndSet(1, 2)) return;
                        if (repository == null) {
                            AuthStore.saveApiKey(ApiKeyActivity.this, apiKey, true);
                        } else {
                            try {
                                AccountVault.Account account = new AccountVault.Account(candidateId, AccountVault.Type.API_KEY,
                                    profile.getUsername(), null, apiKey, null, null, 0, 0,
                                    false, profile.getId(), null, profile.getAvatarUrl());
                                if (stopped.get()) return;
                                if (!repository.putApiKeyAndSelect(account, targetAccountId, generation))
                                    throw new IOException("Account changed");
                            } catch (IOException | IllegalArgumentException exception) {
                                runOnUiThread(() -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    setLoading(false);
                                    showAccountFeedback(
                                        exception instanceof com.theskyc.nreader.settings.AuthSessionStore.AccountMismatchException
                                            ? getString(R.string.account_identity_unconfirmed)
                                            : getString(AccountRuntime.errorMessage(exception)),
                                        FeedbackMessage.Category.ERROR, "api-key-save", 5000, false);
                                });
                                return;
                            }
                        }
                        Login.updateUser(null);
                        Login.isLogged(ApiKeyActivity.this);
                        runOnUiThread(() -> {
                            if (stopped.get() || isFinishing() || isDestroyed()) return;
                            setLoading(false);
                            showAccountFeedback(getString(R.string.login_api_key_saved),
                                FeedbackMessage.Category.SUCCESS, "api-key-saved", 3000, true);
                            finish();
                        });
                        return;
                    }

                    LogUtility.w("API key validation rejected: " + response.code());
                    validationState.compareAndSet(1, 0);
                    int errorMessage = response.code() == 401 || response.code() == 403
                        ? R.string.login_api_key_invalid : R.string.unable_to_connect_to_the_site;
                    String rateLimitMessage = null;
                    if (response.code() == 429) {
                        long wait = ApiRateLimiter.parseRetryAfter(response.header("Retry-After"),
                            System.currentTimeMillis());
                        rateLimitMessage = rateLimitMessage(wait);
                    }
                    String finalRateLimitMessage = rateLimitMessage;
                    runOnUiThread(() -> {
                        if (stopped.get() || isFinishing() || isDestroyed()) return;
                        setLoading(false);
                        if (finalRateLimitMessage == null) showValidationError(errorMessage);
                        else showValidationError(finalRateLimitMessage);
                    });
                } finally {
                    validationCall.compareAndSet(call, null);
                }
            }
        });
    }

    private void showValidationError(int message) {
        showValidationError(getString(message));
    }

    @NonNull private String rateLimitMessage(long retryAfterMillis) {
        if (retryAfterMillis > 0 && retryAfterMillis <= 7L * 24 * 60 * 60 * 1000) {
            long now = System.currentTimeMillis();
            long retryAt = retryAfterMillis > Long.MAX_VALUE - now
                ? Long.MAX_VALUE : now + retryAfterMillis;
            String time = android.text.format.DateUtils.formatDateTime(this,
                retryAt, android.text.format.DateUtils.FORMAT_SHOW_DATE
                    | android.text.format.DateUtils.FORMAT_SHOW_TIME);
            return getString(R.string.api_rate_limited_until, time);
        }
        return getString(R.string.api_rate_limited);
    }

    private void showValidationError(@NonNull CharSequence message) {
        validationError.setText(message);
        validationError.setVisibility(View.VISIBLE);
        validationError.post(() -> {
            if (validationError.getVisibility() == View.VISIBLE) {
                validationError.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, validationError.getWidth(), validationError.getHeight()));
            }
        });
    }

    private void showAccountFeedback(String text, FeedbackMessage.Category category,
            String key, long lifetimeMillis, boolean deliverAfterNavigation) {
        FeedbackCenter.show(this, new FeedbackMessage(text, category,
            category == FeedbackMessage.Category.ERROR
                ? FeedbackMessage.Priority.NORMAL : FeedbackMessage.Priority.ROUTINE,
            key, lifetimeMillis, deliverAfterNavigation, null, null));
    }

    @Nullable private static User readValidatedProfile(@NonNull Response response) {
        try {
            okhttp3.ResponseBody body = response.body();
            return response.isSuccessful() && body != null ? User.readResponse(body) : null;
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(KEY_EDITED, keyEdited);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        stopped.set(true);
        validationState.compareAndSet(1, 3);
        Call call = validationCall.getAndSet(null);
        if (call != null) call.cancel();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) finish();
        return super.onOptionsItemSelected(item);
    }
}
