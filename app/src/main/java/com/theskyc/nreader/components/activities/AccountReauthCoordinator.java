package com.theskyc.nreader.components.activities;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewGroup;

import androidx.annotation.AnyThread;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.lifecycle.Lifecycle;

import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.TurnstileDialog;
import com.theskyc.nreader.loginapi.NhentaiLoginApi;
import com.theskyc.nreader.loginapi.PowSolver;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.utility.LocalizedDateTime;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns the selected account's recovery across foreground screens. */
@MainThread
public final class AccountReauthCoordinator {
    private static final long PROGRESS_DELAY = 2000;
    private static final long FAILURE_COOLDOWN = 30000;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Runnable identityObserver = AccountReauthCoordinator::evaluate;
    private static volatile WeakReference<GeneralActivity> host = new WeakReference<>(null);
    @Nullable private static SharedPreferences observedPreferences;
    @Nullable private static Attempt active;
    @Nullable private static RetryGate retryGate;
    @Nullable private static TurnstileDialog.Verification verification;
    private static long verificationGeneration;
    private static final SharedPreferences.OnSharedPreferenceChangeListener preferenceObserver = (preferences, key) -> {
        GeneralActivity activity = host.get();
        if (activity != null && activity.getString(R.string.preference_key_auto_reauthenticate).equals(key)) {
            evaluate();
        } else if (active != null && !isEnabled(active.context)) {
            cancelForManualSignIn();
        }
    };

    private AccountReauthCoordinator() { }

    private static final class Target {
        final AccountRepository repository;
        final String accountId;
        final long generation;
        final long revision;

        Target(AccountRepository repository, String accountId, long generation, long revision) {
            this.repository = repository;
            this.accountId = accountId;
            this.generation = generation;
            this.revision = revision;
        }

        boolean matches() {
            return AccountRuntime.repository() == repository && repository.identityGeneration() == generation
                && repository.accountRevision(accountId) == revision;
        }
    }

    private static final class RetryGate {
        final Target target;
        final int message;
        final long retryAt;
        final boolean rateLimited;

        RetryGate(Target target, int message, long retryAt, boolean rateLimited) {
            this.target = target;
            this.message = message;
            this.retryAt = retryAt;
            this.rateLimited = rateLimited;
        }
    }

    private static final class Attempt {
        final Context context;
        final Target target;
        final AccountVault.Account account;
        final long authAttempt = AuthSessionStore.beginAttempt();
        final NhentaiLoginApi.CancelHandle request = new NhentaiLoginApi.CancelHandle();
        final long started = SystemClock.elapsedRealtime();
        volatile boolean cancelled;
        volatile boolean committing;
        boolean signingIn;
        boolean showWhenReady;
        boolean interactionRequired;
        String siteKey;

        Attempt(Context context, Target target, AccountVault.Account account) {
            this.context = context;
            this.target = target;
            this.account = account;
        }
    }

    public static void attach(@NonNull GeneralActivity activity) {
        if (host.get() != activity) detachVerification();
        host = new WeakReference<>(activity);
        if (observedPreferences == null) {
            observedPreferences = activity.getApplicationContext().getSharedPreferences("Settings", Context.MODE_PRIVATE);
            observedPreferences.registerOnSharedPreferenceChangeListener(preferenceObserver);
            AuthStore.observeIdentityChanges(identityObserver);
        }
        evaluate();
    }

    public static void detach(@NonNull GeneralActivity activity) {
        if (host.get() != activity) return;
        host = new WeakReference<>(null);
        detachVerification();
        stopObservingWhenIdle();
    }

    private static void stopObservingWhenIdle() {
        if (active != null || host.get() != null || observedPreferences == null) return;
        observedPreferences.unregisterOnSharedPreferenceChangeListener(preferenceObserver);
        observedPreferences = null;
        AuthStore.removeIdentityObserver(identityObserver);
    }

    private static void evaluate() {
        GeneralActivity activity = foreground();
        if (active != null && (!isEnabled(active.context) || (!active.committing && !active.target.matches()))) {
            end(active);
        }
        if (retryGate != null && !retryGate.target.matches()) retryGate = null;
        if (activity != null && active == null && isEnabled(activity)
            && (retryGate == null || SystemClock.elapsedRealtime() >= retryGate.retryAt)) {
            start(activity, false);
        }
        ensureVerification();
        notifyHost();
    }

    private static boolean start(GeneralActivity activity, boolean open) {
        AccountRepository repository = AccountRuntime.repository();
        if (repository == null) return false;
        long generation = repository.identityGeneration();
        AccountVault.Account account = AccountRuntime.activeAccount();
        if (generation < 0 || account == null || !canAutoReauthenticate(account, System.currentTimeMillis())) return false;
        Target target = new Target(repository, account.id, generation, repository.accountRevision(account.id));
        if (!target.matches()) return false;
        Attempt attempt = new Attempt(activity.getApplicationContext(), target, account);
        attempt.showWhenReady = open;
        active = attempt;
        retryGate = null;
        main.postDelayed(() -> {
            if (active == attempt) notifyHost();
        }, PROGRESS_DELAY);
        worker.execute(() -> {
            try {
                String key = NhentaiLoginApi.captchaSiteKey(attempt.context, attempt.request);
                main.post(() -> {
                    if (active != attempt) return;
                    if (!attempt.target.matches() || !isEnabled(attempt.context)) {
                        evaluate();
                        return;
                    }
                    attempt.siteKey = key;
                    ensureVerification();
                    notifyHost();
                });
            } catch (IOException | RuntimeException error) {
                postFailure(attempt, error, R.string.account_verification_error);
            }
        });
        return true;
    }

    private static void ensureVerification() {
        Attempt attempt = active;
        GeneralActivity activity = foreground();
        if (activity == null || attempt == null || attempt.siteKey == null || attempt.signingIn
            || verification != null) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        long presentation = ++verificationGeneration;
        try {
            verification = TurnstileDialog.prepare(activity, attempt.siteKey, content, new TurnstileDialog.Callback() {
                @Override public void onToken(@NonNull String token, @NonNull String userAgent,
                                              @NonNull String protectionCookies) {
                    if (presentation == verificationGeneration) submit(attempt, token, userAgent, protectionCookies);
                }

                @Override public void onCancelled() {
                    if (presentation == verificationGeneration)
                        finishFailed(attempt, R.string.account_session_expired, Long.MAX_VALUE, false);
                }

                @Override public void onFailure() {
                    main.post(() -> {
                        if (presentation == verificationGeneration) finishFailed(attempt, R.string.account_verification_error,
                            FAILURE_COOLDOWN, false);
                    });
                }

                @Override public void onInteractionRequired() {
                    if (active != attempt || presentation != verificationGeneration) return;
                    attempt.interactionRequired = true;
                    if (attempt.showWhenReady && verification != null) verification.show();
                    notifyHost();
                }
            });
            if (attempt.showWhenReady) verification.show();
        } catch (RuntimeException error) {
            postFailure(attempt, error, R.string.account_verification_error);
        }
    }

    private static void submit(Attempt attempt, String token, String userAgent, String cookies) {
        if (active != attempt || attempt.signingIn || foreground() == null || !attempt.target.matches()) return;
        attempt.signingIn = true;
        detachVerification();
        notifyHost();
        worker.execute(() -> authenticate(attempt, token, userAgent, cookies));
    }

    @WorkerThread
    private static void authenticate(Attempt attempt, String token, String userAgent, String cookies) {
        try {
            String login = attempt.account.loginName == null ? attempt.account.username : attempt.account.loginName;
            String password = attempt.account.password;
            NhentaiLoginApi.Challenge challenge = NhentaiLoginApi.challenge(attempt.context, attempt.request);
            String nonce = PowSolver.solve(challenge.value, challenge.difficulty, 60000, () -> attempt.cancelled);
            NhentaiLoginApi.LoginResult result = NhentaiLoginApi.authenticate(attempt.context, login, password,
                token, challenge, nonce, attempt.request, userAgent, cookies);
            if (attempt.cancelled || !isEnabled(attempt.context) || !attempt.target.matches()) {
                main.post(() -> {
                    if (active == attempt) evaluate();
                });
                return;
            }
            attempt.committing = true;
            String saved = AuthSessionStore.completeAccountRecovery(result.cookies, attempt.authAttempt,
                attempt.target.generation, login, result.username == null ? login : result.username,
                result.avatarUrl, password, result.userId, attempt.target.accountId, generation -> {
                    WeakReference<GeneralActivity> completedHost = host;
                    main.post(() -> finishSuccess(attempt, generation, completedHost));
                });
            if (saved == null) throw new IOException("Recovery session was not saved");
        } catch (IOException | RuntimeException error) {
            postFailure(attempt, error, R.string.account_login_error);
        }
    }

    private static void finishSuccess(Attempt attempt, long committedGeneration, WeakReference<GeneralActivity> completedHost) {
        if (active != attempt) return;
        end(attempt);
        GeneralActivity activity = foreground();
        if (activity != null && host == completedHost && activity.supportsFeedback()
            && AccountRuntime.repository() == attempt.target.repository
            && attempt.target.repository.identityGeneration() == committedGeneration
            && attempt.target.accountId.equals(AuthSessionStore.identity(activity))) {
            FeedbackCenter.show(activity, new FeedbackMessage(activity.getString(R.string.account_auto_signed_in),
                FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.ROUTINE,
                "account-auto-signed-in", 3000, false, null, null));
        }
        notifyHost();
    }

    @AnyThread
    private static void postFailure(Attempt attempt, Exception error, int fallback) {
        if (attempt.cancelled) return;
        LogUtility.w("Account recovery failed: " + error.getClass().getSimpleName());
        boolean rateLimited = error instanceof ApiRateLimitException;
        long delay = rateLimited ? ((ApiRateLimitException) error).getRetryAfterMillis()
            : error instanceof AuthSessionStore.AccountMismatchException ? Long.MAX_VALUE : FAILURE_COOLDOWN;
        int message = rateLimited ? R.string.api_rate_limited
            : error instanceof AuthSessionStore.AccountMismatchException ? R.string.account_identity_unconfirmed
            : error instanceof NhentaiLoginApi.ProtectionException ? R.string.account_protection_error : fallback;
        main.post(() -> finishFailed(attempt, message, delay > 0 ? delay : FAILURE_COOLDOWN, rateLimited));
    }

    private static void finishFailed(Attempt attempt, int message, long delay, boolean rateLimited) {
        if (active != attempt) return;
        long now = SystemClock.elapsedRealtime();
        long retryAt = now + Math.min(delay, Long.MAX_VALUE - now);
        if (attempt.target.matches()) {
            RetryGate gate = new RetryGate(attempt.target, message, retryAt, rateLimited);
            retryGate = gate;
            if (rateLimited) {
                main.postDelayed(() -> {
                    if (retryGate == gate) notifyHost();
                }, retryAt - now);
            }
        }
        end(attempt);
        notifyHost();
    }

    private static void end(Attempt attempt) {
        active = null;
        attempt.cancelled = true;
        attempt.request.cancel();
        worker.execute(() -> AuthSessionStore.cancelAttempt(attempt.authAttempt));
        detachVerification();
        stopObservingWhenIdle();
    }

    public static void cancelForManualSignIn() {
        if (active != null) {
            finishFailed(active, R.string.account_session_expired, Long.MAX_VALUE, false);
        }
    }

    private static void detachVerification() {
        verificationGeneration++;
        if (verification != null) verification.close();
        verification = null;
        if (active != null) {
            active.interactionRequired = false;
            active.showWhenReady = false;
        }
    }

    @Nullable private static GeneralActivity foreground() {
        GeneralActivity activity = host.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed()
            && activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED) ? activity : null;
    }

    private static void notifyHost() {
        GeneralActivity activity = foreground();
        if (activity != null) activity.onAccountRecoveryChanged();
    }

    public static boolean open(@NonNull GeneralActivity activity) {
        if (foreground() != activity || !isEnabled(activity)) return false;
        if (active == null) {
            if (retryGate != null && retryGate.target.matches()) {
                if (retryGate.message == R.string.account_identity_unconfirmed) return false;
                if (retryGate.rateLimited && SystemClock.elapsedRealtime() < retryGate.retryAt) return true;
            }
            if (!start(activity, true)) return false;
        } else {
            if (!active.target.matches()) return false;
            active.showWhenReady = true;
            if (verification != null) verification.show();
        }
        notifyHost();
        return true;
    }

    public static void openOrSignIn(@NonNull GeneralActivity activity, @NonNull String accountId) {
        if (activity.isFinishing() || activity.isDestroyed()
            || !accountId.equals(AuthSessionStore.storedIdentity(activity))
            || AuthSessionStore.identity(activity) != null) return;
        if (!open(activity)) {
            activity.startActivity(new Intent(activity, AccountLoginActivity.class)
                .putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, accountId));
        }
    }

    public static boolean isRunning(@Nullable String accountId) {
        return active != null && active.target.accountId.equals(accountId) && active.target.matches();
    }

    public static boolean showEntry(@Nullable String accountId) {
        return isRunning(accountId) && (active.interactionRequired
            || SystemClock.elapsedRealtime() - active.started >= PROGRESS_DELAY);
    }

    public static boolean isVerificationShowing() {
        return verification != null && verification.isShowing();
    }

    public static boolean canOpenVerification(@Nullable String accountId) {
        return verification != null && isRunning(accountId) && !active.signingIn;
    }

    public static boolean isRetryDelayed(@Nullable String accountId) {
        return status(accountId) == R.string.api_rate_limited && retryGate.rateLimited
            && SystemClock.elapsedRealtime() < retryGate.retryAt;
    }

    public static int status(@Nullable String accountId) {
        if (isRunning(accountId)) {
            return active.signingIn ? R.string.account_signing_in
                : active.interactionRequired ? R.string.account_verify_title : R.string.account_restoring_sign_in;
        }
        return retryGate != null && retryGate.target.accountId.equals(accountId) && retryGate.target.matches()
            ? retryGate.message : R.string.account_session_expired;
    }

    @NonNull public static String statusText(@NonNull Context context, @Nullable String accountId) {
        int status = status(accountId);
        if (status == R.string.api_rate_limited && retryGate.rateLimited) {
            long remaining = retryGate.retryAt - SystemClock.elapsedRealtime();
            if (remaining > 0 && remaining <= 7L * 24 * 60 * 60 * 1000) {
                return context.getString(R.string.api_rate_limited_until,
                    LocalizedDateTime.formatDeadline(context, System.currentTimeMillis() + remaining));
            }
            if (remaining <= 0) return context.getString(R.string.account_session_expired);
        }
        return context.getString(status);
    }

    @AnyThread
    public static boolean isEnabled(@NonNull Context context) {
        return context.getSharedPreferences("Settings", Context.MODE_PRIVATE)
            .getBoolean(context.getString(R.string.preference_key_auto_reauthenticate),
                context.getResources().getBoolean(R.bool.auto_reauthenticate_default));
    }

    public static boolean canAutoReauthenticate(@NonNull AccountVault.Account account, long now) {
        return account.type == AccountVault.Type.PASSWORD && account.password != null
            && !account.password.isEmpty() && (account.rejected || account.refreshToken == null
            || account.refreshExpiry <= now);
    }
}
