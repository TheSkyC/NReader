// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceDisabledException;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.jm.JmChapterAccessPlan;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;
import com.theskyc.nreader.files.SourceDownloadFiles;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.SourceSelectionStore;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.R;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.io.IOException;
import java.util.Objects;

/** Resolves remote or verified local page sessions for JM chapter units. */
public final class JmReaderSessionLoader implements SourceReaderSessionLoader {
    private final Context applicationContext;

    public JmReaderSessionLoader(@NonNull Context context) {
        applicationContext = context.getApplicationContext();
    }

    @NonNull
    @Override
    public SourceId sourceId() {
        return SourceId.JMCOMIC;
    }

    @NonNull
    @Override
    @WorkerThread
    public ReaderSession load(@NonNull UnitKey unitKey, @NonNull String title,
                              @NonNull CancellationSignal cancellationSignal) throws IOException {
        Objects.requireNonNull(unitKey, "unitKey");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        if (!SourceId.JMCOMIC.equals(unitKey.workKey().sourceId()) || unitKey.isDefaultUnit()) {
            throw new IllegalArgumentException("Expected a JM chapter unit");
        }
        cancellationSignal.throwIfCanceled();

        SQLiteDatabase database = Database.getDatabase();
        SourceDownloadTask downloaded = database == null ? null : SourceDownloadTaskStore.find(database, unitKey);
        if (downloaded != null && downloaded.state() == SourceDownloadTask.State.COMPLETE) {
            try {
                ReaderSession localSession = new SourceDownloadFiles(applicationContext, downloaded).open(title);
                if (localSession != null) return localSession;
            } catch (IOException invalidLocalCopy) {
                LogUtility.w("A completed JM download failed local verification");
            }
            SourceDownloadTaskStore.invalidateCompleted(database, downloaded, System.currentTimeMillis());
        }

        cancellationSignal.throwIfCanceled();
        com.theskyc.nreader.api.source.SourceDescriptor descriptor =
            BundledSources.registry().find(SourceId.JMCOMIC);
        if (descriptor == null || !SourceSelectionStore.isEnabled(applicationContext,
            BundledSources.registry(), descriptor)) {
            throw new SourceDisabledException(applicationContext.getString(R.string.source_jmcomic));
        }
        JmComicSource source = JmComicSource.create(Global.getClient(applicationContext),
            AccountRuntime.activeJmSession());
        JmChapterAccessPlan plan = source.pagePlan(unitKey.workKey().nativeId(), unitKey.nativeId(), cancellationSignal);
        SourcePageManifest manifest = plan.manifest().pages();
        File pageCache = new File(new File(applicationContext.getCacheDir(), "jmcomic"), "reader-pages");
        return new ReaderSession(unitKey, title, manifest, new JmComicReaderPageAcquirer(source, plan, pageCache));
    }
}
