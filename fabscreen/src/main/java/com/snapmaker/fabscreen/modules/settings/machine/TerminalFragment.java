package com.snapmaker.fabscreen.modules.settings.machine;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.modules.common.MachineLogText;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

import butterknife.BindView;
import butterknife.OnClick;
import fabscreen.libraries.legacy.base.BaseFragment;
import fabscreen.libraries.legacy.data.machine.GcodeClient;
import fabscreen.libraries.legacy.data.machine.MachineLog;
import fabscreen.libraries.legacy.data.print.MachinePrintJobState;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.android.schedulers.AndroidSchedulers;

/**
 * Terminal with input, locked while printing.
 */
public class TerminalFragment extends BaseFragment {
    @BindView(R.id.sv_terminal)
    ScrollView mScrollView;
    @BindView(R.id.tv_terminal)
    TextView mTvLog;
    @BindView(R.id.et_terminal)
    EditText mEtCommand;
    @BindView(R.id.btn_terminal_send)
    Button mBtnSend;
    @BindView(R.id.view_terminal_quick)
    ViewGroup mViewQuick;

    private GcodeClient mClient;

    @Override
    protected int getLayoutResID() {
        return R.layout.fragment_settings_terminal;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setTitle(R.string.terminal_title);
        mClient = new GcodeClient(getModel().getSlaveComputer());

        for (int i = 0; i < mViewQuick.getChildCount(); i++) {
            mViewQuick.getChildAt(i).setOnClickListener(v -> send((String) v.getTag()));
        }
        mEtCommand.setOnEditorActionListener((v, actionId, event) -> {
            onClickSend();
            return true;
        });

        MachineLog.getInstance().getChangesObservable()
                .throttleLatest(300, TimeUnit.MILLISECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(version -> MachineLogText.show(mTvLog, mScrollView), LogHelper::log);
    }

    @OnClick(R.id.btn_terminal_send)
    void onClickSend() {
        final String command = mEtCommand.getText().toString().trim().toUpperCase(Locale.US);
        if (command.isEmpty() || !mBtnSend.isEnabled()) return;
        if (send(command)) mEtCommand.setText("");
    }

    private boolean send(String command) {
        if (MachinePrintJobState.isStatePrinting(getModel().getPrintController().getPrintJobState().getValue())) {
            MachineLog.getInstance().add(MachineLog.Type.EVENT, getString(R.string.machine_busy));
            return false;
        }
        mBtnSend.setEnabled(false);
        // Without an answer the command is still running, for example a movement.
        mClient.query(command)
                .onErrorReturnItem("…")
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(reply -> mBtnSend.setEnabled(true), LogHelper::log);
        return true;
    }

    @Override
    protected void back() {
        final InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(mEtCommand.getWindowToken(), 0);
        super.back();
    }
}
