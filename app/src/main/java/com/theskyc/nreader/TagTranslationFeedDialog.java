// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.DialogInterface;
import android.content.Intent;
import android.text.format.Formatter;
import android.text.util.Linkify;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.async.TagTranslationFeed;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.async.database.TagTranslationManifest;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

final class TagTranslationFeedDialog {
    private static final String[] ZH_HANS_PUBLISHED_SHA256 = {
        "49df957e214c4431f37b14444a52dc924777423f89bd2403005e2e2f4c8c1d64",
        "26e1672781f481fc135dad920766441b7efd53c75295088991c403d3cb9df40f",
        "db521f98cc883d56a144127beb7277fcf7979bde8480e6c0e2032a9e95e490d1",
    };

    private final GeneralActivity activity;
    @Nullable private final Consumer<Throwable> installFailure;
    private TagTranslationFeed activeFeed;
    private AlertDialog dialog;

    TagTranslationFeedDialog(GeneralActivity activity, @Nullable Consumer<Throwable> installFailure) {
        this.activity = activity;
        this.installFailure = installFailure;
    }

    static boolean isAvailable() {
        return !BuildConfig.TAG_TRANSLATION_MANIFEST_URL.isEmpty();
    }

    void browse() {
        if (!isAvailable() || dialog != null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            TagTranslationFeed feed = new TagTranslationFeed(activity.getApplicationContext(),
                BuildConfig.TAG_TRANSLATION_MANIFEST_URL);
            runTask(feed, activity.getText(R.string.tag_translation_online_loading), () -> {
                TagTranslationManifest manifest = feed.readManifest();
                Map<String, Integer> installed = TagTranslationCatalog.installedPacks(Database.getDatabase());
                return manifest.getPacks().values().stream()
                    .filter(pack -> pack.revision > installed.getOrDefault(pack.locale, 0))
                    .sorted(Comparator.comparing(pack -> pack.locale))
                    .collect(Collectors.toList());
            }, packs -> showPacks(feed, packs), this::showBrowseFailure);
        } catch (IOException error) {
            showBrowseFailure(error);
        }
    }

    private void showPacks(TagTranslationFeed feed, List<TagTranslationManifest.Pack> packs) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.tag_translation_browse_online)
            .setNegativeButton(R.string.cancel, null);
        if (packs.isEmpty()) {
            builder.setMessage(R.string.tag_translation_online_empty);
        } else {
            String[] labels = packs.stream().map(this::packLabel).toArray(String[]::new);
            builder.setItems(labels, (selected, which) -> confirmDownload(feed, packs.get(which)));
        }
        show(builder);
    }

    private String packLabel(TagTranslationManifest.Pack pack) {
        String name = TagLanguage.displayName(activity, pack.locale);
        return activity.getString(R.string.tag_translation_pack_item, name, pack.revision);
    }

    private static boolean isPublishedZhHansPack(TagTranslationManifest.Pack pack) {
        if (!"zh-Hans".equals(pack.locale)) return false;
        for (String digest : ZH_HANS_PUBLISHED_SHA256) {
            if (pack.hasPayloadDigest(digest)) return true;
        }
        return false;
    }

    private void confirmDownload(TagTranslationFeed feed, TagTranslationManifest.Pack pack) {
        String label = packLabel(pack);
        String size = Formatter.formatShortFileSize(activity, pack.sizeBytes);
        boolean publishedZhHans = isPublishedZhHansPack(pack);
        boolean officialFeed = feed.isOfficialSource();
        String message;
        if (publishedZhHans) {
            message = activity.getString(R.string.tag_translation_online_confirm_zh_hans, size,
                activity.getString(R.string.tag_translation_feed_notice_url),
                activity.getString(R.string.tag_translation_zh_hans_license_url));
        } else if (officialFeed) {
            message = activity.getString(R.string.tag_translation_online_confirm_with_attribution, size,
                activity.getString(R.string.tag_translation_feed_notice_url));
        } else {
            message = activity.getString(R.string.tag_translation_online_confirm, size);
        }
        AlertDialog confirmation = show(new MaterialAlertDialogBuilder(activity)
            .setTitle(label)
            .setMessage(message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.install, (selected, which) -> runTask(feed,
                activity.getString(R.string.downloading_format, label),
                () -> feed.install(Database.getDatabase(), pack),
                applied -> showFeedback(applied ? R.string.tag_translation_installed : R.string.tag_translation_not_newer,
                    applied ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.NEUTRAL,
                    "translation-install", 4000), this::showInstallFailure)));
        if (publishedZhHans || officialFeed) {
            TextView text = confirmation.findViewById(android.R.id.message);
            if (text != null) Linkify.addLinks(text, Linkify.WEB_URLS);
        }
    }

    private void showBrowseFailure(Throwable error) {
        LogUtility.e("Unable to browse tag translation packs", error);
        show(new MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.tag_translation_browse_online)
            .setMessage(R.string.tag_translation_online_failed)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.retry, (selected, which) -> {
                dismissDialog();
                browse();
            }));
    }

    private void showInstallFailure(Throwable error) {
        LogUtility.e("Unable to install tag translation pack", error);
        if (installFailure != null) {
            installFailure.accept(error);
        } else if (error instanceof TagTranslationCatalog.UnknownTagException) {
            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.tag_translation_packs_title);
            if (BuildConfig.TAG_CATALOG_MANIFEST_URL.isEmpty()) {
                builder.setMessage(R.string.tag_translation_unknown_tags_no_source)
                    .setPositiveButton(android.R.string.ok, null);
            } else {
                builder.setMessage(R.string.tag_translation_unknown_tags)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.tag_catalog_check_updates, (selected, which) ->
                        activity.startActivity(new Intent(activity, SettingsActivity.class)
                            .putExtra(SettingsActivity.EXTRA_CHECK_TAG_CATALOG, true)));
            }
            show(builder);
        } else if (error instanceof TagTranslationCatalog.ChangedDuringImportException) {
            showFeedback(R.string.tag_translation_import_changed, FeedbackMessage.Category.WARNING,
                "translation-import", 5000);
        } else {
            showFeedback(R.string.tag_translation_install_failed, FeedbackMessage.Category.ERROR,
                "translation-import", 5000);
        }
    }

    private void showFeedback(int message, FeedbackMessage.Category category, String key, int duration) {
        FeedbackCenter.show(activity, new FeedbackMessage(activity.getString(message), category,
            category == FeedbackMessage.Category.ERROR
                ? FeedbackMessage.Priority.NORMAL : FeedbackMessage.Priority.ROUTINE,
            key, duration, false, null, null));
    }

    private <T> void runTask(TagTranslationFeed feed, CharSequence message, FeedTask<T> task,
                             Consumer<T> success, Consumer<Throwable> failure) {
        if (activeFeed != null) return;
        activeFeed = feed;
        show(new MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.tag_translation_browse_online)
            .setMessage(message)
            .setView(R.layout.dialog_tag_translation_progress)
            .setNegativeButton(R.string.cancel, (selected, which) -> cancelDialog(selected))
            .setOnCancelListener(this::cancelDialog));
        new Thread(() -> {
            try {
                T result = task.run();
                activity.runOnUiThread(() -> {
                    if (finishTask(feed)) success.accept(result);
                });
            } catch (IOException | RuntimeException error) {
                activity.runOnUiThread(() -> {
                    if (finishTask(feed)) failure.accept(error);
                });
            }
        }, "Tag translation feed").start();
    }

    private boolean finishTask(TagTranslationFeed feed) {
        if (activeFeed != feed) return false;
        activeFeed = null;
        dismissDialog();
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    private void cancelDialog(DialogInterface cancelled) {
        if (dialog == cancelled) close();
    }

    void cancelTask() {
        if (activeFeed == null) return;
        activeFeed.cancel();
        activeFeed = null;
        dismissDialog();
    }

    void close() {
        cancelTask();
        dismissDialog();
    }

    private AlertDialog show(MaterialAlertDialogBuilder builder) {
        dismissDialog();
        AlertDialog next = builder.create();
        dialog = next;
        next.setOnDismissListener(dismissed -> {
            if (dialog == dismissed) dialog = null;
        });
        next.show();
        return next;
    }

    private void dismissDialog() {
        if (dialog == null) return;
        AlertDialog previous = dialog;
        dialog = null;
        previous.dismiss();
    }

    @FunctionalInterface
    private interface FeedTask<T> {
        T run() throws IOException;
    }
}
