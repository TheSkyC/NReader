package com.theskyc.nreader.settings;

import android.content.Context;

import androidx.annotation.NonNull;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.OnlineFavoriteClient;
import com.theskyc.nreader.async.database.GalleryDetailCacheStore;
import com.theskyc.nreader.async.database.OnlineFavoritePageStore;
import com.theskyc.nreader.async.database.SearchPageStore;

import java.io.IOException;

final class AccountCachePrivacy {
    private AccountCachePrivacy() { }

    static boolean beforeDeparture(@NonNull Context context, @NonNull AccountVault.Account account,
                                   boolean clearCurrentIdentity) throws IOException {
        if (!context.getSharedPreferences("Settings", Context.MODE_PRIVATE)
            .getBoolean(context.getString(R.string.preference_key_clear_departed_account_cache), false)) return false;
        String identity = account.type == AccountVault.Type.PASSWORD
            ? account.id : ApiAuthInterceptor.fingerprint(account.apiKey);
        try {
            if (clearCurrentIdentity) clearIdentity(context, identity);
            for (String retiredIdentity : account.retiredCacheIdentities) clearIdentity(context, retiredIdentity);
            return true;
        } catch (RuntimeException error) {
            throw new AccountRuntime.CacheCleanupException(error);
        }
    }

    private static void clearIdentity(@NonNull Context context, @NonNull String identity) {
        OnlineFavoriteClient.clearAccountCache(context, identity);
        OnlineFavoritePageStore.clearAccountCache(context, identity);
        SearchPageStore search = SearchPageStore.open(context);
        try {
            search.clearAccount(identity);
        } finally {
            search.close();
        }
        try (GalleryDetailCacheStore detail = GalleryDetailCacheStore.open(context)) {
            detail.clearAccount(identity);
        }
    }
}
