#include <algorithm>
#include <chrono>
#include "internal_analyzer.h"

namespace NS_SWEETLINE {

  AnalyzerImpl::AnalyzerImpl(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source,
                             const AnalyzerConfig& config)
    : m_syntax_(std::move(syntax)), m_rule_(SyntaxAccessor::constRule(m_syntax_)),
      m_source_(std::move(source)), m_config_(config) {
    const int32_t tab_size = m_config_.tab_size > 0 ? m_config_.tab_size : 4;
    if (m_rule_ != nullptr) {
      m_line_analyzer_ = makeUniquePtr<LineHighlightAnalyzer>(
        m_rule_, m_config_.max_line_bytes, m_config_.regex_retry_limit);
    }
    const uint32_t total_lines = m_source_ == nullptr ? 0 : m_source_->lineCount();
    m_state_table_.reset(total_lines);
    if (m_config_.enable_bracket_pairs || m_config_.enable_indent_guides) {
      m_dyck_tree_ = makeUniquePtr<DyckStructureTree>(m_rule_, m_source_, tab_size);
    }
  }

  EditResult AnalyzerImpl::applyEdits(const LineEdit* edits, size_t count, const InternalBudget& local_budget) {
    EditResult result;
    if (m_source_ == nullptr || edits == nullptr || count == 0) {
      result.converged = true;
      result.exact_frontier_line = m_state_table_.validFrontier();
      return result;
    }

    const uint32_t total_lines = m_source_->lineCount();
    uint32_t earliest_start = UINT32_MAX;
    uint32_t latest_new_end = 0;

    // Update both the chunked state table and Dyck B-Tree topology in O(log N) / O(N/2048),
    // preserving untouched trailing chunks/leaves for state convergence reuse.
    for (size_t i = 0; i < count; ++i) {
      const LineEdit& e = edits[i];
      earliest_start = std::min(earliest_start, e.start_line);
      latest_new_end = std::max(latest_new_end, e.new_end_line);
      m_state_table_.applyLineEdit(e.start_line, e.old_end_line, e.new_end_line, total_lines);
      if (m_dyck_tree_ != nullptr) {
        m_dyck_tree_->applyLineEdit(e.start_line, e.old_end_line, e.new_end_line, total_lines);
      }
    }

    result.dirty_start_line = earliest_start;
    result.dirty_line_count = (latest_new_end >= earliest_start) ? (latest_new_end - earliest_start + 1) : 0;

    // Optional bounded local convergence check: for typical single-line edits, the end-state matches
    // the cached reusable tail immediately on line `latest_new_end`, jumping frontier straight back to EOF.
    if (total_lines > 0 && (local_budget.max_lines > 0 || local_budget.max_microseconds > 0)) {
      uint32_t check_target = std::min<uint32_t>(
        total_lines - 1, latest_new_end + (local_budget.max_lines > 0 ? local_budget.max_lines : 16));
      const uint32_t reusable_end = m_state_table_.reusableTailEnd();
      AdvanceResult adv = advanceHighlight(check_target, local_budget);
      result.exact_frontier_line = adv.exact_frontier_line;
      result.converged = (reusable_end > 0 && adv.exact_frontier_line >= reusable_end)
        || (adv.exact_frontier_line >= total_lines);
      if (adv.has_state_change) {
        uint32_t d_start = std::min(result.dirty_start_line, adv.changed_start_line);
        uint32_t d_end = std::max(result.dirty_start_line + result.dirty_line_count,
                                  adv.changed_start_line + adv.changed_line_count);
        result.dirty_start_line = d_start;
        result.dirty_line_count = d_end > d_start ? (d_end - d_start) : 0;
      }
    } else {
      result.exact_frontier_line = m_state_table_.validFrontier();
    }
    return result;
  }

  AdvanceResult AnalyzerImpl::advanceHighlight(uint32_t target_line, const InternalBudget& budget) {
    AdvanceResult res;
    if (m_source_ == nullptr || m_line_analyzer_ == nullptr) {
      res.status = AdvanceStatus::COMPLETE;
      res.exact_frontier_line = 0;
      return res;
    }
    const uint32_t total_lines = m_source_->lineCount();
    if (total_lines == 0) {
      m_state_table_.reset(0);
      res.status = AdvanceStatus::COMPLETE;
      res.exact_frontier_line = 0;
      return res;
    }
    m_state_table_.setTotalLines(total_lines);
    const uint32_t clamped_target = std::min(target_line, total_lines - 1);
    if (m_state_table_.validFrontier() > clamped_target) {
      res.status = AdvanceStatus::COMPLETE;
      res.exact_frontier_line = m_state_table_.validFrontier();
      return res;
    }

    const auto start_tp = std::chrono::steady_clock::now();
    uint32_t processed_lines = 0;
    uint64_t processed_bytes = 0;
    uint32_t changed_min = UINT32_MAX;
    uint32_t changed_max = 0;

    while (m_state_table_.validFrontier() <= clamped_target) {
      // Poll cancellation immediately at processed_lines == 0 and then every 16 lines to amortize clock overhead.
      if ((processed_lines & 15U) == 0) {
        if (budget.isCancelled()) {
          res.status = AdvanceStatus::CANCELLED;
          break;
        }
        if (processed_lines > 0 && budget.max_microseconds > 0) {
          auto elapsed = std::chrono::duration_cast<std::chrono::microseconds>(
            std::chrono::steady_clock::now() - start_tp).count();
          if (static_cast<uint64_t>(elapsed) >= budget.max_microseconds) {
            res.status = AdvanceStatus::BUDGET_EXCEEDED;
            break;
          }
        }
      }
      if (budget.max_lines > 0 && processed_lines >= budget.max_lines) {
        res.status = AdvanceStatus::BUDGET_EXCEEDED;
        break;
      }
      if (budget.max_bytes > 0 && processed_bytes >= budget.max_bytes) {
        res.status = AdvanceStatus::BUDGET_EXCEEDED;
        break;
      }

      const uint32_t line = m_state_table_.validFrontier();
      const int32_t entry_state = static_cast<int32_t>(m_state_table_.getEntryState(line));
      std::string_view sv;
      m_source_->readLine(line, sv, m_scratch_);
      const int32_t end_state = m_line_analyzer_->advanceLineStateOnly(sv, entry_state);

      // If `end_state` matches the previously cached reusable tail, validFrontier() leaps past the whole tail.
      bool changed = false;
      m_state_table_.writeStateAndCheckConvergence(line, static_cast<uint32_t>(end_state), changed);
      if (changed) {
        changed_min = std::min(changed_min, line);
        changed_max = std::max(changed_max, line);
      }
      ++processed_lines;
      processed_bytes += sv.size();
    }

    res.processed_lines = processed_lines;
    res.exact_frontier_line = m_state_table_.validFrontier();
    if (changed_min != UINT32_MAX) {
      res.has_state_change = true;
      res.changed_start_line = changed_min;
      res.changed_line_count = changed_max - changed_min + 1;
    }
    return res;
  }

  AdvanceResult AnalyzerImpl::advanceStructure(uint32_t target_line, const InternalBudget& budget) {
    if (m_dyck_tree_ == nullptr) {
      return {AdvanceStatus::COMPLETE, 0, 0, false, 0, 0};
    }
    return m_dyck_tree_->advance(target_line, budget);
  }

  void AnalyzerImpl::queryHighlight(uint32_t start_line, uint32_t line_count, HighlightResult& out,
                                    ColumnUnit column_unit, HighlightMode mode, const InternalBudget& budget) {
    out.clear();
    out.column_unit = column_unit;
    if (m_source_ == nullptr || m_line_analyzer_ == nullptr) {
      return;
    }
    const uint32_t total_lines = m_source_->lineCount();
    out.total_line_count = total_lines;
    out.start_line = std::min(start_line, total_lines);
    if (line_count == 0 || out.start_line >= total_lines) {
      out.exact_frontier_line = m_state_table_.validFrontier();
      return;
    }

    const uint32_t actual_count = std::min(line_count, total_lines - out.start_line);
    const uint32_t end_line = out.start_line + actual_count - 1;
    m_state_table_.setTotalLines(total_lines);

    uint32_t frontier = m_state_table_.validFrontier();
    bool use_approximate = false;

    // If the viewport is far beyond the exact frontier and APPROXIMATE mode is selected, skip the full prefix
    // scan so the frame renders immediately (< 0.5 ms); otherwise advance exact state up to end_line within budget.
    if (frontier <= end_line) {
      if (mode == HighlightMode::EXACT || out.start_line <= frontier + m_config_.approximate_lookback) {
        AdvanceResult adv = advanceHighlight(end_line, budget);
        frontier = adv.exact_frontier_line;
        out.status = adv.status;
        if (frontier <= out.start_line && mode == HighlightMode::APPROXIMATE) {
          use_approximate = true;
        }
      } else {
        use_approximate = true;
      }
    }

    out.exact_frontier_line = frontier;
    out.is_approximate = use_approximate;
    out.lines.reserve(actual_count);
    out.tokens.reserve(actual_count * 8);

    int32_t cur_state = SyntaxRule::kDefaultStateId;
    if (!use_approximate) {
      const uint32_t render_count = (frontier > out.start_line) ? std::min(actual_count, frontier - out.start_line) : 0;
      if (render_count == 0) return;
      cur_state = static_cast<int32_t>(m_state_table_.getEntryState(out.start_line));
      for (uint32_t i = 0; i < render_count; ++i) {
        const uint32_t ln = out.start_line + i;
        std::string_view sv;
        m_source_->readLine(ln, sv, m_scratch_);
        const uint32_t tok_off = static_cast<uint32_t>(out.tokens.size());
        int32_t end_state = cur_state;
        bool truncated = false;
        m_line_analyzer_->analyzeLine(sv, cur_state, column_unit, out.tokens, end_state, truncated);
        const uint32_t tok_cnt = static_cast<uint32_t>(out.tokens.size()) - tok_off;
        out.lines.push_back(LineEntry{
          tok_off, tok_cnt, static_cast<uint32_t>(end_state), static_cast<uint8_t>(truncated ? kLineFlagTruncated : 0)
        });
        cur_state = end_state;
      }
      return;
    }

    // Approximate fallback: warm up lexical state over a short lookback window starting from default state (0)
    // so short multi-line constructs near the viewport (e.g. recent comments or strings) still highlight cleanly.
    const uint32_t lookback_start = (out.start_line > m_config_.approximate_lookback)
      ? (out.start_line - m_config_.approximate_lookback)
      : 0;
    cur_state = SyntaxRule::kDefaultStateId;
    for (uint32_t ln = lookback_start; ln < out.start_line; ++ln) {
      std::string_view sv;
      m_source_->readLine(ln, sv, m_scratch_);
      cur_state = m_line_analyzer_->advanceLineStateOnly(sv, cur_state);
    }

    for (uint32_t i = 0; i < actual_count; ++i) {
      const uint32_t ln = out.start_line + i;
      std::string_view sv;
      m_source_->readLine(ln, sv, m_scratch_);
      const uint32_t tok_off = static_cast<uint32_t>(out.tokens.size());
      int32_t end_state = cur_state;
      bool truncated = false;
      m_line_analyzer_->analyzeLine(sv, cur_state, column_unit, out.tokens, end_state, truncated);
      const uint32_t tok_cnt = static_cast<uint32_t>(out.tokens.size()) - tok_off;
      out.lines.push_back(LineEntry{
        tok_off, tok_cnt, static_cast<uint32_t>(end_state), static_cast<uint8_t>(truncated ? kLineFlagTruncated : 0)
      });
      cur_state = end_state;
    }
  }

  void AnalyzerImpl::queryIndentGuides(uint32_t start_line, uint32_t line_count, IndentGuideResult& out,
                                       const InternalBudget& budget) {
    if (m_dyck_tree_ == nullptr) {
      out.clear();
      return;
    }
    m_dyck_tree_->queryIndentGuides(start_line, line_count, budget, out);
  }

  void AnalyzerImpl::queryBracketPairs(uint32_t start_line, uint32_t line_count, BracketResult& out,
                                       ColumnUnit column_unit, const InternalBudget& budget) {
    if (m_dyck_tree_ == nullptr) {
      out.clear();
      return;
    }
    m_dyck_tree_->queryBracketPairs(start_line, line_count, column_unit, budget, out);
  }

  bool AnalyzerImpl::findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                                         ColumnUnit column_unit, const InternalBudget& budget) {
    if (m_dyck_tree_ == nullptr) return false;
    return m_dyck_tree_->findMatchingBracket(line, col, column_unit, budget, out_self, out_partner);
  }

  Analyzer::Analyzer(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source, const AnalyzerConfig& config)
    : m_impl_(makeUniquePtr<AnalyzerImpl>(std::move(syntax), std::move(source), config)) {
  }

  Analyzer::~Analyzer() = default;
  Analyzer::Analyzer(Analyzer&&) noexcept = default;
  Analyzer& Analyzer::operator=(Analyzer&&) noexcept = default;

  EditResult Analyzer::applyEdits(const LineEdit* edits, size_t count, const Budget& local_budget) {
    return m_impl_->applyEdits(edits, count, InternalBudget::from(local_budget));
  }

  AdvanceResult Analyzer::advanceHighlight(uint32_t target_line, const Budget& budget) {
    return m_impl_->advanceHighlight(target_line, InternalBudget::from(budget));
  }

  AdvanceResult Analyzer::advanceStructure(uint32_t target_line, const Budget& budget) {
    return m_impl_->advanceStructure(target_line, InternalBudget::from(budget));
  }

  void Analyzer::queryHighlight(uint32_t start_line, uint32_t line_count, HighlightResult& out,
                                const HighlightQueryOptions& options) {
    m_impl_->queryHighlight(start_line, line_count, out, options.column_unit, options.mode,
                            InternalBudget::from(options.budget));
  }

  void Analyzer::queryIndentGuides(uint32_t start_line, uint32_t line_count, IndentGuideResult& out,
                                   const Budget& budget) {
    m_impl_->queryIndentGuides(start_line, line_count, out, InternalBudget::from(budget));
  }

  void Analyzer::queryBracketPairs(uint32_t start_line, uint32_t line_count, BracketResult& out,
                                   ColumnUnit column_unit, const Budget& budget) {
    m_impl_->queryBracketPairs(start_line, line_count, out, column_unit, InternalBudget::from(budget));
  }

  bool Analyzer::findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                                     ColumnUnit column_unit, const Budget& budget) {
    return m_impl_->findMatchingBracket(line, col, out_self, out_partner, column_unit, InternalBudget::from(budget));
  }

  uint32_t Analyzer::highlightFrontier() const { return m_impl_->highlightFrontier(); }
  uint32_t Analyzer::structureFrontier() const { return m_impl_->structureFrontier(); }
  SharedPtr<const Syntax> Analyzer::syntax() const { return m_impl_->syntax(); }
  SharedPtr<const LineSource> Analyzer::lineSource() const { return m_impl_->lineSource(); }
  const AnalyzerConfig& Analyzer::config() const { return m_impl_->config(); }

  DocumentAnalyzer::DocumentAnalyzer(SharedPtr<const Syntax> syntax, SharedPtr<Document> document,
                                     const AnalyzerConfig& config)
    : m_document_(std::move(document)), m_analyzer_(std::move(syntax), m_document_, config) {
  }

  HighlightResult DocumentAnalyzer::analyze(ColumnUnit column_unit) {
    HighlightResult out;
    const uint32_t total = m_document_ ? m_document_->lineCount() : 0;
    HighlightQueryOptions opts;
    opts.column_unit = column_unit;
    opts.mode = HighlightMode::EXACT;
    m_analyzer_.queryHighlight(0, total, out, opts);
    return out;
  }

  HighlightResult DocumentAnalyzer::analyzeRange(LineRange range, ColumnUnit column_unit, HighlightMode mode) {
    HighlightResult out;
    HighlightQueryOptions opts;
    opts.column_unit = column_unit;
    opts.mode = mode;
    m_analyzer_.queryHighlight(range.start_line, range.line_count, out, opts);
    return out;
  }

  HighlightResult DocumentAnalyzer::patchAndAnalyze(const Range& range, std::string_view new_text,
                                                    ColumnUnit column_unit) {
    if (m_document_) {
      LineEdit edit = m_document_->patch(range, new_text, column_unit);
      m_analyzer_.applyEdit(edit, {});
    }
    return analyze(column_unit);
  }

  HighlightResult DocumentAnalyzer::patchAndAnalyzeRange(const Range& range, std::string_view new_text,
                                                         LineRange visible_range, ColumnUnit column_unit) {
    if (m_document_) {
      LineEdit edit = m_document_->patch(range, new_text, column_unit);
      m_analyzer_.applyEdit(edit, {});
    }
    return analyzeRange(visible_range, column_unit, HighlightMode::EXACT);
  }

  IndentGuideResult DocumentAnalyzer::analyzeIndentGuides() {
    IndentGuideResult out;
    const uint32_t total = m_document_ ? m_document_->lineCount() : 0;
    m_analyzer_.queryIndentGuides(0, total, out);
    return out;
  }

  IndentGuideResult DocumentAnalyzer::analyzeIndentGuides(LineRange range) {
    IndentGuideResult out;
    m_analyzer_.queryIndentGuides(range.start_line, range.line_count, out);
    return out;
  }

  BracketResult DocumentAnalyzer::analyzeBracketPairs(ColumnUnit column_unit) {
    BracketResult out;
    const uint32_t total = m_document_ ? m_document_->lineCount() : 0;
    m_analyzer_.queryBracketPairs(0, total, out, column_unit);
    return out;
  }

  BracketResult DocumentAnalyzer::analyzeBracketPairs(LineRange range, ColumnUnit column_unit, const Budget& budget) {
    BracketResult out;
    m_analyzer_.queryBracketPairs(range.start_line, range.line_count, out, column_unit, budget);
    return out;
  }

  bool DocumentAnalyzer::findMatchingBracket(uint32_t line, uint32_t col, Range& out_self, Range& out_partner,
                                             ColumnUnit column_unit) {
    return m_analyzer_.findMatchingBracket(line, col, out_self, out_partner, column_unit);
  }

} // namespace NS_SWEETLINE
