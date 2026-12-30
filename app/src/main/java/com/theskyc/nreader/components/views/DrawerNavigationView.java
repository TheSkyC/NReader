package com.theskyc.nreader.components.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Space;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.navigation.NavigationView;
import com.theskyc.nreader.R;

public final class DrawerNavigationView extends NavigationView {
    private final RecyclerView menu;
    private final NestedScrollView scroll;

    public DrawerNavigationView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        menu = (RecyclerView) getChildAt(0);
        removeView(menu);
        menu.setNestedScrollingEnabled(false);

        scroll = new NestedScrollView(getContext());
        scroll.setId(R.id.drawer_scroll);
        scroll.setFillViewport(true);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        content.addView(menu, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        content.addView(new Space(getContext()), new LinearLayout.LayoutParams(0, 0, 1f));
        LayoutInflater.from(getContext()).inflate(R.layout.nav_footer_version, content, true);
    }

    @Override
    protected void onInsetsChanged(@NonNull WindowInsetsCompat insets) {
        super.onInsetsChanged(insets);
        // The scroll view's bottom edge now contains the footer and its navigation-bar clearance.
        scroll.setPadding(0, 0, 0, menu.getPaddingBottom());
        menu.setPadding(menu.getPaddingLeft(), menu.getPaddingTop(), menu.getPaddingRight(), 0);
    }
}
