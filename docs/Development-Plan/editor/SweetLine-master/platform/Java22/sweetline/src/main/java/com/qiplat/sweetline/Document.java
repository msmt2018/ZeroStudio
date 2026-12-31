package com.qiplat.sweetline;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Built-in chunked document supporting range patching and incremental analysis via {@link DocumentAnalyzer}.
 * <p>
 * Implements {@link AutoCloseable} for deterministic native resource release.
 */
public final class Document implements AutoCloseable {

    private static final int INITIAL_TEXT_BUFFER_BYTES = 4096;
    private static final int INITIAL_LINE_BUFFER_BYTES = 256;

    private final MemorySegment nativeHandle;
    private boolean closed = false;

    /**
     * Creates a built-in document with an optional URI/file name and initial text content.
     *
     * @param uri     optional URI or file name used for syntax routing (may be {@code null})
     * @param content initial document content (may be {@code null} or empty)
     */
    public Document(String uri, String content) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment uriSeg = uri != null ? arena.allocateFrom(uri) : MemorySegment.NULL;
            byte[] utf8 = content != null ? content.getBytes(StandardCharsets.UTF_8) : new byte[0];
            MemorySegment textSeg = SweetLineNative.allocateUtf8Slice(arena, utf8);
            MemorySegment created = (MemorySegment) SweetLineNative.sl_document_create
                    .invoke(uriSeg, textSeg, (long) utf8.length);
            if (created.equals(MemorySegment.NULL)) {
                throw new IllegalStateException("Failed to allocate native SweetLine document");
            }
            this.nativeHandle = created;
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to create document", e);
        }
    }

    /**
     * Returns the URI or file name of this document.
     */
    public synchronized String uri() {
        ensureOpen();
        try {
            MemorySegment uriPtr = (MemorySegment) SweetLineNative.sl_document_get_uri.invoke(nativeHandle);
            if (uriPtr.equals(MemorySegment.NULL)) {
                return "";
            }
            return uriPtr.reinterpret(Long.MAX_VALUE).getString(0, StandardCharsets.UTF_8);
        } catch (Throwable e) {
            throw new RuntimeException("Failed to read document URI", e);
        }
    }

    /**
     * Returns the current total number of lines in this document.
     */
    public synchronized int lineCount() {
        ensureOpen();
        try {
            return (int) SweetLineNative.sl_document_line_count.invoke(nativeHandle);
        } catch (Throwable e) {
            throw new RuntimeException("Failed to read document line count", e);
        }
    }

    /**
     * Replaces the entire text content of this document.
     *
     * @param content replacement text (may be {@code null} or empty)
     */
    public synchronized void setText(String content) {
        ensureOpen();
        try (Arena arena = Arena.ofConfined()) {
            byte[] utf8 = content != null ? content.getBytes(StandardCharsets.UTF_8) : new byte[0];
            MemorySegment textSeg = SweetLineNative.allocateUtf8Slice(arena, utf8);
            int err = (int) SweetLineNative.sl_document_set_text
                    .invoke(nativeHandle, textSeg, (long) utf8.length);
            SweetLineNative.checkStatus(err, "Document.setText");
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to set document text", e);
        }
    }

    /**
     * Returns the full text content of this document.
     */
    public synchronized String getText() {
        ensureOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outLenSeg = arena.allocate(SweetLineNative.SIZE_T);
            MemorySegment buf = arena.allocate(INITIAL_TEXT_BUFFER_BYTES);
            int err = (int) SweetLineNative.sl_document_get_text
                    .invoke(nativeHandle, buf, (long) INITIAL_TEXT_BUFFER_BYTES, outLenSeg);
            long needed = outLenSeg.get(SweetLineNative.SIZE_T, 0);
            if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                buf = arena.allocate(needed);
                err = (int) SweetLineNative.sl_document_get_text
                        .invoke(nativeHandle, buf, needed, outLenSeg);
                needed = outLenSeg.get(SweetLineNative.SIZE_T, 0);
            }
            SweetLineNative.checkStatus(err, "Document.getText");
            return SweetLineNative.readUtf8(buf, Math.toIntExact(needed));
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to get document text", e);
        }
    }

    /**
     * Returns the text of a single zero-based line excluding line endings.
     *
     * @param line zero-based line index
     * @return line text without trailing line endings
     * @throws IndexOutOfBoundsException if {@code line} is negative or {@code >= lineCount()}
     */
    public synchronized String lineText(int line) {
        ensureOpen();
        if (line < 0) {
            throw new IndexOutOfBoundsException("Line index out of range: " + line);
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outLenSeg = arena.allocate(SweetLineNative.SIZE_T);
            MemorySegment buf = arena.allocate(INITIAL_LINE_BUFFER_BYTES);
            int err = (int) SweetLineNative.sl_document_get_line
                    .invoke(nativeHandle, line, buf, (long) INITIAL_LINE_BUFFER_BYTES, outLenSeg);
            if (err == SweetLineNative.SL_ERR_INVALID_ARG) {
                throw new IndexOutOfBoundsException("Line index out of range: " + line);
            }
            long needed = outLenSeg.get(SweetLineNative.SIZE_T, 0);
            if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                buf = arena.allocate(needed);
                err = (int) SweetLineNative.sl_document_get_line
                        .invoke(nativeHandle, line, buf, needed, outLenSeg);
                needed = outLenSeg.get(SweetLineNative.SIZE_T, 0);
            }
            SweetLineNative.checkStatus(err, "Document.lineText");
            return SweetLineNative.readUtf8(buf, Math.toIntExact(needed));
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to read document line " + line, e);
        }
    }

    /**
     * Patches a half-open range using UTF-16 code unit columns (matching Java {@link String})
     * and returns the resulting {@link LineEdit}.
     *
     * @param range   half-open range to replace
     * @param newText replacement text (may be {@code null} or empty)
     * @return line-topology edit descriptor suitable for {@link Analyzer#applyEdit}
     */
    public LineEdit patch(Range range, String newText) {
        return patch(range, newText, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Patches a half-open range in the specified {@link ColumnUnit} and returns the resulting {@link LineEdit}.
     *
     * @param range      half-open range to replace
     * @param newText    replacement text (may be {@code null} or empty)
     * @param columnUnit column encoding of {@code range}
     * @return line-topology edit descriptor suitable for {@link Analyzer#applyEdit}
     */
    public synchronized LineEdit patch(Range range, String newText, ColumnUnit columnUnit) {
        ensureOpen();
        Objects.requireNonNull(range, "range must not be null");
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment rangeSeg = SweetLineNative.allocateRange(arena, range);
            byte[] utf8 = newText != null ? newText.getBytes(StandardCharsets.UTF_8) : new byte[0];
            MemorySegment textSeg = SweetLineNative.allocateUtf8Slice(arena, utf8);
            MemorySegment outEditSeg = arena.allocate(SweetLineNative.SL_LINE_EDIT);
            int err = (int) SweetLineNative.sl_document_patch
                    .invoke(nativeHandle, rangeSeg, textSeg, (long) utf8.length, columnUnit.value(), outEditSeg);
            SweetLineNative.checkStatus(err, "Document.patch");
            return BufferParser.readLineEdit(outEditSeg);
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to patch document", e);
        }
    }

    /**
     * Returns {@code true} if this document has been closed.
     */
    public synchronized boolean isClosed() {
        return closed;
    }

    synchronized MemorySegment handle() {
        ensureOpen();
        return nativeHandle;
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            try {
                SweetLineNative.sl_document_destroy.invoke(nativeHandle);
            } catch (Throwable e) {
                throw new RuntimeException("Failed to destroy document", e);
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Document is already closed");
        }
    }
}
