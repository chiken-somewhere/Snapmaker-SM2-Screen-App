package com.snapmaker.fabscreen.modules.vibration;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.router.Router;
import com.snapmaker.fabscreen.view.NumberPadDialog;

import java.util.Locale;

import butterknife.BindView;
import butterknife.OnClick;
import fabscreen.libraries.legacy.base.BaseFragment;
import fabscreen.libraries.legacy.data.print.MachinePrintJobState;
import fabscreen.libraries.legacy.lib.LogHelper;
import fabscreen.libraries.legacy.view.FabConfirm;
import io.reactivex.android.schedulers.AndroidSchedulers;

/**
 * Starts the ringing tower or, when it is printed, asks for the measured heights.
 */
public class VibrationCalibrationFragment extends BaseFragment {
    @BindView(R.id.tv_vibration_text)
    TextView mTvText;
    @BindView(R.id.tv_vibration_info)
    TextView mTvInfo;
    @BindView(R.id.view_vibration_heights)
    View mViewHeights;
    @BindView(R.id.iv_vibration_walls)
    View mIvWalls;
    @BindView(R.id.tv_vibration_height_x)
    TextView mTvHeightX;
    @BindView(R.id.tv_vibration_height_y)
    TextView mTvHeightY;
    @BindView(R.id.tv_vibration_frequency_x)
    TextView mTvFrequencyX;
    @BindView(R.id.tv_vibration_frequency_y)
    TextView mTvFrequencyY;
    @BindView(R.id.btn_vibration_cancel)
    Button mBtnCancel;
    @BindView(R.id.btn_vibration_next)
    Button mBtnNext;

    private VibrationCalibration mCalibration;
    private boolean mIsMeasuring = false;
    private boolean mIsBusy = false;
    private Float mHeightX;
    private Float mHeightY;

    @Override
    protected int getLayoutResID() {
        return R.layout.fragment_vibration_calibration;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setTitle(R.string.vibration_title);
        mCalibration = new VibrationCalibration(requireContext(), getModel());

        switch (mCalibration.getState()) {
            case MEASURE:
                showMeasuring();
                break;
            case PRINTING:
                // The app or the machine was restarted while printing.
                showStart();
                setBusy(true);
                if (isPrinting()) {
                    mTvInfo.setText(R.string.machine_busy);
                    mBtnCancel.setEnabled(true);
                    break;
                }
                mCalibration.cancel()
                        .observeOn(AndroidSchedulers.mainThread())
                        .as(bindToLifecycle())
                        .subscribe(r -> readState(), this::onFailed);
                break;
            default:
                showStart();
                readState();
                break;
        }
    }

    private void showStart() {
        mIsMeasuring = false;
        mTvText.setText(R.string.vibration_intro);
        mViewHeights.setVisibility(View.GONE);
        mIvWalls.setVisibility(View.GONE);
        mBtnNext.setText(R.string.vibration_start);
    }

    private void showMeasuring() {
        mIsMeasuring = true;
        mTvText.setText(R.string.vibration_measure);
        mViewHeights.setVisibility(View.VISIBLE);
        mIvWalls.setVisibility(View.VISIBLE);
        mBtnNext.setText(R.string.all_save);
        setBusy(false);
    }

    private void readState() {
        setBusy(true);
        mCalibration.getDescription()
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(text -> {
                    mTvInfo.setText(text.isEmpty() ? getString(R.string.vibration_off) : getString(R.string.vibration_on, text));
                    setBusy(false);
                }, this::onFailed);
    }

    private void setBusy(boolean isBusy) {
        mIsBusy = isBusy;
        mBtnCancel.setEnabled(!isBusy);
        mBtnNext.setEnabled(!isBusy && (!mIsMeasuring || (mHeightX != null && mHeightY != null)));
    }

    private void onFailed(Throwable e) {
        LogHelper.log(e);
        setBusy(false);
        if (e instanceof VibrationCalibration.NotSupportedException) {
            mTvInfo.setText(R.string.vibration_unsupported);
            mBtnNext.setEnabled(false);
        } else if (e instanceof VibrationCalibration.NotEnabledException && !mIsMeasuring) {
            showRestart();
        } else {
            mTvInfo.setText(R.string.toolswap_failed);
        }
    }

    /** The compensation could not be switched on while running. */
    private void showRestart() {
        mTvInfo.setText(R.string.vibration_restart);
        FabConfirm.create(requireContext())
                .setCanceledOnTouchOutSide(false)
                .setIcon(R.drawable.pic_dialog_warning_72x72)
                .setDescription(R.string.vibration_restart)
                .setConfirm(R.string.home_restart_confirm, (dialog, which) -> {
                    dialog.dismiss();
                    setBusy(true);
                    mCalibration.enableWithRestart()
                            .observeOn(AndroidSchedulers.mainThread())
                            .as(bindToLifecycle())
                            .subscribe(r -> { /* the screen restarts */ }, this::onFailed);
                })
                .setCancel(R.string.all_cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }

    @OnClick(R.id.tv_vibration_height_x)
    void onClickHeightX() {
        edit("X", mHeightX, height -> {
            mHeightX = height;
            show(mTvHeightX, mTvFrequencyX, height);
        });
    }

    @OnClick(R.id.tv_vibration_height_y)
    void onClickHeightY() {
        edit("Y", mHeightY, height -> {
            mHeightY = height;
            show(mTvHeightY, mTvFrequencyY, height);
        });
    }

    private interface OnHeightListener {
        void onHeight(float height);
    }

    private void edit(String axis, Float old, OnHeightListener listener) {
        if (mIsBusy) return;
        new NumberPadDialog(requireContext(), axis + " (mm)", old == null ? "" : String.valueOf(old), text -> {
            final float height;
            try {
                height = Float.parseFloat(text);
            } catch (NumberFormatException e) {
                return;
            }
            if (height < VibrationCalibration.MIN_HEIGHT || height > VibrationCalibration.MAX_HEIGHT) {
                mTvInfo.setText(R.string.vibration_invalid);
                return;
            }
            mTvInfo.setText("");
            listener.onHeight(height);
            setBusy(false);
        }).show();
    }

    private static void show(TextView heightView, TextView frequencyView, float height) {
        heightView.setText(String.format(Locale.US, "%.1f mm", height));
        frequencyView.setText(String.format(Locale.US, "%.2f Hz", VibrationCalibration.getFrequency(height)));
    }

    @OnClick(R.id.btn_vibration_next)
    void onClickNext() {
        if (isPrinting()) {
            mTvInfo.setText(R.string.machine_busy);
            return;
        }
        if (mIsMeasuring) {
            save();
        } else {
            start();
        }
    }

    private boolean isPrinting() {
        return getModel().getMachineController().getMachineStatus().printerStatus != 0
                || MachinePrintJobState.isStatePrinting(getModel().getPrintController().getPrintJobState().getValue());
    }

    private void start() {
        setBusy(true);
        mTvInfo.setText(R.string.vibration_preparing);
        mCalibration.prepare()
                .flatMap(r -> mCalibration.loadTower())
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(r -> {
                    Router.getInstance().routeToPrintPage().start(requireContext());
                    requireActivity().finish();
                }, this::onFailed);
    }

    private void save() {
        setBusy(true);
        mCalibration.save(mHeightX, mHeightY)
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(r -> FabConfirm.create(requireContext())
                        .setCanceledOnTouchOutSide(false)
                        .setDescription(R.string.vibration_saved)
                        .setConfirm(R.string.all_ok, (dialog, which) -> {
                            dialog.dismiss();
                            requireActivity().finish();
                        })
                        .show(), this::onFailed);
    }

    @OnClick(R.id.btn_vibration_cancel)
    void onClickCancel() {
        if (!mIsMeasuring) {
            requireActivity().finish();
            return;
        }
        if (isPrinting()) {
            mTvInfo.setText(R.string.machine_busy);
            return;
        }
        FabConfirm.create(requireContext())
                .setDescription(R.string.vibration_cancel_confirm)
                .setConfirm(R.string.all_yes, (dialog, which) -> {
                    dialog.dismiss();
                    setBusy(true);
                    mCalibration.cancel()
                            .observeOn(AndroidSchedulers.mainThread())
                            .as(bindToLifecycle())
                            .subscribe(r -> requireActivity().finish(), this::onFailed);
                })
                .setCancel(R.string.all_no, (dialog, which) -> dialog.dismiss())
                .show();
    }
}
