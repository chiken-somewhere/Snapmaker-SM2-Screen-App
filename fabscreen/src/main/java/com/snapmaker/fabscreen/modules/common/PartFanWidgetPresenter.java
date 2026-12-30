package com.snapmaker.fabscreen.modules.common;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.snapmaker.fabscreen.R;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.data.print.IPrintController;
import fabscreen.libraries.legacy.lib.LogHelper;
import fabscreen.libraries.legacy.view.RulerView;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.subjects.PublishSubject;

/**
 * Part cooling fans while printing: value in percent and a switch to keep the value until the end of the job.
 */
public class PartFanWidgetPresenter extends BasePresenter {
    private static class FanView {
        TextView value;
        RulerView ruler;
        Button hold;
        final PublishSubject<Integer> changes = PublishSubject.create();
    }

    private final FanView[] mFans = {new FanView(), new FanView()};
    private int mFanCount = 2;
    // The ruler also reports values which are set by code.
    private boolean mIsSyncing = false;

    public PartFanWidgetPresenter(Context context, Model model, CompositeDisposable compositeDisposable) {
        super(context, model, compositeDisposable);
    }

    public void bind(View view, boolean dualExtruder) {
        mFanCount = dualExtruder ? 2 : 1;

        mFans[0].value = view.findViewById(R.id.tv_part_fan_left_value);
        mFans[0].ruler = view.findViewById(R.id.rv_part_fan_left);
        mFans[0].hold = view.findViewById(R.id.btn_part_fan_left_hold);
        mFans[1].value = view.findViewById(R.id.tv_part_fan_right_value);
        mFans[1].ruler = view.findViewById(R.id.rv_part_fan_right);
        mFans[1].hold = view.findViewById(R.id.btn_part_fan_right_hold);

        if (!dualExtruder) {
            TextView title = view.findViewById(R.id.tv_part_fan_left_title);
            title.setText(R.string.part_fan);
            view.findViewById(R.id.view_part_fan_right).setVisibility(View.GONE);
        }

        for (int i = 0; i < mFanCount; i++) {
            bindFan(i);
        }
        update();
    }

    private void bindFan(int which) {
        final FanView fan = mFans[which];
        fan.ruler.setMinValue(0);
        fan.ruler.setMaxValue(100);
        fan.ruler.setOnValueChangedListener(value -> {
            final int percent = Math.round(value);
            fan.value.setText(format(percent));
            if (!mIsSyncing) {
                fan.changes.onNext(percent);
            }
        });
        addDisposable(fan.changes
                .debounce(300, TimeUnit.MILLISECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(percent -> getPrintController().setFan(which, toSpeed(percent), fan.hold.isActivated()), LogHelper::log));

        fan.hold.setOnClickListener(v -> {
            final boolean hold = !fan.hold.isActivated();
            fan.hold.setActivated(hold);
            // Keep the exact value of the job, percent would be rounded.
            int speed = getPrintController().getFanSpeed(which);
            final int percent = parse(fan.value);
            if (toPercent(speed) != percent) speed = toSpeed(percent);
            getPrintController().setFan(which, speed, hold);
            update();
        });
    }

    /** Show the current state of the job. */
    public void update() {
        mIsSyncing = true;
        for (int i = 0; i < mFanCount; i++) {
            final int percent = toPercent(getPrintController().getFanSpeed(i));
            mFans[i].ruler.setCurrentValue(percent);
            mFans[i].value.setText(format(percent));
            mFans[i].hold.setActivated(getPrintController().isFanHeld(i));
        }
        mIsSyncing = false;
    }

    private IPrintController getPrintController() {
        return getModel().getPrintController();
    }

    private static int toSpeed(int percent) {
        return Math.round(percent * 255 / 100f);
    }

    private static int toPercent(int speed) {
        return Math.round(speed * 100 / 255f);
    }

    private static int parse(TextView view) {
        return Integer.parseInt(view.getText().toString().replace("%", "").trim());
    }

    private static String format(int percent) {
        return String.format(Locale.US, "%d %%", percent);
    }
}
