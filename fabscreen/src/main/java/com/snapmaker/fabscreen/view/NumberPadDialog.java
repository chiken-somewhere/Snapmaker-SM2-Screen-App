package com.snapmaker.fabscreen.view;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.snapmaker.fabscreen.R;

import fabscreen.libraries.legacy.lib.DimensUtils;

/**
 * Number input without the Android keyboard, which stays hidden while a USB keyboard is connected.
 */
public class NumberPadDialog extends Dialog {
    private static final int MAX_LENGTH = 9;
    private static final String MINUS = "-";
    private static final String KEY_CLEAR = "C";
    private static final String KEY_POINT = ".";

    public interface OnConfirmListener {
        void onConfirm(String value);
    }

    private final String mTitle;
    private final OnConfirmListener mListener;
    private String mValue;
    private boolean mIsUntouched = true;
    private boolean mIsNegativeAllowed = false;

    public NumberPadDialog(@NonNull Context context, String title, String value, OnConfirmListener listener) {
        super(context);
        mTitle = title;
        mValue = value;
        mListener = listener;
    }

    public NumberPadDialog allowNegative() {
        mIsNegativeAllowed = true;
        return this;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.dialog_number_pad);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(R.drawable.progress_dialog_background);
            window.setLayout(DimensUtils.dp2px(280, getContext()), WindowManager.LayoutParams.WRAP_CONTENT);
        }

        TextView title = findViewById(R.id.tv_number_pad_title);
        title.setText(mTitle);
        bindKeys(findViewById(R.id.view_number_pad_keys));
        final View sign = findViewById(R.id.btn_number_pad_sign);
        sign.setVisibility(mIsNegativeAllowed ? View.VISIBLE : View.GONE);
        sign.setOnClickListener(v -> {
            if (!mValue.isEmpty()) {
                mValue = mValue.startsWith(MINUS) ? mValue.substring(1) : MINUS + mValue;
            }
            showValue();
        });
        findViewById(R.id.btn_number_pad_cancel).setOnClickListener(v -> dismiss());
        findViewById(R.id.btn_number_pad_ok).setOnClickListener(v -> {
            dismiss();
            if (!mValue.isEmpty()) mListener.onConfirm(mValue);
        });
        showValue();
    }

    private void bindKeys(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof ViewGroup) {
                bindKeys((ViewGroup) child);
            } else {
                child.setOnClickListener(v -> onKey((String) v.getTag()));
            }
        }
    }

    private void onKey(String key) {
        // The first key replaces the old value.
        if (mIsUntouched || KEY_CLEAR.equals(key)) mValue = "";
        mIsUntouched = false;
        if (KEY_CLEAR.equals(key)) {
            showValue();
            return;
        }
        if (KEY_POINT.equals(key)) {
            if (mValue.contains(KEY_POINT)) return;
            if (mValue.isEmpty()) mValue = "0";
        }
        if (mValue.length() < MAX_LENGTH) mValue += key;
        showValue();
    }

    private void showValue() {
        TextView value = findViewById(R.id.tv_number_pad_value);
        value.setText(mValue);
    }
}
