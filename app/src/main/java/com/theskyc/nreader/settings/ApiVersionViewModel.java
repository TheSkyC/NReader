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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Call;

/** Retains a single manual check across configuration changes. */
public final class ApiVersionViewModel extends AndroidViewModel {
    public enum Status { LOADING, NOT_CHECKED, CHECKING, SAME, DIFFERENT, FAILED, INVALID, BASELINE_UNAVAILABLE }

    public static final class State {
        public final Status status;
        public final String baseline;
        public final int policyVersion;
        public final String lastVersion;
        public final long lastCheckedAt;

        State(Status status, String baseline, int policyVersion, String lastVersion, long lastCheckedAt) {
            this.status = status;
            this.baseline = baseline;
            this.policyVersion = policyVersion;
            this.lastVersion = lastVersion;
            this.lastCheckedAt = lastCheckedAt;
        }
    }

    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ApiVersionCheck check;
    private final SharedPreferences history;
    private State current = new State(Status.LOADING, null, 0, null, 0);
    private Call activeCall;
    private boolean cleared;

    public ApiVersionViewModel(@NonNull Application application) {
        this(application, new ApiVersionCheck());
    }

    ApiVersionViewModel(@NonNull Application application, ApiVersionCheck check) {
        super(application);
        this.check = check;
        history = application.getSharedPreferences("api_version_check", 0);
        state.setValue(current);
        executor.execute(() -> {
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
            String loadedBaseline = baseline;
            int loadedPolicy = policy;
            String loadedPrevious = previous;
            long loadedTime = time;
            main.post(() -> {
                if (cleared) return;
                Status status = loadedBaseline == null ? Status.BASELINE_UNAVAILABLE
                    : loadedPrevious == null ? Status.NOT_CHECKED
                    : loadedBaseline.equals(loadedPrevious) ? Status.SAME : Status.DIFFERENT;
                publish(new State(status, loadedBaseline, loadedPolicy, loadedPrevious, loadedTime));
            });
        });
    }

    public LiveData<State> state() { return state; }

    public void checkNow() {
        if (cleared || activeCall != null || current.status == Status.LOADING
            || current.status == Status.BASELINE_UNAVAILABLE) return;
        Call call = check.newCall();
        activeCall = call;
        publish(new State(Status.CHECKING, current.baseline, current.policyVersion,
            current.lastVersion, current.lastCheckedAt));
        executor.execute(() -> {
            String version = null;
            Status failure = Status.FAILED;
            try {
                version = check.execute(call);
            } catch (ApiVersionCheck.InvalidDocumentException invalid) {
                failure = Status.INVALID;
            } catch (IOException ignored) {
                // Keep the last successful result for display.
            }
            String result = version;
            Status error = failure;
            main.post(() -> finish(call, result, error));
        });
    }

    private void finish(Call call, String version, Status error) {
        if (cleared || activeCall != call || call.isCanceled()) return;
        activeCall = null;
        if (version == null) {
            publish(new State(error, current.baseline, current.policyVersion, current.lastVersion, current.lastCheckedAt));
            return;
        }
        long now = System.currentTimeMillis();
        history.edit().putString("version", version).putLong("checked_at", now).apply();
        Status result = current.baseline.equals(version) ? Status.SAME : Status.DIFFERENT;
        publish(new State(result, current.baseline, current.policyVersion, version, now));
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
