package fabscreen.libraries.legacy.data.machine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Settings of the controller, read from the answer to M503.
 * The list is not fixed: every line like "  M3102 X160.00 Y335.00" of the firmware is understood.
 */
public class MachineParameters {
    public enum Access {READ_ONLY, NORMAL, EXPERT}

    private static final Pattern COMMAND = Pattern.compile("^([MG]\\d+)((?:\\s+[A-Z]-?\\d+(?:\\.\\d+)?)+)\\s*(?:;.*)?$");
    private static final Pattern MESH = Pattern.compile("^G29 W I(\\d+) J(\\d+) Z(-?\\d+(?:\\.\\d+)?)$");
    private static final Pattern PARAMETER = Pattern.compile("([A-Z])(-?\\d+(?:\\.\\d+)?)");

    /** Leveling is only changed by calibrating, units are no settings. */
    private static final Set<String> READ_ONLY_CODES = new HashSet<>(Arrays.asList("G29", "M420", "M149", "M200"));
    private static final Set<String> NORMAL_CODES = new HashSet<>(Arrays.asList(
            "M145", "M201", "M203", "M204", "M205", "M207", "M208", "M209", "M217", "M218", "M413", "M493", "M603", "M900", "M3102"));
    /** M503 prints two decimals only, small values of these codes are lost in a backup. */
    private static final Set<String> SMALL_VALUE_CODES = new HashSet<>(Arrays.asList("M301", "M304", "M900"));

    public static class Parameter {
        public final String code;
        /** Selects what is set, for example "T1" in "M218 T1 X0.00", can be empty. */
        public final String index;
        public final char letter;
        public final String value;

        Parameter(String code, String index, char letter, String value) {
            this.code = code;
            this.index = index;
            this.letter = letter;
            this.value = value;
        }

        public String getKey() {
            return getTarget() + " " + letter;
        }

        private String getTarget() {
            return index.isEmpty() ? code : code + " " + index;
        }

        /** Only this value, the other ones of the line would be rounded to two decimals. */
        public String toCommand(String newValue) {
            return getTarget() + " " + letter + newValue;
        }

        public Access getAccess() {
            if (READ_ONLY_CODES.contains(code)) return Access.READ_ONLY;
            return NORMAL_CODES.contains(code) ? Access.NORMAL : Access.EXPERT;
        }

        /** @return false if the exact value is unknown because of the rounding */
        boolean isExact() {
            return !SMALL_VALUE_CODES.contains(code) || Math.abs(Double.parseDouble(value)) >= 0.1;
        }
    }

    /** A heading, a parameter or a text that is not understood. */
    public static class Item {
        public final String heading;
        public final Parameter parameter;
        public final String text;

        private Item(String heading, Parameter parameter, String text) {
            this.heading = heading;
            this.parameter = parameter;
            this.text = text;
        }
    }

    public static class Change {
        public final Parameter parameter;
        public final String newValue;

        Change(Parameter parameter, String newValue) {
            this.parameter = parameter;
            this.newValue = newValue;
        }

        public String toCommand() {
            return parameter.toCommand(newValue);
        }
    }

    private final List<Item> mItems = new ArrayList<>();
    private final Map<String, Parameter> mParameters = new LinkedHashMap<>();
    private final Map<String, String> mMesh = new LinkedHashMap<>();
    private int mMeshSizeX = 0;
    private int mMeshSizeY = 0;

    public static MachineParameters parse(String reply) {
        final MachineParameters result = new MachineParameters();
        for (String rawLine : reply.split("\n")) {
            String line = rawLine.trim();
            if (line.startsWith("echo:")) line = line.substring(5).trim();
            if (line.isEmpty() || line.equals("ok")) continue;
            result.addLine(line);
        }
        return result;
    }

    private void addLine(String line) {
        final Matcher mesh = MESH.matcher(line);
        if (mesh.matches()) {
            final int i = Integer.parseInt(mesh.group(1));
            final int j = Integer.parseInt(mesh.group(2));
            mMesh.put(i + "," + j, mesh.group(3));
            mMeshSizeX = Math.max(mMeshSizeX, i + 1);
            mMeshSizeY = Math.max(mMeshSizeY, j + 1);
            return;
        }

        final Matcher command = COMMAND.matcher(line);
        if (!command.matches()) {
            if (line.startsWith("M") && line.length() > 1 && Character.isDigit(line.charAt(1))) {
                mItems.add(new Item(null, null, line));
            } else if (line.contains(":") && !line.matches(".*:\\s*-?\\d.*")) {
                line = line.replaceFirst("^;\\s*", "");
                mItems.add(new Item(line.replaceFirst(":$", ""), null, null));
            } else {
                mItems.add(new Item(null, null, line));
            }
            return;
        }

        final String code = command.group(1);
        if (code.equals("M493")) {
            // The firmware prints this line without a heading.
            mItems.add(new Item("Vibration compensation (M493)", null, null));
        }
        final Matcher matcher = PARAMETER.matcher(command.group(2));
        String index = "";
        boolean isFirst = true;
        while (matcher.find()) {
            final char letter = matcher.group(1).charAt(0);
            if (isFirst && isIndex(code, letter)) {
                index = matcher.group();
            } else {
                final Parameter parameter = new Parameter(code, index, letter, matcher.group(2));
                mParameters.put(parameter.getKey(), parameter);
                mItems.add(new Item(null, parameter, null));
            }
            isFirst = false;
        }
    }

    private static boolean isIndex(String code, char firstLetter) {
        return firstLetter == 'T'
                || (firstLetter == 'E' && code.equals("M301"))
                || (firstLetter == 'S' && code.equals("M145"));
    }

    public boolean isEmpty() {
        return mParameters.isEmpty();
    }

    public List<Item> getItems() {
        return mItems;
    }

    /** @param key for example "M201 X" or "M218 T1 X" */
    public String getValue(String key) {
        final Parameter parameter = mParameters.get(key);
        return parameter == null ? null : parameter.value;
    }

    /** Commands that restore the given codes, in the given order. */
    public List<String> getCommands(String... codes) {
        final List<String> commands = new ArrayList<>();
        for (String code : codes) {
            for (Parameter parameter : mParameters.values()) {
                if (parameter.code.equals(code)) commands.add(parameter.toCommand(parameter.value));
            }
        }
        return commands;
    }

    /** What has to be changed to get the values of the backup. */
    public List<Change> getChangesTo(MachineParameters backup) {
        final List<Change> changes = new ArrayList<>();
        for (Parameter saved : backup.mParameters.values()) {
            final Parameter current = mParameters.get(saved.getKey());
            if (current == null || current.getAccess() == Access.READ_ONLY || !saved.isExact()) continue;
            if (!isSame(current.value, saved.value)) changes.add(new Change(current, saved.value));
        }
        return changes;
    }

    public boolean isChanged(Parameter parameter, MachineParameters saved) {
        final String old = saved.getValue(parameter.getKey());
        return old != null && !isSame(old, parameter.value);
    }

    public static boolean isSame(String a, String b) {
        return Math.abs(Double.parseDouble(a) - Double.parseDouble(b)) < 0.006;
    }

    // Leveling

    public boolean hasMesh() {
        return mMeshSizeX > 1 && mMeshSizeY > 1 && mMesh.size() == mMeshSizeX * mMeshSizeY;
    }

    public String getMeshDescription() {
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (String value : mMesh.values()) {
            min = Math.min(min, Double.parseDouble(value));
            max = Math.max(max, Double.parseDouble(value));
        }
        return String.format(java.util.Locale.US, "%d x %d,  Z %.2f … %.2f", mMeshSizeX, mMeshSizeY, min, max);
    }

    public boolean hasSameGrid(MachineParameters other) {
        return hasMesh() && other.hasMesh() && mMeshSizeX == other.mMeshSizeX && mMeshSizeY == other.mMeshSizeY;
    }

    public boolean hasSameMesh(MachineParameters other) {
        if (!hasSameGrid(other)) return false;
        for (Map.Entry<String, String> point : mMesh.entrySet()) {
            if (Math.abs(Double.parseDouble(point.getValue()) - Double.parseDouble(other.mMesh.get(point.getKey()))) > 0.001) return false;
        }
        return true;
    }

    /** M503 prints the points as G29, which does not accept them. M421 does. */
    public List<String> getMeshCommands() {
        final List<String> commands = new ArrayList<>();
        for (Map.Entry<String, String> point : mMesh.entrySet()) {
            final String[] position = point.getKey().split(",");
            commands.add("M421 I" + position[0] + " J" + position[1] + " Z" + point.getValue());
        }
        return commands;
    }
}
