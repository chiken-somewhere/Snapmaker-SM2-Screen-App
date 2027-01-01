package com.snapmaker.fabscreen.modules.vibration;

import android.os.Bundle;

import androidx.annotation.Nullable;

import com.snapmaker.fabscreen.R;

import fabscreen.libraries.legacy.base.BaseActivity;

public class VibrationCalibrationActivity extends BaseActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_default);
        if (savedInstanceState == null) {
            addFragment(R.id.fragment_container, new VibrationCalibrationFragment());
        }
    }
}
