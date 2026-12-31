#ifndef SWEETLINE_SYNTAX_H
#define SWEETLINE_SYNTAX_H

#include <exception>
#include "sweetline/types.h"

namespace NS_SWEETLINE {

  /// Exception thrown when compiling a syntax JSON definition fails.
  class SyntaxCompileError : public std::exception {
  public:
    /// Required JSON property is missing.
    static constexpr int ERR_JSON_PROPERTY_MISSED = -1;
    /// JSON property has an invalid type or value.
    static constexpr int ERR_JSON_PROPERTY_INVALID = -2;
    /// Regular expression failed to compile.
    static constexpr int ERR_PATTERN_INVALID = -3;
    /// State definition or import context is invalid.
    static constexpr int ERR_STATE_INVALID = -4;
    /// Input text is not valid JSON.
    static constexpr int ERR_JSON_INVALID = -5;
    /// Syntax file path does not exist.
    static constexpr int ERR_FILE_NOT_EXISTS = -6;
    /// Syntax file could not be read or is empty.
    static constexpr int ERR_FILE_INVALID = -7;
    /// Syntax referenced by `importSyntax` has not been compiled in the Engine.
    static constexpr int ERR_IMPORT_SYNTAX_NOT_FOUND = -8;
    /// Target state referenced by `state`, `push`, `subState`, or `onLineEndState` does not exist.
    static constexpr int ERR_STATE_REFERENCE_NOT_FOUND = -9;
    /// Inline style name referenced by a token rule is missing from top-level `styles[]`.
    static constexpr int ERR_INLINE_STYLE_REFERENCE_NOT_FOUND = -10;

    /// Construct an error with only an error code.
    /// @param err_code One of the `ERR_*` error constants.
    explicit SyntaxCompileError(int err_code);

    /// Construct an error with a code and descriptive message.
    /// @param err_code One of the `ERR_*` error constants.
    /// @param message Human-readable diagnostic message.
    SyntaxCompileError(int err_code, const U8String& message);

    /// Construct an error with a code and C-string diagnostic message.
    /// @param err_code One of the `ERR_*` error constants.
    /// @param message Null-terminated diagnostic message.
    SyntaxCompileError(int err_code, const char* message);

    /// @return Null-terminated error category string.
    const char* what() const noexcept override;
    /// @return Detailed diagnostic message describing the compilation failure.
    const U8String& message() const noexcept;
    /// @return Numeric `ERR_*` error code.
    int code() const noexcept;

  private:
    int m_err_code_;
    U8String m_message_;
  };

  struct SyntaxRule;
  struct SyntaxAccessor;

  /// Immutable, thread-safe compiled syntax definition produced by Engine.
  /// Can be shared concurrently across multiple Analyzer instances on different threads.
  class Syntax {
  public:
    ~Syntax();
    Syntax(const Syntax&) = delete;
    Syntax& operator=(const Syntax&) = delete;
    Syntax(Syntax&&) = delete;
    Syntax& operator=(Syntax&&) = delete;

    /// @return Syntax identifier (e.g. `"cpp"`, `"python"`).
    const U8String& name() const;

    /// @return Set of exact base file names matched by this syntax (e.g. `"CMakeLists.txt"`).
    const HashSet<U8String>& fileNames() const;

    /// @return Set of file suffixes matched by this syntax (e.g. `".cpp"`, `".hpp"`).
    const HashSet<U8String>& fileSuffixes() const;

    /// @return List of regular expression file name patterns matched by this syntax.
    const List<U8String>& fileNamePatterns() const;

    /// @return Static style palette mapping style IDs to names and optional inline styles.
    const StylePalette& palette() const;

    /// @return True if this syntax was compiled in inline-style mode.
    bool hasInlineStyles() const;

    /// @return True if this syntax uses PDA stack transitions (`pushState`, `popState`, or multi-line `delimited`).
    bool hasPdaTransitions() const;

    /// @return True if the compiled syntax contains the `"default"` entry state.
    bool hasDefaultState() const;

  private:
    Syntax(SharedPtr<SyntaxRule> rule, StylePalette palette);

    SharedPtr<SyntaxRule> m_rule_;
    StylePalette m_palette_;

    friend struct SyntaxAccessor;
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_SYNTAX_H
