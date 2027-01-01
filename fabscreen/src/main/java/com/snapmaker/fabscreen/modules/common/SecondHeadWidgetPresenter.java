package com.snapmaker.fabscreen.modules.common;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.view.NumberPadDialog;

import java.util.Locale;

import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.data.machine.SecondHead;
import fabscreen.libraries.legacy.data.print.IPrintController;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;

/**
 * Temperature, live Z offset and part fan of T2 and T3 while printing.
 */
public class SecondHeadWidgetPresenter extends BasePresenter {
    private static final int TEMPERATURE_STEP = 5;
    private static final float LIVE_Z_STEP = 0.05f;
    private static final int FAN_STEP = 10;

    private class ToolView {
        private final int mTool;
        private final TextView mTvTool;
        private final TextView mTvTemperature;
        private final TextView mTvLiveZ;
        private final TextView mTvFan;
        private final Button mBtnHold;
        private final PendingValue mTarget;
        private final PendingValue mLiveZ;
        private final PendingValue mFan;

        ToolView(int tool, View view) {
            mTool = tool;
            mTvTool = view.findViewById(R.id.tv_second_head_tool);
            mTvTemperature = view.findViewById(R.id.tv_second_head_temperature);
            mTvLiveZ = view.findViewById(R.id.tv_second_head_live_z);
            mTvFan = view.findViewById(R.id.tv_second_head_fan);
            mBtnHold = view.findViewById(R.id.btn_second_head_fan_hold);
            mTvTool.setText(tool == SecondHead.FIRST_TOOL ? "T2 (L)" : "T3 (R)");

            mTarget = new PendingValue(getCompositeDisposable(), 0, SecondHead.MAX_TEMPERATURE,
                    value -> send(SecondHead.getTemperatureCommand(mTool, Math.round(value))));
            mLiveZ = new PendingValue(getCompositeDisposable(), SecondHead.MIN_LIVE_Z, Constants.MAX_LIVE_Z_OFFSET,
                    value -> send(SecondHead.getLiveZCommand(mTool, value)));
            mFan = new PendingValue(getCompositeDisposable(), 0, 100,
                    value -> getPrintController().setFan(mTool, toSpeed(value), mBtnHold.isActivated()));

            bind(view, R.id.btn_second_head_temperature_down, () -> mTarget.set(getTarget() - TEMPERATURE_STEP));
            bind(view, R.id.btn_second_head_temperature_up, () -> mTarget.set(getTarget() + TEMPERATURE_STEP));
            bind(view, R.id.btn_second_head_live_z_down, () -> mLiveZ.set(getLiveZ() - LIVE_Z_STEP));
            bind(view, R.id.btn_second_head_live_z_up, () -> mLiveZ.set(getLiveZ() + LIVE_Z_STEP));
            bind(view, R.id.btn_second_head_fan_down, () -> mFan.set(getFan() - FAN_STEP));
            bind(view, R.id.btn_second_head_fan_up, () -> mFan.set(getFan() + FAN_STEP));
            bind(view, R.id.tv_second_head_temperature, () -> edit("°C", getTarget(), mTarget));
            bind(view, R.id.tv_second_head_fan, () -> edit("%", getFan(), mFan));
            bind(view, R.id.btn_second_head_fan_hold, () -> {
                final boolean isHeld = !mBtnHold.isActivated();
                mBtnHold.setActivated(isHeld);
                mFan.set(getFan());
            });
        }

        private void bind(View view, int id, Runnable action) {
            view.findViewById(id).setOnClickListener(v -> {
                action.run();
                show();
            });
        }

        private void edit(String unit, float value, PendingValue setting) {
            new NumberPadDialog(getContext(), "T" + mTool + " (" + unit + ")", String.valueOf(Math.round(value)), text -> {
                try {
                    setting.set(Math.round(Float.parseFloat(text)));
                    show();
                } catch (NumberFormatException e) {
                    LogHelper.log(e);
                }
            }).show();
        }

        private float getTarget() {
            return mTarget.get(getState().targets[mTool]);
        }

        private float getLiveZ() {
            return mLiveZ.get(getState().liveZ[mTool]);
        }

        private float getFan() {
            return mFan.get(Math.round(getPrintController().getFanSpeed(mTool) * 100 / 255f));
        }

        void showHold() {
            mBtnHold.setActivated(getPrintController().isFanHeld(mTool));
        }

        void show() {
            mTvTool.setTextColor(ContextCompat.getColor(getContext(),
                    getState().tool == mTool ? R.color.default_theme_secondary : R.color.default_theme_title));
            mTvTemperature.setText(String.format(Locale.US, "%d / %d °C", getState().temperatures[mTool], Math.round(getTarget())));
            mTvLiveZ.setText(String.format(Locale.US, "%.2f mm", getLiveZ()));
            mTvFan.setText(String.format(Locale.US, "%d %%", Math.round(getFan())));
        }
    }

    public SecondHeadWidgetPresenter(Context context, Model model, CompositeDisposable compositeDisposable) {
        super(context, model, compositeDisposable);
    }

    public void bind(View view) {
        final ToolView left = new ToolView(SecondHead.FIRST_TOOL, view.findViewById(R.id.view_second_head_t2));
        final ToolView right = new ToolView(SecondHead.FIRST_TOOL + 1, view.findViewById(R.id.view_second_head_t3));
        left.showHold();
        right.showHold();
        addDisposable(SecondHead.getInstance().getStateObservable()
                .filter(state -> state.isOnline)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(state -> {
                    left.show();
                    right.show();
                }, LogHelper::log));
    }

    private static SecondHead.State getState() {
        return SecondHead.getInstance().getState();
    }

    private IPrintController getPrintController() {
        return getModel().getPrintController();
    }

    private void send(String command) {
        addDisposable(getModel().getSlaveComputer().sendGcode(command)
                .take(1)
                .subscribe(response -> { /**/ }, LogHelper::log));
    }

    private static int toSpeed(float percent) {
        return Math.round(percent * 255 / 100f);
    }
}
