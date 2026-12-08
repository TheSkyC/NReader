// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.theskyc.nreader.async.update.UpdatePhase;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.async.update.UpdateStateStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.ProxyConfiguration;

import java.io.File;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class UpdateProxyRecoveryProbeActivity extends Activity {
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String token = getIntent().getStringExtra("token");
        SharedPreferences probe = getSharedPreferences("update-proxy-recovery", MODE_PRIVATE);
        String idText = probe.getString("workId", "");
        if (token == null || !token.matches("[a-f0-9]{16}") || !token.equals(probe.getString("token", ""))) {
            finish();
            return;
        }
        new Thread(() -> observe(token, idText, probe), "update-proxy-recovery-probe").start();
    }

    private void observe(String token, String idText, SharedPreferences probe) {
        try {
            // Use the normal Application startup and the existing WorkManager database.
            UUID id = UUID.fromString(idText);
            UpdateStateStore store = new UpdateStateStore(this);
            long deadline = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(2);
            while (SystemClock.elapsedRealtime() < deadline) {
                WorkInfo work = WorkManager.getInstance(this).getWorkInfoById(id).get(10, TimeUnit.SECONDS);
                if (work != null && work.getState().isFinished()) {
                    UpdateState state = store.load();
                    String path = probe.getString("partialPath", null);
                    ProxyConfiguration proxy = Global.getProxyConfiguration(this);
                    boolean valid = work.getState() == WorkInfo.State.FAILED
                        && work.getRunAttemptCount() > probe.getInt("attempts", Integer.MAX_VALUE)
                        && Process.myPid() != probe.getInt("processId", Process.myPid())
                        && proxy.mode == ProxyConfiguration.Mode.HTTP && "127.0.0.1".equals(proxy.host)
                        && proxy.port == probe.getInt("proxyPort", 0)
                        && state.getPhase() == UpdatePhase.ERROR
                        && path != null && path.equals(state.getFilePath()) && !new File(path).exists()
                        && !new File(path.substring(0, path.length() - 5)).exists();
                    Log.i("UpdateProxyRecoveryProbe", (valid ? "PASS:" : "FAIL:") + token + ":"
                        + Process.myPid() + ":" + id + ":" + work.getRunAttemptCount());
                    runOnUiThread(this::finish);
                    return;
                }
                SystemClock.sleep(100);
            }
            Log.e("UpdateProxyRecoveryProbe", "TIMEOUT:" + token + ":" + Process.myPid());
        } catch (Exception error) {
            Log.e("UpdateProxyRecoveryProbe", "ERROR:" + token + ":" + Process.myPid(), error);
        }
        runOnUiThread(this::finish);
    }
}
