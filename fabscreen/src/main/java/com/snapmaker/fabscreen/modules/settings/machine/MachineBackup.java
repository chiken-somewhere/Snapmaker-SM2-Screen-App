package com.snapmaker.fabscreen.modules.settings.machine;

import com.github.mjdev.libaums.fs.UsbFile;
import com.github.mjdev.libaums.fs.UsbFileInputStream;
import com.github.mjdev.libaums.fs.UsbFileOutputStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fabscreen.libraries.legacy.data.machine.MachineParameters;
import fabscreen.libraries.legacy.lib.file.IFileManager;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;

/**
 * Backup of the M503 settings as a text file on the USB stick.
 */
class MachineBackup {
    private static final String PREFIX = "M503_";
    private static final String SUFFIX = ".txt";
    private static final int MAX_LENGTH = 64 * 1024;
    private static final Pattern HEADER = Pattern.compile("machine=(\\d+) head=(\\d+)");

    final MachineParameters parameters;
    private final int mMachineModel;
    private final int mHeadType;

    private MachineBackup(String content) {
        final int end = content.indexOf('\n');
        final Matcher header = HEADER.matcher(end < 0 ? content : content.substring(0, end));
        final boolean hasHeader = header.find();
        mMachineModel = hasHeader ? Integer.parseInt(header.group(1)) : -1;
        mHeadType = hasHeader ? Integer.parseInt(header.group(2)) : -1;
        parameters = MachineParameters.parse(hasHeader && end > 0 ? content.substring(end + 1) : content);
    }

    boolean fits(int machineModel, int headType) {
        return mMachineModel == machineModel && mHeadType == headType && !parameters.isEmpty();
    }

    /** @return the name of the file, empty if there is no USB stick */
    static Observable<String> save(IFileManager fileManager, int machineModel, int headType, String reply) {
        final String name = PREFIX + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + SUFFIX;
        final String content = String.format(Locale.US, "; FabScreen backup machine=%d head=%d\n%s", machineModel, headType, reply);
        return fileManager.mount()
                .take(1)
                .observeOn(Schedulers.io())
                .map(mounted -> {
                    if (!mounted) return "";
                    final UsbFile file = (UsbFile) fileManager.createFile(fileManager.getRootFile(), name).getFile();
                    try (OutputStream output = new UsbFileOutputStream(file)) {
                        output.write(content.getBytes(StandardCharsets.UTF_8));
                    }
                    return name;
                })
                .observeOn(AndroidSchedulers.mainThread())
                .doFinally(fileManager::unmount);
    }

    /** All backups on the stick, the newest first. */
    static Observable<TreeMap<String, MachineBackup>> load(IFileManager fileManager) {
        return fileManager.mount()
                .take(1)
                .observeOn(Schedulers.io())
                .map(mounted -> {
                    final TreeMap<String, MachineBackup> backups = new TreeMap<>(Collections.reverseOrder());
                    if (!mounted) return backups;
                    for (UsbFile file : ((UsbFile) fileManager.getRootFile().getFile()).listFiles()) {
                        if (file.isDirectory() || !file.getName().startsWith(PREFIX) || !file.getName().endsWith(SUFFIX)
                                || file.getLength() > MAX_LENGTH) {
                            continue;
                        }
                        backups.put(file.getName(), new MachineBackup(read(file)));
                    }
                    return backups;
                })
                .observeOn(AndroidSchedulers.mainThread())
                .doFinally(fileManager::unmount);
    }

    private static String read(UsbFile file) throws IOException {
        final ByteArrayOutputStream content = new ByteArrayOutputStream();
        try (InputStream input = new UsbFileInputStream(file)) {
            final byte[] buffer = new byte[4096];
            int length;
            while ((length = input.read(buffer)) > 0) {
                content.write(buffer, 0, length);
            }
        }
        return new String(content.toByteArray(), StandardCharsets.UTF_8);
    }
}
