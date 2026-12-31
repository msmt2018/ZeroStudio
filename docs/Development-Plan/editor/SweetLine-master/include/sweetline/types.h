#ifndef SWEETLINE_TYPES_H
#define SWEETLINE_TYPES_H

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <string_view>
#include "sweetline/macro.h"

namespace NS_SWEETLINE {

  /// Column coordinate encoding used for tokens, brackets, and document edits.
  enum class ColumnUnit : uint8_t {
    /// UTF-8 byte offset within the line (zero-cost O(1) conversion).
    UTF8_BYTES = 0,
    /// Unicode scalar value (UTF-8 code point) offset.
    UTF8_CODEPOINTS = 1,
    /// UTF-16 code unit offset (BMP characters count as 1, supplementary/Emoji characters count as 2).
    UTF16_CODE_UNITS = 2
  };

  /// Line ending style stored for each document line.
  enum class LineEnding : uint8_t {
    /// No line ending (typically the final line of a document).
    NONE = 0,
    /// Unix line feed (`\n`).
    LF = 1,
    /// Windows carriage return + line feed (`\r\n`).
    CRLF = 2,
    /// Legacy Mac carriage return (`\r`).
    CR = 3
  };

  /// Zero-based (line, column) position within a document.
  struct Position {
    /// Zero-based line index.
    uint32_t line {0};
    /// Zero-based column offset within the line (unit determined by caller/query).
    uint32_t column {0};

    /// Lexicographical comparison by line, then column.
    /// @param other Position to compare against.
    /// @return True if this position strictly precedes @p other.
    bool operator<(const Position& other) const {
      if (line != other.line) return line < other.line;
      return column < other.column;
    }

    /// Equality comparison.
    /// @param other Position to compare against.
    /// @return True if both line and column are equal.
    bool operator==(const Position& other) const {
      return line == other.line && column == other.column;
    }

    /// Inequality comparison.
    /// @param other Position to compare against.
    /// @return True if line or column differs.
    bool operator!=(const Position& other) const {
      return !(*this == other);
    }
  };

  /// Text range defined by start and end positions.
  struct Range {
    /// Inclusive start position.
    Position start;
    /// End position (exclusive for half-open ranges such as patches and tokens).
    Position end;

    /// Equality comparison.
    /// @param other Range to compare against.
    /// @return True if both start and end positions match.
    bool operator==(const Range& other) const {
      return start == other.start && end == other.end;
    }

    /// Inequality comparison.
    /// @param other Range to compare against.
    /// @return True if start or end differs.
    bool operator!=(const Range& other) const {
      return !(*this == other);
    }

    /// Check whether a position falls within [start, end].
    /// @param pos Position to test.
    /// @return True if @p pos is between start and end (inclusive).
    bool contains(const Position& pos) const {
      return !(pos < start) && (pos < end || pos == end);
    }
  };

  /// Zero-based line range `[start_line, start_line + line_count)`.
  struct LineRange {
    /// Zero-based index of the first line.
    uint32_t start_line {0};
    /// Number of lines in the range.
    uint32_t line_count {0};
  };

  /// Lightweight line-topology edit descriptor passed after the host mutates its text storage.
  struct LineEdit {
    /// Inclusive zero-based index of the first affected line.
    uint32_t start_line {0};
    /// Inclusive zero-based index of the last affected line before the edit.
    uint32_t old_end_line {0};
    /// Inclusive zero-based index of the last affected line after the edit.
    uint32_t new_end_line {0};
  };

  /// Bold font flag for Style::flags.
  inline constexpr uint16_t kStyleBold = 1U << 0;
  /// Italic font flag for Style::flags.
  inline constexpr uint16_t kStyleItalic = 1U << 1;
  /// Strikethrough font flag for Style::flags.
  inline constexpr uint16_t kStyleStrikeThrough = 1U << 2;

  /// Static visual style definition (ARGB colors and font flags).
  struct Style {
    /// Foreground color in 0xAARRGGBB format (0 means unspecified).
    int32_t foreground {0};
    /// Background color in 0xAARRGGBB format (0 means unspecified).
    int32_t background {0};
    /// Bitmask of kStyleBold, kStyleItalic, and kStyleStrikeThrough.
    uint16_t flags {0};
    /// Reserved padding for 12-byte alignment.
    uint16_t reserved {0};

    /// @return True if the bold flag is set.
    bool isBold() const { return (flags & kStyleBold) != 0; }
    /// @return True if the italic flag is set.
    bool isItalic() const { return (flags & kStyleItalic) != 0; }
    /// @return True if the strikethrough flag is set.
    bool isStrikethrough() const { return (flags & kStyleStrikeThrough) != 0; }
  };

  /// Static style table attached to a compiled Syntax.
  struct StylePalette {
    /// Style names indexed by style_id (index 0 is always "default").
    List<U8String> names;
    /// Inline style definitions indexed by style_id when has_inline_styles is true.
    List<Style> styles;
    /// True if this syntax was compiled with inline styles enabled.
    bool has_inline_styles {false};

    /// Look up the style name for a given style ID.
    /// @param style_id Style identifier emitted in Token::style_id.
    /// @return Registered style name, or "default" if out of range.
    const U8String& styleName(int32_t style_id) const {
      static const U8String kDefaultName = "default";
      if (style_id >= 0 && static_cast<size_t>(style_id) < names.size()) {
        return names[static_cast<size_t>(style_id)];
      }
      return kDefaultName;
    }

    /// Look up the inline Style for a given style ID.
    /// @param style_id Style identifier emitted in Token::style_id.
    /// @return Inline Style definition, or a zero-initialized Style if unavailable.
    Style style(int32_t style_id) const {
      if (has_inline_styles && style_id >= 0 && static_cast<size_t>(style_id) < styles.size()) {
        return styles[static_cast<size_t>(style_id)];
      }
      return {};
    }
  };

  /// Compact 12-byte highlight token span within a single line.
  struct Token {
    /// Starting column offset within the line (in the requested ColumnUnit).
    uint32_t start {0};
    /// Token length within the line (in the requested ColumnUnit).
    uint32_t length {0};
    /// Style ID (0 means unstyled; non-zero indexes into Syntax::palette() or host theme).
    uint16_t style_id {0};
    /// Reserved bit flags.
    uint16_t flags {0};

    /// Equality comparison.
    /// @param other Token to compare against.
    /// @return True if all fields match.
    bool operator==(const Token& other) const {
      return start == other.start && length == other.length
        && style_id == other.style_id && flags == other.flags;
    }

    /// Inequality comparison.
    /// @param other Token to compare against.
    /// @return True if any field differs.
    bool operator!=(const Token& other) const {
      return !(*this == other);
    }
  };
  static_assert(sizeof(Token) == 12, "Token must be 12 bytes");

  /// LineEntry::flags bit indicating the line exceeded AnalyzerConfig::max_line_bytes and was truncated.
  inline constexpr uint8_t kLineFlagTruncated = 1U << 0;

  /// Per-line index metadata stored inside HighlightResult.
  struct LineEntry {
    /// Starting index into HighlightResult::tokens for this line.
    uint32_t token_offset {0};
    /// Number of contiguous tokens belonging to this line.
    uint32_t token_count {0};
    /// Interned lexical state/stack ID at the end of this line.
    uint32_t end_state {0};
    /// Bitmask of line flags (such as kLineFlagTruncated).
    uint8_t flags {0};

    /// @return True if highlighting on this line was truncated by max_line_bytes.
    bool isTruncated() const { return (flags & kLineFlagTruncated) != 0; }
  };

  /// Completion status of a budgeted or cancellable incremental analysis call.
  enum class AdvanceStatus : uint8_t {
    /// Requested target was fully analyzed.
    COMPLETE = 0,
    /// Stopped early because line, byte, or time budget was exhausted.
    BUDGET_EXCEEDED = 1,
    /// Stopped early because the cooperative cancellation flag was set.
    CANCELLED = 2
  };

  /// Highlight accuracy mode when querying a viewport beyond the exact lexical frontier.
  enum class HighlightMode : uint8_t {
    /// Strictly advance the exact lexical frontier through the viewport end (subject to budget).
    EXACT = 0,
    /// Immediately approximate via local lookback if the exact frontier is behind.
    APPROXIMATE = 1
  };

  /// Cooperative time, line, and byte budget with an optional cancellation token.
  struct Budget {
    /// Maximum number of lines to process (0 means unlimited).
    uint32_t max_lines {0};
    /// Maximum number of UTF-8 bytes to process (0 means unlimited).
    uint32_t max_bytes {0};
    /// Maximum wall-clock duration in microseconds (0 means unlimited).
    uint64_t max_microseconds {0};
    /// Optional atomic cancellation flag polled periodically; non-null and true stops work.
    const std::atomic<bool>* cancel {nullptr};
  };

  /// Runtime configuration for Analyzer and DocumentAnalyzer.
  struct AnalyzerConfig {
    /// Visual tab width in columns for indent guide calculations.
    int32_t tab_size {4};
    /// Per-line safety truncation threshold in UTF-8 bytes (0 disables truncation).
    uint32_t max_line_bytes {16384};
    /// Oniguruma per-match backtracking retry limit (0 uses library default).
    uint64_t regex_retry_limit {100000};
    /// Number of preceding lines scanned when approximating unreached viewports.
    uint32_t approximate_lookback {64};
    /// Enable structural indent guide analysis.
    bool enable_indent_guides {true};
    /// Enable structural bracket pair analysis.
    bool enable_bracket_pairs {true};
  };

  /// Query options passed to Analyzer::queryHighlight.
  struct HighlightQueryOptions {
    /// Column unit used for emitted Token::start and Token::length.
    ColumnUnit column_unit {ColumnUnit::UTF8_BYTES};
    /// Exact vs. approximate fallback behavior when viewport is ahead of exact frontier.
    HighlightMode mode {HighlightMode::APPROXIMATE};
    /// Time/line/byte budget and cancellation token for state advancement.
    Budget budget {};
  };

  /// Summary returned from Analyzer::applyEdits.
  struct EditResult {
    /// True if lexical state converged back into the cached reusable tail or reached EOF.
    bool converged {false};
    /// Zero-based first line whose highlight may have changed.
    uint32_t dirty_start_line {0};
    /// Number of lines whose highlight may have changed.
    uint32_t dirty_line_count {0};
    /// Current exact lexical frontier (exclusive line index).
    uint32_t exact_frontier_line {0};
  };

  /// Progress summary returned from Analyzer::advanceHighlight and Analyzer::advanceStructure.
  struct AdvanceResult {
    /// Completion status (COMPLETE, BUDGET_EXCEEDED, or CANCELLED).
    AdvanceStatus status {AdvanceStatus::COMPLETE};
    /// New exact frontier (exclusive line index).
    uint32_t exact_frontier_line {0};
    /// Number of lines processed during this call.
    uint32_t processed_lines {0};
    /// True if any previously cached line state changed during advancement.
    bool has_state_change {false};
    /// First line whose cached state changed (valid when has_state_change is true).
    uint32_t changed_start_line {0};
    /// Number of lines in the changed state span (valid when has_state_change is true).
    uint32_t changed_line_count {0};
  };

  /// Flat reusable highlight output buffer designed for zero-allocation viewport rendering.
  struct HighlightResult {
    /// Zero-based starting line index represented by lines[0].
    uint32_t start_line {0};
    /// Total line count of the document at query time.
    uint32_t total_line_count {0};
    /// Exact lexical state frontier (exclusive) at query completion.
    uint32_t exact_frontier_line {0};
    /// Column encoding used by all tokens in this result.
    ColumnUnit column_unit {ColumnUnit::UTF8_BYTES};
    /// Advance status encountered while satisfying this query.
    AdvanceStatus status {AdvanceStatus::COMPLETE};
    /// True if tokens were produced via local lookback approximation rather than exact state.
    bool is_approximate {false};

    /// Per-line token slice descriptors covering [start_line, start_line + lines.size()).
    List<LineEntry> lines;
    /// Contiguous flat array of tokens referenced by LineEntry::token_offset / token_count.
    List<Token> tokens;

    /// Clear entries and reset metadata while preserving vector capacity for reuse across frames.
    void clear() {
      lines.clear();
      tokens.clear();
      start_line = 0;
      total_line_count = 0;
      exact_frontier_line = 0;
      status = AdvanceStatus::COMPLETE;
      is_approximate = false;
    }

    /// @return Total number of tokens across all lines in this result.
    size_t spanCount() const {
      return tokens.size();
    }

    /// Non-owning contiguous view over a single line's tokens.
    struct TokenView {
      /// Pointer to first token (nullptr when count == 0).
      const Token* ptr {nullptr};
      /// Number of tokens in this view.
      uint32_t count {0};

      const Token* begin() const { return ptr; }
      const Token* end() const { return ptr + count; }
      size_t size() const { return count; }
      bool empty() const { return count == 0; }
      const Token& operator[](size_t i) const { return ptr[i]; }
    };

    /// Return a zero-copy view of tokens for a relative line within this result.
    /// @param relative_line Zero-based offset into HighlightResult::lines (`0 .. lines.size() - 1`).
    /// @return Contiguous TokenView for that line.
    TokenView tokensOfLine(size_t relative_line) const {
      const LineEntry& entry = lines[relative_line];
      return {entry.token_count > 0 ? (tokens.data() + entry.token_offset) : nullptr, entry.token_count};
    }
  };

  /// Structural scope transition state of a line for indent guide analysis.
  enum class ScopeState : uint8_t {
    /// Line opens a scope block.
    START = 0,
    /// Line closes a scope block.
    END = 1,
    /// Regular content line inside current scope depth.
    CONTENT = 2
  };

  /// Per-line scope nesting and indentation metadata.
  struct LineScopeState {
    /// Active scope nesting depth.
    int32_t nesting_level {0};
    /// Scope transition state of this line.
    ScopeState scope_state {ScopeState::CONTENT};
    /// Column where the scope start/end marker occurs (0 for CONTENT lines).
    int32_t scope_column {0};
    /// Leading visual indentation level (leading whitespace columns divided by tab_size).
    int32_t indent_level {0};

    /// Equality comparison.
    /// @param other LineScopeState to compare against.
    /// @return True if all fields match.
    bool operator==(const LineScopeState& other) const {
      return nesting_level == other.nesting_level
        && scope_state == other.scope_state
        && scope_column == other.scope_column
        && indent_level == other.indent_level;
    }
  };

  /// Vertical indent guide segment spanning a visible or full line range.
  struct IndentGuideLine {
    /// Branch keyword anchor (such as `else`, `elif`, `case`) attached to a guide line.
    struct BranchPoint {
      /// Zero-based line index of the branch keyword.
      int32_t line {0};
      /// Zero-based column of the branch keyword.
      int32_t column {0};

      bool operator==(const BranchPoint& other) const {
        return line == other.line && column == other.column;
      }
    };

    /// Guide column offset (in leading indentation characters or adjusted close column).
    int32_t column {0};
    /// Inclusive starting line within the queried range.
    int32_t start_line {0};
    /// Inclusive ending line within the queried range.
    int32_t end_line {0};
    /// Nesting level of this guide (0 = outermost).
    int32_t nesting_level {0};
    /// Matching ScopeRule ID, or -1 for pure-indentation fallback guides.
    int32_t scope_rule_id {-1};
    /// True if the scope opened before the queried start_line.
    bool continues_before {false};
    /// True if the scope remains open beyond the queried end line.
    bool continues_after {false};
    /// Visible branch points belonging to this scope.
    List<BranchPoint> branches;

    /// Equality comparison.
    /// @param other IndentGuideLine to compare against.
    /// @return True if all fields and branch points match.
    bool operator==(const IndentGuideLine& other) const {
      return column == other.column
        && start_line == other.start_line
        && end_line == other.end_line
        && nesting_level == other.nesting_level
        && scope_rule_id == other.scope_rule_id
        && continues_before == other.continues_before
        && continues_after == other.continues_after
        && branches == other.branches;
    }
  };

  /// Indent guide analysis output for a document or visible line slice.
  struct IndentGuideResult {
    /// Zero-based starting line of the queried slice.
    uint32_t start_line {0};
    /// Total line count of the document at query time.
    uint32_t total_line_count {0};
    /// Vertical indent guide segments intersecting the queried slice.
    List<IndentGuideLine> guide_lines;
    /// Per-line scope states covering `[start_line, start_line + line_states.size())`.
    List<LineScopeState> line_states;

    /// Clear entries and reset slice metadata while retaining vector capacity.
    void clear() {
      guide_lines.clear();
      line_states.clear();
      start_line = 0;
      total_line_count = 0;
    }
  };

  /// Direction of a bracket token.
  enum class BracketKind : uint8_t {
    /// Opening bracket marker (e.g. `(`, `[`, `{`).
    OPEN = 0,
    /// Closing bracket marker (e.g. `)`, `]`, `}`).
    CLOSE = 1
  };

  /// Match resolution state of a bracket token.
  enum class BracketMatchState : uint8_t {
    /// Matching partner bracket was located; partner_range is valid.
    MATCHED = 0,
    /// No matching partner exists anywhere in the document.
    UNMATCHED = 1,
    /// Search stopped before EOF due to budget or cancellation.
    UNKNOWN = 2
  };

  /// Single resolved bracket token with nesting depth and partner position.
  struct BracketToken {
    /// Position range of this bracket token.
    Range range;
    /// Position range of the matching partner bracket (valid when state == MATCHED).
    Range partner_range;
    /// Zero-based bracket nesting depth.
    int32_t depth {0};
    /// Opening or closing direction.
    BracketKind kind {BracketKind::OPEN};
    /// Match resolution state.
    BracketMatchState state {BracketMatchState::UNMATCHED};
  };

  /// All bracket tokens occurring on a single line.
  struct LineBrackets {
    /// Ordered list of bracket tokens from left to right on this line.
    List<BracketToken> tokens;
  };

  /// Bracket pair analysis output for a document or visible line slice.
  struct BracketResult {
    /// Zero-based starting line of the queried slice.
    uint32_t start_line {0};
    /// Total line count of the document at query time.
    uint32_t total_line_count {0};
    /// Per-line bracket lists covering `[start_line, start_line + lines.size())`.
    List<LineBrackets> lines;

    /// Clear entries and reset slice metadata while retaining vector capacity.
    void clear() {
      lines.clear();
      start_line = 0;
      total_line_count = 0;
    }
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_TYPES_H
