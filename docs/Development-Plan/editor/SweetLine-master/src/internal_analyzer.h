#ifndef SWEETLINE_INTERNAL_ANALYZER_H
#define SWEETLINE_INTERNAL_ANALYZER_H

#include "chunked_state.h"
#include "dyck_tree.h"
#include "internal_highlight.h"

namespace NS_SWEETLINE {

  /// Concrete implementation backing public Analyzer, exposed internally to c_sweetline.cpp via AnalyzerAccessor.
  class AnalyzerImpl {
  public:
    AnalyzerImpl(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source, const AnalyzerConfig& config);

    EditResult applyEdits(const LineEdit* edits, size_t count, const InternalBudget& local_budget);
    AdvanceResult advanceHighlight(uint32_t target_line, const InternalBudget& budget);
    AdvanceResult advanceStructure(uint32_t target_line, const InternalBudget& budget);

    void queryHighlight(uint32_t start_line, uint32_t line_count, HighlightResult& out, ColumnUnit column_unit,
                        HighlightMode mode, const InternalBudget& budget);

    void queryIndentGuides(uint32_t start_line, uint32_t line_count, IndentGuideResult& out,
                           const InternalBudget& budget);

    void queryBracketPairs(uint32_t start_line, uint32_t line_count, BracketResult& out, ColumnUnit column_unit,
                           const InternalBudget& budget);

    bool findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                             ColumnUnit column_unit, const InternalBudget& budget);

    uint32_t highlightFrontier() const { return m_state_table_.validFrontier(); }
    uint32_t structureFrontier() const { return m_dyck_tree_ ? m_dyck_tree_->frontierLine() : 0; }
    SharedPtr<const Syntax> syntax() const { return m_syntax_; }
    SharedPtr<const LineSource> lineSource() const { return m_source_; }
    const AnalyzerConfig& config() const { return m_config_; }

  private:
    SharedPtr<const Syntax> m_syntax_;
    SharedPtr<const SyntaxRule> m_rule_;
    SharedPtr<const LineSource> m_source_;
    AnalyzerConfig m_config_;
    UniquePtr<LineHighlightAnalyzer> m_line_analyzer_;
    ChunkedStateTable m_state_table_;
    UniquePtr<DyckStructureTree> m_dyck_tree_;
    U8String m_scratch_;
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_INTERNAL_ANALYZER_H
