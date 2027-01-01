package com.snapmaker.fabscreen.modules.emergencystop;

import android.widget.Button;
import android.widget.TextView;
import com.orhanobut.logger.Logger;
import fabscreen.libraries.legacy.lib.LogHelper;
import fabscreen.libraries.legacy.view.FabConfirm;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import java.util.concurrent.TimeUnit;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.Nullable;

import com.snapmaker.fabscreen.R;

import butterknife.ButterKnife;
import fabscreen.libraries.legacy.base.BaseActivity;

public class EmergencyStopActivity extends BaseActivity {
    private static final int RESTART_TIMEOUT_SECONDS = 8;

    private boolean mIsTriggerOnPowerUp;
    private AlertDialog mDialog;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_default);
        ButterKnife.bind(this);

        Intent intent = getIntent();
        Bundle bundle = intent.getExtras();
        if (bundle != null) {
            mIsTriggerOnPowerUp = bundle.getBoolean("is_triggered_on_power_up");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        showEmergencyWarningDialog(mIsTriggerOnPowerUp);
    }

    private void showEmergencyWarningDialog(boolean isTriggeredOnPowerUp) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.AppTheme_Dialog);
        if (mDialog != null) {
            if (mDialog.isShowing()) return;
        }
        mDialog = builder.create();
        if (mDialog.getWindow() != null) {
            mDialog.getWindow().setBackgroundDrawableResource(R.color.default_theme_dark_mask);
            mDialog.getWindow().setLayout(280 * 2, WindowManager.LayoutParams.WRAP_CONTENT);
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        View view = inflater.inflate(isTriggeredOnPowerUp
                        ? R.layout.dialog_emergency_stop_warning_2
                        : R.layout.dialog_emergency_stop_warning,
                null);
        final Button restart = view.findViewById(R.id.btn_dialog_emergency_stop_restart);
        final TextView description = view.findViewById(R.id.tv_dialog_emergency_stop_desc);
        restart.setOnClickListener(v -> confirmRestart(restart, description));
        mDialog.setView(view);
        mDialog.setCanceledOnTouchOutside(false);
        mDialog.show();
    }

    private void confirmRestart(Button restart, TextView description) {
        FabConfirm.create(this)
                .setIcon(R.drawable.pic_dialog_warning_72x72)
                .setDescription(R.string.emergency_restart_check)
                .setConfirm(R.string.home_restart_confirm, (dialog, which) -> {
                    dialog.dismiss();
                    restart(restart, description);
                })
                .setCancel(R.string.all_cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void restart(Button restart, TextView description) {
        restart.setEnabled(false);
        Logger.i("Restarting machine after emergency stop.");
        getModel().getSlaveComputer().sendGcode("M1999")
                .as(bindToLifecycle())
                .subscribe(response -> { /**/ }, LogHelper::log);

        // The restart also switches off the screen. Still here: the controller firmware has blocked M1999.
        Observable.timer(RESTART_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(tick -> {
                    description.setText(R.string.emergency_restart_blocked);
                    restart.setEnabled(true);
                }, LogHelper::log);
    }
}
