// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.accounts;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.api.source.SourceId;

import java.util.List;

/** Supplies source-owned account operations to the host account screen. */
public interface AccountSourceUiHandler {
    @NonNull SourceId sourceId();
    @NonNull List<AddMethod> addMethods(@NonNull Context context);
    @Nullable Intent reauthenticationIntent(@NonNull Context context, @NonNull AccountVault.Account account);
    boolean needsSignIn(@NonNull AccountVault.Account account, long now);
    @Nullable String avatarUrl(@NonNull AccountVault.Account account);

    final class AddMethod {
        public final int labelResource;
        @NonNull public final Intent intent;

        public AddMethod(int labelResource, @NonNull Intent intent) {
            this.labelResource = labelResource;
            this.intent = intent;
        }
    }
}
