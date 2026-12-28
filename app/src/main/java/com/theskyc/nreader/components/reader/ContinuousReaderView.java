// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;

public class ContinuousReaderView extends RecyclerView {
    private boolean touchActive;
    private int readerBackground = Color.BLACK;

    public ContinuousReaderView(@NonNull Context context, @Nullable AttributeSet attributes) {
        super(context, attributes);
    }

    public void setPages(@NonNull ContinuousPageAdapter pages, @NonNull Runnable toggleControls) {
        setAdapter(pages.getItemCount() == 0 ? pages : new ConcatAdapter(
            new BoundaryAdapter(ReaderBoundary.START, toggleControls),
            pages,
            new BoundaryAdapter(ReaderBoundary.END, toggleControls)));
    }

    boolean hasBoundaryItems() {
        return getAdapter() instanceof ConcatAdapter;
    }

    @Nullable
    public ContinuousPageAdapter getPageAdapter() {
        Adapter<?> adapter = getAdapter();
        if (adapter instanceof ConcatAdapter) adapter = ((ConcatAdapter) adapter).getAdapters().get(1);
        return adapter instanceof ContinuousPageAdapter ? (ContinuousPageAdapter) adapter : null;
    }

    public void applyReaderBackground(@ColorInt int background) {
        readerBackground = background;
        setBackgroundColor(background);
        for (int index = 0; index < getChildCount(); index++) updateBoundaryColor(getChildAt(index));
    }

    @Override
    public void onChildAttachedToWindow(@NonNull View child) {
        super.onChildAttachedToWindow(child);
        updateBoundaryColor(child);
    }

    private void updateBoundaryColor(@NonNull View child) {
        if (child instanceof ReaderBoundaryView) ((ReaderBoundaryView) child).applyReaderBackground(readerBackground);
    }

    @Override
    public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) touchActive = true;
        else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchActive = false;
        return super.dispatchTouchEvent(event);
    }

    boolean hasActiveTouch() {
        return touchActive;
    }

    @Override
    protected void onDetachedFromWindow() {
        touchActive = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        ContinuousPageAdapter pages = getPageAdapter();
        if (pages != null) pages.updateViewportHeight(Math.max(0, height - getPaddingTop() - getPaddingBottom()));
    }

    private final class BoundaryAdapter extends Adapter<ViewHolder> {
        private final ReaderBoundary boundary;
        private final Runnable toggleControls;

        BoundaryAdapter(@NonNull ReaderBoundary boundary, @NonNull Runnable toggleControls) {
            this.boundary = boundary;
            this.toggleControls = toggleControls;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.reader_boundary, parent, false);
            return new ViewHolder(view) {};
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            ((ReaderBoundaryView) holder.itemView).bind(boundary, readerBackground, toggleControls);
        }

        @Override
        public int getItemCount() {
            return 1;
        }
    }
}
