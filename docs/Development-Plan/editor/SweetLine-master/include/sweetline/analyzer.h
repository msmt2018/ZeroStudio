#ifndef SWEETLINE_ANALYZER_H
#define SWEETLINE_ANALYZER_H

#include <cstddef>
#include <cstdint>
#include <string_view>
#include "sweetline/document.h"
#include "sweetline/syntax.h"
#include "sweetline/types.h"

namespace NS_SWEETLINE {

  class AnalyzerImpl;
  struct AnalyzerAccessor;

  /// Core incremental document analyzer bound to an immutable Syntax and a zero-copy LineSource.
  /// Caches only compact lexical end-states (4 bytes/line) and a Dyck Monoid B-Tree, generating tokens on demand.
  class Analyzer {
  public:
    /// Construct an incremental analyzer for a compiled syntax and line source.
    /// @param syntax Compiled Syntax produced by Engine.
    /// @param source Zero-copy LineSource providing document lines.
    /// @param config Optional runtime configuration (tab size, truncation cap, feature toggles).
    Analyzer(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source, const AnalyzerConfig& config = {});
    ~Analyzer();
    Analyzer(const Analyzer&) = delete;
    Analyzer& operator=(const Analyzer&) = delete;
    Analyzer(Analyzer&&) noexcept;
    Analyzer& operator=(Analyzer&&) noexcept;

    /// Notify the analyzer of a batch of line edits after the host has updated its LineSource,
    /// then run an optional bounded local convergence pass to reuse untouched trailing states.
    /// @param edits Pointer to an array of LineEdit records.
    /// @param count Number of elements in @p edits.
    /// @param local_budget Budget for immediate local convergence checking (pass `{}` to defer all advancement).
    /// @return EditResult containing convergence status, dirty line range, and updated frontier.
    EditResult applyEdits(const LineEdit* edits, size_t count, const Budget& local_budget = {16, 0, 150, nullptr});

    /// Convenience overload for applying a single line edit.
    /// @param edit Single LineEdit record.
    /// @param local_budget Budget for immediate local convergence checking.
    /// @return EditResult containing convergence status, dirty line range, and updated frontier.
    EditResult applyEdit(const LineEdit& edit, const Budget& local_budget = {16, 0, 150, nullptr}) {
      return applyEdits(&edit, 1, local_budget);
    }

    /// Incrementally advance the exact lexical state frontier through @p target_line (inclusive) within @p budget.
    /// @param target_line Zero-based inclusive target line index.
    /// @param budget Time, line, byte, and cancellation constraints (default unlimited).
    /// @return AdvanceResult reporting completion status, new frontier, and any state changes.
    AdvanceResult advanceHighlight(uint32_t target_line, const Budget& budget = {});

    /// Incrementally advance the structural Dyck B-Tree (brackets & scopes) through @p target_line within @p budget.
    /// @param target_line Zero-based inclusive target line index.
    /// @param budget Time, line, byte, and cancellation constraints (default unlimited).
    /// @return AdvanceResult reporting completion status and new structural frontier.
    AdvanceResult advanceStructure(uint32_t target_line, const Budget& budget = {});

    /// Generate highlight tokens for `[start_line, start_line + line_count)` into a caller-owned HighlightResult.
    /// Reusing @p out across frames avoids heap allocations.
    /// @param start_line Zero-based first line of the queried viewport.
    /// @param line_count Number of lines to highlight.
    /// @param out Reusable output buffer receiving line entries and flat tokens.
    /// @param options Column unit, exact/approximate mode, and advancement budget.
    void queryHighlight(uint32_t start_line, uint32_t line_count, HighlightResult& out,
                        const HighlightQueryOptions& options = {});

    /// Compute visible indent guides for `[start_line, start_line + line_count)`.
    /// @param start_line Zero-based first line of the queried viewport.
    /// @param line_count Number of lines to inspect.
    /// @param out Output structure receiving guide lines and per-line scope states.
    /// @param budget Time/line/cancellation budget for advancing unsummarized regions.
    void queryIndentGuides(uint32_t start_line, uint32_t line_count, IndentGuideResult& out,
                           const Budget& budget = {});

    /// Compute bracket pairs for `[start_line, start_line + line_count)` with arbitrary-distance partner resolution.
    /// @param start_line Zero-based first line of the queried viewport.
    /// @param line_count Number of lines to inspect.
    /// @param out Output structure receiving per-line bracket tokens.
    /// @param column_unit Column encoding for bracket ranges and partner ranges.
    /// @param budget Time/line/cancellation budget; stopping before EOF marks unresolved opens as UNKNOWN.
    void queryBracketPairs(uint32_t start_line, uint32_t line_count, BracketResult& out,
                           ColumnUnit column_unit = ColumnUnit::UTF8_BYTES, const Budget& budget = {});

    /// Find the matching partner for the bracket at `(line, col)` in O(log N) over arbitrary distances.
    /// @param line Zero-based line index of the cursor/bracket.
    /// @param col Zero-based column offset in @p column_unit.
    /// @param out_self Receives the range of the bracket at `(line, col)` on success.
    /// @param out_partner Receives the range of the matching partner bracket on success.
    /// @param column_unit Column encoding of @p col and output ranges.
    /// @param budget Time/line/cancellation budget for any unsummarized leaves along the search path.
    /// @return True if `(line, col)` sits on a matched bracket and outputs were populated; false otherwise.
    bool findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                             ColumnUnit column_unit = ColumnUnit::UTF8_BYTES, const Budget& budget = {});

    /// @return Exclusive line index through which exact lexical states are valid.
    uint32_t highlightFrontier() const;

    /// @return Exclusive line index through which the structural Dyck B-Tree is valid.
    uint32_t structureFrontier() const;

    /// @return Compiled Syntax bound to this analyzer.
    SharedPtr<const Syntax> syntax() const;

    /// @return LineSource bound to this analyzer.
    SharedPtr<const LineSource> lineSource() const;

    /// @return Active AnalyzerConfig.
    const AnalyzerConfig& config() const;

  private:
    UniquePtr<AnalyzerImpl> m_impl_;

    friend struct AnalyzerAccessor;
  };

  /// Synchronous high-level facade combining an in-memory Document with an incremental Analyzer.
  /// Ideal for applications that do not maintain an external PieceTree buffer.
  class DocumentAnalyzer {
  public:
    /// Construct a DocumentAnalyzer wrapping @p document.
    /// @param syntax Compiled Syntax produced by Engine.
    /// @param document Shared Document instance owned/edited through this facade.
    /// @param config Optional runtime configuration.
    DocumentAnalyzer(SharedPtr<const Syntax> syntax, SharedPtr<Document> document, const AnalyzerConfig& config = {});

    /// Highlight the entire document synchronously.
    /// @param column_unit Column encoding for emitted tokens (defaults to UTF8_CODEPOINTS).
    /// @return HighlightResult covering all document lines.
    HighlightResult analyze(ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

    /// Highlight a specific line range.
    /// @param range Line range to highlight.
    /// @param column_unit Column encoding for emitted tokens.
    /// @param mode Exact or approximate mode when range is ahead of frontier.
    /// @return HighlightResult for @p range.
    HighlightResult analyzeRange(LineRange range, ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                                 HighlightMode mode = HighlightMode::EXACT);

    /// Patch the underlying Document and return the updated full-document highlight.
    /// @param range Half-open text range to replace.
    /// @param new_text Replacement UTF-8 text.
    /// @param column_unit Column encoding for @p range and emitted tokens.
    /// @return Updated HighlightResult covering all lines.
    HighlightResult patchAndAnalyze(const Range& range, std::string_view new_text,
                                    ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

    /// Patch the underlying Document and return the updated highlight for @p visible_range.
    /// @param range Half-open text range to replace.
    /// @param new_text Replacement UTF-8 text.
    /// @param visible_range Visible viewport range to highlight after patching.
    /// @param column_unit Column encoding for @p range and emitted tokens.
    /// @return Updated HighlightResult for @p visible_range.
    HighlightResult patchAndAnalyzeRange(const Range& range, std::string_view new_text, LineRange visible_range,
                                         ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

    /// Compute indent guides for the entire document.
    /// @return IndentGuideResult covering all lines.
    IndentGuideResult analyzeIndentGuides();

    /// Compute indent guides for a specific line range.
    /// @param range Visible line range to analyze.
    /// @return IndentGuideResult for @p range.
    IndentGuideResult analyzeIndentGuides(LineRange range);

    /// Compute bracket pairs for the entire document.
    /// @param column_unit Column encoding for bracket ranges.
    /// @return BracketResult covering all lines.
    BracketResult analyzeBracketPairs(ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

    /// Compute bracket pairs for a specific line range.
    /// @param range Visible line range to analyze.
    /// @param column_unit Column encoding for bracket ranges.
    /// @param budget Optional budget limiting forward partner search (default unlimited).
    /// @return BracketResult for @p range.
    BracketResult analyzeBracketPairs(LineRange range, ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS,
                                      const Budget& budget = {});

    /// Find the matching partner bracket at `(line, col)`.
    /// @param line Zero-based line index.
    /// @param col Zero-based column offset in @p column_unit.
    /// @param out_self Receives the bracket range at `(line, col)` on success.
    /// @param out_partner Receives the matching partner bracket range on success.
    /// @param column_unit Column encoding of @p col and output ranges.
    /// @return True if a matched bracket exists at `(line, col)`.
    bool findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                             ColumnUnit column_unit = ColumnUnit::UTF8_CODEPOINTS);

    /// @return Mutable reference to the underlying incremental Analyzer.
    Analyzer& core() { return m_analyzer_; }
    /// @return Const reference to the underlying incremental Analyzer.
    const Analyzer& core() const { return m_analyzer_; }

    /// @return Mutable reference to the underlying Document.
    Document& document() { return *m_document_; }
    /// @return Const reference to the underlying Document.
    const Document& document() const { return *m_document_; }
    /// @return Shared pointer to the underlying Document.
    SharedPtr<Document> documentPtr() const { return m_document_; }

    /// @return Compiled Syntax bound to this analyzer.
    SharedPtr<const Syntax> syntax() const { return m_analyzer_.syntax(); }

  private:
    SharedPtr<Document> m_document_;
    Analyzer m_analyzer_;
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_ANALYZER_H
