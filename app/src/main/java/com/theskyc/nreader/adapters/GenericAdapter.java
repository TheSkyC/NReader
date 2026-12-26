// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.enums.Language;
import com.theskyc.nreader.components.widgets.CustomGridLayoutManager;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LanguageFlag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public abstract class GenericAdapter<T extends GenericGallery> extends RecyclerView.Adapter<GenericAdapter.ViewHolder> implements Filterable {
    final List<T> dataset;
    List<T> filter;
    String lastQuery = "";

    GenericAdapter(List<T> dataset) {
        this.dataset = dataset;
        dataset.sort(Comparator.comparing(GenericGallery::getTitle));
        filter = new ArrayList<>(dataset);
    }

    static void prepareGalleryGrid(RecyclerView recycler) {
        float density = recycler.getResources().getDisplayMetrics().density;
        int padding = Math.round(6 * density);
        recycler.setPadding(padding, padding, padding, padding);
        recycler.setClipToPadding(false);
        if (recycler.getLayoutManager() instanceof CustomGridLayoutManager) {
            ((CustomGridLayoutManager) recycler.getLayoutManager()).setMinimumColumnWidth(Math.round(116 * density));
        }
    }

    static void bindLanguage(ImageView flag, Language language, boolean showFlag) {
        LanguageFlag.bind(flag, language);
        flag.setVisibility(!showFlag ? View.GONE : Global.showTitles() ? View.VISIBLE : View.INVISIBLE);
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recycler) {
        super.onAttachedToRecyclerView(recycler);
        prepareGalleryGrid(recycler);
    }

    @NonNull
    @Override
    public GenericAdapter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new GenericAdapter.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.entry_layout, parent, false));
    }

    @Override
    public int getItemCount() {
        return filter.size();
    }

    @Override
    public Filter getFilter() {
        return new Filter() {
            @Override
            protected FilterResults performFiltering(CharSequence constraint) {
                String query = constraint.toString().toLowerCase(Locale.US);
                if (lastQuery.equals(query)) return null;
                FilterResults results = new FilterResults();
                results.count = filter.size();
                lastQuery = query;
                List<T> filter = new ArrayList<>();
                for (T gallery : dataset)
                    if (gallery.getTitle().toLowerCase(Locale.US).contains(query))
                        filter.add(gallery);
                results.values = filter;
                return results;
            }

            @SuppressWarnings("unchecked")
            @Override
            protected void publishResults(CharSequence constraint, FilterResults results) {
                if (results != null && results.values instanceof List) {
                    for (Object tmp : (List<?>) results.values) {
                        try {
                            //noinspection unused
                            T _tmp = (T) tmp;
                        } catch (ClassCastException ignored) {
                            return;
                        }
                    }
                    filter = (List<T>) results.values;
                    if (filter.size() > results.count)
                        notifyItemRangeInserted(results.count, filter.size() - results.count);
                    else if (filter.size() < results.count)
                        notifyItemRangeRemoved(filter.size(), results.count - filter.size());
                    notifyItemRangeRemoved(filter.size(), results.count);
                    notifyItemRangeChanged(0, filter.size() - 1);
                }
            }
        };
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgView, flag;
        final View overlay;
        final TextView title, pages;
        final View layout;
        final GalleryStateBadge stateBadge;

        ViewHolder(View v) {
            super(v);
            imgView = v.findViewById(R.id.image);
            title = v.findViewById(R.id.title);
            pages = v.findViewById(R.id.pages);
            layout = v.findViewById(R.id.master_layout);
            flag = v.findViewById(R.id.flag);
            overlay = v.findViewById(R.id.overlay);
            stateBadge = new GalleryStateBadge(v);
        }
    }


}
