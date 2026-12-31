package com.qiplat.sweetline;

/**
 * Runtime exception thrown when compiling a syntax JSON definition fails.
 */
public class SyntaxCompileError extends RuntimeException {
    /** Required JSON property is missing. */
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
    /** Syntax file could not be read or is empty. */
    public static final int ERR_FILE_INVALID = -7;
    /** Syntax referenced by {@code importSyntax} has not been compiled in the {@link Engine}. */
    public static final int ERR_IMPORT_SYNTAX_NOT_FOUND = -8;
    /** Target state referenced by a rule does not exist. */
    public static final int ERR_STATE_REFERENCE_NOT_FOUND = -9;
    /** Inline style name referenced by a token rule is missing from top-level {@code styles[]}. */
    public static final int ERR_INLINE_STYLE_REFERENCE_NOT_FOUND = -10;

    /** Numeric {@code ERR_*} error code matching native {@code sweetline::SyntaxCompileError::code()}. */
    public final int errorCode;

    /**
     * Construct a syntax compilation error.
     *
     * @param errorCode One of the {@code ERR_*} constants.
     * @param message Human-readable diagnostic message.
     */
    public SyntaxCompileError(int errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * @return Numeric {@code ERR_*} error code.
     */
    public int getErrorCode() {
        return errorCode;
    }
}
