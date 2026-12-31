#ifndef SWEETLINE_INTERNAL_HIGHLIGHT_H
#define SWEETLINE_INTERNAL_HIGHLIGHT_H

#include <atomic>
#include <cstdint>
#include <string_view>
#include "sweetline/analyzer.h"
#include "sweetline/types.h"
#include "internal_syntax.h"

namespace NS_SWEETLINE {

  /// Internal budget uniting C++ atomic<bool>* and C ABI volatile int32_t* cancellation tokens
  /// without exposing C ABI details in public C++ headers.
  struct InternalBudget {
    uint32_t max_lines {0};
    uint32_t max_bytes {0};
    uint64_t max_microseconds {0};
    const std::atomic<bool>* cancel {nullptr};
    const volatile int32_t* c_cancel {nullptr};

    static InternalBudget from(const Budget& b) {
      return {b.max_lines, b.max_bytes, b.max_microseconds, b.cancel, nullptr};
    }

    bool isCancelled() const {
      return (cancel != nullptr && cancel->load(std::memory_order_relaxed))
        || (c_cancel != nullptr && *c_cancel != 0);
    }
  };

  struct CaptureGroupMatch {
    int32_t group {-1};
    int32_t style {0};
    size_t start {0};
    size_t length {0};
  };

  struct MatchResult {
    bool matched {false};
    size_t start {0};
    size_t length {0};
    int32_t state {-1};
    int32_t token_rule_idx {-1};
    int32_t matched_group {-1};
    int32_t style {0};
    int32_t goto_state {-1};
    int32_t push_state {-1};
    int32_t pop_count {0};
    List<CaptureGroupMatch> capture_groups;
  };

  /// Stateless, thread-safe single-line lexical highlighter and state-only advancer.
  class LineHighlightAnalyzer {
  public:
    LineHighlightAnalyzer(SharedPtr<const SyntaxRule> rule, uint32_t max_line_bytes = 16384,
                          uint64_t regex_retry_limit = 100000);

    /// Highlight one line into caller's flat Token buffer while merging adjacent tokens with equal style_id.
    void analyzeLine(std::string_view text, int32_t start_state, ColumnUnit unit, List<Token>& out_tokens,
                     int32_t& out_end_state, bool& out_truncated) const;

    /// Advance only the end-of-line lexical state without emitting tokens or expanding subStates.
    int32_t advanceLineStateOnly(std::string_view text, int32_t start_state) const;

  private:
    /// Monotonic byte-to-column cursor avoiding O(L^2) rescans on multi-byte UTF-8 lines.
    struct LineCursor {
      std::string_view text;
      ColumnUnit unit {ColumnUnit::UTF8_BYTES};
      bool fast_byte_eq_col {true};
      size_t byte_pos {0};
      size_t col_pos {0};

      void init(std::string_view sv, ColumnUnit col_unit);
      size_t byteToCol(size_t target_byte);
      size_t byteToColFrom(size_t base_byte, size_t base_col, size_t target_byte) const;
    };

    SharedPtr<const SyntaxRule> m_rule_;
    uint32_t m_max_line_bytes_ {16384};
    uint64_t m_regex_retry_limit_ {100000};

    bool matchAtBytePosition(std::string_view text, size_t start_byte_pos, int32_t syntax_state, OnigRegion* region,
                             LineCursor& cursor, MatchResult& result, size_t& out_match_end_byte) const;

    void findMatchedRuleAndGroup(const StateRule& state_rule, const OnigRegion* region, std::string_view text,
                                 size_t match_start_byte, size_t match_end_byte, size_t match_start_col,
                                 LineCursor& cursor, MatchResult& result) const;

    void buildCaptureGroups(const TokenRule& token_rule, const OnigRegion* region, int32_t group_base_offset,
                            std::string_view text, size_t match_start_byte, size_t match_end_byte,
                            size_t match_start_col, LineCursor& cursor, MatchResult& result) const;

    void expandSubStateMatches(std::string_view sub_text, int32_t sub_state, size_t base_col_offset, int32_t group,
                               ColumnUnit unit, List<CaptureGroupMatch>& capture_groups) const;

    void emitDelimitedBody(std::string_view scan_text, size_t body_start_byte, size_t body_end_byte,
                           int32_t delim_style_id, int32_t inner_state_id, LineCursor& cursor,
                           List<CaptureGroupMatch>& out_spans) const;
  };

  /// Internal friend bridge allowing C ABI to invoke AnalyzerImpl methods with InternalBudget.
  struct AnalyzerAccessor {
    static AnalyzerImpl* impl(Analyzer* analyzer) {
      return analyzer ? analyzer->m_impl_.get() : nullptr;
    }
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_INTERNAL_HIGHLIGHT_H
