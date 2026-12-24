// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.work.Configuration;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.theskyc.nreader.BuildConfig;
import com.theskyc.nreader.TagRecoveryProcess;
import com.theskyc.nreader.async.update.UpdateDownloadRecord;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.async.update.UpdateStateStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.ProxyConfiguration;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class UpdateProxyProcessRecoveryTest {
    @Test public void holdsScheduledProxyDownloadForExternalProcessStop() throws Exception {
        String token = TagRecoveryProcess.tokenForPhase("update-proxy-process");
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Bundle arguments = InstrumentationRegistry.getArguments();
        int proxyPort = Integer.parseInt(arguments.getString("proxyPort", "0"));
        int originPort = Integer.parseInt(arguments.getString("originPort", "0"));
        assertTrue(proxyPort > 0 && proxyPort <= 65535);
        assertTrue(originPort > 0 && originPort <= 65535 && originPort != proxyPort);

        File storage = context.getExternalFilesDir(null);
        assertTrue(storage != null);
        assertTrue(context.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit()
            .putString(context.getString(com.theskyc.nreader.R.string.preference_key_save_path),
                storage.getAbsolutePath()).commit());
        Global.initStorage(context);
        Global.saveProxyConfiguration(context,
            ProxyConfiguration.http("127.0.0.1", proxyPort, null, null, 0L));
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        assertTrue(notifications != null);
        notifications.createNotificationChannel(new NotificationChannel(Global.CHANNEL_ID4,
            context.getString(com.theskyc.nreader.R.string.channel4_name), NotificationManager.IMPORTANCE_DEFAULT));

        File folder = Global.UPDATEFOLDER;
        assertTrue(folder != null);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        UpdateStateStore store = new UpdateStateStore(context);
        UUID id = UUID.randomUUID();
        File partial = new File(folder, "NReader-99.0.0-" + BuildConfig.FLAVOR + "-" + id + ".apk.part");
        UpdateDownloadRecord record = new UpdateDownloadRecord(id, "99.0.0", partial.getAbsolutePath(),
            "https://127.0.0.1:" + originPort + "/update.apk",
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3L);
        store.save(UpdateState.available(record.getVersion(), 1L));
        assertTrue(store.claimScheduledDownload(record, 1L));

        initializeWorkManager(context);
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(UpdateDownloadWorker.class)
            .setId(id).build();
        WorkManager manager = WorkManager.getInstance(context);
        manager
            .enqueueUniqueWork("nreader_proxy_recovery_" + id, ExistingWorkPolicy.KEEP, request)
            .getResult().get(10, TimeUnit.SECONDS);
        long deadline = SystemClock.elapsedRealtime() + TimeUnit.SECONDS.toMillis(20);
        WorkInfo info;
        do {
            info = manager.getWorkInfoById(id).get(5, TimeUnit.SECONDS);
            if (info != null && info.getState() == WorkInfo.State.RUNNING) break;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        assertTrue(info != null);
        assertEquals(WorkInfo.State.RUNNING, info.getState());
        assertTrue(context.getSharedPreferences("update-proxy-recovery", Context.MODE_PRIVATE).edit()
            .putString("token", token).putString("workId", id.toString())
            .putInt("processId", Process.myPid()).putInt("attempts", info.getRunAttemptCount())
            .putInt("proxyPort", proxyPort).putString("partialPath", partial.getAbsolutePath()).commit());
        TagRecoveryProcess.awaitExternalStop(token);
    }

    private static void initializeWorkManager(Context context) {
        try {
            WorkManager.getInstance(context);
        } catch (IllegalStateException notInitialized) {
            WorkManager.initialize(context, new Configuration.Builder()
                .setWorkerFactory(new LegacyWorkerFactory()).build());
        }
    }
}
