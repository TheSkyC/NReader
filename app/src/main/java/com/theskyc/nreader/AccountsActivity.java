package com.theskyc.nreader;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.lifecycle.ViewModelProvider;

import com.bumptech.glide.RequestManager;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.activities.AccountReauthCoordinator;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.loginapi.NhentaiLoginApi;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;

import java.util.Objects;

public final class AccountsActivity extends GeneralActivity {
    private static final String STATE_OPERATION_ERROR = "account_operation_error";
    private LinearLayout list;
    private TextView status;
    private TextView operationError;
    private MaterialButton add;
    private MaterialButton guest;
    private boolean busy;
    private int operationErrorResource;
    private AccountOperationViewModel operationModel;
    private final Runnable observer = this::render;

    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    @Override protected boolean supportsAccountRecovery() {
        return true;
    }

    @Override protected void onAccountRecoveryChanged() {
        render();
    }

    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_accounts);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        list = findViewById(R.id.accounts_list);
        status = findViewById(R.id.accounts_status);
        operationError = findViewById(R.id.accounts_operation_error);
        if (savedInstanceState != null) {
            operationErrorResource = savedInstanceState.getInt(STATE_OPERATION_ERROR);
            if (operationErrorResource != 0) {
                operationError.setText(operationErrorResource);
                operationError.setVisibility(View.VISIBLE);
            }
        }
        add = findViewById(R.id.accounts_add);
        guest = findViewById(R.id.accounts_guest);
        add.setOnClickListener(view -> chooseMethod());
        guest.setOnClickListener(view -> select(null));
        operationModel = new ViewModelProvider(this).get(AccountOperationViewModel.class);
        operationModel.state().observe(this, this::showOperationState);
    }

    @Override protected void onStart() {
        super.onStart();
        AuthStore.observeIdentityChanges(observer);
        render();
    }

    @Override protected void onStop() {
        AuthStore.removeIdentityObserver(observer);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_OPERATION_ERROR, operationErrorResource);
    }

    private void render() {
        if (isFinishing() || isDestroyed()) return;
        AccountRepository repository = AccountRuntime.repository();
        AccountVault.State state = repository == null ? null : repository.snapshot();
        list.removeAllViews();
        add.setEnabled(!busy && state != null);
        guest.setEnabled(!busy && state != null && state.activeId != null);
        guest.setText(state != null && state.activeId == null
            ? getString(R.string.accounts_detail_format, getString(R.string.accounts_guest), getString(R.string.accounts_current))
            : getString(R.string.accounts_use_guest));
        if (state == null) {
            status.setText(AccountRuntime.openError() == null ? R.string.accounts_loading : R.string.account_storage_error);
            return;
        }
        status.setText(state.accounts.isEmpty() ? R.string.accounts_empty : R.string.accounts_shared_data);
        for (AccountVault.Account account : state.accounts) addAccountRow(account, state.activeId);
    }

    private void addAccountRow(AccountVault.Account account, @Nullable String activeId) {
        View row = getLayoutInflater().inflate(R.layout.item_account, list, false);
        TextView name = row.findViewById(R.id.account_name);
        TextView detail = row.findViewById(R.id.account_detail);
        TextView accountState = row.findViewById(R.id.account_state);
        ImageView avatar = row.findViewById(R.id.account_avatar);
        String displayName = account.username.isEmpty() ? getString(R.string.accounts_unnamed_key) : account.username;
        name.setText(displayName);
        String method = getString(account.type == AccountVault.Type.PASSWORD
            ? R.string.accounts_password_method : R.string.accounts_key_method);
        boolean current = Objects.equals(account.id, activeId);
        boolean recovering = current && AccountReauthCoordinator.isRunning(account.id);
        String state = null;
        if (account.rejected || (account.type == AccountVault.Type.PASSWORD
            && (account.refreshToken == null || account.refreshExpiry <= System.currentTimeMillis()))) {
            state = getString(account.type == AccountVault.Type.PASSWORD
                ? R.string.accounts_needs_sign_in : R.string.accounts_key_invalid);
            if (recovering || (current && account.type == AccountVault.Type.PASSWORD
                && AccountReauthCoordinator.status(account.id) != R.string.account_session_expired)) {
                state = AccountReauthCoordinator.statusText(this, account.id);
            }
        }
        detail.setText(method);
        if (state == null) {
            accountState.setVisibility(View.GONE);
        } else {
            accountState.setText(state);
            accountState.setVisibility(View.VISIBLE);
            if (recovering) {
                accountState.setTextColor(MaterialColors.getColor(accountState, R.attr.colorPrimary));
            }
        }
        row.findViewById(R.id.account_current).setVisibility(current ? View.VISIBLE : View.INVISIBLE);
        String avatarUrl = NhentaiLoginApi.accountAvatarUrl(account.avatarUrl, account.userId);
        RequestManager images = GlideX.with(avatar);
        if (images != null && avatarUrl != null)
            images.load(avatarUrl).placeholder(R.drawable.nav_account_placeholder)
                .error(R.drawable.nav_account_placeholder).circleCrop().into(avatar);
        View select = row.findViewById(R.id.account_select);
        select.setEnabled(!busy);
        String accountDetails = state == null ? method : getString(R.string.accounts_detail_format, method, state);
        String description = getString(R.string.accounts_detail_format, displayName, accountDetails);
        select.setContentDescription(current
            ? getString(R.string.accounts_detail_format, description, getString(R.string.accounts_current)) : description);
        select.setOnClickListener(view -> {
            if (!recovering || !AccountReauthCoordinator.open(this)) select(account.id);
        });
        View manage = row.findViewById(R.id.account_manage);
        manage.setEnabled(!busy);
        manage.setContentDescription(getString(R.string.accounts_manage_named, displayName));
        manage.setOnClickListener(view -> manage(account));
        list.addView(row);
    }

    private void chooseMethod() {
        String[] methods = {getString(R.string.accounts_password_method), getString(R.string.accounts_key_method)};
        new MaterialAlertDialogBuilder(this).setTitle(R.string.accounts_choose_method)
            .setItems(methods, (dialog, which) -> {
                Intent intent = new Intent(this, which == 0 ? AccountLoginActivity.class : ApiKeyActivity.class);
                if (which == 1) intent.putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true);
                startActivity(intent);
            })
            .setNegativeButton(R.string.cancel, null).show();
    }

    private void manage(AccountVault.Account account) {
        String avatar = NhentaiLoginApi.accountAvatarUrl(account.avatarUrl, account.userId);
        boolean showAvatar = avatar != null && Global.getDownloadPolicy() == Global.DataUsageType.FULL;
        boolean recovering = AccountReauthCoordinator.isRunning(account.id);
        String reauthenticate = getString(account.type == AccountVault.Type.API_KEY ? R.string.accounts_revalidate_key
            : recovering ? R.string.account_verify_title : R.string.accounts_reauthenticate);
        String remove = getString(R.string.accounts_remove);
        String[] actions = showAvatar
            ? new String[]{reauthenticate, remove, getString(R.string.viewer_view_avatar)}
            : new String[]{reauthenticate, remove};
        new MaterialAlertDialogBuilder(this).setTitle(account.username)
            .setItems(actions, (dialog, which) -> {
                if (which == 0) {
                    if (AccountReauthCoordinator.isRunning(account.id) && AccountReauthCoordinator.open(this)) return;
                    Intent intent = new Intent(this, account.type == AccountVault.Type.API_KEY
                        ? ApiKeyActivity.class : AccountLoginActivity.class);
                    intent.putExtra(account.type == AccountVault.Type.API_KEY
                        ? ApiKeyActivity.EXTRA_ACCOUNT_ID : AccountLoginActivity.EXTRA_ACCOUNT_ID, account.id);
                    startActivity(intent);
                }
                else if (which == 1) confirmRemove(account);
                else ImageViewerActivity.openAvatar(this, Uri.parse(avatar));
            }).setNegativeButton(R.string.cancel, null).show();
    }

    private void confirmRemove(AccountVault.Account account) {
        new MaterialAlertDialogBuilder(this).setMessage(R.string.account_remove_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.accounts_remove, (dialog, which) -> run(store -> store.remove(account.id))).show();
    }

    private void select(@Nullable String accountId) {
        AccountRepository repository = AccountRuntime.repository();
        AccountVault.State state = repository == null ? null : repository.snapshot();
        if (state == null || Objects.equals(state.activeId, accountId)) return;
        run(store -> store.select(accountId));
    }

    private void run(AccountRuntime.Operation operation) {
        operationModel.run(operation);
    }

    private void showOperationState(AccountOperationViewModel.State state) {
        if (state == null || isFinishing() || isDestroyed()) return;
        busy = state.busy;
        operationErrorResource = state.error;
        operationError.setVisibility(state.error == 0 ? View.GONE : View.VISIBLE);
        if (state.error != 0) {
            operationError.setText(state.error);
            ScrollView scroll = findViewById(R.id.accounts_scroll);
            scroll.post(() -> {
                if (operationError.getVisibility() == View.VISIBLE && !isFinishing() && !isDestroyed())
                    scroll.smoothScrollTo(0, operationError.getTop());
            });
        }
        if (state.consumeSuccess()) {
            Login.updateUser(null);
            Login.isLogged(this);
        }
        render();
    }

    @Override public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
