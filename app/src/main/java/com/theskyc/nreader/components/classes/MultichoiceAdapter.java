package com.theskyc.nreader.components.classes;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;
import com.theskyc.nreader.utility.LogUtility;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public abstract class MultichoiceAdapter<D, T extends RecyclerView.ViewHolder> extends RecyclerView.Adapter<MultichoiceAdapter.MultichoiceViewHolder<T>> {
    private final List<MultichoiceListener> listeners = new ArrayList<>(3);
    private Mode mode = Mode.NORMAL;
    private final SelectionMap map = new SelectionMap();
    private final java.util.Set<MultichoiceViewHolder<T>> attached =
        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private final class SelectionMap extends HashMap<Long, D> {
        @Nullable
        @Override
        public D put(Long key, D value) {
            D res = super.put(key, value);
            if (size() == 1) startSelecting();
            changeSelecting();
            return res;
        }

        @Nullable
        @Override
        public D remove(@Nullable Object key) {
            D res = super.remove(key);
            if (isEmpty()) endSelecting();
            changeSelecting();
            return res;
        }

        @Override
        public void clear() {
            super.clear();
            endSelecting();
            changeSelecting();
        }

        void replaceSelection(Map<Long, D> selection) {
            boolean hadSelection = !isEmpty();
            super.clear();
            super.putAll(selection);
            if (hadSelection && isEmpty()) endSelecting();
            else if (!hadSelection && !isEmpty()) startSelecting();
            changeSelecting();
        }
    }

    public MultichoiceAdapter() {
        setHasStableIds(true);
    }

    private void changeSelecting() {
        for (MultichoiceListener listener : listeners)
            listener.choiceChanged();
    }

    /**
     * Used only to do a put
     */
    protected abstract D getItemAt(int position);

    protected abstract ViewGroup getMaster(T holder);

    protected abstract void defaultMasterAction(int position);

    protected abstract void onBindMultichoiceViewHolder(T holder, int position);

    @NonNull
    protected abstract T onCreateMultichoiceViewHolder(@NonNull ViewGroup parent, int viewType);

    @Override
    public abstract long getItemId(int position);

    private void startSelecting() {
        setMode(Mode.SELECTING);
        for (MultichoiceListener listener : listeners)
            listener.firstChoice();
    }

    private void endSelecting() {
        setMode(Mode.NORMAL);
        for (MultichoiceListener listener : listeners)
            listener.noMoreChoices();
    }

    public void addListener(MultichoiceListener listener) {
        this.listeners.add(listener);
    }

    @NonNull
    @Override
    public final MultichoiceViewHolder<T> onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        T innerLayout = onCreateMultichoiceViewHolder(parent, viewType);
        ViewGroup master = getMaster(innerLayout);
        ConstraintLayout multiLayout = (ConstraintLayout) LayoutInflater.from(parent.getContext()).inflate(R.layout.multichoice_adapter, master, true);
        return new MultichoiceViewHolder<>(multiLayout, innerLayout);
    }

    @Override
    public final void onBindViewHolder(@NonNull MultichoiceViewHolder<T> holder, final int position) {
        boolean isSelected = map.containsKey(getItemId(position));
        View master = getMaster(holder.innerHolder);
        updateLayoutParams(master, holder.censor, isSelected);
        if (master != null) {
            master.setOnClickListener(v -> {
                if (holder.getBindingAdapterPosition() == RecyclerView.NO_POSITION) return;
                switch (mode) {
                    case SELECTING:
                        toggleSelection(holder.getBindingAdapterPosition());
                        break;
                    case NORMAL:
                        defaultMasterAction(holder.getBindingAdapterPosition());
                        break;
                }
            });
            master.setOnLongClickListener(v -> {
                if (holder.getBindingAdapterPosition() == RecyclerView.NO_POSITION) return false;
                map.put(getItemId(holder.getBindingAdapterPosition()), getItemAt(holder.getBindingAdapterPosition()));
                notifyItemChanged(holder.getBindingAdapterPosition());
                return true;
            });
        }
        holder.censor.setVisibility(isSelected ? View.VISIBLE : View.GONE);
        holder.checkmark.setVisibility(isSelected ? View.VISIBLE : View.GONE);
        holder.censor.setClickable(false);
        holder.censor.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        onBindMultichoiceViewHolder(holder.innerHolder, position);
        applySelectionMode(holder);
    }

    private void applySelectionMode(MultichoiceViewHolder<T> holder) {
        View master = getMaster(holder.innerHolder);
        if (master instanceof com.theskyc.nreader.components.views.SelectionCardLayout)
            ((com.theskyc.nreader.components.views.SelectionCardLayout) master).setSelecting(mode == Mode.SELECTING);
        int position = holder.getBindingAdapterPosition();
        master.setSelected(position != RecyclerView.NO_POSITION && map.containsKey(getItemId(position)));
    }

    @Override public void onViewAttachedToWindow(@NonNull MultichoiceViewHolder<T> holder) {
        super.onViewAttachedToWindow(holder);
        attached.add(holder);
        applySelectionMode(holder);
    }

    @Override public void onViewDetachedFromWindow(@NonNull MultichoiceViewHolder<T> holder) {
        attached.remove(holder);
        super.onViewDetachedFromWindow(holder);
    }

    private void updateLayoutParams(View master, View multichoiceHolder, boolean isSelected) {
        if (master == null) return;
        int margin = isSelected ? 8 : 0;
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) master.getLayoutParams();
        params.setMargins(margin, margin, margin, margin);
        master.setLayoutParams(params);

        if (isSelected && multichoiceHolder != null) {
            master.post(() -> {
                ViewGroup.LayoutParams multiParam = multichoiceHolder.getLayoutParams();
                multiParam.width = master.getWidth();
                multiParam.height = master.getHeight();
                LogUtility.d("Multiparam: " + multiParam.width + ", " + multiParam.height);
                multichoiceHolder.setLayoutParams(multiParam);
            });
        }
    }

    private void toggleSelection(int position) {
        if (position < 0 || position >= getItemCount()) return;
        long id = getItemId(position);
        if (map.containsKey(id))
            map.remove(id);
        else
            map.put(id, getItemAt(position));
        notifyItemChanged(position);
    }

    public Mode getMode() {
        return mode;
    }

    private void setMode(Mode mode) {
        if (this.mode == mode) return;
        this.mode = mode;
        for (MultichoiceViewHolder<T> holder : attached) applySelectionMode(holder);
        notifyItemRangeChanged(0, getItemCount());
    }

    public void selectAll() {
        final int count = getItemCount();
        for (int i = 0; i < count; i++)
            map.put(getItemId(i), getItemAt(i));
        notifyItemRangeChanged(0, count);
    }

    public Collection<D> getSelected() {
        return map.values();
    }

    protected void replaceSelection(Map<Long, D> selection) {
        map.replaceSelection(selection);
    }

    public void deselectAll() {
        map.clear();
        notifyItemRangeChanged(0, getItemCount());
    }

    public enum Mode {NORMAL, SELECTING}

    public interface MultichoiceListener {
        void firstChoice();

        void noMoreChoices();

        void choiceChanged();
    }

    public static class DefaultMultichoiceListener implements MultichoiceListener {

        @Override
        public void firstChoice() {

        }

        @Override
        public void noMoreChoices() {

        }

        @Override
        public void choiceChanged() {

        }
    }

    public static class MultichoiceViewHolder<T extends RecyclerView.ViewHolder> extends RecyclerView.ViewHolder {
        final T innerHolder;
        final View censor;
        final ImageView checkmark;

        public MultichoiceViewHolder(@NonNull ConstraintLayout multichoiceHolder, T holder) {
            super(holder.itemView);
            this.innerHolder = holder;
            this.censor = multichoiceHolder.findViewById(R.id.censor);
            this.checkmark = multichoiceHolder.findViewById(R.id.checkmark);
        }
    }

}
