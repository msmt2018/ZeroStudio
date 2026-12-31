part of '../sweetline.dart';

/// Built-in chunked UTF-8 document managed by SweetLine native memory.
///
/// Call [close] when the document is no longer needed.
class Document {
  /// Creates a new document with routing [uri] and initial UTF-8 [content].
  Document(String uri, [String content = ''])
    : _handle = using((arena) {
        final uriPtr = _toNativeChar(uri, arena);
        final encoded = _encodeUtf8Bytes(content, arena);
        return bindings.sl_document_create(uriPtr, encoded.ptr, encoded.length);
      }) {
    if (_handle == ffi.nullptr) {
      throw SweetLineException('Failed to create document');
    }
  }

  final bindings.sl_document_t _handle;
  bool _closed = false;

  /// URI or file name used for syntax routing.
  String get uri {
    _ensureOpen();
    return _readNativeString(bindings.sl_document_get_uri(_handle));
  }

  /// Current total number of lines in this document.
  int get lineCount {
    _ensureOpen();
    return bindings.sl_document_line_count(_handle);
  }

  /// Replaces the full text content of this document.
  void setText(String content) {
    _ensureOpen();
    using((arena) {
      final encoded = _encodeUtf8Bytes(content, arena);
      _throwIfNativeError(
        bindings.sl_document_set_text(_handle, encoded.ptr, encoded.length),
        'set document text',
      );
    });
  }

  /// Returns the full UTF-8 text of this document.
  String getText() {
    _ensureOpen();
    return using((arena) {
      final outLenPtr = arena<ffi.Size>();
      var capacity = 4096;
      var buffer = arena<ffi.Uint8>(capacity);

      while (true) {
        final code = bindings.sl_document_get_text(
          _handle,
          buffer.cast<ffi.Char>(),
          capacity,
          outLenPtr,
        );
        final actualLen = outLenPtr.value;
        if (code == bindings.sl_error.SL_OK) {
          if (actualLen == 0) {
            return '';
          }
          return utf8.decode(buffer.asTypedList(actualLen));
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL ||
            actualLen <= capacity) {
          _throwIfNativeError(code, 'get document text');
        }
        capacity = actualLen;
        buffer = arena<ffi.Uint8>(capacity);
      }
    });
  }

  /// Returns the text of zero-based [line] without line endings.
  String getLine(int line) {
    _ensureOpen();
    _checkNonNegative(line, 'line');
    return using((arena) {
      final outLenPtr = arena<ffi.Size>();
      var capacity = 512;
      var buffer = arena<ffi.Uint8>(capacity);

      while (true) {
        final code = bindings.sl_document_get_line(
          _handle,
          line,
          buffer.cast<ffi.Char>(),
          capacity,
          outLenPtr,
        );
        final actualLen = outLenPtr.value;
        if (code == bindings.sl_error.SL_OK) {
          if (actualLen == 0) {
            return '';
          }
          return utf8.decode(buffer.asTypedList(actualLen));
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL ||
            actualLen <= capacity) {
          _throwIfNativeError(code, 'get document line');
        }
        capacity = actualLen;
        buffer = arena<ffi.Uint8>(capacity);
      }
    });
  }

  /// Replaces the half-open [range] with [newText] and returns the resulting [LineEdit].
  LineEdit patch(
    TextRange range,
    String newText, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
  }) {
    _ensureOpen();
    _checkNonNegative(range.start.line, 'range.start.line');
    _checkNonNegative(range.start.column, 'range.start.column');
    _checkNonNegative(range.end.line, 'range.end.line');
    _checkNonNegative(range.end.column, 'range.end.column');
    return using((arena) {
      final rangePtr = arena<bindings.sl_range_t>();
      rangePtr.ref.start_line = range.start.line;
      rangePtr.ref.start_col = range.start.column;
      rangePtr.ref.end_line = range.end.line;
      rangePtr.ref.end_col = range.end.column;

      final encoded = _encodeUtf8Bytes(newText, arena);
      final outEditPtr = arena<bindings.sl_line_edit_t>();
      _throwIfNativeError(
        bindings.sl_document_patch(
          _handle,
          rangePtr.ref,
          encoded.ptr,
          encoded.length,
          _toNativeColumnUnit(columnUnit),
          outEditPtr,
        ),
        'patch document',
      );
      return LineEdit(
        outEditPtr.ref.start_line,
        outEditPtr.ref.old_end_line,
        outEditPtr.ref.new_end_line,
      );
    });
  }

  /// Destroys the native document handle. Safe to call multiple times.
  void close() {
    if (_closed) {
      return;
    }
    _closed = true;
    bindings.sl_document_destroy(_handle);
  }

  /// Alias for [close].
  void dispose() => close();

  void _ensureOpen() {
    if (_closed) {
      throw StateError('Document is already closed');
    }
  }
}
