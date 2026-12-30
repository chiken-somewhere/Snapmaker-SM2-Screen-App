package com.snapmaker.fabscreen.modules.common;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import com.orhanobut.logger.Logger;
import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.modules.guide10wlaser.Guide10wLaserActivity;
import com.snapmaker.fabscreen.modules.guide10wlaser.cameralibration.Guide10wLaserCameraCalibrationStep2Fragment;
import com.snapmaker.fabscreen.modules.guide10wlaser.complete.Guide10wLaserCompleteFragment;
import com.snapmaker.fabscreen.modules.guide10wlaser.thicknessmeasurementcalibration.Guide10wThicknessMeasureCalibrationMeasureFragment;
import com.snapmaker.fabscreen.modules.guide10wlaser.thicknessmeasurementcalibration.Guide10wThicknessMeasureCalibrationPointsFragment;
import com.snapmaker.fabscreen.modules.guide20wlaser.Guide20wLaserActivity;
import com.snapmaker.fabscreen.modules.guide20wlaser.complete.Guide20wLaserCompleteFragment;
import com.snapmaker.fabscreen.modules.guide2wlaser.Guide2wLaserActivity;
import com.snapmaker.fabscreen.modules.guide2wlaser.complete.Guide2wLaserCompleteFragment;
import com.snapmaker.fabscreen.modules.guide3dp.Guide3DPActivity;
import com.snapmaker.fabscreen.modules.guide3dp.calibration.Guide3DPCalibrationFragment;
import com.snapmaker.fabscreen.modules.guide3dp.complete.Guide3DPCompleteFragment;
import com.snapmaker.fabscreen.modules.guide40wlaser.Guide40wLaserActivity;
import com.snapmaker.fabscreen.modules.guide40wlaser.complete.Guide40wLaserCompleteFragment;
import com.snapmaker.fabscreen.modules.guidecnc.GuideCNCActivity;
import com.snapmaker.fabscreen.modules.guidecnc.complete.GuideCNCCompleteFragment;
import com.snapmaker.fabscreen.modules.guidedualextruder.Guide3DPDualExtruderActivity;
import com.snapmaker.fabscreen.modules.guidedualextruder.printcheck.Guide3DPDualExtruderPrintCheckActivity;
import com.snapmaker.fabscreen.modules.guidedualextruder.printcheck.Guide3DPDualExtruderPrintCheckPrintFragment;
import com.snapmaker.fabscreen.modules.guidedualextruder.verticalleveling.GuideDualExtruderVerticalLevellingActivity;
import com.snapmaker.fabscreen.modules.guidedualextruder.verticalleveling.auto.Guide3DPDualExtruderAutoBedLevelingFragment;
import com.snapmaker.fabscreen.modules.guidedualextruder.verticalleveling.auto.Guide3DPDualExtruderAutoZHeightFragment;
import com.snapmaker.fabscreen.modules.guidedualextruder.xycalibration.Guide3DPDualExtruderXYCalibrationPrintFragment;
import com.snapmaker.fabscreen.modules.guidedualextruder.xycalibration.GuideDualExtruderXYCalibrationActivity;
import com.snapmaker.fabscreen.modules.guidelaser.GuideLaserActivity;
import com.snapmaker.fabscreen.modules.guidelaser.autofocus.GuideLaserAutoFocusStep2Fragment;
import com.snapmaker.fabscreen.modules.guidelaser.cameracalibration.GuideLaserCameraCalibrationStep2Fragment;
import com.snapmaker.fabscreen.modules.guidelaser.complete.GuideLaserCompleteFragment;
import com.snapmaker.fabscreen.modules.guiderotary.cnc.GuideRotaryCNCActivity;
import com.snapmaker.fabscreen.modules.guiderotary.cnc.GuideRotaryCNCCompleteFragment;
import com.snapmaker.fabscreen.modules.guiderotary.laser.GuideRotaryLaserActivity;
import com.snapmaker.fabscreen.modules.guiderotary.laser.GuideRotaryLaserCompleteFragment;
import com.snapmaker.fabscreen.modules.guiderotary.laser.GuideRotaryLaserManualFocusStep2Fragment;
import com.snapmaker.fabscreen.modules.home.HomeActivity;
import com.snapmaker.fabscreen.view.FabProgressDialog;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.data.Preferences;
import fabscreen.libraries.legacy.data.ToolSwapPosition;
import fabscreen.libraries.legacy.lib.LogHelper;
import fabscreen.libraries.legacy.view.FabConfirm;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;

/**
 * Adds a skip button to all pages of the beginner guides.
 */
public class GuideSkipButton implements Application.ActivityLifecycleCallbacks {
    /** The machine prints or calibrates by itself on these pages, or the guide is complete. */
    private static final Set<Class<? extends Fragment>> PAGES_WITHOUT_SKIP = new HashSet<>(Arrays.asList(
            Guide10wLaserCameraCalibrationStep2Fragment.class,
            Guide10wLaserCompleteFragment.class,
            Guide10wThicknessMeasureCalibrationMeasureFragment.class,
            Guide10wThicknessMeasureCalibrationPointsFragment.class,
            Guide20wLaserCompleteFragment.class,
            Guide2wLaserCompleteFragment.class,
            Guide3DPCalibrationFragment.class,
            Guide3DPCompleteFragment.class,
            Guide3DPDualExtruderAutoBedLevelingFragment.class,
            Guide3DPDualExtruderAutoZHeightFragment.class,
            Guide3DPDualExtruderPrintCheckPrintFragment.class,
            Guide3DPDualExtruderXYCalibrationPrintFragment.class,
            Guide40wLaserCompleteFragment.class,
            GuideCNCCompleteFragment.class,
            GuideLaserAutoFocusStep2Fragment.class,
            GuideLaserCameraCalibrationStep2Fragment.class,
            GuideLaserCompleteFragment.class,
            GuideRotaryCNCCompleteFragment.class,
            GuideRotaryLaserCompleteFragment.class,
            GuideRotaryLaserManualFocusStep2Fragment.class
    ));

    private final Model mModel;

    public GuideSkipButton(Model model) {
        mModel = model;
    }

    @Override
    public void onActivityStarted(Activity activity) {
        if (!isGuide(activity)) return;
        final ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null || content.findViewById(R.id.btn_guide_skip) != null) return;

        final View button = LayoutInflater.from(activity).inflate(R.layout.view_guide_skip, content, false);
        button.setOnClickListener(v -> confirm(activity));
        content.addView(button);

        // Pages are added on top of each other, the hidden ones do not count.
        final FragmentManager fragmentManager = ((FragmentActivity) activity).getSupportFragmentManager();
        final Runnable update = () -> button.setVisibility(isSkipAllowed(fragmentManager) ? View.VISIBLE : View.GONE);
        fragmentManager.addOnBackStackChangedListener(update::run);
        fragmentManager.registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment fragment) {
                update.run();
            }
        }, false);
        update.run();
    }

    private static boolean isSkipAllowed(FragmentManager fragmentManager) {
        for (Fragment fragment : fragmentManager.getFragments()) {
            if (!fragment.isHidden() && PAGES_WITHOUT_SKIP.contains(fragment.getClass())) return false;
        }
        return true;
    }

    private void confirm(Activity activity) {
        FabConfirm.create(activity)
                .setCanceledOnTouchOutSide(false)
                .setIcon(R.drawable.pic_dialog_warning_72x72)
                .setDescription(R.string.guide_skip_confirm)
                .setConfirm(R.string.all_skip, (dialog, which) -> {
                    dialog.dismiss();
                    skip(activity);
                })
                .setCancel(R.string.all_cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void skip(Activity activity) {
        final FabProgressDialog progress = new FabProgressDialog(activity);
        progress.setMessage(R.string.guide_skip_progress);
        progress.setCancelable(false);
        progress.show();

        // The commands wait in the controller until a movement of the guide is finished.
        switchOff()
                .take(1)
                .observeOn(AndroidSchedulers.mainThread())
                .doFinally(() -> {
                    if (!activity.isDestroyed()) progress.dismiss();
                })
                .subscribe(r -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    Logger.i("Guide skipped: %s", activity.getClass().getSimpleName());
                    setCompleted(activity);
                    activity.startActivity(new Intent(activity, HomeActivity.class)
                            .putExtra(Constants.KEY_IS_FORCE_BACK_HOME, true)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                }, e -> {
                    LogHelper.log(e);
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    FabConfirm.create(activity)
                            .setDescription(R.string.toolswap_failed)
                            .setConfirm(R.string.all_confirm, (dialog, which) -> dialog.dismiss())
                            .show();
                });
    }

    /** Heaters or laser may have been switched on by the guide. */
    private Observable<Boolean> switchOff() {
        final ToolSwapPosition controller = new ToolSwapPosition(mModel);
        switch (mModel.getMachineController().getHeadType()) {
            case Constants.HEAD_3DP_DUAL_EXTRUDER:
                return controller.send("M104 T0 S0")
                        .flatMap(r -> controller.send("M104 T1 S0"))
                        .flatMap(r -> controller.send("M140 S0"));
            case Constants.HEAD_3DP:
                return controller.send("M104 S0").flatMap(r -> controller.send("M140 S0"));
            default:
                return controller.send("M5");
        }
    }

    private static boolean isGuide(Activity activity) {
        return isDualExtruderGuide(activity)
                || activity instanceof Guide3DPActivity
                || activity instanceof GuideLaserActivity
                || activity instanceof Guide10wLaserActivity
                || activity instanceof Guide20wLaserActivity
                || activity instanceof Guide2wLaserActivity
                || activity instanceof Guide40wLaserActivity
                || activity instanceof GuideCNCActivity
                || activity instanceof GuideRotaryCNCActivity
                || activity instanceof GuideRotaryLaserActivity;
    }

    private static boolean isDualExtruderGuide(Activity activity) {
        return activity instanceof Guide3DPDualExtruderActivity
                || activity instanceof GuideDualExtruderVerticalLevellingActivity
                || activity instanceof GuideDualExtruderXYCalibrationActivity
                || activity instanceof Guide3DPDualExtruderPrintCheckActivity;
    }

    /** The home page does not start this guide any more. */
    private void setCompleted(Activity activity) {
        final Preferences preferences = mModel.getPreferences();
        if (isDualExtruderGuide(activity)) {
            preferences.setMachineSetup3DPDualExtruder(true);
        } else if (activity instanceof Guide3DPActivity) {
            preferences.setMachineSetup3DP(true);
        } else if (activity instanceof GuideLaserActivity) {
            preferences.setMachineSetupLaser(true);
        } else if (activity instanceof Guide10wLaserActivity) {
            preferences.setMachineSetup10WLaser(true);
        } else if (activity instanceof Guide20wLaserActivity) {
            preferences.setMachineSetup20WLaser(true);
        } else if (activity instanceof Guide2wLaserActivity) {
            preferences.setMachineSetup2WLaser(true);
        } else if (activity instanceof Guide40wLaserActivity) {
            preferences.setMachineSetup40WLaser(true);
        } else if (activity instanceof GuideCNCActivity) {
            preferences.setMachineSetupCNC(true);
        } else if (activity instanceof GuideRotaryCNCActivity) {
            preferences.setMachineSetupRotaryCNC(true);
        } else if (activity instanceof GuideRotaryLaserActivity) {
            switch (mModel.getMachineController().getHeadType()) {
                case Constants.HEAD_LASER:
                    preferences.setMachineSetupRotaryLaser(true);
                    break;
                case Constants.HEAD_LASER_2W_IR:
                    preferences.setMachineSetupRotary2WLaser(true);
                    break;
                case Constants.HEAD_LASER_10W:
                    preferences.setMachineSetupRotary10WLaser(true);
                    break;
                case Constants.HEAD_LASER_20W:
                    preferences.setMachineSetupRotary20WLaser(true);
                    break;
                case Constants.HEAD_LASER_40W:
                    preferences.setMachineSetupRotary40WLaser(true);
                    break;
                default:
                    break;
            }
        }
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
    }

    @Override
    public void onActivityResumed(Activity activity) {
    }

    @Override
    public void onActivityPaused(Activity activity) {
    }

    @Override
    public void onActivityStopped(Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
    }
}
