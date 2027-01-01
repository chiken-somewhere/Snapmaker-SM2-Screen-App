package com.snapmaker.fabscreen.modules.print;

import androidx.viewpager.widget.ViewPager;
import android.widget.LinearLayout;
import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.alibaba.android.arouter.facade.annotation.Route;
import com.orhanobut.logger.Logger;
import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.modules.preview.PreviewFragment;

import butterknife.BindView;
import butterknife.ButterKnife;
import fabscreen.libraries.legacy.base.BaseActivity;
import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.route.RoutePath;
import fabscreen.libraries.legacy.view.AreaScrollDrawerLayout;

@Route(path = RoutePath.PRINT_ACTIVITY)
public class PrintActivity extends BaseActivity {

    @BindView(R.id.dl_print_layout)
    AreaScrollDrawerLayout mDlLayout;
    @BindView(R.id.vp_print_pages)
    ViewPager mPages;
    @BindView(R.id.view_print_page_dots)
    LinearLayout mPageDots;
    private OnDrawerOpenedListener mOnDrawerOpenedListener;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_print_pages);

        ButterKnife.bind(this);
        initPages();

        FragmentManager fragmentManager = getSupportFragmentManager();

        // master
        PrintFragment printFragment = new PrintFragment();
        fragmentManager.beginTransaction()
                .add(R.id.print_master_container, printFragment)
                .commit();

        // detail
        int headType = getModel().getMachineController().getHeadType();
        Fragment drawerFragment = null;
        switch (headType) {
            case Constants.HEAD_3DP: {
                drawerFragment = new PrintDrawer3DPFragment();
                fragmentManager.beginTransaction()
                        .add(R.id.print_drawer_container, drawerFragment)
                        .commit();
                break;
            }
            case Constants.HEAD_3DP_DUAL_EXTRUDER: {
                drawerFragment = new PrintDrawer3DPDualExtruderFragment();
                fragmentManager.beginTransaction()
                        .add(R.id.print_drawer_container, drawerFragment)
                        .commit();
                break;
            }
            case Constants.HEAD_LASER:
            case Constants.HEAD_LASER_2W_IR:
            case Constants.HEAD_LASER_10W:
            case Constants.HEAD_LASER_20W:
            case Constants.HEAD_LASER_40W: {
                drawerFragment = new PrintDrawerLaserFragment();
                fragmentManager.beginTransaction()
                        .add(R.id.print_drawer_container, drawerFragment)
                        .commit();
                break;
            }
            case Constants.HEAD_CNC:
            case Constants.HEAD_CNC_200W: {
                drawerFragment = new PrintDrawerCNCFragment();
                fragmentManager.beginTransaction()
                        .add(R.id.print_drawer_container, drawerFragment)
                        .commit();
                break;
            }
            default:
                mDlLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
                break;
        }

        mDlLayout.addDrawerListener(new DrawerLayout.DrawerListener() {
            @Override
            public void onDrawerSlide(@NonNull View drawerView, float slideOffset) {

            }

            @Override
            public void onDrawerOpened(@NonNull View drawerView) {
                if (mOnDrawerOpenedListener != null) {
                    mOnDrawerOpenedListener.onDrawerOpened();
                }
            }

            @Override
            public void onDrawerClosed(@NonNull View drawerView) {
                if (mOnDrawerOpenedListener != null) {
                    mOnDrawerOpenedListener.onDrawerClosed();
                }
            }

            @Override
            public void onDrawerStateChanged(int newState) {

            }
        });

        mDlLayout.setScrollBelow(getScreenHigh() - getResources().getDimension(R.dimen.height_bottom_bar));
    }

    /** Log - temperatures - print page, the print page is the right one and is shown first. */
    private void initPages() {
        final FragmentManager fragmentManager = getSupportFragmentManager();
        final int headType = getModel().getMachineController().getHeadType();
        if (!getModel().getPreferences().isAdvancedTouchscreen()) {
            mPages.removeView(findViewById(R.id.print_log_container));
            mPages.removeView(findViewById(R.id.print_temperature_container));
            mPages.setAdapter(new PrintPagerAdapter(R.id.print_master_container));
            return;
        }

        final boolean isPrinter = headType == Constants.HEAD_3DP || headType == Constants.HEAD_3DP_DUAL_EXTRUDER;

        fragmentManager.beginTransaction().add(R.id.print_log_container, new PrintLogFragment()).commit();
        if (isPrinter) {
            fragmentManager.beginTransaction().add(R.id.print_temperature_container, new PrintTemperatureFragment()).commit();
        } else {
            mPages.removeView(findViewById(R.id.print_temperature_container));
        }

        final PrintPagerAdapter adapter = isPrinter
                ? new PrintPagerAdapter(R.id.print_log_container, R.id.print_temperature_container, R.id.print_master_container)
                : new PrintPagerAdapter(R.id.print_log_container, R.id.print_master_container);
        mPages.setOffscreenPageLimit(adapter.getCount());
        mPages.setAdapter(adapter);
        for (int i = 0; i < adapter.getCount(); i++) {
            getLayoutInflater().inflate(R.layout.view_page_dot, mPageDots, true);
        }
        mPages.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
            @Override
            public void onPageSelected(int position) {
                updatePages(position);
            }
        });
        final int printPage = adapter.getCount() - 1;
        mPages.setCurrentItem(printPage, false);
        updatePages(printPage);
    }

    private void updatePages(int position) {
        final int printPage = mPageDots.getChildCount() - 1;
        for (int i = 0; i <= printPage; i++) {
            mPageDots.getChildAt(i).setAlpha(i == position ? 1f : 0.3f);
        }
        // The drawer belongs to the print page.
        mDlLayout.setDrawerLockMode(position == printPage ? DrawerLayout.LOCK_MODE_UNLOCKED : DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("force_refresh", false)) {
            Logger.d("refresh print.");
            mPages.setCurrentItem(mPageDots.getChildCount() - 1, false);
            FragmentManager fragmentManager = getSupportFragmentManager();
            final int fragmentCount = fragmentManager.getFragments().size();

            // Pop all fragments except the root one
            for (int i = 1; i < fragmentCount; i++) {
                fragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
            }

            // master
            PrintFragment printFragment = new PrintFragment();
            fragmentManager.beginTransaction()
                    .replace(R.id.print_master_container, printFragment)
                    .commit();

            // detail
            int headType = getModel().getMachineController().getHeadType();
            Fragment drawerFragment = null;
            switch (headType) {
                case Constants.HEAD_3DP: {
                    drawerFragment = new PrintDrawer3DPFragment();
                    fragmentManager.beginTransaction()
                            .replace(R.id.print_drawer_container, drawerFragment)
                            .commit();
                    break;
                }
                case Constants.HEAD_3DP_DUAL_EXTRUDER: {
                    drawerFragment = new PrintDrawer3DPDualExtruderFragment();
                    fragmentManager.beginTransaction()
                            .replace(R.id.print_drawer_container, drawerFragment)
                            .commit();
                    break;
                }
                case Constants.HEAD_LASER:
                case Constants.HEAD_LASER_2W_IR:
                case Constants.HEAD_LASER_10W:
                case Constants.HEAD_LASER_20W:
                case Constants.HEAD_LASER_40W: {
                    drawerFragment = new PrintDrawerLaserFragment();
                    fragmentManager.beginTransaction()
                            .replace(R.id.print_drawer_container, drawerFragment)
                            .commit();
                    break;
                }
                case Constants.HEAD_CNC:
                case Constants.HEAD_CNC_200W: {
                    drawerFragment = new PrintDrawerCNCFragment();
                    fragmentManager.beginTransaction()
                            .replace(R.id.print_drawer_container, drawerFragment)
                            .commit();
                    break;
                }
                default:
                    mDlLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
                    break;
            }
        } else {
            Logger.d("onNewIntent print.");
        }
    }

    public void setOnDrawerOpenedListener(OnDrawerOpenedListener listener) {
        mOnDrawerOpenedListener = listener;
    }

    public void gotoChangeFilamentFragment() {
        PrintChangeFilamentFragment fragment = new PrintChangeFilamentFragment();
        addFragment(R.id.print_master_container, fragment);
    }

    public void closeDrawer() {
        mDlLayout.closeDrawers();
        Logger.d("Print drawer closed.");
    }

    private int getScreenHigh() {
        WindowManager wm = (WindowManager) this.getSystemService(Context.WINDOW_SERVICE);
        Point size = new Point();
        wm.getDefaultDisplay().getSize(size);
        return size.y;
    }

    interface OnDrawerOpenedListener {
        void onDrawerOpened();

        void onDrawerClosed();
    }
}
