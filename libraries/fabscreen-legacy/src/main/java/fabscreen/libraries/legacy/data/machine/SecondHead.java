package fabscreen.libraries.legacy.data.machine;

import java.io.EOFException;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import fabscreen.libraries.legacy.data.Constants;
import fabscreen.libraries.legacy.data.Model;
import fabscreen.libraries.legacy.lib.LogHelper;
import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;
import io.reactivex.subjects.BehaviorSubject;
import okio.Buffer;

/**
 * Values of each nozzle, also of a second dual extruder with the tools T2 and T3.
 * <p>
 * The controller firmware appends them to the answer with the nozzle temperatures: two nozzles,
 * or four if the second head is connected. Any other firmware sends the short answer.
 */
public class SecondHead {
    public static final int TOOLS = 4;
    /** T2 is the first tool of the second head. */
    public static final int FIRST_TOOL = 2;
    public static final int MAX_TEMPERATURE = 285;
    /** The firmware can have a higher limit, see M3101. */
    public static final float MIN_LIVE_Z = -5f;

    public static final int ALL_TOOLS = -1;

    /** Result code and the temperatures which every firmware sends. */
    private static final int STOCK_LENGTH = 1 + 8;
    private static final int HEADER_LENGTH = 3;
    private static final int TOOL_LENGTH = 11;
    private static final int VERSION = 1;
    private static final int POLL_SECONDS = 2;
    /** A firmware without these values is only asked every fifth time. */
    private static final int SLOW = 5;
    private static final long VALID_MS = 10_000;
    private static final SecondHead INSTANCE = new SecondHead();

    public static class State {
        /** The firmware knows speed and flow of each nozzle. */
        public final boolean isSupported;
        /** The second head is connected. */
        public final boolean isOnline;
        public final int[] temperatures = new int[TOOLS];
        public final int[] targets = new int[TOOLS];
        /** Part fans, 0 to 255. */
        public final int[] fans = new int[TOOLS];
        public final float[] liveZ = new float[TOOLS];
        /** Percent. */
        public final int[] speeds = new int[TOOLS];
        public final int[] flows = new int[TOOLS];
        /** Selected tool, 0 to 3. */
        public int tool = 0;
        private final long mTime = System.currentTimeMillis();

        private State(int count) {
            isSupported = count > 0;
            isOnline = count == TOOLS;
        }

        public boolean hasSameSpeed() {
            final int count = isOnline ? TOOLS : FIRST_TOOL;
            for (int i = 1; i < count; i++) {
                if (speeds[i] != speeds[0]) return false;
            }
            return true;
        }

        public boolean isSelected() {
            return isOnline && tool >= FIRST_TOOL;
        }

        /** False if the controller stopped answering. */
        public boolean isUpToDate() {
            return System.currentTimeMillis() - mTime < VALID_MS;
        }
    }

    private final BehaviorSubject<State> mState = BehaviorSubject.createDefault(new State(0));
    private Disposable mPolling;

    public static SecondHead getInstance() {
        return INSTANCE;
    }

    public State getState() {
        return mState.getValue();
    }

    public Observable<State> getStateObservable() {
        return mState.hide();
    }

    public boolean isOnline() {
        return getState().isOnline;
    }

    /** T2/T3 are only shown with the setting "Advanced Touchscreen". */
    public boolean isVisible(Model model) {
        return isOnline() && model.getPreferences().isAdvancedTouchscreen();
    }

    public synchronized void start(Model model) {
        if (mPolling != null) return;
        mPolling = Observable.interval(POLL_SECONDS, TimeUnit.SECONDS)
                .filter(tick -> model.getMachineController().getHeadType() == Constants.HEAD_3DP_DUAL_EXTRUDER
                        && !model.getMachineController().isEmergencyStopTriggered()
                        && (getState().isSupported || tick % SLOW == 0))
                .concatMap(tick -> model.getSlaveComputer().getExtruderTemperatures()
                        .take(1)
                        .timeout(POLL_SECONDS, TimeUnit.SECONDS)
                        .onErrorResumeNext(Observable.empty()))
                .subscribe(temperatures -> { /* see onPacket() */ }, LogHelper::log);
    }

    /** Complete answer to the request for the nozzle temperatures. */
    public void onPacket(byte[] content) {
        mState.onNext(parse(content));
    }

    static State parse(byte[] content) {
        if (content == null || content.length < STOCK_LENGTH + HEADER_LENGTH) return new State(0);

        final Buffer buffer = new Buffer();
        buffer.write(content);
        try {
            buffer.skip(STOCK_LENGTH);
            final int version = buffer.readByte();
            final int count = buffer.readByte();
            final int tool = buffer.readByte();
            if (version != VERSION || (count != FIRST_TOOL && count != TOOLS) || tool < 0 || tool >= count
                    || content.length < STOCK_LENGTH + HEADER_LENGTH + count * TOOL_LENGTH) {
                return new State(0);
            }

            final State state = new State(count);
            state.tool = tool;
            for (int i = 0; i < count; i++) {
                state.temperatures[i] = buffer.readShort();
                state.targets[i] = buffer.readShort();
                state.fans[i] = buffer.readByte() & 0xFF;
                state.liveZ[i] = buffer.readShort() / 1000f;
                state.speeds[i] = buffer.readShort();
                state.flows[i] = buffer.readShort();
            }
            return state;
        } catch (EOFException e) {
            return new State(0);
        }
    }

    // Commands for one tool, 0 to 3.

    public static String getTemperatureCommand(int tool, int celsius) {
        return String.format(Locale.US, "M104 T%d S%d", tool, celsius);
    }

    public static String getLiveZCommand(int tool, float value) {
        return String.format(Locale.US, "M218 T%d L%.2f", tool, value);
    }

    public static String getFanCommand(int fan, int speed) {
        return String.format(Locale.US, "M106 P%d S%d", fan, speed);
    }

    public static String getSpeedCommand(int tool, int percent) {
        return tool == ALL_TOOLS ? "M220 S" + percent : String.format(Locale.US, "M220 T%d S%d", tool, percent);
    }

    public static String getFlowCommand(int tool, int percent) {
        return String.format(Locale.US, "M221 T%d S%d", tool, percent);
    }
}
