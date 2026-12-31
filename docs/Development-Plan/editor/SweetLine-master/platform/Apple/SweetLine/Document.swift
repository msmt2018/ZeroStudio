#if os(iOS)
import SweetLineCoreIOS
#elseif os(macOS)
import SweetLineCoreMacOS
#endif

/// Built-in chunked in-memory document with O(1) local patches and preserved line endings.
public final class Document {
    private var handle: sl_document_t?

    /// Creates a new document with an optional routing URI/file name and initial text content.
    public init(uri: String = "", text: String = "") throws {
        let created = uri.withCString { uriPtr in
            NativeBufferParser.withUTF8Bytes(text) { textPtr, textLen in
                sl_document_create(uriPtr, textPtr, textLen)
            }
        }
        guard let created else {
            throw SweetLineError.nullHandle(action: "create document")
        }
        self.handle = created
    }

    deinit {
        close()
    }

    /// Document URI or file name used for syntax routing, or an empty string if closed.
    public var uri: String {
        guard let handle, let uriPtr = sl_document_get_uri(handle) else {
            return ""
        }
        return String(cString: uriPtr)
    }

    /// Total number of lines currently in the document, or `0` if closed.
    public var lineCount: UInt32 {
        guard let handle else { return 0 }
        return sl_document_line_count(handle)
    }

    /// Replaces the full text of the document.
    public func setText(_ text: String) throws {
        let handle = try nativeHandle()
        let status = NativeBufferParser.withUTF8Bytes(text) { textPtr, textLen in
            sl_document_set_text(handle, textPtr, textLen)
        }
        try NativeErrorBridge.throwIfError(status, action: "set document text")
    }

    /// Reconstructs and returns the complete document text including preserved line endings.
    public func getText() throws -> String {
        let handle = try nativeHandle()
        var requiredLength = 0
        let probeStatus = sl_document_get_text(handle, nil, 0, &requiredLength)
        if probeStatus == SL_OK {
            return ""
        }
        guard probeStatus == SL_ERR_BUFFER_TOO_SMALL else {
            try NativeErrorBridge.throwIfError(probeStatus, action: "get document text")
            return ""
        }

        var bytes = [UInt8](repeating: 0, count: requiredLength)
        let status = bytes.withUnsafeMutableBytes { rawBuffer -> sl_error_t in
            let charPtr = rawBuffer.bindMemory(to: CChar.self).baseAddress
            return sl_document_get_text(handle, charPtr, requiredLength, &requiredLength)
        }
        try NativeErrorBridge.throwIfError(status, action: "get document text")
        return String(decoding: bytes.prefix(requiredLength), as: UTF8.self)
    }

    /// Returns the content of zero-based `line` excluding trailing line endings.
    public func lineText(_ line: UInt32) throws -> String {
        let handle = try nativeHandle()
        var requiredLength = 0
        let probeStatus = sl_document_get_line(handle, line, nil, 0, &requiredLength)
        if probeStatus == SL_OK {
            return ""
        }
        guard probeStatus == SL_ERR_BUFFER_TOO_SMALL else {
            try NativeErrorBridge.throwIfError(probeStatus, action: "get document line")
            return ""
        }

        var bytes = [UInt8](repeating: 0, count: requiredLength)
        let status = bytes.withUnsafeMutableBytes { rawBuffer -> sl_error_t in
            let charPtr = rawBuffer.bindMemory(to: CChar.self).baseAddress
            return sl_document_get_line(handle, line, charPtr, requiredLength, &requiredLength)
        }
        try NativeErrorBridge.throwIfError(status, action: "get document line")
        return String(decoding: bytes.prefix(requiredLength), as: UTF8.self)
    }

    /// Replaces the half-open text `range` with `newText` and returns the resulting `LineEdit`.
    @discardableResult
    public func patch(range: TextRange, newText: String, columnUnit: ColumnUnit = .utf16CodeUnits) throws -> LineEdit {
        let handle = try nativeHandle()
        var nativeEdit = sl_line_edit_t()
        let status = NativeBufferParser.withUTF8Bytes(newText) { textPtr, textLen in
            sl_document_patch(handle, range.nativeValue, textPtr, textLen, columnUnit.nativeValue, &nativeEdit)
        }
        try NativeErrorBridge.throwIfError(status, action: "patch document")
        return LineEdit(
            startLine: nativeEdit.start_line,
            oldEndLine: nativeEdit.old_end_line,
            newEndLine: nativeEdit.new_end_line
        )
    }

    /// Releases the native document handle immediately. Safe to call multiple times.
    public func close() {
        guard let handle else { return }
        sl_document_destroy(handle)
        self.handle = nil
    }

    internal func nativeHandle() throws -> sl_document_t {
        guard let handle else {
            throw SweetLineError.closedObject("Document")
        }
        return handle
    }
}
