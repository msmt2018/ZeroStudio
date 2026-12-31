part of '../sweetline.dart';

/// Base exception thrown when a SweetLine native operation fails.
class SweetLineException implements Exception {
  /// Operation succeeded (`SL_OK`).
  static const int ok = 0;

  /// Null or invalid opaque native handle (`SL_ERR_INVALID_HANDLE`).
  static const int errInvalidHandle = 1;

  /// Null or invalid input argument (`SL_ERR_INVALID_ARG`).
  static const int errInvalidArg = 2;

  /// Requested syntax name or file route was not found (`SL_ERR_SYNTAX_NOT_FOUND`).
  static const int errSyntaxNotFound = 3;

  /// Caller-supplied output buffer was too small (`SL_ERR_BUFFER_TOO_SMALL`).
  static const int errBufferTooSmall = 4;

  /// Creates a SweetLine exception with a diagnostic [message] and optional [errorCode].
  SweetLineException(this.message, {this.errorCode});

  /// Human-readable diagnostic message.
  final String message;

  /// Native `sl_error_t` numeric code, if available.
  final int? errorCode;

  @override
  String toString() {
    if (errorCode == null) {
      return 'SweetLineException: $message';
    }
    return 'SweetLineException($errorCode): $message';
  }
}

/// Exception thrown when compiling a SweetLine syntax definition fails.
class SyntaxCompileError extends SweetLineException {
  /// Operation succeeded (`SL_OK`).
  static const int ok = 0;

  /// Null or invalid opaque native handle (`SL_ERR_INVALID_HANDLE`).
  static const int errInvalidHandle = 1;

  /// Null or invalid input argument (`SL_ERR_INVALID_ARG`).
  static const int errInvalidArg = 2;

  /// Requested syntax name or file route was not found (`SL_ERR_SYNTAX_NOT_FOUND`).
  static const int errSyntaxNotFound = 3;

  /// Caller-supplied output buffer was too small (`SL_ERR_BUFFER_TOO_SMALL`).
  static const int errBufferTooSmall = 4;

  /// Required JSON property is missing (`SL_ERR_JSON_PROPERTY_MISSED`).
  static const int errJsonPropertyMissed = -1;

  /// JSON property has an invalid type or value (`SL_ERR_JSON_PROPERTY_INVALID`).
  static const int errJsonPropertyInvalid = -2;

  /// Regular expression failed to compile (`SL_ERR_PATTERN_INVALID`).
  static const int errPatternInvalid = -3;

  /// State definition or import context is invalid (`SL_ERR_STATE_INVALID`).
  static const int errStateInvalid = -4;

  /// Input text is not valid JSON (`SL_ERR_JSON_INVALID`).
  static const int errJsonInvalid = -5;

  /// Syntax file path does not exist (`SL_ERR_FILE_NOT_EXISTS`).
  static const int errFileNotExists = -6;

  /// Syntax file is empty or unreadable (`SL_ERR_FILE_INVALID`).
  static const int errFileInvalid = -7;

  /// Imported syntax was not found in the engine (`SL_ERR_IMPORT_SYNTAX_NOT_FOUND`).
  static const int errImportSyntaxNotFound = -8;

  /// Referenced lexical state does not exist (`SL_ERR_STATE_REFERENCE_NOT_FOUND`).
  static const int errStateReferenceNotFound = -9;

  /// Referenced inline style is missing from `styles[]` (`SL_ERR_INLINE_STYLE_REF_NOT_FOUND`).
  static const int errInlineStyleRefNotFound = -10;

  /// Creates a syntax compilation error with a diagnostic [message] and native [errorCode].
  SyntaxCompileError(super.message, {required int super.errorCode});

  @override
  String toString() {
    if (errorCode == null) {
      return 'SyntaxCompileError: $message';
    }
    return 'SyntaxCompileError($errorCode): $message';
  }
}
