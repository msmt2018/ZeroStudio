#ifndef SWEETLINE_ENGINE_H
#define SWEETLINE_ENGINE_H

#include <cstdint>
#include <string_view>
#include "sweetline/analyzer.h"
#include "sweetline/document.h"
#include "sweetline/syntax.h"
#include "sweetline/types.h"

namespace NS_SWEETLINE {

  class EngineImpl;

  /// Grammar compiler, style registry, analyzer factory, and one-shot highlighting facade.
  /// Once grammars are compiled, Engine is read-only and safe to share concurrently across threads.
  class Engine {
  public:
    Engine();
    ~Engine();
    Engine(const Engine&) = delete;
    Engine& operator=(const Engine&) = delete;
    Engine(Engine&&) noexcept;
    Engine& operator=(Engine&&) noexcept;

    /// Define a compile-time macro evaluated by `#ifdef` directives in `importSyntax` rules.
    /// @param name Macro identifier.
    void defineMacro(const U8String& name);

    /// Remove a previously defined compile-time macro.
    /// @param name Macro identifier.
    void undefineMacro(const U8String& name);

    /// Check whether a compile-time macro is currently defined.
    /// @param name Macro identifier.
    /// @return True if defined.
    bool isMacroDefined(const U8String& name) const;

    /// Bind a style name (e.g. `"keyword"`) to a numeric style ID in the shared style table.
    /// @param name Style name referenced in syntax JSON rules.
    /// @param style_id Positive numeric ID emitted in Token::style_id.
    void registerStyle(const U8String& name, int32_t style_id);

    /// Look up the style name registered for @p style_id.
    /// @param style_id Numeric style ID.
    /// @return Registered style name, or `"default"` if unregistered.
    const U8String& styleName(int32_t style_id) const;

    /// Compile and register a syntax definition from JSON text.
    /// @param json UTF-8 JSON content of the syntax definition.
    /// @param inline_style True to compile embedded `styles[]` into Syntax::palette().
    /// @return Immutable compiled Syntax handle.
    /// @throws SyntaxCompileError on JSON, schema, regex, state, or style validation error.
    SharedPtr<const Syntax> compileJson(const U8String& json, bool inline_style = false);

    /// Compile and register a syntax definition from a JSON file on disk.
    /// @param path File system path to the JSON syntax file.
    /// @param inline_style True to compile embedded `styles[]` into Syntax::palette().
    /// @return Immutable compiled Syntax handle.
    /// @throws SyntaxCompileError on file I/O or compilation error.
    SharedPtr<const Syntax> compileFile(const U8String& path, bool inline_style = false);

    /// Look up a compiled syntax by exact syntax name.
    /// @param name Syntax name (e.g. `"cpp"`).
    /// @return Compiled Syntax, or nullptr if not found.
    SharedPtr<const Syntax> findSyntaxByName(const U8String& name) const;

    /// Resolve a compiled syntax by file path or base name.
    /// Precedence: exact `fileNames` > longest `fileSuffixes` > highest specificity `fileNamePatterns`.
    /// @param file_name Full path or base file name (e.g. `"src/main.cpp"`, `"CMakeLists.txt"`).
    /// @return Matching Syntax, or nullptr if no syntax matches.
    SharedPtr<const Syntax> findSyntaxByFileName(const U8String& file_name) const;

    /// Create a core incremental Analyzer bound to an explicit Syntax and external LineSource.
    /// @param syntax Compiled Syntax.
    /// @param source Zero-copy LineSource.
    /// @param config Optional runtime configuration.
    /// @return Newly created Analyzer, or nullptr if @p syntax or @p source is null.
    UniquePtr<Analyzer> createAnalyzer(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source,
                                       const AnalyzerConfig& config = {}) const;

    /// Create a core incremental Analyzer by syntax name.
    /// @param syntax_name Compiled syntax name.
    /// @param source Zero-copy LineSource.
    /// @param config Optional runtime configuration.
    /// @return Newly created Analyzer, or nullptr if the syntax was not found.
    UniquePtr<Analyzer> createAnalyzerByName(const U8String& syntax_name, SharedPtr<const LineSource> source,
                                             const AnalyzerConfig& config = {}) const;

    /// Create a core incremental Analyzer by routing @p file_name to a compiled syntax.
    /// @param file_name File path or base file name.
    /// @param source Zero-copy LineSource.
    /// @param config Optional runtime configuration.
    /// @return Newly created Analyzer, or nullptr if no matching syntax was found.
    UniquePtr<Analyzer> createAnalyzerByFileName(const U8String& file_name, SharedPtr<const LineSource> source,
                                                 const AnalyzerConfig& config = {}) const;

    /// Create a DocumentAnalyzer facade by routing `document->uri()` to a compiled syntax.
    /// @param document Shared in-memory Document.
    /// @param config Optional runtime configuration.
    /// @return Newly created DocumentAnalyzer, or nullptr if @p document is null or no syntax matches.
    UniquePtr<DocumentAnalyzer> createDocumentAnalyzer(SharedPtr<Document> document,
                                                       const AnalyzerConfig& config = {}) const;

    /// Create a DocumentAnalyzer facade using an explicit syntax name.
    /// @param syntax_name Compiled syntax name.
    /// @param document Shared in-memory Document.
    /// @param config Optional runtime configuration.
    /// @return Newly created DocumentAnalyzer, or nullptr if @p document is null or syntax was not found.
    UniquePtr<DocumentAnalyzer> createDocumentAnalyzerByName(const U8String& syntax_name, SharedPtr<Document> document,
                                                             const AnalyzerConfig& config = {}) const;

    /// Highlight raw UTF-8 text in a single call.
    /// @param syntax_or_file Syntax name (checked first) or file name for routing.
    /// @param text Raw UTF-8 source text.
    /// @param column_unit Column encoding for emitted tokens.
    /// @param config Optional runtime configuration.
    /// @return HighlightResult covering all lines (empty if syntax was not found).
    HighlightResult highlightText(const U8String& syntax_or_file, std::string_view text,
                                  ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                                  const AnalyzerConfig& config = {}) const;

    /// Highlight raw UTF-8 text into a caller-owned reusable HighlightResult buffer.
    /// @param syntax_or_file Syntax name (checked first) or file name for routing.
    /// @param text Raw UTF-8 source text.
    /// @param out Reusable output buffer cleared and populated with the result.
    /// @param column_unit Column encoding for emitted tokens.
    /// @param config Optional runtime configuration.
    void highlightText(const U8String& syntax_or_file, std::string_view text, HighlightResult& out,
                       ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS, const AnalyzerConfig& config = {}) const;

    /// Analyze a single line starting from @p start_state, appending tokens into @p out_tokens.
    /// @param syntax_or_file Syntax name (checked first) or file name for routing.
    /// @param line_text Single line UTF-8 content (excluding line endings).
    /// @param start_state Entry lexical state ID (0 for default state).
    /// @param out_tokens Token vector to append matched tokens onto.
    /// @param column_unit Column encoding for emitted tokens.
    /// @param config Optional runtime configuration.
    /// @return LineEntry containing token slice metadata, end_state, and flags.
    LineEntry analyzeLine(const U8String& syntax_or_file, std::string_view line_text, uint32_t start_state,
                          List<Token>& out_tokens, ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                          const AnalyzerConfig& config = {}) const;

    /// Compute indent guides for raw UTF-8 text in a single call.
    /// @param syntax_or_file Syntax name (checked first) or file name for routing.
    /// @param text Raw UTF-8 source text.
    /// @param config Optional runtime configuration.
    /// @return IndentGuideResult covering all lines (empty if syntax was not found).
    IndentGuideResult analyzeIndentGuides(const U8String& syntax_or_file, std::string_view text,
                                          const AnalyzerConfig& config = {}) const;

    /// Compute bracket pairs for raw UTF-8 text in a single call.
    /// @param syntax_or_file Syntax name (checked first) or file name for routing.
    /// @param text Raw UTF-8 source text.
    /// @param column_unit Column encoding for bracket ranges.
    /// @param config Optional runtime configuration.
    /// @return BracketResult covering all lines (empty if syntax was not found).
    BracketResult analyzeBracketPairs(const U8String& syntax_or_file, std::string_view text,
                                      ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                                      const AnalyzerConfig& config = {}) const;

  private:
    UniquePtr<EngineImpl> m_impl_;
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_ENGINE_H
