// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.MenuItem;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.jm.JmAccountSession;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class JmAccountLoginActivity extends GeneralActivity {
    public static final String EXTRA_ACCOUNT_ID = "account_id";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    @Nullable private CancellationSignal cancellationSignal;
    private EditText username;
    private EditText password;
    private CheckBox rememberPassword;
    private TextView status;
    private ProgressBar progress;
    private MaterialButton signIn;
    private boolean busy;
    private boolean destroyed;
    @Nullable private String targetAccountId;

    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account_login);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(R.string.accounts_source_jmcomic);
        }
        ((TextView) findViewById(R.id.account_description)).setText(R.string.jm_account_login_description);
        username = findViewById(R.id.account_username);
        password = findViewById(R.id.account_password);
        rememberPassword = findViewById(R.id.account_remember_password);
        status = findViewById(R.id.account_status);
        progress = findViewById(R.id.account_progress);
        signIn = findViewById(R.id.account_sign_in);
        findViewById(R.id.account_sign_out).setVisibility(View.GONE);
        targetAccountId = getIntent().getStringExtra(EXTRA_ACCOUNT_ID);
        if (targetAccountId != null) restoreTargetAccount();
        signIn.setOnClickListener(view -> startLogin());
        password.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            startLogin();
            return true;
        });
    }

    private void restoreTargetAccount() {
        AccountRepository repository = AccountRuntime.repository();
        AccountVault.Account account = repository == null ? null : repository.account(targetAccountId);
        if (account == null || !SourceId.JMCOMIC.equals(account.sourceId)) {
            status.setText(R.string.account_identity_unconfirmed);
            signIn.setEnabled(false);
            return;
        }
        username.setText(account.loginName == null ? account.username : account.loginName);
        if (account.password != null) {
            password.setText(account.password);
            rememberPassword.setChecked(true);
        }
    }

    private void startLogin() {
        if (busy) return;
        String loginName = username.getText().toString().trim();
        String loginPassword = password.getText().toString();
        if (loginName.isEmpty() || loginPassword.isEmpty()) {
            status.setText(R.string.account_login_error);
            return;
        }
        AccountRepository repository = AccountRuntime.repository();
        long generation = repository == null ? -1 : repository.identityGeneration();
        if (repository == null || repository.snapshot() == null || generation < 0) {
            status.setText(R.string.account_storage_error);
            return;
        }
        if (targetAccountId != null) {
            AccountVault.Account target = repository.account(targetAccountId);
            if (target == null || !SourceId.JMCOMIC.equals(target.sourceId)) {
                status.setText(R.string.account_identity_unconfirmed);
                return;
            }
        }
        boolean savePassword = rememberPassword.isChecked();
        CancellationSignal signal = new CancellationSignal();
        cancellationSignal = signal;
        setBusy(true);
        status.setText(R.string.accounts_loading);
        worker.execute(() -> {
            JmAccountSession session;
            try {
                session = JmComicSource.create(Global.getClient(this))
                    .login(loginName, loginPassword, signal);
                signal.throwIfCanceled();
            } catch (Exception failure) {
                postIfActive(() -> showFailure(failure));
                return;
            }
            if (targetAccountId != null && !targetAccountId.equals(accountId(session.userId()))) {
                postIfActive(() -> {
                    setBusy(false);
                    status.setText(R.string.account_identity_unconfirmed);
                });
                return;
            }
            AccountVault.Account account = new AccountVault.Account(SourceId.JMCOMIC,
                accountId(session.userId()), AccountVault.Type.PASSWORD, session.username(),
                savePassword ? loginPassword : null, null, session.serialize(), null,
                Long.MAX_VALUE, Long.MAX_VALUE, false, session.userId(), loginName, null);
            AccountRuntime.execute(store -> {
                if (signal.isCanceled())
                    throw new IOException("JM sign-in was cancelled");
                if (!store.putAndSelect(account, generation))
                    throw new IOException("Account selection changed during sign-in");
            }, error -> {
                if (destroyed || isFinishing()) return;
                if (error != null) {
                    setBusy(false);
                    status.setText(AccountRuntime.errorMessage(error));
                } else {
                    finish();
                }
            });
        });
    }

    private static String accountId(long userId) {
        if (userId <= 0) throw new IllegalArgumentException("Invalid JM account ID");
        return "jmcomic:" + userId;
    }

    private void showFailure(Exception failure) {
        if (destroyed || isFinishing()) return;
        LogUtility.w("JM sign-in failed", failure.getClass().getSimpleName());
        setBusy(false);
        status.setText(R.string.account_login_error);
    }

    private void setBusy(boolean value) {
        busy = value;
        signIn.setEnabled(!value);
        username.setEnabled(!value);
        password.setEnabled(!value);
        rememberPassword.setEnabled(!value);
        progress.setVisibility(value ? View.VISIBLE : View.GONE);
    }

    private void postIfActive(Runnable action) {
        runOnUiThread(() -> {
            if (!destroyed && !isFinishing()) action.run();
        });
    }

    @Override public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (cancellationSignal != null) cancellationSignal.cancel();
        worker.shutdownNow();
        super.onDestroy();
    }
}
