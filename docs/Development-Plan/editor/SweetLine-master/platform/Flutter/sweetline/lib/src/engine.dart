part of '../sweetline.dart';

/// SweetLine grammar compiler, style registry, analyzer factory, and one-shot
/// highlighting engine.
///
/// Call [close] when the engine is no longer needed. Existing analyzers retain
/// shared native ownership of their compiled syntaxes.
class Engine {
  /// Creates a new SweetLine engine instance.
  Engine() : _handle = bindings.sl_engine_create() {
    if (_handle == ffi.nullptr) {
      throw SweetLineException('Failed to create SweetLine engine');
    }
  }

  final bindings.sl_engine_t _handle;
  bool _closed = false;

  /// Defines a compile-time macro for `#ifdef` filtering in `importSyntax` rules.
  void defineMacro(String name) {
    _ensureOpen();
    using((arena) {
      final namePtr = _toNativeChar(name, arena);
      _throwIfNativeError(
        bindings.sl_engine_define_macro(_handle, namePtr),
        'define macro',
      );
    });
  }

  /// Undefines a previously defined compile-time macro.
  void undefineMacro(String name) {
    _ensureOpen();
    using((arena) {
      final namePtr = _toNativeChar(name, arena);
      _throwIfNativeError(
        bindings.sl_engine_undefine_macro(_handle, namePtr),
        'undefine macro',
      );
    });
  }

  /// Registers a style name-to-ID mapping in the engine's shared style table.
  void registerStyle(String name, int styleId) {
    _ensureOpen();
    using((arena) {
      final namePtr = _toNativeChar(name, arena);
      _throwIfNativeError(
        bindings.sl_engine_register_style(_handle, namePtr, styleId),
        'register style',
      );
    });
  }

  /// Looks up the registered style name for [styleId], or `null` if unavailable.
  String? getStyleName(int styleId) {
    _ensureOpen();
    final resultPtr = bindings.sl_engine_style_name(_handle, styleId);
    if (resultPtr == ffi.nullptr) {
      return null;
    }
    return _readNativeString(resultPtr);
  }

  /// Compiles and registers a syntax definition from JSON text.
  ///
  /// Throws [SyntaxCompileError] if compilation fails.
  void compileJson(String json, {bool inlineStyle = false}) {
    _ensureOpen();
    using((arena) {
      final jsonPtr = _toNativeChar(json, arena);
      final errorPtr = arena<bindings.sl_error_info_t>();
      final code = bindings.sl_engine_compile_json(
        _handle,
        jsonPtr,
        inlineStyle,
        errorPtr,
      );
      _throwIfCompileError(code, errorPtr.ref, 'compile syntax from JSON');
    });
  }

  /// Compiles and registers a syntax definition from a JSON file on disk.
  ///
  /// Throws [SyntaxCompileError] if compilation fails.
  void compileFile(String path, {bool inlineStyle = false}) {
    _ensureOpen();
    using((arena) {
      final pathPtr = _toNativeChar(path, arena);
      final errorPtr = arena<bindings.sl_error_info_t>();
      final code = bindings.sl_engine_compile_file(
        _handle,
        pathPtr,
        inlineStyle,
        errorPtr,
      );
      _throwIfCompileError(code, errorPtr.ref, 'compile syntax from file');
    });
  }

  /// Returns the static inline style palette of [syntaxName], or `null` if not found.
  StylePalette? getPalette(String syntaxName) {
    _ensureOpen();
    return using((arena) {
      final namePtr = _toNativeChar(syntaxName, arena);
      final countPtr = arena<ffi.Uint32>();
      final hasInlinePtr = arena<ffi.Bool>();

      final probeCode = bindings.sl_engine_get_palette(
        _handle,
        namePtr,
        ffi.nullptr,
        0,
        countPtr,
        hasInlinePtr,
      );
      if (probeCode == bindings.sl_error.SL_ERR_SYNTAX_NOT_FOUND) {
        return null;
      }
      _throwIfNativeError(probeCode, 'get palette');

      final count = countPtr.value;
      final hasInline = hasInlinePtr.value;
      if (count == 0) {
        return StylePalette(
          styles: const <Style>[],
          hasInlineStyles: hasInline,
        );
      }

      final stylesPtr = arena<bindings.sl_style_t>(count);
      final fillCode = bindings.sl_engine_get_palette(
        _handle,
        namePtr,
        stylesPtr,
        count,
        countPtr,
        hasInlinePtr,
      );
      _throwIfNativeError(fillCode, 'get palette');

      final styles = List<Style>.generate(count, (index) {
        final item = (stylesPtr + index).ref;
        return Style(
          foreground: item.foreground & 0xFFFFFFFF,
          background: item.background & 0xFFFFFFFF,
          flags: item.flags,
        );
      }, growable: false);

      return StylePalette(styles: styles, hasInlineStyles: hasInlinePtr.value);
    });
  }

  /// Highlights raw text in a single call using a compiled syntax name or file name.
  HighlightResult highlightText(
    String syntaxOrFile,
    String text, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
  }) {
    _ensureOpen();
    return using((arena) {
      final syntaxPtr = _toNativeChar(syntaxOrFile, arena);
      final encoded = _encodeUtf8Bytes(text, arena);
      final nativeUnit = _toNativeColumnUnit(columnUnit);
      final outPtr = arena<bindings.sl_highlight_out_t>();

      var linesCap = 64;
      var tokensCap = math.max(256, encoded.length ~/ 4);
      var linesBuf = arena<bindings.sl_line_entry_t>(linesCap);
      var tokensBuf = arena<bindings.sl_token_t>(tokensCap);

      while (true) {
        outPtr.ref.lines = linesBuf;
        outPtr.ref.lines_capacity = linesCap;
        outPtr.ref.lines_count = 0;
        outPtr.ref.tokens = tokensBuf;
        outPtr.ref.tokens_capacity = tokensCap;
        outPtr.ref.tokens_count = 0;

        final code = bindings.sl_engine_highlight_text(
          _handle,
          syntaxPtr,
          encoded.ptr,
          encoded.length,
          nativeUnit,
          outPtr,
        );
        if (code == bindings.sl_error.SL_OK) {
          return _BufferParser.readHighlightResult(outPtr.ref, columnUnit);
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL) {
          _throwIfNativeError(code, 'highlight text');
        }

        final needLines = outPtr.ref.lines_count;
        final needTokens = outPtr.ref.tokens_count;
        if (needLines <= linesCap && needTokens <= tokensCap) {
          _throwIfNativeError(code, 'highlight text');
        }
        if (needLines > linesCap) {
          linesCap = needLines;
          linesBuf = arena<bindings.sl_line_entry_t>(linesCap);
        }
        if (needTokens > tokensCap) {
          tokensCap = needTokens;
          tokensBuf = arena<bindings.sl_token_t>(tokensCap);
        }
      }
    });
  }

  /// Analyzes a single line starting from [startState] (`0` for the default state).
  LineAnalyzeResult analyzeLine(
    String syntaxOrFile,
    String lineText, {
    int startState = 0,
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
  }) {
    _ensureOpen();
    _checkNonNegative(startState, 'startState');
    return using((arena) {
      final syntaxPtr = _toNativeChar(syntaxOrFile, arena);
      final encoded = _encodeUtf8Bytes(lineText, arena);
      final nativeUnit = _toNativeColumnUnit(columnUnit);
      final countPtr = arena<ffi.Uint32>();
      final endStatePtr = arena<ffi.Uint32>();
      final truncatedPtr = arena<ffi.Bool>();

      var capacity = 64;
      var tokensBuf = arena<bindings.sl_token_t>(capacity);

      while (true) {
        final code = bindings.sl_engine_analyze_line(
          _handle,
          syntaxPtr,
          encoded.ptr,
          encoded.length,
          startState,
          nativeUnit,
          tokensBuf,
          capacity,
          countPtr,
          endStatePtr,
          truncatedPtr,
        );
        final tokenCount = countPtr.value;
        if (code == bindings.sl_error.SL_OK) {
          final tokens = tokenCount == 0
              ? const <Token>[]
              : List<Token>.generate(tokenCount, (index) {
                  final token = (tokensBuf + index).ref;
                  return Token(
                    start: token.start,
                    length: token.length,
                    styleId: token.style_id,
                    flags: token.flags,
                  );
                }, growable: false);
          return LineAnalyzeResult(
            tokens: tokens,
            endState: endStatePtr.value,
            isTruncated: truncatedPtr.value,
          );
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL ||
            tokenCount <= capacity) {
          _throwIfNativeError(code, 'analyze line');
        }
        capacity = tokenCount;
        tokensBuf = arena<bindings.sl_token_t>(capacity);
      }
    });
  }

  /// Computes indent guides for raw text in a single call.
  IndentGuideResult analyzeIndentGuides(
    String syntaxOrFile,
    String text, {
    int tabSize = 4,
  }) {
    _ensureOpen();
    return using((arena) {
      final syntaxPtr = _toNativeChar(syntaxOrFile, arena);
      final encoded = _encodeUtf8Bytes(text, arena);
      final bufPtr = arena<bindings.sl_int_buffer_t>();

      var capacity = 256;
      var dataBuf = arena<ffi.Int32>(capacity);

      while (true) {
        bufPtr.ref.data = dataBuf;
        bufPtr.ref.capacity = capacity;
        bufPtr.ref.length = 0;

        final code = bindings.sl_engine_analyze_indent_guides(
          _handle,
          syntaxPtr,
          encoded.ptr,
          encoded.length,
          tabSize,
          bufPtr,
        );
        final length = bufPtr.ref.length;
        if (code == bindings.sl_error.SL_OK) {
          return _BufferParser.readIndentGuideResult(dataBuf, length);
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL ||
            length <= capacity) {
          _throwIfNativeError(code, 'analyze indent guides');
        }
        capacity = length;
        dataBuf = arena<ffi.Int32>(capacity);
      }
    });
  }

  /// Computes bracket pairs for raw text in a single call.
  BracketResult analyzeBracketPairs(
    String syntaxOrFile,
    String text, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
  }) {
    _ensureOpen();
    return using((arena) {
      final syntaxPtr = _toNativeChar(syntaxOrFile, arena);
      final encoded = _encodeUtf8Bytes(text, arena);
      final nativeUnit = _toNativeColumnUnit(columnUnit);
      final bufPtr = arena<bindings.sl_int_buffer_t>();

      var capacity = 256;
      var dataBuf = arena<ffi.Int32>(capacity);

      while (true) {
        bufPtr.ref.data = dataBuf;
        bufPtr.ref.capacity = capacity;
        bufPtr.ref.length = 0;

        final code = bindings.sl_engine_analyze_bracket_pairs(
          _handle,
          syntaxPtr,
          encoded.ptr,
          encoded.length,
          nativeUnit,
          bufPtr,
        );
        final length = bufPtr.ref.length;
        if (code == bindings.sl_error.SL_OK) {
          return _BufferParser.readBracketResult(dataBuf, length);
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL ||
            length <= capacity) {
          _throwIfNativeError(code, 'analyze bracket pairs');
        }
        capacity = length;
        dataBuf = arena<ffi.Int32>(capacity);
      }
    });
  }

  /// Creates an incremental [Analyzer] by routing [fileName] and binding [source].
  ///
  /// Returns `null` if no compiled syntax matches [fileName].
  Analyzer? createAnalyzer(
    String fileName,
    LineSource source, {
    AnalyzerConfig config = const AnalyzerConfig(),
  }) {
    _ensureOpen();
    final bridge = _NativeLineSourceBridge(source);
    try {
      final handle = using((arena) {
        final fileNamePtr = _toNativeChar(fileName, arena);
        final sourcePtr = arena<bindings.sl_line_source_t>();
        bridge.populate(sourcePtr.ref);
        final configPtr = _toNativeConfig(config, arena);
        return bindings.sl_analyzer_create(
          _handle,
          fileNamePtr,
          sourcePtr,
          configPtr,
        );
      });
      if (handle == ffi.nullptr) {
        bridge.close();
        return null;
      }
      return Analyzer._(handle, lineSourceBridge: bridge);
    } catch (_) {
      bridge.close();
      rethrow;
    }
  }

  /// Creates an incremental [Analyzer] for an explicit [syntaxName] and [source].
  ///
  /// Returns `null` if [syntaxName] is not compiled in this engine.
  Analyzer? createAnalyzerBySyntax(
    String syntaxName,
    LineSource source, {
    AnalyzerConfig config = const AnalyzerConfig(),
  }) {
    _ensureOpen();
    final bridge = _NativeLineSourceBridge(source);
    try {
      final handle = using((arena) {
        final syntaxNamePtr = _toNativeChar(syntaxName, arena);
        final sourcePtr = arena<bindings.sl_line_source_t>();
        bridge.populate(sourcePtr.ref);
        final configPtr = _toNativeConfig(config, arena);
        return bindings.sl_analyzer_create_by_syntax(
          _handle,
          syntaxNamePtr,
          sourcePtr,
          configPtr,
        );
      });
      if (handle == ffi.nullptr) {
        bridge.close();
        return null;
      }
      return Analyzer._(handle, lineSourceBridge: bridge);
    } catch (_) {
      bridge.close();
      rethrow;
    }
  }

  /// Creates a [DocumentAnalyzer] bound to a built-in [document].
  ///
  /// If [syntaxOrFile] is omitted, syntax routing uses `document.uri`.
  /// Returns `null` if no compiled syntax matches.
  DocumentAnalyzer? createDocumentAnalyzer(
    Document document, {
    String? syntaxOrFile,
    AnalyzerConfig config = const AnalyzerConfig(),
  }) {
    _ensureOpen();
    document._ensureOpen();
    final handle = using((arena) {
      final syntaxPtr = syntaxOrFile == null
          ? ffi.nullptr
          : _toNativeChar(syntaxOrFile, arena);
      final configPtr = _toNativeConfig(config, arena);
      return bindings.sl_analyzer_create_for_document(
        _handle,
        syntaxPtr,
        document._handle,
        configPtr,
      );
    });
    if (handle == ffi.nullptr) {
      return null;
    }
    return DocumentAnalyzer._(document, Analyzer._(handle));
  }

  /// Destroys the native engine handle. Safe to call multiple times.
  void close() {
    if (_closed) {
      return;
    }
    _closed = true;
    bindings.sl_engine_destroy(_handle);
  }

  /// Alias for [close].
  void dispose() => close();

  void _ensureOpen() {
    if (_closed) {
      throw StateError('Engine is already closed');
    }
  }
}
