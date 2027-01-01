package fabscreen.libraries.legacy.data.machine;

import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.serial.fabpacket.FabPacketContent;

/**
 * Temperatures of the last ten minutes.
 */
public class TemperatureHistory {
    public static final int LEFT = 0;
    public static final int RIGHT = 1;
    public static final int BED = 2;
    public static final int T2 = 3;
    public static final int T3 = 4;
    public static final int CHANNELS = 5;
    public static final long DURATION_MS = 10 * 60 * 1000L;

    /** The status comes once per second. */
    private static final int SIZE = 660;
    private static final TemperatureHistory INSTANCE = new TemperatureHistory();

    private final long[] mTimes = new long[SIZE];
    private final int[][] mValues = new int[CHANNELS][SIZE];
    private final int[][] mTargets = new int[CHANNELS][SIZE];
    private int mNext = 0;
    private int mCount = 0;
    private boolean mHasRight = false;
    private boolean mHasSecondHead = false;

    public interface Reader {
        void onSample(long time, int value, int target);
    }

    public static TemperatureHistory getInstance() {
        return INSTANCE;
    }

    public synchronized void add(long time, FabPacketContent.MachineStatus status) {
        mHasRight = status.headStatus == Constants.HEAD_3DP_DUAL_EXTRUDER;
        mTimes[mNext] = time;
        set(LEFT, status.headTemperature, status.headTargetTemperature);
        set(RIGHT, status.extruder1Temperature, status.extruder1TargetTemperature);
        set(BED, status.bedTemperature, status.bedTargetTemperature);
        final SecondHead.State second = SecondHead.getInstance().getState();
        mHasSecondHead = second.isOnline;
        set(T2, second.temperatures[2], second.targets[2]);
        set(T3, second.temperatures[3], second.targets[3]);
        mNext = (mNext + 1) % SIZE;
        mCount = Math.min(mCount + 1, SIZE);
    }

    private void set(int channel, int value, int target) {
        mValues[channel][mNext] = value;
        mTargets[channel][mNext] = target;
    }

    public synchronized boolean hasChannel(int channel) {
        if (channel == T2 || channel == T3) return mHasSecondHead;
        return channel != RIGHT || mHasRight;
    }

    /** Oldest sample first. */
    public synchronized void read(int channel, Reader reader) {
        for (int i = 0; i < mCount; i++) {
            final int index = (mNext - mCount + i + SIZE) % SIZE;
            reader.onSample(mTimes[index], mValues[channel][index], mTargets[channel][index]);
        }
    }
}
