package com.snapmaker.fabscreen.modules.print;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.viewpager.widget.PagerAdapter;

/**
 * Pages that are children of the pager in the layout, the fragments stay in their containers.
 */
class PrintPagerAdapter extends PagerAdapter {
    private final int[] mPageIds;

    PrintPagerAdapter(int... pageIds) {
        mPageIds = pageIds;
    }

    @Override
    public int getCount() {
        return mPageIds.length;
    }

    @NonNull
    @Override
    public Object instantiateItem(@NonNull ViewGroup container, int position) {
        return container.findViewById(mPageIds[position]);
    }

    @Override
    public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
        // The pages stay in the layout.
    }

    @Override
    public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
        return view == object;
    }
}
