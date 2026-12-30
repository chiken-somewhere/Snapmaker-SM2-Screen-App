package fabscreen.libraries.legacy.data.print;

public enum PauseReason {
    NONE("none"),
    USER("user"),
    FILAMENT("filament"),
    NOZZLE_LIFTED("lift"),
    DOOR("door"),
    CONTROLLER("controller");

    private final String mKey;

    PauseReason(String key) {
        mKey = key;
    }

    public String getKey() {
        return mKey;
    }
}
