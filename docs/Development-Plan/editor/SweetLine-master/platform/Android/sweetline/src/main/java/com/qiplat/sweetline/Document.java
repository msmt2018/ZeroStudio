package com.qiplat.sweetline;

import com.qiplat.sweetline.util.NativeBufferPack;

/**
 * Built-in chunked document storing lines in native blocks with O(1) local patches and preserved
 * line endings (LF, CRLF, CR). Also implements {@link LineSource}.
 */
public class Document implements AutoCloseable, LineSource {
    protected volatile long nativeHandle;

    Document(long nativeHandle) {
        this.nativeHandle = nativeHandle;
    }

    /**
     * Construct a document with a URI or file name and initial content.
     *
     * @param uri Document URI or file name used for syntax routing.
     * @param content Initial document text.
     */
    public Document(String uri, String content) {
        NativeLibrary.ensureLoaded();
        this.nativeHandle = nativeCreate(uri != null ? uri : "", content != null ? content : "");
    }

    /**
     * Construct an empty document with a URI or file name.
     *
     * @param uri Document URI or file name used for syntax routing.
     */
    public Document(String uri) {
        this(uri, "");
    }

    /**
     * @return Document URI or file name.
     */
    public String uri() {
        long handle = nativeHandle;
        return handle != 0L ? nativeGetUri(handle) : "";
    }

    /**
     * @return Total number of lines currently in the document.
     */
    @Override
    public int lineCount() {
        long handle = nativeHandle;
        return handle != 0L ? nativeLineCount(handle) : 0;
    }

    /**
     * Replace the entire document text.
     *
     * @param text New document content.
     */
    public void setText(String text) {
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeSetText(handle, text != null ? text : "");
        }
    }

    /**
     * Reconstruct the complete document text including all preserved line endings.
     *
     * @return Full document text.
     */
    public String getText() {
        long handle = nativeHandle;
        return handle != 0L ? nativeGetText(handle) : "";
    }

    /**
     * Read the text of a single line, excluding trailing line endings.
     *
     * @param line Zero-based line index.
     * @return Line text, or an empty string if {@code line} is out of range.
     */
    public String lineText(int line) {
        long handle = nativeHandle;
        if (handle == 0L || line < 0) {
            return "";
        }
        return nativeLineText(handle, line);
    }

    /**
     * Implements {@link LineSource#readLine(int)}.
     *
     * @param line Zero-based line index.
     * @return Line text without line endings, or {@code null} if {@code line} is out of range.
     */
    @Override
    public String readLine(int line) {
        long handle = nativeHandle;
        if (handle == 0L || line < 0 || line >= nativeLineCount(handle)) {
            return null;
        }
        return nativeLineText(handle, line);
    }

    /**
     * Replace the text in {@code [range.start, range.end)} using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @return {@link LineEdit} describing the affected line topology for {@link Analyzer#applyEdit}.
     */
    public LineEdit patch(Range range, String newText) {
        return patch(range, newText, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Replace the text in {@code [range.start, range.end)} using the specified {@link ColumnUnit}.
     *
     * @param range Half-open text range to replace.
     * @param newText Replacement text.
     * @param columnUnit Column coordinate encoding of {@code range}.
     * @return {@link LineEdit} describing the affected line topology for {@link Analyzer#applyEdit}.
     */
    public LineEdit patch(Range range, String newText, ColumnUnit columnUnit) {
        long handle = nativeHandle;
        if (handle == 0L || range == null) {
            return new LineEdit(0, 0, 0);
        }
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        int[] raw = nativePatch(handle, range.start.line, range.start.column,
                range.end.line, range.end.column, newText != null ? newText : "", unit.value);
        return NativeBufferPack.readLineEdit(raw);
    }

    long getNativeHandle() {
        return nativeHandle;
    }

    /**
     * Release the native document handle. Safe to call more than once.
     */
    @Override
    public synchronized void close() {
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeHandle = 0L;
            nativeDestroy(handle);
        }
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            close();
        } finally {
            super.finalize();
        }
    }

    private static native long nativeCreate(String uri, String content);

    private static native void nativeDestroy(long handle);

    private static native String nativeGetUri(long handle);

    private static native int nativeLineCount(long handle);

    private static native void nativeSetText(long handle, String text);

    private static native String nativeGetText(long handle);

    private static native String nativeLineText(long handle, int line);

    private static native int[] nativePatch(long handle, int startLine, int startCol,
                                            int endLine, int endCol, String newText, int columnUnit);
}
