#ifndef SWEETLINE_DYCK_TREE_H
#define SWEETLINE_DYCK_TREE_H

#include <cstdint>
#include "sweetline/document.h"
#include "sweetline/types.h"
#include "internal_highlight.h"
#include "internal_syntax.h"

namespace NS_SWEETLINE {

  /// Run-length encoded bracket/scope run keeping monoid summaries compact even on deeply nested files.
  struct DyckRun {
    uint16_t rule_id {0};
    uint32_t count {0};
  };

  /// Associative Dyck-language monoid summary over a contiguous range of lines.
  /// Any range reduces to a sequence of unmatched closes followed by unmatched opens, enabling O(log N)
  /// tree aggregation and partner lookup across arbitrary distances.
  struct DyckSummary {
    List<DyckRun> unmatched_closes;
    List<DyckRun> unmatched_opens;
    uint32_t total_closes {0};
    uint32_t total_opens {0};
    bool has_crossed {false};

    void clear() {
      unmatched_closes.clear();
      unmatched_opens.clear();
      total_closes = 0;
      total_opens = 0;
      has_crossed = false;
    }

    static void pushRun(List<DyckRun>& runs, uint16_t rule_id, uint32_t count = 1);
    static void combine(const DyckSummary& left, const DyckSummary& right, DyckSummary& out);
  };

  /// Unified Dyck Monoid Summary B-Tree over a zero-copy LineSource.
  /// Supports O(log N) line edits preserving untouched trailing leaves, O(log N) arbitrary-distance bracket
  /// partner resolution, and O(log N) enclosing scope resolution for delimiter/word indent guides.
  class DyckStructureTree {
  public:
    DyckStructureTree(SharedPtr<const SyntaxRule> rule, SharedPtr<const LineSource> source, int32_t tab_size = 4);

    void reset();
    void applyLineEdit(uint32_t start_line, uint32_t old_end_line, uint32_t new_end_line, uint32_t new_total_lines);
    AdvanceResult advance(uint32_t target_line, const InternalBudget& budget);

    void queryBracketPairs(uint32_t start_line, uint32_t line_count, ColumnUnit column_unit,
                           const InternalBudget& budget, BracketResult& out_result);

    bool findMatchingBracket(uint32_t line, uint32_t col, ColumnUnit column_unit, const InternalBudget& budget,
                             Range& out_self, Range& out_partner);

    void queryIndentGuides(uint32_t start_line, uint32_t line_count, const InternalBudget& budget,
                           IndentGuideResult& out_result);

    uint32_t frontierLine() const { return m_frontier_line_; }

  private:
    static constexpr uint32_t kLeafMaxLines = 128;
    static constexpr uint32_t kLeafMinLines = 48;
    static constexpr size_t kNodeMaxChildren = 32;
    static constexpr size_t kNodeMinChildren = 12;

    struct Node {
      bool is_leaf {true};
      bool valid {false};
      uint32_t line_count {0};
      int32_t bracket_entry_skip_id {-1};
      int32_t bracket_exit_skip_id {-1};
      int32_t scope_entry_skip_id {-1};
      int32_t scope_exit_skip_id {-1};
      DyckSummary bracket_summary;
      DyckSummary scope_summary;
      Node* parent {nullptr};
      List<UniquePtr<Node>> children;
    };

    struct RawBracketEvent {
      uint32_t line {0};
      uint32_t byte_col {0};
      uint16_t rule_id {0};
      bool is_open {true};
    };

    struct RawScopeEvent {
      uint32_t line {0};
      uint32_t byte_col {0};
      uint16_t token_len {0};
      int32_t indent_col {0};
      int32_t indent_char_col {0};
      uint16_t rule_id {0};
      uint16_t close_group_id {0};
      uint8_t kind {0}; // 0 = start, 1 = end, 2 = branch
    };

    struct LeafLocate {
      Node* leaf {nullptr};
      uint32_t leaf_start_line {0};
    };

    struct FallbackActiveScope {
      const ScopeRule* rule {nullptr};
      ScopeRuleKind kind {ScopeRuleKind::INDENT_START};
      int32_t start_line {0};
      int32_t start_indent {0};
      int32_t guide_indent {0};
      int32_t guide_column {0};
      int32_t guide_index {-1};
    };

    struct FallbackScanState {
      int32_t skip_id {-1};
      List<FallbackActiveScope> scopes;
      bool has_last_nonblank {false};
      int32_t last_nonblank_line {0};
      int32_t last_nonblank_indent {0};
      int32_t last_nonblank_col {0};
    };

    struct FallbackCheckpoint {
      uint32_t line {0};
      FallbackScanState state;
    };

    SharedPtr<const SyntaxRule> m_rule_;
    SharedPtr<const LineSource> m_source_;
    int32_t m_tab_size_ {4};

    List<const ScopeSkipRule*> m_bracket_skips_;
    List<const BracketRule*> m_open_brackets_;
    List<const BracketRule*> m_close_brackets_;
    List<const BracketRule*> m_brackets_by_id_;
    uint8_t m_bracket_lut_[256] {};

    List<const ScopeSkipRule*> m_scope_skips_;
    List<const ScopeRule*> m_scope_open_rules_;
    List<const ScopeRule*> m_scope_close_rules_;
    List<const ScopeRule*> m_scopes_by_id_;
    List<uint16_t> m_scope_close_group_by_rule_id_;
    List<U8String> m_branch_tokens_ordered_;
    uint8_t m_scope_lut_[256] {};
    bool m_has_scope_branches_ {false};
    bool m_use_dyck_for_scopes_ {false};

    UniquePtr<Node> m_root_;
    uint32_t m_total_lines_ {0};
    uint32_t m_frontier_line_ {0};
    uint32_t m_dirty_from_line_ {0};

    List<FallbackCheckpoint> m_fallback_checkpoints_;
    static constexpr uint32_t kFallbackCheckpointInterval = 256;

    mutable U8String m_line_scratch_;

    void initRules();
    void buildInitialTree(uint32_t total_lines);
    UniquePtr<Node> buildSubtree(uint32_t line_count);
    static void recomputeInternalNode(Node* node);
    static void bubbleUp(Node* node);
    LeafLocate locateLeaf(uint32_t line) const;
    Node* nextLeaf(Node* leaf, uint32_t& in_out_leaf_start) const;
    Node* prevLeaf(Node* leaf, uint32_t& in_out_leaf_start) const;

    void splitNode(Node* node);
    void removeEmptyLeavesAndShrinkRoot();

    const ScopeSkipRule* findBracketSkipById(int32_t id) const;
    const ScopeSkipRule* findScopeSkipById(int32_t id) const;

    void scanLineBrackets(std::string_view text, uint32_t line, int32_t& in_out_skip_id,
                          List<RawBracketEvent>& out_events) const;
    void scanLineScopes(std::string_view text, uint32_t line, int32_t& in_out_skip_id,
                        List<RawScopeEvent>& out_events) const;
    void summarizeLeaf(Node* leaf, uint32_t leaf_start_line, int32_t bracket_entry_skip_id,
                       int32_t scope_entry_skip_id);

    void computePrefixBeforeLeaf(Node* leaf, DyckSummary& out_bracket_prefix, DyckSummary& out_scope_prefix,
                                 int32_t& out_bracket_entry_skip_id, int32_t& out_scope_entry_skip_id) const;

    bool searchPartnerRight(Node* start_leaf, uint32_t start_leaf_line,
                            const List<uint16_t>& remaining_stack_after_target, uint16_t target_rule_id,
                            const InternalBudget& budget, uint32_t& in_out_budget_used_lines,
                            RawBracketEvent& out_partner, bool& out_budget_stopped);

    bool searchPartnerLeft(Node* start_leaf, uint32_t start_leaf_line,
                           const List<uint16_t>& preceding_unmatched_closes_rev, uint16_t target_rule_id,
                           RawBracketEvent& out_partner);

    bool searchScopeOpenLeft(Node* start_leaf, uint32_t start_leaf_line, uint32_t target_open_index_from_right,
                             RawScopeEvent& out_open);

    void queryIndentGuidesFallback(uint32_t start_line, uint32_t end_line, const InternalBudget& budget,
                                   IndentGuideResult& out_result);
    void saveFallbackCheckpoint(uint32_t line, const FallbackScanState& state);

    Range makeBracketRange(uint32_t line, uint32_t byte_col, uint16_t rule_id, bool is_open, ColumnUnit unit) const;
    uint32_t byteColToUnit(std::string_view text, uint32_t byte_col, ColumnUnit unit) const;
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_DYCK_TREE_H
