package org.devartaqua.luauplayground;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Map;

final class LuauRunner {
    static {
        System.loadLibrary("luau_native");
    }

    private LuauRunner() {
    }

    static Result runScript(String source, int[] breakpoints) throws JSONException {
        return runScript(source, breakpoints, java.util.Collections.emptyMap());
    }

    static Result runScript(String source, int[] breakpoints, Map<String, String> modules)
            throws JSONException {
        ArrayList<String> names = new ArrayList<>(modules.keySet());
        String[] moduleNames = names.toArray(new String[0]);
        String[] moduleSources = new String[moduleNames.length];
        for (int index = 0; index < moduleNames.length; index++) {
            moduleSources[index] = modules.get(moduleNames[index]);
        }
        JSONObject response = new JSONObject(runNative(source, breakpoints,
                moduleNames, moduleSources));
        JSONArray parts = response.getJSONArray("parts");
        float[] scene = new float[parts.length() * 13];
        for (int index = 0; index < parts.length(); index++) {
            JSONObject part = parts.getJSONObject(index);
            int offset = index * 13;
            copyVector(part.getJSONArray("position"), scene, offset);
            copyVector(part.getJSONArray("size"), scene, offset + 3);
            copyVector(part.getJSONArray("color"), scene, offset + 6);
            copyVector(part.getJSONArray("rotation"), scene, offset + 9);
            scene[offset + 12] = part.getInt("shape");
        }
        return new Result(response.getString("output"), scene,
                response.getInt("breakpointLine"));
    }

    private static void copyVector(JSONArray vector, float[] target, int offset)
            throws JSONException {
        for (int index = 0; index < 3; index++) {
            target[offset + index] = (float) vector.getDouble(index);
        }
    }

    private static native String runNative(String source, int[] breakpoints,
                                           String[] moduleNames, String[] moduleSources);

    static final class Result {
        final String output;
        final float[] parts;
        final int breakpointLine;

        Result(String output, float[] parts, int breakpointLine) {
            this.output = output;
            this.parts = parts;
            this.breakpointLine = breakpointLine;
        }
    }
}
