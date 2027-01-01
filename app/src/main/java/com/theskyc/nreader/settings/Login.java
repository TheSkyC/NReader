package com.theskyc.nreader.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.loginapi.User;
import com.theskyc.nreader.utility.Utility;

import java.util.List;
import java.util.Objects;

import okhttp3.HttpUrl;

public class Login {
    public static HttpUrl BASE_HTTP_URL;
    private static volatile User user;
    private static volatile String userIdentity;
    private static boolean accountTag;
    private static String accountTagKey;
    private static volatile SharedPreferences accountTagPreferences;
    private static final SharedPreferences.OnSharedPreferenceChangeListener accountTagListener =
        Login::onAccountTagPreferenceChanged;
    private static Context appContext;
    private static Context blacklistSyncContext;
    private static final Runnable blacklistIdentityObserver = Login::refreshBlacklistForIdentity;
    private static String onlineTagsIdentity;
    private static long onlineTagsRevision;
    private static long onlineTagsLoadSequence;
    private static long onlineTagsInstalledSequence;
    private static long onlineTagsMinimumSequence;
    private static long onlineTagsRefreshInFlight;
    private static long onlineTagsLastSync;
    private static boolean onlineTagsRefreshFailed;
    private static long automaticRefreshGeneration = -1;
    private static final java.util.Map<String, Long> pendingOnlineTagOperations = new java.util.HashMap<>();
    private static long onlineTagOperationSequence;
    private static long onlineTagsAuthGeneration = -1;
    private static volatile int onlineTagsRestores;
    private static volatile long onlineTagsRestoreGeneration;
    private static final java.util.concurrent.CopyOnWriteArrayList<Runnable> onlineTagsObservers =
        new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.concurrent.CopyOnWriteArrayList<Runnable> blacklistSyncObservers =
        new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());

    public static final class BlacklistSyncStatus {
        public final long lastSync;
        public final boolean refreshing;
        public final boolean failed;

        private BlacklistSyncStatus(long lastSync, boolean refreshing, boolean failed) {
            this.lastSync = lastSync;
            this.refreshing = refreshing;
            this.failed = failed;
        }
    }

    public static synchronized BlacklistSyncStatus blacklistSyncStatus() {
        synchronizeOnlineTagsGeneration();
        return new BlacklistSyncStatus(onlineTagsLastSync, onlineTagsRefreshInFlight != 0,
            onlineTagsRefreshFailed);
    }

    public static synchronized void startBlacklistSync() {
        blacklistSyncContext = appContext;
        AuthStore.observeIdentityChanges(blacklistIdentityObserver);
        refreshBlacklistForIdentity();
    }

    private static synchronized void refreshBlacklistForIdentity() {
        if (appContext == null || appContext != blacklistSyncContext) return;
        String identity = AuthStore.activeIdentity(appContext);
        long generation = AuthStore.identityGeneration();
        if (identity == null || generation < 0 || generation == automaticRefreshGeneration) return;
        automaticRefreshGeneration = generation;
        synchronizeOnlineTagsGeneration();
        if (onlineTagsRefreshInFlight == 0 && !hasCurrentOnlineTags()) {
            new LoadTags(appContext, identity, generation, onlineTagsRestoreGeneration, null).start();
        }
    }

    public static void observeOnlineTags(@NonNull Runnable observer) {
        onlineTagsObservers.addIfAbsent(observer);
    }

    public static void removeOnlineTagsObserver(@NonNull Runnable observer) {
        onlineTagsObservers.remove(observer);
    }

    public static void observeBlacklistSync(@NonNull Runnable observer) {
        blacklistSyncObservers.addIfAbsent(observer);
    }

    public static void removeBlacklistSyncObserver(@NonNull Runnable observer) {
        blacklistSyncObservers.remove(observer);
    }

    private static void notifyBlacklistSyncChanged() {
        main.post(() -> {
            for (Runnable observer : blacklistSyncObservers) observer.run();
        });
    }

    private static void notifyOnlineTagsChanged() {
        main.post(() -> {
            for (Runnable observer : onlineTagsObservers) observer.run();
        });
    }

    public static synchronized void initLogin(@NonNull Context context) {
        appContext = context.getApplicationContext();
        SharedPreferences preferences = context.getSharedPreferences("Settings", 0);
        if (preferences != accountTagPreferences) {
            if (accountTagPreferences != null)
                accountTagPreferences.unregisterOnSharedPreferenceChangeListener(accountTagListener);
            accountTagKey = context.getString(R.string.preference_key_use_account_tag);
            accountTagPreferences = preferences;
            preferences.registerOnSharedPreferenceChangeListener(accountTagListener);
        }
        updateAccountTagRevision();
        BASE_HTTP_URL = HttpUrl.get(Utility.getBaseUrl());
    }

    private static synchronized void onAccountTagPreferenceChanged(SharedPreferences preferences, @Nullable String key) {
        if (preferences == accountTagPreferences && (key == null || key.equals(accountTagKey))) {
            updateAccountTagRevision();
        }
    }

    private static void updateAccountTagRevision() {
        boolean enabled = isAccountTagEnabled();
        if (accountTag != enabled) {
            accountTag = enabled;
            onlineTagsRevision++;
            notifyOnlineTagsChanged();
        }
    }

    public static boolean useAccountTag() {
        return isAccountTagEnabled() && hasCurrentOnlineTags();
    }

    public static boolean wantsAccountTag() {
        return isAccountTagEnabled() && appContext != null
            && AuthStore.hasOnlineIdentity(appContext);
    }

    public static boolean isAccountTagEnabled() {
        SharedPreferences preferences = accountTagPreferences;
        return preferences != null && preferences.getBoolean(accountTagKey, false);
    }

    @Nullable
    public static synchronized OnlineTagScope currentOnlineTagScope() {
        return isAccountTagEnabled() && hasCurrentOnlineTags()
            ? new OnlineTagScope(onlineTagsIdentity, onlineTagsRevision) : null;
    }

    @Nullable
    public static synchronized OnlineTagScope currentOnlineTagScope(@Nullable String identity, long revision) {
        if (identity == null || revision < 0) return null;
        OnlineTagScope scope = currentOnlineTagScope();
        return scope != null && scope.revision == revision && scope.identity.equals(identity) ? scope : null;
    }

    public static final class OnlineTagScope {
        private final String identity;
        private final long revision;

        private OnlineTagScope(String identity, long revision) {
            this.identity = identity;
            this.revision = revision;
        }

        public ApiAuthInterceptor.ExpectedIdentity expectedIdentity() {
            return new ApiAuthInterceptor.ExpectedIdentity(identity, this::isCurrent);
        }

        public boolean belongsTo(@Nullable String account) {
            return identity.equals(account);
        }

        public String cacheScopeKey() {
            return ApiAuthInterceptor.fingerprint(identity) + ":" + revision;
        }

        public boolean isCurrent() {
            synchronized (Login.class) {
                return isAccountTagEnabled() && hasCurrentOnlineTags()
                    && revision == onlineTagsRevision && identity.equals(onlineTagsIdentity);
            }
        }
    }

    public static synchronized boolean hasCurrentOnlineTags() {
        synchronizeOnlineTagsGeneration();
        return onlineTagsAuthGeneration >= 0 && onlineTagsRestores == 0 && !hasPendingActiveMutation()
            && appContext != null && onlineTagsIdentity != null
            && onlineTagsIdentity.equals(AuthStore.activeIdentity(appContext));
    }

    @Nullable
    public static synchronized String currentOnlineTagsIdentity() {
        return hasCurrentOnlineTags() ? onlineTagsIdentity : null;
    }

    public static synchronized long beginOnlineTagsLoad(@NonNull Context context, @NonNull String identity) {
        synchronizeOnlineTagsGeneration();
        if (onlineTagsAuthGeneration < 0 || onlineTagsRestores != 0 || pendingOnlineTagOperations.containsKey(identity) || !identity.equals(AuthStore.activeIdentity(context))) return -1;
        onlineTagsRefreshInFlight = ++onlineTagsLoadSequence;
        onlineTagsRefreshFailed = false;
        notifyBlacklistSyncChanged();
        return onlineTagsRefreshInFlight;
    }

    public static synchronized void finishOnlineTagsLoad(long sequence, boolean successful) {
        synchronizeOnlineTagsGeneration();
        if (sequence < onlineTagsMinimumSequence || sequence != onlineTagsRefreshInFlight) return;
        onlineTagsRefreshInFlight = 0;
        onlineTagsRefreshFailed = !successful && onlineTagsInstalledSequence < sequence;
        notifyBlacklistSyncChanged();
    }

    public static synchronized long currentOnlineTagsRevision() {
        return hasCurrentOnlineTags() ? onlineTagsRevision : -1;
    }

    public static synchronized long onlineTagsInvalidationSequence() {
        synchronizeOnlineTagsGeneration();
        return onlineTagsMinimumSequence;
    }

    public static synchronized boolean isOnlineTagMutationPending() {
        synchronizeOnlineTagsGeneration();
        return onlineTagsRestores != 0 || hasPendingActiveMutation();
    }

    public static synchronized void beginOnlineTagsRestore() {
        onlineTagsRestores++;
        onlineTagsRestoreGeneration++;
        onlineTagsIdentity = null;
        resetOnlineTagsSync();
        onlineTagsRevision++;
        onlineTagsMinimumSequence = ++onlineTagsLoadSequence;
        notifyOnlineTagsChanged();
    }

    public static long onlineTagsRestoreGeneration() {
        return onlineTagsRestoreGeneration;
    }

    public static boolean isRestoringTagData() {
        return onlineTagsRestores != 0;
    }

    public static synchronized void endOnlineTagsRestore() {
        if (onlineTagsRestores <= 0) throw new IllegalStateException("Unbalanced online tag restore");
        onlineTagsRestores--;
        if (onlineTagsRestores == 0) TagRuleEdits.onRestoreFinished();
        notifyOnlineTagsChanged();
    }

    public static synchronized boolean replaceOnlineTags(@NonNull Context context, @NonNull String identity,
                                                          long revision, @NonNull List<Tag> tags) {
        synchronizeOnlineTagsGeneration();
        if (onlineTagsAuthGeneration < 0 || onlineTagsRestores != 0 || revision < onlineTagsMinimumSequence || revision <= onlineTagsInstalledSequence
            || pendingOnlineTagOperations.containsKey(identity)
            || !identity.equals(AuthStore.activeIdentity(context))) return false;
        Queries.TagTable.replaceOnlineTags(tags, identity);
        if (onlineTagsAuthGeneration != AuthStore.identityGeneration()
            || !identity.equals(AuthStore.activeIdentity(context))) {
            synchronizeOnlineTagsGeneration();
            return false;
        }
        onlineTagsIdentity = identity;
        onlineTagsInstalledSequence = revision;
        onlineTagsLastSync = System.currentTimeMillis();
        onlineTagsRevision++;
        notifyOnlineTagsChanged();
        return true;
    }

    public static synchronized long beginOnlineTagMutation(@NonNull Context context, @NonNull String identity) {
        synchronizeOnlineTagsGeneration();
        if (onlineTagsAuthGeneration < 0 || onlineTagsRestores != 0 || pendingOnlineTagOperations.containsKey(identity)
            || !identity.equals(AuthStore.activeIdentity(context))
            || !identity.equals(onlineTagsIdentity)) return -1;
        long operation = ++onlineTagOperationSequence;
        pendingOnlineTagOperations.put(identity, operation);
        onlineTagsMinimumSequence = ++onlineTagsLoadSequence;
        onlineTagsRefreshInFlight = 0;
        notifyOnlineTagsChanged();
        return operation;
    }

    private static boolean hasPendingActiveMutation() {
        return appContext != null && pendingOnlineTagOperations.containsKey(AuthStore.activeIdentity(appContext));
    }

    private static void synchronizeOnlineTagsGeneration() {
        long generation = AuthStore.identityGeneration();
        if (generation == onlineTagsAuthGeneration) return;
        onlineTagsAuthGeneration = generation;
        onlineTagsIdentity = null;
        resetOnlineTagsSync();
        onlineTagsRevision++;
        onlineTagsMinimumSequence = ++onlineTagsLoadSequence;
        notifyOnlineTagsChanged();
    }

    private static void resetOnlineTagsSync() {
        onlineTagsLastSync = 0;
        onlineTagsRefreshInFlight = 0;
        onlineTagsRefreshFailed = false;
    }

    public static synchronized boolean isOnlineTagMutationCurrent(@NonNull Context context,
                                                                  @NonNull String identity, long operation) {
        synchronizeOnlineTagsGeneration();
        return onlineTagsRestores == 0 && Objects.equals(operation, pendingOnlineTagOperations.get(identity))
            && identity.equals(onlineTagsIdentity)
            && identity.equals(AuthStore.activeIdentity(context));
    }

    public static synchronized boolean finishOnlineTagMutation(@NonNull Context context, @NonNull String identity,
                                                                long operation, @NonNull Tag tag, boolean add) {
        synchronizeOnlineTagsGeneration();
        if (!Objects.equals(operation, pendingOnlineTagOperations.get(identity))) return false;
        if (onlineTagsRestores != 0 || !identity.equals(AuthStore.activeIdentity(context)) || !identity.equals(onlineTagsIdentity)) {
            pendingOnlineTagOperations.remove(identity);
            notifyOnlineTagsChanged();
            return false;
        }
        Queries.TagTable.updateBlacklistedTag(tag, add, identity);
        if (onlineTagsAuthGeneration != AuthStore.identityGeneration()
            || !identity.equals(AuthStore.activeIdentity(context))) {
            synchronizeOnlineTagsGeneration();
            pendingOnlineTagOperations.remove(identity);
            return false;
        }
        pendingOnlineTagOperations.remove(identity);
        onlineTagsRevision++;
        notifyOnlineTagsChanged();
        return true;
    }

    public static synchronized boolean invalidateOnlineTags(@NonNull String identity, long operation) {
        synchronizeOnlineTagsGeneration();
        boolean pending = Objects.equals(operation, pendingOnlineTagOperations.get(identity));
        if (!pending) return false;
        boolean current = appContext != null && Objects.equals(identity, AuthStore.activeIdentity(appContext));
        pendingOnlineTagOperations.remove(identity);
        if (current) {
            onlineTagsIdentity = null;
            resetOnlineTagsSync();
            onlineTagsRevision++;
            onlineTagsMinimumSequence = ++onlineTagsLoadSequence;
            notifyOnlineTagsChanged();
        }
        return true;
    }

    public static boolean isLogged(@Nullable Context context) {
        Context authContext = context != null ? context.getApplicationContext() : appContext;
        if (authContext != null && AuthStore.activeIdentity(authContext) != null) {
            if (context != null && getUser() == null) {
                User.createUser(context, null);
                new LoadTags(context).start();
            }
            return true;
        }
        return false;
    }

    public static boolean isLogged() {
        return isLogged(null);
    }


    public static User getUser() {
        if (appContext == null || !Objects.equals(userIdentity, AuthStore.activeIdentity(appContext))) return null;
        return user;
    }

    public static synchronized void updateUser(User user) {
        synchronizeOnlineTagsGeneration();
        Login.user = user;
        userIdentity = user == null || appContext == null ? null : AuthStore.activeIdentity(appContext);
        if (user == null) {
            onlineTagsIdentity = null;
            resetOnlineTagsSync();
            onlineTagsRevision++;
            onlineTagsMinimumSequence = ++onlineTagsLoadSequence;
            notifyOnlineTagsChanged();
        }
    }

    public static synchronized boolean updateUserIfCurrent(@NonNull Context context, @NonNull String identity,
                                                            long generation, @NonNull User value) {
        if (generation < 0 || generation != AuthStore.identityGeneration() || !identity.equals(AuthStore.activeIdentity(context)))
            return false;
        user = value;
        userIdentity = identity;
        return true;
    }


    public static boolean isOnlineTags(Tag tag) {
        long revision = currentOnlineTagsRevision();
        return revision >= 0 && Queries.TagTable.isBlackListed(tag)
            && revision == currentOnlineTagsRevision();
    }

}
