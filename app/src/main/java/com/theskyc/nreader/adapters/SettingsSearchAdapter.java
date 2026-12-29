package com.theskyc.nreader.adapters;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.theskyc.nreader.R;
import com.theskyc.nreader.settings.search.SettingsSearchCatalog;
import com.theskyc.nreader.settings.search.SettingsSearchIndex;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public final class SettingsSearchAdapter extends ListAdapter<SettingsSearchAdapter.Row, RecyclerView.ViewHolder> {
    private static final int HEADING = 0;
    private static final int RESULT = 1;
    private final Consumer<SettingsSearchCatalog.Entry> openResult;

    static final class Row {
        @Nullable final SettingsSearchIndex.Match match;
        final boolean first;
        final boolean last;

        Row(@Nullable SettingsSearchIndex.Match match, boolean first, boolean last) {
            this.match = match;
            this.first = first;
            this.last = last;
        }

        String id() {
            return match == null ? ":related" : match.entry.id();
        }
    }

    private static final DiffUtil.ItemCallback<Row> DIFF = new DiffUtil.ItemCallback<>() {
        @Override public boolean areItemsTheSame(@NonNull Row oldRow, @NonNull Row newRow) {
            return oldRow.id().equals(newRow.id());
        }

        @Override public boolean areContentsTheSame(@NonNull Row oldRow, @NonNull Row newRow) {
            return oldRow.match == newRow.match && oldRow.first == newRow.first && oldRow.last == newRow.last;
        }
    };

    public SettingsSearchAdapter(Consumer<SettingsSearchCatalog.Entry> openResult) {
        super(DIFF);
        this.openResult = openResult;
    }

    public void show(List<SettingsSearchIndex.Match> matches, Runnable shown) {
        List<Row> rows = new ArrayList<>();
        for (int index = 0; index < matches.size(); index++) {
            SettingsSearchIndex.Match match = matches.get(index);
            SettingsSearchIndex.Match previous = index > 0 ? matches.get(index - 1) : null;
            SettingsSearchIndex.Match next = index + 1 < matches.size() ? matches.get(index + 1) : null;
            if (previous != null && !previous.related && match.related) rows.add(new Row(null, true, true));
            rows.add(new Row(match, !samePage(previous, match), !samePage(match, next)));
        }
        submitList(rows, shown);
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
        return getItem(position).match == null ? HEADING : RESULT;
    }

    @NonNull @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == HEADING) {
            TextView view = (TextView) inflater.inflate(R.layout.item_settings_search_heading, parent, false);
            view.setText(R.string.settings_search_related);
            ViewCompat.setAccessibilityHeading(view, true);
            return new RecyclerView.ViewHolder(view) {};
        }
        return new ResultHolder(inflater.inflate(R.layout.item_settings_search_result, parent, false));
    }

    @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = getItem(position);
        if (holder instanceof ResultHolder && row.match != null) ((ResultHolder) holder).bind(row, row.match);
    }

    private final class ResultHolder extends RecyclerView.ViewHolder {
        private final ImageView icon;
        private final TextView title;
        private final TextView path;
        private final int accent;
        private final int surface;
        private final float density;

        ResultHolder(View view) {
            super(view);
            icon = view.findViewById(R.id.settings_result_icon);
            title = view.findViewById(R.id.settings_result_title);
            path = view.findViewById(R.id.settings_result_path);
            accent = MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary);
            surface = MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurfaceContainer);
            density = view.getResources().getDisplayMetrics().density;
            view.setFocusable(true);
        }

        void bind(Row row, SettingsSearchIndex.Match match) {
            SettingsSearchCatalog.Entry entry = match.entry;
            icon.setVisibility(entry.icon == 0 ? View.GONE : View.VISIBLE);
            if (entry.icon != 0) icon.setImageResource(entry.icon);
            title.setText(highlight(entry.title, match.titleRanges));
            String subtitle = entry.path.isEmpty() ? entry.summary : entry.path;
            path.setVisibility(subtitle.isEmpty() ? View.GONE : View.VISIBLE);
            path.setText(highlight(subtitle, match.pathRanges));
            itemView.setOnClickListener(view -> openResult.accept(entry));
            float top = row.first ? 16 * density : 0;
            float bottom = row.last ? 16 * density : 0;
            MaterialShapeDrawable shape = new MaterialShapeDrawable(ShapeAppearanceModel.builder()
                .setTopLeftCornerSize(top).setTopRightCornerSize(top)
                .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom).build());
            shape.setFillColor(ColorStateList.valueOf(surface));
            itemView.setBackground(new RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 30)),
                shape, null));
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
