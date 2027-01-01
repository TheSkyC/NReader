package com.theskyc.nreader.adapters;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.text.BidiFormatter;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.widgets.SettingsSearchQueryChips;
import com.theskyc.nreader.settings.search.SettingsSearchCatalog;
import com.theskyc.nreader.settings.search.SettingsSearchHistory.Section;
import com.theskyc.nreader.settings.search.SettingsSearchIndex;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Function;

public final class SettingsSearchAdapter extends ListAdapter<SettingsSearchAdapter.Row, RecyclerView.ViewHolder> {
    private static final int HEADING = 0;
    private static final int RESULT = 1;
    private static final int HISTORY = 2;
    private static final List<Row> EMPTY_ROWS = List.of();
    private final BiConsumer<SettingsSearchCatalog.Entry, String> openResult;
    private final BiConsumer<SettingsSearchCatalog.Entry, String> toggle;
    private final BiPredicate<View, SettingsSearchCatalog.Entry> showActions;
    private final Function<SettingsSearchCatalog.Entry, Boolean> checked;
    private final Function<SettingsSearchCatalog.Entry, CharSequence> value;
    private final HistoryActions historyActions;

    public interface HistoryActions {
        void clear(View button, Section section, boolean confirm);
        void toggleQueryList();
        void replay(String query);
        boolean showQueryActions(View anchor, String query);
    }

    private static final class HistorySection {
        private static final HistorySection PINNED = new HistorySection(null, List.of(), false, false, false);

        @Nullable private final Section section;
        private final List<String> queries;
        private final boolean expanded;
        private final boolean clearExpanded;
        private final boolean allRecentPinned;

        private HistorySection(@Nullable Section section, List<String> queries, boolean expanded, boolean clearExpanded,
                               boolean allRecentPinned) {
            this.section = section;
            this.queries = List.copyOf(queries);
            this.expanded = expanded;
            this.clearExpanded = clearExpanded;
            this.allRecentPinned = allRecentPinned;
        }

        private boolean sameContent(HistorySection other) {
            return section == other.section && queries.equals(other.queries) && expanded == other.expanded
                && clearExpanded == other.clearExpanded && allRecentPinned == other.allRecentPinned;
        }
    }

    static final class Row {
        @Nullable final SettingsSearchIndex.Match match;
        final int heading;
        final boolean first;
        final boolean last;
        @Nullable final Boolean checked;
        @Nullable final CharSequence value;
        @Nullable final String query;
        @Nullable final HistorySection history;

        Row(@Nullable SettingsSearchIndex.Match match, int heading, boolean first, boolean last,
            @Nullable Boolean checked, @Nullable CharSequence value, @Nullable String query,
            @Nullable HistorySection history) {
            this.match = match;
            this.heading = heading;
            this.first = first;
            this.last = last;
            this.checked = checked;
            this.value = value;
            this.query = query;
            this.history = history;
        }

        String id() {
            return match == null ? ":" + heading : match.entry.id();
        }
    }

    private static final DiffUtil.ItemCallback<Row> DIFF = new DiffUtil.ItemCallback<>() {
        @Override public boolean areItemsTheSame(@NonNull Row oldRow, @NonNull Row newRow) {
            return oldRow.id().equals(newRow.id());
        }

        @Override public boolean areContentsTheSame(@NonNull Row oldRow, @NonNull Row newRow) {
            if (oldRow.first != newRow.first || oldRow.last != newRow.last
                || !Objects.equals(oldRow.checked, newRow.checked) || !TextUtils.equals(oldRow.value, newRow.value)) {
                return false;
            }
            if (oldRow.history != null) {
                return newRow.history != null && oldRow.history.sameContent(newRow.history);
            }
            return oldRow.match == null || (newRow.match != null
                && Objects.equals(oldRow.query, newRow.query)
                && oldRow.match.titleRanges.equals(newRow.match.titleRanges)
                && oldRow.match.pathRanges.equals(newRow.match.pathRanges));
        }
    };

    public SettingsSearchAdapter(BiConsumer<SettingsSearchCatalog.Entry, String> openResult,
                                 BiConsumer<SettingsSearchCatalog.Entry, String> toggle,
                                 BiPredicate<View, SettingsSearchCatalog.Entry> showActions,
                                 Function<SettingsSearchCatalog.Entry, Boolean> checked,
                                 Function<SettingsSearchCatalog.Entry, CharSequence> value,
                                 HistoryActions historyActions) {
        super(DIFF);
        this.openResult = openResult;
        this.toggle = toggle;
        this.showActions = showActions;
        this.checked = checked;
        this.value = value;
        this.historyActions = historyActions;
    }

    public void show(List<SettingsSearchIndex.Match> matches, String query, Runnable shown) {
        if (matches.isEmpty()) {
            submitList(EMPTY_ROWS, shown);
            return;
        }
        List<Row> rows = new ArrayList<>();
        append(rows, matches, query);
        submitList(rows, shown);
    }

    public void showHistory(List<String> queries, List<SettingsSearchIndex.Match> pinned,
                            List<SettingsSearchIndex.Match> recent, boolean hasRecent,
                            boolean expanded, @Nullable Section clearSection, Runnable shown) {
        List<Row> rows = new ArrayList<>();
        if (!queries.isEmpty()) {
            rows.add(new Row(null, R.string.settings_search_history, true, true, null, null, null,
                new HistorySection(Section.QUERIES, queries, expanded, clearSection == Section.QUERIES, false)));
        }
        if (!pinned.isEmpty()) {
            rows.add(new Row(null, R.string.settings_search_pinned, true, true, null, null, null, HistorySection.PINNED));
            append(rows, pinned, null);
        }
        if (hasRecent) {
            rows.add(new Row(null, R.string.settings_search_recent, true, true, null, null, null,
                new HistorySection(Section.RECENT, List.of(), false, clearSection == Section.RECENT, recent.isEmpty())));
            append(rows, recent, null);
        }
        submitList(rows.isEmpty() ? EMPTY_ROWS : rows, shown);
    }

    private void append(List<Row> rows, List<SettingsSearchIndex.Match> matches, @Nullable String query) {
        for (int index = 0; index < matches.size(); index++) {
            SettingsSearchIndex.Match match = matches.get(index);
            SettingsSearchIndex.Match previous = index > 0 ? matches.get(index - 1) : null;
            SettingsSearchIndex.Match next = index + 1 < matches.size() ? matches.get(index + 1) : null;
            if (previous != null && !previous.related && match.related) rows.add(heading(R.string.settings_search_related));
            rows.add(new Row(match, 0, !samePage(previous, match), !samePage(match, next),
                query == null ? null : checked.apply(match.entry), query == null ? null : value.apply(match.entry), query, null));
        }
    }

    private static Row heading(int title) {
        return new Row(null, title, true, true, null, null, null, null);
    }

    private static boolean samePage(@Nullable SettingsSearchIndex.Match first, @Nullable SettingsSearchIndex.Match next) {
        return first != null && next != null && first.related == next.related
            && first.entry.source == next.entry.source && Objects.equals(first.entry.screenKey, next.entry.screenKey);
    }

    public String idAt(int position) {
        return getItem(position).id();
    }

    public int positionOf(@Nullable String id) {
        if (id == null) return -1;
        for (int position = 0; position < getItemCount(); position++) {
            if (id.equals(idAt(position))) return position;
        }
        return -1;
    }

    @Override public int getItemViewType(int position) {
        Row row = getItem(position);
        if (row.history != null) return HISTORY;
        return row.match == null ? HEADING : RESULT;
    }

    @NonNull @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == HISTORY) {
            return new HistoryHolder(inflater.inflate(R.layout.item_settings_search_history, parent, false));
        }
        if (viewType == HEADING) {
            return new HeadingHolder(inflater.inflate(R.layout.item_settings_search_heading, parent, false));
        }
        return new ResultHolder(inflater.inflate(R.layout.item_settings_search_result, parent, false));
    }

    @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = getItem(position);
        if (holder instanceof ResultHolder && row.match != null) ((ResultHolder) holder).bind(row, row.match);
        else if (holder instanceof HistoryHolder && row.history != null) ((HistoryHolder) holder).bind(row.heading, row.history);
        else if (holder instanceof HeadingHolder) ((HeadingHolder) holder).bind(row.heading);
    }

    private static final class HeadingHolder extends RecyclerView.ViewHolder {
        private final TextView title;

        HeadingHolder(View view) {
            super(view);
            title = view.findViewById(R.id.settings_results_heading);
            ViewCompat.setAccessibilityHeading(title, true);
        }

        void bind(int heading) {
            title.setText(heading);
        }
    }

    private final class HistoryHolder extends RecyclerView.ViewHolder {
        private final TextView title;
        private final MaterialButton clear;
        private final View allRecentPinned;
        private final SettingsSearchQueryChips chips;
        private final LayoutInflater inflater;
        private final Chip overflow;
        private List<String> queries = List.of();

        HistoryHolder(View view) {
            super(view);
            title = view.findViewById(R.id.settings_history_title);
            clear = view.findViewById(R.id.settings_history_clear);
            allRecentPinned = view.findViewById(R.id.settings_history_all_recent_pinned);
            chips = view.findViewById(R.id.settings_history_chips);
            inflater = LayoutInflater.from(view.getContext());
            overflow = (Chip) inflater.inflate(R.layout.item_settings_search_query, chips, false);
            overflow.setId(R.id.settings_history_overflow);
            overflow.setOnClickListener(ignored -> historyActions.toggleQueryList());
            chips.addView(overflow);
            ViewCompat.setAccessibilityHeading(title, true);
        }

        void bind(int heading, HistorySection section) {
            title.setText(heading);
            bindClear(section.section, section.clearExpanded);
            allRecentPinned.setVisibility(section.allRecentPinned ? View.VISIBLE : View.GONE);
            chips.setVisibility(section.queries.isEmpty() ? View.GONE : View.VISIBLE);
            chips.setExpanded(section.expanded);
            overflow.setText(section.expanded ? R.string.comment_show_less : R.string.comment_show_more);
            if (queries.equals(section.queries)) return;
            queries = section.queries;
            chips.removeAllViews();
            BidiFormatter bidi = BidiFormatter.getInstance(itemView.getResources().getConfiguration().getLocales().get(0));
            for (String query : queries) {
                Chip chip = (Chip) inflater.inflate(R.layout.item_settings_search_query, chips, false);
                chip.setText(bidi.unicodeWrap(query));
                chip.setContentDescription(query);
                chip.setOnClickListener(ignored -> historyActions.replay(query));
                chip.setOnLongClickListener(anchor -> historyActions.showQueryActions(anchor, query));
                ViewCompat.replaceAccessibilityAction(chip, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                    itemView.getResources().getText(R.string.settings_search_remove_query),
                    (anchor, args) -> historyActions.showQueryActions(anchor, query));
                chips.addView(chip);
            }
            chips.addView(overflow);
        }

        private void bindClear(@Nullable Section section, boolean expanded) {
            clear.setVisibility(section == null ? View.GONE : View.VISIBLE);
            if (section == null) {
                clear.setOnClickListener(null);
                TooltipCompat.setTooltipText(clear, null);
                return;
            }
            boolean recent = section == Section.RECENT;
            clear.setOnClickListener(button -> historyActions.clear(button, section, expanded));
            clear.setText(expanded ? itemView.getResources().getText(R.string.settings_search_delete_all) : "");
            clear.setIconPadding(expanded ? Math.round(8 * itemView.getResources().getDisplayMetrics().density) : 0);
            int manageLabel = recent ? R.string.settings_search_manage_recent : R.string.settings_search_manage_history;
            int deleteLabel = recent ? R.string.settings_search_delete_all_recent : R.string.settings_search_delete_all_description;
            CharSequence clearLabel = itemView.getResources().getText(expanded ? deleteLabel : manageLabel);
            clear.setContentDescription(clearLabel);
            TooltipCompat.setTooltipText(clear, expanded ? null : clearLabel);
        }
    }

    private final class ResultHolder extends RecyclerView.ViewHolder {
        private final View action;
        private final ImageView icon;
        private final View arrow;
        private final TextView title;
        private final TextView path;
        private final TextView summary;
        private final MaterialSwitch quickSwitch;
        private final int accent;
        private final int surface;
        private final float density;

        ResultHolder(View view) {
            super(view);
            action = view.findViewById(R.id.settings_result_action);
            icon = view.findViewById(R.id.settings_result_icon);
            arrow = view.findViewById(R.id.settings_result_arrow);
            title = view.findViewById(R.id.settings_result_title);
            path = view.findViewById(R.id.settings_result_path);
            summary = view.findViewById(R.id.settings_result_value);
            quickSwitch = view.findViewById(R.id.settings_result_switch);
            accent = MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary);
            surface = MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurfaceContainer);
            density = view.getResources().getDisplayMetrics().density;
            action.setFocusable(true);
        }

        void bind(Row row, SettingsSearchIndex.Match match) {
            SettingsSearchCatalog.Entry entry = match.entry;
            icon.setVisibility(entry.icon == 0 ? View.GONE : View.VISIBLE);
            if (entry.icon != 0) icon.setImageResource(entry.icon);
            title.setText(highlight(entry.title, match.titleRanges));
            String subtitle = entry.path.isEmpty() ? entry.summary : entry.path;
            path.setVisibility(subtitle.isEmpty() ? View.GONE : View.VISIBLE);
            path.setText(highlight(subtitle, match.pathRanges));
            action.setOnClickListener(view -> openResult.accept(entry, row.query));
            action.setOnLongClickListener(view -> showActions.test(view, entry));
            ViewCompat.replaceAccessibilityAction(action, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                action.getResources().getText(R.string.settings_search_actions), (view, args) -> showActions.test(view, entry));
            boolean editable = row.checked != null;
            arrow.setVisibility(editable ? View.GONE : View.VISIBLE);
            quickSwitch.setVisibility(editable ? View.VISIBLE : View.GONE);
            quickSwitch.setOnClickListener(null);
            if (row.checked != null) {
                quickSwitch.setChecked(row.checked);
                quickSwitch.setContentDescription(entry.title);
                quickSwitch.setOnClickListener(view -> {
                    toggle.accept(entry, row.query);
                    Boolean current = checked.apply(entry);
                    quickSwitch.setChecked(current == null ? row.checked : current);
                });
            }
            summary.setVisibility(TextUtils.isEmpty(row.value) ? View.GONE : View.VISIBLE);
            summary.setText(row.value);
            float top = row.first ? 16 * density : 0;
            float bottom = row.last ? 16 * density : 0;
            ShapeAppearanceModel corners = ShapeAppearanceModel.builder()
                .setTopLeftCornerSize(top).setTopRightCornerSize(top)
                .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom).build();
            MaterialShapeDrawable shape = new MaterialShapeDrawable(corners);
            shape.setFillColor(ColorStateList.valueOf(surface));
            itemView.setBackground(shape);
            action.setBackground(new RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 30)),
                null, new MaterialShapeDrawable(corners)));
            RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) itemView.getLayoutParams();
            params.bottomMargin = Math.round((row.last ? 8 : 1) * density);
            itemView.setLayoutParams(params);
        }

        private CharSequence highlight(String text, List<SettingsSearchIndex.Range> ranges) {
            if (ranges.isEmpty()) return text;
            SpannableString styled = new SpannableString(text);
            for (SettingsSearchIndex.Range range : ranges) {
                styled.setSpan(new ForegroundColorSpan(accent), range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                styled.setSpan(new StyleSpan(Typeface.BOLD), range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return styled;
        }
    }
}
