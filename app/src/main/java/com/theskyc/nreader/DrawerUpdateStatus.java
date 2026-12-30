package com.theskyc.nreader;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.theskyc.nreader.async.UpdateMetadataStore;
import com.theskyc.nreader.async.UpdateStateRecovery;
import com.theskyc.nreader.async.VersionChecker;
import com.theskyc.nreader.async.update.UpdatePhase;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.settings.Global;

final class DrawerUpdateStatus {
    final String version;
    @StringRes final int label;
    @Nullable final VersionChecker.GitHubRelease release;

    private DrawerUpdateStatus(String version, @StringRes int label, @Nullable VersionChecker.GitHubRelease release) {
        this.version = version;
        this.label = label;
        this.release = release;
    }

    @Nullable
    static DrawerUpdateStatus from(UpdateState state, UpdateMetadataStore metadata) {
        if (!Global.hasUpdateSource()) return null;
        String version = state.getVersion();
        switch (state.getPhase()) {
            case CHECKING:
            case AVAILABLE:
            case ERROR:
                if (state.getPhase() != UpdatePhase.CHECKING && version == null) return null;
                VersionChecker.GitHubRelease release = metadata.readSelectedRelease(version);
                if (release == null) return null;
                int label = state.getPhase() == UpdatePhase.ERROR && !"metadata".equals(state.getErrorCode())
                    ? R.string.update_retry : R.string.drawer_update_available;
                return new DrawerUpdateStatus(release.getVersionCode(), label, release);
            case QUEUED:
            case DOWNLOADING:
            case VERIFYING:
                return task(version, R.string.drawer_update_downloading, metadata);
            case READY_TO_INSTALL:
            case INSTALLING:
                return task(version, R.string.drawer_update_ready, metadata);
            default:
                return null;
        }
    }

    @Nullable
    private static DrawerUpdateStatus task(@Nullable String version, @StringRes int label, UpdateMetadataStore metadata) {
        if (version == null || UpdateStateRecovery.isInstalled(metadata, version)) return null;
        return new DrawerUpdateStatus(version, label, null);
    }
}
