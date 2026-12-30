// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;
import com.theskyc.nreader.BookmarkActivity;
import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.SearchActivity;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.async.database.SearchPlanStore;
import com.theskyc.nreader.components.classes.SearchHistoryEntry;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.ContextActionMenu;
import com.theskyc.nreader.utility.IntentUtility;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.settings.Login;

import java.util.ArrayList;
import java.util.List;

public class SearchPlanAdapter extends RecyclerView.Adapter<SearchPlanAdapter.Holder> {
    private final BookmarkActivity activity;
    private final List<ContentValues> plans = new ArrayList<>();
    private boolean loadFinished;
    private boolean loadFailed;
    private long loadedGeneration;

    public SearchPlanAdapter(BookmarkActivity activity) {
        this.activity = activity;
        reload();
    }

    private void reload() {
        long generation = Login.onlineTagsRestoreGeneration();
        SearchPlanStore.execute(() -> {
            try {
                List<ContentValues> loaded = SearchPlanStore.list();
                activity.runOnUiThread(() -> {
                    if (!active() || Login.isRestoringTagData()
                        || generation != Login.onlineTagsRestoreGeneration()) return;
                    plans.clear();
                    plans.addAll(loaded);
                    loadedGeneration = generation;
                    loadFinished = true;
                    loadFailed = false;
                    notifyDataSetChanged();
                });
            } catch (RuntimeException exception) {
                activity.runOnUiThread(() -> {
                    if (!active()) return;
                    loadFinished = true;
                    loadFailed = true;
                    notifyDataSetChanged();
                });
                reportError(exception);
            }
        });
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.search_plan_row, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ContentValues plan = plans.get(position);
        long generation = loadedGeneration;
        String name = plan.getAsString("name");
        holder.title.setText(plan.getAsInteger("pinned") == 1
            ? activity.getString(R.string.search_plan_pinned_format, name) : name);
        holder.page.setText(activity.getString(R.string.bookmark_page_format, plan.getAsInteger("page")));
        ContextActionMenu.clear(holder.actions);
        holder.actions.setOnClickListener(view -> showActions(view, plan, generation, null));
        View master = holder.itemView.findViewById(R.id.master_layout);
        master.setOnClickListener(view -> open(plan));
        ContextActionMenu.bindLongPress(master, R.string.options,
            (view, touchX) -> showActions(view, plan, generation, touchX));
    }

    private void open(ContentValues plan) {
        String sort = plan.getAsString("sort");
        int page = plan.getAsInteger("page");
        SearchHistoryEntry search = SearchPlanStore.readStructuredSearch(plan);
        InspectorV3 inspector = search == null ? InspectorV3.savedSearchInspector(activity, plan.getAsString("query"),
            page, SortType.findFromAddition(sort), null) : search.createSavedInspector(activity, page, null);
        Intent intent = new Intent(activity, MainActivity.class);
        intent.putExtra(activity.getPackageName() + ".BYBOOKMARK", true);
        intent.putExtra(activity.getPackageName() + ".INSPECTOR", inspector);
        IntentUtility.startAnotherActivity(activity, intent);
    }

    private void showActions(View anchor, ContentValues plan, long generation, Float touchX) {
        if (generation != Login.onlineTagsRestoreGeneration() || Login.isRestoringTagData()) {
            reportError(new IllegalStateException("Search plan selection predates a restore"));
            reload();
            return;
        }
        boolean pinned = plan.getAsInteger("pinned") == 1;
        new ContextActionMenu(anchor, plan.getAsString("name"), touchX)
            .action(R.string.search_plan_edit, () -> edit(plan, generation))
            .action(R.string.search_open_plan_editor, () -> {
                if (generation != Login.onlineTagsRestoreGeneration() || Login.isRestoringTagData()) return;
                SearchHistoryEntry search = SearchPlanStore.readStructuredSearch(plan);
                activity.startActivity(search == null ? SearchActivity.editorIntent(activity, plan.getAsString("query"),
                    new ArrayList<>(), null, SortType.findFromAddition(plan.getAsString("sort")), false)
                    : search.editorIntent(activity));
            })
            .action(R.string.search_plan_copy, () -> {
                ContentValues copy = new ContentValues(plan);
                copy.remove("id");
                copy.put("pinned", 0);
                mutate(generation, () -> SearchPlanStore.insert(copy) > 0);
            })
            .action(pinned ? R.string.search_plan_unpin : R.string.search_plan_pin,
                () -> mutate(generation, () -> SearchPlanStore.setPinned(plan.getAsLong("id"), !pinned)))
            .action(R.string.search_plan_share, () -> share(plan))
            .action(R.string.delete_search_plan, () ->
                new MaterialAlertDialogBuilder(activity).setMessage(R.string.delete_search_plan_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.delete_search_plan, (ignored, which) ->
                        mutate(generation, () -> SearchPlanStore.delete(plan.getAsLong("id")))).show())
            .show();
    }

    private void edit(ContentValues plan, long generation) {
        View form = LayoutInflater.from(activity).inflate(R.layout.search_plan_editor, null);
        EditText name = form.findViewById(R.id.plan_name);
        EditText query = form.findViewById(R.id.plan_query);
        EditText page = form.findViewById(R.id.plan_page);
        page.setKeyListener(DigitsKeyListener.getInstance("0123456789"
            + activity.getString(R.string.display_integer, 1234567890)));
        page.setRawInputType(InputType.TYPE_CLASS_NUMBER);
        TextInputLayout nameInput = form.findViewById(R.id.plan_name_input);
        TextInputLayout pageInput = form.findViewById(R.id.plan_page_input);
        MaterialAutoCompleteTextView sort = form.findViewById(R.id.plan_sort);
        SortType[] types = SortType.values();
        List<String> labels = new ArrayList<>();
        for (SortType type : types) labels.add(activity.getString(type.getNameId()));
        sort.setSimpleItems(labels.toArray(new String[0]));
        int selectedSort = SortType.findFromAddition(plan.getAsString("sort")).ordinal();
        sort.setText(labels.get(selectedSort), false);
        sort.setTag(types[selectedSort]);
        sort.setOnItemClickListener((parent, itemView, position, id) -> sort.setTag(types[position]));
        name.setText(plan.getAsString("name"));
        SearchHistoryEntry search = SearchPlanStore.readStructuredSearch(plan);
        if (search != null) {
            TextInputLayout queryInput = form.findViewById(R.id.plan_query_input);
            queryInput.setHint(activity.getString(R.string.search_keyword_hint));
        }
        query.setText(search == null ? plan.getAsString("query") : search.getQuery());
        page.setText(activity.getString(R.string.display_integer, plan.getAsInteger("page")));
        AlertDialog dialog = new MaterialAlertDialogBuilder(activity).setTitle(R.string.search_plan_edit)
            .setView(form).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int pageNumber;
            try {
                pageNumber = Integer.parseInt(page.getText().toString());
                if (pageNumber < 1) throw new NumberFormatException();
            } catch (NumberFormatException exception) {
                pageInput.setError(activity.getString(R.string.search_plan_invalid_page));
                return;
            }
            ContentValues changed = new ContentValues(plan);
            long id = changed.getAsLong("id");
            changed.remove("id");
            changed.put("name", name.getText().toString().trim());
            SortType selected = (SortType) sort.getTag();
            if (search == null) {
                changed.put("query", query.getText().toString());
                String addition = selected.getUrlAddition();
                changed.put("sort", addition == null ? "" : addition);
                changed.put("page", pageNumber);
            } else {
                SearchHistoryEntry edited = search.withQueryAndSort(query.getText().toString().trim(), selected);
                SearchPlanStore.setPortableSearch(changed, edited.createSavedInspector(activity, pageNumber, null));
            }
            if (!SearchPlanStore.isValid(changed, false)) {
                nameInput.setError(activity.getString(R.string.search_plan_invalid));
                return;
            }
            view.setEnabled(false);
            SearchPlanStore.execute(() -> {
                try {
                    if (!SearchPlanStore.writeIfCurrent(generation, () -> SearchPlanStore.updateEditable(id, changed)))
                        throw new IllegalStateException("Search plan no longer exists");
                    activity.runOnUiThread(() -> {
                        if (active()) dialog.dismiss();
                    });
                    reload();
                } catch (RuntimeException exception) {
                    activity.runOnUiThread(() -> {
                        if (active()) view.setEnabled(true);
                    });
                    reportError(exception);
                }
            });
        }));
        dialog.show();
    }

    private void share(ContentValues plan) {
        Uri.Builder link = new Uri.Builder().scheme("https").authority("nhentai.net").path("/search/")
            .appendQueryParameter("q", plan.getAsString("query"))
            .appendQueryParameter("page", plan.getAsString("page"));
        String sort = plan.getAsString("sort");
        if (!sort.isEmpty()) link.appendQueryParameter("sort", sort);
        Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, link.build().toString());
        activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.search_plan_share)));
    }

    private interface Mutation { boolean run(); }

    private void mutate(long generation, Mutation mutation) {
        SearchPlanStore.execute(() -> {
            try {
                if (!SearchPlanStore.writeIfCurrent(generation, mutation::run))
                    throw new IllegalStateException("Search plan no longer exists or was restored");
                reload();
            } catch (RuntimeException exception) {
                reportError(exception);
            }
        });
    }

    private boolean active() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    private void reportError(RuntimeException exception) {
        LogUtility.e("Unable to update search plans", exception);
        activity.runOnUiThread(() -> {
            if (active()) FeedbackCenter.show(activity, new FeedbackMessage(
                activity.getString(R.string.search_plan_storage_error), FeedbackMessage.Category.ERROR,
                FeedbackMessage.Priority.NORMAL, "search-plan-storage", 5000, false, null, null));
        });
    }

    @Override
    public int getItemCount() { return plans.size(); }

    public boolean isLoadFinished() { return loadFinished; }

    public boolean hasLoadFailed() { return loadFailed; }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView page;
        final View actions;

        Holder(View view) {
            super(view);
            title = view.findViewById(R.id.title);
            page = view.findViewById(R.id.page);
            actions = view.findViewById(R.id.plan_actions);
        }
    }
}
