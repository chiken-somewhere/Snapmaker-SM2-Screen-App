package com.snapmaker.fabscreen.modules.vibration;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.orhanobut.logger.Logger;
import com.snapmaker.fabscreen.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.data.machine.GcodeClient;
import fabscreen.libraries.legacy.data.machine.MachineParameters;
import fabscreen.libraries.legacy.data.print.MachinePrintJobState;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.Observable;
import io.reactivex.schedulers.Schedulers;

/**
 * Calibration of the vibration compensation with the ringing tower of Snapmaker.
 * <p>
 * The tower changes frequency, speed and acceleration. They are stored here before and restored after printing.
 * The state is persistent, the app may be closed between printing and measuring.
 */
public class VibrationCalibration {
    enum State {NONE, PRINTING, MEASURE}

    /** The compensation could not be switched on. */
    static class NotEnabledException extends Exception {
    }

    /** The firmware has no vibration compensation. */
    static class NotSupportedException extends Exception {
    }

    static final float MIN_HEIGHT = 1f;
    static final float MAX_HEIGHT = 60f;
    private static final int MIN_SHAPER_MODE = 10;
    /** EI, recommended by Snapmaker. */
    private static final int DEFAULT_SHAPER_MODE = 14;
    private static final int PRINT_TIME_SECONDS = 46 * 60;

    private static final String FILE_PREFIX = "ringing_tower_";
    private static final String KEY_STATE = "state";
    private static final String KEY_ORIGINAL = "original";
    private static final String KEY_PREPARED = "prepared";

    private final Context mContext;
    private final Model mModel;
    private final GcodeClient mClient;
    private final SharedPreferences mPreferences;

    public VibrationCalibration(Context context, Model model) {
        mContext = context.getApplicationContext();
        mModel = model;
        mClient = new GcodeClient(model.getSlaveComputer());
        mPreferences = mContext.getSharedPreferences("vibration_calibration", Context.MODE_PRIVATE);
    }

    State getState() {
        return State.valueOf(mPreferences.getString(KEY_STATE, State.NONE.name()));
    }

    /** The tower was just printed and has to be measured. */
    public boolean isMeasuringPending() {
        return getState() == State.MEASURE && isTower();
    }

    private void setState(State state) {
        mPreferences.edit().putString(KEY_STATE, state.name()).apply();
    }

    /** Same formula as used for the tower. */
    static float getFrequency(float height) {
        return 15f + 45f * (height / 0.2f - 2f) / 297f;
    }

    private static int getMode(MachineParameters parameters) throws NotSupportedException {
        final String mode = parameters.getValue("M493 S");
        if (mode == null) throw new NotSupportedException();
        return (int) Double.parseDouble(mode);
    }

    /** M493 first, changing the mode resets speed and acceleration. */
    private static List<String> getCommands(MachineParameters parameters) {
        return parameters.getCommands("M493", "M201", "M203", "M204");
    }

    private void store(String key, MachineParameters parameters) {
        mPreferences.edit().putString(key, TextUtils.join("\n", getCommands(parameters))).apply();
    }

    private Observable<Boolean> restore(String key) {
        final String commands = mPreferences.getString(key, "");
        return mClient.send(commands.isEmpty() ? Collections.<String>emptyList() : Arrays.asList(commands.split("\n")));
    }

    /** Current state of the compensation, empty if it is off. */
    Observable<String> getDescription() {
        return mClient.readParameters().map(parameters -> {
            if (getMode(parameters) < MIN_SHAPER_MODE) return "";
            return String.format(Locale.US, "X %s Hz, Y %s Hz", parameters.getValue("M493 A"), parameters.getValue("M493 B"));
        });
    }

    /**
     * Stores the settings and switches the compensation on. This is not possible while printing,
     * the tower would be printed without compensation.
     */
    Observable<Boolean> prepare() {
        return mClient.readParameters()
                .flatMap(original -> {
                    final boolean isOn = getMode(original) >= MIN_SHAPER_MODE;
                    store(KEY_ORIGINAL, original);
                    return isOn ? Observable.just(original)
                            : mClient.send("M493 S" + DEFAULT_SHAPER_MODE).flatMap(r -> mClient.readParameters());
                })
                .map(prepared -> {
                    if (getMode(prepared) < MIN_SHAPER_MODE) throw new NotEnabledException();
                    store(KEY_PREPARED, prepared);
                    return true;
                });
    }

    /** For a firmware that switches the compensation only when starting. */
    Observable<Boolean> enableWithRestart() {
        return mClient.send(Arrays.asList("M493 S" + DEFAULT_SHAPER_MODE, "M500"))
                .doOnNext(r -> mModel.getSlaveComputer().sendGcode("M1999").subscribe(a -> { /* screen restarts too */ }, LogHelper::log));
    }

    /** Copies the tower for this machine into the workspace. */
    Observable<Boolean> loadTower() {
        return Observable.fromCallable(this::copyTower)
                .subscribeOn(Schedulers.io())
                .map(file -> {
                    mModel.getPrintController().reset();
                    mModel.getPrintController().setOverrideFeedRate(100);
                    mModel.getWorkspace().setPrintSource(Constants.PRINT_SOURCE_INTERNAL_NOT_RECOVERABLE_FILES);
                    mModel.getWorkspace().setEstimatedTime(PRINT_TIME_SECONDS);
                    mModel.getWorkspace().setRemotePrintToWorkSpace(file);
                    setState(State.PRINTING);
                    return true;
                });
    }

    private File copyTower() throws IOException {
        final int resource;
        final String name;
        switch (mModel.getMachineController().getMachineModel()) {
            case Constants.MACHINE_MODEL_SNAPMAKER_A150:
                resource = R.raw.a150_ringing_tower;
                name = FILE_PREFIX + "A150.gcode";
                break;
            case Constants.MACHINE_MODEL_SNAPMAKER_A250:
                resource = R.raw.a250_ringing_tower;
                name = FILE_PREFIX + "A250.gcode";
                break;
            case Constants.MACHINE_MODEL_SNAPMAKER_A350:
                resource = R.raw.a350_ringing_tower;
                name = FILE_PREFIX + "A350.gcode";
                break;
            default:
                throw new IOException("Unknown machine model");
        }

        final File file = new File(mModel.getWorkspace().getWorkspaceDir(), name);
        int lines = 0;
        try (InputStream input = mContext.getResources().openRawResource(resource);
             FileOutputStream output = new FileOutputStream(file)) {
            final byte[] buffer = new byte[16 * 1024];
            int length;
            while ((length = input.read(buffer)) != -1) {
                output.write(buffer, 0, length);
                for (int i = 0; i < length; i++) {
                    if (buffer[i] == '\n') lines++;
                }
            }
        }
        mModel.getWorkspace().setFileTotalLineCount(lines);
        return file;
    }

    /** Called once by the application, restores the settings when the tower is finished or stopped. */
    public void observePrint() {
        final MachinePrintJobState[] last = {MachinePrintJobState.PRINT_JOB_STATE_IDLE};
        mModel.getMachineController().getPrintJobStateObservable()
                .distinctUntilChanged()
                .subscribe(state -> {
                    final boolean wasPrinting = MachinePrintJobState.isStatePrinting(last[0].getValue());
                    last[0] = state;
                    if (getState() != State.PRINTING || !wasPrinting) return;
                    if (state == MachinePrintJobState.PRINT_JOB_STATE_FINISHED && isTower()) {
                        afterPrint(KEY_PREPARED, State.MEASURE);
                    } else if (state == MachinePrintJobState.PRINT_JOB_STATE_FINISHED
                            || state == MachinePrintJobState.PRINT_JOB_STATE_STOPPED
                            || state == MachinePrintJobState.PRINT_JOB_STATE_IDLE) {
                        afterPrint(KEY_ORIGINAL, State.NONE);
                    }
                }, LogHelper::log);
    }

    /** False if the tower was not started and something else was printed instead. */
    private boolean isTower() {
        return mModel.getWorkspace().getFileName().startsWith(FILE_PREFIX);
    }

    private void afterPrint(String key, State next) {
        setState(next);
        // The mode can only be changed when the controller is idle.
        mModel.getMachineController().getMachineStatusObservable()
                .filter(status -> status.printerStatus == 0)
                .take(1)
                .flatMap(status -> restore(key))
                .subscribe(r -> Logger.i("Settings restored after the ringing tower."), LogHelper::log);
    }

    /** Stores the measured frequencies. */
    Observable<Boolean> save(float heightX, float heightY) {
        final String x = String.format(Locale.US, "%.2f", getFrequency(heightX));
        final String y = String.format(Locale.US, "%.2f", getFrequency(heightY));
        return restore(KEY_PREPARED)
                .flatMap(r -> mClient.send("M493 A" + x + " B" + y))
                .flatMap(r -> mClient.readParameters())
                .flatMap(parameters -> {
                    if (getMode(parameters) < MIN_SHAPER_MODE
                            || !MachineParameters.isSame(parameters.getValue("M493 A"), x)
                            || !MachineParameters.isSame(parameters.getValue("M493 B"), y)) {
                        return Observable.<Boolean>error(new NotEnabledException());
                    }
                    return mClient.send("M500");
                })
                .doOnNext(r -> setState(State.NONE));
    }

    /** Back to the settings before the calibration. */
    Observable<Boolean> cancel() {
        return restore(KEY_ORIGINAL).doOnNext(r -> setState(State.NONE));
    }
}
