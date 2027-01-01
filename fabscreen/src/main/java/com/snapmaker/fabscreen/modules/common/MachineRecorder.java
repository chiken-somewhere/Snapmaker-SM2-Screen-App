package com.snapmaker.fabscreen.modules.common;

import fabscreen.libraries.legacy.data.machine.SecondHead;
import android.content.Context;

import com.snapmaker.fabscreen.R;

import java.util.concurrent.TimeUnit;

import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.MachineController;
import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.data.machine.MachineLog;
import fabscreen.libraries.legacy.data.machine.TemperatureHistory;
import fabscreen.libraries.legacy.data.print.MachinePrintJobState;
import fabscreen.libraries.legacy.data.print.PauseReason;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;

/**
 * Records temperatures and events as long as the app is running.
 */
public class MachineRecorder {
    private static final int TOOL_INTERVAL_SECONDS = 3;

    private final Context mContext;
    private final Model mModel;
    private final CompositeDisposable mDisposables = new CompositeDisposable();
    private MachinePrintJobState mLastState = MachinePrintJobState.PRINT_JOB_STATE_IDLE;

    public MachineRecorder(Context context, Model model) {
        mContext = context;
        mModel = model;
    }

    public void start() {
        final MachineController machine = mModel.getMachineController();
        SecondHead.getInstance().start(mModel);
        mDisposables.add(machine.getMachineStatusObservable()
                .subscribe(status -> TemperatureHistory.getInstance().add(System.currentTimeMillis(), status), LogHelper::log));

        mDisposables.add(machine.getPrintJobStateObservable()
                .distinctUntilChanged()
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::onPrintState, LogHelper::log));

        mDisposables.add(machine.getPauseReasonObservable()
                .distinctUntilChanged()
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::onPause, LogHelper::log));

        // The tool is changed by the print job, the screen has to ask for it.
        mDisposables.add(Observable.interval(TOOL_INTERVAL_SECONDS, TimeUnit.SECONDS)
                .filter(tick -> machine.getHeadType() == Constants.HEAD_3DP_DUAL_EXTRUDER
                        && mLastState == MachinePrintJobState.PRINT_JOB_STATE_PRINTING)
                .concatMap(tick -> mModel.getSlaveComputer().getActivatedExtruder()
                        .take(1)
                        .timeout(2, TimeUnit.SECONDS)
                        .onErrorResumeNext(Observable.empty()))
                .map(side -> SecondHead.getInstance().isOnline() ? SecondHead.getInstance().getState().tool : side)
                .distinctUntilChanged()
                .subscribe(tool -> MachineLog.getInstance().add(MachineLog.Type.EVENT, "T" + tool), LogHelper::log));
    }

    private void onPrintState(MachinePrintJobState state) {
        switch (state) {
            case PRINT_JOB_STATE_STARTING:
                event(R.string.log_print_started);
                break;
            case PRINT_JOB_STATE_RESUMING:
                event(R.string.log_print_resumed);
                break;
            case PRINT_JOB_STATE_FINISHED:
                event(R.string.log_print_finished);
                break;
            case PRINT_JOB_STATE_IDLE:
                if (MachinePrintJobState.isStatePrinting(mLastState.getValue())) event(R.string.log_print_stopped);
                break;
            default:
                break;
        }
        mLastState = state;
    }

    private void onPause(PauseReason reason) {
        switch (reason) {
            case USER:
                event(R.string.log_pause_user);
                break;
            case FILAMENT:
                event(R.string.log_pause_filament);
                break;
            case NOZZLE_LIFTED:
                event(R.string.log_pause_lift);
                break;
            case DOOR:
                event(R.string.log_pause_door);
                break;
            case CONTROLLER:
                event(R.string.log_pause_controller);
                break;
            default:
                break;
        }
    }

    private void event(int text) {
        MachineLog.getInstance().add(MachineLog.Type.EVENT, mContext.getString(text));
    }
}
