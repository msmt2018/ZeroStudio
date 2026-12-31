package com.qiplat.sweetline.demo;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.Spannable;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.card.MaterialCardView;
import com.qiplat.sweetline.BracketMatchState;
import com.qiplat.sweetline.BracketResult;
import com.qiplat.sweetline.BracketToken;
import com.qiplat.sweetline.Document;
import com.qiplat.sweetline.DocumentAnalyzer;
import com.qiplat.sweetline.Engine;
import com.qiplat.sweetline.LineBrackets;
import com.qiplat.sweetline.Position;
import com.qiplat.sweetline.Range;
import com.qiplat.sweetline.SpannableStyleFactory;
import com.qiplat.sweetline.Style;
import com.qiplat.sweetline.SyntaxCompileError;
import com.qiplat.sweetline.util.AssetUtils;
import com.qiplat.sweetline.util.NativeBufferPack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class MainActivity extends AppCompatActivity implements SpannableStyleFactory {
    private static final String TAG = "SampleHighlight";
    private static final String SYNTAX_ASSET_DIR = "syntaxes";
    private static final String EXAMPLE_ASSET_DIR = "examples";
    private static final String SYNTAX_SAMPLE_NAME = "json-sweetline.json";
    private static final Engine inlineStyleEngine = new Engine();
    private static final Engine commonEngine = new Engine();
    private static final List<String> INLINE_STYLE_SAMPLE_FILES = Arrays.asList(
            "example.java",
            "example.t"
    );
    private static final List<String> INLINE_STYLE_SYNTAX_FILES = Arrays.asList(
            "java-inlineStyle.json",
            "tiecode-inlineStyle.json"
    );
    private static final int[] BRACKET_PALETTE = {
            0xFF7DD3FC,
            0xFFF9A8D4,
            0xFFFDE047,
            0xFF86EFAC,
            0xFFC4B5FD,
            0xFFFDBA74
    };

    private static boolean commonEngineConfigured = false;
    private static boolean inlineStyleEngineConfigured = false;
    private static boolean commonSyntaxesCompiled = false;
    private static boolean inlineSyntaxesCompiled = false;

    private View rootView;
    private MaterialCardView topBarCard;
    private MaterialCardView editorCard;
    private View compileStatusContainer;
    private View fileSelectorContainer;
    private Spinner fileSpinner;
    private MyEditText spanText;
    private ProgressBar compileProgress;
    private TextView compileStatus;
    private TextView themeLabel;
    private CharSequence previousText;
    private Document currentDocument;
    private DocumentAnalyzer analyzer;
    private boolean shouldAnalyzeChange = false;
    private List<DemoSample> demoSamples = new ArrayList<>();

    private List<HighlightTheme> themes;
    private int currentThemeIndex = 0;
    private HighlightTheme currentTheme;

    private static final class DemoSample {
        final String displayName;
        final String assetFileName;
        final boolean inlineStyle;

        DemoSample(String displayName, String assetFileName, boolean inlineStyle) {
            this.displayName = displayName;
            this.assetFileName = assetFileName;
            this.inlineStyle = inlineStyle;
        }

        @NonNull
        @Override
        public String toString() {
            return displayName;
        }
    }

    @FunctionalInterface
    private interface CompileProgressListener {
        void onCompiling(String syntaxFileName, int compiledCount, int totalCount);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        rootView = findViewById(R.id.main);
        topBarCard = findViewById(R.id.top_bar_card);
        editorCard = findViewById(R.id.editor_card);
        compileStatusContainer = findViewById(R.id.compile_status_container);
        fileSelectorContainer = findViewById(R.id.file_selector_container);
        fileSpinner = findViewById(R.id.file_spinner);
        spanText = findViewById(R.id.span_text);
        compileProgress = findViewById(R.id.compile_progress);
        compileStatus = findViewById(R.id.compile_status);
        themeLabel = findViewById(R.id.theme_label);

        themes = HighlightTheme.builtinThemes();
        currentTheme = themes.get(currentThemeIndex);
        applyThemeColors();
        setCompileUiState(true, "Preparing syntax rules...");
        fileSpinner.setEnabled(false);
        spanText.setEnabled(false);

        fileSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                DemoSample sample = demoSamples.get(position);
                shouldAnalyzeChange = false;
                highlightSample(sample);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        spanText.setOnSelectionChangeListener((startIndex, endIndex) ->
                Log.i(TAG, String.format("start: %d, end: %d", startIndex, endIndex)));
        spanText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                previousText = s.toString();
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!shouldAnalyzeChange) {
                    shouldAnalyzeChange = true;
                    return;
                }
                analyzeChanges(previousText, s.toString(), start, before, count);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        startPreCompileDemoSyntaxes();
    }

    @Override
    protected void onDestroy() {
        releaseCurrentSample();
        super.onDestroy();
    }

    private void releaseCurrentSample() {
        if (analyzer != null) {
            analyzer.close();
            analyzer = null;
        }
        if (currentDocument != null) {
            currentDocument.close();
            currentDocument = null;
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_theme) {
            showThemeDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showThemeDialog() {
        String[] names = new String[themes.size()];
        for (int i = 0; i < themes.size(); i++) {
            names[i] = themes.get(i).name;
        }

        new AlertDialog.Builder(this)
                .setTitle("Select Highlight Theme")
                .setSingleChoiceItems(names, currentThemeIndex, (dialog, which) -> {
                    currentThemeIndex = which;
                    currentTheme = themes.get(which);
                    applyThemeColors();
                    reHighlightCurrentFile();
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyThemeColors() {
        int backgroundColor = currentTheme.backgroundColor;
        int textColor = currentTheme.textColor;
        boolean darkBackground = ColorUtils.calculateLuminance(backgroundColor) < 0.3;
        int toolbarSurfaceColor = blendColor(backgroundColor, darkBackground ? Color.WHITE : Color.BLACK,
                darkBackground ? 0.08f : 0.04f);
        int editorSurfaceColor = blendColor(backgroundColor, darkBackground ? Color.BLACK : Color.WHITE,
                darkBackground ? 0.08f : 0.02f);
        int strokeColor = ColorUtils.setAlphaComponent(
                blendColor(textColor, backgroundColor, 0.45f), darkBackground ? 110 : 60);
        int mutedTextColor = blendColor(textColor, backgroundColor, 0.35f);
        int keywordColor = currentTheme.colorMap.get(HighlightTheme.STYLE_KEYWORD, textColor);
        int punctuationColor = currentTheme.colorMap.get(HighlightTheme.STYLE_PUNCTUATION, keywordColor);
        int chipColor = blendColor(backgroundColor, keywordColor, darkBackground ? 0.28f : 0.18f);
        int statusColor = blendColor(toolbarSurfaceColor, punctuationColor, darkBackground ? 0.22f : 0.12f);
        int selectorColor = blendColor(toolbarSurfaceColor, darkBackground ? Color.WHITE : Color.BLACK,
                darkBackground ? 0.08f : 0.03f);

        rootView.setBackgroundColor(blendColor(backgroundColor,
                darkBackground ? Color.BLACK : Color.WHITE, darkBackground ? 0.08f : 0.02f));
        spanText.setTextColor(currentTheme.textColor);
        spanText.setHintTextColor(mutedTextColor);

        applyCardStyle(topBarCard, toolbarSurfaceColor, strokeColor);
        applyCardStyle(editorCard, editorSurfaceColor, strokeColor);
        compileStatusContainer.setBackground(createRoundedBackground(statusColor, strokeColor, 12));
        fileSelectorContainer.setBackground(createRoundedBackground(selectorColor, strokeColor, 10));
        themeLabel.setBackground(createRoundedBackground(chipColor, strokeColor, 12));
        compileProgress.setIndeterminateTintList(ColorStateList.valueOf(keywordColor));

        if (getSupportActionBar() != null) {
            getSupportActionBar().setSubtitle(currentTheme.name);
        }

        themeLabel.setText(currentTheme.name);
        themeLabel.setTextColor(textColor);
        compileStatus.setTextColor(textColor);

        int statusBarColor = darkenColor(backgroundColor, 0.7f);
        getWindow().setStatusBarColor(statusBarColor);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setBackgroundDrawable(new ColorDrawable(statusBarColor));
        }
    }

    private void applyCardStyle(MaterialCardView cardView, int backgroundColor, int strokeColor) {
        cardView.setCardBackgroundColor(backgroundColor);
        cardView.setStrokeColor(strokeColor);
        cardView.setStrokeWidth(dpToPx(1));
    }

    private GradientDrawable createRoundedBackground(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadius(dpToPx(radiusDp));
        if (strokeColor != Color.TRANSPARENT) {
            drawable.setStroke(dpToPx(1), strokeColor);
        }
        return drawable;
    }

    private int blendColor(int fromColor, int toColor, float ratio) {
        return ColorUtils.blendARGB(fromColor, toColor, ratio);
    }

    private int dpToPx(int dp) {
        return Math.round(getResources().getDisplayMetrics().density * dp);
    }

    private void setCompileUiState(boolean compiling, CharSequence statusText) {
        compileProgress.setVisibility(compiling ? View.VISIBLE : View.GONE);
        compileStatus.setText(statusText);
        fileSpinner.setEnabled(!compiling);
        spanText.setEnabled(!compiling);
    }

    private void postCompileStatus(boolean compiling, CharSequence statusText) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            setCompileUiState(compiling, statusText);
        });
    }

    private void startPreCompileDemoSyntaxes() {
        new Thread(() -> {
            try {
                long startedAt = System.nanoTime();
                List<String> commonSyntaxFiles = listCommonSyntaxFiles();
                int totalSyntaxFileCount = commonSyntaxFiles.size() + INLINE_STYLE_SYNTAX_FILES.size();
                int compiledCount = ensureCommonSyntaxesCompiled(commonSyntaxFiles, 0,
                        totalSyntaxFileCount, this::onCompileProgress);
                compiledCount = ensureInlineSyntaxesCompiled(compiledCount,
                        totalSyntaxFileCount, this::onCompileProgress);
                final int finalCompiledCount = compiledCount;
                final long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    demoSamples = listDemoSamples();
                    ArrayAdapter<DemoSample> adapter = new ArrayAdapter<>(this,
                            android.R.layout.simple_spinner_item, demoSamples);
                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                    fileSpinner.setAdapter(adapter);
                    setCompileUiState(false,
                            "Compiled " + finalCompiledCount + " syntax rule files in "
                                    + elapsedMillis + " ms");
                });
            } catch (IOException | SyntaxCompileError e) {
                Log.e(TAG, "Failed to pre-compile demo syntaxes", e);
                postCompileStatus(false, "Failed to compile syntax rules: " + e.getMessage());
            }
        }, "sweetline-demo-compile").start();
    }

    private void onCompileProgress(String syntaxFileName, int compiledCount, int totalCount) {
        postCompileStatus(true,
                "Compiling " + (compiledCount + 1) + "/" + totalCount + ": " + syntaxFileName);
    }

    private void reHighlightCurrentFile() {
        int pos = fileSpinner.getSelectedItemPosition();
        if (pos >= 0 && pos < demoSamples.size()) {
            shouldAnalyzeChange = false;
            highlightSample(demoSamples.get(pos));
        }
    }

    private static int darkenColor(int color, float factor) {
        int a = Color.alpha(color);
        int r = Math.round(Color.red(color) * factor);
        int g = Math.round(Color.green(color) * factor);
        int b = Math.round(Color.blue(color) * factor);
        return Color.argb(a, Math.min(r, 255), Math.min(g, 255), Math.min(b, 255));
    }

    private static void configureCommonEngine() {
        if (commonEngineConfigured) {
            return;
        }
        commonEngine.registerStyle("keyword", 1);
        commonEngine.registerStyle("string", 2);
        commonEngine.registerStyle("number", 3);
        commonEngine.registerStyle("comment", 4);
        commonEngine.registerStyle("class", 5);
        commonEngine.registerStyle("method", 6);
        commonEngine.registerStyle("variable", 7);
        commonEngine.registerStyle("punctuation", 8);
        commonEngine.registerStyle("annotation", 9);
        commonEngine.registerStyle("preprocessor", 10);
        commonEngine.registerStyle("macro", 11);
        commonEngine.registerStyle("lifetime", 12);
        commonEngine.registerStyle("selector", 13);
        commonEngine.registerStyle("builtin", 14);
        commonEngine.registerStyle("url", 15);
        commonEngine.registerStyle("property", 16);
        commonEngine.defineMacro("ANDROID");
        commonEngineConfigured = true;
    }

    private static void configureInlineStyleEngine() {
        if (inlineStyleEngineConfigured) {
            return;
        }
        inlineStyleEngine.defineMacro("ANDROID");
        inlineStyleEngineConfigured = true;
    }

    private int ensureCommonSyntaxesCompiled(List<String> syntaxFiles, int compiledCount,
                                             int totalCount, CompileProgressListener progressListener)
            throws IOException {
        configureCommonEngine();
        if (commonSyntaxesCompiled) {
            return compiledCount + syntaxFiles.size();
        }
        long start = System.nanoTime();
        int finalCompiledCount = compileSyntaxFiles(commonEngine, syntaxFiles, false, compiledCount,
                totalCount, progressListener);
        long end = System.nanoTime();
        commonSyntaxesCompiled = true;
        Log.i(TAG, String.format("preCompileCommonSyntaxes: %dus, count=%d",
                (end - start) / 1000, syntaxFiles.size()));
        return finalCompiledCount;
    }

    private int ensureInlineSyntaxesCompiled(int compiledCount, int totalCount,
                                             CompileProgressListener progressListener)
            throws IOException {
        configureInlineStyleEngine();
        if (inlineSyntaxesCompiled) {
            return compiledCount + INLINE_STYLE_SYNTAX_FILES.size();
        }
        List<String> syntaxFiles = new ArrayList<>(INLINE_STYLE_SYNTAX_FILES);
        long start = System.nanoTime();
        int finalCompiledCount = compileSyntaxFiles(inlineStyleEngine, syntaxFiles, true, compiledCount,
                totalCount, progressListener);
        long end = System.nanoTime();
        inlineSyntaxesCompiled = true;
        Log.i(TAG, String.format("preCompileInlineSyntaxes: %dus, count=%d",
                (end - start) / 1000, syntaxFiles.size()));
        return finalCompiledCount;
    }

    private List<String> listCommonSyntaxFiles() throws IOException {
        List<String> files = new ArrayList<>();
        String[] allAssets = getAssets().list(SYNTAX_ASSET_DIR);
        if (allAssets == null) {
            return files;
        }
        for (String name : allAssets) {
            if (!name.endsWith(".json") || name.endsWith("-inlineStyle.json")) {
                continue;
            }
            files.add(name);
        }
        return files;
    }

    private int compileSyntaxFiles(Engine engine, List<String> syntaxFiles, boolean inlineStyle,
                                   int compiledCount, int totalCount, CompileProgressListener progressListener)
            throws IOException {
        List<String> pending = new ArrayList<>(syntaxFiles);
        Collections.sort(pending);
        while (!pending.isEmpty()) {
            boolean madeProgress = false;
            List<String> nextPending = new ArrayList<>();
            for (String syntaxFile : pending) {
                progressListener.onCompiling(syntaxFile, compiledCount, totalCount);
                String json = AssetUtils.readAsset(this, SYNTAX_ASSET_DIR + "/" + syntaxFile);
                try {
                    engine.compileJson(json, inlineStyle);
                    madeProgress = true;
                    compiledCount++;
                } catch (SyntaxCompileError e) {
                    if (e.getErrorCode() == SyntaxCompileError.ERR_IMPORT_SYNTAX_NOT_FOUND) {
                        nextPending.add(syntaxFile);
                        continue;
                    }
                    Log.e(TAG, "Failed to compile syntax " + syntaxFile
                            + ", errorCode=" + e.getErrorCode()
                            + ", message=" + e.getMessage(), e);
                    throw e;
                }
            }
            if (!madeProgress && !nextPending.isEmpty()) {
                throw new SyntaxCompileError(
                        SyntaxCompileError.ERR_IMPORT_SYNTAX_NOT_FOUND,
                        "Unresolved syntax dependencies: " + TextUtils.join(", ", nextPending)
                );
            }
            pending = nextPending;
        }
        return compiledCount;
    }

    private List<DemoSample> listDemoSamples() {
        List<DemoSample> samples = new ArrayList<>();
        try {
            String[] exampleAssets = getAssets().list(EXAMPLE_ASSET_DIR);
            if (exampleAssets != null) {
                for (String name : exampleAssets) {
                    samples.add(new DemoSample(name, EXAMPLE_ASSET_DIR + "/" + name, false));
                    if (INLINE_STYLE_SAMPLE_FILES.contains(name)) {
                        samples.add(new DemoSample(name + " [inline]", EXAMPLE_ASSET_DIR + "/" + name, true));
                    }
                }
            }

            String[] syntaxAssets = getAssets().list(SYNTAX_ASSET_DIR);
            if (syntaxAssets != null) {
                for (String name : syntaxAssets) {
                    if (!SYNTAX_SAMPLE_NAME.equals(name)) {
                        continue;
                    }
                    samples.add(new DemoSample(name, SYNTAX_ASSET_DIR + "/" + name, false));
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to list demo samples", e);
        }
        return samples;
    }

    private void highlightSample(DemoSample sample) {
        releaseCurrentSample();
        try {
            Engine engine = sample.inlineStyle ? inlineStyleEngine : commonEngine;

            String testCode = AssetUtils.readAsset(this, sample.assetFileName);
            currentDocument = new Document(sample.assetFileName, testCode);

            long start = System.nanoTime();
            analyzer = engine.createDocumentAnalyzer(currentDocument);
            long end = System.nanoTime();
            Log.i(TAG, String.format("createDocumentAnalyzer: %dus", (end - start) / 1000));

            start = System.nanoTime();
            Spannable highlightedText = analyzer != null ? analyzer.analyzeAsSpannable(this) : null;
            end = System.nanoTime();
            Log.i(TAG, String.format("analyze: %dus", (end - start) / 1000));

            if (highlightedText == null) {
                Log.w(TAG, "No syntax rule resolved for sample: " + sample.assetFileName);
                spanText.setText(testCode);
                return;
            }
            applyRainbowBrackets(highlightedText);
            spanText.setText(highlightedText);
        } catch (Exception e) {
            Log.e(TAG, "Failed to highlight sample: " + sample.assetFileName, e);
            spanText.setText("");
        }
    }

    private void analyzeChanges(CharSequence oldText, CharSequence newText,
                                int start, int before, int count) {
        if (analyzer == null) {
            return;
        }
        long startTime = System.nanoTime();
        Position startPos = NativeBufferPack.offsetToPosition(oldText, start);
        Position endPos = NativeBufferPack.offsetToPosition(oldText, start + before);
        Range editRange = new Range(startPos, endPos);
        String replacement = count > 0 ? newText.subSequence(start, start + count).toString() : "";

        if (before > 0 && count == 0) {
            String deleted = oldText.subSequence(start, start + before).toString();
            Log.d(TAG, "delete: range=" + editRange + ", content='" + deleted + "'");
        } else if (before == 0 && count > 0) {
            Log.d(TAG, "insert: range=" + editRange + ", content='" + replacement + "'");
        } else if (before > 0 && count > 0) {
            String deleted = oldText.subSequence(start, start + before).toString();
            Log.d(TAG, "replace: range=" + editRange + ", deleted='" + deleted + "', inserted='" + replacement + "'");
        }

        Spannable newHighlightedText = analyzer.patchAndAnalyzeAsSpannable(editRange, replacement, this);
        long endTime = System.nanoTime();
        Log.i(TAG, String.format("patchAndAnalyze: %dus", (endTime - startTime) / 1000));
        shouldAnalyzeChange = false;
        if (newHighlightedText == null) {
            return;
        }
        applyRainbowBrackets(newHighlightedText);
        int selectionStart = Math.max(0, Math.min(spanText.getSelectionStart(), newHighlightedText.length()));
        spanText.setText(newHighlightedText);
        spanText.setSelection(selectionStart);
    }

    private void applyRainbowBrackets(@NonNull Spannable text) {
        if (analyzer == null) {
            return;
        }
        BracketResult result = analyzer.analyzeBracketPairs();
        if (result == null || result.lines == null || result.lines.isEmpty()) {
            return;
        }
        int[] lineOffsets = NativeBufferPack.computeLineOffsets(text);
        int textLength = text.length();
        for (int i = 0; i < result.lines.size(); i++) {
            int docLine = result.startLine + i;
            if (docLine < 0 || docLine >= lineOffsets.length) {
                continue;
            }
            LineBrackets line = result.lines.get(i);
            if (line == null || line.tokens == null) {
                continue;
            }
            int lineStart = lineOffsets[docLine];
            for (BracketToken token : line.tokens) {
                if (token == null || token.range == null
                        || token.range.start == null || token.range.end == null) {
                    continue;
                }
                int start = Math.max(0, Math.min(lineStart + token.range.start.column, textLength));
                int end = Math.max(start, Math.min(lineStart + token.range.end.column, textLength));
                if (end <= start) {
                    continue;
                }
                text.setSpan(new ForegroundColorSpan(bracketColor(token)),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    private int bracketColor(@NonNull BracketToken token) {
        if (token.state == BracketMatchState.UNMATCHED) {
            return 0xFFFF6B6B;
        }
        int color = BRACKET_PALETTE[Math.floorMod(token.depth, BRACKET_PALETTE.length)];
        if (token.state == BracketMatchState.UNKNOWN) {
            return ColorUtils.setAlphaComponent(color, 174);
        }
        return color;
    }

    @Override
    public CharacterStyle createCharacterStyle(int styleId) {
        int color = currentTheme.colorMap.get(styleId, 0);
        return color != 0 ? new ForegroundColorSpan(color) : null;
    }

    @Override
    public CharacterStyle createCharacterStyle(Style style) {
        if (style == null || style.foreground == 0) {
            return null;
        }
        return new ForegroundColorSpan(style.foreground);
    }
}
