package com.snapmaker.fabscreen.modules.common;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.view.NumberPadDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.data.machine.SecondHead;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;

/**
 * Speed or flow of each nozzle while printing. The speed can also be changed for all nozzles at once.
 */
public class ToolPercentWidgetPresenter extends BasePresenter {
    private static final int SPEED_MIN = 10;
    private static final int SPEED_MAX = 300;
    private static final int SPEED_STEP = 5;
    private static final int FLOW_MIN = 50;
    private static final int FLOW_MAX = 150;
    private static final int FLOW_STEP = 1;

    private class Row {
        private final int mTool;
        private final View mView;
        private final TextView mTvName;
        private final TextView mTvValue;
        private final PendingValue mPending;

        Row(int tool, ViewGroup parent) {
            mTool = tool;
            mView = LayoutInflater.from(getContext()).inflate(R.layout.item_tool_percent, parent, false);
            parent.addView(mView);
            mTvName = mView.findViewById(R.id.tv_tool_percent_name);
            mTvValue = mView.findViewById(R.id.tv_tool_percent_value);
            if (tool == SecondHead.ALL_TOOLS) {
                mTvName.setText(R.string.tool_all);
            } else {
                mTvName.setText("T" + tool);
            }

            mPending = mIsSpeed
                    ? new PendingValue(getCompositeDisposable(), SPEED_MIN, SPEED_MAX, value -> send(SecondHead.getSpeedCommand(mTool, Math.round(value))))
                    : new PendingValue(getCompositeDisposable(), FLOW_MIN, FLOW_MAX, value -> send(SecondHead.getFlowCommand(mTool, Math.round(value))));
            final int step = mIsSpeed ? SPEED_STEP : FLOW_STEP;
            mView.findViewById(R.id.btn_tool_percent_down).setOnClickListener(v -> set(get() - step));
            mView.findViewById(R.id.btn_tool_percent_up).setOnClickListener(v -> set(get() + step));
            mTvValue.setOnClickListener(v -> new NumberPadDialog(getContext(), mTvName.getText() + " (%)", String.valueOf(get()), text -> {
                try {
                    set(Math.round(Float.parseFloat(text)));
                } catch (NumberFormatException e) {
                    LogHelper.log(e);
                }
            }).show());
        }

        private void set(int value) {
            mPending.set(value);
            show();
        }

        private int get() {
            final SecondHead.State state = SecondHead.getInstance().getState();
            final int tool = mTool == SecondHead.ALL_TOOLS ? state.tool : mTool;
            return Math.round(mPending.get(mIsSpeed ? state.speeds[tool] : state.flows[tool]));
        }

        void show() {
            final boolean isAllRow = mTool == SecondHead.ALL_TOOLS;
            final boolean isConnected = mTool < SecondHead.FIRST_TOOL || SecondHead.getInstance().isVisible(getModel());
            mView.setVisibility(isAllRow == mIsForAll && isConnected ? View.VISIBLE : View.GONE);
            mTvValue.setText(String.format(Locale.US, "%d %%", get()));
            mTvName.setTextColor(ContextCompat.getColor(getContext(), SecondHead.getInstance().getState().tool == mTool
                    ? R.color.default_theme_secondary : R.color.default_theme_title));
        }
    }

    private final boolean mIsSpeed;
    private final List<Row> mRows = new ArrayList<>();
    /** One value for all nozzles, only for the speed. */
    private boolean mIsForAll = false;

    public ToolPercentWidgetPresenter(Context context, Model model, CompositeDisposable compositeDisposable, boolean isSpeed) {
        super(context, model, compositeDisposable);
        mIsSpeed = isSpeed;
    }

    public void bind(View view) {
        final TextView title = view.findViewById(R.id.tv_tool_percent_title);
        title.setText(mIsSpeed ? R.string.print_feed_rate : R.string.print_flow_rate);

        final ViewGroup rows = view.findViewById(R.id.view_tool_percent_rows);
        if (mIsSpeed) {
            final Row all = new Row(SecondHead.ALL_TOOLS, rows);
            mRows.add(all);
            mIsForAll = SecondHead.getInstance().getState().hasSameSpeed();
            final Button button = view.findViewById(R.id.btn_tool_percent_all);
            button.setActivated(mIsForAll);
            button.setOnClickListener(v -> {
                mIsForAll = !mIsForAll;
                button.setActivated(mIsForAll);
                // From now on all nozzles have the speed of the selected one.
                if (mIsForAll) all.set(all.get());
                show();
            });
        } else {
            view.findViewById(R.id.view_tool_percent_all).setVisibility(View.GONE);
        }
        for (int tool = 0; tool < SecondHead.TOOLS; tool++) {
            mRows.add(new Row(tool, rows));
        }

        addDisposable(SecondHead.getInstance().getStateObservable()
                .filter(state -> state.isSupported)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(state -> show(), LogHelper::log));
    }

    private void show() {
        for (Row row : mRows) row.show();
    }

    private void send(String command) {
        addDisposable(getModel().getSlaveComputer().sendGcode(command)
                .take(1)
                .subscribe(response -> { /**/ }, LogHelper::log));
    }
}
