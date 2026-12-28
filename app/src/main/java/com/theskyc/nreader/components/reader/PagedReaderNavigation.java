// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

public final class PagedReaderNavigation implements ReaderNavigation {
    private final ViewPager2 pager;

    public PagedReaderNavigation(@NonNull ViewPager2 pager) {
        this.pager = pager;
    }

    @Override
    public int currentPage() {
        return ReaderBoundary.contentPosition(pager.getCurrentItem(), pageCount());
    }

    @Override
    public int pageCount() {
        RecyclerView.Adapter<?> adapter = pager.getAdapter();
        return adapter == null ? 0 : Math.max(0, adapter.getItemCount() - 2);
    }

    @Override
    public void goToPage(int page, boolean smooth) {
        int count = pageCount();
        if (count == 0) return;
        int target = Math.max(0, Math.min(page, count - 1));
        pager.setCurrentItem(ReaderBoundary.adapterPosition(target), smooth);
    }
}
