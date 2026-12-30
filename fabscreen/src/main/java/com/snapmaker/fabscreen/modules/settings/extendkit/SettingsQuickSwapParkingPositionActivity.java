package com.snapmaker.fabscreen.modules.settings.extendkit;

import android.os.Bundle;
import android.view.WindowManager;

import androidx.annotation.Nullable;

import com.snapmaker.fabscreen.R;

import fabscreen.libraries.legacy.base.BaseActivity;

public class SettingsQuickSwapParkingPositionActivity extends BaseActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_default);
        // The input fields are at the top, the keyboard must not squeeze the page.
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);

        startQuickSwapSetUpParkingPosition();
    }

    public void startQuickSwapSetUpParkingPosition() {
        SettingsQuickSwapParkingPositionFragment fragment = new SettingsQuickSwapParkingPositionFragment();
        addFragment(R.id.fragment_container, fragment);
    }

}
