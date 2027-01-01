package com.snapmaker.fabscreen.modules.print;

import fabscreen.libraries.legacy.data.machine.SecondHead;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.view.TemperatureGraphView;

import java.util.Locale;

import butterknife.BindView;
import fabscreen.libraries.legacy.base.BaseFragment;
import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.machine.TemperatureHistory;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.android.schedulers.AndroidSchedulers;

/**
 * Temperature graph beside the print page.
 */
public class PrintTemperatureFragment extends BaseFragment {
    @BindView(R.id.view_temperature_graph)
    TemperatureGraphView mGraph;
    @BindView(R.id.tv_temperature_left)
    TextView mTvLeft;
    @BindView(R.id.tv_temperature_right)
    TextView mTvRight;
    @BindView(R.id.view_temperature_second_head)
    View mViewSecondHead;
    @BindView(R.id.tv_temperature_t2)
    TextView mTvT2;
    @BindView(R.id.tv_temperature_t3)
    TextView mTvT3;
    @BindView(R.id.tv_temperature_bed)
    TextView mTvBed;

    @Override
    protected int getLayoutResID() {
        return R.layout.fragment_print_temperature;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mTvLeft.setTextColor(TemperatureGraphView.COLORS[TemperatureHistory.LEFT]);
        mTvRight.setTextColor(TemperatureGraphView.COLORS[TemperatureHistory.RIGHT]);
        mTvT2.setTextColor(TemperatureGraphView.COLORS[TemperatureHistory.T2]);
        mTvT3.setTextColor(TemperatureGraphView.COLORS[TemperatureHistory.T3]);
        mTvBed.setTextColor(TemperatureGraphView.COLORS[TemperatureHistory.BED]);

        getModel().getMachineController().getMachineStatusObservable()
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(status -> {
                    final boolean isDual = status.headStatus == Constants.HEAD_3DP_DUAL_EXTRUDER;
                    mTvLeft.setText(format("T0", status.headTemperature, status.headTargetTemperature));
                    mTvRight.setText(format("T1", status.extruder1Temperature, status.extruder1TargetTemperature));
                    mTvRight.setVisibility(isDual ? View.VISIBLE : View.GONE);
                    mTvBed.setText(format(getString(R.string.temperature_bed), status.bedTemperature, status.bedTargetTemperature));
                    final SecondHead.State second = SecondHead.getInstance().getState();
                    mViewSecondHead.setVisibility(second.isOnline ? View.VISIBLE : View.GONE);
                    mTvT2.setText(format("T2", second.temperatures[2], second.targets[2]));
                    mTvT3.setText(format("T3", second.temperatures[3], second.targets[3]));
                    mGraph.invalidate();
                }, LogHelper::log);
    }

    private static String format(String name, int value, int target) {
        return String.format(Locale.US, "%s\n%d / %d °C", name, value, target);
    }
}
