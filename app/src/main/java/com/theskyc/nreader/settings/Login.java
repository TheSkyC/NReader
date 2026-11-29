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
    private static String onlineTagsIdentity;
    private static long onlineTagsRevision;
    private static long onlineTagsLoadSequence;
    private static long onlineTagsInstalledSequence;
    private static long onlineTagsMinimumSequence;
    private static String pendingOnlineTagIdentity;
    private static long pendingOnlineTagOperation;
    private static long onlineTagOperationSequence;
    private static long onlineTagsAuthGeneration = -1;
    private static volatile int onlineTagsRestores;
    private static volatile long onlineTagsRestoreGeneration;
    private static final java.util.concurrent.CopyOnWriteArrayList<Runnable> onlineTagsObservers =
        new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());

    public static void observeOnlineTags(@NonNull Runnable observer) {
        onlineTagsObservers.addIfAbsent(observer);
    }

    public static void removeOnlineTagsObserver(@NonNull Runnable observer) {
        onlineTagsObservers.remove(observer);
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
        return onlineTagsAuthGeneration >= 0 && onlineTagsRestores == 0 && pendingOnlineTagIdentity == null
            && appContext != null && onlineTagsIdentity != null
            && onlineTagsIdentity.equals(AuthStore.activeIdentity(appContext));
    }

    @Nullable
    public static synchronized String currentOnlineTagsIdentity() {
        return hasCurrentOnlineTags() ? onlineTagsIdentity : null;
    }

    public static synchronized long beginOnlineTagsLoad(@NonNull Context context, @NonNull String identity) {
        synchronizeOnlineTagsGeneration();
        releaseStaleMutation(context);
        if (onlineTagsAuthGeneration < 0 || onlineTagsRestores != 0 || pendingOnlineTagIdentity != null || !identity.equals(AuthStore.activeIdentity(context))) return -1;
        return ++onlineTagsLoadSequence;
    }

    public static synchronized long currentOnlineTagsRevision() {
        return hasCurrentOnlineTags() && pendingOnlineTagIdentity == null ? onlineTagsRevision : -1;
    }

    public static synchronized long onlineTagsInvalidationSequence() {
        synchronizeOnlineTagsGeneration();
        return onlineTagsMinimumSequence;
    }

    public static synchronized boolean isOnlineTagMutationPending() {
        synchronizeOnlineTagsGeneration();
        return onlineTagsRestores != 0 || pendingOnlineTagIdentity != null;
    }

    public static synchronized void beginOnlineTagsRestore() {
        onlineTagsRestores++;
        onlineTagsRestoreGeneration++;
        onlineTagsIdentity = null;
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
            || pendingOnlineTagIdentity != null
            || !identity.equals(AuthStore.activeIdentity(context))) return false;
        onlineTagsIdentity = null;
        Queries.TagTable.replaceOnlineTags(tags);
        if (onlineTagsAuthGeneration != AuthStore.identityGeneration()
            || !identity.equals(AuthStore.activeIdentity(context))) {
            synchronizeOnlineTagsGeneration();
            return false;
        }
        onlineTagsIdentity = identity;
        onlineTagsInstalledSequence = revision;
        onlineTagsRevision++;
        notifyOnlineTagsChanged();
        return true;
    }

    public static synchronized long beginOnlineTagMutation(@NonNull Context context, @NonNull String identity) {
        synchronizeOnlineTagsGeneration();
        releaseStaleMutation(context);
        if (onlineTagsAuthGeneration < 0 || onlineTagsRestores != 0 || pendingOnlineTagIdentity != null
            || !identity.equals(AuthStore.activeIdentity(context))
            || !identity.equals(onlineTagsIdentity)) return -1;
        pendingOnlineTagIdentity = identity;
        pendingOnlineTagOperation = ++onlineTagOperationSequence;
        onlineTagsMinimumSequence = ++onlineTagsLoadSequence;
        notifyOnlineTagsChanged();
        return pendingOnlineTagOperation;
    }

    private static void releaseStaleMutation(@NonNull Context context) {
        if (pendingOnlineTagIdentity != null
            && !pendingOnlineTagIdentity.equals(AuthStore.activeIdentity(context))) pendingOnlineTagIdentity = null;
    }

    private static void synchronizeOnlineTagsGeneration() {
        long generation = AuthStore.identityGeneration();
        if (generation == onlineTagsAuthGeneration) return;
        onlineTagsAuthGeneration = generation;
        onlineTagsIdentity = null;
        pendingOnlineTagIdentity = null;
        onlineTagsRevision++;
        onlineTagsMinimumSequence = ++onlineTagsLoadSequence;
        notifyOnlineTagsChanged();
    }

    public static synchronized boolean isOnlineTagMutationCurrent(@NonNull Context context,
                                                                  @NonNull String identity, long operation) {
        synchronizeOnlineTagsGeneration();
        return onlineTagsRestores == 0 && operation == pendingOnlineTagOperation && identity.equals(pendingOnlineTagIdentity)
            && identity.equals(onlineTagsIdentity)
            && identity.equals(AuthStore.activeIdentity(context));
    }

    public static synchronized boolean finishOnlineTagMutation(@NonNull Context context, @NonNull String identity,
                                                                long operation, @NonNull Tag tag, boolean add) {
        synchronizeOnlineTagsGeneration();
        if (operation != pendingOnlineTagOperation || !identity.equals(pendingOnlineTagIdentity)) return false;
        if (onlineTagsRestores != 0 || !identity.equals(AuthStore.activeIdentity(context)) || !identity.equals(onlineTagsIdentity)) {
            pendingOnlineTagIdentity = null;
            notifyOnlineTagsChanged();
            return false;
        }
        Queries.TagTable.updateBlacklistedTag(tag, add);
        if (onlineTagsAuthGeneration != AuthStore.identityGeneration()
            || !identity.equals(AuthStore.activeIdentity(context))) {
            synchronizeOnlineTagsGeneration();
            return false;
        }
        pendingOnlineTagIdentity = null;
        onlineTagsRevision++;
        notifyOnlineTagsChanged();
        return true;
    }

    public static synchronized boolean invalidateOnlineTags(@NonNull String identity, long operation) {
        synchronizeOnlineTagsGeneration();
        boolean pending = operation == pendingOnlineTagOperation && Objects.equals(identity, pendingOnlineTagIdentity);
        if (!pending) return false;
        boolean current = Objects.equals(identity, onlineTagsIdentity);
        pendingOnlineTagIdentity = null;
        if (current) onlineTagsIdentity = null;
        onlineTagsRevision++;
        onlineTagsMinimumSequence = ++onlineTagsLoadSequence;
        notifyOnlineTagsChanged();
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
            pendingOnlineTagIdentity = null;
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
