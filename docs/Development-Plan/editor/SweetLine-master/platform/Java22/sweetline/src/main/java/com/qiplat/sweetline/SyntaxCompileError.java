package com.qiplat.sweetline;

/**
 * Unchecked exception thrown when syntax definition compilation fails.
 * Error codes correspond directly to {@code sl_error_t} in {@code c_sweetline.h}.
 */
public class SyntaxCompileError extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Null or invalid opaque handle. */
    public static final int ERR_INVALID_HANDLE = 1;
    /** Null or invalid input argument. */
    public static final int ERR_INVALID_ARG = 2;
    /** Requested syntax name or file route was not found. */
    public static final int ERR_SYNTAX_NOT_FOUND = 3;
    /** Caller-supplied output buffer is too small. */
    public static final int ERR_BUFFER_TOO_SMALL = 4;

    /** Required JSON property is missing during syntax compilation. */
    public static final int ERR_JSON_PROPERTY_MISSED = -1;
    /** JSON property has an invalid type or value. */
    public static final int ERR_JSON_PROPERTY_INVALID = -2;
    /** Regular expression failed to compile. */
    public static final int ERR_PATTERN_INVALID = -3;
    /** State definition or import context is invalid. */
    public static final int ERR_STATE_INVALID = -4;
    /** Input text is not valid JSON. */
    public static final int ERR_JSON_INVALID = -5;
    /** Syntax file path does not exist. */
    public static final int ERR_FILE_NOT_EXISTS = -6;
    /** Syntax file is empty or unreadable. */
    public static final int ERR_FILE_INVALID = -7;
    /** Imported syntax was not found in the engine. */
    public static final int ERR_IMPORT_SYNTAX_NOT_FOUND = -8;
    /** Referenced lexical state does not exist. */
    public static final int ERR_STATE_REFERENCE_NOT_FOUND = -9;
    /** Referenced inline style is missing from {@code styles[]}. */
    public static final int ERR_INLINE_STYLE_REF_NOT_FOUND = -10;

    private final int errorCode;

    /**
     * Constructs a new {@link SyntaxCompileError} with the native error code and message.
     *
     * @param errorCode native {@code sl_error_t} error code
     * @param message   diagnostic message from the compiler
     */
    public SyntaxCompileError(int errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * Returns the native {@code sl_error_t} error code.
     */
    public int errorCode() {
        return errorCode;
    }
}
