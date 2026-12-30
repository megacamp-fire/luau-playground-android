package org.devartaqua.luauplayground;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.content.SharedPreferences;
import android.Manifest;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.AudioFormat;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;

import androidx.core.content.FileProvider;

import org.json.JSONException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class MainActivity extends Activity {
    private static final int WIDE_LAYOUT_BREAKPOINT_DP = 600;
    private static final int COLOR_BACKGROUND = Color.rgb(10, 15, 22);
    private static final int COLOR_SURFACE = Color.rgb(19, 28, 39);
    private static final int COLOR_EDITOR = Color.rgb(14, 22, 31);
    private static final int COLOR_ACCENT = Color.rgb(83, 216, 163);
    private static final int COLOR_TEXT = Color.rgb(229, 237, 244);
    private static final int COLOR_MUTED = Color.rgb(139, 157, 172);
    private static final int REQUEST_IMPORT = 100;
    private static final int REQUEST_EXPORT = 101;
    private static final int REQUEST_IMPORT_BUNDLE = 102;
    private static final int REQUEST_EXPORT_BUNDLE = 103;
    private static final int REQUEST_SCAN_CAMERA = 104;
    private static final int REQUEST_SCAN_GALLERY = 105;
    private static final int REQUEST_CAMERA_PERMISSION = 106;
    private static final int MAX_IMPORT_BYTES = 256 * 1024;
    private static final int MAX_SCAN_IMAGE_BYTES = 20 * 1024 * 1024;
    private static final String STATE_SCAN_CAMERA_URI = "scan_camera_uri";
    private static final String DEFAULT_SOURCE =
            "local left = Instance.new(\"Part\")\n"
                    + "left.Name = \"Green block\"\n"
                    + "left.Position = Vector3.new(-2, 0, 0)\n"
                    + "left.Size = Vector3.new(2, 2, 2)\n"
                    + "left.Color = Color3.fromRGB(65, 210, 155)\n"
                    + "left.Parent = workspace\n"
                    + "\n"
                    + "local right = Instance.new(\"Part\")\n"
                    + "right.Name = \"Blue block\"\n"
                    + "right.Position = Vector3.new(2, 0, 0)\n"
                    + "right.Size = Vector3.new(1, 3, 1)\n"
                    + "right.Color = Color3.fromRGB(90, 155, 245)\n"
                    + "right.Parent = workspace\n"
                    + "\n"
                    + "print(\"Parts in preview:\", #workspace:GetChildren())\n";
    private static final String[] EXAMPLE_NAMES = {
            "Colored blocks", "Vector3 math", "Nested parts"
    };
    private static final String[] EXAMPLE_SCRIPTS = {
            DEFAULT_SOURCE,
            "local origin = Vector3.new(1, 2, 3)\n"
                    + "local direction = Vector3.xAxis * 4 + Vector3.yAxis\n"
                    + "local point = origin + direction\n"
                    + "print(\"Point:\", point)\n"
                    + "print(\"Distance from origin:\", point.Magnitude)\n",
            "local folder = Instance.new(\"Folder\")\n"
                    + "folder.Name = \"Model\"\n"
                    + "folder.Parent = workspace\n"
                    + "for i = 1, 3 do\n"
                    + "    local part = Instance.new(\"Part\")\n"
                    + "    part.Position = Vector3.new(i * 2 - 4, 0, 0)\n"
                    + "    part.Color = Color3.fromRGB(i * 70, 180, 240)\n"
                    + "    part.Parent = folder\n"
                    + "end\n"
                    + "print(\"Descendants:\", #workspace:GetDescendants())\n"
    };
    private static final String[] COMPLETIONS = {
            "Instance.new(\"Part\")", "Vector3.new(x, y, z)", "CFrame.new(x, y, z)",
            "CFrame.Angles(rx, ry, rz)", "Color3.fromRGB(r, g, b)", "workspace:GetChildren()",
            "workspace:GetDescendants()", "part.Parent = workspace", "part.Position",
            "part.Size", "part.Color", "part:Destroy()", "print()", "local", "function",
            "for i = 1, 3 do\n    \nend"
    };
    private static final String[] LIVE_SUGGESTIONS = {
            "table", "tonumber", "tostring", "true", "type", "typeof", "Instance.new(\"Part\")",
            "Vector3.new(x, y, z)", "CFrame.new(x, y, z)", "Color3.fromRGB(r, g, b)",
            "workspace:GetChildren()", "workspace:GetDescendants()", "print()"
    };

    private final ExecutorService runner = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable savePendingScript = this::saveCurrentScript;
    private ProjectStore projects;
    private LineNumberEditText sourceEditor;
    private TextView lineNumbers;
    private TextView projectTitle;
    private TextView outputView;
    private TextView inspectorView;
    private LinearLayout suggestionsRow;
    private CubeSurfaceView cubeView;
    private Button runButton;
    private boolean loadingProject;
    private UndoHistory undoHistory;
    private String beforeEdit;
    private int pausedLine;
    private int selectedPart = -1;
    private float[] currentScene = new float[0];
    private final Set<Integer> breakpoints = new LinkedHashSet<>();
    private Uri scanCameraUri;
    private final Runnable commitHistory = () -> {
        if (sourceEditor != null) {
            undoHistory.record(sourceEditor.getText().toString());
            beforeEdit = null;
        }
    };
    private String pendingRecovery;

    private void showRecoveryPrompt() {
        new AlertDialog.Builder(this)
                .setTitle("Recover unsaved edits?")
                .setMessage("A newer draft of " + projects.getActiveName()
                        + " was saved before the app closed.")
                .setNegativeButton("Discard", (dialog, which) -> projects.clearRecoveryDraft())
                .setPositiveButton("Recover", (dialog, which) -> {
                    loadingProject = true;
                    sourceEditor.setText(pendingRecovery);
                    sourceEditor.setSelection(sourceEditor.length());
                    loadingProject = false;
                    undoHistory.reset(pendingRecovery);
                    saveCurrentScript();
                    updateLineNumbers();
                })
                .show();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null && state.containsKey(STATE_SCAN_CAMERA_URI)) {
            scanCameraUri = Uri.parse(state.getString(STATE_SCAN_CAMERA_URI));
        }
        getWindow().setStatusBarColor(COLOR_BACKGROUND);
        getWindow().setNavigationBarColor(COLOR_BACKGROUND);
        projects = new ProjectStore(this, DEFAULT_SOURCE);
        undoHistory = new UndoHistory(projects.getActiveScript());
        pendingRecovery = projects.recoverableDraft();
        buildInterface();
        if (pendingRecovery != null) {
            showRecoveryPrompt();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (scanCameraUri != null) {
            state.putString(STATE_SCAN_CAMERA_URI, scanCameraUri.toString());
        }
    }

    private void buildInterface() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int outerPadding = dp(isWideLayout() ? 18 : 10);
        root.setPadding(outerPadding, outerPadding, outerPadding, outerPadding);
        root.setBackgroundColor(COLOR_BACKGROUND);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                view.setPadding(outerPadding,
                        outerPadding + insets.getSystemWindowInsetTop(),
                        outerPadding,
                        outerPadding + insets.getSystemWindowInsetBottom());
                return insets;
            });
        }

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), 0, dp(4), dp(8));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        logo.setContentDescription("Luau Playground logo");
        LinearLayout.LayoutParams logoLayout = new LinearLayout.LayoutParams(dp(40), dp(40));
        logoLayout.setMargins(0, 0, dp(10), 0);
        header.addView(logo, logoLayout);

        projectTitle = new TextView(this);
        projectTitle.setTextColor(COLOR_TEXT);
        projectTitle.setTextSize(isWideLayout() ? 17 : 15);
        projectTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        projectTitle.setSingleLine(true);
        projectTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        projectTitle.setPadding(dp(2), 0, dp(8), 0);
        projectTitle.setOnClickListener(this::showProjectsMenu);
        header.addView(projectTitle, new LinearLayout.LayoutParams(0, dp(48), 1));

        runButton = actionButton("Run");
        runButton.setId(R.id.script_run);
        runButton.setOnClickListener(this::runScript);
        header.addView(runButton, new LinearLayout.LayoutParams(dp(78), dp(42)));
        Button moreButton = smallButton("More");
        moreButton.setOnClickListener(this::showToolsMenu);
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(
                dp(68), dp(40));
        moreParams.setMargins(dp(7), 0, 0, 0);
        header.addView(moreButton, moreParams);
        root.addView(header);

        LinearLayout editorPanel = createPanel();
        LinearLayout previewPanel = createPanel();
        LinearLayout editorLabelRow = new LinearLayout(this);
        editorLabelRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView editorLabel = sectionLabel("SCRIPT");
        editorLabelRow.addView(editorLabel, new LinearLayout.LayoutParams(0, dp(32), 1));
        Button undoButton = smallButton("Undo");
        undoButton.setOnClickListener(view -> {
            commitPendingHistory();
            restoreHistory(undoHistory.undo());
        });
        editorLabelRow.addView(undoButton);
        Button redoButton = smallButton("Redo");
        redoButton.setOnClickListener(view -> {
            commitPendingHistory();
            restoreHistory(undoHistory.redo());
        });
        editorLabelRow.addView(redoButton);
        Button completeButton = smallButton("API");
        completeButton.setOnClickListener(this::showCompletions);
        editorLabelRow.addView(completeButton);
        Button scanButton = smallButton("Scan");
        scanButton.setId(R.id.scan_code);
        scanButton.setOnClickListener(this::showScanMenu);
        editorLabelRow.addView(scanButton);
        Button examplesButton = smallButton("Examples");
        LinearLayout.LayoutParams examplesParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(30));
        examplesParams.setMargins(dp(4), 0, 0, 0);
        examplesButton.setLayoutParams(examplesParams);
        examplesButton.setOnClickListener(this::showExamplesMenu);
        editorLabelRow.addView(examplesButton);
        editorPanel.addView(editorLabelRow);

        LinearLayout editorRow = new LinearLayout(this);
        editorRow.setBackground(roundedBackground(COLOR_EDITOR, dp(12)));
        lineNumbers = new TextView(this);
        lineNumbers.setTextColor(COLOR_MUTED);
        lineNumbers.setTextSize(14);
        lineNumbers.setTypeface(Typeface.MONOSPACE);
        lineNumbers.setGravity(Gravity.TOP | Gravity.RIGHT);
        lineNumbers.setPadding(dp(7), dp(8), dp(6), dp(8));
        lineNumbers.setOnClickListener(this::toggleBreakpointAtCursor);
        editorRow.addView(lineNumbers, new LinearLayout.LayoutParams(dp(40),
                LinearLayout.LayoutParams.MATCH_PARENT));

        sourceEditor = new LineNumberEditText(this);
        sourceEditor.setId(R.id.script_editor);
        sourceEditor.setGravity(Gravity.TOP | Gravity.START);
        sourceEditor.setTextSize(14);
        sourceEditor.setTypeface(Typeface.MONOSPACE);
        sourceEditor.setTextColor(COLOR_TEXT);
        sourceEditor.setHintTextColor(Color.rgb(130, 145, 158));
        sourceEditor.setHint("Write Luau here");
        sourceEditor.setBackgroundColor(Color.TRANSPARENT);
        sourceEditor.setPadding(dp(5), dp(8), dp(8), dp(8));
        sourceEditor.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        sourceEditor.setHorizontallyScrolling(true);
        sourceEditor.setSingleLine(false);
        sourceEditor.setText(projects.getActiveScript());
        sourceEditor.setOnScrollListener(() -> lineNumbers.scrollTo(0, sourceEditor.getScrollY()));
        HorizontalScrollView suggestionsScroll = new HorizontalScrollView(this);
        suggestionsScroll.setId(R.id.editor_suggestions);
        suggestionsScroll.setHorizontalScrollBarEnabled(false);
        suggestionsRow = new LinearLayout(this);
        suggestionsRow.setGravity(Gravity.CENTER_VERTICAL);
        suggestionsScroll.addView(suggestionsRow);
        suggestionsScroll.setVisibility(View.GONE);
        sourceEditor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                if (!loadingProject && beforeEdit == null) {
                    beforeEdit = text.toString();
                }
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                updateLineNumbers();
                updateLiveSuggestions(text, sourceEditor.getSelectionStart());
                if (!loadingProject) {
                    projects.saveRecoveryDraft(text.toString());
                    handler.removeCallbacks(savePendingScript);
                    handler.postDelayed(savePendingScript, 300);
                    handler.removeCallbacks(commitHistory);
                    handler.postDelayed(commitHistory, 500);
                }
            }

            @Override
            public void afterTextChanged(Editable editable) {
                SyntaxHighlighter.apply(sourceEditor);
            }
        });
        editorRow.addView(sourceEditor, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1));
        editorPanel.addView(editorRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        editorPanel.addView(suggestionsScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(36)));
        updateLineNumbers();
        SyntaxHighlighter.apply(sourceEditor);

        LinearLayout outputLabelRow = new LinearLayout(this);
        outputLabelRow.setGravity(Gravity.CENTER_VERTICAL);
        outputLabelRow.addView(sectionLabel("OUTPUT"),
                new LinearLayout.LayoutParams(0, dp(32), 1));
        Button copyButton = smallButton("Copy");
        copyButton.setOnClickListener(view -> copyOutput());
        outputLabelRow.addView(copyButton);
        Button clearButton = smallButton("Clear");
        clearButton.setOnClickListener(view -> outputView.setText(""));
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(30));
        clearParams.setMargins(dp(5), 0, 0, 0);
        outputLabelRow.addView(clearButton, clearParams);
        previewPanel.addView(outputLabelRow);

        ScrollView outputScroll = new ScrollView(this);
        outputScroll.setBackground(roundedBackground(COLOR_EDITOR, dp(12)));
        outputView = new TextView(this);
        outputView.setId(R.id.script_output);
        outputView.setText("Ready. Scripts run locally in a restricted Luau VM.");
        outputView.setTextColor(COLOR_MUTED);
        outputView.setTextSize(13);
        outputView.setTypeface(Typeface.MONOSPACE);
        outputView.setPadding(dp(10), dp(8), dp(10), dp(8));
        outputScroll.addView(outputView);
        LinearLayout.LayoutParams outputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        outputParams.bottomMargin = dp(8);
        previewPanel.addView(outputScroll, outputParams);

        LinearLayout previewTools = new LinearLayout(this);
        previewTools.setGravity(Gravity.CENTER_VERTICAL);
        previewTools.addView(sectionLabel("3D PREVIEW"),
                new LinearLayout.LayoutParams(0, dp(32), 1));
        Button frameButton = smallButton("Frame all");
        frameButton.setOnClickListener(view -> cubeView.frameAll());
        previewTools.addView(frameButton);
        Button resetCameraButton = smallButton("Reset");
        resetCameraButton.setOnClickListener(view -> cubeView.resetCamera());
        previewTools.addView(resetCameraButton);
        Button debugButton = smallButton("Debug");
        debugButton.setOnClickListener(this::showDebugMenu);
        previewTools.addView(debugButton);
        previewPanel.addView(previewTools);
        cubeView = new CubeSurfaceView(this);
        cubeView.setId(R.id.scene_view);
        cubeView.setOnPartSelectionListener(this::onPartSelected);
        previewPanel.addView(cubeView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, isWideLayout() ? 3 : 2));
        inspectorView = new TextView(this);
        inspectorView.setId(R.id.scene_inspector);
        inspectorView.setText("Tap a part to inspect it.");
        inspectorView.setTextColor(COLOR_MUTED);
        inspectorView.setTextSize(12);
        inspectorView.setPadding(dp(8), dp(6), dp(8), dp(6));
        inspectorView.setOnClickListener(view -> editSelectedPart());
        previewPanel.addView(inspectorView);

        LinearLayout workspace = new LinearLayout(this);
        workspace.setId(R.id.workspace_layout);
        boolean wide = isWideLayout();
        workspace.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout.LayoutParams editorPanelParams = wide
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.12f)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.1f);
        LinearLayout.LayoutParams previewPanelParams = wide
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.88f)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f);
        if (wide) {
            editorPanelParams.setMargins(0, 0, dp(10), 0);
        } else {
            editorPanelParams.setMargins(0, 0, 0, dp(8));
        }
        workspace.addView(editorPanel, editorPanelParams);
        workspace.addView(previewPanel, previewPanelParams);
        root.addView(workspace, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        updateProjectTitle();
        FrameLayout container = new FrameLayout(this);
        container.addView(root);
        setContentView(container);
        sourceEditor.setCursorListener(selection ->
                updateLiveSuggestions(sourceEditor.getText(), selection));
        showIntroCutscene(container);
    }

    private Button actionButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.rgb(7, 27, 22));
        button.setBackground(rippleBackground(COLOR_ACCENT, dp(13)));
        button.setElevation(dp(2));
        return button;
    }

    private Button smallButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(12);
        button.setTextColor(COLOR_TEXT);
        button.setMinHeight(dp(34));
        button.setMinimumHeight(dp(34));
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setBackground(rippleBackground(COLOR_SURFACE, dp(10)));
        return button;
    }

    private TextView sectionLabel(String label) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextColor(COLOR_ACCENT);
        view.setTextSize(12);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(dp(4), dp(7), 0, dp(5));
        return view;
    }

    private LinearLayout createPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(4), dp(12), dp(10));
        GradientDrawable background = roundedBackground(COLOR_SURFACE, dp(18));
        background.setStroke(dp(1), Color.rgb(36, 50, 65));
        panel.setBackground(background);
        return panel;
    }

    private GradientDrawable roundedBackground(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private android.graphics.drawable.Drawable rippleBackground(int color, int radius) {
        GradientDrawable content = roundedBackground(color, radius);
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(42, 255, 255, 255)),
                content, null);
    }

    private boolean isWideLayout() {
        return getResources().getConfiguration().screenWidthDp >= WIDE_LAYOUT_BREAKPOINT_DP;
    }

    private void updateLineNumbers() {
        if (sourceEditor == null || lineNumbers == null) {
            return;
        }
        int count = Math.max(1, sourceEditor.getLineCount());
        StringBuilder numbers = new StringBuilder(count * 3);
        for (int line = 1; line <= count; line++) {
            if (line > 1) {
                numbers.append('\n');
            }
            numbers.append(breakpoints.contains(line) ? "● " : "  ").append(line);
        }
        lineNumbers.setText(numbers);
    }

    private void updateProjectTitle() {
        projectTitle.setText(projects.getActiveName() + "  ▾");
    }

    private void saveCurrentScript() {
        if (sourceEditor != null) {
            handler.removeCallbacks(savePendingScript);
            projects.saveActiveScript(sourceEditor.getText().toString());
            projects.clearRecoveryDraft();
        }
    }

    private void activateProject(String name) {
        saveCurrentScript();
        projects.activate(name);
        displayActiveProject();
    }

    private void displayActiveProject() {
        handler.removeCallbacks(commitHistory);
        beforeEdit = null;
        loadingProject = true;
        sourceEditor.setText(projects.getActiveScript());
        sourceEditor.setSelection(sourceEditor.length());
        loadingProject = false;
        undoHistory.reset(projects.getActiveScript());
        breakpoints.clear();
        pausedLine = 0;
        updateLineNumbers();
        updateProjectTitle();
        cubeView.setParts(new float[0]);
        outputView.setText("Loaded " + projects.getActiveName() + ". Tap Run to preview it.");
    }

    private void showProjectsMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        for (String name : projects.names()) {
            menu.getMenu().add(name).setOnMenuItemClickListener(item -> {
                activateProject(name);
                return true;
            });
        }
        menu.getMenu().add("New script").setOnMenuItemClickListener(item -> {
            promptForName("New script", "Script " + (projects.names().size() + 1), name -> {
                saveCurrentScript();
                projects.create(name, "");
                displayActiveProject();
            });
            return true;
        });
        menu.getMenu().add("Rename current").setOnMenuItemClickListener(item -> {
            promptForName("Rename script", projects.getActiveName(), name -> {
                projects.renameActive(name);
                updateProjectTitle();
            });
            return true;
        });
        menu.getMenu().add("Duplicate current").setOnMenuItemClickListener(item -> {
            promptForName("Duplicate script", projects.getActiveName() + " copy", name -> {
                saveCurrentScript();
                projects.duplicateActive(name);
                displayActiveProject();
            });
            return true;
        });
        menu.getMenu().add("Delete current").setOnMenuItemClickListener(item -> {
            new AlertDialog.Builder(this)
                    .setTitle("Delete " + projects.getActiveName() + "?")
                    .setMessage("This removes the local script from this device.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (dialog, which) -> {
                        projects.deleteActive(DEFAULT_SOURCE);
                        displayActiveProject();
                    }).show();
            return true;
        });
        menu.getMenu().add("Import .luau file").setOnMenuItemClickListener(item -> {
            saveCurrentScript();
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("text/*");
            startActivityForResult(intent, REQUEST_IMPORT);
            return true;
        });
        menu.getMenu().add("Export .luau file").setOnMenuItemClickListener(item -> {
            saveCurrentScript();
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TITLE, projects.getActiveName() + ".luau");
            startActivityForResult(intent, REQUEST_EXPORT);
            return true;
        });
        menu.getMenu().add("Import project bundle (.zip)").setOnMenuItemClickListener(item -> {
            saveCurrentScript();
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/zip");
            startActivityForResult(intent, REQUEST_IMPORT_BUNDLE);
            return true;
        });
        menu.getMenu().add("Export project bundle (.zip)").setOnMenuItemClickListener(item -> {
            saveCurrentScript();
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/zip");
            intent.putExtra(Intent.EXTRA_TITLE, "luau-projects.zip");
            startActivityForResult(intent, REQUEST_EXPORT_BUNDLE);
            return true;
        });
        menu.show();
    }

    private void showExamplesMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        for (int index = 0; index < EXAMPLE_NAMES.length; index++) {
            final int selected = index;
            menu.getMenu().add(EXAMPLE_NAMES[index]).setOnMenuItemClickListener(item -> {
                loadExample(selected);
                return true;
            });
        }
        menu.show();
    }

    void loadExample(int index) {
        handler.removeCallbacks(commitHistory);
        beforeEdit = null;
        loadingProject = true;
        sourceEditor.setText(EXAMPLE_SCRIPTS[index]);
        sourceEditor.setSelection(sourceEditor.length());
        loadingProject = false;
        saveCurrentScript();
        undoHistory.reset(sourceEditor.getText().toString());
    }

    private void showCompletions(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        for (String completion : COMPLETIONS) {
            menu.getMenu().add(completion).setOnMenuItemClickListener(item -> {
                applyCompletion(completion);
                return true;
            });
        }
        menu.show();
    }

    private void updateLiveSuggestions(CharSequence text, int selection) {
        if (suggestionsRow == null) return;
        suggestionsRow.removeAllViews();
        if (selection < 0 || selection > text.length()) {
            findViewById(R.id.editor_suggestions).setVisibility(View.GONE);
            return;
        }
        int tokenStart = selection;
        while (tokenStart > 0 && isCompletionCharacter(text.charAt(tokenStart - 1))) {
            tokenStart--;
        }
        String prefix = text.subSequence(tokenStart, selection).toString();
        if (prefix.isEmpty()) {
            findViewById(R.id.editor_suggestions).setVisibility(View.GONE);
            return;
        }
        int shown = 0;
        for (String suggestion : LIVE_SUGGESTIONS) {
            if (!suggestion.startsWith(prefix)) continue;
            Button button = smallButton(suggestion);
            button.setSingleLine(true);
            button.setTransformationMethod(null);
            button.setTypeface(Typeface.MONOSPACE);
            button.setOnClickListener(view -> applyCompletion(suggestion));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(30));
            params.setMargins(0, 0, dp(5), 0);
            suggestionsRow.addView(button, params);
            if (++shown == 8) break;
        }
        findViewById(R.id.editor_suggestions).setVisibility(
                shown == 0 ? View.GONE : View.VISIBLE);
    }

    private static boolean isCompletionCharacter(char value) {
        return Character.isLetterOrDigit(value) || value == '_' || value == '.';
    }

    private void applyCompletion(String completion) {
        int start = sourceEditor.getSelectionStart();
        int end = sourceEditor.getSelectionEnd();
        int tokenStart = start;
        String text = sourceEditor.getText().toString();
        while (tokenStart > 0 && isCompletionCharacter(text.charAt(tokenStart - 1))) {
            tokenStart--;
        }
        sourceEditor.getText().replace(tokenStart, Math.max(start, end), completion);
        sourceEditor.setSelection(tokenStart + completion.length());
        sourceEditor.requestFocus();
    }

    private void restoreHistory(String source) {
        if (source == null) return;
        loadingProject = true;
        sourceEditor.setText(source);
        sourceEditor.setSelection(source.length());
        loadingProject = false;
        saveCurrentScript();
        updateLineNumbers();
    }

    private void commitPendingHistory() {
        handler.removeCallbacks(commitHistory);
        commitHistory.run();
    }

    private void showIntroCutscene(FrameLayout container) {
        SharedPreferences prefs = getSharedPreferences("luau_playground_intro", MODE_PRIVATE);
        if (prefs.getBoolean("shown", false)) {
            return;
        }
        prefs.edit().putBoolean("shown", true).apply();

        IntroCutsceneView cutscene = new IntroCutsceneView(this,
                () -> container.removeView(container.getChildAt(container.getChildCount() - 1)));
        container.addView(cutscene, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        playIntroSound();
    }

    private void playIntroSound() {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audio == null || audio.getRingerMode() == AudioManager.RINGER_MODE_SILENT) {
            return;
        }
        final int sampleRate = 22050;
        final int sampleCount = sampleRate * 17 / 10;
        short[] samples = new short[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            double t = i / (double) sampleRate;
            double progress = t / (sampleCount / (double) sampleRate);
            double envelope = Math.min(1.0, t * 4.0) * Math.max(0.0, 1.0 - progress);
            double frequency = 180.0 + 520.0 * progress;
            double sweep = Math.sin(2.0 * Math.PI * frequency * t);
            double hitTime = Math.max(0.0, t - 1.28);
            double impactEnvelope = t < 1.28 ? 0.0 : Math.exp(-hitTime * 15.0);
            double impact = Math.sin(2.0 * Math.PI * (72.0 - hitTime * 18.0) * t)
                    * impactEnvelope;
            samples[i] = (short) (Short.MAX_VALUE * 0.18
                    * (0.72 * sweep * envelope + 0.28 * impact));
        }
        AudioTrack track = null;
        try {
            track = new AudioTrack(AudioManager.STREAM_MUSIC, sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    sampleCount * 2, AudioTrack.MODE_STATIC);
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                track.release();
                return;
            }
            track.write(samples, 0, samples.length);
            track.setVolume(0.45f);
            track.play();
            AudioTrack playing = track;
            handler.postDelayed(playing::release, 2000);
        } catch (IllegalArgumentException error) {
            if (track != null) {
                track.release();
            }
        }
    }

    private void showToolsMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Scan handwritten code").setOnMenuItemClickListener(item -> {
            showScanMenu(anchor);
            return true;
        });
        menu.getMenu().add("Copy output").setOnMenuItemClickListener(item -> {
            copyOutput();
            return true;
        });
        menu.getMenu().add("Clear output").setOnMenuItemClickListener(item -> {
            outputView.setText("");
            return true;
        });
        menu.getMenu().add("Duplicate current script").setOnMenuItemClickListener(item -> {
            promptForName("Duplicate script", projects.getActiveName() + " copy", name -> {
                saveCurrentScript();
                projects.duplicateActive(name);
                displayActiveProject();
            });
            return true;
        });
        menu.show();
    }

    private void showScanMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Take photo").setOnMenuItemClickListener(item -> {
            startHandwritingCamera();
            return true;
        });
        menu.getMenu().add("Choose image").setOnMenuItemClickListener(item -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, REQUEST_SCAN_GALLERY);
            return true;
        });
        menu.show();
    }

    private void startHandwritingCamera() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.CAMERA)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA},
                    REQUEST_CAMERA_PERMISSION);
            return;
        }
        launchHandwritingCamera();
    }

    private void launchHandwritingCamera() {
        try {
            File photo = new File(getCacheDir(), "handwriting-code-" + System.currentTimeMillis() + ".jpg");
            scanCameraUri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", photo);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, scanCameraUri);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_SCAN_CAMERA);
        } catch (Exception error) {
            Toast.makeText(this, "Camera could not be opened: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void processScannedImage(Uri uri) {
        Toast.makeText(this, "Recognizing handwriting offline...", Toast.LENGTH_SHORT).show();
        runner.execute(() -> {
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                if (input == null) {
                    throw new IOException("The selected image could not be opened.");
                }
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                byte[] bytes = readAll(input, MAX_SCAN_IMAGE_BYTES);
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                int maxDimension = 3200;
                int largest = Math.max(bounds.outWidth, bounds.outHeight);
                int sample = 1;
                while (largest / sample > maxDimension) {
                    sample *= 2;
                }
                options.inSampleSize = sample;
                Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                String code = OfflineCodeScanner.scan(this, bitmap);
                if (bitmap != null) {
                    bitmap.recycle();
                }
                handler.post(() -> showScannedCodeReview(code));
            } catch (Exception error) {
                handler.post(() -> Toast.makeText(this,
                        "Handwriting scan failed: " + error.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private byte[] readAll(InputStream input, int maxBytes) throws IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (output.size() + read > maxBytes) {
                throw new IOException("The selected image exceeds 20 MB.");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private void showScannedCodeReview(String code) {
        EditText review = new EditText(this);
        review.setText(code);
        review.setSelection(review.length());
        review.setTypeface(Typeface.MONOSPACE);
        review.setTextSize(13);
        review.setTextColor(COLOR_TEXT);
        review.setBackground(roundedBackground(COLOR_EDITOR, dp(10)));
        review.setPadding(dp(10), dp(10), dp(10), dp(10));
        review.setMinHeight(dp(180));
        review.setHorizontallyScrolling(true);
        review.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);

        new AlertDialog.Builder(this)
                .setTitle("Review scanned code")
                .setMessage("Check and edit the text before adding it to the editor.")
                .setView(review)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Insert", (dialog, which) -> insertScannedCode(
                        review.getText().toString()))
                .setPositiveButton("Replace", (dialog, which) -> replaceScannedCode(
                        review.getText().toString()))
                .show();
    }

    private void replaceScannedCode(String code) {
        handler.removeCallbacks(commitHistory);
        beforeEdit = null;
        loadingProject = true;
        sourceEditor.setText(code);
        sourceEditor.setSelection(sourceEditor.length());
        loadingProject = false;
        saveCurrentScript();
        undoHistory.reset(code);
        breakpoints.clear();
        updateLineNumbers();
        Toast.makeText(this, "Scanned code added", Toast.LENGTH_SHORT).show();
    }

    private void insertScannedCode(String code) {
        int start = sourceEditor.getSelectionStart();
        int end = sourceEditor.getSelectionEnd();
        sourceEditor.getText().replace(start, end, code);
        sourceEditor.setSelection(start + code.length());
        saveCurrentScript();
        Toast.makeText(this, "Scanned code inserted", Toast.LENGTH_SHORT).show();
    }

    private void showDebugMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Toggle breakpoint at cursor").setOnMenuItemClickListener(item -> {
            toggleBreakpointAtCursor(anchor);
            return true;
        });
        menu.getMenu().add("Run to breakpoint").setOnMenuItemClickListener(item -> {
            pausedLine = 0;
            executeScript(false);
            return true;
        });
        menu.getMenu().add("Step (replay from start)").setOnMenuItemClickListener(item -> {
            if (pausedLine <= 0) {
                Toast.makeText(this, "Run to a breakpoint first.", Toast.LENGTH_SHORT).show();
            } else {
                breakpoints.clear();
                breakpoints.add(pausedLine + 1);
                executeScript(true);
            }
            return true;
        });
        menu.getMenu().add("Clear breakpoints").setOnMenuItemClickListener(item -> {
            breakpoints.clear();
            updateLineNumbers();
            return true;
        });
        menu.show();
    }

    private void toggleBreakpointAtCursor(View ignored) {
        if (sourceEditor == null) return;
        int offset = sourceEditor.getSelectionStart();
        int line = sourceEditor.getLayout() == null ? 1
                : sourceEditor.getLayout().getLineForOffset(offset) + 1;
        if (!breakpoints.add(line)) {
            breakpoints.remove(line);
        }
        updateLineNumbers();
        Toast.makeText(this, (breakpoints.contains(line) ? "Breakpoint set at line "
                : "Breakpoint cleared at line ") + line, Toast.LENGTH_SHORT).show();
    }

    private interface NameCallback {
        void onName(String name);
    }

    private void promptForName(String title, String initial, NameCallback callback) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(initial);
        input.setSelection(input.length());
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> callback.onName(
                        input.getText().toString()))
                .show();
    }

    private void copyOutput() {
        String text = outputView.getText().toString();
        ClipboardManager clipboard = (ClipboardManager) getSystemService(
                Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Luau output", text));
            Toast.makeText(this, "Output copied", Toast.LENGTH_SHORT).show();
        }
    }

    private void runScript(View ignored) {
        pausedLine = 0;
        executeScript(false);
    }

    private void executeScript(boolean replayStep) {
        saveCurrentScript();
        final String source = sourceEditor.getText().toString();
        int sourceLineCount = sourceEditor.getLineCount();
        int[] breakpointCandidates = new int[breakpoints.size()];
        int breakpointCount = 0;
        for (Integer line : breakpoints) {
            if (line > 0 && line <= sourceLineCount) {
                breakpointCandidates[breakpointCount++] = line;
            }
        }
        final int[] breakpointArray = new int[breakpointCount];
        System.arraycopy(breakpointCandidates, 0, breakpointArray, 0, breakpointCount);
        InputMethodManager inputMethod = (InputMethodManager) getSystemService(
                Context.INPUT_METHOD_SERVICE);
        if (inputMethod != null) {
            inputMethod.hideSoftInputFromWindow(sourceEditor.getWindowToken(), 0);
        }
        runButton.setEnabled(false);
        outputView.setText("Running locally...");

        runner.execute(() -> {
            final LuauRunner.Result result;
            try {
                result = LuauRunner.runScript(source, breakpointArray);
            } catch (UnsatisfiedLinkError | JSONException error) {
                runOnUiThread(() -> {
                    runButton.setEnabled(true);
                    outputView.setText("Could not run script: " + error.getMessage());
                });
                return;
            }
            runOnUiThread(() -> {
                runButton.setEnabled(true);
                pausedLine = result.breakpointLine;
                String output = result.output.isEmpty() ? "(no output)" : result.output;
                if (replayStep && result.breakpointLine > 0) {
                    output += "\n[Replay step: script was rerun from the beginning.]";
                }
                outputView.setText(output);
                cubeView.setParts(result.parts);
                currentScene = result.parts.clone();
                selectedPart = -1;
                updateInspector();
                navigateToErrorLine(result.output);
            });
        });
    }

    private void navigateToErrorLine(String output) {
        int marker = output.indexOf("playground:");
        if (marker < 0) return;
        int start = marker + "playground:".length();
        int end = start;
        while (end < output.length() && Character.isDigit(output.charAt(end))) end++;
        if (end == start) return;
        try {
            int line = Integer.parseInt(output.substring(start, end));
            int lineIndex = Math.max(0, Math.min(line - 1, sourceEditor.getLineCount() - 1));
            int offset = sourceEditor.getLayout() == null ? 0
                    : sourceEditor.getLayout().getLineStart(lineIndex);
            sourceEditor.requestFocus();
            sourceEditor.setSelection(offset);
            if (sourceEditor.getLayout() != null) {
                sourceEditor.requestFocus();
                sourceEditor.post(() -> sourceEditor.scrollTo(0,
                        sourceEditor.getLayout().getLineTop(lineIndex)));
            }
        } catch (NumberFormatException ignored) {
            // Ignore output that only resembles a Luau line reference.
        }
    }

    void onPartSelected(int index) {
        selectedPart = index >= 0 && index < currentScene.length / 13 ? index : -1;
        cubeView.setSelectedIndex(selectedPart);
        updateInspector();
        if (selectedPart >= 0) editSelectedPart();
    }

    private void updateInspector() {
        if (inspectorView == null) return;
        if (selectedPart < 0 || selectedPart * 13 + 12 >= currentScene.length) {
            inspectorView.setText("Tap a part to inspect it.");
            return;
        }
        int offset = selectedPart * 13;
        inspectorView.setText(String.format(java.util.Locale.US,
                "Part %d  Position (%.1f, %.1f, %.1f)  Size (%.1f, %.1f, %.1f)  Color #%02X%02X%02X · tap to edit",
                selectedPart + 1,
                currentScene[offset], currentScene[offset + 1], currentScene[offset + 2],
                currentScene[offset + 3], currentScene[offset + 4], currentScene[offset + 5],
                Math.round(currentScene[offset + 6] * 255),
                Math.round(currentScene[offset + 7] * 255),
                Math.round(currentScene[offset + 8] * 255)));
    }

    private void editSelectedPart() {
        if (selectedPart < 0 || selectedPart * 13 + 12 >= currentScene.length) return;
        int offset = selectedPart * 13;
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        String[] labels = {"Position x,y,z", "Size x,y,z", "Color r,g,b (0-255)",
                "Rotation x,y,z (radians)"};
        EditText[] inputs = new EditText[4];
        for (int index = 0; index < inputs.length; index++) {
            TextView label = new TextView(this);
            label.setText(labels[index]);
            fields.addView(label);
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_NUMBER_FLAG_DECIMAL
                    | InputType.TYPE_NUMBER_FLAG_SIGNED);
            int start = offset + index * 3;
            if (index == 3) start = offset + 9;
            if (index == 2) {
                input.setInputType(InputType.TYPE_CLASS_TEXT);
                input.setText(String.format(java.util.Locale.US, "%.0f, %.0f, %.0f",
                        currentScene[start] * 255, currentScene[start + 1] * 255,
                        currentScene[start + 2] * 255));
            } else {
                input.setText(String.format(java.util.Locale.US, "%.3f, %.3f, %.3f",
                        currentScene[start], currentScene[start + 1], currentScene[start + 2]));
            }
            fields.addView(input);
            inputs[index] = input;
        }
        String[] shapes = {"Block", "Ball", "Wedge"};
        Spinner shapePicker = new Spinner(this);
        shapePicker.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, shapes));
        shapePicker.setSelection(Math.max(0, Math.min(2, (int) currentScene[offset + 12])));
        fields.addView(shapePicker);
        new AlertDialog.Builder(this)
                .setTitle("Edit part " + (selectedPart + 1))
                .setView(fields)
                .setNegativeButton("Close", null)
                .setPositiveButton("Apply", (dialog, which) -> {
                    currentScene[offset + 12] = shapePicker.getSelectedItemPosition();
                    for (int group = 0; group < inputs.length; group++) {
                        String[] values = inputs[group].getText().toString().split(",");
                        if (values.length != 3) continue;
                        int start = group == 3 ? offset + 9 : offset + group * 3;
                        for (int axis = 0; axis < 3; axis++) {
                            try {
                                float value = Float.parseFloat(values[axis].trim());
                                currentScene[start + axis] = group == 2
                                        ? Math.max(0, Math.min(255, value)) / 255f
                                        : value;
                            } catch (NumberFormatException ignored) {
                                Toast.makeText(this, "Invalid property value",
                                        Toast.LENGTH_SHORT).show();
                            }
                        }
                    }
                    cubeView.updateParts(currentScene);
                    updateInspector();
                })
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CAMERA_PERMISSION) {
            if (grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                launchHandwritingCamera();
            } else {
                Toast.makeText(this, "Camera permission is needed for a photo scan.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SCAN_CAMERA) {
            if (resultCode == RESULT_OK && scanCameraUri != null) {
                processScannedImage(scanCameraUri);
            }
            return;
        }
        if (requestCode == REQUEST_SCAN_GALLERY) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                processScannedImage(data.getData());
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        try {
            if (requestCode == REQUEST_IMPORT) {
                String contents = readImportedScript(data.getData());
                handler.removeCallbacks(commitHistory);
                beforeEdit = null;
                loadingProject = true;
                sourceEditor.setText(contents);
                sourceEditor.setSelection(0);
                loadingProject = false;
                saveCurrentScript();
                undoHistory.reset(contents);
                breakpoints.clear();
                updateLineNumbers();
                Toast.makeText(this, "Script imported", Toast.LENGTH_SHORT).show();
            } else if (requestCode == REQUEST_EXPORT) {
                try (OutputStream output = getContentResolver().openOutputStream(data.getData())) {
                    if (output == null) {
                        throw new IOException("The selected destination could not be opened.");
                    }
                    output.write(sourceEditor.getText().toString().getBytes(StandardCharsets.UTF_8));
                    Toast.makeText(this, "Script exported", Toast.LENGTH_SHORT).show();
                }
            } else if (requestCode == REQUEST_IMPORT_BUNDLE) {
                importBundle(data.getData());
            } else if (requestCode == REQUEST_EXPORT_BUNDLE) {
                exportBundle(data.getData());
            }
        } catch (IOException error) {
            Toast.makeText(this, "File operation failed: " + error.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void importBundle(android.net.Uri uri) throws IOException {
        InputStream selectedFile = getContentResolver().openInputStream(uri);
        if (selectedFile == null) throw new IOException("The selected bundle could not be opened.");
        int imported = 0;
        int entryCount = 0;
        int fileCount = 0;
        int totalBytes = 0;
        try (ZipInputStream zip = new ZipInputStream(selectedFile)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entryCount > 100) {
                    throw new IOException("A project bundle may contain at most 100 entries.");
                }
                String entryName = entry.getName();
                if (!entry.isDirectory()) {
                    if (++fileCount > 50) {
                        throw new IOException("A project bundle may contain at most 50 files.");
                    }
                    String basename = entryName.substring(entryName.lastIndexOf('/') + 1);
                    boolean isScript = basename.toLowerCase(java.util.Locale.ROOT)
                            .endsWith(".luau");
                    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = zip.read(buffer)) != -1) {
                        totalBytes += count;
                        if (totalBytes > 2 * 1024 * 1024
                                || (isScript && bytes.size() + count > MAX_IMPORT_BYTES)) {
                            throw new IOException("Bundle exceeds script size limits.");
                        }
                        bytes.write(buffer, 0, count);
                    }
                    if (isScript) {
                        int extension = basename.lastIndexOf('.');
                        String name = extension > 0 ? basename.substring(0, extension) : basename;
                        if (name.trim().isEmpty()) {
                            throw new IOException("Bundle contains an unnamed script.");
                        }
                        projects.create(name, new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                        imported++;
                    }
                }
                zip.closeEntry();
            }
        }
        if (imported == 0) throw new IOException("Bundle contains no .luau scripts.");
        displayActiveProject();
        Toast.makeText(this, "Imported " + imported + " scripts", Toast.LENGTH_SHORT).show();
    }

    private void exportBundle(android.net.Uri uri) throws IOException {
        OutputStream selectedFile = getContentResolver().openOutputStream(uri);
        if (selectedFile == null) throw new IOException("The selected destination could not be opened.");
        try (ZipOutputStream zip = new ZipOutputStream(selectedFile)) {
            int index = 1;
            for (String name : projects.names()) {
                String safeName = name.replaceAll("[^A-Za-z0-9._-]", "_");
                if (safeName.isEmpty()) safeName = "script";
                zip.putNextEntry(new ZipEntry(String.format(java.util.Locale.ROOT,
                        "%02d_%s.luau", index++, safeName)));
                zip.write(projects.getScript(name).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        Toast.makeText(this, "Project bundle exported", Toast.LENGTH_SHORT).show();
    }

    private String readImportedScript(android.net.Uri uri) throws IOException {
        InputStream selectedFile = getContentResolver().openInputStream(uri);
        if (selectedFile == null) {
            throw new IOException("The selected file could not be opened.");
        }
        try (InputStream input = selectedFile;
             BufferedReader reader = new BufferedReader(new InputStreamReader(input,
                     StandardCharsets.UTF_8))) {
            StringBuilder source = new StringBuilder();
            char[] buffer = new char[4096];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                if (source.length() + count > MAX_IMPORT_BYTES) {
                    throw new IOException("Scripts are limited to 256 KiB.");
                }
                source.append(buffer, 0, count);
            }
            return source.toString();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(savePendingScript);
        saveCurrentScript();
        if (cubeView != null) {
            cubeView.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (cubeView != null) {
            cubeView.onResume();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(savePendingScript);
        runner.shutdownNow();
        super.onDestroy();
    }

    private static final class IntroCutsceneView extends View {
        private static final long DURATION_MS = 4800;
        private static final int ACCENT = Color.rgb(83, 216, 163);
        private static final int BLUE = Color.rgb(92, 175, 255);

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long startedAt = android.os.SystemClock.uptimeMillis();
        private final Runnable finish;
        private final Typeface face = Typeface.create("sans-serif-black", Typeface.BOLD);
        private boolean finished;

        IntroCutsceneView(Context context, Runnable finish) {
            super(context);
            this.finish = finish;
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            setOnClickListener(view -> finishNow());
            setContentDescription("Luau Playground intro. Tap to skip.");
            postInvalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            long elapsed = android.os.SystemClock.uptimeMillis() - startedAt;
            float time = elapsed / 1000f;
            float width = getWidth();
            float height = getHeight();
            float density = getResources().getDisplayMetrics().density;
            drawBackdrop(canvas, width, height, density, time);

            float enter = clamp((elapsed - 300) / 1550f);
            float eased = 1f - (float) Math.pow(1f - enter, 3);
            float bounce = elapsed > 1850 && elapsed < 2600
                    ? (float) Math.sin((elapsed - 1850) / 750f * Math.PI) * 0.035f : 0f;
            float textSize = Math.min(34f * density, (width - 36f * density) * 0.095f);
            paint.setTypeface(face);
            paint.setTextSize(textSize);
            float luauWidth = paint.measureText("LUAU");
            float playgroundWidth = paint.measureText("PLAYGROUND");
            float gap = textSize * 0.42f;
            float totalWidth = luauWidth + gap + playgroundWidth;
            float centerX = width * 0.5f;
            float baseline = height * 0.48f;
            float targetLeft = centerX - totalWidth * 0.5f;
            float targetRight = targetLeft + luauWidth + gap;
            float startLeft = -luauWidth - density * 28f;
            float startRight = width + density * 28f;
            float left = startLeft + (targetLeft - startLeft) * eased;
            float right = startRight + (targetRight - startRight) * eased;
            float scale = 1f + bounce;
            canvas.save();
            canvas.scale(scale, scale, centerX, baseline);
            drawWord(canvas, "LUAU", left, baseline, textSize, ACCENT, eased);
            drawWord(canvas, "PLAYGROUND", right, baseline, textSize, BLUE, eased);
            canvas.restore();

            float reveal = clamp((elapsed - 1500) / 750f);
            if (reveal > 0f) {
                paint.clearShadowLayer();
                paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                paint.setTextSize(12f * density);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setColor(Color.argb((int) (210 * reveal), 184, 203, 218));
                canvas.drawText("CODE  /  CREATE  /  PLAY", centerX,
                        baseline + textSize * 1.25f, paint);

                paint.setTextSize(10f * density);
                paint.setColor(Color.argb((int) (140 * reveal), 139, 157, 172));
                canvas.drawText("TAP TO SKIP", centerX, height - 34f * density, paint);
            }
            if (elapsed >= DURATION_MS) {
                finishNow();
                return;
            }
            postInvalidateDelayed(16);
        }

        private void drawBackdrop(Canvas canvas, float width, float height, float density,
                                  float time) {
            canvas.drawColor(Color.rgb(7, 12, 19));
            paint.setShader(new RadialGradient(width * 0.5f, height * 0.48f,
                    Math.max(width, height) * 0.63f,
                    new int[]{Color.rgb(24, 53, 65), Color.rgb(10, 20, 30),
                            Color.rgb(7, 12, 19)},
                    new float[]{0f, 0.44f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, width, height, paint);
            paint.setShader(null);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, density));
            paint.setColor(Color.argb(28, 83, 216, 163));
            float horizon = height * 0.66f;
            for (int i = 0; i <= 12; i++) {
                float x = width * i / 12f;
                canvas.drawLine(width * 0.5f, horizon, x, height, paint);
            }
            for (int i = 0; i < 10; i++) {
                float amount = (i / 9f);
                float y = horizon + (height - horizon) * amount * amount;
                canvas.drawLine(0, y, width, y, paint);
            }
            paint.setStyle(Paint.Style.FILL);

            float pulse = 0.5f + 0.5f * (float) Math.sin(time * 2.2f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * density);
            paint.setColor(Color.argb(45 + (int) (35 * pulse), 83, 216, 163));
            float radius = Math.min(width, height) * (0.16f + 0.012f * pulse);
            canvas.drawCircle(width * 0.5f, height * 0.48f, radius, paint);
            canvas.drawCircle(width * 0.5f, height * 0.48f, radius * 1.3f,
                    paint);
            paint.setStyle(Paint.Style.FILL);

            for (int i = 0; i < 34; i++) {
                float seed = i * 0.6180339f;
                float x = (float) ((seed * width + Math.sin(time * 0.7f + i) * 18f * density)
                        % width);
                if (x < 0f) x += width;
                float y = height * (0.12f + (i % 11) * 0.071f)
                        + (float) Math.sin(time * 0.8f + i * 2.1f) * 8f * density;
                int alpha = 55 + (int) (110 * (0.5f + 0.5f
                        * Math.sin(time * 2f + i)));
                paint.setColor(i % 3 == 0 ? Color.argb(alpha, 92, 175, 255)
                        : Color.argb(alpha, 83, 216, 163));
                float radiusPx = (i % 4 == 0 ? 2f : 1f) * density;
                canvas.drawCircle(x, y, radiusPx, paint);
            }

            Path cube = new Path();
            float cx = width * 0.5f;
            float cy = height * 0.48f;
            float size = Math.min(width, height) * 0.11f;
            float drift = (float) Math.sin(time * 1.4f) * size * 0.1f;
            cube.moveTo(cx, cy - size + drift);
            cube.lineTo(cx + size, cy - size * 0.45f);
            cube.lineTo(cx + size, cy + size * 0.55f);
            cube.lineTo(cx, cy + size);
            cube.lineTo(cx - size, cy + size * 0.55f);
            cube.lineTo(cx - size, cy - size * 0.45f);
            cube.close();
            cube.moveTo(cx, cy - size + drift);
            cube.lineTo(cx, cy + size);
            cube.moveTo(cx - size, cy - size * 0.45f);
            cube.lineTo(cx, cy);
            cube.lineTo(cx + size, cy - size * 0.45f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.2f * density);
            paint.setColor(Color.argb(45, 83, 216, 163));
            canvas.drawPath(cube, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawWord(Canvas canvas, String word, float x, float baseline,
                              float size, int color, float progress) {
            paint.setTypeface(face);
            paint.setTextSize(size);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setShader(null);
            paint.clearShadowLayer();
            float depth = 1.4f * getResources().getDisplayMetrics().density;
            for (int layer = 8; layer >= 1; layer--) {
                paint.setColor(Color.argb((int) (24 + progress * 12), 9, 53, 53));
                canvas.drawText(word, x + layer * depth, baseline + layer * depth, paint);
            }
            paint.setColor(color);
            paint.setShadowLayer(size * 0.48f, 0f, 0f,
                    Color.argb((int) (90 + progress * 110),
                            Color.red(color), Color.green(color), Color.blue(color)));
            canvas.drawText(word, x, baseline, paint);
            paint.clearShadowLayer();
            paint.setShader(new LinearGradient(x, baseline - size, x, baseline,
                    new int[]{Color.WHITE, color, Color.rgb(
                            Color.red(color) / 3, Color.green(color) / 2,
                            Color.blue(color) / 2)},
                    null, Shader.TileMode.CLAMP));
            canvas.drawText(word, x, baseline, paint);
            paint.setShader(null);
        }

        private void finishNow() {
            if (finished) return;
            finished = true;
            finish.run();
        }

        private static float clamp(float value) {
            return Math.max(0f, Math.min(1f, value));
        }
    }

    private static final class LineNumberEditText extends EditText {
        private static final String INDENT_UNIT = "    ";

        interface CursorListener {
            void onSelectionChanged(int selection);
        }

        private Runnable scrollListener;
        private CursorListener cursorListener;
        private boolean adjustingText;

        LineNumberEditText(Context context) {
            super(context);
            addTextChangedListener(new TextWatcher() {
                private int changeStart;
                private int removed;
                private int added;
                private int oldSelectionStart;
                private int oldSelectionEnd;
                private char oldDeleted;
                private char oldPrevious;
                private char oldNext;
                private String oldLinePrefix;
                private String oldLineSuffix;
                private String oldIndent;

                @Override
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                    changeStart = start;
                    removed = count;
                    added = after;
                    oldSelectionStart = getSelectionStart();
                    oldSelectionEnd = getSelectionEnd();
                    oldPrevious = start > 0 ? text.charAt(start - 1) : '\0';
                    oldDeleted = count > 0 ? text.charAt(start) : '\0';
                    int oldChangeEnd = Math.min(text.length(), start + count);
                    oldNext = oldChangeEnd < text.length() ? text.charAt(oldChangeEnd) : '\0';
                    int lineStart = start;
                    while (lineStart > 0 && text.charAt(lineStart - 1) != '\n') lineStart--;
                    int lineEnd = oldChangeEnd;
                    while (lineEnd < text.length() && text.charAt(lineEnd) != '\n') lineEnd++;
                    oldLinePrefix = text.subSequence(lineStart, start).toString();
                    oldLineSuffix = text.subSequence(oldChangeEnd, lineEnd).toString();
                    int indentEnd = lineStart;
                    while (indentEnd < start && (text.charAt(indentEnd) == ' '
                            || text.charAt(indentEnd) == '\t')) indentEnd++;
                    oldIndent = text.subSequence(lineStart, indentEnd).toString();
                }

                @Override
                public void onTextChanged(CharSequence text, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(android.text.Editable text) {
                    if (adjustingText || isComposing(text)) return;
                    if (handleOvertype(text) || handlePairDeletion(text)
                            || handlePairInsertion(text)) return;
                    handleNewline(text);
                }

                private boolean handleOvertype(android.text.Editable text) {
                    if (removed != 0 || added != 1 || oldSelectionStart != oldSelectionEnd
                            || oldSelectionStart != changeStart || changeStart + 1 >= text.length()
                            || oldNext == '\0' || text.charAt(changeStart) != oldNext
                            || !isClosingPair(oldNext) || text.charAt(changeStart + 1) != oldNext) {
                        return false;
                    }
                    int editStart = changeStart;
                    editText(text, () -> {
                        text.delete(editStart, editStart + 1);
                        setSelection(editStart + 1);
                    });
                    return true;
                }

                private boolean handlePairDeletion(android.text.Editable text) {
                    if (removed != 1 || added != 0 || oldSelectionStart != oldSelectionEnd
                            || oldSelectionStart != changeStart + 1
                            || !isOpeningPair(oldDeleted) || oldNext != closingPair(oldDeleted)
                            || changeStart >= text.length()
                            || text.charAt(changeStart) != oldNext) {
                        return false;
                    }
                    int editStart = changeStart;
                    editText(text, () -> {
                        text.delete(editStart, editStart + 1);
                        setSelection(editStart);
                    });
                    return true;
                }

                private boolean handlePairInsertion(android.text.Editable text) {
                    if (removed != 0 || added != 1 || oldSelectionStart != oldSelectionEnd
                            || oldSelectionStart != changeStart || changeStart >= text.length()) {
                        return false;
                    }
                    char opening = text.charAt(changeStart);
                    if (!isOpeningPair(opening)) return false;
                    int editStart = changeStart;
                    editText(text, () -> {
                        text.insert(editStart + 1, String.valueOf(closingPair(opening)));
                        setSelection(editStart + 1);
                    });
                    return true;
                }

                private void handleNewline(android.text.Editable text) {
                    if (removed != 0 || added != 1 || oldSelectionStart != oldSelectionEnd
                            || oldSelectionStart != changeStart || changeStart >= text.length()
                            || text.charAt(changeStart) != '\n') return;

                    String baseIndent = oldIndent;
                    int newlineStart = changeStart;
                    if (oldPrevious == '{' && oldNext == '}') {
                        String braceIndent = baseIndent;
                        String indentUnit = indentUnit(braceIndent);
                        editText(text, () -> {
                            text.insert(newlineStart + 1, indentUnit + "\n" + braceIndent);
                            setSelection(newlineStart + 1 + indentUnit.length());
                        });
                        return;
                    }

                    String code = stripLineComment(oldLinePrefix).trim();
                    String closer = oldLineSuffix.trim().isEmpty()
                            ? blockCloser(code) : null;
                    boolean alreadyClosed = closer != null
                            && hasMatchingCloserAfter(text, changeStart + 1, closer);
                    if (isClosingBlockLine(code)) {
                        if (baseIndent.endsWith(INDENT_UNIT)) {
                            baseIndent = baseIndent.substring(0,
                                    baseIndent.length() - INDENT_UNIT.length());
                        } else if (baseIndent.endsWith("\t")) {
                            baseIndent = baseIndent.substring(0, baseIndent.length() - 1);
                        }
                    }
                    String lineIndent = baseIndent;
                    String innerIndent = closer != null
                            ? lineIndent + indentUnit(lineIndent) : lineIndent;
                    String insertion = innerIndent;
                    if (closer != null && !alreadyClosed) {
                        insertion += "\n" + lineIndent + closer;
                    }
                    if (insertion.isEmpty()) return;
                    String textToInsert = insertion;
                    editText(text, () -> {
                        text.insert(newlineStart + 1, textToInsert);
                        setSelection(newlineStart + 1 + innerIndent.length());
                    });
                }

                private String indentUnit(String indent) {
                    return indent.endsWith("\t") ? "\t" : INDENT_UNIT;
                }

                private boolean hasMatchingCloserAfter(CharSequence text, int start,
                        String expectedCloser) {
                    java.util.ArrayList<String> nestedClosers = new java.util.ArrayList<>();
                    int lineStart = start;
                    while (lineStart < text.length()) {
                        int lineEnd = lineStart;
                        while (lineEnd < text.length() && text.charAt(lineEnd) != '\n') lineEnd++;
                        String line = stripLineComment(text.subSequence(lineStart, lineEnd)
                                .toString()).trim();
                        lineStart = lineEnd + 1;
                        if (line.isEmpty()) continue;
                        String foundCloser = leadingCloser(line);
                        if (foundCloser != null) {
                            if (nestedClosers.isEmpty()) return foundCloser.equals(expectedCloser);
                            if (nestedClosers.get(nestedClosers.size() - 1).equals(foundCloser)) {
                                nestedClosers.remove(nestedClosers.size() - 1);
                            }
                            continue;
                        }
                        String nestedCloser = blockCloser(line);
                        if (nestedCloser != null) nestedClosers.add(nestedCloser);
                    }
                    return false;
                }

                private boolean isComposing(CharSequence text) {
                    if (!(text instanceof android.text.Spannable)) return false;
                    android.text.Spannable spannable = (android.text.Spannable) text;
                    int composingStart = BaseInputConnection.getComposingSpanStart(spannable);
                    int composingEnd = BaseInputConnection.getComposingSpanEnd(spannable);
                    return composingStart >= 0 && composingEnd >= composingStart
                            && composingStart <= changeStart + Math.max(added, 1)
                            && composingEnd >= changeStart;
                }

                private void editText(android.text.Editable text, Runnable edit) {
                    adjustingText = true;
                    try {
                        edit.run();
                    } finally {
                        adjustingText = false;
                    }
                }

                private boolean isOpeningPair(char value) {
                    return value == '(' || value == '[' || value == '{'
                            || value == '"' || value == '\'' || value == '`';
                }

                private boolean isClosingPair(char value) {
                    return value == ')' || value == ']' || value == '}'
                            || value == '"' || value == '\'' || value == '`';
                }

                private char closingPair(char value) {
                    switch (value) {
                        case '(': return ')';
                        case '[': return ']';
                        case '{': return '}';
                        default: return value;
                    }
                }

                private String blockCloser(String sourceLine) {
                    String line = stripLineComment(sourceLine).trim();
                    if (line.isEmpty() || line.startsWith("elseif ")) return null;
                    if (line.equals("repeat")) return "until ";
                    if (line.equals("else") || line.equals("do") || line.endsWith(" then")
                            || line.endsWith(" do")) return "end";
                    if (line.startsWith("function ") || line.startsWith("local function ")) {
                        int open = line.indexOf('(');
                        int close = line.lastIndexOf(')');
                        if (open >= 0 && close > open) {
                            String tail = line.substring(close + 1).trim();
                            if (tail.isEmpty() || tail.startsWith(":")) return "end";
                        }
                    }
                    return null;
                }

                private boolean isClosingBlockLine(String line) {
                    return leadingCloser(line) != null;
                }

                private String leadingCloser(String line) {
                    String trimmed = stripLineComment(line).trim();
                    if (startsWithWord(trimmed, "end")) return "end";
                    if (startsWithWord(trimmed, "until")) return "until";
                    return null;
                }

                private boolean startsWithWord(String line, String word) {
                    return line.startsWith(word) && (line.length() == word.length()
                            || Character.isWhitespace(line.charAt(word.length())));
                }

                private String stripLineComment(String line) {
                    char quote = '\0';
                    boolean escaped = false;
                    for (int index = 0; index < line.length(); index++) {
                        char current = line.charAt(index);
                        if (escaped) {
                            escaped = false;
                        } else if (current == '\\' && quote != '\0') {
                            escaped = true;
                        } else if (quote != '\0' && current == quote) {
                            quote = '\0';
                        } else if (quote == '\0' && (current == '"' || current == '\''
                                || current == '`')) {
                            quote = current;
                        } else if (quote == '\0' && current == '-' && index + 1 < line.length()
                                && line.charAt(index + 1) == '-') {
                            return line.substring(0, index);
                        }
                    }
                    return line;
                }
            });
        }

        void setOnScrollListener(Runnable listener) {
            scrollListener = listener;
        }

        void setCursorListener(CursorListener listener) {
            cursorListener = listener;
        }

        @Override
        protected void onSelectionChanged(int selectionStart, int selectionEnd) {
            super.onSelectionChanged(selectionStart, selectionEnd);
            if (cursorListener != null) cursorListener.onSelectionChanged(selectionStart);
        }

        @Override
        protected void onScrollChanged(int horizontal, int vertical,
                int oldHorizontal, int oldVertical) {
            super.onScrollChanged(horizontal, vertical, oldHorizontal, oldVertical);
            if (scrollListener != null) {
                scrollListener.run();
            }
        }
    }
}
