import Darwin
#if os(iOS)
import SweetLineCoreIOS
#elseif os(macOS)
import SweetLineCoreMacOS
#endif

/// Native error codes corresponding to `sl_error_t` in `c_sweetline.h`.
public enum SweetLineErrorCode: Int32, Sendable, Equatable {
    /// Operation succeeded.
    case ok = 0
    /// Null or invalid opaque handle.
    case invalidHandle = 1
    /// Null or invalid input argument.
    case invalidArgument = 2
    /// Requested syntax name or file route was not found in the engine.
    case syntaxNotFound = 3
    /// Caller-supplied output buffer is too small.
    case bufferTooSmall = 4
    /// Required JSON property is missing during syntax compilation.
    case jsonPropertyMissed = -1
    /// JSON property has an invalid type or value.
    case jsonPropertyInvalid = -2
    /// Regular expression failed to compile.
    case patternInvalid = -3
    /// State definition or import context is invalid.
    case stateInvalid = -4
    /// Input text is not valid JSON.
    case jsonInvalid = -5
    /// Syntax file path does not exist.
    case fileNotExists = -6
    /// Syntax file is empty or unreadable.
    case fileInvalid = -7
    /// Imported syntax was not found in the engine.
    case importSyntaxNotFound = -8
    /// Referenced lexical state does not exist.
    case stateReferenceNotFound = -9
    /// Referenced inline style is missing from `styles[]`.
    case inlineStyleReferenceNotFound = -10
}

/// Errors thrown by SweetLine runtime operations.
public enum SweetLineError: Error, Sendable, Equatable, CustomStringConvertible {
    /// A native C API function returned a non-zero error code.
    case nativeError(code: Int32, action: String)
    /// A native C API factory returned a null handle.
    case nullHandle(action: String)
    /// The requested syntax name or file route was not found in the engine.
    case syntaxNotFound(String)
    /// An invalid argument was passed to a SweetLine API.
    case invalidArgument(String)
    /// An operation was attempted on a closed SweetLine object.
    case closedObject(String)
    /// A native output buffer did not match the expected binary layout.
    case invalidNativeBuffer(String)

    /// Human-readable error description.
    public var description: String {
        switch self {
        case let .nativeError(code, action):
            return "\(action) failed with native error code \(code)."
        case let .nullHandle(action):
            return "\(action) returned a null native handle."
        case let .syntaxNotFound(target):
            return "Syntax not found: \(target)."
        case let .invalidArgument(detail):
            return "Invalid argument: \(detail)."
        case let .closedObject(name):
            return "\(name) is already closed."
        case let .invalidNativeBuffer(message):
            return message
        }
    }
}

/// Error thrown when compiling a syntax definition from JSON text or a file fails.
public struct SyntaxCompileError: Error, Sendable, Equatable, CustomStringConvertible {
    /// Operation succeeded.
    public static let ok: Int32 = SweetLineErrorCode.ok.rawValue
    /// Null or invalid opaque handle.
    public static let invalidHandle: Int32 = SweetLineErrorCode.invalidHandle.rawValue
    /// Null or invalid input argument.
    public static let invalidArgument: Int32 = SweetLineErrorCode.invalidArgument.rawValue
    /// Requested syntax name or file route was not found.
    public static let syntaxNotFound: Int32 = SweetLineErrorCode.syntaxNotFound.rawValue
    /// Caller-supplied output buffer is too small.
    public static let bufferTooSmall: Int32 = SweetLineErrorCode.bufferTooSmall.rawValue
    /// Required JSON property is missing.
    public static let jsonPropertyMissed: Int32 = SweetLineErrorCode.jsonPropertyMissed.rawValue
    /// JSON property has an invalid type or value.
    public static let jsonPropertyInvalid: Int32 = SweetLineErrorCode.jsonPropertyInvalid.rawValue
    /// Regular expression failed to compile.
    public static let patternInvalid: Int32 = SweetLineErrorCode.patternInvalid.rawValue
    /// State definition or import context is invalid.
    public static let stateInvalid: Int32 = SweetLineErrorCode.stateInvalid.rawValue
    /// Input text is not valid JSON.
    public static let jsonInvalid: Int32 = SweetLineErrorCode.jsonInvalid.rawValue
    /// Syntax file path does not exist.
    public static let fileNotExists: Int32 = SweetLineErrorCode.fileNotExists.rawValue
    /// Syntax file is empty or unreadable.
    public static let fileInvalid: Int32 = SweetLineErrorCode.fileInvalid.rawValue
    /// Imported syntax was not found in the engine.
    public static let importSyntaxNotFound: Int32 = SweetLineErrorCode.importSyntaxNotFound.rawValue
    /// Referenced lexical state does not exist.
    public static let stateReferenceNotFound: Int32 = SweetLineErrorCode.stateReferenceNotFound.rawValue
    /// Referenced inline style is missing from `styles[]`.
    public static let inlineStyleReferenceNotFound: Int32 = SweetLineErrorCode.inlineStyleReferenceNotFound.rawValue

    /// Native `sl_error_t` code describing the compilation failure.
    public let code: Int32
    /// Diagnostic message emitted by the syntax compiler.
    public let message: String

    /// Typed representation of `code`, if it matches a known `SweetLineErrorCode`.
    public var errorCode: SweetLineErrorCode? {
        SweetLineErrorCode(rawValue: code)
    }

    /// Creates a syntax compilation error with a native error code and message.
    public init(code: Int32, message: String) {
        self.code = code
        self.message = message
    }

    /// Human-readable diagnostic description.
    public var description: String {
        if message.isEmpty {
            return "Syntax compile failed with native error code \(code)."
        }
        return message
    }
}

internal enum NativeErrorBridge {
    static func throwIfError(_ code: sl_error_t, action: String, syntaxTarget: String? = nil) throws {
        guard code != SL_OK else { return }
        if code == SL_ERR_SYNTAX_NOT_FOUND, let syntaxTarget {
            throw SweetLineError.syntaxNotFound(syntaxTarget)
        }
        if code == SL_ERR_INVALID_ARG {
            throw SweetLineError.invalidArgument(action)
        }
        throw SweetLineError.nativeError(code: Int32(code.rawValue), action: action)
    }

    static func throwIfCompileError(_ code: sl_error_t, info: sl_error_info_t, action: String) throws {
        guard code != SL_OK else { return }
        let rawCode = Int32(code.rawValue)
        let message = extractMessage(from: info)
        if rawCode < 0 {
            throw SyntaxCompileError(code: rawCode, message: message.isEmpty ? "\(action) failed" : message)
        }
        try throwIfError(code, action: action)
    }

    static func extractMessage(from info: sl_error_info_t) -> String {
        withUnsafeBytes(of: info.message) { rawBuffer in
            let chars = rawBuffer.bindMemory(to: CChar.self)
            guard let base = chars.baseAddress else { return "" }
            let length = strnlen(base, chars.count)
            guard length > 0 else { return "" }
            let bytes = UnsafeRawBufferPointer(start: base, count: length)
            return String(decoding: bytes, as: UTF8.self)
        }
    }
}
