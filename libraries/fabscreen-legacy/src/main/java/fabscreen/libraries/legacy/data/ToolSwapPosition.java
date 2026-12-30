package fabscreen.libraries.legacy.data;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fabscreen.libraries.legacy.data.serial.fabpacket.FabPacketContent;
import io.reactivex.Observable;

/**
 * Position for swapping the toolhead. It is stored in the controller (M3102, saved with M500).
 * Without M3102 the position is calculated from the machine size, like in the original app.
 */
public class ToolSwapPosition {
    private static final int REPLY_TIMEOUT_SECONDS = 5;
    private static final int MOVE_TIMEOUT_SECONDS = 180;

    public static class Position {
        public boolean isSupported = true;
        public Float x;
        public Float y;
        public Float z;

        public boolean isComplete() {
            return x != null && y != null && z != null;
        }
    }

    private final Model mModel;

    public ToolSwapPosition(Model model) {
        mModel = model;
    }

    public static Position parse(String reply) {
        final Position position = new Position();
        position.isSupported = !reply.toLowerCase(Locale.US).contains("unknown command");
        if (position.isSupported) {
            position.x = find(reply, 'X');
            position.y = find(reply, 'Y');
            position.z = find(reply, 'Z');
        }
        return position;
    }

    private static Float find(String reply, char axis) {
        Matcher matcher = Pattern.compile("\\b" + axis + "\\s*[:=]?\\s*(-?\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE).matcher(reply);
        return matcher.find() ? Float.valueOf(matcher.group(1)) : null;
    }

    /** Send G-code and get the text of the answer, empty if the controller does not answer in time. */
    public Observable<String> query(String gcode) {
        return mModel.getSlaveComputer().sendGcode(gcode, true)
                .take(1)
                .map(FabPacketContent.GcodeResponse::getContent)
                .timeout(REPLY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .onErrorReturnItem("");
    }

    public Observable<Boolean> send(String gcode) {
        return mModel.getSlaveComputer().sendGcode(gcode)
                .take(1)
                .timeout(MOVE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .map(response -> true);
    }

    public Observable<Position> read() {
        return query("M3102").map(ToolSwapPosition::parse);
    }

    /** Emits when the machine has reached the position. The controller lifts Z first. */
    public Observable<Boolean> moveTo() {
        return inMachineCoordinates(read()
                .flatMap(position -> position.isSupported ? send("M3102 P") : moveToDefault())
                // The answer to a movement comes when it is queued, M400 waits for its end.
                .flatMap(r -> send("M400")));
    }

    public Observable<Boolean> takeOverCurrent() {
        return inMachineCoordinates(send("M3102 S")).flatMap(r -> send("M500"));
    }

    public Observable<Boolean> set(float x, float y, float z) {
        return send(String.format(Locale.US, "M3102 X%.2f Y%.2f Z%.2f", x, y, z)).flatMap(r -> send("M500"));
    }

    public Observable<Boolean> reset() {
        return send("M3102 R").flatMap(r -> send("M500"));
    }

    private Observable<Boolean> moveToDefault() {
        final MachineController machine = mModel.getMachineController();
        final float half = machine.getSizeZ() * (machine.isRotaryModuleAvailable() ? 0.8f : 0.5f);
        // Never lower the toolhead, there may be a print on the bed.
        final float z = isPrinter() ? Math.max(half, (float) machine.getMachineStatus().z) : half;
        return send("G90")
                .flatMap(r -> send(String.format(Locale.US, "G0 Z%.2f F1800", z)))
                .flatMap(r -> send(String.format(Locale.US, "G0 X%.2f Y%.2f F1800", machine.getSizeX() * 0.5f, (float) machine.getSizeY())));
    }

    private boolean isPrinter() {
        final int headType = mModel.getMachineController().getHeadType();
        return headType == Constants.HEAD_3DP || headType == Constants.HEAD_3DP_DUAL_EXTRUDER;
    }

    /** Laser and CNC work in G54, the swap position is a machine position. */
    private Observable<Boolean> inMachineCoordinates(Observable<Boolean> action) {
        if (isPrinter()) return action;
        return mModel.getMachineController().updateCoordinateSystem(0).take(1)
                .flatMap(cs -> action)
                .flatMap(r -> mModel.getMachineController().updateCoordinateSystem(1).take(1))
                .map(cs -> true);
    }
}
