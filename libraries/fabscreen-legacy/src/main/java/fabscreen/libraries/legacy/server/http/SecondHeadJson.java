package fabscreen.libraries.legacy.server.http;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import fabscreen.libraries.legacy.data.machine.SecondHead;

/** T2/T3 for the dashboard and OctoPrint clients, nothing is added if the head is not connected. */
public class SecondHeadJson {
    private SecondHeadJson() {
    }

    public static void putTemperatures(JSONObject temperatures) throws JSONException {
        final SecondHead.State state = SecondHead.getInstance().getState();
        if (!state.isOnline) return;
        for (int tool = SecondHead.FIRST_TOOL; tool < SecondHead.TOOLS; tool++) {
            temperatures.put("tool" + tool, new JSONObject()
                    .put("actual", state.temperatures[tool])
                    .put("target", state.targets[tool])
                    .put("offset", 0));
        }
    }

    /** Speed and flow of each nozzle, null if the firmware does not know them. */
    public static JSONArray getTools() throws JSONException {
        final SecondHead.State state = SecondHead.getInstance().getState();
        if (!state.isSupported) return null;
        final JSONArray tools = new JSONArray();
        for (int tool = 0; tool < (state.isOnline ? SecondHead.TOOLS : SecondHead.FIRST_TOOL); tool++) {
            tools.put(new JSONObject()
                    .put("speed", state.speeds[tool])
                    .put("flow", state.flows[tool]));
        }
        return tools;
    }
}
