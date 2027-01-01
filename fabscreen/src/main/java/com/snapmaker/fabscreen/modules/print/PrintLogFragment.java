package com.snapmaker.fabscreen.modules.print;

import android.os.Bundle;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.modules.common.MachineLogText;

import java.util.concurrent.TimeUnit;

import butterknife.BindView;
import fabscreen.libraries.legacy.base.BaseFragment;
import fabscreen.libraries.legacy.data.machine.MachineLog;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.android.schedulers.AndroidSchedulers;

/**
 * Events, commands and answers while printing, only to look at.
 */
public class PrintLogFragment extends BaseFragment {
    @BindView(R.id.sv_print_log)
    ScrollView mScrollView;
    @BindView(R.id.tv_print_log)
    TextView mTvLog;

    @Override
    protected int getLayoutResID() {
        return R.layout.fragment_print_log;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        MachineLog.getInstance().getChangesObservable()
                .throttleLatest(500, TimeUnit.MILLISECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(version -> MachineLogText.show(mTvLog, mScrollView), LogHelper::log);
    }
}
