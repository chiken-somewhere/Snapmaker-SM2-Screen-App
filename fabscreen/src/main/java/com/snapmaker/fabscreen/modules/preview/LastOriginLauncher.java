package com.snapmaker.fabscreen.modules.preview;

import android.content.Intent;
import android.view.View;
import android.widget.Button;

import com.orhanobut.logger.Logger;
import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.modules.common.CoordinateSystemPresenter;
import com.snapmaker.fabscreen.router.Router;
import com.uber.autodispose.AutoDispose;
import com.uber.autodispose.android.lifecycle.AndroidLifecycleScopeProvider;

import androidx.lifecycle.Lifecycle;

import java.util.Locale;

import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.ISlaveComputer;
import fabscreen.libraries.legacy.data.MachineController;
import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.lib.LogHelper;
import fabscreen.libraries.legacy.view.FabConfirm;
import fabscreen.libraries.legacy.view.FabFullScreenDialog;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;

/**
 * Starts a laser or CNC job with the work origin which is stored in the controller (G54), without setting it again.
 */
public class LastOriginLauncher {
    private final PreviewActivity mActivity;
    private final Model mModel;
    private final CompositeDisposable mDisposables;
    private final Runnable mCheckOrigin;
    private Button mButton;

    /**
     * @param checkOrigin opens the normal page to check or change the origin
     */
    public LastOriginLauncher(PreviewActivity activity, Model model, CompositeDisposable disposables, Runnable checkOrigin) {
        mActivity = activity;
        mModel = model;
        mDisposables = disposables;
        mCheckOrigin = checkOrigin;
    }

    /** Only without rotary module, its preparation needs the diameter of the material. */
    public void bind(View root) {
        mButton = root.findViewById(R.id.btn_preview_last_origin);
        if (mButton == null || mModel.getMachineController().isRotaryModuleAvailable()) return;
        mButton.setVisibility(View.VISIBLE);
        mButton.setOnClickListener(v -> prepare());
    }

    private void prepare() {
        // Asks for homing if necessary and selects G54 afterwards.
        CoordinateSystemPresenter presenter = new CoordinateSystemPresenter(mActivity, mModel, mDisposables);
        presenter.setOnCoordinateSwitchListener(this::readOrigin);
        presenter.ensureCoordinate(1);
    }

    private void readOrigin() {
        mDisposables.add(mModel.getMachineController().updateCoordinateSystem(1)
                .take(1)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(cs -> confirm(), this::onError));
    }

    private void confirm() {
        final MachineController machine = mModel.getMachineController();
        final boolean isLaser = machine.getWorkType() == MachineController.WorkType.LASER;
        // The controller reports the shift of the coordinates, the origin itself is the opposite.
        final String origin = String.format(Locale.US, "X %.2f   Y %.2f   Z %.2f",
                0f - machine.getCoordinateOffsetX(), 0f - machine.getCoordinateOffsetY(), 0f - machine.getCoordinateOffsetZ());

        FabFullScreenDialog.create(mActivity)
                .setIcon(R.drawable.pic_dialog_warning_72x72)
                .setTitle(R.string.preview_last_origin)
                .setMessage(origin + "\n\n" + mActivity.getString(isLaser
                        ? R.string.preview_last_origin_laser_desc : R.string.preview_last_origin_cnc_desc))
                .setPositive(R.string.all_start, (dialog, which) -> {
                    dialog.dismiss();
                    start();
                })
                .setNegative(R.string.preview_last_origin_check, (dialog, which) -> {
                    dialog.dismiss();
                    mCheckOrigin.run();
                })
                .show();
    }

    private void start() {
        if (mButton != null) mButton.setEnabled(false);
        final int headType = mModel.getMachineController().getHeadType();
        Logger.i("Start with last work origin.");

        checkSecurity(headType)
                .flatMap(ok -> moveAndPrepare(ok, headType))
                .take(1)
                .observeOn(AndroidSchedulers.mainThread())
                .as(AutoDispose.autoDisposable(AndroidLifecycleScopeProvider.from(mActivity, Lifecycle.Event.ON_DESTROY)))
                .subscribe(ok -> {
                    if (mButton != null) mButton.setEnabled(true);
                    if (!ok) {
                        Logger.w("Laser module reports a security problem.");
                        showFailed();
                        return;
                    }
                    if (mActivity.getIntent().getBooleanExtra("force_refresh", false)) {
                        Router.getInstance().routeToPrintPage(true).start(mActivity, Intent.FLAG_ACTIVITY_NEW_TASK);
                    } else {
                        Router.getInstance().routeToPrintPage().start(mActivity, Intent.FLAG_ACTIVITY_NEW_TASK);
                    }
                    mActivity.finish();
                }, this::onError);
    }

    private Observable<Boolean> checkSecurity(int headType) {
        switch (headType) {
            case Constants.HEAD_LASER_2W_IR:
            case Constants.HEAD_LASER_10W:
            case Constants.HEAD_LASER_20W:
            case Constants.HEAD_LASER_40W:
                return mModel.getPrintController().getHeaderSecurityStatus().take(1).map(status -> status.status == 0);
            default:
                return Observable.just(true);
        }
    }

    private Observable<Boolean> moveAndPrepare(boolean isSafe, int headType) {
        if (!isSafe) return Observable.just(false);
        return gotoOrigin()
                .flatMap(r -> setLaserOffset(headType))
                .map(r -> true);
    }

    /** Laser jobs do not move Z, so the head has to be at the origin before the start. */
    private Observable<Boolean> gotoOrigin() {
        final ISlaveComputer slave = mModel.getSlaveComputer();
        final boolean isAbove = mModel.getMachineController().getMachineStatus().z > 0;
        final String first = isAbove ? "G1 X0 Y0 F3000" : "G1 Z0 F1800";
        final String second = isAbove ? "G1 Z0 F1800" : "G1 X0 Y0 F3000";
        return slave.sendGcode("G90").take(1)
                .flatMap(r -> slave.sendGcode(first).take(1))
                .flatMap(r -> slave.sendGcode(second).take(1))
                .map(r -> true);
    }

    /** Same offsets as on the normal way: cross line indicator or laser spot. */
    private Observable<Boolean> setLaserOffset(int headType) {
        switch (headType) {
            case Constants.HEAD_LASER_2W_IR:
            case Constants.HEAD_LASER_20W:
            case Constants.HEAD_LASER_40W:
                return mModel.getSlaveComputer()
                        .setPrintOffsetWithCrossLine(mModel.getPreferences().getLaserIndicatorMode() == 0)
                        .take(1);
            default:
                return Observable.just(true);
        }
    }

    private void onError(Throwable e) {
        LogHelper.log(e);
        if (mButton != null) mButton.setEnabled(true);
        showFailed();
    }

    private void showFailed() {
        FabConfirm.create(mActivity)
                .setDescription(R.string.print_warning_start_unable)
                .setConfirm(R.string.all_confirm, (dialog, which) -> dialog.dismiss())
                .show();
    }
}
