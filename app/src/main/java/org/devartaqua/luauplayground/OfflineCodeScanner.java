package org.devartaqua.luauplayground;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Matrix;

import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class OfflineCodeScanner {
    private static final String LANGUAGE = "eng";
    private static final int OCR_ENGINE_LSTM_ONLY = 1;

    static ScanResult scan(Context context, Bitmap source, Rect crop, float rotationDegrees)
            throws IOException {
        if (source == null) {
            throw new IOException("The selected image could not be decoded.");
        }

        File tessDir = new File(context.getFilesDir(), "tessdata");
        if (!tessDir.exists() && !tessDir.mkdirs()) {
            throw new IOException("Could not create the offline OCR directory.");
        }
        File trainedData = new File(tessDir, LANGUAGE + ".traineddata");
        if (!trainedData.exists() || trainedData.length() < 1024 * 1024) {
            if (trainedData.exists()) {
                trainedData.delete();
            }
            copyAsset(context, "tessdata/" + trainedData.getName(), trainedData);
        }

        Bitmap cropped = crop == null ? source : Bitmap.createBitmap(source,
                crop.left, crop.top, crop.width(), crop.height());
        Bitmap rotated = cropped;
        if (Math.abs(rotationDegrees) > 0.1f) {
            Matrix matrix = new Matrix();
            matrix.postRotate(rotationDegrees);
            rotated = Bitmap.createBitmap(cropped, 0, 0, cropped.getWidth(),
                    cropped.getHeight(), matrix, true);
        }
        Bitmap prepared = prepareForCodeRecognition(rotated);
        TessBaseAPI api = new TessBaseAPI();
        try {
            if (!api.init(context.getFilesDir().getAbsolutePath(), LANGUAGE,
                    OCR_ENGINE_LSTM_ONLY)) {
                throw new IOException("The bundled offline OCR model could not be initialized.");
            }
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT);
            api.setVariable(TessBaseAPI.VAR_CHAR_BLACKLIST, "©®");
            api.setImage(prepared);
            String result = api.getUTF8Text();
            if (result == null || result.trim().isEmpty()) {
                throw new IOException("No handwritten code was detected.");
            }
            return new ScanResult(normalizeCode(result), api.meanConfidence());
        } finally {
            api.end();
            if (prepared != rotated) {
                prepared.recycle();
            }
            if (rotated != cropped) rotated.recycle();
            if (cropped != source) cropped.recycle();
        }
    }

    private static Bitmap prepareForCodeRecognition(Bitmap source) {
        int maxDimension = 2400;
        float scale = Math.min(1f, maxDimension /
                (float) Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, Math.round(source.getWidth() * scale));
        int height = Math.max(1, Math.round(source.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(source, width, height, true);

        Bitmap gray = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(gray);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(0f);
        paint.setColorFilter(new ColorMatrixColorFilter(matrix));
        canvas.drawBitmap(scaled, 0, 0, paint);

        if (scaled != source) {
            scaled.recycle();
        }
        return gray;
    }

    private static String normalizeCode(String source) {
        String normalized = source.replace('\u00a0', ' ')
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .trim();
        String[] lines = normalized.split("\n");
        StringBuilder result = new StringBuilder(normalized.length());
        for (String line : lines) {
            String cleaned = line.replaceAll("[ \\t]+$", "");
            if (result.length() > 0) {
                result.append('\n');
            }
            result.append(cleaned);
        }
        return result.toString();
    }

    private static void copyAsset(Context context, String assetName, File destination)
            throws IOException {
        File temporary = new File(destination.getParentFile(),
                destination.getName() + ".tmp");
        if (temporary.exists() && !temporary.delete()) {
            throw new IOException("Could not replace the incomplete OCR model.");
        }
        try {
            try (InputStream input = context.getAssets().open(assetName);
                 FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                }
                output.flush();
                output.getFD().sync();
            }
            if (!temporary.renameTo(destination)) {
                throw new IOException("Could not install the offline OCR model.");
            }
        } catch (IOException error) {
            if (temporary.exists()) {
                temporary.delete();
            }
            if (destination.exists()) {
                destination.delete();
            }
            throw error;
        }

        static final class ScanResult {
            final String text;
            final int confidence;

            ScanResult(String text, int confidence) {
                this.text = text;
                this.confidence = confidence;
            }
        }
    }
}
