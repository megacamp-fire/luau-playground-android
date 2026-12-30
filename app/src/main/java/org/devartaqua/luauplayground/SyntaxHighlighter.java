package org.devartaqua.luauplayground;

import android.graphics.Color;
import android.text.Spannable;
import android.text.style.ForegroundColorSpan;
import android.text.style.BackgroundColorSpan;
import android.widget.EditText;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SyntaxHighlighter {
    private static final int KEYWORD = Color.rgb(198, 153, 255);
    private static final int STRING = Color.rgb(152, 219, 161);
    private static final int NUMBER = Color.rgb(247, 190, 115);
    private static final int COMMENT = Color.rgb(120, 145, 151);
    private static final Pattern KEYWORDS = Pattern.compile(
            "\\b(local|function|return|if|then|else|elseif|end|for|while|do|"
                    + "repeat|until|break|continue|and|or|not|true|false|nil|"
                    + "type|export|in)\\b");
    private static final Pattern STRINGS = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'");
    private static final Pattern NUMBERS = Pattern.compile("\\b\\d+(?:\\.\\d+)?\\b");
    private static final Pattern COMMENTS = Pattern.compile("--[^\\n]*");

    private SyntaxHighlighter() {
    }

    static void apply(EditText editor) {
        apply(editor, -1);
    }

    static void apply(EditText editor, int diagnosticLine) {
        Spannable text = editor.getText();
        int selectionStart = editor.getSelectionStart();
        int selectionEnd = editor.getSelectionEnd();
        for (ForegroundColorSpan span : text.getSpans(0, text.length(), ForegroundColorSpan.class)) {
            text.removeSpan(span);
        }
        for (DiagnosticSpan span : text.getSpans(0, text.length(), DiagnosticSpan.class)) {
            text.removeSpan(span);
        }
        applyPattern(text, KEYWORDS, KEYWORD);
        applyPattern(text, NUMBERS, NUMBER);
        applyPattern(text, STRINGS, STRING);
        applyPattern(text, COMMENTS, COMMENT);
        int length = text.length();
        if (diagnosticLine > 0) {
            int lineStart = 0;
            for (int line = 1; line < diagnosticLine && lineStart < length; line++) {
                int newline = text.toString().indexOf('\n', lineStart);
                if (newline < 0) {
                    lineStart = length;
                    break;
                }
                lineStart = newline + 1;
            }
            int lineEnd = text.toString().indexOf('\n', lineStart);
            if (lineEnd < 0) lineEnd = length;
            if (lineStart < lineEnd) {
                text.setSpan(new DiagnosticSpan(Color.rgb(85, 43, 42)),
                        lineStart, lineEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if (selectionStart >= 0 && selectionEnd >= 0) {
            editor.setSelection(Math.min(selectionStart, length), Math.min(selectionEnd, length));
        }
    }

    private static final class DiagnosticSpan extends BackgroundColorSpan {
        DiagnosticSpan(int color) {
            super(color);
        }
    }

    private static void applyPattern(Spannable text, Pattern pattern, int color) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            text.setSpan(new ForegroundColorSpan(color), matcher.start(), matcher.end(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
}
