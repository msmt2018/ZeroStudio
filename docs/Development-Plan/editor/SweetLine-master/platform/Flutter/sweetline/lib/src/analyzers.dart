part of '../sweetline.dart';

/// External line provider interface implemented by host editors for zero-copy
/// incremental analysis with [Analyzer].
abstract interface class LineSource {
  /// Current total number of lines in the host document.
  int get lineCount;

  /// Returns the UTF-16 Dart string of zero-based [line] (excluding `\r` and `\n`),
  /// or `null` if [line] is out of range.
  String? readLine(int line);
}

final class _NativeLineSourceBridge {
  _NativeLineSourceBridge(this._source) {
    _lineCountCallable =
        ffi.NativeCallable<
          ffi.Uint32 Function(ffi.Pointer<ffi.Void>)
        >.isolateLocal(_onLineCount, exceptionalReturn: 0);
    _readLineCallable =
        ffi.NativeCallable<
          ffi.Bool Function(
            ffi.Pointer<ffi.Void>,
            ffi.Uint32,
            ffi.Pointer<ffi.Pointer<ffi.Char>>,
            ffi.Pointer<ffi.Size>,
          )
        >.isolateLocal(_onReadLine, exceptionalReturn: false);
  }

  final LineSource _source;
  late final ffi.NativeCallable<ffi.Uint32 Function(ffi.Pointer<ffi.Void>)>
  _lineCountCallable;
  late final ffi.NativeCallable<
    ffi.Bool Function(
      ffi.Pointer<ffi.Void>,
      ffi.Uint32,
      ffi.Pointer<ffi.Pointer<ffi.Char>>,
      ffi.Pointer<ffi.Size>,
    )
  >
  _readLineCallable;

  ffi.Pointer<ffi.Uint8> _lineBuffer = ffi.nullptr;
  int _lineBufferCapacity = 0;
  bool _closed = false;

  void populate(bindings.sl_line_source_t target) {
    target.user_data = ffi.nullptr;
    target.line_count = _lineCountCallable.nativeFunction;
    target.read_line = _readLineCallable.nativeFunction;
  }

  int _onLineCount(ffi.Pointer<ffi.Void> _) {
    final count = _source.lineCount;
    return count < 0 ? 0 : count;
  }

  bool _onReadLine(
    ffi.Pointer<ffi.Void> _,
    int line,
    ffi.Pointer<ffi.Pointer<ffi.Char>> outPtr,
    ffi.Pointer<ffi.Size> outLen,
  ) {
    final text = _source.readLine(line);
    if (text == null) {
      outPtr.value = ffi.nullptr;
      outLen.value = 0;
      return false;
    }
    if (text.isEmpty) {
      outPtr.value = ffi.nullptr;
      outLen.value = 0;
      return true;
    }

    final bytes = utf8.encode(text);
    final byteLength = bytes.length;
    if (byteLength > _lineBufferCapacity) {
      final nextCapacity = math.max(
        byteLength,
        math.max(256, _lineBufferCapacity * 2),
      );
      final allocated = malloc<ffi.Uint8>(nextCapacity);
      if (_lineBuffer != ffi.nullptr) {
        malloc.free(_lineBuffer);
      }
      _lineBuffer = allocated;
      _lineBufferCapacity = nextCapacity;
    }

    _lineBuffer.asTypedList(byteLength).setAll(0, bytes);
    outPtr.value = _lineBuffer.cast<ffi.Char>();
    outLen.value = byteLength;
    return true;
  }

  void close() {
    if (_closed) {
      return;
    }
    _closed = true;
    _lineCountCallable.close();
    _readLineCallable.close();
    if (_lineBuffer != ffi.nullptr) {
      malloc.free(_lineBuffer);
      _lineBuffer = ffi.nullptr;
      _lineBufferCapacity = 0;
    }
  }
}

/// Core incremental document analyzer bound to a compiled syntax and line source.
///
/// Reuses native scratch buffers across viewport queries to minimize FFI heap churn.
/// Call [close] when the analyzer is no longer needed.
class Analyzer {
  Analyzer._(this._handle, {_NativeLineSourceBridge? lineSourceBridge})
    : _lineSourceBridge = lineSourceBridge;

  final bindings.sl_analyzer_t _handle;
  final _NativeLineSourceBridge? _lineSourceBridge;
  bool _closed = false;

  ffi.Pointer<bindings.sl_line_entry_t> _lineEntriesBuf = ffi.nullptr;
  int _lineEntriesCapacity = 0;

  ffi.Pointer<bindings.sl_token_t> _tokensBuf = ffi.nullptr;
  int _tokensCapacity = 0;

  ffi.Pointer<ffi.Int32> _intBuf = ffi.nullptr;
  int _intCapacity = 0;

  /// Current exact lexical state frontier (exclusive line index).
  int get highlightFrontier {
    _ensureOpen();
    return bindings.sl_analyzer_highlight_frontier(_handle);
  }

  /// Current structural Dyck B-Tree frontier (exclusive line index).
  int get structureFrontier {
    _ensureOpen();
    return bindings.sl_analyzer_structure_frontier(_handle);
  }

  /// Notifies the analyzer of a single line edit after host buffer mutation.
  EditResult applyEdit(LineEdit edit, {Budget? localBudget}) {
    return applyEdits(<LineEdit>[edit], localBudget: localBudget);
  }

  /// Notifies the analyzer of a batch of line edits after host buffer mutation.
  EditResult applyEdits(List<LineEdit> edits, {Budget? localBudget}) {
    _ensureOpen();
    return using((arena) {
      final editsPtr = edits.isEmpty
          ? ffi.nullptr
          : arena<bindings.sl_line_edit_t>(edits.length);
      for (var i = 0; i < edits.length; i++) {
        final edit = edits[i];
        _checkNonNegative(edit.startLine, 'edits[$i].startLine');
        _checkNonNegative(edit.oldEndLine, 'edits[$i].oldEndLine');
        _checkNonNegative(edit.newEndLine, 'edits[$i].newEndLine');
        final slot = (editsPtr + i).ref;
        slot.start_line = edit.startLine;
        slot.old_end_line = edit.oldEndLine;
        slot.new_end_line = edit.newEndLine;
      }

      final budgetPtr = _toNativeBudget(localBudget, arena);
      final outPtr = arena<bindings.sl_edit_result_t>();
      _throwIfNativeError(
        bindings.sl_analyzer_apply_edits(
          _handle,
          editsPtr,
          edits.length,
          budgetPtr,
          outPtr,
        ),
        'apply edits',
      );
      return EditResult(
        converged: outPtr.ref.converged,
        dirtyStartLine: outPtr.ref.dirty_start_line,
        dirtyLineCount: outPtr.ref.dirty_line_count,
        exactFrontierLine: outPtr.ref.exact_frontier_line,
      );
    });
  }

  /// Incrementally advances the exact lexical frontier through [targetLine] (inclusive).
  AdvanceResult advanceHighlight(int targetLine, {Budget? budget}) {
    _ensureOpen();
    _checkNonNegative(targetLine, 'targetLine');
    return using((arena) {
      final budgetPtr = _toNativeBudget(budget, arena);
      final outPtr = arena<bindings.sl_advance_result_t>();
      _throwIfNativeError(
        bindings.sl_analyzer_advance_highlight(
          _handle,
          targetLine,
          budgetPtr,
          outPtr,
        ),
        'advance highlight',
      );
      return _readAdvanceResult(outPtr.ref);
    });
  }

  /// Incrementally advances the structural Dyck B-Tree through [targetLine] (inclusive).
  AdvanceResult advanceStructure(int targetLine, {Budget? budget}) {
    _ensureOpen();
    _checkNonNegative(targetLine, 'targetLine');
    return using((arena) {
      final budgetPtr = _toNativeBudget(budget, arena);
      final outPtr = arena<bindings.sl_advance_result_t>();
      _throwIfNativeError(
        bindings.sl_analyzer_advance_structure(
          _handle,
          targetLine,
          budgetPtr,
          outPtr,
        ),
        'advance structure',
      );
      return _readAdvanceResult(outPtr.ref);
    });
  }

  /// Queries highlight tokens for `[startLine, startLine + lineCount)`.
  HighlightResult queryHighlight(
    int startLine,
    int lineCount, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
    HighlightMode mode = HighlightMode.approximate,
    Budget? budget,
  }) {
    _ensureOpen();
    _checkNonNegative(startLine, 'startLine');
    _checkNonNegative(lineCount, 'lineCount');

    if (lineCount > 0) {
      _ensureLineEntriesCapacity(lineCount);
      if (_tokensCapacity == 0) {
        _ensureTokensCapacity(math.max(256, lineCount * 8));
      }
    }

    return using((arena) {
      final optionsPtr = arena<bindings.sl_highlight_options_t>();
      optionsPtr.ref.column_unitAsInt = _toNativeColumnUnit(columnUnit).value;
      optionsPtr.ref.modeAsInt = _toNativeHighlightMode(mode).value;
      _writeBudget(optionsPtr.ref.budget, budget);

      final outPtr = arena<bindings.sl_highlight_out_t>();
      while (true) {
        outPtr.ref.lines = _lineEntriesBuf;
        outPtr.ref.lines_capacity = _lineEntriesCapacity;
        outPtr.ref.lines_count = 0;
        outPtr.ref.tokens = _tokensBuf;
        outPtr.ref.tokens_capacity = _tokensCapacity;
        outPtr.ref.tokens_count = 0;

        final code = bindings.sl_analyzer_query_highlight(
          _handle,
          startLine,
          lineCount,
          optionsPtr,
          outPtr,
        );
        if (code == bindings.sl_error.SL_OK) {
          return _BufferParser.readHighlightResult(outPtr.ref, columnUnit);
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL) {
          _throwIfNativeError(code, 'query highlight');
        }

        final needLines = outPtr.ref.lines_count;
        final needTokens = outPtr.ref.tokens_count;
        if (needLines <= _lineEntriesCapacity &&
            needTokens <= _tokensCapacity) {
          _throwIfNativeError(code, 'query highlight');
        }
        _ensureLineEntriesCapacity(needLines);
        _ensureTokensCapacity(needTokens);
      }
    });
  }

  /// Queries indent guides for `[startLine, startLine + lineCount)`.
  IndentGuideResult queryIndentGuides(
    int startLine,
    int lineCount, {
    Budget? budget,
  }) {
    _ensureOpen();
    _checkNonNegative(startLine, 'startLine');
    _checkNonNegative(lineCount, 'lineCount');

    if (_intCapacity == 0) {
      _ensureIntCapacity(256);
    }

    return using((arena) {
      final budgetPtr = _toNativeBudget(budget, arena);
      final bufPtr = arena<bindings.sl_int_buffer_t>();

      while (true) {
        bufPtr.ref.data = _intBuf;
        bufPtr.ref.capacity = _intCapacity;
        bufPtr.ref.length = 0;

        final code = bindings.sl_analyzer_query_indent_guides(
          _handle,
          startLine,
          lineCount,
          budgetPtr,
          bufPtr,
        );
        final length = bufPtr.ref.length;
        if (code == bindings.sl_error.SL_OK) {
          return _BufferParser.readIndentGuideResult(_intBuf, length);
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL ||
            length <= _intCapacity) {
          _throwIfNativeError(code, 'query indent guides');
        }
        _ensureIntCapacity(length);
      }
    });
  }

  /// Queries bracket pairs for `[startLine, startLine + lineCount)`.
  BracketResult queryBracketPairs(
    int startLine,
    int lineCount, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
    Budget? budget,
  }) {
    _ensureOpen();
    _checkNonNegative(startLine, 'startLine');
    _checkNonNegative(lineCount, 'lineCount');

    if (_intCapacity == 0) {
      _ensureIntCapacity(256);
    }

    return using((arena) {
      final nativeUnit = _toNativeColumnUnit(columnUnit);
      final budgetPtr = _toNativeBudget(budget, arena);
      final bufPtr = arena<bindings.sl_int_buffer_t>();

      while (true) {
        bufPtr.ref.data = _intBuf;
        bufPtr.ref.capacity = _intCapacity;
        bufPtr.ref.length = 0;

        final code = bindings.sl_analyzer_query_bracket_pairs(
          _handle,
          startLine,
          lineCount,
          nativeUnit,
          budgetPtr,
          bufPtr,
        );
        final length = bufPtr.ref.length;
        if (code == bindings.sl_error.SL_OK) {
          return _BufferParser.readBracketResult(_intBuf, length);
        }
        if (code != bindings.sl_error.SL_ERR_BUFFER_TOO_SMALL ||
            length <= _intCapacity) {
          _throwIfNativeError(code, 'query bracket pairs');
        }
        _ensureIntCapacity(length);
      }
    });
  }

  /// Finds the matching partner bracket for `(line, column)`, or `null` if none matches.
  BracketMatch? findMatchingBracket(
    int line,
    int column, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
    Budget? budget,
  }) {
    _ensureOpen();
    _checkNonNegative(line, 'line');
    _checkNonNegative(column, 'column');

    return using((arena) {
      final budgetPtr = _toNativeBudget(budget, arena);
      final matchPtr = arena<bindings.sl_bracket_match_t>();
      final found = bindings.sl_analyzer_find_matching_bracket(
        _handle,
        line,
        column,
        _toNativeColumnUnit(columnUnit),
        budgetPtr,
        matchPtr,
      );
      if (!found) {
        return null;
      }
      final match = matchPtr.ref;
      return BracketMatch(
        selfRange: TextRange(
          TextPosition(match.self_line, match.self_col),
          TextPosition(match.self_line, match.self_col + match.self_len),
        ),
        partnerRange: TextRange(
          TextPosition(match.partner_line, match.partner_col),
          TextPosition(
            match.partner_line,
            match.partner_col + match.partner_len,
          ),
        ),
      );
    });
  }

  /// Destroys the native analyzer handle, releases any callback bridge, and frees
  /// reusable scratch buffers. Safe to call multiple times.
  void close() {
    if (_closed) {
      return;
    }
    _closed = true;
    bindings.sl_analyzer_destroy(_handle);
    _lineSourceBridge?.close();
    if (_lineEntriesBuf != ffi.nullptr) {
      malloc.free(_lineEntriesBuf);
      _lineEntriesBuf = ffi.nullptr;
      _lineEntriesCapacity = 0;
    }
    if (_tokensBuf != ffi.nullptr) {
      malloc.free(_tokensBuf);
      _tokensBuf = ffi.nullptr;
      _tokensCapacity = 0;
    }
    if (_intBuf != ffi.nullptr) {
      malloc.free(_intBuf);
      _intBuf = ffi.nullptr;
      _intCapacity = 0;
    }
  }

  /// Alias for [close].
  void dispose() => close();

  AdvanceResult _readAdvanceResult(bindings.sl_advance_result_t result) {
    return AdvanceResult(
      status: _fromNativeAdvanceStatus(result.status),
      exactFrontierLine: result.exact_frontier_line,
      processedLines: result.processed_lines,
      hasStateChange: result.has_state_change,
      changedStartLine: result.changed_start_line,
      changedLineCount: result.changed_line_count,
    );
  }

  void _ensureLineEntriesCapacity(int needed) {
    if (needed <= _lineEntriesCapacity) {
      return;
    }
    final next = math.max(needed, math.max(64, _lineEntriesCapacity * 2));
    final allocated = malloc<bindings.sl_line_entry_t>(next);
    if (_lineEntriesBuf != ffi.nullptr) {
      malloc.free(_lineEntriesBuf);
    }
    _lineEntriesBuf = allocated;
    _lineEntriesCapacity = next;
  }

  void _ensureTokensCapacity(int needed) {
    if (needed <= _tokensCapacity) {
      return;
    }
    final next = math.max(needed, math.max(256, _tokensCapacity * 2));
    final allocated = malloc<bindings.sl_token_t>(next);
    if (_tokensBuf != ffi.nullptr) {
      malloc.free(_tokensBuf);
    }
    _tokensBuf = allocated;
    _tokensCapacity = next;
  }

  void _ensureIntCapacity(int needed) {
    if (needed <= _intCapacity) {
      return;
    }
    final next = math.max(needed, math.max(256, _intCapacity * 2));
    final allocated = malloc<ffi.Int32>(next);
    if (_intBuf != ffi.nullptr) {
      malloc.free(_intBuf);
    }
    _intBuf = allocated;
    _intCapacity = next;
  }

  void _ensureOpen() {
    if (_closed) {
      throw StateError('Analyzer is already closed');
    }
  }
}

/// High-level facade combining an in-memory [Document] with an incremental [Analyzer].
///
/// Defaults all column coordinates to [ColumnUnit.utf16CodeUnits] to match Dart [String].
/// Closing a [DocumentAnalyzer] closes its underlying [Analyzer] without closing the
/// caller-owned [Document].
class DocumentAnalyzer {
  DocumentAnalyzer._(this._document, this._core);

  final Document _document;
  final Analyzer _core;
  bool _closed = false;

  /// Underlying managed document.
  Document get document => _document;

  /// Underlying incremental core analyzer.
  Analyzer get core => _core;

  /// Highlights the entire document synchronously.
  HighlightResult analyze({ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits}) {
    _ensureOpen();
    return _core.queryHighlight(
      0,
      _document.lineCount,
      columnUnit: columnUnit,
      mode: HighlightMode.exact,
    );
  }

  /// Highlights a specific line [range].
  HighlightResult analyzeRange(
    LineRange range, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
    HighlightMode mode = HighlightMode.exact,
    Budget? budget,
  }) {
    _ensureOpen();
    return _core.queryHighlight(
      range.startLine,
      range.lineCount,
      columnUnit: columnUnit,
      mode: mode,
      budget: budget,
    );
  }

  /// Patches the underlying document at [range] with [newText] and returns the
  /// updated full-document highlight result.
  HighlightResult patchAndAnalyze(
    TextRange range,
    String newText, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
  }) {
    _ensureOpen();
    final edit = _document.patch(range, newText, columnUnit: columnUnit);
    _core.applyEdit(edit);
    return analyze(columnUnit: columnUnit);
  }

  /// Patches the underlying document at [range] with [newText] and returns the
  /// updated highlight result for [visibleRange].
  HighlightResult patchAndAnalyzeRange(
    TextRange range,
    String newText,
    LineRange visibleRange, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
    HighlightMode mode = HighlightMode.exact,
    Budget? budget,
  }) {
    _ensureOpen();
    final edit = _document.patch(range, newText, columnUnit: columnUnit);
    _core.applyEdit(edit);
    return analyzeRange(
      visibleRange,
      columnUnit: columnUnit,
      mode: mode,
      budget: budget,
    );
  }

  /// Computes indent guides for the entire document, or for [range] if provided.
  IndentGuideResult analyzeIndentGuides({LineRange? range, Budget? budget}) {
    _ensureOpen();
    if (range == null) {
      return _core.queryIndentGuides(0, _document.lineCount, budget: budget);
    }
    return _core.queryIndentGuides(
      range.startLine,
      range.lineCount,
      budget: budget,
    );
  }

  /// Computes bracket pairs for the entire document, or for [range] if provided.
  BracketResult analyzeBracketPairs({
    LineRange? range,
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
    Budget? budget,
  }) {
    _ensureOpen();
    if (range == null) {
      return _core.queryBracketPairs(
        0,
        _document.lineCount,
        columnUnit: columnUnit,
        budget: budget,
      );
    }
    return _core.queryBracketPairs(
      range.startLine,
      range.lineCount,
      columnUnit: columnUnit,
      budget: budget,
    );
  }

  /// Finds the matching partner bracket for `(line, column)`, or `null` if none matches.
  BracketMatch? findMatchingBracket(
    int line,
    int column, {
    ColumnUnit columnUnit = ColumnUnit.utf16CodeUnits,
    Budget? budget,
  }) {
    _ensureOpen();
    return _core.findMatchingBracket(
      line,
      column,
      columnUnit: columnUnit,
      budget: budget,
    );
  }

  /// Closes the underlying [Analyzer]. Does not close [document].
  void close() {
    if (_closed) {
      return;
    }
    _closed = true;
    _core.close();
  }

  /// Alias for [close].
  void dispose() => close();

  void _ensureOpen() {
    if (_closed) {
      throw StateError('DocumentAnalyzer is already closed');
    }
    _document._ensureOpen();
  }
}
