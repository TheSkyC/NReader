package com.theskyc.nreader;

import android.app.Dialog;
import android.text.BidiFormatter;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.radiobutton.MaterialRadioButton;
import com.google.android.material.textfield.TextInputLayout;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.components.TagSuggestion;
import com.theskyc.nreader.async.database.BlockingRules;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.utility.LogUtility;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Consumer;

final class BlockingRuleDialogs {
    private static final long SEARCH_DELAY_MS = 180L;
    private static final BlockingRules.Action[] TAG_ACTIONS = {
        BlockingRules.Action.BLUR, BlockingRules.Action.HIDE, BlockingRules.Action.QUERY
    };
    private static final BlockingRules.Action[] KEYWORD_ACTIONS = {
        BlockingRules.Action.BLUR, BlockingRules.Action.HIDE
    };

    private final BlockingRulesActivity activity;
    private final ExecutorService reads;
    private Dialog dialog;

    BlockingRuleDialogs(BlockingRulesActivity activity, ExecutorService reads) {
        this.activity = activity;
        this.reads = reads;
    }

    void add() {
        show(builder().setTitle(R.string.blocking_rules_add)
            .setItems(new CharSequence[]{activity.getText(R.string.blocking_rules_tag),
                activity.getText(R.string.blocking_rules_keyword)},
                (choice, index) -> {
                    if (index == 0) pickTag();
                    else editKeyword(null, BlockingRules.Action.BLUR);
                })
            .setNegativeButton(R.string.cancel, null));
    }

    void edit(BlockingRulesActivity.Row row, @Nullable String identity) {
        BlockingRules.Rule rule = row.rule;
        if (rule.tag == null) {
            editKeyword(rule.keyword, rule.deviceAction);
        } else if (rule.accountAction == null || identity == null) {
            editDeviceTag(rule.tag, row.label, rule.deviceAction);
        } else if (rule.deviceAction == null) {
            editAccountTag(rule, row.label, identity);
        } else {
            long generation = AuthStore.identityGeneration();
            show(builder().setTitle(row.label)
                .setItems(new CharSequence[]{
                    activity.getString(R.string.blocking_rules_source_action, activity.getText(R.string.blocking_rules_device),
                        activity.getText(BlockingRulesActivity.actionLabel(rule.deviceAction))),
                    activity.getString(R.string.blocking_rules_source_action, activity.getText(R.string.blocking_rules_account),
                        activity.getText(BlockingRulesActivity.actionLabel(rule.accountAction)))
                }, (choice, which) -> {
                    if (!isCurrentAccount(identity, generation)) {
                        activity.showWriteFailure();
                    } else if (which == 0) {
                        editDeviceTag(rule.tag, row.label, rule.deviceAction);
                    } else {
                        editAccountTag(rule, row.label, identity);
                    }
                }).setNegativeButton(R.string.cancel, null));
        }
    }

    void editDeviceTag(Tag tag, String label, @Nullable BlockingRules.Action current) {
        LinearLayout content = column();
        addDescription(content, R.string.blocking_rules_device);
        RadioGroup choices = addActions(content, TAG_ACTIONS, current == null ? BlockingRules.Action.BLUR : current);
        MaterialAlertDialogBuilder builder = builder().setTitle(label)
            .setView(scroll(content)).setPositiveButton(R.string.blocking_rules_save, null)
            .setNegativeButton(R.string.cancel, null);
        if (current != null) builder.setNeutralButton(R.string.blocking_rules_remove, null);
        AlertDialog editor = show(builder);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view ->
            write(editor, callback -> TagRuleEdits.setBlockingTag(tag, selected(choices), callback)));
        if (current != null) editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
            write(editor, callback -> TagRuleEdits.setBlockingTag(tag, null, callback)));
    }

    private void editAccountTag(BlockingRules.Rule rule, String label, String identity) {
        long generation = AuthStore.identityGeneration();
        LinearLayout content = column();
        addDescription(content, rule.deviceAction == null ? R.string.blocking_rules_account_hint
            : R.string.blocking_rules_account_shadowed);
        RadioGroup choices = addActions(content, TAG_ACTIONS, rule.accountAction);
        MaterialAlertDialogBuilder builder = builder().setTitle(label)
            .setView(scroll(content)).setPositiveButton(R.string.blocking_rules_save, null)
            .setNegativeButton(R.string.cancel, null);
        if (rule.deviceAction == null) builder.setNeutralButton(R.string.blocking_rules_copy, null);
        AlertDialog editor = show(builder);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view ->
            writeAccount(editor, identity, generation, rule.tag, selected(choices), false));
        if (rule.deviceAction == null) editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
            writeAccount(editor, identity, generation, rule.tag, rule.action(), true));
    }

    private void writeAccount(AlertDialog editor, String identity, long generation, Tag tag,
                              BlockingRules.Action action, boolean copy) {
        if (!isCurrentAccount(identity, generation)) {
            editor.dismiss();
            activity.showWriteFailure();
            return;
        }
        write(editor, callback -> TagRuleEdits.setAccountBlockingTag(tag, identity, action, copy, callback));
    }

    private static boolean isCurrentAccount(String identity, long generation) {
        return generation == AuthStore.identityGeneration() && Objects.equals(identity, Login.currentOnlineTagsIdentity());
    }

    private void editKeyword(@Nullable String current, BlockingRules.Action action) {
        View content = activity.getLayoutInflater().inflate(R.layout.dialog_blocking_rule_keyword, null);
        Toolbar toolbar = content.findViewById(R.id.blocking_rule_input_toolbar);
        TextInputLayout field = content.findViewById(R.id.blocking_rule_keyword_field);
        EditText keyword = content.findViewById(R.id.blocking_rule_keyword_input);
        keyword.setFilters(new InputFilter[]{new InputFilter.LengthFilter(BlockingRules.MAX_KEYWORD_LENGTH)});
        if (current != null) keyword.setText(current);
        RadioGroup choices = content.findViewById(R.id.blocking_rule_keyword_actions);
        bindActions(choices, KEYWORD_ACTIONS, action);
        BottomSheetDialog editor = showInputSheet(content, null);
        MenuItem save = toolbar.getMenu().add(R.string.blocking_rules_save);
        save.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS | MenuItem.SHOW_AS_ACTION_WITH_TEXT);
        View remove = content.findViewById(R.id.blocking_rule_keyword_remove);
        Consumer<Boolean> enable = enabled -> {
            save.setEnabled(enabled);
            remove.setEnabled(enabled);
        };
        save.setOnMenuItemClickListener(item -> {
            String value = BlockingRules.normalizeKeyword(keyword.getText().toString());
            if (value == null) field.setError(activity.getText(R.string.blocking_rules_keyword_invalid));
            else write(editor, enable, callback -> TagRuleEdits.setBlockingKeyword(current, value, selected(choices), callback));
            return true;
        });
        onTextChanged(keyword, () -> field.setError(null));
        if (current != null) {
            remove.setVisibility(View.VISIBLE);
            remove.setOnClickListener(view ->
                write(editor, enable, callback -> TagRuleEdits.removeBlockingKeyword(current, callback)));
        }
    }

    private void pickTag() {
        View content = activity.getLayoutInflater().inflate(R.layout.dialog_blocking_rule_tag, null);
        EditText query = content.findViewById(R.id.blocking_rule_tag_query);
        TextView status = content.findViewById(R.id.blocking_rule_tag_status);
        ListView list = content.findViewById(R.id.blocking_rule_tag_results);
        List<TagSuggestion> results = new ArrayList<>();
        ArrayAdapter<String> listAdapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1);
        list.setAdapter(listAdapter);
        BottomSheetDialog picker = showInputSheet(content, query);
        Locale locale = TagLanguage.current(activity);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= results.size()) return;
            TagSuggestion result = results.get(position);
            picker.dismiss();
            activity.editTag(result.getTag(), result.getDisplayName());
        });
        final class Search implements Runnable {
            private Future<?> pending;
            private int generation;

            void clear() {
                generation++;
                query.removeCallbacks(this);
                if (pending != null) pending.cancel(true);
            }

            @Override public void run() {
                String prefix = query.getText().toString().trim();
                int token = generation;
                if (prefix.isEmpty() || !picker.isShowing()) return;
                pending = reads.submit(() -> {
                    try {
                        List<TagSuggestion> matches = Queries.TagTable.getBlockingTagSuggestions(prefix, locale);
                        activity.runOnUiThread(() -> {
                            if (!picker.isShowing() || token != generation) return;
                            results.addAll(matches);
                            for (TagSuggestion match : matches) listAdapter.add(suggestionLabel(match));
                            status.setText(R.string.blocking_rules_no_matches);
                            status.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
                            list.setVisibility(matches.isEmpty() ? View.GONE : View.VISIBLE);
                        });
                    } catch (RuntimeException exception) {
                        LogUtility.w("Unable to find tags for a blocking rule", exception);
                        activity.runOnUiThread(() -> {
                            if (picker.isShowing() && token == generation) {
                                status.setText(R.string.blocking_rules_tag_search_failed);
                            }
                        });
                    }
                });
            }
        }
        Search search = new Search();
        onTextChanged(query, () -> {
            search.clear();
            results.clear();
            listAdapter.clear();
            list.setVisibility(View.GONE);
            boolean blank = query.getText().toString().trim().isEmpty();
            status.setVisibility(blank ? View.GONE : View.VISIBLE);
            status.setText(R.string.blocking_rules_searching_tags);
            if (!blank) query.postDelayed(search, SEARCH_DELAY_MS);
        });
        picker.setOnDismissListener(ignored -> {
            search.clear();
            if (dialog == picker) dialog = null;
        });
    }

    private String suggestionLabel(TagSuggestion suggestion) {
        int type;
        switch (suggestion.getTag().getType().getId()) {
            case 1: type = R.string.parodies; break;
            case 2: type = R.string.characters; break;
            case 4: type = R.string.artists; break;
            case 5: type = R.string.groups; break;
            case 6: type = R.string.blocking_rules_tag_language; break;
            case 7: type = R.string.blocking_rules_tag_category; break;
            default: type = R.string.tags;
        }
        BidiFormatter bidi = BidiFormatter.getInstance(activity.getResources().getConfiguration().getLocales().get(0));
        return activity.getString(R.string.blocking_rules_source_action,
            bidi.unicodeWrap(suggestion.toString()), activity.getText(type));
    }

    static void onTextChanged(EditText input, Runnable action) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) { action.run(); }
            @Override public void afterTextChanged(Editable value) { }
        });
    }

    private BottomSheetDialog showInputSheet(View content, @Nullable EditText initialFocus) {
        dismiss();
        BottomSheetDialog sheet = new BottomSheetDialog(activity);
        sheet.setContentView(content);
        Toolbar toolbar = content.findViewById(R.id.blocking_rule_input_toolbar);
        toolbar.setNavigationOnClickListener(view -> sheet.dismiss());
        sheet.setTitle(toolbar.getTitle());
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        int keyboardState = initialFocus == null ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE;
        sheet.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | keyboardState);
        if (initialFocus == null) content.requestFocus();
        else {
            View container = sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (container != null) {
                ViewGroup.LayoutParams layout = container.getLayoutParams();
                layout.height = ViewGroup.LayoutParams.MATCH_PARENT;
                container.setLayoutParams(layout);
            }
            initialFocus.requestFocus();
        }
        sheet.show();
        track(sheet);
        return sheet;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPaddingRelative(dp(24), dp(12), dp(24), dp(4));
        return column;
    }

    private ScrollView scroll(LinearLayout content) {
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        return scroll;
    }

    private TextView addDescription(LinearLayout content, int textId) {
        TextView description = new TextView(activity);
        description.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        description.setText(textId);
        description.setPadding(0, dp(4), 0, dp(8));
        content.addView(description);
        return description;
    }

    private RadioGroup addActions(LinearLayout content, BlockingRules.Action[] actions, BlockingRules.Action selected) {
        RadioGroup group = new RadioGroup(activity);
        bindActions(group, actions, selected);
        content.addView(group);
        return group;
    }

    private void bindActions(RadioGroup group, BlockingRules.Action[] actions, BlockingRules.Action selected) {
        for (BlockingRules.Action action : actions) {
            MaterialRadioButton option = new MaterialRadioButton(activity);
            option.setId(View.generateViewId());
            option.setTag(action);
            option.setMinHeight(dp(48));
            option.setText(BlockingRulesActivity.actionLabel(action));
            group.addView(option);
            if (action == selected) group.check(option.getId());
        }
    }

    private static BlockingRules.Action selected(RadioGroup group) {
        return (BlockingRules.Action) group.findViewById(group.getCheckedRadioButtonId()).getTag();
    }

    private void write(AlertDialog editor, Consumer<Consumer<TagRuleEdits.Result>> edit) {
        write(editor, enabled -> enableWrites(editor, enabled), edit);
    }

    private void write(Dialog editor, Consumer<Boolean> enable, Consumer<Consumer<TagRuleEdits.Result>> edit) {
        enable.accept(false);
        edit.accept(result -> {
            if (result.outcome == TagRuleEdits.Outcome.SAVED) editor.dismiss();
            else {
                if (editor.isShowing()) enable.accept(true);
                activity.showWriteFailure();
            }
        });
    }

    private static void enableWrites(AlertDialog editor, boolean enabled) {
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(enabled);
        if (editor.getButton(AlertDialog.BUTTON_NEUTRAL) != null)
            editor.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(enabled);
    }

    void dismiss() {
        if (dialog != null) dialog.dismiss();
    }

    private MaterialAlertDialogBuilder builder() {
        return new MaterialAlertDialogBuilder(activity);
    }

    private AlertDialog show(MaterialAlertDialogBuilder builder) {
        dismiss();
        AlertDialog shown = builder.show();
        track(shown);
        return shown;
    }

    private void track(Dialog shown) {
        dialog = shown;
        shown.setOnDismissListener(ignored -> {
            if (dialog == shown) dialog = null;
        });
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
