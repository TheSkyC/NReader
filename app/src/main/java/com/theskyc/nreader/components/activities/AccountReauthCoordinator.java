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
import com.theskyc.nreader.settings.AccountVault.Recovery;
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
    private static final long DEFAULT_RATE_LIMIT_DELAY = 30000;
    private static final String START_NOTICE_KEY = "account-auto-sign-in-started";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Runnable identityObserver = AccountReauthCoordinator::evaluate;
    private static final Runnable rateLimitObserver = AccountReauthCoordinator::notifyHost;
    private static volatile WeakReference<GeneralActivity> host = new WeakReference<>(null);
    @Nullable private static SharedPreferences observedPreferences;
    @Nullable private static Attempt active;
    @Nullable private static Target unsavedTarget;
    @Nullable private static Recovery unsavedOutcome;
    @Nullable private static TurnstileDialog.Verification verification;
    private static long verificationGeneration;
    private static final SharedPreferences.OnSharedPreferenceChangeListener preferenceObserver = (preferences, key) -> {
        GeneralActivity activity = host.get();
        Context context = activity != null ? activity : active == null ? null : active.context;
        if (context != null && context.getString(R.string.preference_key_auto_reauthenticate).equals(key))
            evaluate();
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
            return matchesAccount(accountId) && repository.identityGeneration() == generation;
        }

        boolean matchesAccount(String id) {
            return accountId.equals(id) && AccountRuntime.repository() == repository
                && repository.accountRevision(accountId) == revision;
        }
    }

    private static final class Attempt {
        final Context context;
        final Target target;
        final AccountVault.Account account;
        @Nullable final Recovery previousOutcome;
        final boolean automatic;
        final long authAttempt = AuthSessionStore.beginAttempt();
        final NhentaiLoginApi.CancelHandle request = new NhentaiLoginApi.CancelHandle();
        final long started = SystemClock.elapsedRealtime();
        volatile boolean cancelled;
        volatile boolean committing;
        boolean savingOutcome;
        boolean signingIn;
        boolean showWhenReady;
        boolean interactionRequired;
        boolean startNoticeShown;
        String siteKey;

        Attempt(Context context, Target target, AccountVault.Account account,
                @Nullable Recovery previousOutcome, boolean automatic) {
            this.context = context;
            this.target = target;
            this.account = account;
            this.previousOutcome = previousOutcome;
            this.automatic = automatic;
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
        FeedbackCenter.cancel(activity, START_NOTICE_KEY);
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
        if (active != null && !active.savingOutcome
            && (!isEnabled(active.context) || (!active.committing && !active.target.matches()))) {
            end(active);
        }
        if (activity != null && active == null && isEnabled(activity)) start(activity, false, false);
        ensureVerification();
        scheduleRateLimitUpdate();
        notifyHost();
    }

    public static void onAccountNeeded(@NonNull GeneralActivity activity) {
        if (foreground() == activity && active == null && isEnabled(activity)
            && start(activity, false, true)) notifyHost();
    }

    private static boolean start(GeneralActivity activity, boolean open, boolean accountNeeded) {
        AccountRepository repository = AccountRuntime.repository();
        if (repository == null) return false;
        long generation = repository.identityGeneration();
        AccountVault.Account account = AccountRuntime.activeAccount();
        long now = System.currentTimeMillis();
        if (generation < 0 || account == null || !canAutoReauthenticate(account, now)) return false;
        Recovery outcome = recoveryFor(account);
        if (!open && outcome != null && !outcome.allowsAutomaticRetry(now, accountNeeded)) return false;
        Target target = new Target(repository, account.id, generation, repository.accountRevision(account.id));
        if (!target.matches()) return false;
        Attempt attempt = new Attempt(activity.getApplicationContext(), target, account, outcome, !open);
        attempt.showWhenReady = open;
        active = attempt;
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
                postFailure(attempt, error, Recovery.Result.VERIFICATION);
            }
        });
        return true;
    }

    private static void ensureVerification() {
        Attempt attempt = active;
        GeneralActivity activity = foreground();
        if (activity == null || attempt == null || attempt.siteKey == null || attempt.signingIn || attempt.savingOutcome
            || (attempt.interactionRequired && !attempt.showWhenReady)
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
                        finishFailed(attempt, new Recovery(Recovery.Result.PAUSED, 0));
                }

                @Override public void onFailure() {
                    main.post(() -> {
                        if (presentation == verificationGeneration)
                            finishFailed(attempt, new Recovery(Recovery.Result.VERIFICATION, 0));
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
            postFailure(attempt, error, Recovery.Result.VERIFICATION);
        }
    }

    private static void submit(Attempt attempt, String token, String userAgent, String cookies) {
        if (active != attempt || attempt.signingIn || attempt.savingOutcome || foreground() == null
            || !attempt.target.matches()) return;
        attempt.signingIn = true;
        attempt.interactionRequired = false;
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
            postFailure(attempt, error, Recovery.Result.SIGN_IN_FAILED);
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
    private static void postFailure(Attempt attempt, Exception error, Recovery.Result fallback) {
        if (attempt.cancelled) return;
        LogUtility.w("Account recovery failed: " + error.getClass().getSimpleName());
        Recovery outcome;
        long now = System.currentTimeMillis();
        if (error instanceof ApiRateLimitException) {
            long delay = ((ApiRateLimitException) error).getRetryAfterMillis();
            if (delay <= 0) delay = DEFAULT_RATE_LIMIT_DELAY;
            outcome = new Recovery(Recovery.Result.RATE_LIMITED, now + Math.min(delay, Long.MAX_VALUE - now));
        } else if (error instanceof AuthSessionStore.AccountMismatchException) {
            outcome = new Recovery(Recovery.Result.IDENTITY, 0);
        } else if (error instanceof NhentaiLoginApi.ProtectionException) {
            outcome = new Recovery(Recovery.Result.PROTECTION, 0);
        } else if (NhentaiLoginApi.isTemporaryFailure(error)) {
            outcome = Recovery.temporaryFailure(attempt.previousOutcome, attempt.automatic, now);
        } else {
            outcome = new Recovery(fallback, 0);
        }
        main.post(() -> finishFailed(attempt, outcome));
    }

    private static void finishFailed(Attempt attempt, Recovery outcome) {
        if (active != attempt || attempt.savingOutcome) return;
        if (!attempt.target.matches()) {
            end(attempt);
            evaluate();
            return;
        }
        attempt.savingOutcome = true;
        attempt.cancelled = true;
        attempt.request.cancel();
        detachVerification();
        Target target = attempt.target;
        worker.execute(() -> {
            boolean writeFailed = false;
            try {
                target.repository.recordRecovery(target.accountId, target.revision, outcome);
            } catch (IOException error) {
                LogUtility.w("Unable to save the account recovery outcome", error);
                writeFailed = true;
            }
            boolean keepInMemory = writeFailed;
            main.post(() -> {
                if (keepInMemory) {
                    unsavedTarget = target;
                    unsavedOutcome = outcome;
                } else if (unsavedTarget != null && unsavedTarget.matchesAccount(target.accountId)) {
                    unsavedTarget = null;
                    unsavedOutcome = null;
                }
                if (active != attempt) return;
                end(attempt);
                evaluate();
            });
        });
    }

    private static void end(Attempt attempt) {
        GeneralActivity activity = foreground();
        if (attempt.startNoticeShown && activity != null) FeedbackCenter.cancel(activity, START_NOTICE_KEY);
        active = null;
        attempt.cancelled = true;
        attempt.request.cancel();
        worker.execute(() -> AuthSessionStore.cancelAttempt(attempt.authAttempt));
        detachVerification();
        stopObservingWhenIdle();
    }

    public static void cancelForManualSignIn() {
        if (active != null) {
            finishFailed(active, new Recovery(Recovery.Result.PAUSED, 0));
        }
    }

    private static void detachVerification() {
        verificationGeneration++;
        if (verification != null) verification.close();
        verification = null;
        if (active != null) active.showWhenReady = false;
    }

    @Nullable private static Recovery recoveryFor(@Nullable AccountVault.Account account) {
        if (account == null || !canAutoReauthenticate(account, System.currentTimeMillis())) return null;
        return unsavedTarget != null && unsavedTarget.matchesAccount(account.id) ? unsavedOutcome : account.recovery;
    }

    @Nullable private static Recovery selectedRecovery(@Nullable String accountId) {
        AccountVault.Account account = AccountRuntime.activeAccount();
        return account != null && account.id.equals(accountId) ? recoveryFor(account) : null;
    }

    private static void scheduleRateLimitUpdate() {
        main.removeCallbacks(rateLimitObserver);
        if (foreground() == null) return;
        Recovery recovery = recoveryFor(AccountRuntime.activeAccount());
        long now = System.currentTimeMillis();
        if (recovery != null && recovery.isRateLimited(now))
            main.postDelayed(rateLimitObserver, recovery.retryAt - now);
    }

    @Nullable private static GeneralActivity foreground() {
        GeneralActivity activity = host.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed()
            && activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED) ? activity : null;
    }

    private static void notifyHost() {
        GeneralActivity activity = foreground();
        if (activity == null) return;
        Attempt attempt = active;
        if (attempt != null && attempt.automatic && attempt.target.matches() && activity.supportsFeedback()) {
            if (isVerificationShowing()) {
                if (attempt.startNoticeShown) FeedbackCenter.cancel(activity, START_NOTICE_KEY);
            } else if (!attempt.startNoticeShown && !attempt.savingOutcome
                && SystemClock.elapsedRealtime() - attempt.started >= PROGRESS_DELAY) {
                attempt.startNoticeShown = true;
                FeedbackCenter.show(activity, new FeedbackMessage(activity.getString(R.string.account_auto_sign_in_started),
                    FeedbackMessage.Category.NEUTRAL, FeedbackMessage.Priority.ROUTINE, START_NOTICE_KEY,
                    3000, false, null, null, true));
            }
        }
        activity.onAccountRecoveryChanged();
    }

    public static boolean open(@NonNull GeneralActivity activity) {
        if (foreground() != activity || !isEnabled(activity)) return false;
        if (active == null) {
            Recovery outcome = recoveryFor(AccountRuntime.activeAccount());
            if (outcome != null) {
                if (outcome.result == Recovery.Result.IDENTITY) return false;
                if (outcome.isRateLimited(System.currentTimeMillis())) return true;
            }
            if (!start(activity, true, false)) return false;
        } else {
            if (!active.target.matches()) return false;
            if (active.savingOutcome) return true;
            active.showWhenReady = true;
            if (verification != null) verification.show();
            else ensureVerification();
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
        return isRunning(accountId) && !active.signingIn && !active.savingOutcome
            && (verification != null || active.interactionRequired);
    }

    public static boolean isRetryDelayed(@Nullable String accountId) {
        Recovery outcome = selectedRecovery(accountId);
        return outcome != null && outcome.isRateLimited(System.currentTimeMillis());
    }

    public static int status(@Nullable String accountId) {
        if (isRunning(accountId)) {
            return active.signingIn ? R.string.account_signing_in
                : active.interactionRequired ? R.string.account_verify_title : R.string.account_restoring_sign_in;
        }
        Recovery outcome = selectedRecovery(accountId);
        if (outcome == null) return R.string.account_session_expired;
        switch (outcome.result) {
            case TEMPORARY:
            case VERIFICATION: return R.string.account_verification_error;
            case SIGN_IN_FAILED: return R.string.account_login_error;
            case PROTECTION: return R.string.account_protection_error;
            case IDENTITY: return R.string.account_identity_unconfirmed;
            case RATE_LIMITED:
                if (outcome.isRateLimited(System.currentTimeMillis())) return R.string.api_rate_limited;
                break;
            case PAUSED: break;
        }
        return R.string.account_session_expired;
    }

    @NonNull public static String statusText(@NonNull Context context, @Nullable String accountId) {
        int status = status(accountId);
        Recovery outcome = selectedRecovery(accountId);
        if (status == R.string.api_rate_limited && outcome != null) {
            long remaining = outcome.retryAt - System.currentTimeMillis();
            if (remaining > 0 && remaining <= 7L * 24 * 60 * 60 * 1000) {
                return context.getString(R.string.api_rate_limited_until,
                    LocalizedDateTime.formatDeadline(context, outcome.retryAt));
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
