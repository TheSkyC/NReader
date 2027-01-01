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
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.IntentCompat;
import androidx.core.text.BidiFormatter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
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
import com.theskyc.nreader.utility.LocalizedDateTime;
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
    private TextView syncStatus;
    private TextView empty;
    private MaterialButton sync;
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
    private boolean syncStarting;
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
        syncStatus = findViewById(R.id.blocking_rules_sync_status);
        sync = findViewById(R.id.blocking_rules_sync);
        empty = findViewById(R.id.blocking_rules_empty);
        dialogs = new BlockingRuleDialogs(this, READS);
        RecyclerView list = findViewById(R.id.blocking_rules_list);
        adapter = new RulesAdapter();
        adapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);

        if (state != null) sources.check(state.getInt(STATE_SOURCE, R.id.blocking_rules_all));
        pendingTag = state == null ? IntentCompat.getParcelableExtra(getIntent(), EXTRA_TAG, Tag.class)
            : androidx.core.os.BundleCompat.getParcelable(state, STATE_PENDING_TAG, Tag.class);
        BlockingRuleDialogs.onTextChanged(search, this::renderRows);
        sources.setOnCheckedStateChangeListener((group, checkedIds) -> renderRows());
        sync.setOnClickListener(view -> syncAccount());
        TagRuleEdits.changes().observe(this, ignored -> refresh());
        TagTranslationCatalog.changes().observe(this, ignored -> reload());
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        AuthStore.observeIdentityChanges(accountObserver);
        Login.observeOnlineTags(accountObserver);
        refresh();
    }

    @Override protected void onStop() {
        started = false;
        AuthStore.removeIdentityObserver(accountObserver);
        Login.removeOnlineTagsObserver(accountObserver);
        if (read != null) read.cancel(true);
        dialogs.dismiss();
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
        if (item.getItemId() == R.id.blocking_rules_add) {
            dialogs.add();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void refresh() {
        if (!started) return;
        long generation = AuthStore.identityGeneration();
        long revision = Login.currentOnlineTagsRevision();
        long rulesRevision = TagRuleEdits.revision();
        if (generation != accountGeneration || revision != accountRevision) {
            if (generation != accountGeneration) dialogs.dismiss();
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
        renderSync();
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

    private void renderSync() {
        String identity = AuthStore.activeIdentity(this);
        if (identity == null) {
            syncStarting = false;
            syncStatus.setText(R.string.blocking_rules_sign_in);
            sync.setText(R.string.account_sign_in);
            sync.setEnabled(AuthStore.identityGeneration() >= 0);
            return;
        }
        Login.BlacklistSyncStatus state = Login.blacklistSyncStatus();
        AccountVault.Account account = AccountRuntime.activeAccount();
        String name = account == null ? null : account.username;
        if (TextUtils.isEmpty(name) && Login.getUser() != null) name = Login.getUser().getUsername();
        String heading = TextUtils.isEmpty(name) ? getString(R.string.blocking_rules_account)
            : BidiFormatter.getInstance().unicodeWrap(name);
        CharSequence detail;
        if (syncStarting || state.refreshing) detail = getText(R.string.blocking_rules_syncing);
        else if (state.failed) detail = getText(R.string.blocking_rules_sync_failed);
        else if (state.lastSync == 0) detail = getText(R.string.blocking_rules_never_synced);
        else detail = getString(R.string.blocking_rules_synced, LocalizedDateTime.formatDeadline(this, state.lastSync));
        if (!Login.isAccountTagEnabled()) {
            detail = TextUtils.concat(detail, "\n", getText(R.string.blocking_rules_account_disabled));
        }
        syncStatus.setText(TextUtils.concat(heading, "\n", detail));
        sync.setText(state.failed ? R.string.retry : R.string.blocking_rules_sync);
        sync.setEnabled(!syncStarting && !state.refreshing && !Login.isOnlineTagMutationPending());
    }

    private void syncAccount() {
        String identity = AuthStore.activeIdentity(this);
        if (identity == null) {
            startActivity(new Intent(this, AccountsActivity.class));
            return;
        }
        syncStarting = true;
        renderSync();
        new LoadTags(this, identity, AuthStore.identityGeneration(), Login.onlineTagsRestoreGeneration(),
            (successful, rateLimit) -> runOnUiThread(() -> {
                syncStarting = false;
                refresh();
            })).start();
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
                    return first.label.equals(second.label) && first.rule.deviceAction == second.rule.deviceAction
                        && first.rule.accountAction == second.rule.accountAction;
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
            holder.action.setText(actionLabel(row.rule.action()));
            boolean account = row.rule.accountAction != null;
            int origin = account ? (row.rule.deviceAction == null ? R.string.blocking_rules_account
                : R.string.blocking_rules_both) : (row.rule.keyword == null ? R.string.blocking_rules_device
                : R.string.blocking_rules_keyword_origin);
            holder.origin.setText(origin);
            holder.origin.setCompoundDrawablesRelativeWithIntrinsicBounds(
                account ? R.drawable.ic_toolbar_globe : 0, 0, 0, 0);
            holder.itemView.setOnClickListener(view -> {
                if (row.rule.tag == null) dialogs.edit(row, null);
                else editTag(row.rule.tag, row.label);
            });
        }
    }

    private static final class RuleHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView action;
        final TextView origin;

        RuleHolder(View item) {
            super(item);
            title = item.findViewById(R.id.blocking_rule_name);
            action = item.findViewById(R.id.blocking_rule_action);
            origin = item.findViewById(R.id.blocking_rule_origin);
        }
    }
}
