// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import androidx.fragment.app.Fragment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SpreadReaderNavigationTest {
    @Test
    public void logicalPagesMapToTwoPageSpreadsAndOddFinalPage() {
        FragmentActivity activity = Robolectric.buildActivity(FragmentActivity.class).setup().get();
        ViewPager2 pager = new ViewPager2(activity);
        pager.setAdapter(new FragmentStateAdapter(activity) {
            @NonNull
            @Override public Fragment createFragment(int position) { return new Fragment(); }
            @Override public int getItemCount() { return 4; }
        });
        SpreadReaderNavigation navigation = new SpreadReaderNavigation(pager, 3);
        assertEquals(2, navigation.spreadCount());
        assertEquals(0, SpreadReaderNavigation.firstPageForSpread(0, 3));
        assertEquals(-1, SpreadReaderNavigation.secondPageForSpread(0, 3));
        assertEquals(1, SpreadReaderNavigation.firstPageForSpread(1, 3));
        assertEquals(2, SpreadReaderNavigation.secondPageForSpread(1, 3));
        navigation.goToPage(2, false);
        assertEquals(2, pager.getCurrentItem());
        assertEquals(2, navigation.currentPage());
        assertEquals(3, navigation.pageCount());
        pager.setCurrentItem(3, false);
        assertEquals(2, navigation.currentPage());
        navigation.goToPage(1, false);
        assertEquals(2, pager.getCurrentItem());
        assertEquals(1, navigation.currentPage());
        navigation.goToPage(0, false);
        assertEquals(1, pager.getCurrentItem());
        pager.setCurrentItem(0, false);
        navigation.selectPage(0);
        assertEquals(0, navigation.currentPage());
    }
}
