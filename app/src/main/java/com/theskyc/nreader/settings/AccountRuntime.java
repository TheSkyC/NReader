package com.theskyc.nreader.settings;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.jm.JmAccountSession;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Application-wide access to the account repository; disk work runs on a dedicated worker. */
public final class AccountRuntime {
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    @Nullable private static volatile AccountRepository repository;
    @Nullable private static volatile IOException openError;
    @Nullable private static volatile CountDownLatch initialization;

    private AccountRuntime() { }

    public static synchronized void initialize(@NonNull Context context) {
        Context application = context.getApplicationContext();
        if (repository != null) return;
        AccountRepository created = new AccountRepository(new AccountVault(application),
            (account, clearCurrentIdentity) -> AccountCachePrivacy.beforeDeparture(application, account, clearCurrentIdentity));
        CountDownLatch ready = new CountDownLatch(1);
        initialization = ready;
        openError = null;
        repository = created;
        AuthStore.beginIdentityChange();
        worker.execute(() -> {
            try {
                created.open();
            } catch (IOException exception) {
                openError = exception;
                LogUtility.w("Unable to open account storage: " + exception.getClass().getSimpleName());
            } catch (RuntimeException exception) {
                openError = new IOException("Unable to open account storage", exception);
                LogUtility.w("Unable to open account storage: " + exception.getClass().getSimpleName());
            } finally {
                AuthStore.endIdentityChange();
                ready.countDown();
            }
        });
    }

    static void awaitInitialization() throws IOException {
        CountDownLatch ready = initialization;
        if (ready == null) return;
        try {
            if (!ready.await(10, TimeUnit.SECONDS)) throw new IOException("Account storage is still loading");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while loading account storage", exception);
        }
    }

    @Nullable public static AccountRepository repository() {
        return repository;
    }

    @Nullable public static IOException openError() {
        return openError;
    }

    @Nullable public static AccountVault.Account activeAccount() {
        return activeAccount(SourceId.NHENTAI);
    }

    @Nullable public static AccountVault.Account activeAccount(@NonNull SourceId sourceId) {
        AccountRepository current = repository;
        AccountVault.State state = current == null ? null : current.snapshot();
        return state == null ? null : state.activeAccount(sourceId);
    }

    @Nullable public static JmAccountSession activeJmSession() {
        AccountVault.Account account = activeAccount(SourceId.JMCOMIC);
        if (account == null || account.rejected || account.accessToken == null || account.userId <= 0
            || !account.id.equals("jmcomic:" + account.userId)) return null;
        try {
            JmAccountSession session = JmAccountSession.restore(account.accessToken);
            return session.userId() == account.userId ? session : null;
        } catch (IllegalArgumentException invalidSession) {
            LogUtility.w("Stored JM session is invalid");
            return null;
        }
    }

    public interface Operation {
        void run(@NonNull AccountRepository repository) throws IOException;
    }

    public interface Completion {
        void complete(@Nullable IOException error);
    }

    public static final class CacheCleanupException extends IOException {
        CacheCleanupException(Throwable cause) {
            super("Unable to clear departed account caches", cause);
        }
    }

    public static int errorMessage(@Nullable Throwable error) {
        if (error instanceof AccountRepository.CacheIdentityHistoryFullException)
            return R.string.account_cache_identity_history_full;
        return error instanceof CacheCleanupException
            ? R.string.account_cache_clear_before_switch_failed : R.string.account_storage_error;
    }

    public static void execute(@NonNull Operation operation, @NonNull Completion completion) {
        worker.execute(() -> {
            IOException failure = null;
            try {
                AccountRepository current = repository;
                if (current == null || !current.isOpen()) throw new IOException("Account storage is unavailable", openError);
                operation.run(current);
            } catch (IOException exception) {
                failure = exception;
            } catch (RuntimeException exception) {
                failure = new IOException("Account operation failed", exception);
            }
            IOException result = failure;
            main.post(() -> completion.complete(result));
        });
    }
}
