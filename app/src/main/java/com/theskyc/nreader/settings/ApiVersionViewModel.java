// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Call;

/** Retains a single manual check across configuration changes. */
public final class ApiVersionViewModel extends AndroidViewModel {
    public enum Status { LOADING, NOT_CHECKED, CHECKING, SAME, DIFFERENT, FAILED, INVALID, BASELINE_UNAVAILABLE }
    public enum FailureReason { NONE, NETWORK, TIMEOUT, HTTP }

    public static final class State {
        public final Status status;
        public final String baseline;
        public final int policyVersion;
        public final String lastVersion;
        public final long lastCheckedAt;
        public final FailureReason failureReason;
        public final int httpStatusCode;

        State(Status status, String baseline, int policyVersion, String lastVersion, long lastCheckedAt,
              FailureReason failureReason, int httpStatusCode) {
            this.status = status;
            this.baseline = baseline;
            this.policyVersion = policyVersion;
            this.lastVersion = lastVersion;
            this.lastCheckedAt = lastCheckedAt;
            this.failureReason = failureReason;
            this.httpStatusCode = httpStatusCode;
        }
    }

    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ApiVersionCheck check;
    private final SharedPreferences history;
    private State current = new State(Status.LOADING, null, 0, null, 0, FailureReason.NONE, 0);
    private Call activeCall;
    private State stateBeforeCheck;
    private boolean cleared;

    public ApiVersionViewModel(@NonNull Application application) {
        this(application, new ApiVersionCheck(application));
    }

    ApiVersionViewModel(@NonNull Application application, ApiVersionCheck check) {
        super(application);
        this.check = check;
        history = application.getSharedPreferences("api_version_check", 0);
        String baseline = null;
        int policy = 0;
        try {
            baseline = ApiVersionCheck.bundledVersion(application);
            policy = ApiVersionCheck.bundledPolicyVersion(application);
        } catch (IOException ignored) {
            // The bundled policy is unavailable or invalid; do not claim a baseline.
        }
        String previous = history.getString("version", null);
        long time = history.getLong("checked_at", 0);
        if (previous == null || !previous.matches("[0-9A-Za-z.+_-]{1,80}") || time <= 0) {
            previous = null;
            time = 0;
        }
        Status status = baseline == null ? Status.BASELINE_UNAVAILABLE
            : previous == null ? Status.NOT_CHECKED
            : baseline.equals(previous) ? Status.SAME : Status.DIFFERENT;
        current = new State(status, baseline, policy, previous, time, FailureReason.NONE, 0);
        state.setValue(current);
    }

    public LiveData<State> state() { return state; }

    public void checkNow() {
        if (cleared || activeCall != null || current.status == Status.LOADING
            || current.status == Status.BASELINE_UNAVAILABLE) return;
        Call call = check.newCall();
        activeCall = call;
        stateBeforeCheck = current;
        publish(new State(Status.CHECKING, current.baseline, current.policyVersion,
            current.lastVersion, current.lastCheckedAt, FailureReason.NONE, 0));
        executor.execute(() -> {
            String version = null;
            Status failure = Status.FAILED;
            FailureReason reason = FailureReason.NETWORK;
            int httpStatusCode = 0;
            try {
                version = check.execute(call);
            } catch (ApiVersionCheck.InvalidDocumentException invalid) {
                failure = Status.INVALID;
            } catch (ApiVersionCheck.HttpStatusException http) {
                httpStatusCode = http.statusCode;
                reason = FailureReason.HTTP;
            } catch (SocketTimeoutException timeout) {
                reason = FailureReason.TIMEOUT;
            } catch (IOException failureException) {
                reason = FailureReason.NETWORK;
            }
            String result = version;
            Status error = failure;
            FailureReason failureReason = reason;
            int responseCode = httpStatusCode;
            main.post(() -> finish(call, result, error, failureReason, responseCode));
        });
    }

    /** Cancels the current manual check without discarding the last successful result. */
    public void cancelNow() {
        if (cleared || activeCall == null) return;
        Call call = activeCall;
        activeCall = null;
        call.cancel();
        State previous = stateBeforeCheck;
        stateBeforeCheck = null;
        if (previous != null) publish(previous);
    }

    private void finish(Call call, String version, Status error, FailureReason reason, int httpStatusCode) {
        if (cleared || activeCall != call || call.isCanceled()) return;
        activeCall = null;
        stateBeforeCheck = null;
        if (version == null) {
            publish(new State(error, current.baseline, current.policyVersion, current.lastVersion,
                current.lastCheckedAt, reason, httpStatusCode));
            return;
        }
        long now = System.currentTimeMillis();
        history.edit().putString("version", version).putLong("checked_at", now).apply();
        Status result = current.baseline.equals(version) ? Status.SAME : Status.DIFFERENT;
        publish(new State(result, current.baseline, current.policyVersion, version, now, FailureReason.NONE, 0));
    }

    private void publish(State value) {
        current = value;
        state.setValue(value);
    }

    @Override protected void onCleared() {
        cleared = true;
        if (activeCall != null) activeCall.cancel();
        executor.shutdownNow();
    }
}
