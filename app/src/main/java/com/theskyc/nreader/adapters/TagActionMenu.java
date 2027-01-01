package com.theskyc.nreader.adapters;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.BlockingRulesActivity;
import com.theskyc.nreader.CopyToClipboardActivity;
import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.OnlineTagClient;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.ContextActionMenu;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagV2;
import com.theskyc.nreader.ui.TagLabel;
import com.theskyc.nreader.utility.LocalizedDateTime;
import com.theskyc.nreader.utility.LogUtility;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Keeps persistent local rules and account blocking separate from browsing. */
public final class TagActionMenu {
    private static final ExecutorService READS = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private View anchor;
    private final Tag tag;
    private final CharSequence title;
    private final String identity;
    private final long accountGeneration;
    private final long restoreGeneration;
    private ContextActionSheet sheet;
    private Future<?> read;
    private LoadTags onlineRead;

    private TagActionMenu(View anchor, Tag tag, @Nullable String translation) {
        clear(anchor);
        this.anchor = anchor;
        this.tag = new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), TagStatus.DEFAULT);
        String canonical = TextUtils.isEmpty(tag.getName()) ? Integer.toString(tag.getId()) : tag.getName();
        title = TagLabel.formatActionTitle(anchor, canonical, translation);
        identity = AuthStore.activeIdentity(anchor.getContext());
        accountGeneration = AuthStore.identityGeneration();
        restoreGeneration = Login.onlineTagsRestoreGeneration();
        anchor.setTag(R.id.contextual_tag_owner, this);
    }

    static void clear(View anchor) {
        ContextActionMenu.clear(anchor);
        Object owner = anchor.getTag(R.id.contextual_tag_owner);
        if (owner instanceof TagActionMenu) ((TagActionMenu) owner).close();
        anchor.setTag(R.id.contextual_tag_owner, null);
    }

    static void bind(View anchor, Tag tag, @Nullable String translation, boolean managed, boolean onlineOnly) {
        clear(anchor);
        ContextActionMenu.bindLongPress(anchor, R.string.context_tag_actions,
            (view, touchX) -> show(view, tag, translation, managed, onlineOnly));
    }

    static void show(View anchor, Tag tag, @Nullable String translation, boolean managed, boolean onlineOnly) {
        TagActionMenu owner = new TagActionMenu(anchor, tag, translation);
        ContextActionMenu menu = new ContextActionMenu(anchor, owner.title)
            .action(R.string.context_copy_tag, () -> {
                CopyToClipboardActivity.copyTextToClipboard(anchor.getContext(), owner.tag.getName());
                FeedbackCenter.show(ContextActionSheet.activity(anchor.getContext()),
                    new FeedbackMessage(anchor.getResources().getString(R.string.copied_to_clipboard),
                        FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.ROUTINE,
                        "clipboard-copy", 2800, false, null, null));
            });
        if (managed) menu.action(R.string.context_view_results, () -> viewResults(anchor, owner.tag));
        if (!onlineOnly) menu.action(R.string.context_local_rule, owner::showRule);
        if (tag.getId() > 0) menu.action(R.string.blocking_rules_title,
            () -> anchor.getContext().startActivity(BlockingRulesActivity.intent(anchor.getContext(), owner.tag)));
        if (owner.identity != null && tag.getId() > 0)
            menu.action(onlineOnly ? R.string.context_unblock_tag : R.string.context_online_blocklist,
                () -> owner.showOnline(onlineOnly));
        menu.show();
    }

    static void editRule(View anchor, Tag tag, @Nullable String translation) {
        new TagActionMenu(anchor, tag, translation).showRule();
    }

    public static void editPreference(View anchor, Tag tag) {
        TagActionMenu owner = new TagActionMenu(anchor, tag, null);
        ContextActionSheet editor = owner.createSheet(anchor.getResources().getText(R.string.update_tag_status));
        owner.showRule(editor, owner.title, new TagStatus[]{TagStatus.DEFAULT, TagStatus.ACCEPTED, TagStatus.AVOIDED},
            new int[]{R.string.tag_preference_default, R.string.tag_preference_accept, R.string.tag_preference_ignore}, false);
    }

    static void viewResults(View anchor, Tag tag) {
        tag = new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), TagStatus.DEFAULT);
        TagV2.recordRecentTag(anchor.getContext(), tag);
        Intent intent = new Intent(anchor.getContext(), MainActivity.class);
        intent.putExtra(anchor.getContext().getPackageName() + ".TAG", tag);
        intent.putExtra(anchor.getContext().getPackageName() + ".ISBYTAG", true);
        anchor.getContext().startActivity(intent);
    }

    private void close() {
        if (sheet != null) sheet.dismiss();
        cancelReads();
    }

    private void cancelReads() {
        if (read != null) read.cancel(true);
        if (onlineRead != null) onlineRead.cancelRequest();
    }

    private ContextActionSheet createSheet() {
        return createSheet(title);
    }

    private ContextActionSheet createSheet(CharSequence heading) {
        close();
        ContextActionSheet created = new ContextActionSheet(anchor, heading);
        sheet = created;
        created.onClosed(this::cancelReads);
        return created;
    }

    private boolean current(ContextActionSheet currentSheet) {
        return sheet == currentSheet && currentSheet.isShowing()
            && anchor.getTag(R.id.contextual_tag_owner) == this;
    }

    private void showRule() {
        TagStatus[] statuses = {TagStatus.ACCEPTED, TagStatus.AVOIDED, TagStatus.DEFAULT};
        int[] labels = {R.string.tag_rule_accepted, R.string.tag_rule_avoided, R.string.context_clear_rule};
        showRule(createSheet(), anchor.getResources().getText(R.string.context_local_rule), statuses, labels, true);
    }

    private void showRule(ContextActionSheet editor, CharSequence detail, TagStatus[] statuses, int[] labels,
                          boolean enforceLimit) {
        MaterialButton[] choices = new MaterialButton[statuses.length];
        MaterialButton retry = editor.action(R.string.retry, () -> { });
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(view -> loadRule(editor, detail, choices, statuses, retry));
        int[][] states = {{android.R.attr.state_checked}, {}};
        ColorStateList background = new ColorStateList(states, new int[]{
            MaterialColors.getColor(anchor, com.google.android.material.R.attr.colorSecondaryContainer),
            Color.TRANSPARENT
        });
        ColorStateList foreground = new ColorStateList(states, new int[]{
            MaterialColors.getColor(anchor, com.google.android.material.R.attr.colorOnSecondaryContainer),
            MaterialColors.getColor(anchor, androidx.appcompat.R.attr.colorPrimary)
        });
        for (int index = 0; index < statuses.length; index++) {
            final TagStatus desired = statuses[index];
            choices[index] = editor.action(labels[index], () -> {
                for (MaterialButton choice : choices) choice.setEnabled(false);
                retry.setEnabled(false);
                editor.detail(R.string.context_working);
                TagRuleEdits.set(tag, desired, enforceLimit, restoreGeneration, result -> {
                    if (!current(editor)) return;
                    retry.setEnabled(true);
                    if (result.outcome == TagRuleEdits.Outcome.SAVED) {
                        showRuleState(editor, detail, choices, statuses, result.status);
                    } else {
                        for (MaterialButton choice : choices) choice.setEnabled(true);
                        editor.detail(result.outcome == TagRuleEdits.Outcome.LIMIT_REACHED
                            ? anchor.getResources().getQuantityString(R.plurals.tags_max_reached, TagV2.MAXTAGS, TagV2.MAXTAGS)
                            : anchor.getResources().getString(R.string.local_tag_rule_save_error));
                    }
                });
            });
            choices[index].setBackgroundTintList(background);
            choices[index].setTextColor(foreground);
            choices[index].setCheckable(true);
            choices[index].setToggleCheckedStateOnClick(false);
            choices[index].setEnabled(false);
        }
        editor.show();
        loadRule(editor, detail, choices, statuses, retry);
    }

    private void loadRule(ContextActionSheet editor, CharSequence detail, MaterialButton[] choices,
                          TagStatus[] statuses, MaterialButton retry) {
        editor.detail(R.string.context_working);
        retry.setEnabled(false);
        for (MaterialButton choice : choices) choice.setEnabled(false);
        read = READS.submit(() -> {
            try {
                TagStatus stored = TagRuleEdits.readStoredStatus(tag);
                MAIN.post(() -> {
                    if (!current(editor)) return;
                    retry.setEnabled(true);
                    if (restoreGeneration != Login.onlineTagsRestoreGeneration() || Login.isRestoringTagData()) {
                        editor.detail(R.string.context_state_failed);
                        return;
                    }
                    retry.setVisibility(View.GONE);
                    showRuleState(editor, detail, choices, statuses, stored);
                });
            } catch (RuntimeException error) {
                LogUtility.w("Unable to read contextual tag rule", error);
                MAIN.post(() -> {
                    if (current(editor)) {
                        retry.setEnabled(true);
                        retry.setVisibility(View.VISIBLE);
                        editor.detail(R.string.context_state_failed);
                    }
                });
            }
        });
    }

    private static void showRuleState(ContextActionSheet editor, CharSequence detail, MaterialButton[] choices,
                                      TagStatus[] statuses, TagStatus stored) {
        editor.detail(detail);
        for (int index = 0; index < choices.length; index++) {
            choices[index].setEnabled(true);
            choices[index].setChecked(statuses[index] == stored);
        }
    }

    private void showOnline(boolean allowRemoval) {
        ContextActionSheet manager = createSheet();
        MaterialButton action = manager.action(R.string.online_blacklist_refresh, () -> { });
        manager.show();
        loadOnline(manager, action, allowRemoval, true);
    }

    private void loadOnline(ContextActionSheet manager, MaterialButton action, boolean allowRemoval, boolean refresh) {
        action.setEnabled(false);
        manager.detail(R.string.online_blacklist_loading);
        if (!OnlineTagClient.isCurrent(anchor.getContext(), identity, accountGeneration, restoreGeneration)) {
            manager.detail(R.string.context_account_changed);
            return;
        }
        read = READS.submit(() -> {
            boolean found = false;
            boolean resolved = false;
            try {
                long revision = Login.currentOnlineTagsRevision();
                found = revision >= 0 && Queries.TagTable.isBlackListed(tag);
                resolved = revision >= 0 && revision == Login.currentOnlineTagsRevision();
            } catch (RuntimeException error) {
                LogUtility.w("Unable to read contextual online tag state", error);
            }
            final boolean blocked = found;
            final boolean ready = resolved;
            MAIN.post(() -> {
                if (!current(manager)) return;
                if (!OnlineTagClient.isCurrent(anchor.getContext(), identity, accountGeneration, restoreGeneration)) {
                    manager.detail(R.string.context_account_changed);
                    return;
                }
                if (!ready && refresh) {
                    onlineRead = new LoadTags(anchor.getContext(), identity, accountGeneration, restoreGeneration,
                        (success, rateLimit) -> MAIN.post(() -> {
                            if (current(manager)) loadOnline(manager, action, allowRemoval, false);
                        }));
                    onlineRead.start();
                } else if (!ready) {
                    manager.detail(R.string.online_blacklist_load_error);
                    action.setText(R.string.online_blacklist_refresh);
                    action.setEnabled(true);
                    action.setOnClickListener(view -> loadOnline(manager, action, allowRemoval, true));
                } else {
                    manager.detail(blocked ? R.string.tag_rule_online_blocked : R.string.context_online_blocklist);
                    action.setText(blocked ? R.string.context_unblock_tag : R.string.context_block_tag);
                    action.setEnabled(allowRemoval ? blocked : !blocked);
                    action.setOnClickListener(view -> confirmOnline(!blocked));
                }
            });
        });
    }

    private void confirmOnline(boolean blocked) {
        View originalAnchor = anchor;
        android.app.Activity host = ContextActionSheet.activity(anchor.getContext());
        if (host == null || host.isFinishing() || host.isDestroyed()) return;
        close();
        originalAnchor.setTag(R.id.contextual_tag_owner, null);
        anchor = host.findViewById(android.R.id.content);
        clear(anchor);
        anchor.setTag(R.id.contextual_tag_owner, this);
        ContextActionSheet confirmation = createSheet();
        confirmation.onClosed(() -> {
            cancelReads();
            if (originalAnchor.isAttachedToWindow()) originalAnchor.requestFocus();
        });
        confirmation.detail(blocked ? R.string.context_block_tag : R.string.context_unblock_tag);
        MaterialButton confirm = confirmation.action(R.string.yes, () -> { });
        confirmation.action(R.string.cancel, confirmation::dismiss);
        confirm.setOnClickListener(view -> {
            confirm.setEnabled(false);
            confirmation.detail(R.string.context_working);
            OnlineTagClient.set(anchor.getContext(), tag, blocked, identity, accountGeneration, restoreGeneration,
                (saved, superseded, retryAfterMillis) -> {
                    if (!current(confirmation)) return;
                    if (saved) { confirmation.dismiss(); return; }
                    confirm.setEnabled(!superseded);
                    if (!superseded) {
                        confirm.setText(R.string.online_blacklist_refresh);
                        confirm.setOnClickListener(retry -> showOnline(!blocked));
                    }
                    if (superseded) confirmation.detail(R.string.context_account_changed);
                    else if (retryAfterMillis > 0 && retryAfterMillis <= 7L * 24 * 60 * 60 * 1000)
                        confirmation.detail(anchor.getResources().getString(R.string.api_rate_limited_until,
                            LocalizedDateTime.formatDeadline(anchor.getContext(),
                                System.currentTimeMillis() + retryAfterMillis)));
                    else confirmation.detail(retryAfterMillis >= 0 ? R.string.api_rate_limited
                        : R.string.online_blacklist_update_error);
                });
        });
        confirmation.show();
    }
}
