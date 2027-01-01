package fabscreen.libraries.legacy.data.print;

import java.util.Locale;

/**
 * Part cooling fan overrides while printing.
 * <p>
 * Every G-code line of the running job passes {@link #process(String)}. Without hold, a value set by the user
 * is simply overwritten by the next M106/M107 of the job. With hold, these lines are rewritten to the held value.
 * The number of lines never changes, the controller checks line numbers of each batch.
 */
public class FanOverride {
    public static final int FAN_COUNT = 4;
    private static final int UNKNOWN = -1;

    private boolean mDual = false;
    /** With T2/T3, see processSecondHead(). */
    private boolean mHasSecondHead = false;
    private int mTool = UNKNOWN;
    /** Last value requested by the job. */
    private final int[] mRequested = {UNKNOWN, UNKNOWN, UNKNOWN, UNKNOWN};
    /** Last value sent to the fan as far as we know. */
    private final int[] mCurrent = {UNKNOWN, UNKNOWN, UNKNOWN, UNKNOWN};
    private final int[] mHeld = {UNKNOWN, UNKNOWN, UNKNOWN, UNKNOWN};

    public synchronized void reset(boolean dual) {
        mDual = dual;
        mTool = UNKNOWN;
        for (int i = 0; i < FAN_COUNT; i++) {
            mRequested[i] = UNKNOWN;
            mCurrent[i] = UNKNOWN;
            mHeld[i] = UNKNOWN;
        }
    }

    public synchronized void setSecondHead(boolean hasSecondHead) {
        mHasSecondHead = hasSecondHead;
    }

    public synchronized boolean isDual() {
        return mDual;
    }

    /** Active extruder reported by the controller, only used until the job itself selects a tool. */
    public synchronized void setInitialTool(int tool) {
        if (mTool == UNKNOWN && isValid(tool)) {
            mTool = tool;
        }
    }

    /**
     * @return value (0-255) that has to be sent to the fan now, or -1 if there is nothing to send.
     */
    public synchronized int set(int which, int speed, boolean hold) {
        if (!isValid(which)) return UNKNOWN;
        speed = clamp(speed);

        final boolean released = mHeld[which] != UNKNOWN && !hold;
        final boolean unchanged = speed == mCurrent[which];
        mHeld[which] = hold ? speed : UNKNOWN;

        if (released && unchanged && mRequested[which] != UNKNOWN) {
            // Only the hold switch was turned off: give the fan back to the job.
            speed = mRequested[which];
        }
        mCurrent[which] = speed;
        return speed;
    }

    /** The job is over: nothing is held any more. */
    public synchronized void release(int which) {
        if (!isValid(which)) return;
        mHeld[which] = UNKNOWN;
        mRequested[which] = UNKNOWN;
        mCurrent[which] = 0;
    }

    public synchronized boolean isHeld(int which) {
        return isValid(which) && mHeld[which] != UNKNOWN;
    }

    /** @return held value or -1. */
    public synchronized int getHeld(int which) {
        return isValid(which) ? mHeld[which] : UNKNOWN;
    }

    /** @return last known value (0-255), 0 if unknown. */
    public synchronized int getCurrent(int which) {
        return isValid(which) ? Math.max(0, mCurrent[which]) : 0;
    }

    public synchronized String process(String line) {
        if (line == null || line.isEmpty()) return line;

        final int comment = line.indexOf(';');
        final String code = (comment >= 0 ? line.substring(0, comment) : line).trim().toUpperCase(Locale.US);
        if (code.isEmpty()) return line;

        if (code.equals("T0") || code.startsWith("T0 ")) {
            mTool = 0;
            return line;
        }
        if (code.equals("T1") || code.startsWith("T1 ")) {
            mTool = 1;
            return line;
        }

        if (mHasSecondHead && (isCommand(code, "T2") || isCommand(code, "T3"))) {
            mTool = code.charAt(1) - '0';
            return line;
        }

        final boolean on = isCommand(code, "M106");
        if (!on && !isCommand(code, "M107")) return line;

        final String args = code.substring(4);
        final int speed = on ? clamp(parse(args, 'S', 255)) : 0;
        final int p = parse(args, 'P', UNKNOWN);

        if (mHasSecondHead) return processSecondHead(line, args, speed, p);

        int fan;
        if (!mDual) {
            fan = 0;
        } else if (p >= 0) {
            // The controller limits the index in the same way.
            fan = Math.min(p, 1);
        } else {
            // M106 without index addresses the active extruder, M107 always the left one.
            fan = on ? Math.max(0, mTool) : 0;
        }

        mRequested[fan] = speed;
        if (mHeld[fan] != UNKNOWN) {
            return "M106 P" + fan + " S" + mHeld[fan];
        }
        mCurrent[fan] = speed;
        return line;
    }

    /**
     * The firmware with a second head: P is one fan (0 to 3), T both fans of the head with this tool,
     * otherwise both fans of the selected head.
     */
    private String processSecondHead(String line, String args, int speed, int p) {
        final int tool = parse(args, 'T', UNKNOWN);
        int first;
        int last;
        if (tool < 0 && p >= 0) {
            first = last = Math.min(p, FAN_COUNT - 1);
        } else {
            first = (tool >= 0 ? tool == 2 || tool == 3 : mTool >= 2) ? 2 : 0;
            last = first + 1;
        }

        int held = UNKNOWN;
        int free = UNKNOWN;
        for (int fan = first; fan <= last; fan++) {
            mRequested[fan] = speed;
            if (mHeld[fan] != UNKNOWN) {
                held = fan;
            } else {
                free = fan;
                mCurrent[fan] = speed;
            }
        }
        if (held == UNKNOWN) return line;
        // The number of lines must not change: only address the fan that is not held.
        return free != UNKNOWN ? "M106 P" + free + " S" + speed : "M106 P" + held + " S" + mHeld[held];
    }

    private static boolean isCommand(String code, String command) {
        return code.startsWith(command)
                && (code.length() == command.length() || !Character.isDigit(code.charAt(command.length())));
    }

    private static int parse(String args, char key, int defaultValue) {
        int pos = args.indexOf(key);
        if (pos < 0) return defaultValue;
        int start = ++pos;
        while (pos < args.length() && (Character.isDigit(args.charAt(pos)) || args.charAt(pos) == '.')) pos++;
        if (pos == start) return defaultValue;
        try {
            return Math.round(Float.parseFloat(args.substring(start, pos)));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static boolean isValid(int which) {
        return which >= 0 && which < FAN_COUNT;
    }

    private static int clamp(int speed) {
        return Math.max(0, Math.min(255, speed));
    }
}
