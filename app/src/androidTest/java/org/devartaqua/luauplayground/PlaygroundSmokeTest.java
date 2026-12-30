package org.devartaqua.luauplayground;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
public final class PlaygroundSmokeTest {
    @Test
    public void testRunScriptUpdatesSceneAndPartSelection() {
        AtomicReference<String> outputText = new AtomicReference<>("");
        AtomicReference<String> inspectorText = new AtomicReference<>("");
        AtomicInteger partCount = new AtomicInteger();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                EditText editor = activity.findViewById(R.id.script_editor);
                Button run = activity.findViewById(R.id.script_run);
                editor.setText("local part = Instance.new('Part')\n"
                        + "part.Position = Vector3.new(5, 0, 0)\n"
                        + "part.Parent = workspace\n"
                        + "print('device-smoke-ok')\n");
                run.performClick();
            });

            long deadline = System.currentTimeMillis() + 10000;
            while (System.currentTimeMillis() < deadline) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(activity -> {
                    TextView output = activity.findViewById(R.id.script_output);
                    CubeSurfaceView scene = activity.findViewById(R.id.scene_view);
                    outputText.set(output.getText().toString());
                    partCount.set(scene.getPartCount());
                    if (partCount.get() == 1 && outputText.get().contains("device-smoke-ok")
                            && inspectorText.get().isEmpty()) {
                        activity.onPartSelected(0);
                        inspectorText.set(((TextView) activity.findViewById(R.id.scene_inspector))
                                .getText().toString());
                    }
                });
                if (outputText.get().contains("device-smoke-ok") && partCount.get() == 1) {
                    assertEquals(1, partCount.get());
                    assertTrue(inspectorText.get().startsWith("Part 1"));
                    return;
                }
                SystemClock.sleep(100);
            }
        }
        fail("Luau script did not update the scene. Output: " + outputText.get()
                + " parts=" + partCount.get());
    }

    @Test
    public void testThreeDimensionalPreviewActuallyRendersScene() {
        AtomicInteger partCount = new AtomicInteger();
        AtomicInteger sceneX = new AtomicInteger();
        AtomicInteger sceneY = new AtomicInteger();
        AtomicInteger sceneWidth = new AtomicInteger();
        AtomicInteger sceneHeight = new AtomicInteger();
        AtomicInteger renderedFrames = new AtomicInteger();
        AtomicInteger renderedParts = new AtomicInteger();
        AtomicInteger glError = new AtomicInteger();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                EditText editor = activity.findViewById(R.id.script_editor);
                editor.setText("local part = Instance.new('Part')\n"
                        + "part.Position = Vector3.new(0, 0, 0)\n"
                        + "part.Parent = workspace\n");
                activity.findViewById(R.id.script_run).performClick();
            });

            long deadline = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < deadline) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(activity -> {
                    CubeSurfaceView scene = activity.findViewById(R.id.scene_view);
                    partCount.set(scene.getPartCount());
                    int[] location = new int[2];
                    scene.getLocationOnScreen(location);
                    sceneX.set(location[0]);
                    sceneY.set(location[1]);
                    sceneWidth.set(scene.getWidth());
                    sceneHeight.set(scene.getHeight());
                    renderedFrames.set(scene.getRenderedFrameCount());
                    renderedParts.set(scene.getRenderedPartCount());
                    glError.set(scene.getLastGlError());
                });
                if (partCount.get() == 1 && renderedFrames.get() > 0
                        && sceneWidth.get() > 0 && sceneHeight.get() > 0) {
                    break;
                }
                SystemClock.sleep(100);
            }
            assertEquals(1, partCount.get());
            assertTrue("OpenGL renderer did not draw a frame", renderedFrames.get() > 0);
            assertEquals(1, renderedParts.get());
            assertEquals("OpenGL error after drawing preview", 0, glError.get());
            assertTrue(sceneWidth.get() > 0 && sceneHeight.get() > 0);
            SystemClock.sleep(500);
            Bitmap screen = InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation().takeScreenshot();
            assertNotNull(screen);
            int visibleScenePixels = 0;
            int left = Math.max(0, sceneX.get() + sceneWidth.get() / 20);
            int top = Math.max(0, sceneY.get() + sceneHeight.get() / 20);
            int right = Math.min(screen.getWidth(), sceneX.get() + sceneWidth.get() * 19 / 20);
            int bottom = Math.min(screen.getHeight(), sceneY.get() + sceneHeight.get() * 19 / 20);
            int sampleX = Math.max(0, Math.min(screen.getWidth() - 1,
                    sceneX.get() + sceneWidth.get() / 2));
            int sampleY = Math.max(0, Math.min(screen.getHeight() - 1,
                    sceneY.get() + sceneHeight.get() / 2));
            int centerColor = screen.getPixel(sampleX, sampleY);
            int screenshotWidth = screen.getWidth();
            int screenshotHeight = screen.getHeight();
            for (int y = top; y < bottom; y += 2) {
                for (int x = left; x < right; x += 2) {
                    int pixel = screen.getPixel(x, y);
                    if (Color.red(pixel) > 40 || Color.green(pixel) > 48
                            || Color.blue(pixel) > 60) {
                        visibleScenePixels++;
                    }
                }
            }
            screen.recycle();
            assertTrue("3D preview remained blank; pixels=" + visibleScenePixels
                    + ", frame=" + renderedFrames.get() + ", parts=" + renderedParts.get()
                    + ", GL error=0x" + Integer.toHexString(glError.get())
                    + ", screen=" + screenshotWidth + "x" + screenshotHeight
                    + ", scene=(" + sceneX.get() + "," + sceneY.get() + ","
                    + sceneWidth.get() + "x" + sceneHeight.get() + "), center=#"
                    + Integer.toHexString(centerColor),
                    visibleScenePixels > 20);
        }
    }

    @Test
    public void testEditorRecoveryAndExamplesAreAvailable() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                assertNotNull(activity.findViewById(R.id.script_editor));
                assertNotNull(activity.findViewById(R.id.scene_view));
                assertNotNull(activity.findViewById(R.id.scan_code));
                assertTrue(activity.findViewById(R.id.script_editor) instanceof EditText);
                LinearLayout workspace = activity.findViewById(R.id.workspace_layout);
                int expectedOrientation = activity.getResources().getConfiguration().screenWidthDp
                        >= 600 ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
                assertEquals(expectedOrientation, workspace.getOrientation());
            });
        }
    }

    @Test
    public void testEditorIndentSuggestionsAndPartSelection() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                EditText editor = activity.findViewById(R.id.script_editor);
                editor.setText("");
                editor.getText().insert(0, "if true then");
                editor.getText().insert(editor.length(), "\n");
                assertEquals("if true then\n    \nend", editor.getText().toString());
                assertEquals("if true then\n    ".length(), editor.getSelectionStart());

                editor.setText("local meme = t");
                editor.setSelection(editor.length());
                assertEquals(View.VISIBLE,
                        activity.findViewById(R.id.editor_suggestions).getVisibility());
            });
        }
    }

    @Test
    public void testEditorPairsOvertypeAndPairDeletion() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                EditText editor = activity.findViewById(R.id.script_editor);
                for (String pair : new String[]{"()", "[]", "{}", "\"\"", "''", "``"}) {
                    editor.setText("");
                    editor.getText().insert(0, pair.substring(0, 1));
                    assertEquals(pair, editor.getText().toString());
                    assertEquals(1, editor.getSelectionStart());
                }

                editor.setText("()");
                editor.setSelection(1);
                editor.getText().insert(editor.getSelectionStart(), ")");
                assertEquals("()", editor.getText().toString());
                assertEquals(2, editor.getSelectionStart());

                editor.setText("()");
                editor.setSelection(1);
                editor.getText().delete(0, 1);
                assertEquals("", editor.getText().toString());
                assertEquals(0, editor.getSelectionStart());
            });
        }
    }

    @Test
    public void testBraceExpansionAndLuauBlockCompletionInExample() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                EditText editor = activity.findViewById(R.id.script_editor);
                editor.setText("{}");
                editor.setSelection(1);
                editor.getText().insert(1, "\n");
                assertEquals("{\n    \n}", editor.getText().toString());
                assertEquals(6, editor.getSelectionStart());

                activity.loadExample(2);
                String example = editor.getText().toString();
                int forHeaderEnd = example.indexOf(" do\n") + 3;
                editor.setSelection(forHeaderEnd);
                editor.getText().insert(forHeaderEnd, "\n");
                String editedExample = editor.getText().toString();
                assertTrue("Unexpected example after Enter: " + editedExample,
                        editedExample.contains("for i = 1, 3 do\n    \n"
                                + "    local part = Instance.new(\"Part\")"));
                assertEquals(1, editedExample.split("(?m)^end$", -1).length - 1);

                editor.setText("repeat -- loop comment");
                editor.setSelection(editor.length());
                editor.getText().insert(editor.length(), "\n");
                assertTrue(editor.getText().toString().endsWith("\n    \nuntil "));
            });
        }
    }

    @Test
    public void testUndoRedoHistory() {
        UndoHistory history = new UndoHistory("first");
        history.record("second");
        history.record("third");
        assertEquals("second", history.undo());
        assertEquals("first", history.undo());
        assertEquals("second", history.redo());
        assertEquals("third", history.redo());
        assertNull(history.redo());
    }

    @Test
    public void testUndoHistoryDropsRedoAfterNewEdit() {
        UndoHistory history = new UndoHistory("first");
        history.record("second");
        assertEquals("first", history.undo());
        history.record("replacement");
        assertEquals("first", history.undo());
        assertEquals("replacement", history.redo());
        assertNull(history.redo());
    }

    @Test
    public void testProjectFilesPersistAndSwitch() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences preferences = context.getSharedPreferences("playground",
                Context.MODE_PRIVATE);
        Map<String, ?> saved = preferences.getAll();
        preferences.edit().clear().commit();
        try {
            ProjectStore projects = new ProjectStore(context, "print('main')");
            projects.createFile("Helper");
            projects.saveActiveScript("return { value = 42 }");
            projects.activateFile("Main");
            assertEquals("print('main')", projects.getActiveScript());

            ProjectStore restored = new ProjectStore(context, "");
            assertTrue(restored.fileNames().contains("Helper"));
            restored.activateFile("Helper");
            assertEquals("return { value = 42 }", restored.getActiveScript());
        } finally {
            SharedPreferences.Editor restore = preferences.edit().clear();
            for (Map.Entry<String, ?> entry : saved.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) restore.putString(entry.getKey(), (String) value);
                else if (value instanceof Boolean) restore.putBoolean(entry.getKey(), (Boolean) value);
                else if (value instanceof Integer) restore.putInt(entry.getKey(), (Integer) value);
                else if (value instanceof Long) restore.putLong(entry.getKey(), (Long) value);
                else if (value instanceof Float) restore.putFloat(entry.getKey(), (Float) value);
                else if (value instanceof Set) {
                    @SuppressWarnings("unchecked")
                    Set<String> strings = (Set<String>) value;
                    restore.putStringSet(entry.getKey(), strings);
                }
            }
            restore.commit();
        }
    }

    @Test
    public void testBundledOfflineOcrModelInitializesAndRecognizesText() throws Exception {
        Bitmap image = Bitmap.createBitmap(1200, 360, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);
        paint.setTextSize(64);
        canvas.drawText("local value = 42", 48, 150, paint);
        try {
            OfflineCodeScanner.ScanResult result = OfflineCodeScanner.scan(
                    InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    image, null, 0f);
            assertTrue("Offline OCR returned no recognized text", !result.text.trim().isEmpty());
            assertTrue("OCR confidence should be in range",
                    result.confidence >= 0 && result.confidence <= 100);
        } finally {
            image.recycle();
        }
    }
}
