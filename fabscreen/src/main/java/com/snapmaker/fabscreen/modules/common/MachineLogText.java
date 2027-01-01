package com.snapmaker.fabscreen.modules.common;

import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import fabscreen.libraries.legacy.data.machine.MachineLog;

/**
 * Shows the machine log in a text view and keeps the newest line visible.
 */
public class MachineLogText {
    private static final int COMMAND_COLOR = Color.parseColor("#40CBFF");
    private static final int EVENT_COLOR = Color.parseColor("#F5853D");

    private MachineLogText() {
    }

    public static void show(TextView textView, ScrollView scrollView) {
        // Do not jump to the end while the user reads older lines.
        final boolean isAtEnd = scrollView.getScrollY() + scrollView.getHeight() >= textView.getHeight() - 50;

        final SimpleDateFormat format = new SimpleDateFormat("HH:mm:ss ", Locale.US);
        final SpannableStringBuilder text = new SpannableStringBuilder();
        for (MachineLog.Entry entry : MachineLog.getInstance().getEntries()) {
            final int start = text.length();
            if (entry.type == MachineLog.Type.REPLY) {
                text.append("  ").append(entry.text);
            } else {
                text.append(format.format(new Date(entry.time)))
                        .append(entry.type == MachineLog.Type.COMMAND ? "> " : "")
                        .append(entry.text);
                text.setSpan(new ForegroundColorSpan(entry.type == MachineLog.Type.COMMAND ? COMMAND_COLOR : EVENT_COLOR),
                        start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            text.append('\n');
        }
        textView.setText(text);
        if (isAtEnd) scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
    }
}
