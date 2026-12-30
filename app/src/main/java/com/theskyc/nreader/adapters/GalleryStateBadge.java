// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.core.widget.TextViewCompat;
import androidx.lifecycle.Observer;

import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.OnlineFavoriteClient;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.components.TagList;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.GalleryState;
import com.theskyc.nreader.async.database.GalleryStateRepository;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.async.downloader.DownloadObserver;
import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.ui.TagLabel;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntConsumer;

final class GalleryStateBadge implements View.OnAttachStateChangeListener {
    private static final ExecutorService CREDIT_LOOKUPS = Executors.newSingleThreadExecutor();

    private final View item;
    private final View strip;
    private final ImageButton favorite;
    private final ImageView onlineFavorite;
    private final ImageButton localFiles;
    private final TextView customStatus;
    private final TextView progress;
    private final TextView author;
    private final CircularProgressIndicator downloadProgress;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refresh;
    private final Observer<Void> creditTranslationsChanged = ignored -> loadCreditTranslations();
    private final IntConsumer onlineStateChanged = this::onOnlineStateChanged;
    private GenericGallery gallery;
    private GalleryDownloaderV2 task;
    private GalleryState state;
    private List<Tag> creditTags = Collections.emptyList();
    private Map<Integer, String> creditTranslations = Collections.emptyMap();
    private Future<?> creditLookup;
    private long creditRequest;
    private int id;
    private int onlineTotal;
    private File directory;
    private volatile long binding;
    private volatile long request;
    private boolean favoritePending;
    private boolean onlineFavoritePending;
    private Boolean onlineFavoriteState;
    private String onlineFavoriteIdentity;
    private boolean compactCoverLabelStyle;
    private boolean coverLabelStyleInitialized;
    private boolean onlinePrimaryStyle;
    private final DownloadObserver observer = new DownloadObserver() {
        private void update(GalleryDownloaderV2 downloader) {
            main.post(() -> {
                if (task == downloader && strip.isAttachedToWindow() && state != null) render(state);
            });
        }

        @Override public void triggerStartDownload(GalleryDownloaderV2 downloader) { update(downloader); }
        @Override public void triggerUpdateProgress(GalleryDownloaderV2 downloader, int reach, int total) { update(downloader); }
        @Override public void triggerEndDownload(GalleryDownloaderV2 downloader) { refreshAfter(downloader); }
        @Override public void triggerCancelDownload(GalleryDownloaderV2 downloader) { refreshAfter(downloader); }
        @Override public void triggerPauseDownload(GalleryDownloaderV2 downloader) { update(downloader); }

        private void refreshAfter(GalleryDownloaderV2 downloader) {
            main.post(() -> {
                if (task == downloader && strip.isAttachedToWindow()) refresh();
            });
        }
    };

    GalleryStateBadge(View item) {
        this.item = item;
        strip = item.findViewById(R.id.gallery_state);
        favorite = item.findViewById(R.id.gallery_favorite);
        onlineFavorite = item.findViewById(R.id.gallery_online_favorite);
        localFiles = item.findViewById(R.id.gallery_local_files);
        customStatus = item.findViewById(R.id.gallery_custom_status);
        progress = item.findViewById(R.id.gallery_reading_progress);
        item.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
            updateCardStyle());
        updateCardStyle();
        author = item.findViewById(R.id.gallery_author);
        author.setCompoundDrawablePadding(Math.round(4 * item.getResources().getDisplayMetrics().density));
        TextViewCompat.setCompoundDrawableTintList(author, author.getTextColors());
        downloadProgress = item.findViewById(R.id.gallery_download_progress);
        item.addOnAttachStateChangeListener(this);
        if (item.isAttachedToWindow()) onViewAttachedToWindow(item);
        ViewCompat.addAccessibilityAction(favorite,
            item.getContext().getString(R.string.favorite_action_local_accessibility),
            (view, arguments) -> {
                toggleLocalFavorite();
                return true;
            });
        ViewCompat.addAccessibilityAction(favorite,
            item.getContext().getString(R.string.favorite_action_online_accessibility),
            (view, arguments) -> {
                toggleOnlineFavorite();
                return true;
            });
        favorite.setOnLongClickListener(view -> {
            performSecondaryFavoriteAction();
            return true;
        });
        favorite.setOnKeyListener((view, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_ENTER && event.isShiftPressed()) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                    performSecondaryFavoriteAction();
                return true;
            }
            return false;
        });
    }

    private void updateCardStyle() {
        float density = item.getResources().getDisplayMetrics().density;
        boolean compact = item.getWidth() > 0 && item.getWidth() / density <= 140f;
        boolean compactBadge = item.getWidth() > 0 && item.getWidth() / density <= 160f;
        int buttonWidth = favorite.getLayoutParams().width;
        boolean denseButton = buttonWidth > 0 && buttonWidth <= Math.round(40 * density);
        int favoritePadding = Math.round((denseButton ? (onlinePrimaryStyle ? 10 : 12) : 16) * density);
        if (favorite.getPaddingLeft() != favoritePadding)
            favorite.setPadding(favoritePadding, favoritePadding, favoritePadding, favoritePadding);
        float badgeScale = onlinePrimaryStyle ? (compactBadge ? 8f : 11f) / 12f
            : (compact ? 1f : 14f / 12f);
        onlineFavorite.setScaleX(badgeScale);
        onlineFavorite.setScaleY(badgeScale);
        float badgeOffset = ((onlinePrimaryStyle ? compactBadge : compact) ? 6 : 9) * density;
        onlineFavorite.setTranslationX(badgeOffset);
        onlineFavorite.setTranslationY(badgeOffset);
        if (coverLabelStyleInitialized && compact == compactCoverLabelStyle) return;
        coverLabelStyleInitialized = true;
        compactCoverLabelStyle = compact;
        int horizontal = Math.round((compact ? 4 : 6) * density);
        int vertical = Math.round((compact ? 2 : 3) * density);
        int textSize = compact ? 10 : 11;
        customStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        customStatus.setPaddingRelative(customStatus.getPaddingStart(), vertical,
            customStatus.getPaddingEnd(), vertical);
        progress.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        progress.setPaddingRelative(horizontal, vertical, horizontal, vertical);
    }

    void bind(GenericGallery gallery) {
        boolean sameGallery = this.gallery != null && id == gallery.getId();
        boolean preserveRenderedState = sameGallery && state != null;
        if (preserveRenderedState) {
            binding++;
            request++;
            favoritePending = false;
            onlineFavoritePending = false;
        } else {
            reset();
        }
        this.gallery = gallery;
        id = gallery.getId();
        directory = gallery instanceof LocalGallery ? ((LocalGallery) gallery).getDirectory() : null;
        onlineTotal = directory == null ? gallery.getPageCount() : 0;
        bindAuthor(sameGallery);
        if (preserveRenderedState) render(state);
        refresh();
    }

    void bindDownload(GalleryDownloaderV2 downloader) {
        int downloaderId = downloader.getId();
        boolean sameGallery = gallery != null && id == downloaderId;
        boolean preserveRenderedState = sameGallery && state != null;
        if (preserveRenderedState) {
            binding++;
            request++;
            favoritePending = false;
            onlineFavoritePending = false;
        } else {
            reset();
        }
        gallery = downloader.getGallery();
        id = downloaderId;
        directory = downloader.getFolder();
        onlineTotal = gallery == null ? 0 : gallery.getPageCount();
        bindAuthor(sameGallery);
        follow(downloader);
        if (preserveRenderedState) render(state);
        refresh();
    }

    private void reset() {
        binding++;
        request++;
        state = null;
        gallery = null;
        favoritePending = false;
        onlineFavoritePending = false;
        onlineFavoriteState = null;
        onlineFavoriteIdentity = null;
        follow(null);
        strip.setVisibility(View.INVISIBLE);
        customStatus.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        progress.setText(null);
        progress.setContentDescription(null);
        progress.setTooltipText(null);
        downloadProgress.setVisibility(View.GONE);
        favorite.setOnClickListener(null);
        localFiles.setOnClickListener(null);
        localFiles.setOnLongClickListener(null);
        localFiles.setLongClickable(false);
        favorite.setEnabled(false);
        onlineFavorite.setVisibility(View.INVISIBLE);
        localFiles.setEnabled(false);
        item.findViewById(R.id.pages).setVisibility(View.GONE);
        TextView title = item.findViewById(R.id.title);
        title.setMaxLines(2);
        title.setTooltipText(title.getText());
        title.setOnClickListener(view -> item.findViewById(R.id.master_layout).performClick());
    }

    private void bindAuthor(boolean sameGallery) {
        boolean showTitles = Global.showTitles();
        item.findViewById(R.id.title).setVisibility(showTitles ? View.VISIBLE : View.INVISIBLE);
        TagList tags = gallery instanceof SimpleGallery ? ((SimpleGallery) gallery).getTags()
            : gallery != null && gallery.hasGalleryData() ? gallery.getGalleryData().getTags() : null;
        creditTags = namedCredits(tags, TagType.ARTIST);
        if (creditTags.isEmpty()) creditTags = namedCredits(tags, TagType.GROUP);
        if (!sameGallery) creditTranslations = Collections.emptyMap();
        renderAuthor(creditTranslations);
        loadCreditTranslations();
    }

    private static List<Tag> namedCredits(TagList tags, TagType type) {
        if (tags == null) return Collections.emptyList();
        Set<Tag> credits = new LinkedHashSet<>();
        for (Tag tag : tags.retrieveForType(type)) {
            if (tag != null && tag.getName() != null && !tag.getName().trim().isEmpty()) credits.add(tag);
        }
        return new ArrayList<>(credits);
    }

    private void loadCreditTranslations() {
        cancelCreditLookup();
        List<Integer> ids = new ArrayList<>();
        for (Tag tag : creditTags) {
            if (tag.getId() > 0) ids.add(tag.getId());
        }
        if (ids.isEmpty()) {
            creditTranslations = Collections.emptyMap();
            renderAuthor(Collections.emptyMap());
            return;
        }
        if (!item.isAttachedToWindow()) return;
        Locale locale = TagLanguage.current(item.getContext());
        long requested = creditRequest;
        creditLookup = CREDIT_LOOKUPS.submit(() -> {
            Map<Integer, String> names;
            try {
                names = Queries.TagTable.getDisplayNames(ids, locale);
            } catch (RuntimeException exception) {
                LogUtility.e("Unable to load cover credit translations", exception);
                names = Collections.emptyMap();
            }
            Map<Integer, String> result = names;
            main.post(() -> {
                if (requested == creditRequest) {
                    creditLookup = null;
                    creditTranslations = result;
                    renderAuthor(result);
                }
            });
        });
    }

    private void cancelCreditLookup() {
        creditRequest++;
        if (creditLookup != null) {
            creditLookup.cancel(false);
            creditLookup = null;
        }
    }

    private void renderAuthor(Map<Integer, String> translations) {
        boolean hasCredit = !creditTags.isEmpty();
        boolean group = hasCredit && TagType.GROUP.equals(creditTags.get(0).getType());
        Set<String> labels = new LinkedHashSet<>();
        List<String> choices = new ArrayList<>();
        for (Tag tag : creditTags) {
            String label = TagLabel.format(author, tag.getName().trim(), translations.get(tag.getId()));
            choices.add(label);
            labels.add(label);
        }
        boolean visible = Global.showTitles();
        String names = hasCredit ? TextUtils.join(", ", labels)
            : author.getResources().getString(R.string.unknown);
        setAuthor(names, group, visible);
        ViewCompat.removeAccessibilityAction(author, AccessibilityNodeInfoCompat.ACTION_CLICK);
        List<Tag> selected = creditTags;
        int actionLabel = group ? R.string.cover_search_group : R.string.cover_search_artist;
        author.setOnClickListener(hasCredit && visible ? view -> openCredit(selected, choices, actionLabel) : null);
        author.setClickable(hasCredit && visible);
        author.setFocusable(hasCredit && visible);
        if (hasCredit && visible) {
            ViewCompat.replaceAccessibilityAction(author,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                author.getResources().getString(actionLabel), (view, args) -> author.performClick());
        }
    }

    private void openCredit(List<Tag> selected, List<String> choices, int title) {
        if (selected != creditTags || !Global.showTitles()) return;
        if (selected.size() == 1) {
            TagActionMenu.viewResults(author, selected.get(0));
            return;
        }
        CharSequence[] rows = new CharSequence[selected.size()];
        for (int index = 0; index < rows.length; index++) {
            String label = choices.get(index);
            String canonical = selected.get(index).getName().trim();
            rows[index] = Collections.frequency(choices, label) > 1 && !label.equals(canonical)
                ? author.getResources().getString(R.string.tag_translation_display_pair, label, canonical) : label;
        }
        new MaterialAlertDialogBuilder(author.getContext())
            .setTitle(title)
            .setItems(rows, (dialog, index) -> {
                if (selected == creditTags) TagActionMenu.viewResults(author, selected.get(index));
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    private void setAuthor(String names, boolean group, boolean visible) {
        if (!TextUtils.equals(author.getText(), names)) author.setText(names);
        if (group != (author.getCompoundDrawablesRelative()[0] != null)) {
            TextViewCompat.setCompoundDrawablesRelativeWithIntrinsicBounds(author,
                group ? R.drawable.ic_credit_group : 0, 0, 0, 0);
        }
        CharSequence description = !visible ? null : group
            ? author.getContext().getString(R.string.cover_group_credit, names) : names;
        if (!TextUtils.equals(author.getContentDescription(), description)) {
            author.setContentDescription(description);
            author.setTooltipText(description);
        }
        author.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
    }

    private void refresh() {
        if (id <= 0 && gallery == null) return;
        long requestedBinding = binding;
        long requestedVersion = ++request;
        GalleryStateRepository.loadForCard(strip.getContext(), id, directory,
            () -> binding == requestedBinding && request == requestedVersion, resolved -> {
            if (binding != requestedBinding || request != requestedVersion) return;
            state = resolved;
            GalleryDownloaderV2 found = null;
            for (GalleryDownloaderV2 downloader : DownloadQueue.getDownloaders()) {
                if (downloader.getId() == id && downloader.getStatus() != GalleryDownloaderV2.Status.FINISHED) {
                    found = downloader;
                    break;
                }
            }
            follow(found);
            render(resolved);
        });
    }

    private void onOnlineStateChanged(int galleryId) {
        if (item.isAttachedToWindow() && (galleryId == 0 || galleryId == id) && state != null)
            render(state);
    }

    private void follow(GalleryDownloaderV2 downloader) {
        if (task == downloader) return;
        if (task != null) task.removeObserver(observer);
        task = downloader;
        if (task != null && strip.isAttachedToWindow()) task.addObserver(observer);
    }

    private void render(GalleryState state) {
        Context context = strip.getContext();
        long renderedBinding = binding;
        synchronizeOnlineFavoriteIdentity(context);
        boolean onlinePrimary = onlinePrimaryPreference() && onlineFavoriteAvailable();
        onlinePrimaryStyle = onlinePrimary;
        favorite.setTag(R.id.gallery_online_favorite, onlinePrimary);
        updateCardStyle();
        favorite.setVisibility(View.VISIBLE);
        boolean onlineSelected = Boolean.TRUE.equals(onlineFavoriteState);
        favorite.setSelected(onlinePrimary ? onlineSelected : state.favorite);
        favorite.setImageResource(onlinePrimary
            ? (onlineSelected ? R.drawable.ic_star : R.drawable.ic_star_border)
            : (state.favorite ? R.drawable.ic_cover_heart_fill : R.drawable.ic_cover_heart));
        tint(favorite, onlinePrimary ? (onlineSelected ? R.color.cover_online_favorite
            : onlineFavoriteState == null ? R.color.cover_unknown : android.R.color.white)
            : (state.favorite ? R.color.cover_favorite : android.R.color.white));
        favorite.setEnabled(id > 0 && gallery != null && !favoritePending && !onlineFavoritePending);
        favorite.setAlpha(id <= 0 || gallery == null || (onlinePrimary && onlineFavoriteState == null) ? .55f : 1f);
        String favoriteLabel = context.getString(state.favorite ? R.string.cover_remove_favorite : R.string.cover_add_favorite);
        String primaryLabel = onlinePrimary
            ? context.getString(Boolean.TRUE.equals(onlineFavoriteState)
                ? R.string.cover_online_favorite_remove
                : onlineFavoriteState == null ? R.string.cover_online_favorite_unknown
                    : R.string.cover_online_favorite_add)
            : favoriteLabel;
        favorite.setContentDescription(primaryLabel);
        favorite.setTooltipText(primaryLabel);
        CharSequence secondaryState = null;
        if (onlineFavoriteAvailable()) {
            secondaryState = context.getString(onlinePrimary
                ? (state.favorite ? R.string.cover_local_favorite_selected : R.string.cover_local_favorite_unselected)
                : (onlineFavoriteState == null ? R.string.cover_online_favorite_unknown
                    : onlineSelected ? R.string.cover_online_favorite_selected : R.string.cover_online_favorite_unselected));
        }
        ViewCompat.setStateDescription(favorite, secondaryState);
        favorite.setOnClickListener(view -> performPrimaryFavoriteAction());
        renderOnlineFavorite(context, state.favorite, onlinePrimary);

        customStatus.setVisibility(state.statusName == null ? View.GONE : View.VISIBLE);
        if (state.statusName != null) {
            String label = context.getString(R.string.state_custom_status, state.statusName);
            customStatus.setText(state.statusName);
            customStatus.setContentDescription(label);
            customStatus.setTooltipText(label);
            int color = ColorUtils.setAlphaComponent(state.statusColor, 255);
            GradientDrawable background = new GradientDrawable();
            background.setColor(color);
            background.setCornerRadius(4 * context.getResources().getDisplayMetrics().density);
            customStatus.setBackground(background);
            customStatus.setTextColor(ColorUtils.calculateContrast(Color.WHITE, color) >= 4.5 ? Color.WHITE : Color.BLACK);
        }

        int total = onlineTotal > 0 ? onlineTotal : state.expectedPages;
        if (state.position != null) {
            progress.setText(total > 0
                ? context.getString(R.string.state_reading_fraction, state.position.page, total)
                : context.getString(R.string.state_reading_fraction_unknown, state.position.page));
            progress.setContentDescription(total > 0
                ? context.getString(R.string.state_reading_page_total, state.position.page, total)
                : context.getString(R.string.state_reading_page_unknown, state.position.page));
        } else {
            progress.setText(total > 0 ? context.getResources().getQuantityString(
                R.plurals.page_count_format, total, total) : "");
            progress.setContentDescription(progress.length() == 0 ? null : progress.getText());
        }
        progress.setVisibility(progress.length() == 0 ? View.GONE : View.VISIBLE);
        progress.setTooltipText(progress.getContentDescription());

        renderFiles(state, renderedBinding);
        strip.setVisibility(View.VISIBLE);
    }

    private void renderOnlineFavorite(Context context, boolean localSelected, boolean onlinePrimary) {
        boolean available = id > 0 && gallery != null
            && AuthStore.hasOnlineIdentity(context);
        onlineFavorite.setVisibility(available ? View.VISIBLE : View.INVISIBLE);
        if (!available) return;
        boolean confirmed = onlineFavoriteState != null;
        boolean selected = Boolean.TRUE.equals(onlineFavoriteState);
        onlineFavorite.setSelected(onlinePrimary ? localSelected : selected);
        onlineFavorite.setImageResource(onlinePrimary
            ? (localSelected ? R.drawable.ic_cover_heart_fill : R.drawable.ic_cover_heart)
            : (selected ? R.drawable.ic_star : R.drawable.ic_star_border));
        tint(onlineFavorite, onlinePrimary ? (localSelected ? R.color.cover_favorite : android.R.color.white)
            : (selected ? R.color.cover_online_favorite : confirmed ? android.R.color.white : R.color.cover_unknown));
        onlineFavorite.setAlpha(!onlinePrimary && !confirmed ? .55f : 1f);
    }

    private void synchronizeOnlineFavoriteIdentity(Context context) {
        String identity = OnlineFavoriteClient.sessionIdentity(context);
        onlineFavoriteIdentity = identity;
        onlineFavoriteState = identity == null ? null : OnlineFavoriteClient.cachedState(context, id);
    }

    private boolean onlinePrimaryPreference() {
        Context context = item.getContext();
        String key = context.getString(R.string.preference_key_favorite_action_mode);
        try {
            return "online".equals(context.getSharedPreferences("Settings", Context.MODE_PRIVATE)
                .getString(key, "local"));
        } catch (ClassCastException exception) {
            return false;
        }
    }

    private boolean onlineFavoriteAvailable() {
        return id > 0 && gallery != null
            && AuthStore.hasOnlineIdentity(item.getContext());
    }

    private void performPrimaryFavoriteAction() {
        if (onlinePrimaryPreference() && onlineFavoriteAvailable()) toggleOnlineFavorite();
        else toggleLocalFavorite();
    }

    private void performSecondaryFavoriteAction() {
        if (onlinePrimaryPreference() && !onlineFavoriteAvailable()) {
            toggleOnlineFavorite();
        } else if (onlinePrimaryPreference()) {
            toggleLocalFavorite();
        } else {
            toggleOnlineFavorite();
        }
    }

    private void toggleLocalFavorite() {
        if (state == null || favoritePending || gallery == null || id <= 0) return;
        long actionBinding = binding;
        favoritePending = true;
        favorite.setEnabled(false);
        GalleryCardActions.favorite(item, gallery, state.favorite,
            () -> binding == actionBinding, () -> {
                favoritePending = false;
                refresh();
            });
    }

    private void toggleOnlineFavorite() {
        if (!onlineFavoriteAvailable()) {
            FeedbackCenter.show(item.getContext(), new FeedbackMessage(
                item.getContext().getString(R.string.account_online_favorite_unavailable),
                FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.NORMAL,
                "online-favorite-sign-in", 7000, false,
                item.getContext().getString(R.string.account_title),
                activity -> activity.startActivity(new Intent(activity, AccountLoginActivity.class))));
            return;
        }
        if (onlineFavoritePending) return;
        synchronizeOnlineFavoriteIdentity(item.getContext());
        long actionBinding = binding;
        String actionIdentity = onlineFavoriteIdentity;
        onlineFavoritePending = true;
        favorite.setEnabled(false);
        GalleryCardActions.onlineFavorite(item, id,
            () -> binding == actionBinding,
            () -> {
                onlineFavoritePending = false;
                onlineFavoriteIdentity = OnlineFavoriteClient.sessionIdentity(item.getContext());
                onlineFavoriteState = OnlineFavoriteClient.cachedState(item.getContext(), id);
                refresh();
            }, favorited -> {
                if (Objects.equals(actionIdentity, OnlineFavoriteClient.sessionIdentity(item.getContext())))
                    onlineFavoriteState = favorited;
            });
    }

    private void renderFiles(GalleryState state, long renderedBinding) {
        Context context = strip.getContext();
        if (!state.integrityResolved && task == null) {
            downloadProgress.setVisibility(View.GONE);
            localFiles.setOnClickListener(null);
            localFiles.setOnLongClickListener(null);
            localFiles.setLongClickable(false);
            localFiles.setEnabled(false);
            localFiles.setVisibility(View.INVISIBLE);
            return;
        }
        int label = R.string.download_gallery;
        int icon = R.drawable.ic_cover_download;
        int color = android.R.color.white;
        boolean repair = false;
        switch (state.local) {
            case COMPLETE:
                label = R.string.state_download_complete;
                icon = 0;
                color = R.color.cover_complete;
                break;
            case PARTIAL:
                label = R.string.state_download_partial;
                icon = R.drawable.ic_cover_exclamation_circle;
                color = R.color.cover_partial;
                repair = true;
                break;
            case DAMAGED:
                label = R.string.state_download_damaged;
                icon = R.drawable.ic_cover_exclamation_circle;
                color = R.color.cover_error;
                repair = true;
                break;
            case UNVERIFIED:
                if (state.hasLocalFiles) {
                    label = R.string.state_download_unverified;
                    icon = R.drawable.ic_cover_question_circle;
                    color = R.color.cover_unknown;
                }
                break;
        }
        int fileLabel = label;
        boolean allowRepair = repair;
        downloadProgress.setVisibility(View.GONE);
        localFiles.setOnLongClickListener(null);
        localFiles.setLongClickable(false);
        if (task != null) {
            GalleryDownloaderV2 downloader = task;
            label = GalleryCardActions.taskLabel(downloader);
            switch (downloader.getStatus()) {
                case DOWNLOADING:
                    color = R.color.cover_downloading;
                    icon = R.drawable.ic_cover_download;
                    downloadProgress.setProgressCompat(downloader.getPercentage(), false);
                    downloadProgress.setVisibility(View.VISIBLE);
                    break;
                case PAUSED:
                    color = R.color.cover_partial;
                    icon = R.drawable.ic_cover_pause_circle;
                    break;
                case FAILED:
                    color = R.color.cover_error;
                    icon = R.drawable.ic_cover_exclamation_circle;
                    break;
                default:
                    color = R.color.cover_unknown;
                    icon = R.drawable.ic_cover_clock;
            }
            localFiles.setOnClickListener(view -> GalleryCardActions.task(view, downloader));
        } else if (state.hasLocalFiles || state.local == com.theskyc.nreader.files.LocalDownloadState.COMPLETE) {
            localFiles.setOnClickListener(view -> GalleryCardActions.files(item, gallery, fileLabel,
                state.local == com.theskyc.nreader.files.LocalDownloadState.UNVERIFIED
                    ? R.string.state_download_unverified_help : 0,
                allowRepair, () -> binding == renderedBinding, this::refresh));
        } else {
            localFiles.setOnClickListener(view -> {
                localFiles.setEnabled(false);
                GalleryCardActions.download(item, gallery, false, () -> binding == renderedBinding, this::refresh);
            });
            localFiles.setOnLongClickListener(view -> {
                localFiles.setEnabled(false);
                GalleryCardActions.download(item, gallery, true, () -> binding == renderedBinding, this::refresh);
                return true;
            });
        }
        localFiles.setEnabled(gallery != null && (id > 0 || state.hasLocalFiles) || task != null);
        localFiles.setVisibility(View.VISIBLE);
        localFiles.setImageResource(icon);
        tint(localFiles, color);
        String description = task != null && task.isWaitingForRetry()
            ? GalleryCardActions.retryDetail(context, task)
            : task != null && task.getStatus() == GalleryDownloaderV2.Status.DOWNLOADING
                ? task.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP
                    ? context.getString(task.getArchivePhaseLabelResource())
                    : context.getString(R.string.cover_download_running, task.getPercentage())
                : context.getString(label);
        localFiles.setContentDescription(description);
        localFiles.setTooltipText(description);
    }

    private static void tint(ImageView button, int color) {
        ImageViewCompat.setImageTintList(button, ColorStateList.valueOf(button.getContext().getColor(color)));
    }

    @Override
    public void onViewAttachedToWindow(View view) {
        GalleryStateRepository.observe(refresh);
        OnlineFavoriteClient.observe(item.getContext(), onlineStateChanged);
        if (!TagTranslationCatalog.changes().isInitialized()) loadCreditTranslations();
        TagTranslationCatalog.changes().observeForever(creditTranslationsChanged);
        if (task != null) task.addObserver(observer);
        refresh();
    }

    @Override
    public void onViewDetachedFromWindow(View view) {
        binding++;
        request++;
        favoritePending = false;
        onlineFavoritePending = false;
        TagTranslationCatalog.changes().removeObserver(creditTranslationsChanged);
        cancelCreditLookup();
        if (task != null) task.removeObserver(observer);
        main.removeCallbacksAndMessages(null);
        GalleryStateRepository.removeObserver(refresh);
        OnlineFavoriteClient.removeObserver(onlineStateChanged);
    }
}
