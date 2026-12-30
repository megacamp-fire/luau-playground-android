package org.devartaqua.luauplayground;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

final class ProjectStore {
    private static final String PREFERENCES = "playground";
    private static final String PROJECTS_KEY = "projects";
    private static final String ACTIVE_KEY = "active_project";
    private static final String ACTIVE_FILE_KEY = "active_file";
    private static final String DRAFT_KEY = "recovery_draft";
    private static final String DRAFT_PROJECT_KEY = "recovery_project";
    private static final String DRAFT_FILE_KEY = "recovery_file";
    private final SharedPreferences preferences;
    private final LinkedHashMap<String, LinkedHashMap<String, String>> projects =
            new LinkedHashMap<>();
    private String activeName;
    private String activeFile = "Main";

    ProjectStore(Context context, String defaultScript) {
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        load(defaultScript);
    }

    private void load(String defaultScript) {
        try {
            JSONObject stored = new JSONObject(preferences.getString(PROJECTS_KEY, "{}"));
            Iterator<String> names = stored.keys();
            while (names.hasNext()) {
                String name = names.next();
                Object value = stored.opt(name);
                if (value instanceof String && !name.trim().isEmpty()) {
                    LinkedHashMap<String, String> files = new LinkedHashMap<>();
                    files.put("Main", (String) value);
                    projects.put(name, files);
                } else if (value instanceof JSONObject && !name.trim().isEmpty()) {
                    LinkedHashMap<String, String> files = new LinkedHashMap<>();
                    JSONObject fileObject = (JSONObject) value;
                    Iterator<String> fileNames = fileObject.keys();
                    while (fileNames.hasNext()) {
                        String fileName = fileNames.next();
                        Object source = fileObject.opt(fileName);
                        if (source instanceof String && !fileName.trim().isEmpty()) {
                            files.put(fileName, (String) source);
                        }
                    }
                    if (!files.isEmpty()) {
                        projects.put(name, files);
                    }
                }
            }
        } catch (JSONException exception) {
            projects.clear();
        }
        if (projects.isEmpty()) {
            LinkedHashMap<String, String> files = new LinkedHashMap<>();
            files.put("Main", defaultScript);
            projects.put("Example", files);
        }
        activeName = preferences.getString(ACTIVE_KEY, null);
        if (!projects.containsKey(activeName)) {
            activeName = projects.keySet().iterator().next();
        }
        activeFile = preferences.getString(ACTIVE_FILE_KEY, "Main");
        if (!projects.get(activeName).containsKey(activeFile)) {
            activeFile = projects.get(activeName).keySet().iterator().next();
        }
        persist();
    }

    ArrayList<String> names() {
        return new ArrayList<>(projects.keySet());
    }

    String getActiveName() {
        return activeName;
    }

    String getActiveScript() {
        return projects.get(activeName).get(activeFile);
    }

    String getActiveFile() {
        return activeFile;
    }

    ArrayList<String> fileNames() {
        return new ArrayList<>(projects.get(activeName).keySet());
    }

    Map<String, String> activeFiles() {
        return new LinkedHashMap<>(projects.get(activeName));
    }

    Map<String, String> filesForProject(String name) {
        LinkedHashMap<String, String> files = projects.get(name);
        return files == null ? new LinkedHashMap<>() : new LinkedHashMap<>(files);
    }

    String getScript(String name) {
        LinkedHashMap<String, String> files = projects.get(name);
        if (files == null) return null;
        return files.containsKey("Main") ? files.get("Main")
                : files.values().iterator().next();
    }

    void saveActiveScript(String script) {
        projects.get(activeName).put(activeFile, script);
        persist();
    }

    void activate(String name) {
        if (projects.containsKey(name)) {
            activeName = name;
            if (!projects.get(name).containsKey(activeFile)) {
                activeFile = projects.get(name).keySet().iterator().next();
            }
            persist();
        }
    }

    String create(String requestedName, String script) {
        String name = uniqueName(requestedName);
        LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("Main", script);
        projects.put(name, files);
        activeName = name;
        activeFile = "Main";
        persist();
        return name;
    }

    String createWithFiles(String requestedName, Map<String, String> importedFiles) {
        String name = uniqueName(requestedName);
        LinkedHashMap<String, String> files = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : importedFiles.entrySet()) {
            if (entry.getKey() != null && !entry.getKey().trim().isEmpty()) {
                files.put(uniqueFileName(entry.getKey(), files), entry.getValue());
            }
        }
        if (files.isEmpty()) files.put("Main", "");
        projects.put(name, files);
        activeName = name;
        activeFile = files.containsKey("Main") ? "Main" : files.keySet().iterator().next();
        persist();
        return name;
    }

    String duplicateActive(String requestedName) {
        String name = uniqueName(requestedName);
        projects.put(name, new LinkedHashMap<>(projects.get(activeName)));
        activeName = name;
        activeFile = projects.get(name).containsKey(activeFile)
                ? activeFile : projects.get(name).keySet().iterator().next();
        persist();
        return name;
    }

    String createFile(String requestedName) {
        LinkedHashMap<String, String> files = projects.get(activeName);
        String fileName = uniqueFileName(requestedName, files);
        files.put(fileName, "");
        activeFile = fileName;
        persist();
        return fileName;
    }

    void activateFile(String name) {
        if (projects.get(activeName).containsKey(name)) {
            activeFile = name;
            persist();
        }
    }

    String deleteActiveFile() {
        LinkedHashMap<String, String> files = projects.get(activeName);
        if (files.size() <= 1) {
            return activeFile;
        }
        files.remove(activeFile);
        activeFile = files.keySet().iterator().next();
        persist();
        return activeFile;
    }

    String deleteActive(String defaultScript) {
        projects.remove(activeName);
        if (projects.isEmpty()) {
            LinkedHashMap<String, String> files = new LinkedHashMap<>();
            files.put("Main", defaultScript);
            projects.put("Example", files);
        }
        activeName = projects.keySet().iterator().next();
        activeFile = projects.get(activeName).keySet().iterator().next();
        persist();
        return activeName;
    }

    void saveRecoveryDraft(String script) {
        preferences.edit()
                .putString(DRAFT_KEY, script)
                .putString(DRAFT_PROJECT_KEY, activeName)
                .putString(DRAFT_FILE_KEY, activeFile)
                .apply();
    }

    String recoverableDraft() {
        String draft = preferences.getString(DRAFT_KEY, null);
        String draftProject = preferences.getString(DRAFT_PROJECT_KEY, null);
        String draftFile = preferences.getString(DRAFT_FILE_KEY, "Main");
        if (activeName != null && activeName.equals(draftProject)
                && activeFile.equals(draftFile)
                && draft != null && !draft.equals(getActiveScript())) {
            return draft;
        }
        return null;
    }

    void clearRecoveryDraft() {
        preferences.edit().remove(DRAFT_KEY).remove(DRAFT_PROJECT_KEY)
                .remove(DRAFT_FILE_KEY).apply();
    }

    String renameActive(String requestedName) {
        String name = requestedName == null ? "" : requestedName.trim();
        if (name.isEmpty() || name.equals(activeName)) {
            return activeName;
        }
        String available = uniqueName(name);
        LinkedHashMap<String, String> files = projects.remove(activeName);
        projects.put(available, files);
        activeName = available;
        persist();
        return activeName;
    }

    private String uniqueName(String requestedName) {
        String base = requestedName == null ? "" : requestedName.trim();
        if (base.isEmpty()) {
            base = "Untitled";
        }
        String candidate = base;
        int suffix = 2;
        while (projects.containsKey(candidate)) {
            candidate = base + " " + suffix++;
        }
        return candidate;
    }

    private String uniqueFileName(String requestedName, Map<String, String> files) {
        String base = requestedName == null ? "" : requestedName.trim();
        if (base.isEmpty()) {
            base = "Module";
        }
        String candidate = base;
        int suffix = 2;
        while (files.containsKey(candidate)) {
            candidate = base + suffix++;
        }
        return candidate;
    }

    private void persist() {
        JSONObject stored = new JSONObject();
        for (Map.Entry<String, LinkedHashMap<String, String>> entry : projects.entrySet()) {
            try {
                stored.put(entry.getKey(), new JSONObject(entry.getValue()));
            } catch (JSONException exception) {
                throw new IllegalStateException("Could not save local scripts.", exception);
            }
        }
        preferences.edit()
                .putString(PROJECTS_KEY, stored.toString())
                .putString(ACTIVE_KEY, activeName)
                .putString(ACTIVE_FILE_KEY, activeFile)
                .apply();
    }
}
