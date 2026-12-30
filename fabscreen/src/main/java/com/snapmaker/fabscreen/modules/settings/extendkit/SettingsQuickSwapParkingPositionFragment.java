package com.snapmaker.fabscreen.modules.settings.extendkit;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.modules.common.ControlXYZPanelWidgetPresenter;
import com.snapmaker.fabscreen.modules.common.CoordinateSystemPresenter;
import com.snapmaker.fabscreen.view.NumberPadDialog;

import java.util.Locale;

import butterknife.BindView;
import butterknife.OnClick;
import fabscreen.libraries.legacy.base.BaseFragment;
import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.MachineController;
import fabscreen.libraries.legacy.data.ToolSwapPosition;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;

/**
 * Show, change and approach the position for swapping the toolhead.
 */
public class SettingsQuickSwapParkingPositionFragment extends BaseFragment {
    @BindView(R.id.tv_toolswap_x)
    TextView mTvX;
    @BindView(R.id.tv_toolswap_y)
    TextView mTvY;
    @BindView(R.id.tv_toolswap_z)
    TextView mTvZ;
    @BindView(R.id.tv_toolswap_current)
    TextView mTvCurrent;
    @BindView(R.id.tv_toolswap_info)
    TextView mTvInfo;
    @BindView(R.id.view_toolswap_jog)
    View mViewJog;

    @BindView(R.id.btn_toolswap_take_over)
    Button mBtnTakeOver;
    @BindView(R.id.btn_toolswap_save)
    Button mBtnSave;
    @BindView(R.id.btn_toolswap_go)
    Button mBtnGo;
    @BindView(R.id.btn_toolswap_default)
    Button mBtnDefault;

    private ToolSwapPosition mPosition;
    private boolean mIsSupported = true;

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        setTitle(R.string.toolswap_position);
        mPosition = new ToolSwapPosition(getModel());

        final int headType = getModel().getMachineController().getHeadType();
        final boolean isPrinter = headType == Constants.HEAD_3DP || headType == Constants.HEAD_3DP_DUAL_EXTRUDER;
        CoordinateSystemPresenter coordinate = new CoordinateSystemPresenter(requireContext(), getModel(), disposables);
        coordinate.setOnCoordinateSwitchListener(() -> read(R.string.toolswap_position_desc));
        coordinate.ensureCoordinate(isPrinter ? 0 : 1);

        ControlXYZPanelWidgetPresenter jog = new ControlXYZPanelWidgetPresenter(getContext(), getModel(), disposables);
        jog.bind(mViewJog, 0.1f, 1f, 10f);
        jog.connect();

        getModel().getSlaveComputer().getMachineStatusObservable()
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(status -> mTvCurrent.setText(String.format(Locale.US, "%s  X %.2f   Y %.2f   Z %.2f",
                        getString(R.string.toolswap_current), (float) status.x, (float) status.y, (float) status.z)), LogHelper::log);
    }

    @Override
    protected int getLayoutResID() {
        return R.layout.fragment_settings_quick_swap_parking_position;
    }

    private void read(int info) {
        setBusy(true);
        mPosition.read()
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(position -> {
                    mIsSupported = position.isSupported;
                    if (position.x != null) mTvX.setText(format(position.x));
                    if (position.y != null) mTvY.setText(format(position.y));
                    if (position.z != null) mTvZ.setText(format(position.z));
                    if (!position.isSupported) {
                        mTvInfo.setText(R.string.toolswap_unsupported);
                    } else {
                        mTvInfo.setText(position.isComplete() ? info : R.string.toolswap_failed);
                    }
                    setBusy(false);
                }, this::onFailed);
    }

    private void run(Observable<Boolean> action, int runningInfo, int doneInfo) {
        setBusy(true);
        mTvInfo.setText(runningInfo);
        action.take(1)
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(r -> read(doneInfo), this::onFailed);
    }

    private void onFailed(Throwable e) {
        LogHelper.log(e);
        mTvInfo.setText(R.string.toolswap_failed);
        setBusy(false);
    }

    private void setBusy(boolean isBusy) {
        mBtnGo.setEnabled(!isBusy);
        mBtnTakeOver.setEnabled(!isBusy && mIsSupported);
        mBtnSave.setEnabled(!isBusy && mIsSupported);
        mBtnDefault.setEnabled(!isBusy && mIsSupported);
    }

    @OnClick({R.id.tv_toolswap_x, R.id.tv_toolswap_y, R.id.tv_toolswap_z})
    void onClickValue(TextView view) {
        if (!mIsSupported) return;
        final String axis = getString(view == mTvX ? R.string.control_x : view == mTvY ? R.string.control_y : R.string.control_z);
        new NumberPadDialog(requireContext(), axis, view.getText().toString(), view::setText).show();
    }

    @OnClick(R.id.btn_toolswap_go)
    void onClickGo() {
        if (getModel().getMachineController().getMachineStatus().printerStatus != 0) {
            mTvInfo.setText(R.string.toolswap_busy);
            return;
        }
        run(mPosition.moveTo(), R.string.toolswap_moving, R.string.toolswap_position_desc);
    }

    @OnClick(R.id.btn_toolswap_take_over)
    void onClickTakeOver() {
        run(mPosition.takeOverCurrent(), R.string.toolswap_saving, R.string.toolswap_saved);
    }

    @OnClick(R.id.btn_toolswap_default)
    void onClickDefault() {
        run(mPosition.reset(), R.string.toolswap_saving, R.string.toolswap_saved);
    }

    @OnClick(R.id.btn_toolswap_save)
    void onClickSave() {
        final MachineController machine = getModel().getMachineController();
        final Float x = parse(mTvX, machine.getSizeX());
        final Float y = parse(mTvY, machine.getSizeY());
        final Float z = parse(mTvZ, machine.getSizeZ());
        if (x == null || y == null || z == null) {
            mTvInfo.setText(R.string.toolswap_invalid);
            return;
        }
        run(mPosition.set(x, y, z), R.string.toolswap_saving, R.string.toolswap_saved);
    }

    /** @return null if the value is not a number or outside of the machine */
    private static Float parse(TextView input, int max) {
        try {
            final float value = Float.parseFloat(input.getText().toString());
            return value >= 0 && (max <= 0 || value <= max) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String format(float value) {
        return String.format(Locale.US, "%.2f", value);
    }
}
