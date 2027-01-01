package com.theskyc.nreader.adapters;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.ImageViewerActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.ZoomActivity;
import com.theskyc.nreader.api.OnlineFavoriteClient;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.GalleryState;
import com.theskyc.nreader.async.database.GalleryStateRepository;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.components.GalleryOpenGate;
import com.theskyc.nreader.components.GalleryReaderPreparation;
import com.theskyc.nreader.components.activities.AccountReauthCoordinator;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.util.Objects;
import java.util.function.Supplier;

final class GalleryActionSheet {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private final View anchor;
    private final GenericGallery gallery;
    private final ContextActionSheet sheet;
    private final MaterialButton read, beginning, favorite, workflow, online;
    private final String identity;
    private long identityGeneration;
    private final Runnable changed = this::refresh;
    private final Runnable accountChanged = () -> main.post(this::refreshOnlineAccount);
    private GalleryState state;
    private Boolean onlineState;
    private Boolean onlineIntent;
    private boolean sessionExpired, onlineAccountChanged;
    private boolean favoritePending, onlinePending, reading;
    private boolean onlineRecovery, recoveryFromBeginning;
    private int stateRequest;
    private GalleryReaderPreparation preparation;
    private OnlineFavoriteClient.ReadRequest membershipRead;

    static void bind(View anchor, GenericGallery gallery) {
        bind(anchor, gallery, gallery::getTitle,
            () -> gallery instanceof Gallery ? ((Gallery) gallery).getThumbnail() : null);
    }

    static void bind(View anchor, GenericGallery gallery, Supplier<CharSequence> title, Supplier<Uri> cover) {
        clear(anchor);
        anchor.setOnLongClickListener(view -> {
            show(view, gallery, title.get(), cover);
            return true;
        });
        ViewCompat.replaceAccessibilityAction(anchor,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
            anchor.getContext().getString(R.string.context_gallery_actions), (view, args) -> {
                show(view, gallery, title.get(), cover);
                return true;
            });
    }

    static void clear(View anchor) {
        Object previous = anchor.getTag(R.id.contextual_action_owner);
        if (previous instanceof GalleryActionSheet) ((GalleryActionSheet) previous).sheet.dismiss();
        anchor.setTag(R.id.contextual_action_owner, null);
    }

    private static void show(View anchor, GenericGallery gallery, CharSequence title, Supplier<Uri> cover) {
        Object previous = anchor.getTag(R.id.contextual_action_owner);
        if (previous instanceof GalleryActionSheet && ((GalleryActionSheet) previous).sheet.isShowing()) return;
        GalleryActionSheet menu = new GalleryActionSheet(anchor, gallery, title, cover);
        anchor.setTag(R.id.contextual_action_owner, menu);
        menu.sheet.show();
        menu.refresh();
        if (menu.online != null && !menu.sessionExpired && menu.onlineState == null) menu.onlineFavorite();
    }

    private GalleryActionSheet(View anchor, GenericGallery gallery, CharSequence title, Supplier<Uri> cover) {
        this.anchor = anchor;
        this.gallery = gallery;
        String current = OnlineFavoriteClient.sessionIdentity(anchor.getContext());
        String stored = AuthSessionStore.storedIdentity(anchor.getContext());
        sessionExpired = current == null && stored != null;
        identity = sessionExpired ? stored : current;
        identityGeneration = AuthStore.identityGeneration();
        sheet = new ContextActionSheet(anchor, title, 1);
        if (cover.get() != null) sheet.action(R.string.viewer_view_cover, () -> {
            Uri displayed = cover.get();
            if (displayed == null) return;
            boolean local = "file".equals(displayed.getScheme()) || "content".equals(displayed.getScheme());
            Uri full = local ? displayed : gallery instanceof Gallery ? ((Gallery) gallery).getCover() : null;
            sheet.dismiss();
            ImageViewerActivity.open(anchor.getContext(), full, local ? null : displayed,
                anchor.getResources().getText(R.string.viewer_view_cover));
        });
        read = sheet.action(R.string.context_read, () -> prepare(onlineRecovery && recoveryFromBeginning, onlineRecovery));
        beginning = sheet.action(R.string.gallery_read_from_start, () -> prepare(true, false));
        beginning.setVisibility(View.GONE);
        favorite = gallery.getId() > 0 ? sheet.action(R.string.context_local_favorites, this::favorite) : null;
        workflow = sheet.action(R.string.download_options, this::workflow);
        if (gallery.getId() > 0) sheet.action(R.string.share, () -> {
            sheet.dismiss();
            Global.shareGallery(anchor.getContext(), gallery);
        });
        online = gallery.getId() > 0 && identity != null
            ? sheet.action(R.string.context_online_favorites, this::onlineFavorite) : null;
        onlineState = online == null ? null : OnlineFavoriteClient.cachedState(anchor.getContext(), gallery.getId());
        renderOnline();
        sheet.onClosed(() -> {
            stateRequest++;
            if (preparation != null) preparation.cancel();
            if (membershipRead != null) membershipRead.cancel();
            GalleryStateRepository.removeObserver(changed);
            AuthStore.removeIdentityObserver(accountChanged);
            if (anchor.getTag(R.id.contextual_action_owner) == this) anchor.setTag(R.id.contextual_action_owner, null);
        });
        GalleryStateRepository.observe(changed);
        AuthStore.observeIdentityChanges(accountChanged);
        showSummary();
    }

    private void showSummary() {
        sheet.detail(gallery.getPageCount() > 0
            ? anchor.getResources().getQuantityString(R.plurals.page_count_format, gallery.getPageCount(), gallery.getPageCount())
            : anchor.getContext().getString(R.string.gallery_loading_details));
    }

    private void refresh() {
        if (!sheet.isShowing()) return;
        int request = ++stateRequest;
        File directory = gallery instanceof LocalGallery ? ((LocalGallery) gallery).getDirectory() : null;
        GalleryStateRepository.load(anchor.getContext(), gallery.getId(), directory, resolved -> {
            if (!sheet.isShowing() || request != stateRequest) return;
            state = resolved;
            if (favorite != null && !favoritePending) {
                favorite.setText(state.favorite ? R.string.cover_remove_favorite : R.string.cover_add_favorite);
                favorite.setEnabled(true);
            }
            workflow.setText(task() != null ? R.string.context_download_task
                : state.hasLocalFiles ? R.string.context_local_files : R.string.download_options);
        }, () -> {
            if (!sheet.isShowing() || request != stateRequest) return;
            state = null;
            if (favorite != null && !favoritePending) favorite.setText(R.string.context_local_favorites);
            sheet.detail(R.string.context_state_failed);
        });
        ReadingProgress.loadSnapshot(gallery.getId(), snapshot -> main.post(() -> {
            if (!sheet.isShowing() || request != stateRequest || reading) return;
            if (onlineRecovery) {
                read.setText(R.string.context_read_online);
                return;
            }
            if (!snapshot.available || !snapshot.isCurrent()) {
                read.setText(R.string.context_read);
                beginning.setVisibility(View.VISIBLE);
                sheet.detail(R.string.context_progress_failed);
            } else {
                read.setText(snapshot.position == null ? anchor.getContext().getString(R.string.gallery_start_reading)
                    : anchor.getContext().getString(R.string.gallery_continue_page, snapshot.position.page));
                beginning.setVisibility(snapshot.position == null ? View.GONE : View.VISIBLE);
            }
        }));
    }

    private void favorite() {
        if (favoritePending) return;
        if (state == null) { refresh(); return; }
        boolean remove = state.favorite;
        favoritePending = true;
        favorite.setEnabled(false);
        GalleryCardActions.favorite(sheet.findViewById(R.id.sheet_actions), gallery, remove, sheet::isShowing, () -> {
            favoritePending = false;
            GalleryStateRepository.load(anchor.getContext(), gallery.getId(), null, resolved -> {
                if (!sheet.isShowing()) return;
                if (resolved.favorite == remove) sheet.detail(R.string.context_state_failed);
                else showSummary();
                refresh();
            }, () -> {
                if (!sheet.isShowing()) return;
                sheet.detail(R.string.context_state_failed);
                favorite.setEnabled(true);
            });
        });
    }

    private GalleryDownloaderV2 task() {
        if (gallery.getId() <= 0) return null;
        for (GalleryDownloaderV2 candidate : DownloadQueue.getDownloaders()) {
            if (candidate.getId() == gallery.getId() && candidate.getStatus() != GalleryDownloaderV2.Status.FINISHED)
                return candidate;
        }
        return null;
    }

    private void workflow() {
        workflow.setEnabled(false);
        File directory = gallery instanceof LocalGallery ? ((LocalGallery) gallery).getDirectory() : null;
        GalleryStateRepository.load(anchor.getContext(), gallery.getId(), directory, resolved -> {
            if (!sheet.isShowing()) return;
            GalleryDownloaderV2 currentTask = task();
            sheet.dismiss();
            Activity activity = ContextActionSheet.activity(anchor.getContext());
            View host = activity == null ? anchor : activity.findViewById(android.R.id.content);
            if (currentTask != null) GalleryCardActions.task(host, currentTask);
            else if (resolved.hasLocalFiles) GalleryCardActions.files(host, gallery, R.string.context_local_files,
                resolved.local == com.theskyc.nreader.files.LocalDownloadState.UNVERIFIED
                    ? R.string.state_download_unverified_help : 0,
                true, host::isAttachedToWindow, () -> { });
            else GalleryCardActions.download(host, gallery, true, host::isAttachedToWindow, () -> { });
        }, () -> {
            if (!sheet.isShowing()) return;
            workflow.setEnabled(true);
            sheet.detail(R.string.context_state_failed);
        });
    }

    private boolean sameAccount() {
        return !onlineAccountChanged && identityGeneration == AuthStore.identityGeneration()
            && Objects.equals(identity, OnlineFavoriteClient.sessionIdentity(anchor.getContext()));
    }

    private void refreshOnlineAccount() {
        if (online == null || onlineAccountChanged || !sheet.isShowing()) return;
        long generation = AuthStore.identityGeneration();
        if (generation < 0 || generation == identityGeneration) return;
        String current = OnlineFavoriteClient.sessionIdentity(anchor.getContext());
        String stored = AuthSessionStore.storedIdentity(anchor.getContext());
        if (identity.equals(stored) && current == null) {
            sessionExpired = true;
            identityGeneration = generation;
        } else if (sessionExpired && identity.equals(current) && identity.equals(stored)) {
            sessionExpired = false;
            identityGeneration = generation;
            onlineState = OnlineFavoriteClient.cachedState(anchor.getContext(), gallery.getId());
            showSummary();
        } else {
            onlineAccountChanged = true;
            onlineIntent = null;
        }
        renderOnline();
    }

    private void renderOnline() {
        if (online == null) return;
        if (sessionExpired && !onlineAccountChanged) {
            online.setEnabled(!onlinePending);
            online.setText(AccountReauthCoordinator.isRunning(identity)
                ? R.string.account_verify_title : R.string.accounts_reauthenticate);
            return;
        }
        boolean accountMatches = sameAccount();
        online.setEnabled(accountMatches && !onlinePending);
        if (!accountMatches) {
            online.setText(R.string.context_account_changed);
        } else if (onlineIntent != null) {
            online.setText(onlineIntent ? R.string.cover_online_favorite_add : R.string.cover_online_favorite_remove);
        } else if (onlineState == null) {
            online.setText(onlinePending ? R.string.context_online_favorites_checking : R.string.context_online_favorites);
        } else {
            online.setText(onlineState ? R.string.cover_online_favorite_remove : R.string.cover_online_favorite_add);
        }
    }

    private void onlineFavorite() {
        if (sheet.isShowing() && !onlinePending && sessionExpired && !onlineAccountChanged) {
            Activity activity = ContextActionSheet.activity(anchor.getContext());
            if (activity instanceof GeneralActivity)
                AccountReauthCoordinator.openOrSignIn((GeneralActivity) activity, identity);
            return;
        }
        if (!sheet.isShowing() || onlinePending || !sameAccount()) { renderOnline(); return; }
        if (onlineIntent == null && onlineState != null) onlineIntent = !onlineState;
        Boolean intent = onlineIntent;
        boolean checking = intent == null;
        long generation = identityGeneration;
        onlinePending = true;
        renderOnline();
        OnlineFavoriteClient.Result callback = new OnlineFavoriteClient.Result() {
            @Override public void onSuccess(boolean favorited) {
                main.post(() -> {
                    if (!sheet.isShowing()) return;
                    membershipRead = null;
                    onlinePending = false;
                    if (onlineAccountChanged || generation != identityGeneration) {
                        renderOnline();
                        return;
                    }
                    if (!checking && sameAccount()) {
                        sheet.dismiss();
                        return;
                    }
                    onlineState = favorited;
                    renderOnline();
                });
            }
            @Override public void onFailure() {
                main.post(() -> {
                    if (!sheet.isShowing()) return;
                    membershipRead = null;
                    onlinePending = false;
                    onlineState = null;
                    renderOnline();
                    if (!checking) sheet.detail(R.string.context_state_failed);
                });
            }
            @Override public void onRateLimited(long retryAfterMillis) {
                onFailure();
                main.post(() -> { if (sheet.isShowing()) sheet.detail(R.string.api_rate_limited); });
            }
            @Override public void onSessionExpired() {
                main.post(() -> {
                    if (!sheet.isShowing() || onlineAccountChanged) return;
                    membershipRead = null;
                    onlinePending = false;
                    refreshOnlineAccount();
                    renderOnline();
                    if (sessionExpired) sheet.detail(R.string.account_session_expired);
                });
            }
        };
        if (checking)
            membershipRead = OnlineFavoriteClient.resolve(anchor.getContext(), gallery.getId(), identity, identityGeneration, callback);
        else OnlineFavoriteClient.setFavorite(anchor.getContext(), gallery.getId(), intent,
            identity, identityGeneration, callback);
    }

    private void prepare(boolean beginning, boolean online) {
        if (reading) return;
        reading = true;
        read.setEnabled(false);
        this.beginning.setEnabled(false);
        sheet.detail(R.string.gallery_loading_details);
        preparation = new GalleryReaderPreparation(anchor.getContext(), gallery, new GalleryReaderPreparation.Callback() {
            @Override public void onReady(GenericGallery resolved, GalleryFolder folder, ReadingPosition position) {
                if (!sheet.isShowing()) return;
                Activity activity = ContextActionSheet.activity(anchor.getContext());
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
                if (activity instanceof androidx.lifecycle.LifecycleOwner
                    && !((androidx.lifecycle.LifecycleOwner) activity).getLifecycle().getCurrentState()
                        .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                    sheet.dismiss();
                    return;
                }
                boolean acquired = resolved.getId() > 0 ? GalleryOpenGate.tryAcquire(resolved.getId())
                    : GalleryOpenGate.tryAcquireLocal(((LocalGallery) resolved).getDirectory());
                if (!acquired) { failed(R.string.context_state_failed); return; }
                Intent intent = new Intent(activity, ZoomActivity.class)
                    .putExtra(activity.getPackageName() + ".GALLERY", resolved)
                    .putExtra(activity.getPackageName() + ".DIRECTORY", folder)
                    .putExtra(activity.getPackageName() + ".PREPARED_SOURCE", true)
                    .putExtra(activity.getPackageName() + ".PAGE", position.page)
                    .putExtra(activity.getPackageName() + ".OFFSET", position.offset);
                try {
                    activity.startActivity(intent);
                    preparation.recordOpened(resolved);
                    sheet.dismiss();
                } catch (RuntimeException error) {
                    GalleryOpenGate.release();
                    LogUtility.w("Unable to open prepared reader", error);
                    failed(R.string.context_state_failed);
                }
            }
            @Override public void onFailure(GalleryReaderPreparation.Failure failure) {
                if (!sheet.isShowing()) return;
                failed(failure == GalleryReaderPreparation.Failure.PROGRESS ? R.string.context_progress_failed
                    : failure == GalleryReaderPreparation.Failure.MISSING_LOCAL_PAGE ? R.string.context_missing_page
                    : R.string.context_state_failed);
                if (failure == GalleryReaderPreparation.Failure.MISSING_LOCAL_PAGE && gallery.getId() > 0) {
                    onlineRecovery = true;
                    recoveryFromBeginning = beginning;
                    read.setText(R.string.context_read_online);
                }
            }
        });
        preparation.start(beginning, online);
    }

    private void failed(int message) {
        reading = false;
        read.setEnabled(true);
        beginning.setVisibility(View.VISIBLE);
        beginning.setEnabled(true);
        sheet.detail(message);
    }
}
