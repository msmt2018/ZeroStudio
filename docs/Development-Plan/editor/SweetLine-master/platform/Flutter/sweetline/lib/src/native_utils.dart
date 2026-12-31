part of '../sweetline.dart';

ffi.Pointer<ffi.Char> _toNativeChar(String value, ffi.Allocator allocator) {
  return value.toNativeUtf8(allocator: allocator).cast<ffi.Char>();
}

({ffi.Pointer<ffi.Char> ptr, int length}) _encodeUtf8Bytes(
  String value,
  ffi.Allocator allocator,
) {
  if (value.isEmpty) {
    return (ptr: ffi.nullptr, length: 0);
  }
  final bytes = utf8.encode(value);
  final ptr = allocator<ffi.Uint8>(bytes.length);
  ptr.asTypedList(bytes.length).setAll(0, bytes);
  return (ptr: ptr.cast<ffi.Char>(), length: bytes.length);
}

String _readNativeString(ffi.Pointer<ffi.Char> ptr) {
  if (ptr == ffi.nullptr) {
    return '';
  }
  return ptr.cast<Utf8>().toDartString();
}

String _readFixedCharArray(ffi.Array<ffi.Char> array, int maxLength) {
  final bytes = <int>[];
  for (var i = 0; i < maxLength; i++) {
    final value = array[i];
    if (value == 0) {
      break;
    }
    bytes.add(value & 0xFF);
  }
  if (bytes.isEmpty) {
    return '';
  }
  return utf8.decode(bytes, allowMalformed: true);
}

void _checkNonNegative(int value, String name) {
  if (value < 0) {
    throw RangeError.value(value, name, 'must be non-negative');
  }
}

bindings.sl_column_unit _toNativeColumnUnit(ColumnUnit unit) {
  return switch (unit) {
    ColumnUnit.utf8Bytes => bindings.sl_column_unit.SL_COL_UTF8_BYTES,
    ColumnUnit.utf8CodePoints => bindings.sl_column_unit.SL_COL_UTF8_CODEPOINTS,
    ColumnUnit.utf16CodeUnits =>
      bindings.sl_column_unit.SL_COL_UTF16_CODE_UNITS,
  };
}

bindings.sl_highlight_mode _toNativeHighlightMode(HighlightMode mode) {
  return switch (mode) {
    HighlightMode.exact => bindings.sl_highlight_mode.SL_HIGHLIGHT_EXACT,
    HighlightMode.approximate =>
      bindings.sl_highlight_mode.SL_HIGHLIGHT_APPROXIMATE,
  };
}

AdvanceStatus _fromNativeAdvanceStatus(bindings.sl_advance_status status) {
  return switch (status) {
    bindings.sl_advance_status.SL_ADVANCE_COMPLETE => AdvanceStatus.complete,
    bindings.sl_advance_status.SL_ADVANCE_BUDGET_EXCEEDED =>
      AdvanceStatus.budgetExceeded,
    bindings.sl_advance_status.SL_ADVANCE_CANCELLED => AdvanceStatus.cancelled,
  };
}

void _writeBudget(bindings.sl_budget_t target, Budget? budget) {
  if (budget == null) {
    target.max_lines = 0;
    target.max_bytes = 0;
    target.max_microseconds = 0;
    target.cancel_flag = ffi.nullptr;
    return;
  }
  _checkNonNegative(budget.maxLines, 'budget.maxLines');
  _checkNonNegative(budget.maxBytes, 'budget.maxBytes');
  _checkNonNegative(budget.maxMicroseconds, 'budget.maxMicroseconds');
  target.max_lines = budget.maxLines;
  target.max_bytes = budget.maxBytes;
  target.max_microseconds = budget.maxMicroseconds;
  target.cancel_flag = budget.cancelToken?._nativePointer ?? ffi.nullptr;
}

ffi.Pointer<bindings.sl_budget_t> _toNativeBudget(
  Budget? budget,
  ffi.Allocator allocator,
) {
  if (budget == null) {
    return ffi.nullptr;
  }
  final ptr = allocator<bindings.sl_budget_t>();
  _writeBudget(ptr.ref, budget);
  return ptr;
}

ffi.Pointer<bindings.sl_analyzer_config_t> _toNativeConfig(
  AnalyzerConfig config,
  ffi.Allocator allocator,
) {
  _checkNonNegative(config.maxLineBytes, 'config.maxLineBytes');
  _checkNonNegative(config.regexRetryLimit, 'config.regexRetryLimit');
  _checkNonNegative(config.approximateLookback, 'config.approximateLookback');
  final ptr = allocator<bindings.sl_analyzer_config_t>();
  ptr.ref.tab_size = config.tabSize;
  ptr.ref.max_line_bytes = config.maxLineBytes;
  ptr.ref.regex_retry_limit = config.regexRetryLimit;
  ptr.ref.approximate_lookback = config.approximateLookback;
  ptr.ref.enable_indent_guides = config.enableIndentGuides;
  ptr.ref.enable_bracket_pairs = config.enableBracketPairs;
  return ptr;
}

void _throwIfNativeError(bindings.sl_error code, String action) {
  if (code == bindings.sl_error.SL_OK) {
    return;
  }
  throw SweetLineException('$action failed', errorCode: code.value);
}

void _throwIfCompileError(
  bindings.sl_error code,
  bindings.sl_error_info_t errorInfo,
  String action,
) {
  if (code == bindings.sl_error.SL_OK) {
    return;
  }
  final message = _readFixedCharArray(errorInfo.message, 256);
  throw SyntaxCompileError(
    message.isEmpty ? '$action failed' : message,
    errorCode: code.value,
  );
}
