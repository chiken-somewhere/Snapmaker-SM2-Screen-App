package fabscreen.libraries.legacy.data.machine;

import java.util.ArrayList;
import java.util.List;

import io.reactivex.Observable;
import io.reactivex.subjects.BehaviorSubject;

/**
 * The last commands of the touchscreen, the answers of the controller and events while printing.
 * The lines of a print job are not recorded.
 */
public class MachineLog {
    public enum Type {COMMAND, REPLY, EVENT}

    private static final int MAX_ENTRIES = 400;
    private static final MachineLog INSTANCE = new MachineLog();

    public static class Entry {
        public final long time = System.currentTimeMillis();
        public final Type type;
        public final String text;

        private Entry(Type type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    private final ArrayList<Entry> mEntries = new ArrayList<>();
    private final BehaviorSubject<Integer> mChanges = BehaviorSubject.createDefault(0);
    private int mVersion = 0;

    private MachineLog() {
    }

    public static MachineLog getInstance() {
        return INSTANCE;
    }

    public void add(Type type, String text) {
        final int version;
        synchronized (mEntries) {
            for (String line : text.split("\n")) {
                if (line.trim().isEmpty()) continue;
                if (mEntries.size() >= MAX_ENTRIES) mEntries.remove(0);
                mEntries.add(new Entry(type, line.replaceAll("\\s+$", "")));
            }
            version = ++mVersion;
        }
        mChanges.onNext(version);
    }

    public List<Entry> getEntries() {
        synchronized (mEntries) {
            return new ArrayList<>(mEntries);
        }
    }

    public Observable<Integer> getChangesObservable() {
        return mChanges.hide();
    }
}
