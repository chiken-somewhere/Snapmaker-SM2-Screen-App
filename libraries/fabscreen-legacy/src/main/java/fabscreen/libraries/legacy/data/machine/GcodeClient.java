package fabscreen.libraries.legacy.data.machine;

import java.util.List;
import java.util.concurrent.TimeUnit;

import fabscreen.libraries.legacy.data.ISlaveComputer;
import io.reactivex.Observable;

/**
 * Sends commands one after the other and reads the settings of the controller.
 */
public class GcodeClient {
    private static final int SEND_TIMEOUT_SECONDS = 60;
    private static final int REPLY_TIMEOUT_SECONDS = 20;

    private final ISlaveComputer mController;

    public GcodeClient(ISlaveComputer controller) {
        mController = controller;
    }

    public Observable<Boolean> send(String command) {
        return mController.sendGcode(command)
                .take(1)
                .timeout(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .map(response -> true);
    }

    /** Emits once, when all commands are done. */
    public Observable<Boolean> send(List<String> commands) {
        return Observable.fromIterable(commands)
                .concatMap(this::send)
                .toList()
                .map(results -> true)
                .toObservable();
    }

    public Observable<String> query(String command) {
        return mController.sendGcode(command, true)
                .take(1)
                .timeout(REPLY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .map(response -> response.getContent() == null ? "" : response.getContent());
    }

    public Observable<MachineParameters> readParameters() {
        return query("M503").map(MachineParameters::parse);
    }
}
