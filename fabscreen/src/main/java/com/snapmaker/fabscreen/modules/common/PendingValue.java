package com.snapmaker.fabscreen.modules.common;

import java.util.concurrent.TimeUnit;

import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.subjects.PublishSubject;

/** A value that was changed on the screen and is not confirmed by the controller yet. */
class PendingValue {
    private static final int SEND_DELAY_MS = 400;
    /** So long the own value is shown, then the one of the controller. */
    private static final long CONFIRM_MS = 6000;

    interface OnSendListener {
        void send(float value);
    }

    private final PublishSubject<Float> mChanges = PublishSubject.create();
    private final float mMin;
    private final float mMax;
    private float mValue;
    private long mTime = 0;

    PendingValue(CompositeDisposable disposables, float min, float max, OnSendListener listener) {
        mMin = min;
        mMax = max;
        disposables.add(mChanges
                .debounce(SEND_DELAY_MS, TimeUnit.MILLISECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(listener::send, LogHelper::log));
    }

    void set(float value) {
        mValue = Math.max(mMin, Math.min(mMax, value));
        mTime = System.currentTimeMillis();
        mChanges.onNext(mValue);
    }

    float get(float reported) {
        return System.currentTimeMillis() - mTime < CONFIRM_MS ? mValue : reported;
    }
}
