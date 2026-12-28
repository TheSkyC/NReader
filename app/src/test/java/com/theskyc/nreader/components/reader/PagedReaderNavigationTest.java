package com.theskyc.nreader.components.reader;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class PagedReaderNavigationTest {
    @Test
    public void singlePageHasTwoBoundariesAndOnlyOneLogicalPage() {
        FragmentActivity activity = Robolectric.buildActivity(FragmentActivity.class).setup().get();
        ViewPager2 pager = new ViewPager2(activity);
        pager.setAdapter(new FragmentStateAdapter(activity) {
            @NonNull @Override public Fragment createFragment(int position) { return new Fragment(); }
            @Override public int getItemCount() { return 3; }
        });
        PagedReaderNavigation navigation = new PagedReaderNavigation(pager);

        navigation.goToPage(0, false);
        assertEquals(1, pager.getCurrentItem());
        assertEquals(1, navigation.pageCount());
        pager.setCurrentItem(0, false);
        assertEquals(0, navigation.currentPage());
        pager.setCurrentItem(2, false);
        assertEquals(0, navigation.currentPage());
        navigation.goToPage(0, false);
        assertEquals(1, pager.getCurrentItem());
    }
}
