package com.theskyc.nreader;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.IntentCompat;
import androidx.core.text.BidiFormatter;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.divider.MaterialDividerItemDecoration;
import com.google.android.material.snackbar.Snackbar;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.async.database.BlockingRules;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.utility.LogUtility;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class BlockingRulesActivity extends GeneralActivity {
    private static final String EXTRA_TAG = "blocking_rule_tag";
    private static final String STATE_SOURCE = "blocking_rule_source";
    private static final String STATE_PENDING_TAG = "blocking_rule_pending_tag";
    private static final ExecutorService READS = Executors.newSingleThreadExecutor();

    private RulesAdapter adapter;
    private EditText search;
    private ChipGroup sources;
    private TextView empty;
    private AlertDialog syncDialog;
    private BlockingRuleDialogs dialogs;
    private List<Row> rows = Collections.emptyList();
    private Future<?> read;
    private int loadSequence;
    private long accountGeneration = Long.MIN_VALUE;
    private long accountRevision = Long.MIN_VALUE;
    private long deviceRevision = Long.MIN_VALUE;
    private boolean started;
    private boolean loading = true;
    private boolean readFailed;
    private long manualSyncGeneration = -1;
    private Tag pendingTag;
    private final Runnable accountObserver = this::refresh;

    public static Intent intent(Context context, @Nullable Tag tag) {
        Intent intent = new Intent(context, BlockingRulesActivity.class);
        return tag == null ? intent : intent.putExtra(EXTRA_TAG, tag);
    }

    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_blocking_rules);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);

        search = findViewById(R.id.blocking_rules_search);
        sources = findViewById(R.id.blocking_rules_sources);
        empty = findViewById(R.id.blocking_rules_empty);
        dialogs = new BlockingRuleDialogs(this, READS);
        RecyclerView list = findViewById(R.id.blocking_rules_list);
        adapter = new RulesAdapter();
        adapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        list.setLayoutManager(new LinearLayoutManager(this));
        MaterialDividerItemDecoration divider = new MaterialDividerItemDecoration(this, RecyclerView.VERTICAL);
        divider.setDividerInsetStartResource(this, R.dimen.activity_horizontal_margin);
        divider.setDividerInsetEndResource(this, R.dimen.activity_horizontal_margin);
        divider.setLastItemDecorated(false);
        list.addItemDecoration(divider);
        list.setAdapter(adapter);

        if (state != null) sources.check(state.getInt(STATE_SOURCE, R.id.blocking_rules_all));
        pendingTag = state == null ? IntentCompat.getParcelableExtra(getIntent(), EXTRA_TAG, Tag.class)
            : androidx.core.os.BundleCompat.getParcelable(state, STATE_PENDING_TAG, Tag.class);
        BlockingRuleDialogs.onTextChanged(search, this::renderRows);
        search.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            endSearchInput();
            return true;
        });
        sources.setOnCheckedStateChangeListener((group, checkedIds) -> renderRows());
        findViewById(R.id.blocking_rules_add).setOnClickListener(view -> {
            endSearchInput();
            dialogs.add();
        });
        TagRuleEdits.changes().observe(this, ignored -> refresh());
        TagTranslationCatalog.changes().observe(this, ignored -> reload());
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        AuthStore.observeIdentityChanges(accountObserver);
        Login.observeOnlineTags(accountObserver);
        Login.observeBlacklistSync(accountObserver);
        refresh();
    }

    @Override protected void onStop() {
        started = false;
        AuthStore.removeIdentityObserver(accountObserver);
        Login.removeOnlineTagsObserver(accountObserver);
        Login.removeBlacklistSyncObserver(accountObserver);
        if (read != null) read.cancel(true);
        dialogs.dismiss();
        if (syncDialog != null) syncDialog.dismiss();
        super.onStop();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SOURCE, sources.getCheckedChipId());
        outState.putParcelable(STATE_PENDING_TAG, pendingTag);
    }

    @Override public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_blocking_rules, menu);
        return true;
    }

    @Override public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        if (item.getItemId() == R.id.blocking_rules_sync) {
            showSyncDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showSyncDialog() {
        endSearchInput();
        String identity = AuthStore.activeIdentity(this);
        long generation = AuthStore.identityGeneration();
        if (generation < 0) return;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.blocking_rules_sync_account)
            .setNegativeButton(android.R.string.cancel, null);
        if (identity == null) {
            builder.setItems(new CharSequence[]{getText(R.string.account_sign_in)},
                (dialog, position) -> startActivity(new Intent(this, AccountsActivity.class)));
        } else {
            AccountVault.Account account = AccountRuntime.activeAccount();
            String name = account == null ? null : account.username;
            if (TextUtils.isEmpty(name) && Login.getUser() != null) name = Login.getUser().getUsername();
            BidiFormatter bidi = BidiFormatter.getInstance(getResources().getConfiguration().getLocales().get(0));
            CharSequence label = TextUtils.isEmpty(name) ? getText(R.string.blocking_rules_account_filter)
                : bidi.unicodeWrap(name);
            builder.setItems(new CharSequence[]{label}, (dialog, position) -> syncAccount(identity, generation));
        }
        AlertDialog dialog = builder.show();
        syncDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (syncDialog == dialog) syncDialog = null;
        });
    }

    private void endSearchInput() {
        if (!search.hasFocus()) return;
        WindowInsetsControllerCompat controller = ViewCompat.getWindowInsetsController(search);
        if (controller != null) controller.hide(WindowInsetsCompat.Type.ime());
        findViewById(R.id.blocking_rules_content).requestFocus();
    }

    private void refresh() {
        if (!started) return;
        long generation = AuthStore.identityGeneration();
        long revision = Login.currentOnlineTagsRevision();
        long rulesRevision = TagRuleEdits.revision();
        if (generation != accountGeneration || revision != accountRevision) {
            if (generation != accountGeneration) {
                dialogs.dismiss();
                if (syncDialog != null) syncDialog.dismiss();
            }
            rows = Collections.emptyList();
            adapter.submitList(null);
        }
        if (generation != accountGeneration || revision != accountRevision || rulesRevision != deviceRevision
            || loading) {
            accountGeneration = generation;
            accountRevision = revision;
            deviceRevision = rulesRevision;
            reload();
        }
        renderRows();
    }

    private void reload() {
        if (!started) return;
        if (read != null) read.cancel(true);
        int sequence = ++loadSequence;
        long generation = accountGeneration;
        long revision = accountRevision;
        long rulesRevision = deviceRevision;
        Tag target = pendingTag;
        String identity = Login.currentOnlineTagsIdentity();
        Locale locale = TagLanguage.current(this);
        loading = true;
        read = READS.submit(() -> {
            try {
                List<BlockingRules.Rule> stored = BlockingRules.read(identity);
                List<Integer> ids = new ArrayList<>();
                for (BlockingRules.Rule rule : stored) if (rule.tag != null) ids.add(rule.tag.getId());
                if (target != null) ids.add(target.getId());
                Map<Integer, String> labels = Queries.TagTable.getDisplayNames(ids, locale);
                List<Row> result = new ArrayList<>(stored.size());
                for (BlockingRules.Rule rule : stored) {
                    result.add(new Row(rule, rule.tag == null ? rule.keyword : label(labels, rule.tag)));
                }
                Collator collator = Collator.getInstance(locale);
                result.sort((first, second) -> collator.compare(first.label, second.label));
                runOnUiThread(() -> applyRows(sequence, generation, revision, rulesRevision, result, labels, false));
            } catch (RuntimeException exception) {
                LogUtility.w("Unable to read blocking rules", exception);
                runOnUiThread(() -> applyRows(sequence, generation, revision, rulesRevision, rows,
                    Collections.emptyMap(), true));
            }
        });
    }

    private void applyRows(int sequence, long generation, long revision, long rulesRevision,
                           List<Row> result, Map<Integer, String> labels, boolean failed) {
        if (!started || sequence != loadSequence) return;
        if (generation != AuthStore.identityGeneration() || revision != Login.currentOnlineTagsRevision()
            || rulesRevision != TagRuleEdits.revision()) {
            refresh();
            return;
        }
        readFailed = failed;
        loading = false;
        rows = result;
        renderRows();
        if (!failed && pendingTag != null) {
            Tag target = pendingTag;
            pendingTag = null;
            editTag(target, label(labels, target));
        }
    }

    void editTag(Tag tag, String label) {
        if (accountGeneration != AuthStore.identityGeneration()
            || accountRevision != Login.currentOnlineTagsRevision() || deviceRevision != TagRuleEdits.revision()) {
            pendingTag = tag;
            refresh();
            return;
        }
        for (Row row : rows) {
            if (row.rule.tag != null && row.rule.tag.getId() == tag.getId()
                && row.rule.tag.getType().equals(tag.getType())) {
                dialogs.edit(row, Login.currentOnlineTagsIdentity());
                return;
            }
        }
        dialogs.editDeviceTag(tag, label, null);
    }

    private static String label(Map<Integer, String> labels, Tag tag) {
        return labels.getOrDefault(tag.getId(), tag.getName());
    }

    private void renderRows() {
        int source = sources.getCheckedChipId();
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<Row> matches = new ArrayList<>();
        for (Row row : rows) {
            if (source == R.id.blocking_rules_device && row.rule.deviceAction == null) continue;
            if (source == R.id.blocking_rules_account && row.rule.accountAction == null) continue;
            if (row.matches(query)) matches.add(row);
        }
        adapter.submitList(matches);
        empty.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
        if (!matches.isEmpty()) return;
        Login.BlacklistSyncStatus status = Login.blacklistSyncStatus();
        int message;
        if (readFailed) message = R.string.blocking_rules_read_failed;
        else if (loading) message = R.string.blocking_rules_loading;
        else if (source == R.id.blocking_rules_account && AuthStore.activeIdentity(this) == null)
            message = R.string.blocking_rules_sign_in;
        else if (source == R.id.blocking_rules_account && status.refreshing && status.lastSync == 0)
            message = R.string.blocking_rules_syncing;
        else if (source == R.id.blocking_rules_account && status.failed && status.lastSync == 0)
            message = R.string.blocking_rules_sync_failed;
        else if (!query.isEmpty()) message = R.string.blocking_rules_no_matches;
        else if (source == R.id.blocking_rules_account) message = R.string.blocking_rules_no_account_rules;
        else message = R.string.blocking_rules_empty;
        empty.setText(message);
    }

    private void syncAccount(String identity, long generation) {
        if (generation != AuthStore.identityGeneration() || !identity.equals(AuthStore.activeIdentity(this))) return;
        if (manualSyncGeneration == generation || Login.blacklistSyncStatus().refreshing) {
            showSyncFeedback(R.string.blocking_rules_syncing);
            return;
        }
        manualSyncGeneration = generation;
        showSyncFeedback(R.string.blocking_rules_syncing);
        new LoadTags(this, identity, generation, Login.onlineTagsRestoreGeneration(),
            (successful, rateLimit) -> runOnUiThread(() -> {
                if (manualSyncGeneration == generation) manualSyncGeneration = -1;
                refresh();
                if (generation == AuthStore.identityGeneration() && identity.equals(AuthStore.activeIdentity(this))) {
                    showSyncFeedback(successful ? R.string.blocking_rules_sync_done : R.string.blocking_rules_sync_failed);
                }
            })).start();
    }

    private void showSyncFeedback(int message) {
        if (started && !isDestroyed() && !isFinishing()) Snackbar.make(findViewById(R.id.blocking_rules_content),
            message, Snackbar.LENGTH_SHORT).setAnchorView(R.id.blocking_rules_add).show();
    }

    void showWriteFailure() {
        if (!isDestroyed() && !isFinishing()) Snackbar.make(findViewById(R.id.blocking_rules_content),
            R.string.blocking_rules_save_failed, Snackbar.LENGTH_LONG).show();
    }

    static int actionLabel(BlockingRules.Action action) {
        switch (action) {
            case QUERY: return R.string.blocking_rules_query;
            case HIDE: return R.string.blocking_rules_hide;
            case BLUR: return R.string.blocking_rules_blur;
            default: throw new IllegalArgumentException("Unrecognized blocking action");
        }
    }

    private static int summaryActionLabel(BlockingRules.Action action) {
        switch (action) {
            case QUERY: return R.string.blocking_rules_summary_query;
            case HIDE: return R.string.blocking_rules_summary_hide;
            case BLUR: return R.string.blocking_rules_summary_blur;
            default: throw new IllegalArgumentException("Unrecognized blocking action");
        }
    }

    static final class Row {
        final BlockingRules.Rule rule;
        final String label;

        Row(BlockingRules.Rule rule, String label) {
            this.rule = rule;
            this.label = label;
        }

        boolean matches(String query) {
            return label.toLowerCase(Locale.ROOT).contains(query)
                || (rule.tag != null && rule.tag.getName().toLowerCase(Locale.ROOT).contains(query));
        }
    }

    private final class RulesAdapter extends ListAdapter<Row, RuleHolder> {
        RulesAdapter() {
            super(new DiffUtil.ItemCallback<>() {
                @Override public boolean areItemsTheSame(@NonNull Row first, @NonNull Row second) {
                    if (first.rule.tag != null && second.rule.tag != null)
                        return first.rule.tag.getId() == second.rule.tag.getId()
                            && first.rule.tag.getType().equals(second.rule.tag.getType());
                    return first.rule.keyword != null && Objects.equals(first.rule.keyword, second.rule.keyword);
                }

                @Override public boolean areContentsTheSame(@NonNull Row first, @NonNull Row second) {
                    return first.label.equals(second.label)
                        && Objects.equals(first.rule.deviceAction, second.rule.deviceAction)
                        && Objects.equals(first.rule.accountAction, second.rule.accountAction);
                }
            });
        }

        @NonNull @Override public RuleHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new RuleHolder(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_blocking_rule, parent, false));
        }

        @Override public void onBindViewHolder(@NonNull RuleHolder holder, int position) {
            Row row = getItem(position);
            holder.title.setText(row.label);
            boolean account = row.rule.accountAction != null;
            int origin = account ? (row.rule.deviceAction == null ? R.string.blocking_rules_account_filter
                : R.string.blocking_rules_both) : (row.rule.keyword == null ? R.string.blocking_rules_device_filter
                : R.string.blocking_rules_keyword_origin);
            holder.summary.setText(getString(R.string.blocking_rules_source_action,
                getText(origin), getText(summaryActionLabel(row.rule.action()))));
            holder.accountIcon.setVisibility(account ? View.VISIBLE : View.GONE);
            holder.itemView.setOnClickListener(view -> {
                endSearchInput();
                if (row.rule.tag == null) dialogs.edit(row, null);
                else editTag(row.rule.tag, row.label);
            });
        }
    }

    private static final class RuleHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView summary;
        final View accountIcon;

        RuleHolder(View item) {
            super(item);
            ViewCompat.setScreenReaderFocusable(item, true);
            title = item.findViewById(R.id.blocking_rule_name);
            summary = item.findViewById(R.id.blocking_rule_summary);
            accountIcon = item.findViewById(R.id.blocking_rule_account_icon);
        }
    }
}
