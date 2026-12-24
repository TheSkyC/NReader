package com.theskyc.nreader.ui.main;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.theskyc.nreader.R;
import com.theskyc.nreader.StatusViewerActivity;
import com.theskyc.nreader.components.status.StatusManager;

import java.util.Arrays;
import java.util.List;

/**
 * A [FragmentPagerAdapter] that returns a fragment corresponding to
 * one of the sections/tabs/pages.
 */
public class SectionsPagerAdapter extends FragmentStateAdapter {
    private final StatusViewerActivity activity;
    final List<String> statuses;
    private final int[] counts;

    public SectionsPagerAdapter(StatusViewerActivity context) {
        super(context.getSupportFragmentManager(), context.getLifecycle());
        activity = context;
        statuses = StatusManager.getNames();
        counts = new int[statuses.size()];
        Arrays.fill(counts, -1);
    }

    @Nullable
    public CharSequence getPageTitle(int position) {
        String status = statuses.get(position);
        int count = counts[position];
        return count < 0 ? status : activity.getString(R.string.status_tab_count, status, count);
    }

    public void setCount(int position, int count) {
        if (position >= 0 && position < counts.length) counts[position] = count;
    }

    public String getStatus(int position) {
        return statuses.get(position);
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        return PlaceholderFragment.newInstance(statuses.get(position));
    }

    @Override
    public int getItemCount() {
        return statuses.size();
    }
}
