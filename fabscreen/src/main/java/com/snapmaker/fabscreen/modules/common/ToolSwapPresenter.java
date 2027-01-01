package com.snapmaker.fabscreen.modules.common;

import fabscreen.libraries.legacy.data.machine.SecondHead;
import android.content.Context;
import android.view.View;

import com.orhanobut.logger.Logger;
import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.view.FabProgressDialog;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.data.ToolSwapPosition;
import fabscreen.libraries.legacy.data.serial.fabpacket.FabPacketContent;
import fabscreen.libraries.legacy.lib.LogHelper;
import fabscreen.libraries.legacy.view.FabConfirm;
import fabscreen.libraries.legacy.view.FabFullScreenDialog;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;

/**
 * Guides through swapping the toolhead:
 * swap position - confirm - heaters off and cool down - power off - swap - restart.
 */
public class ToolSwapPresenter extends BasePresenter {
    /** The power is only switched off below this temperature, the fans run until then. */
    private static final int SAFE_TEMPERATURE = 60;
    /** Number of measurements in a row, a single wrong value must not switch the power off. */
    private static final int SAFE_COUNT = 3;
    /** The controller asks to wait 10 seconds after switching the power off. */
    private static final int DISCHARGE_SECONDS = 10;
    private static final int RESTART_TIMEOUT_SECONDS = 20;

    private static final Pattern TOOL_POWER_OFF = Pattern.compile("T:[^\\n]*\\bOFF\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BED_POWER_OFF = Pattern.compile("B:[^\\n]*\\bOFF\\b", Pattern.CASE_INSENSITIVE);

    private final ToolSwapPosition mPosition;
    private FabProgressDialog mProgressDialog;
    private FabFullScreenDialog mDialog;
    private Disposable mCoolingSubscription;
    private boolean mIsRunning = false;
    private int mSafeCount = 0;

    public ToolSwapPresenter(Context context, Model model, CompositeDisposable compositeDisposable) {
        super(context, model, compositeDisposable);
        mPosition = new ToolSwapPosition(model);
    }

    public void bind(View root) {
        View button = root.findViewById(R.id.btn_widget_coordinate_tool_swap);
        if (button == null) return;
        button.setVisibility(View.VISIBLE);
        button.setOnClickListener(v -> start());
    }

    private void start() {
        if (mIsRunning) return;
        if (getStatus().printerStatus != 0) {
            showMessage(R.string.toolswap_busy);
            return;
        }

        // Asks for homing if necessary.
        CoordinateSystemPresenter coordinate = new CoordinateSystemPresenter(getContext(), getModel(), getCompositeDisposable());
        coordinate.setOnCoordinateSwitchListener(this::move);
        coordinate.ensureCoordinate(0);
    }

    private void move() {
        if (mIsRunning) return;
        mIsRunning = true;
        Logger.i("Tool swap: moving to swap position.");

        mProgressDialog = new FabProgressDialog(getContext());
        mProgressDialog.setMessage(R.string.toolswap_moving);
        mProgressDialog.setCancelable(false);
        mProgressDialog.show();

        addDisposable(mPosition.moveTo()
                .take(1)
                .observeOn(AndroidSchedulers.mainThread())
                .doFinally(this::dismissProgress)
                .subscribe(r -> confirm(), this::onError));
    }

    private void confirm() {
        mDialog = FabFullScreenDialog.create(getContext())
                .setCancelable(false)
                .setIcon(R.drawable.pic_dialog_warning_72x72)
                .setTitle(R.string.toolswap_title)
                .setMessage(R.string.toolswap_confirm)
                .setPositive(R.string.all_yes, (dialog, which) -> coolDown())
                .setNegative(R.string.all_no, (dialog, which) -> finish());
        mDialog.show();
    }

    private void coolDown() {
        Logger.i("Tool swap: heaters off.");
        mSafeCount = 0;
        mDialog.setTitle(R.string.toolswap_cooling_title);
        mDialog.hidePositive();
        mDialog.setNegative(R.string.all_cancel, (dialog, which) -> cancel());
        showTemperatures(getStatus());

        Observable<Boolean> commands = heatersOff();
        if (!isBelowSafeTemperature(getStatus())) {
            commands = commands.flatMap(r -> setFans(255));
        }
        mCoolingSubscription = commands
                .flatMap(r -> getModel().getSlaveComputer().getMachineStatusObservable())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(status -> {
                    showTemperatures(status);
                    mSafeCount = areHeatersOff(status) && isBelowSafeTemperature(status) ? mSafeCount + 1 : 0;
                    if (mSafeCount >= SAFE_COUNT) {
                        stopCooling();
                        powerOff();
                    }
                }, e -> {
                    addDisposable(setFans(0).subscribe(r -> { /**/ }, LogHelper::log));
                    onError(e);
                });
        addDisposable(mCoolingSubscription);
    }

    private void showTemperatures(FabPacketContent.MachineStatus status) {
        String message = getContext().getString(R.string.toolswap_cooling)
                + String.format(Locale.US, "\n\nT0: %d °C", (int) status.headTemperature);
        if (isDual()) {
            message += String.format(Locale.US, "\nT1: %d °C", (int) status.extruder1Temperature);
        }
        final SecondHead.State second = SecondHead.getInstance().getState();
        if (second.isOnline) {
            message += String.format(Locale.US, "\nT2: %d °C\nT3: %d °C", second.temperatures[2], second.temperatures[3]);
        }
        mDialog.setMessage(message);
    }

    private Observable<Boolean> heatersOff() {
        Observable<Boolean> commands = mPosition.send("M104 S0");
        if (isDual()) {
            commands = commands
                    .flatMap(r -> mPosition.send("M104 T0 S0"))
                    .flatMap(r -> mPosition.send("M104 T1 S0"));
        }
        if (SecondHead.getInstance().isOnline()) {
            commands = commands
                    .flatMap(r -> mPosition.send("M104 T2 S0"))
                    .flatMap(r -> mPosition.send("M104 T3 S0"));
        }
        return commands.flatMap(r -> mPosition.send("M140 S0"));
    }

    private Observable<Boolean> setFans(int speed) {
        Observable<Boolean> commands = mPosition.send("M106 P0 S" + speed);
        if (isDual()) commands = commands.flatMap(r -> mPosition.send("M106 P1 S" + speed));
        if (SecondHead.getInstance().isOnline()) {
            commands = commands
                    .flatMap(r -> mPosition.send("M106 P2 S" + speed))
                    .flatMap(r -> mPosition.send("M106 P3 S" + speed));
        }
        return commands;
    }

    private boolean areHeatersOff(FabPacketContent.MachineStatus status) {
        return status.headTargetTemperature <= 0
                && status.bedTargetTemperature <= 0
                && (!isDual() || status.extruder1TargetTemperature <= 0)
                && isSecondHeadOff();
    }

    private boolean isBelowSafeTemperature(FabPacketContent.MachineStatus status) {
        return isSafe(status.headTemperature) && (!isDual() || isSafe(status.extruder1Temperature)) && isSecondHeadSafe();
    }

    private static boolean isSecondHeadOff() {
        final SecondHead.State second = SecondHead.getInstance().getState();
        return !second.isOnline || (second.isUpToDate() && second.targets[2] <= 0 && second.targets[3] <= 0);
    }

    private static boolean isSecondHeadSafe() {
        final SecondHead.State second = SecondHead.getInstance().getState();
        return !second.isOnline || (second.isUpToDate() && isSafe(second.temperatures[2]) && isSafe(second.temperatures[3]));
    }

    /** 0 is no measurement. */
    private static boolean isSafe(double temperature) {
        return temperature > 0 && temperature < SAFE_TEMPERATURE;
    }

    private void powerOff() {
        Logger.i("Tool swap: power off.");
        mDialog.setTitle(R.string.toolswap_power_off_title);
        mDialog.setMessage(getContext().getString(R.string.toolswap_wait, DISCHARGE_SECONDS));
        mDialog.hideNegative();

        // M2001 without parameter only reports the state of the power supplies.
        addDisposable(mPosition.query("M2001 T0 B0")
                .flatMap(reply -> isPowerOff(reply) ? Observable.just(true) : mPosition.query("M2001").map(ToolSwapPresenter::isPowerOff))
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(isOff -> {
                    if (isOff) {
                        waitForDischarge();
                    } else {
                        onPowerOffFailed();
                    }
                }, e -> {
                    LogHelper.log(e);
                    onPowerOffFailed();
                }));
    }

    private static boolean isPowerOff(String reply) {
        return TOOL_POWER_OFF.matcher(reply).find() && BED_POWER_OFF.matcher(reply).find();
    }

    private void onPowerOffFailed() {
        Logger.w("Tool swap: power off was not confirmed by the controller.");
        addDisposable(setFans(0).subscribe(r -> { /**/ }, LogHelper::log));
        mDialog.setTitle(R.string.all_warning);
        mDialog.setMessage(R.string.toolswap_power_failed);
        mDialog.setPositive(R.string.all_ok, (dialog, which) -> finish());
    }

    private void waitForDischarge() {
        addDisposable(Observable.intervalRange(1, DISCHARGE_SECONDS, 1, 1, TimeUnit.SECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(second -> {
                    final int left = DISCHARGE_SECONDS - second.intValue();
                    if (left > 0) {
                        mDialog.setMessage(getContext().getString(R.string.toolswap_wait, left));
                    } else {
                        askForRestart();
                    }
                }, LogHelper::log));
    }

    private void askForRestart() {
        mDialog.setTitle(R.string.toolswap_done_title);
        mDialog.setMessage(R.string.toolswap_done);
        mDialog.setPositive(R.string.all_yes, true);
        mDialog.setPositive(R.string.all_yes, (dialog, which) -> restart());
    }

    private void restart() {
        Logger.i("Tool swap: restarting machine.");
        mDialog.setPositive(R.string.home_restart_confirm, false);
        // The screen loses its power as well, there will be no answer.
        addDisposable(getModel().getSlaveComputer().sendGcode("M1999").subscribe(r -> { /**/ }, LogHelper::log));
        addDisposable(Observable.timer(RESTART_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(t -> askForRestart(), LogHelper::log));
    }

    private void cancel() {
        stopCooling();
        addDisposable(setFans(0).subscribe(r -> { /**/ }, LogHelper::log));
        finish();
    }

    private void stopCooling() {
        if (mCoolingSubscription != null) {
            mCoolingSubscription.dispose();
            mCoolingSubscription = null;
        }
    }

    private void finish() {
        mIsRunning = false;
        if (mDialog != null) {
            mDialog.dismiss();
            mDialog = null;
        }
    }

    private void onError(Throwable e) {
        LogHelper.log(e);
        finish();
        showMessage(R.string.toolswap_failed);
    }

    private void dismissProgress() {
        if (mProgressDialog != null) {
            mProgressDialog.dismiss();
            mProgressDialog = null;
        }
    }

    private void showMessage(int message) {
        FabConfirm.create(getContext())
                .setDescription(message)
                .setConfirm(R.string.all_confirm, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private boolean isDual() {
        return getModel().getMachineController().getHeadType() == Constants.HEAD_3DP_DUAL_EXTRUDER;
    }

    private FabPacketContent.MachineStatus getStatus() {
        return getModel().getMachineController().getMachineStatus();
    }
}
