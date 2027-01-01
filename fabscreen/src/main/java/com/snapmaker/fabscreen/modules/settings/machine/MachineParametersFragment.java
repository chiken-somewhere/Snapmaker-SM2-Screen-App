package com.snapmaker.fabscreen.modules.settings.machine;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.snapmaker.fabscreen.FabScreenApplication;
import com.snapmaker.fabscreen.R;
import com.snapmaker.fabscreen.view.NumberPadDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import butterknife.BindView;
import butterknife.OnClick;
import fabscreen.libraries.legacy.base.BaseFragment;
import fabscreen.libraries.legacy.data.machine.GcodeClient;
import fabscreen.libraries.legacy.data.machine.MachineParameters;
import fabscreen.libraries.legacy.lib.LogHelper;
import fabscreen.libraries.legacy.lib.file.IFileManager;
import fabscreen.libraries.legacy.view.FabConfirm;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;

/**
 * Shows everything that M503 reports. Values can be changed, saved with M500 and backed up on a USB stick.
 */
public class MachineParametersFragment extends BaseFragment {
    @BindView(R.id.lv_machine_parameters)
    ListView mListView;
    @BindView(R.id.tv_machine_parameters_info)
    TextView mTvInfo;
    @BindView(R.id.btn_machine_parameters_backup)
    Button mBtnBackup;
    @BindView(R.id.btn_machine_parameters_restore)
    Button mBtnRestore;
    @BindView(R.id.btn_machine_parameters_discard)
    Button mBtnDiscard;
    @BindView(R.id.btn_machine_parameters_save)
    Button mBtnSave;

    private final Adapter mAdapter = new Adapter();
    private GcodeClient mClient;
    private IFileManager mFileManager;
    /** Values at the time of opening or saving, to mark changes. */
    private MachineParameters mSaved;
    private MachineParameters mCurrent;
    private String mReply = "";
    private boolean mIsBusy = true;

    @Override
    protected int getLayoutResID() {
        return R.layout.fragment_settings_machine_parameters;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setTitle(R.string.machine_title);
        mClient = new GcodeClient(getModel().getSlaveComputer());
        mFileManager = FabScreenApplication.getInstance().getFabUsbFileManager();

        mListView.setAdapter(mAdapter);
        mListView.setOnItemClickListener((parent, v, position, id) -> onClickItem(mAdapter.getItem(position)));
        run(Observable.just(true), R.string.machine_hint, true);
    }

    /** Runs the commands and reads the settings again. */
    private void run(Observable<Boolean> action, int doneInfo, boolean isSaved) {
        setBusy(true);
        mTvInfo.setText(R.string.machine_loading);
        action.take(1)
                .flatMap(result -> mClient.query("M503"))
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(reply -> {
                    show(reply, isSaved);
                    mTvInfo.setText(mCurrent.isEmpty() ? R.string.toolswap_failed : doneInfo);
                    setBusy(false);
                }, this::onFailed);
    }

    private void show(String reply, boolean isSaved) {
        mReply = reply;
        mCurrent = MachineParameters.parse(reply);
        if (isSaved || mSaved == null) mSaved = mCurrent;
        mAdapter.notifyDataSetChanged();
    }

    private void onFailed(Throwable e) {
        LogHelper.log(e);
        mTvInfo.setText(R.string.toolswap_failed);
        setBusy(false);
    }

    private void setBusy(boolean isBusy) {
        mIsBusy = isBusy;
        final boolean hasValues = mCurrent != null && !mCurrent.isEmpty();
        mBtnBackup.setEnabled(!isBusy && hasValues);
        mBtnRestore.setEnabled(!isBusy && hasValues);
        mBtnDiscard.setEnabled(!isBusy && hasChanges());
        mBtnSave.setEnabled(!isBusy && hasChanges());
    }

    private boolean hasChanges() {
        if (mCurrent == null || mSaved == null) return false;
        for (MachineParameters.Item item : mCurrent.getItems()) {
            if (item.parameter != null && mCurrent.isChanged(item.parameter, mSaved)) return true;
        }
        return false;
    }

    private boolean isMachineIdle() {
        if (getModel().getMachineController().getMachineStatus().printerStatus == 0) return true;
        mTvInfo.setText(R.string.machine_busy);
        return false;
    }

    private void onClickItem(MachineParameters.Item item) {
        if (mIsBusy || item == null || item.parameter == null || !isMachineIdle()) return;
        switch (item.parameter.getAccess()) {
            case READ_ONLY:
                mTvInfo.setText(R.string.machine_read_only);
                break;
            case EXPERT:
                FabConfirm.create(requireContext())
                        .setIcon(R.drawable.pic_dialog_warning_72x72)
                        .setDescription(R.string.machine_expert_warning)
                        .setConfirm(R.string.all_continue, (dialog, which) -> {
                            dialog.dismiss();
                            edit(item.parameter);
                        })
                        .setCancel(R.string.all_cancel, (dialog, which) -> dialog.dismiss())
                        .show();
                break;
            default:
                edit(item.parameter);
                break;
        }
    }

    private void edit(MachineParameters.Parameter parameter) {
        new NumberPadDialog(requireContext(), parameter.getKey(), parameter.value, value -> {
            final double number;
            try {
                number = Double.parseDouble(value);
            } catch (NumberFormatException e) {
                return;
            }
            if (!Double.isNaN(number)) run(mClient.send(parameter.toCommand(value)), R.string.machine_changed, false);
        }).allowNegative().show();
    }

    @OnClick(R.id.btn_machine_parameters_save)
    void onClickSave() {
        if (isMachineIdle()) run(mClient.send("M500"), R.string.toolswap_saved, true);
    }

    @OnClick(R.id.btn_machine_parameters_discard)
    void onClickDiscard() {
        if (isMachineIdle()) run(mClient.send("M501"), R.string.machine_discarded, true);
    }

    // Backup

    @OnClick(R.id.btn_machine_parameters_backup)
    void onClickBackup() {
        setBusy(true);
        MachineBackup.save(mFileManager, getModel().getMachineController().getMachineModel(),
                getModel().getMachineController().getHeadType(), mReply)
                .as(bindToLifecycle())
                .subscribe(name -> {
                    mTvInfo.setText(name.isEmpty() ? getString(R.string.machine_no_usb) : getString(R.string.machine_backup_done, name));
                    setBusy(false);
                }, this::onUsbFailed);
    }

    private void onUsbFailed(Throwable e) {
        LogHelper.log(e);
        mTvInfo.setText(R.string.machine_no_usb);
        setBusy(false);
    }

    @OnClick(R.id.btn_machine_parameters_restore)
    void onClickRestore() {
        if (!isMachineIdle()) return;
        setBusy(true);
        MachineBackup.load(mFileManager)
                .as(bindToLifecycle())
                .subscribe(backups -> {
                    setBusy(false);
                    if (backups.isEmpty()) {
                        mTvInfo.setText(R.string.machine_no_backup);
                    } else {
                        choose(backups);
                    }
                }, this::onUsbFailed);
    }

    private AlertDialog.Builder createDialog() {
        return new AlertDialog.Builder(requireContext(), android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    private void choose(TreeMap<String, MachineBackup> backups) {
        final String[] names = backups.keySet().toArray(new String[0]);
        createDialog()
                .setTitle(R.string.machine_restore)
                .setItems(names, (dialog, which) -> review(backups.get(names[which])))
                .setNegativeButton(R.string.all_cancel, null)
                .show();
    }

    private void review(MachineBackup backup) {
        if (!backup.fits(getModel().getMachineController().getMachineModel(), getModel().getMachineController().getHeadType())) {
            mTvInfo.setText(R.string.machine_backup_other);
            return;
        }

        final List<MachineParameters.Change> changes = mCurrent.getChangesTo(backup.parameters);
        final boolean isMeshOffered = mCurrent.hasSameGrid(backup.parameters) && !mCurrent.hasSameMesh(backup.parameters);
        if (changes.isEmpty() && !isMeshOffered) {
            mTvInfo.setText(R.string.machine_backup_same);
            return;
        }

        final StringBuilder text = new StringBuilder();
        for (MachineParameters.Change change : changes) {
            text.append(change.parameter.getKey()).append(":  ")
                    .append(change.parameter.value).append(" → ").append(change.newValue).append('\n');
        }
        text.append('\n').append(getString(R.string.machine_backup_small_values));

        final CheckBox mesh = new CheckBox(requireContext());
        mesh.setText(R.string.machine_restore_mesh);
        mesh.setVisibility(isMeshOffered ? View.VISIBLE : View.GONE);
        createDialog()
                .setTitle(R.string.machine_restore)
                .setMessage(text)
                .setView(mesh)
                .setPositiveButton(R.string.machine_restore_apply, (dialog, which) -> restore(backup.parameters, mesh.isChecked()))
                .setNegativeButton(R.string.all_cancel, null)
                .show();
    }

    private void restore(MachineParameters backup, boolean withMesh) {
        if (!isMachineIdle()) return;
        setBusy(true);
        mTvInfo.setText(R.string.machine_restoring);
        final boolean isLevelingActive = "1".equals(mCurrent.getValue("M420 S"));

        // Changing the mode of the vibration compensation resets speeds, so it comes first.
        final List<String> first = new ArrayList<>();
        for (MachineParameters.Change change : mCurrent.getChangesTo(backup)) {
            if (change.parameter.code.equals("M493")) first.add(change.toCommand());
        }

        mClient.send(first)
                .flatMap(r -> mClient.readParameters())
                .flatMap(now -> {
                    final List<String> commands = new ArrayList<>();
                    for (MachineParameters.Change change : now.getChangesTo(backup)) commands.add(change.toCommand());
                    if (withMesh) {
                        commands.add("M420 S0");
                        commands.addAll(backup.getMeshCommands());
                        if (isLevelingActive) commands.add("M420 S1");
                    }
                    return mClient.send(commands);
                })
                .flatMap(r -> mClient.query("M503"))
                .flatMap(reply -> {
                    final MachineParameters now = MachineParameters.parse(reply);
                    if (now.isEmpty() || (withMesh && !now.hasSameMesh(backup))) {
                        // Never keep a leveling that is only partly restored.
                        return mClient.send("M501").flatMap(r -> mClient.query("M503")).map(old -> new Result(old, null));
                    }
                    final StringBuilder rejected = new StringBuilder();
                    for (MachineParameters.Change change : now.getChangesTo(backup)) {
                        rejected.append(rejected.length() == 0 ? "" : ", ").append(change.parameter.getKey());
                    }
                    return mClient.send("M500").map(r -> new Result(reply, rejected.toString()));
                })
                .observeOn(AndroidSchedulers.mainThread())
                .as(bindToLifecycle())
                .subscribe(result -> {
                    show(result.reply, true);
                    setBusy(false);
                    if (result.rejected == null) {
                        mTvInfo.setText(R.string.machine_restore_failed);
                    } else if (result.rejected.isEmpty()) {
                        mTvInfo.setText(withMesh ? R.string.machine_restored_mesh : R.string.machine_restored);
                    } else {
                        mTvInfo.setText(getString(R.string.machine_restored_partly, result.rejected));
                    }
                }, this::onFailed);
    }

    private static class Result {
        final String reply;
        /** Values the firmware did not accept, null if everything was undone. */
        final String rejected;

        Result(String reply, String rejected) {
            this.reply = reply;
            this.rejected = rejected;
        }
    }

    @Override
    protected void back() {
        if (!hasChanges()) {
            super.back();
            return;
        }
        FabConfirm.create(requireContext())
                .setDescription(R.string.machine_unsaved)
                .setConfirm(R.string.all_yes, (dialog, which) -> {
                    dialog.dismiss();
                    super.back();
                })
                .setCancel(R.string.all_no, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            if (mCurrent == null) return 0;
            return mCurrent.getItems().size() + (mCurrent.hasMesh() ? 1 : 0);
        }

        /** @return null for the row of the leveling */
        @Override
        public MachineParameters.Item getItem(int position) {
            return position < mCurrent.getItems().size() ? mCurrent.getItems().get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final View view = convertView != null ? convertView
                    : LayoutInflater.from(requireContext()).inflate(R.layout.item_machine_parameter, parent, false);
            final TextView name = view.findViewById(R.id.tv_machine_parameter_name);
            final TextView value = view.findViewById(R.id.tv_machine_parameter_value);
            final MachineParameters.Item item = getItem(position);

            int color = R.color.default_theme_title;
            String valueText = "";
            if (item == null) {
                name.setText(R.string.machine_mesh);
                valueText = mCurrent.getMeshDescription();
                color = R.color.custom_grey_500;
            } else if (item.heading != null) {
                name.setText(item.heading);
                color = R.color.default_theme_secondary;
            } else if (item.text != null) {
                name.setText(item.text);
                color = R.color.custom_grey_500;
            } else {
                name.setText(item.parameter.getKey());
                valueText = item.parameter.value;
                if (mCurrent.isChanged(item.parameter, mSaved)) {
                    valueText = mSaved.getValue(item.parameter.getKey()) + " → " + valueText;
                    color = R.color.custom_orange_300;
                } else if (item.parameter.getAccess() == MachineParameters.Access.READ_ONLY) {
                    color = R.color.custom_grey_500;
                }
            }
            value.setText(valueText);
            name.setTextColor(ContextCompat.getColor(requireContext(), color));
            value.setTextColor(ContextCompat.getColor(requireContext(), color));
            return view;
        }
    }
}
