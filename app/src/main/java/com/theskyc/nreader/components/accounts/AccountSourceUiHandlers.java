// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.accounts;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.ApiKeyActivity;
import com.theskyc.nreader.JmAccountLoginActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.jm.JmAccountSession;
import com.theskyc.nreader.loginapi.NhentaiLoginApi;
import com.theskyc.nreader.settings.AccountVault;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Built-in account UI operations keyed by stable source identity. */
public final class AccountSourceUiHandlers {
    private static final List<AccountSourceUiHandler> HANDLERS = Collections.unmodifiableList(Arrays.asList(
        new NhentaiHandler(), new JmcomicHandler()));

    private AccountSourceUiHandlers() {}

    @Nullable
    public static AccountSourceUiHandler find(@NonNull SourceId sourceId) {
        for (AccountSourceUiHandler handler : HANDLERS) {
            if (sourceId.equals(handler.sourceId())) return handler;
        }
        return null;
    }

    private static final class NhentaiHandler implements AccountSourceUiHandler {
        @NonNull @Override public SourceId sourceId() { return SourceId.NHENTAI; }

        @NonNull @Override
        public List<AddMethod> addMethods(@NonNull Context context) {
            return Arrays.asList(
                new AddMethod(R.string.accounts_password_method,
                    new Intent(context, AccountLoginActivity.class)),
                new AddMethod(R.string.accounts_key_method,
                    new Intent(context, ApiKeyActivity.class).putExtra(ApiKeyActivity.EXTRA_ADD_ACCOUNT, true)));
        }

        @Nullable @Override
        public Intent reauthenticationIntent(@NonNull Context context, @NonNull AccountVault.Account account) {
            Intent intent = new Intent(context, account.type == AccountVault.Type.API_KEY
                ? ApiKeyActivity.class : AccountLoginActivity.class);
            intent.putExtra(account.type == AccountVault.Type.API_KEY
                ? ApiKeyActivity.EXTRA_ACCOUNT_ID : AccountLoginActivity.EXTRA_ACCOUNT_ID, account.id);
            return intent;
        }

        @Override
        public boolean needsSignIn(@NonNull AccountVault.Account account, long now) {
            return account.type == AccountVault.Type.PASSWORD
                && (account.refreshToken == null || account.refreshExpiry <= now);
        }

        @Nullable @Override
        public String avatarUrl(@NonNull AccountVault.Account account) {
            return NhentaiLoginApi.accountAvatarUrl(account.avatarUrl, account.userId);
        }
    }

    private static final class JmcomicHandler implements AccountSourceUiHandler {
        @NonNull @Override public SourceId sourceId() { return SourceId.JMCOMIC; }

        @NonNull @Override
        public List<AddMethod> addMethods(@NonNull Context context) {
            return Collections.singletonList(new AddMethod(R.string.accounts_password_method,
                new Intent(context, JmAccountLoginActivity.class)));
        }

        @Nullable @Override
        public Intent reauthenticationIntent(@NonNull Context context, @NonNull AccountVault.Account account) {
            if (account.type != AccountVault.Type.PASSWORD) return null;
            return new Intent(context, JmAccountLoginActivity.class)
                .putExtra(JmAccountLoginActivity.EXTRA_ACCOUNT_ID, account.id);
        }

        @Override
        public boolean needsSignIn(@NonNull AccountVault.Account account, long now) {
            if (account.rejected || account.accessToken == null || account.accessToken.isEmpty()) return true;
            try {
                JmAccountSession session = JmAccountSession.restore(account.accessToken);
                return session.userId() != account.userId
                    || !account.id.equals("jmcomic:" + session.userId());
            } catch (IllegalArgumentException invalidSession) {
                return true;
            }
        }

        @Nullable @Override public String avatarUrl(@NonNull AccountVault.Account account) { return null; }
    }
}
