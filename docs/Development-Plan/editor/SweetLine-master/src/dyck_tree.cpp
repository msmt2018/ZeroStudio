#include <algorithm>
#include <chrono>
#include "dyck_tree.h"
#include "sweetline/util.h"

namespace NS_SWEETLINE {

  namespace {
    constexpr uint8_t kLutSkip = 1U << 0;
    constexpr uint8_t kLutClose = 1U << 1;
    constexpr uint8_t kLutOpen = 1U << 2;
    constexpr uint8_t kLutBranch = 1U << 3;

    inline bool isAsciiWord(char ch) {
      return (ch >= 'a' && ch <= 'z')
        || (ch >= 'A' && ch <= 'Z')
        || (ch >= '0' && ch <= '9')
        || ch == '_';
    }

    inline bool isWordLiteral(const U8String& token) {
      if (token.empty()) return false;
      for (char ch : token) {
        if (!isAsciiWord(ch)) return false;
      }
      return true;
    }

    inline bool hasWordBoundaryView(std::string_view text, size_t pos, std::string_view token) {
      if (pos > 0 && isAsciiWord(text[pos - 1])) return false;
      size_t end = pos + token.size();
      return end >= text.size() || !isAsciiWord(text[end]);
    }

    inline bool matchesAtView(std::string_view text, size_t pos, std::string_view token) {
      return !token.empty()
        && pos + token.size() <= text.size()
        && text.compare(pos, token.size(), token) == 0;
    }

    inline bool matchesScopeRuleToken(std::string_view text, size_t pos, const U8String& token, ScopeRuleKind kind) {
      if (!matchesAtView(text, pos, token)) return false;
      if (kind == ScopeRuleKind::WORD || (kind == ScopeRuleKind::INDENT_START && isWordLiteral(token))) {
        return hasWordBoundaryView(text, pos, token);
      }
      return true;
    }

    inline size_t findSkipEndView(std::string_view text, size_t pos, const ScopeSkipRule& rule) {
      const char* data = text.data();
      const size_t size = text.size();
      const char end_first = rule.end[0];
      const bool has_escape = !rule.escape.empty();
      const char esc_first = has_escape ? rule.escape[0] : '\0';
      while (pos < size) {
        char ch = data[pos];
        if (has_escape && ch == esc_first && matchesAtView(text, pos, rule.escape)) {
          pos += rule.escape.size();
          if (pos < size) ++pos;
          continue;
        }
        if (ch == end_first && matchesAtView(text, pos, rule.end)) {
          return pos + rule.end.size();
        }
        ++pos;
      }
      return std::string_view::npos;
    }

    inline int32_t leadingWhitespaceCols(std::string_view text, int32_t tab_size) {
      int32_t cols = 0;
      for (char ch : text) {
        if (ch == ' ') ++cols;
        else if (ch == '\t') cols += tab_size - (cols % tab_size);
        else break;
      }
      return cols;
    }

    inline int32_t leadingWhitespaceChars(std::string_view text) {
      int32_t count = 0;
      for (char ch : text) {
        if (ch != ' ' && ch != '\t') break;
        ++count;
      }
      return count;
    }

    inline bool isBlankView(std::string_view text) {
      for (char ch : text) {
        if (ch != ' ' && ch != '\t') return false;
      }
      return true;
    }

    // Pop one matching `rule_id` from the RLE open stack, discarding any mismatched inner opens above it
    // (mirrors editor recovery semantics when a closing bracket skips unclosed inner brackets).
    bool popMatchingRun(List<DyckRun>& opens, uint32_t& total_opens, uint16_t rule_id) {
      for (int32_t i = static_cast<int32_t>(opens.size()) - 1; i >= 0; --i) {
        if (opens[static_cast<size_t>(i)].rule_id == rule_id) {
          for (size_t k = static_cast<size_t>(i) + 1; k < opens.size(); ++k) {
            total_opens -= opens[k].count;
          }
          opens.resize(static_cast<size_t>(i) + 1);
          total_opens -= 1;
          if (opens.back().count > 1) {
            opens.back().count -= 1;
          } else {
            opens.pop_back();
          }
          return true;
        }
      }
      return false;
    }

    // Cancel `count` copies of `rule_id` against unmatched opens, recording leftover unmatched closes.
    void applyCloseRun(List<DyckRun>& opens, uint32_t& total_opens, List<DyckRun>& closes, uint32_t& total_closes,
                       bool& has_crossed, uint16_t rule_id, uint32_t count) {
      while (count > 0) {
        if (!opens.empty() && opens.back().rule_id == rule_id) {
          uint32_t take = std::min(count, opens.back().count);
          opens.back().count -= take;
          total_opens -= take;
          count -= take;
          if (opens.back().count == 0) {
            opens.pop_back();
          }
          continue;
        }
        if (popMatchingRun(opens, total_opens, rule_id)) {
          --count;
          continue;
        }
        if (!opens.empty()) {
          has_crossed = true;
        }
        DyckSummary::pushRun(closes, rule_id, count);
        total_closes += count;
        break;
      }
    }

    bool simulateCancelRight(List<uint16_t>& stack, const List<DyckRun>& closes_runs) {
      for (const DyckRun& run : closes_runs) {
        for (uint32_t c = 0; c < run.count; ++c) {
          for (int32_t i = static_cast<int32_t>(stack.size()) - 1; i >= 0; --i) {
            if (stack[static_cast<size_t>(i)] == run.rule_id) {
              if (i == 0) {
                stack.clear();
                return true;
              }
              stack.resize(static_cast<size_t>(i));
              break;
            }
          }
        }
      }
      return false;
    }

    void simulatePushOpens(List<uint16_t>& stack, const List<DyckRun>& opens_runs) {
      for (const DyckRun& run : opens_runs) {
        for (uint32_t c = 0; c < run.count; ++c) {
          stack.push_back(run.rule_id);
        }
      }
    }

    bool simulateCancelLeft(List<uint16_t>& rev_closes, const List<DyckRun>& opens_runs) {
      for (size_t idx = opens_runs.size(); idx-- > 0;) {
        const DyckRun& run = opens_runs[idx];
        for (uint32_t c = 0; c < run.count; ++c) {
          if (rev_closes.empty()) {
            return false;
          }
          for (int32_t i = static_cast<int32_t>(rev_closes.size()) - 1; i >= 0; --i) {
            if (rev_closes[static_cast<size_t>(i)] == run.rule_id) {
              if (i == 0) {
                rev_closes.clear();
                return true;
              }
              rev_closes.resize(static_cast<size_t>(i));
              break;
            }
          }
        }
      }
      return false;
    }

    void simulatePushClosesRev(List<uint16_t>& rev_closes, const List<DyckRun>& closes_runs) {
      for (size_t idx = closes_runs.size(); idx-- > 0;) {
        const DyckRun& run = closes_runs[idx];
        for (uint32_t c = 0; c < run.count; ++c) {
          rev_closes.push_back(run.rule_id);
        }
      }
    }
  } // namespace

  void DyckSummary::pushRun(List<DyckRun>& runs, uint16_t rule_id, uint32_t count) {
    if (count == 0) return;
    if (!runs.empty() && runs.back().rule_id == rule_id) {
      runs.back().count += count;
    } else {
      runs.push_back({rule_id, count});
    }
  }

  // Associative monoid composition: cancel right's unmatched closes against left's unmatched opens,
  // then append right's remaining opens.
  void DyckSummary::combine(const DyckSummary& left, const DyckSummary& right, DyckSummary& out) {
    out.unmatched_closes = left.unmatched_closes;
    out.unmatched_opens = left.unmatched_opens;
    out.total_closes = left.total_closes;
    out.total_opens = left.total_opens;
    out.has_crossed = left.has_crossed || right.has_crossed;

    for (const DyckRun& close_run : right.unmatched_closes) {
      applyCloseRun(out.unmatched_opens, out.total_opens,
                    out.unmatched_closes, out.total_closes,
                    out.has_crossed, close_run.rule_id, close_run.count);
    }
    for (const DyckRun& open_run : right.unmatched_opens) {
      pushRun(out.unmatched_opens, open_run.rule_id, open_run.count);
      out.total_opens += open_run.count;
    }
  }

  DyckStructureTree::DyckStructureTree(SharedPtr<const SyntaxRule> rule, SharedPtr<const LineSource> source,
                                       int32_t tab_size)
    : m_rule_(std::move(rule)), m_source_(std::move(source)), m_tab_size_(tab_size > 0 ? tab_size : 4) {
    initRules();
    reset();
  }

  void DyckStructureTree::initRules() {
    std::fill(std::begin(m_bracket_lut_), std::end(m_bracket_lut_), 0);
    std::fill(std::begin(m_scope_lut_), std::end(m_scope_lut_), 0);
    if (m_rule_ == nullptr) {
      return;
    }

    // Bracket skip & pair rules
    for (const ScopeSkipRule& s : m_rule_->bracket_skip_rules) {
      m_bracket_skips_.push_back(&s);
    }
    std::sort(m_bracket_skips_.begin(), m_bracket_skips_.end(),
      [](const ScopeSkipRule* a, const ScopeSkipRule* b) {
        if (a->start.size() != b->start.size()) return a->start.size() > b->start.size();
        return a->rule_id < b->rule_id;
      });
    for (const ScopeSkipRule* s : m_bracket_skips_) {
      if (!s->start.empty()) {
        m_bracket_lut_[static_cast<unsigned char>(s->start[0])] |= kLutSkip;
      }
    }

    m_brackets_by_id_.resize(m_rule_->bracket_rules.size(), nullptr);
    for (const BracketRule& b : m_rule_->bracket_rules) {
      m_open_brackets_.push_back(&b);
      m_close_brackets_.push_back(&b);
      if (b.rule_id >= 0 && static_cast<size_t>(b.rule_id) < m_brackets_by_id_.size()) {
        m_brackets_by_id_[static_cast<size_t>(b.rule_id)] = &b;
      }
    }
    std::sort(m_open_brackets_.begin(), m_open_brackets_.end(),
      [](const BracketRule* a, const BracketRule* b) {
        if (a->start.size() != b->start.size()) return a->start.size() > b->start.size();
        return a->rule_id < b->rule_id;
      });
    std::sort(m_close_brackets_.begin(), m_close_brackets_.end(),
      [](const BracketRule* a, const BracketRule* b) {
        if (a->end.size() != b->end.size()) return a->end.size() > b->end.size();
        return a->rule_id < b->rule_id;
      });
    for (const BracketRule* b : m_open_brackets_) {
      if (!b->start.empty()) m_bracket_lut_[static_cast<unsigned char>(b->start[0])] |= kLutOpen;
    }
    for (const BracketRule* b : m_close_brackets_) {
      if (!b->end.empty()) m_bracket_lut_[static_cast<unsigned char>(b->end[0])] |= kLutClose;
    }

    // Scope skip & delimiter/word/indentStart rules
    for (const ScopeSkipRule& s : m_rule_->scope_skip_rules) {
      m_scope_skips_.push_back(&s);
    }
    std::sort(m_scope_skips_.begin(), m_scope_skips_.end(),
      [](const ScopeSkipRule* a, const ScopeSkipRule* b) {
        if (a->start.size() != b->start.size()) return a->start.size() > b->start.size();
        return a->rule_id < b->rule_id;
      });
    for (const ScopeSkipRule* s : m_scope_skips_) {
      if (!s->start.empty()) m_scope_lut_[static_cast<unsigned char>(s->start[0])] |= kLutSkip;
    }

    // Map each distinct non-empty scope `end` string to a shared close_group_id so rules sharing an end marker
    // (e.g. Lua/Ruby `function`/`end` and `then`/`end`) cancel the innermost active scope in the Dyck monoid.
    m_scopes_by_id_.resize(m_rule_->scope_rules.size(), nullptr);
    m_scope_close_group_by_rule_id_.resize(m_rule_->scope_rules.size(), 0);
    HashMap<U8String, uint16_t> end_to_group;
    HashSet<U8String> unique_branches;
    uint16_t next_close_group = 0;
    bool has_indent_start = false;

    for (const ScopeRule& r : m_rule_->scope_rules) {
      m_scope_open_rules_.push_back(&r);
      if (!r.end.empty()) {
        m_scope_close_rules_.push_back(&r);
      }
      if (r.rule_id >= 0 && static_cast<size_t>(r.rule_id) < m_scopes_by_id_.size()) {
        m_scopes_by_id_[static_cast<size_t>(r.rule_id)] = &r;
        uint16_t group_id = 0;
        if (!r.end.empty()) {
          auto it = end_to_group.find(r.end);
          if (it != end_to_group.end()) {
            group_id = it->second;
          } else {
            group_id = next_close_group++;
            end_to_group.emplace(r.end, group_id);
          }
        } else {
          group_id = next_close_group++;
        }
        m_scope_close_group_by_rule_id_[static_cast<size_t>(r.rule_id)] = group_id;
      }
      if (r.kind == ScopeRuleKind::INDENT_START) {
        has_indent_start = true;
      }
      if (!r.start.empty()) m_scope_lut_[static_cast<unsigned char>(r.start[0])] |= kLutOpen;
      if (!r.end.empty()) m_scope_lut_[static_cast<unsigned char>(r.end[0])] |= kLutClose;
      for (const U8String& br : r.branch_keywords) {
        if (!br.empty()) {
          m_scope_lut_[static_cast<unsigned char>(br[0])] |= kLutBranch;
          m_has_scope_branches_ = true;
          unique_branches.insert(br);
        }
      }
    }

    std::sort(m_scope_open_rules_.begin(), m_scope_open_rules_.end(),
      [](const ScopeRule* a, const ScopeRule* b) {
        if (a->start.size() != b->start.size()) return a->start.size() > b->start.size();
        return a->rule_id < b->rule_id;
      });
    std::sort(m_scope_close_rules_.begin(), m_scope_close_rules_.end(),
      [](const ScopeRule* a, const ScopeRule* b) {
        if (a->end.size() != b->end.size()) return a->end.size() > b->end.size();
        return a->rule_id < b->rule_id;
      });

    m_branch_tokens_ordered_.assign(unique_branches.begin(), unique_branches.end());
    std::sort(m_branch_tokens_ordered_.begin(), m_branch_tokens_ordered_.end(),
      [](const U8String& a, const U8String& b) {
        if (a.size() != b.size()) return a.size() > b.size();
        return a < b;
      });

    m_use_dyck_for_scopes_ = !m_scope_open_rules_.empty() && !has_indent_start;
  }

  void DyckStructureTree::reset() {
    m_total_lines_ = m_source_ == nullptr ? 0 : m_source_->lineCount();
    m_frontier_line_ = 0;
    m_dirty_from_line_ = 0;
    m_fallback_checkpoints_.clear();
    m_fallback_checkpoints_.push_back({});
    buildInitialTree(m_total_lines_);
  }

  void DyckStructureTree::buildInitialTree(uint32_t total_lines) {
    m_root_.reset();
    if (total_lines == 0) {
      return;
    }
    m_root_ = buildSubtree(total_lines);
  }

  UniquePtr<DyckStructureTree::Node> DyckStructureTree::buildSubtree(uint32_t line_count) {
    if (line_count <= kLeafMaxLines) {
      auto leaf = makeUniquePtr<Node>();
      leaf->is_leaf = true;
      leaf->valid = false;
      leaf->line_count = line_count;
      return leaf;
    }
    uint32_t num_leaves = (line_count + kLeafMaxLines - 1) / kLeafMaxLines;
    size_t child_count = std::min<size_t>(kNodeMaxChildren, num_leaves);
    if (child_count < 2) child_count = 2;

    auto node = makeUniquePtr<Node>();
    node->is_leaf = false;
    node->valid = false;
    node->line_count = line_count;
    node->children.reserve(child_count);

    uint32_t remaining = line_count;
    for (size_t i = 0; i < child_count; ++i) {
      size_t left_children = child_count - i;
      uint32_t share = (remaining + static_cast<uint32_t>(left_children) - 1) / static_cast<uint32_t>(left_children);
      if (share == 0) break;
      auto child = buildSubtree(share);
      child->parent = node.get();
      node->children.push_back(std::move(child));
      remaining -= share;
    }
    return node;
  }

  void DyckStructureTree::recomputeInternalNode(Node* node) {
    if (node == nullptr || node->is_leaf) return;
    uint32_t lines = 0;
    bool all_valid = !node->children.empty();
    DyckSummary b_acc;
    DyckSummary s_acc;
    DyckSummary tmp;
    int32_t prev_b_exit = -1;
    int32_t prev_s_exit = -1;
    bool first = true;
    for (const UniquePtr<Node>& ch : node->children) {
      lines += ch->line_count;
      if (!ch->valid) {
        all_valid = false;
      }
      if (all_valid) {
        if (first) {
          b_acc = ch->bracket_summary;
          s_acc = ch->scope_summary;
          prev_b_exit = ch->bracket_exit_skip_id;
          prev_s_exit = ch->scope_exit_skip_id;
          first = false;
        } else if (ch->bracket_entry_skip_id != prev_b_exit || ch->scope_entry_skip_id != prev_s_exit) {
          // Adjacent children disagree on multi-line skip state (e.g. an intervening leaf was erased),
          // so this internal summary cannot be treated as valid until advance() propagates the skip state.
          all_valid = false;
        } else {
          DyckSummary::combine(b_acc, ch->bracket_summary, tmp);
          b_acc = std::move(tmp);
          DyckSummary::combine(s_acc, ch->scope_summary, tmp);
          s_acc = std::move(tmp);
          prev_b_exit = ch->bracket_exit_skip_id;
          prev_s_exit = ch->scope_exit_skip_id;
        }
      }
    }
    node->line_count = lines;
    node->valid = all_valid;
    if (all_valid) {
      node->bracket_entry_skip_id = node->children.front()->bracket_entry_skip_id;
      node->bracket_exit_skip_id = node->children.back()->bracket_exit_skip_id;
      node->scope_entry_skip_id = node->children.front()->scope_entry_skip_id;
      node->scope_exit_skip_id = node->children.back()->scope_exit_skip_id;
      node->bracket_summary = std::move(b_acc);
      node->scope_summary = std::move(s_acc);
    } else {
      node->bracket_summary.clear();
      node->scope_summary.clear();
    }
  }

  void DyckStructureTree::bubbleUp(Node* node) {
    Node* cur = node;
    while (cur != nullptr) {
      if (!cur->is_leaf) {
        recomputeInternalNode(cur);
      }
      cur = cur->parent;
    }
  }

  DyckStructureTree::LeafLocate DyckStructureTree::locateLeaf(uint32_t line) const {
    if (m_root_ == nullptr || m_total_lines_ == 0) {
      return {nullptr, 0};
    }
    if (line >= m_total_lines_) {
      line = m_total_lines_ - 1;
    }
    Node* cur = m_root_.get();
    uint32_t offset = 0;
    while (!cur->is_leaf) {
      bool found = false;
      for (const UniquePtr<Node>& ch : cur->children) {
        if (line < offset + ch->line_count) {
          cur = ch.get();
          found = true;
          break;
        }
        offset += ch->line_count;
      }
      if (!found) {
        offset -= cur->children.back()->line_count;
        cur = cur->children.back().get();
      }
    }
    return {cur, offset};
  }

  DyckStructureTree::Node* DyckStructureTree::nextLeaf(Node* leaf, uint32_t& in_out_leaf_start) const {
    if (leaf == nullptr) return nullptr;
    uint32_t next_start = in_out_leaf_start + leaf->line_count;
    if (next_start >= m_total_lines_) return nullptr;
    Node* cur = leaf;
    while (cur->parent != nullptr) {
      Node* p = cur->parent;
      size_t idx = 0;
      while (idx < p->children.size() && p->children[idx].get() != cur) ++idx;
      if (idx + 1 < p->children.size()) {
        Node* down = p->children[idx + 1].get();
        while (!down->is_leaf) {
          down = down->children.front().get();
        }
        in_out_leaf_start = next_start;
        return down;
      }
      cur = p;
    }
    return nullptr;
  }

  DyckStructureTree::Node* DyckStructureTree::prevLeaf(Node* leaf, uint32_t& in_out_leaf_start) const {
    if (leaf == nullptr || in_out_leaf_start == 0) return nullptr;
    Node* cur = leaf;
    while (cur->parent != nullptr) {
      Node* p = cur->parent;
      size_t idx = 0;
      while (idx < p->children.size() && p->children[idx].get() != cur) ++idx;
      if (idx > 0) {
        Node* down = p->children[idx - 1].get();
        while (!down->is_leaf) {
          down = down->children.back().get();
        }
        in_out_leaf_start -= down->line_count;
        return down;
      }
      cur = p;
    }
    return nullptr;
  }

  void DyckStructureTree::splitNode(Node* node) {
    if (node == nullptr) return;
    if (node->is_leaf) {
      if (node->line_count <= kLeafMaxLines) return;
      List<UniquePtr<Node>> new_leaves;
      uint32_t remaining = node->line_count;
      uint32_t first_share = std::min<uint32_t>(kLeafMaxLines, remaining);
      node->line_count = first_share;
      node->valid = false;
      remaining -= first_share;
      while (remaining > 0) {
        uint32_t take = std::min<uint32_t>(kLeafMaxLines, remaining);
        auto extra = makeUniquePtr<Node>();
        extra->is_leaf = true;
        extra->valid = false;
        extra->line_count = take;
        new_leaves.push_back(std::move(extra));
        remaining -= take;
      }
      if (node->parent == nullptr) {
        auto new_root = makeUniquePtr<Node>();
        new_root->is_leaf = false;
        new_root->valid = false;
        m_root_->parent = new_root.get();
        new_root->children.push_back(std::move(m_root_));
        for (auto& nl : new_leaves) {
          nl->parent = new_root.get();
          new_root->children.push_back(std::move(nl));
        }
        m_root_ = std::move(new_root);
        recomputeInternalNode(m_root_.get());
        splitNode(m_root_.get());
      } else {
        Node* p = node->parent;
        size_t idx = 0;
        while (idx < p->children.size() && p->children[idx].get() != node) ++idx;
        for (auto& nl : new_leaves) {
          nl->parent = p;
        }
        p->children.insert(
          p->children.begin() + static_cast<ptrdiff_t>(idx + 1),
          std::make_move_iterator(new_leaves.begin()),
          std::make_move_iterator(new_leaves.end()));
        recomputeInternalNode(p);
        splitNode(p);
      }
      return;
    }

    if (node->children.size() <= kNodeMaxChildren) {
      bubbleUp(node);
      return;
    }
    List<UniquePtr<Node>> extra_nodes;
    size_t pos = kNodeMaxChildren / 2;
    while (pos < node->children.size()) {
      size_t end = std::min(pos + kNodeMaxChildren / 2, node->children.size());
      auto sibling = makeUniquePtr<Node>();
      sibling->is_leaf = false;
      sibling->children.reserve(end - pos);
      for (size_t i = pos; i < end; ++i) {
        node->children[i]->parent = sibling.get();
        sibling->children.push_back(std::move(node->children[i]));
      }
      recomputeInternalNode(sibling.get());
      extra_nodes.push_back(std::move(sibling));
      pos = end;
    }
    node->children.resize(kNodeMaxChildren / 2);
    recomputeInternalNode(node);

    if (node->parent == nullptr) {
      auto new_root = makeUniquePtr<Node>();
      new_root->is_leaf = false;
      m_root_->parent = new_root.get();
      new_root->children.push_back(std::move(m_root_));
      for (auto& sib : extra_nodes) {
        sib->parent = new_root.get();
        new_root->children.push_back(std::move(sib));
      }
      m_root_ = std::move(new_root);
      recomputeInternalNode(m_root_.get());
      splitNode(m_root_.get());
    } else {
      Node* p = node->parent;
      size_t idx = 0;
      while (idx < p->children.size() && p->children[idx].get() != node) ++idx;
      for (auto& sib : extra_nodes) {
        sib->parent = p;
      }
      p->children.insert(
        p->children.begin() + static_cast<ptrdiff_t>(idx + 1),
        std::make_move_iterator(extra_nodes.begin()),
        std::make_move_iterator(extra_nodes.end()));
      recomputeInternalNode(p);
      splitNode(p);
    }
  }

  void DyckStructureTree::removeEmptyLeavesAndShrinkRoot() {
    while (m_root_ != nullptr && !m_root_->is_leaf) {
      if (m_root_->children.empty()) {
        m_root_.reset();
        break;
      }
      if (m_root_->children.size() == 1) {
        m_root_ = std::move(m_root_->children[0]);
        m_root_->parent = nullptr;
      } else {
        break;
      }
    }
  }

  void DyckStructureTree::applyLineEdit(uint32_t start_line, uint32_t old_end_line,
                                        uint32_t new_end_line, uint32_t new_total_lines) {
    // Invalidate fallback checkpoints strictly after start_line
    m_fallback_checkpoints_.erase(
      std::remove_if(m_fallback_checkpoints_.begin(), m_fallback_checkpoints_.end(),
        [start_line](const FallbackCheckpoint& cp) { return cp.line > start_line; }),
      m_fallback_checkpoints_.end());
    if (m_fallback_checkpoints_.empty()) {
      m_fallback_checkpoints_.push_back({});
    }

    if (new_total_lines == 0) {
      m_total_lines_ = 0;
      m_frontier_line_ = 0;
      m_dirty_from_line_ = 0;
      m_root_.reset();
      return;
    }
    if (m_root_ == nullptr || m_total_lines_ == 0) {
      m_total_lines_ = new_total_lines;
      m_frontier_line_ = 0;
      m_dirty_from_line_ = 0;
      buildInitialTree(new_total_lines);
      return;
    }

    const int64_t delta = static_cast<int64_t>(new_end_line) - static_cast<int64_t>(old_end_line);
    const uint32_t clamped_start = std::min(start_line, m_total_lines_ - 1);
    const uint32_t clamped_old_end = std::min(old_end_line, m_total_lines_ - 1);

    LeafLocate first = locateLeaf(clamped_start);
    LeafLocate last = locateLeaf(clamped_old_end);
    // Any mutation inside first.leaf invalidates the entire leaf starting at first.leaf_start_line,
    // so the dirty watermark must pull back to the leaf boundary rather than clamped_start.
    uint32_t dirty_anchor = first.leaf_start_line;

    if (first.leaf == last.leaf) {
      int64_t updated = static_cast<int64_t>(first.leaf->line_count) + delta;
      first.leaf->line_count = updated <= 0 ? 0 : static_cast<uint32_t>(updated);
      first.leaf->valid = false;
      if (first.leaf->line_count == 0) {
        Node* p = first.leaf->parent;
        if (p == nullptr) {
          m_root_.reset();
        } else {
          auto it = std::find_if(p->children.begin(), p->children.end(),
            [&](const UniquePtr<Node>& c) { return c.get() == first.leaf; });
          if (it != p->children.end()) p->children.erase(it);
          bubbleUp(p);
          removeEmptyLeavesAndShrinkRoot();
        }
      } else if (first.leaf->line_count > kLeafMaxLines) {
        splitNode(first.leaf);
      } else {
        bubbleUp(first.leaf->parent);
      }
    } else {
      uint32_t keep_in_first = clamped_start - first.leaf_start_line;
      uint32_t remove_in_last = (clamped_old_end - last.leaf_start_line) + 1;
      uint32_t keep_in_last = last.leaf->line_count > remove_in_last ? (last.leaf->line_count - remove_in_last) : 0;
      uint32_t inserted_lines = new_end_line >= start_line ? (new_end_line - start_line + 1) : 0;

      List<Node*> middle_leaves;
      uint32_t cur_start = first.leaf_start_line;
      Node* cur = nextLeaf(first.leaf, cur_start);
      while (cur != nullptr && cur != last.leaf) {
        middle_leaves.push_back(cur);
        cur = nextLeaf(cur, cur_start);
      }

      first.leaf->line_count = keep_in_first + inserted_lines;
      first.leaf->valid = false;
      last.leaf->line_count = keep_in_last;
      last.leaf->valid = false;

      auto eraseNode = [&](Node* target) {
        Node* p = target->parent;
        while (p != nullptr) {
          auto it = std::find_if(p->children.begin(), p->children.end(),
            [target](const UniquePtr<Node>& c) { return c.get() == target; });
          if (it != p->children.end()) p->children.erase(it);
          if (p->children.empty() && p->parent != nullptr) {
            target = p;
            p = p->parent;
            continue;
          }
          bubbleUp(p);
          break;
        }
      };

      for (Node* mid : middle_leaves) {
        eraseNode(mid);
      }
      if (first.leaf->line_count == 0) {
        eraseNode(first.leaf);
      } else if (first.leaf->line_count > kLeafMaxLines) {
        splitNode(first.leaf);
      } else {
        bubbleUp(first.leaf->parent);
      }
      if (last.leaf->line_count == 0) {
        eraseNode(last.leaf);
      } else {
        bubbleUp(last.leaf->parent);
      }
      removeEmptyLeavesAndShrinkRoot();
    }

    m_total_lines_ = new_total_lines;
    if (m_root_ == nullptr && m_total_lines_ > 0) {
      buildInitialTree(m_total_lines_);
      m_frontier_line_ = 0;
      m_dirty_from_line_ = 0;
      return;
    } else if (m_root_ != nullptr && m_root_->line_count != m_total_lines_) {
      if (m_total_lines_ > m_root_->line_count) {
        uint32_t extra = m_total_lines_ - m_root_->line_count;
        LeafLocate tail = locateLeaf(m_root_->line_count - 1);
        dirty_anchor = std::min(dirty_anchor, tail.leaf_start_line);
        tail.leaf->line_count += extra;
        tail.leaf->valid = false;
        if (tail.leaf->line_count > kLeafMaxLines) {
          splitNode(tail.leaf);
        } else {
          bubbleUp(tail.leaf->parent);
        }
      } else {
        buildInitialTree(m_total_lines_);
        m_frontier_line_ = 0;
        m_dirty_from_line_ = 0;
        return;
      }
    }

    if (m_frontier_line_ > clamped_old_end) {
      int64_t shifted = static_cast<int64_t>(m_frontier_line_) + delta;
      m_frontier_line_ = static_cast<uint32_t>(std::clamp<int64_t>(shifted, 0, m_total_lines_));
    } else {
      m_frontier_line_ = std::min(m_frontier_line_, dirty_anchor);
    }
    m_dirty_from_line_ = std::min(m_dirty_from_line_, dirty_anchor);
  }

  const ScopeSkipRule* DyckStructureTree::findBracketSkipById(int32_t id) const {
    if (id < 0 || m_rule_ == nullptr) return nullptr;
    for (const ScopeSkipRule* s : m_bracket_skips_) {
      if (s->rule_id == id) return s;
    }
    return nullptr;
  }

  const ScopeSkipRule* DyckStructureTree::findScopeSkipById(int32_t id) const {
    if (id < 0 || m_rule_ == nullptr) return nullptr;
    for (const ScopeSkipRule* s : m_scope_skips_) {
      if (s->rule_id == id) return s;
    }
    return nullptr;
  }

  void DyckStructureTree::scanLineBrackets(std::string_view text, uint32_t line, int32_t& in_out_skip_id,
                                           List<RawBracketEvent>& out_events) const {
    const char* raw = text.data();
    const size_t size = text.size();
    size_t pos = 0;
    const ScopeSkipRule* active_skip = findBracketSkipById(in_out_skip_id);

    while (pos < size) {
      if (active_skip != nullptr) {
        size_t end_pos = findSkipEndView(text, pos, *active_skip);
        if (end_pos == std::string_view::npos) {
          if (!active_skip->multi_line) {
            in_out_skip_id = -1;
          }
          return;
        }
        pos = end_pos;
        active_skip = nullptr;
        in_out_skip_id = -1;
        continue;
      }

      uint8_t mask = 0;
      while (pos < size) {
        mask = m_bracket_lut_[static_cast<unsigned char>(raw[pos])];
        if (mask != 0) break;
        ++pos;
      }
      if (pos >= size) break;

      if ((mask & kLutSkip) != 0) {
        bool skipped = false;
        for (const ScopeSkipRule* skip : m_bracket_skips_) {
          if (!matchesAtView(text, pos, skip->start)) continue;
          if (skip->kind == ScopeSkipKind::LINE_COMMENT) return;
          size_t end_pos = findSkipEndView(text, pos + skip->start.size(), *skip);
          if (end_pos == std::string_view::npos) {
            if (skip->multi_line) {
              in_out_skip_id = skip->rule_id;
            }
            return;
          }
          pos = end_pos;
          skipped = true;
          break;
        }
        if (skipped) continue;
      }

      bool handled = false;
      if ((mask & kLutClose) != 0) {
        for (const BracketRule* br : m_close_brackets_) {
          if (!matchesAtView(text, pos, br->end)) continue;
          out_events.push_back({line, static_cast<uint32_t>(pos), static_cast<uint16_t>(br->rule_id), false});
          pos += br->end.size();
          handled = true;
          break;
        }
        if (handled) continue;
      }

      if ((mask & kLutOpen) != 0) {
        for (const BracketRule* br : m_open_brackets_) {
          if (!matchesAtView(text, pos, br->start)) continue;
          out_events.push_back({line, static_cast<uint32_t>(pos), static_cast<uint16_t>(br->rule_id), true});
          pos += br->start.size();
          handled = true;
          break;
        }
        if (handled) continue;
      }

      ++pos;
    }
  }

  void DyckStructureTree::scanLineScopes(std::string_view text, uint32_t line, int32_t& in_out_skip_id,
                                         List<RawScopeEvent>& out_events) const {
    const char* raw = text.data();
    const size_t size = text.size();
    const bool blank = isBlankView(text);
    const int32_t indent_col = blank ? 0 : leadingWhitespaceCols(text, m_tab_size_);
    const int32_t indent_char = blank ? 0 : leadingWhitespaceChars(text);
    size_t pos = 0;
    const ScopeSkipRule* active_skip = findScopeSkipById(in_out_skip_id);

    while (pos < size) {
      if (active_skip != nullptr) {
        size_t end_pos = findSkipEndView(text, pos, *active_skip);
        if (end_pos == std::string_view::npos) {
          if (!active_skip->multi_line) in_out_skip_id = -1;
          return;
        }
        pos = end_pos;
        active_skip = nullptr;
        in_out_skip_id = -1;
        continue;
      }

      uint8_t mask = 0;
      while (pos < size) {
        mask = m_scope_lut_[static_cast<unsigned char>(raw[pos])];
        if (mask != 0) break;
        ++pos;
      }
      if (pos >= size) break;

      if ((mask & kLutSkip) != 0) {
        bool skipped = false;
        for (const ScopeSkipRule* skip : m_scope_skips_) {
          if (!matchesAtView(text, pos, skip->start)) continue;
          if (skip->kind == ScopeSkipKind::LINE_COMMENT) return;
          size_t end_pos = findSkipEndView(text, pos + skip->start.size(), *skip);
          if (end_pos == std::string_view::npos) {
            if (skip->multi_line) in_out_skip_id = skip->rule_id;
            return;
          }
          pos = end_pos;
          skipped = true;
          break;
        }
        if (skipped) continue;
      }

      bool handled = false;
      if ((mask & kLutClose) != 0) {
        for (const ScopeRule* sr : m_scope_close_rules_) {
          if (!matchesScopeRuleToken(text, pos, sr->end, sr->kind)) continue;
          const uint16_t rid = static_cast<uint16_t>(sr->rule_id);
          const uint16_t cg = m_scope_close_group_by_rule_id_[rid];
          out_events.push_back({line, static_cast<uint32_t>(pos), static_cast<uint16_t>(sr->end.size()),
                                indent_col, indent_char, rid, cg, 1});
          pos += sr->end.size();
          handled = true;
          break;
        }
        if (handled) continue;
      }

      if (m_has_scope_branches_ && (mask & kLutBranch) != 0) {
        for (const U8String& br : m_branch_tokens_ordered_) {
          if (!matchesAtView(text, pos, br)) continue;
          if (isWordLiteral(br) && !hasWordBoundaryView(text, pos, br)) continue;
          out_events.push_back({line, static_cast<uint32_t>(pos), static_cast<uint16_t>(br.size()),
                                indent_col, indent_char, 0, 0, 2});
          pos += br.size();
          handled = true;
          break;
        }
        if (handled) continue;
      }

      if ((mask & kLutOpen) != 0) {
        for (const ScopeRule* sr : m_scope_open_rules_) {
          if (!matchesScopeRuleToken(text, pos, sr->start, sr->kind)) continue;
          const uint16_t rid = static_cast<uint16_t>(sr->rule_id);
          const uint16_t cg = m_scope_close_group_by_rule_id_[rid];
          out_events.push_back({line, static_cast<uint32_t>(pos), static_cast<uint16_t>(sr->start.size()),
                                indent_col, indent_char, rid, cg, 0});
          pos += sr->start.size();
          handled = true;
          break;
        }
        if (handled) continue;
      }

      ++pos;
    }
  }

  void DyckStructureTree::summarizeLeaf(Node* leaf, uint32_t leaf_start_line,
                                        int32_t bracket_entry_skip_id, int32_t scope_entry_skip_id) {
    leaf->bracket_entry_skip_id = bracket_entry_skip_id;
    leaf->scope_entry_skip_id = scope_entry_skip_id;
    leaf->bracket_summary.clear();
    leaf->scope_summary.clear();

    int32_t b_skip = bracket_entry_skip_id;
    int32_t s_skip = scope_entry_skip_id;
    List<RawBracketEvent> b_events;
    List<RawScopeEvent> s_events;
    const bool do_brackets = !m_open_brackets_.empty();
    const bool do_scopes = m_use_dyck_for_scopes_;

    for (uint32_t i = 0; i < leaf->line_count; ++i) {
      std::string_view line_view;
      if (!m_source_->readLine(leaf_start_line + i, line_view, m_line_scratch_)) {
        continue;
      }
      if (do_brackets) {
        b_events.clear();
        scanLineBrackets(line_view, leaf_start_line + i, b_skip, b_events);
        for (const RawBracketEvent& ev : b_events) {
          if (ev.is_open) {
            DyckSummary::pushRun(leaf->bracket_summary.unmatched_opens, ev.rule_id, 1);
            leaf->bracket_summary.total_opens += 1;
          } else {
            applyCloseRun(leaf->bracket_summary.unmatched_opens, leaf->bracket_summary.total_opens,
                          leaf->bracket_summary.unmatched_closes, leaf->bracket_summary.total_closes,
                          leaf->bracket_summary.has_crossed, ev.rule_id, 1);
          }
        }
      }
      if (do_scopes) {
        s_events.clear();
        scanLineScopes(line_view, leaf_start_line + i, s_skip, s_events);
        for (const RawScopeEvent& ev : s_events) {
          if (ev.kind == 0) {
            DyckSummary::pushRun(leaf->scope_summary.unmatched_opens, ev.close_group_id, 1);
            leaf->scope_summary.total_opens += 1;
          } else if (ev.kind == 1) {
            applyCloseRun(leaf->scope_summary.unmatched_opens, leaf->scope_summary.total_opens,
                          leaf->scope_summary.unmatched_closes, leaf->scope_summary.total_closes,
                          leaf->scope_summary.has_crossed, ev.close_group_id, 1);
          }
        }
      }
    }
    leaf->bracket_exit_skip_id = b_skip;
    leaf->scope_exit_skip_id = s_skip;
    leaf->valid = true;
  }

  AdvanceResult DyckStructureTree::advance(uint32_t target_line, const InternalBudget& budget) {
    AdvanceResult res;
    if (m_root_ == nullptr || m_total_lines_ == 0 || m_source_ == nullptr) {
      res.status = AdvanceStatus::COMPLETE;
      res.exact_frontier_line = 0;
      return res;
    }
    uint32_t clamped_target = std::min(target_line, m_total_lines_ - 1);
    uint32_t exact_frontier = std::min(m_dirty_from_line_, m_frontier_line_);
    if (exact_frontier > clamped_target) {
      res.status = AdvanceStatus::COMPLETE;
      res.exact_frontier_line = exact_frontier;
      return res;
    }

    const auto start_tp = std::chrono::steady_clock::now();
    LeafLocate loc = locateLeaf(exact_frontier);
    Node* cur_leaf = loc.leaf;
    uint32_t cur_start = loc.leaf_start_line;

    int32_t cur_b_skip = -1;
    int32_t cur_s_skip = -1;
    if (cur_start > 0) {
      uint32_t prev_start = cur_start;
      Node* prev = prevLeaf(cur_leaf, prev_start);
      if (prev != nullptr && prev->valid) {
        cur_b_skip = prev->bracket_exit_skip_id;
        cur_s_skip = prev->scope_exit_skip_id;
      }
    }

    uint32_t processed_lines = 0;
    uint64_t processed_bytes = 0;

    while (cur_leaf != nullptr && cur_start <= clamped_target) {
      if (budget.isCancelled()) {
        res.status = AdvanceStatus::CANCELLED;
        break;
      }
      if (budget.max_lines > 0 && processed_lines >= budget.max_lines) {
        res.status = AdvanceStatus::BUDGET_EXCEEDED;
        break;
      }
      if (budget.max_bytes > 0 && processed_bytes >= budget.max_bytes) {
        res.status = AdvanceStatus::BUDGET_EXCEEDED;
        break;
      }
      if (budget.max_microseconds > 0 && processed_lines > 0) {
        auto elapsed = std::chrono::duration_cast<std::chrono::microseconds>(
          std::chrono::steady_clock::now() - start_tp).count();
        if (static_cast<uint64_t>(elapsed) >= budget.max_microseconds) {
          res.status = AdvanceStatus::BUDGET_EXCEEDED;
          break;
        }
      }

      if (cur_leaf->valid
          && cur_leaf->bracket_entry_skip_id == cur_b_skip
          && cur_leaf->scope_entry_skip_id == cur_s_skip) {
        // Climb to the highest valid ancestor subtree whose leftmost leaf is cur_leaf.
        // Because recomputeInternalNode enforces both leaf validity and adjacent skip-state continuity,
        // skipping the entire subtree in O(log N) is exact and never bypasses later dirty leaves.
        Node* skip_node = cur_leaf;
        while (skip_node->parent != nullptr
               && skip_node->parent->valid
               && skip_node->parent->children.front().get() == skip_node) {
          skip_node = skip_node->parent;
        }
        cur_b_skip = skip_node->bracket_exit_skip_id;
        cur_s_skip = skip_node->scope_exit_skip_id;
        uint32_t next_start = cur_start + skip_node->line_count;
        m_dirty_from_line_ = std::max(m_dirty_from_line_, next_start);
        m_frontier_line_ = std::max(m_frontier_line_, next_start);
        if (next_start > clamped_target || next_start >= m_total_lines_) {
          break;
        }
        loc = locateLeaf(next_start);
        cur_leaf = loc.leaf;
        cur_start = loc.leaf_start_line;
        continue;
      }

      summarizeLeaf(cur_leaf, cur_start, cur_b_skip, cur_s_skip);
      bubbleUp(cur_leaf->parent);
      cur_b_skip = cur_leaf->bracket_exit_skip_id;
      cur_s_skip = cur_leaf->scope_exit_skip_id;
      processed_lines += cur_leaf->line_count;
      processed_bytes += cur_leaf->line_count * 32;

      uint32_t leaf_end = cur_start + cur_leaf->line_count;
      m_dirty_from_line_ = std::max(m_dirty_from_line_, leaf_end);
      m_frontier_line_ = std::max(m_frontier_line_, leaf_end);
      if (!res.has_state_change) {
        res.has_state_change = true;
        res.changed_start_line = cur_start;
        res.changed_line_count = cur_leaf->line_count;
      } else {
        uint32_t prev_end = res.changed_start_line + res.changed_line_count;
        uint32_t new_start = std::min(res.changed_start_line, cur_start);
        uint32_t new_end = std::max(prev_end, leaf_end);
        res.changed_start_line = new_start;
        res.changed_line_count = new_end - new_start;
      }

      cur_leaf = nextLeaf(cur_leaf, cur_start);
    }

    res.processed_lines = processed_lines;
    res.exact_frontier_line = std::min(m_frontier_line_, m_dirty_from_line_);
    return res;
  }

  void DyckStructureTree::computePrefixBeforeLeaf(Node* leaf, DyckSummary& out_bracket_prefix,
                                                  DyckSummary& out_scope_prefix,
                                                  int32_t& out_bracket_entry_skip_id,
                                                  int32_t& out_scope_entry_skip_id) const {
    out_bracket_prefix.clear();
    out_scope_prefix.clear();
    out_bracket_entry_skip_id = leaf != nullptr ? leaf->bracket_entry_skip_id : -1;
    out_scope_entry_skip_id = leaf != nullptr ? leaf->scope_entry_skip_id : -1;
    if (leaf == nullptr) return;

    // Collect left sibling subtrees bottom-up, then combine them left-to-right to produce the exact
    // prefix summary for [0, leaf_start_line) in O(log N) without rescanning preceding lines.
    List<const Node*> left_siblings;
    const Node* cur = leaf;
    while (cur->parent != nullptr) {
      const Node* p = cur->parent;
      size_t idx = 0;
      while (idx < p->children.size() && p->children[idx].get() != cur) ++idx;
      for (size_t i = idx; i-- > 0;) {
        left_siblings.push_back(p->children[i].get());
      }
      cur = p;
    }

    DyckSummary tmp;
    for (size_t i = left_siblings.size(); i-- > 0;) {
      const Node* s = left_siblings[i];
      if (!s->valid) continue;
      DyckSummary::combine(out_bracket_prefix, s->bracket_summary, tmp);
      out_bracket_prefix = std::move(tmp);
      DyckSummary::combine(out_scope_prefix, s->scope_summary, tmp);
      out_scope_prefix = std::move(tmp);
    }
  }

  // Locate the closing partner of an unmatched open bracket in O(log N) by walking right sibling subtrees,
  // testing monoid cancellation against each subtree summary, and descending only into the single matching leaf.
  bool DyckStructureTree::searchPartnerRight(Node* start_leaf, uint32_t start_leaf_line,
                                             const List<uint16_t>& remaining_stack_after_target, uint16_t target_rule_id,
                                             const InternalBudget& budget, uint32_t& in_out_budget_used_lines,
                                             RawBracketEvent& out_partner, bool& out_budget_stopped) {
    out_budget_stopped = false;
    List<uint16_t> stack;
    stack.reserve(remaining_stack_after_target.size() + 16);
    stack.push_back(target_rule_id);
    stack.insert(stack.end(), remaining_stack_after_target.begin(), remaining_stack_after_target.end());

    Node* cur = start_leaf;
    uint32_t cur_end_line = start_leaf_line + start_leaf->line_count;
    int32_t expected_b_skip = start_leaf->bracket_exit_skip_id;
    while (cur != nullptr && cur->parent != nullptr) {
      Node* p = cur->parent;
      size_t idx = 0;
      while (idx < p->children.size() && p->children[idx].get() != cur) ++idx;
      for (size_t s_idx = idx + 1; s_idx < p->children.size(); ++s_idx) {
        Node* sib = p->children[s_idx].get();
        uint32_t sib_start = cur_end_line;
        uint32_t sib_end = sib_start + sib->line_count;
        cur_end_line = sib_end;

        if (!sib->valid || sib->bracket_entry_skip_id != expected_b_skip) {
          if (budget.isCancelled()) {
            out_budget_stopped = true;
            return false;
          }
          if (budget.max_lines > 0
              && (in_out_budget_used_lines >= budget.max_lines
                  || (in_out_budget_used_lines > 0 && in_out_budget_used_lines + sib->line_count > budget.max_lines))) {
            out_budget_stopped = true;
            return false;
          }
          InternalBudget rem_budget = budget;
          if (budget.max_lines > 0) {
            rem_budget.max_lines = budget.max_lines - in_out_budget_used_lines;
          }
          AdvanceResult adv = advance(sib_end - 1, rem_budget);
          in_out_budget_used_lines += adv.processed_lines;
          if (adv.status != AdvanceStatus::COMPLETE || !sib->valid || sib->bracket_entry_skip_id != expected_b_skip) {
            out_budget_stopped = true;
            return false;
          }
        }
        expected_b_skip = sib->bracket_exit_skip_id;

        List<uint16_t> test_stack = stack;
        if (simulateCancelRight(test_stack, sib->bracket_summary.unmatched_closes)) {
          Node* down = sib;
          uint32_t down_start = sib_start;
          while (!down->is_leaf) {
            for (const UniquePtr<Node>& ch : down->children) {
              List<uint16_t> ch_test = stack;
              if (simulateCancelRight(ch_test, ch->bracket_summary.unmatched_closes)) {
                down = ch.get();
                break;
              }
              stack = std::move(ch_test);
              simulatePushOpens(stack, ch->bracket_summary.unmatched_opens);
              down_start += ch->line_count;
            }
          }
          int32_t skip = down->bracket_entry_skip_id;
          List<RawBracketEvent> events;
          for (uint32_t i = 0; i < down->line_count; ++i) {
            std::string_view line_view;
            if (!m_source_->readLine(down_start + i, line_view, m_line_scratch_)) continue;
            events.clear();
            scanLineBrackets(line_view, down_start + i, skip, events);
            for (const RawBracketEvent& ev : events) {
              if (ev.is_open) {
                stack.push_back(ev.rule_id);
              } else {
                for (int32_t k = static_cast<int32_t>(stack.size()) - 1; k >= 0; --k) {
                  if (stack[static_cast<size_t>(k)] == ev.rule_id) {
                    if (k == 0) {
                      out_partner = ev;
                      return true;
                    }
                    stack.resize(static_cast<size_t>(k));
                    break;
                  }
                }
              }
            }
          }
          return false;
        }

        stack = std::move(test_stack);
        simulatePushOpens(stack, sib->bracket_summary.unmatched_opens);
      }
      cur = p;
    }
    return false;
  }

  // Mirror of searchPartnerRight: walk left sibling subtrees right-to-left using reversed unmatched closes
  // to locate the opening partner of a visible closing bracket in O(log N).
  bool DyckStructureTree::searchPartnerLeft(Node* start_leaf, uint32_t start_leaf_line,
                                            const List<uint16_t>& preceding_unmatched_closes_rev, uint16_t target_rule_id,
                                            RawBracketEvent& out_partner) {
    List<uint16_t> rev_closes;
    rev_closes.reserve(preceding_unmatched_closes_rev.size() + 16);
    rev_closes.push_back(target_rule_id);
    rev_closes.insert(rev_closes.end(), preceding_unmatched_closes_rev.begin(), preceding_unmatched_closes_rev.end());

    Node* cur = start_leaf;
    uint32_t cur_start_line = start_leaf_line;
    while (cur != nullptr && cur->parent != nullptr) {
      Node* p = cur->parent;
      size_t idx = 0;
      while (idx < p->children.size() && p->children[idx].get() != cur) ++idx;
      for (size_t s_idx = idx; s_idx-- > 0;) {
        Node* sib = p->children[s_idx].get();
        uint32_t sib_start = cur_start_line - sib->line_count;
        cur_start_line = sib_start;

        if (!sib->valid) return false;

        List<uint16_t> test_rev = rev_closes;
        if (simulateCancelLeft(test_rev, sib->bracket_summary.unmatched_opens)) {
          Node* down = sib;
          uint32_t down_end = sib_start + sib->line_count;
          while (!down->is_leaf) {
            for (size_t c_idx = down->children.size(); c_idx-- > 0;) {
              Node* ch = down->children[c_idx].get();
              uint32_t ch_start = down_end - ch->line_count;
              List<uint16_t> ch_test = rev_closes;
              if (simulateCancelLeft(ch_test, ch->bracket_summary.unmatched_opens)) {
                down = ch;
                down_end = ch_start + ch->line_count;
                break;
              }
              rev_closes = std::move(ch_test);
              simulatePushClosesRev(rev_closes, ch->bracket_summary.unmatched_closes);
              down_end = ch_start;
            }
          }
          uint32_t down_start = down_end - down->line_count;
          int32_t skip = down->bracket_entry_skip_id;
          List<RawBracketEvent> leaf_opens;
          List<RawBracketEvent> events;
          for (uint32_t i = 0; i < down->line_count; ++i) {
            std::string_view line_view;
            if (!m_source_->readLine(down_start + i, line_view, m_line_scratch_)) continue;
            events.clear();
            scanLineBrackets(line_view, down_start + i, skip, events);
            for (const RawBracketEvent& ev : events) {
              if (ev.is_open) {
                leaf_opens.push_back(ev);
              } else {
                for (int32_t k = static_cast<int32_t>(leaf_opens.size()) - 1; k >= 0; --k) {
                  if (leaf_opens[static_cast<size_t>(k)].rule_id == ev.rule_id) {
                    leaf_opens.resize(static_cast<size_t>(k));
                    break;
                  }
                }
              }
            }
          }
          for (size_t i = leaf_opens.size(); i-- > 0;) {
            const RawBracketEvent& open_ev = leaf_opens[i];
            for (int32_t k = static_cast<int32_t>(rev_closes.size()) - 1; k >= 0; --k) {
              if (rev_closes[static_cast<size_t>(k)] == open_ev.rule_id) {
                if (k == 0) {
                  out_partner = open_ev;
                  return true;
                }
                rev_closes.resize(static_cast<size_t>(k));
                break;
              }
            }
          }
          return false;
        }

        rev_closes = std::move(test_rev);
        simulatePushClosesRev(rev_closes, sib->bracket_summary.unmatched_closes);
      }
      cur = p;
    }
    return false;
  }

  uint32_t DyckStructureTree::byteColToUnit(std::string_view text, uint32_t byte_col, ColumnUnit unit) const {
    if (byte_col > text.size()) byte_col = static_cast<uint32_t>(text.size());
    if (unit == ColumnUnit::UTF8_BYTES) return byte_col;
    std::string_view prefix(text.data(), byte_col);
    if (unit == ColumnUnit::UTF16_CODE_UNITS) return static_cast<uint32_t>(Utf8Util::countUtf16UnitsFast(prefix));
    return static_cast<uint32_t>(Utf8Util::countCharsFast(prefix));
  }

  Range DyckStructureTree::makeBracketRange(uint32_t line, uint32_t byte_col, uint16_t rule_id,
                                            bool is_open, ColumnUnit unit) const {
    std::string_view text;
    if (!m_source_->readLine(line, text, m_line_scratch_)) {
      return {};
    }
    const uint32_t col = byteColToUnit(text, byte_col, unit);
    uint32_t len = 1;
    if (rule_id < m_brackets_by_id_.size() && m_brackets_by_id_[rule_id] != nullptr) {
      const BracketRule* r = m_brackets_by_id_[rule_id];
      if (unit == ColumnUnit::UTF8_BYTES) {
        len = static_cast<uint32_t>(is_open ? r->start.size() : r->end.size());
      } else if (unit == ColumnUnit::UTF16_CODE_UNITS) {
        len = static_cast<uint32_t>(is_open ? r->start_utf16_len : r->end_utf16_len);
      } else {
        len = static_cast<uint32_t>(is_open ? r->start_char_len : r->end_char_len);
      }
    }
    Range range;
    range.start = {line, col};
    range.end = {line, col + len};
    return range;
  }

  void DyckStructureTree::queryBracketPairs(uint32_t start_line, uint32_t line_count, ColumnUnit column_unit,
                                            const InternalBudget& budget, BracketResult& out_result) {
    out_result.clear();
    out_result.total_line_count = m_total_lines_;
    if (m_root_ == nullptr || m_total_lines_ == 0 || line_count == 0 || start_line >= m_total_lines_) {
      out_result.start_line = std::min(start_line, m_total_lines_);
      return;
    }
    uint32_t actual_count = std::min(line_count, m_total_lines_ - start_line);
    uint32_t end_line = start_line + actual_count - 1;
    out_result.start_line = start_line;
    out_result.lines.resize(actual_count);
    if (m_open_brackets_.empty()) {
      return;
    }

    AdvanceResult init_adv = advance(end_line, budget);
    uint32_t budget_used_lines = init_adv.processed_lines;

    LeafLocate start_loc = locateLeaf(start_line);
    if (start_loc.leaf == nullptr || !start_loc.leaf->valid) {
      return;
    }

    DyckSummary b_prefix, s_prefix;
    int32_t skip_id = -1;
    int32_t unused_scope_skip = -1;
    computePrefixBeforeLeaf(start_loc.leaf, b_prefix, s_prefix, skip_id, unused_scope_skip);
    int32_t entry_depth = static_cast<int32_t>(b_prefix.total_opens);

    struct LocalOpen {
      RawBracketEvent ev;
      int32_t depth {0};
      int32_t vis_line {-1};
      int32_t vis_tok {-1};
    };
    List<LocalOpen> local_opens;
    List<uint16_t> local_unmatched_closes_before_vis;

    List<RawBracketEvent> line_events;
    for (uint32_t ln = start_loc.leaf_start_line; ln < start_line; ++ln) {
      std::string_view sv;
      if (!m_source_->readLine(ln, sv, m_line_scratch_)) continue;
      line_events.clear();
      scanLineBrackets(sv, ln, skip_id, line_events);
      for (const RawBracketEvent& ev : line_events) {
        if (ev.is_open) {
          local_opens.push_back({ev, entry_depth + static_cast<int32_t>(local_opens.size()), -1, -1});
        } else {
          int32_t m_idx = -1;
          for (int32_t i = static_cast<int32_t>(local_opens.size()) - 1; i >= 0; --i) {
            if (local_opens[static_cast<size_t>(i)].ev.rule_id == ev.rule_id) {
              m_idx = i;
              break;
            }
          }
          if (m_idx >= 0) {
            local_opens.resize(static_cast<size_t>(m_idx));
          } else {
            applyCloseRun(b_prefix.unmatched_opens, b_prefix.total_opens,
                          b_prefix.unmatched_closes, b_prefix.total_closes,
                          b_prefix.has_crossed, ev.rule_id, 1);
            entry_depth = static_cast<int32_t>(b_prefix.total_opens);
            local_unmatched_closes_before_vis.push_back(ev.rule_id);
          }
        }
      }
    }

    struct PendingClose {
      uint32_t vis_line_idx;
      uint32_t vis_tok_idx;
      uint16_t rule_id;
      List<uint16_t> preceding_closes_rev;
    };
    List<PendingClose> pending_left_closes;
    List<uint16_t> running_unmatched_closes = local_unmatched_closes_before_vis;

    for (uint32_t ln = start_line; ln <= end_line; ++ln) {
      std::string_view sv;
      if (!m_source_->readLine(ln, sv, m_line_scratch_)) continue;
      line_events.clear();
      scanLineBrackets(sv, ln, skip_id, line_events);
      const uint32_t vis_idx = ln - start_line;
      auto& line_tokens = out_result.lines[vis_idx].tokens;

      for (const RawBracketEvent& ev : line_events) {
        BracketToken tok;
        tok.range = makeBracketRange(ev.line, ev.byte_col, ev.rule_id, ev.is_open, column_unit);
        tok.kind = ev.is_open ? BracketKind::OPEN : BracketKind::CLOSE;

        if (ev.is_open) {
          tok.depth = entry_depth + static_cast<int32_t>(local_opens.size());
          tok.state = BracketMatchState::UNKNOWN;
          line_tokens.push_back(tok);
          local_opens.push_back({ev, tok.depth, static_cast<int32_t>(vis_idx),
                                 static_cast<int32_t>(line_tokens.size() - 1)});
        } else {
          int32_t m_idx = -1;
          for (int32_t i = static_cast<int32_t>(local_opens.size()) - 1; i >= 0; --i) {
            if (local_opens[static_cast<size_t>(i)].ev.rule_id == ev.rule_id) {
              m_idx = i;
              break;
            }
          }
          if (m_idx >= 0) {
            for (size_t k = static_cast<size_t>(m_idx) + 1; k < local_opens.size(); ++k) {
              if (local_opens[k].vis_line >= 0) {
                out_result.lines[static_cast<size_t>(local_opens[k].vis_line)]
                  .tokens[static_cast<size_t>(local_opens[k].vis_tok)].state = BracketMatchState::UNMATCHED;
              }
            }
            const LocalOpen& matched = local_opens[static_cast<size_t>(m_idx)];
            tok.depth = matched.depth;
            tok.state = BracketMatchState::MATCHED;
            tok.partner_range = makeBracketRange(matched.ev.line, matched.ev.byte_col,
                                                 matched.ev.rule_id, true, column_unit);
            if (matched.vis_line >= 0) {
              auto& open_tok = out_result.lines[static_cast<size_t>(matched.vis_line)]
                .tokens[static_cast<size_t>(matched.vis_tok)];
              open_tok.state = BracketMatchState::MATCHED;
              open_tok.partner_range = tok.range;
            }
            line_tokens.push_back(tok);
            local_opens.resize(static_cast<size_t>(m_idx));
          } else {
            DyckSummary temp_b = b_prefix;
            bool matched_prefix = popMatchingRun(temp_b.unmatched_opens, temp_b.total_opens, ev.rule_id);
            if (matched_prefix) {
              for (const LocalOpen& lo : local_opens) {
                if (lo.vis_line >= 0) {
                  out_result.lines[static_cast<size_t>(lo.vis_line)]
                    .tokens[static_cast<size_t>(lo.vis_tok)].state = BracketMatchState::UNMATCHED;
                }
              }
              local_opens.clear();
              b_prefix = std::move(temp_b);
              entry_depth = static_cast<int32_t>(b_prefix.total_opens);
              tok.depth = entry_depth;
              tok.state = BracketMatchState::MATCHED;
              line_tokens.push_back(tok);
              List<uint16_t> rev(running_unmatched_closes.rbegin(), running_unmatched_closes.rend());
              pending_left_closes.push_back({vis_idx, static_cast<uint32_t>(line_tokens.size() - 1),
                                             ev.rule_id, std::move(rev)});
              running_unmatched_closes.push_back(ev.rule_id);
            } else {
              tok.depth = entry_depth + static_cast<int32_t>(local_opens.size());
              tok.state = BracketMatchState::UNMATCHED;
              line_tokens.push_back(tok);
              running_unmatched_closes.push_back(ev.rule_id);
            }
          }
        }
      }
    }

    for (const PendingClose& pc : pending_left_closes) {
      RawBracketEvent partner;
      if (searchPartnerLeft(start_loc.leaf, start_loc.leaf_start_line,
                            pc.preceding_closes_rev, pc.rule_id, partner)) {
        out_result.lines[pc.vis_line_idx].tokens[pc.vis_tok_idx].partner_range =
          makeBracketRange(partner.line, partner.byte_col, partner.rule_id, true, column_unit);
      } else {
        out_result.lines[pc.vis_line_idx].tokens[pc.vis_tok_idx].state = BracketMatchState::UNMATCHED;
      }
    }

    bool has_visible_open = false;
    for (const LocalOpen& lo : local_opens) {
      if (lo.vis_line >= 0) {
        has_visible_open = true;
        break;
      }
    }
    if (has_visible_open) {
      LeafLocate end_loc = locateLeaf(end_line);
      uint32_t end_leaf_last = end_loc.leaf_start_line + end_loc.leaf->line_count - 1;
      for (uint32_t ln = end_line + 1; ln <= end_leaf_last; ++ln) {
        std::string_view sv;
        if (!m_source_->readLine(ln, sv, m_line_scratch_)) continue;
        line_events.clear();
        scanLineBrackets(sv, ln, skip_id, line_events);
        for (const RawBracketEvent& ev : line_events) {
          if (ev.is_open) {
            local_opens.push_back({ev, 0, -1, -1});
          } else {
            for (int32_t i = static_cast<int32_t>(local_opens.size()) - 1; i >= 0; --i) {
              if (local_opens[static_cast<size_t>(i)].ev.rule_id == ev.rule_id) {
                for (size_t k = static_cast<size_t>(i) + 1; k < local_opens.size(); ++k) {
                  if (local_opens[k].vis_line >= 0) {
                    out_result.lines[static_cast<size_t>(local_opens[k].vis_line)]
                      .tokens[static_cast<size_t>(local_opens[k].vis_tok)].state = BracketMatchState::UNMATCHED;
                  }
                }
                if (local_opens[static_cast<size_t>(i)].vis_line >= 0) {
                  auto& open_tok = out_result.lines[static_cast<size_t>(local_opens[static_cast<size_t>(i)].vis_line)]
                    .tokens[static_cast<size_t>(local_opens[static_cast<size_t>(i)].vis_tok)];
                  open_tok.state = BracketMatchState::MATCHED;
                  open_tok.partner_range = makeBracketRange(ev.line, ev.byte_col, ev.rule_id, false, column_unit);
                }
                local_opens.resize(static_cast<size_t>(i));
                break;
              }
            }
          }
        }
      }

      for (size_t i = 0; i < local_opens.size(); ++i) {
        const LocalOpen& lo = local_opens[i];
        if (lo.vis_line < 0) continue;
        List<uint16_t> trailing_stack;
        trailing_stack.reserve(local_opens.size() - i - 1);
        for (size_t j = i + 1; j < local_opens.size(); ++j) {
          trailing_stack.push_back(local_opens[j].ev.rule_id);
        }
        RawBracketEvent partner;
        bool budget_stopped = false;
        auto& open_tok = out_result.lines[static_cast<size_t>(lo.vis_line)]
          .tokens[static_cast<size_t>(lo.vis_tok)];
        if (searchPartnerRight(end_loc.leaf, end_loc.leaf_start_line,
                               trailing_stack, lo.ev.rule_id, budget, budget_used_lines,
                               partner, budget_stopped)) {
          open_tok.state = BracketMatchState::MATCHED;
          open_tok.partner_range = makeBracketRange(partner.line, partner.byte_col, partner.rule_id, false, column_unit);
        } else {
          open_tok.state = budget_stopped ? BracketMatchState::UNKNOWN : BracketMatchState::UNMATCHED;
        }
      }
    }
  }

  bool DyckStructureTree::findMatchingBracket(uint32_t line, uint32_t col, ColumnUnit column_unit,
                                              const InternalBudget& budget, Range& out_self, Range& out_partner) {
    if (m_root_ == nullptr || line >= m_total_lines_ || m_open_brackets_.empty()) {
      return false;
    }
    BracketResult single_line;
    queryBracketPairs(line, 1, column_unit, budget, single_line);
    if (single_line.lines.empty()) return false;
    for (const BracketToken& tok : single_line.lines[0].tokens) {
      if (col >= tok.range.start.column && col < tok.range.end.column) {
        if (tok.state == BracketMatchState::MATCHED) {
          out_self = tok.range;
          out_partner = tok.partner_range;
          return true;
        }
        return false;
      }
    }
    return false;
  }

  // Walk leftward through B-Tree sibling summaries to recover the k-th still-open enclosing scope
  // (counting from innermost = 0) before start_leaf in O(log N) per enclosing nesting level.
  bool DyckStructureTree::searchScopeOpenLeft(Node* start_leaf, uint32_t start_leaf_line,
                                              uint32_t target_open_index_from_right, RawScopeEvent& out_open) {
    uint32_t need_skip_opens = target_open_index_from_right;
    List<uint16_t> rev_closes;
    Node* cur = start_leaf;
    uint32_t cur_start_line = start_leaf_line;

    while (cur != nullptr && cur->parent != nullptr) {
      Node* p = cur->parent;
      size_t idx = 0;
      while (idx < p->children.size() && p->children[idx].get() != cur) ++idx;
      for (size_t s_idx = idx; s_idx-- > 0;) {
        Node* sib = p->children[s_idx].get();
        uint32_t sib_start = cur_start_line - sib->line_count;
        cur_start_line = sib_start;
        if (!sib->valid) return false;

        List<uint16_t> test_rev = rev_closes;
        uint32_t surviving_in_sib = 0;
        for (size_t r = sib->scope_summary.unmatched_opens.size(); r-- > 0;) {
          const DyckRun& run = sib->scope_summary.unmatched_opens[r];
          for (uint32_t c = 0; c < run.count; ++c) {
            bool cancelled = false;
            for (int32_t k = static_cast<int32_t>(test_rev.size()) - 1; k >= 0; --k) {
              if (test_rev[static_cast<size_t>(k)] == run.rule_id) {
                test_rev.resize(static_cast<size_t>(k));
                cancelled = true;
                break;
              }
            }
            if (!cancelled) ++surviving_in_sib;
          }
        }

        if (surviving_in_sib > need_skip_opens) {
          Node* down = sib;
          uint32_t down_end = sib_start + sib->line_count;
          while (!down->is_leaf) {
            for (size_t c_idx = down->children.size(); c_idx-- > 0;) {
              Node* ch = down->children[c_idx].get();
              uint32_t ch_start = down_end - ch->line_count;
              List<uint16_t> ch_rev = rev_closes;
              uint32_t ch_surv = 0;
              for (size_t r = ch->scope_summary.unmatched_opens.size(); r-- > 0;) {
                const DyckRun& run = ch->scope_summary.unmatched_opens[r];
                for (uint32_t c = 0; c < run.count; ++c) {
                  bool cancelled = false;
                  for (int32_t k = static_cast<int32_t>(ch_rev.size()) - 1; k >= 0; --k) {
                    if (ch_rev[static_cast<size_t>(k)] == run.rule_id) {
                      ch_rev.resize(static_cast<size_t>(k));
                      cancelled = true;
                      break;
                    }
                  }
                  if (!cancelled) ++ch_surv;
                }
              }
              if (ch_surv > need_skip_opens) {
                down = ch;
                down_end = ch_start + ch->line_count;
                break;
              }
              need_skip_opens -= ch_surv;
              rev_closes = std::move(ch_rev);
              simulatePushClosesRev(rev_closes, ch->scope_summary.unmatched_closes);
              down_end = ch_start;
            }
          }
          uint32_t down_start = down_end - down->line_count;
          int32_t skip = down->scope_entry_skip_id;
          List<RawScopeEvent> leaf_opens;
          List<RawScopeEvent> events;
          for (uint32_t i = 0; i < down->line_count; ++i) {
            std::string_view sv;
            if (!m_source_->readLine(down_start + i, sv, m_line_scratch_)) continue;
            events.clear();
            scanLineScopes(sv, down_start + i, skip, events);
            for (const RawScopeEvent& ev : events) {
              if (ev.kind == 0) leaf_opens.push_back(ev);
              else if (ev.kind == 1) {
                for (int32_t k = static_cast<int32_t>(leaf_opens.size()) - 1; k >= 0; --k) {
                  if (leaf_opens[static_cast<size_t>(k)].close_group_id == ev.close_group_id) {
                    leaf_opens.resize(static_cast<size_t>(k));
                    break;
                  }
                }
              }
            }
          }
          for (size_t i = leaf_opens.size(); i-- > 0;) {
            bool cancelled = false;
            for (int32_t k = static_cast<int32_t>(rev_closes.size()) - 1; k >= 0; --k) {
              if (rev_closes[static_cast<size_t>(k)] == leaf_opens[i].close_group_id) {
                rev_closes.resize(static_cast<size_t>(k));
                cancelled = true;
                break;
              }
            }
            if (!cancelled) {
              if (need_skip_opens == 0) {
                out_open = leaf_opens[i];
                return true;
              }
              --need_skip_opens;
            }
          }
          return false;
        }

        need_skip_opens -= surviving_in_sib;
        rev_closes = std::move(test_rev);
        simulatePushClosesRev(rev_closes, sib->scope_summary.unmatched_closes);
      }
      cur = p;
    }
    return false;
  }

  void DyckStructureTree::saveFallbackCheckpoint(uint32_t line, const FallbackScanState& state) {
    FallbackScanState cp_state = state;
    for (auto& sc : cp_state.scopes) {
      sc.guide_index = -1;
    }
    if (!m_fallback_checkpoints_.empty() && m_fallback_checkpoints_.back().line < line) {
      m_fallback_checkpoints_.push_back({line, std::move(cp_state)});
      return;
    }
    auto it = std::lower_bound(m_fallback_checkpoints_.begin(), m_fallback_checkpoints_.end(), line,
      [](const FallbackCheckpoint& cp, uint32_t target) { return cp.line < target; });
    if (it != m_fallback_checkpoints_.end() && it->line == line) {
      it->state = std::move(cp_state);
      return;
    }
    m_fallback_checkpoints_.insert(it, {line, std::move(cp_state)});
  }

  void DyckStructureTree::queryIndentGuidesFallback(uint32_t start_line, uint32_t end_line,
                                                    const InternalBudget& budget, IndentGuideResult& out_result) {
    // Restore nearest checkpoint <= start_line
    FallbackScanState state;
    uint32_t scan_from = 0;
    if (!m_fallback_checkpoints_.empty()) {
      auto it = std::upper_bound(m_fallback_checkpoints_.begin(), m_fallback_checkpoints_.end(), start_line,
        [](uint32_t target, const FallbackCheckpoint& cp) { return target < cp.line; });
      if (it != m_fallback_checkpoints_.begin()) {
        --it;
        state = it->state;
        scan_from = it->line;
      }
    }

    const bool indent_only = m_scope_open_rules_.empty();
    const auto start_tp = std::chrono::steady_clock::now();
    List<RawScopeEvent> evs;

    auto openGuide = [&](FallbackActiveScope& sc, int32_t nesting_level, bool continues_before) {
      if (sc.guide_index >= 0) return;
      IndentGuideLine g;
      g.column = sc.guide_column;
      g.start_line = continues_before
        ? static_cast<int32_t>(start_line)
        : std::max(sc.start_line, static_cast<int32_t>(start_line));
      g.end_line = g.start_line;
      g.nesting_level = nesting_level;
      g.scope_rule_id = sc.rule ? sc.rule->rule_id : -1;
      g.continues_before = continues_before;
      sc.guide_index = static_cast<int32_t>(out_result.guide_lines.size());
      out_result.guide_lines.push_back(std::move(g));
    };

    auto closeScope = [&](size_t idx, int32_t close_line, int32_t close_col, bool explicit_end, bool vis) {
      if (idx >= state.scopes.size()) return;
      FallbackActiveScope sc = std::move(state.scopes[idx]);
      if (explicit_end && vis) {
        sc.guide_column = std::min(sc.guide_column, close_col);
      }
      if (sc.guide_index >= 0) {
        auto& g = out_result.guide_lines[static_cast<size_t>(sc.guide_index)];
        g.column = sc.guide_column;
        g.end_line = std::min(close_line, static_cast<int32_t>(end_line));
        g.continues_after = close_line > static_cast<int32_t>(end_line);
        if (g.end_line < g.start_line) {
          g.end_line = g.start_line;
        }
      }
      state.scopes.erase(state.scopes.begin() + static_cast<ptrdiff_t>(idx));
    };

    for (uint32_t ln = scan_from; ln <= end_line; ++ln) {
      if (ln > scan_from && (ln % kFallbackCheckpointInterval) == 0) {
        saveFallbackCheckpoint(ln, state);
      }
      if ((ln & 63U) == 0) {
        if (budget.isCancelled()) break;
        if (budget.max_microseconds > 0 && ln > scan_from) {
          auto elapsed = std::chrono::duration_cast<std::chrono::microseconds>(
            std::chrono::steady_clock::now() - start_tp).count();
          if (static_cast<uint64_t>(elapsed) >= budget.max_microseconds) break;
        }
      }

      std::string_view sv;
      if (!m_source_->readLine(ln, sv, m_line_scratch_)) continue;
      const bool blank = isBlankView(sv);
      const int32_t indent_col = blank ? -1 : leadingWhitespaceCols(sv, m_tab_size_);
      const int32_t indent_char = blank ? -1 : leadingWhitespaceChars(sv);
      const bool vis = (ln >= start_line && ln <= end_line);

      if (!blank) {
        for (int32_t i = static_cast<int32_t>(state.scopes.size()) - 1; i >= 0; --i) {
          const FallbackActiveScope& sc = state.scopes[static_cast<size_t>(i)];
          bool close_rule = !indent_only && sc.rule != nullptr
            && sc.kind == ScopeRuleKind::INDENT_START && indent_col <= sc.start_indent;
          bool close_pure = indent_only && sc.rule == nullptr && sc.guide_indent > indent_col;
          if (!close_rule && !close_pure) continue;
          closeScope(static_cast<size_t>(i), static_cast<int32_t>(ln), sc.guide_column, false, vis);
        }
      }

      if (vis) {
        auto& ls = out_result.line_states[ln - start_line];
        ls.indent_level = blank ? static_cast<int32_t>(state.scopes.size()) : indent_col / m_tab_size_;
        ls.nesting_level = static_cast<int32_t>(state.scopes.size());
        ls.scope_state = ScopeState::CONTENT;
        ls.scope_column = 0;

        if (ln == start_line) {
          for (size_t i = 0; i < state.scopes.size(); ++i) {
            if (state.scopes[i].start_line <= static_cast<int32_t>(end_line)) {
              openGuide(state.scopes[i], static_cast<int32_t>(i),
                        state.scopes[i].start_line < static_cast<int32_t>(start_line));
            }
          }
        }
      }

      if (indent_only) {
        if (!blank) {
          if (state.has_last_nonblank && indent_col > state.last_nonblank_indent) {
            FallbackActiveScope sc{nullptr, ScopeRuleKind::INDENT_START, state.last_nonblank_line,
                                   state.last_nonblank_indent, indent_col, state.last_nonblank_col, -1};
            state.scopes.push_back(sc);
            if (vis && state.scopes.back().start_line <= static_cast<int32_t>(end_line)) {
              openGuide(state.scopes.back(), static_cast<int32_t>(state.scopes.size()) - 1,
                        state.scopes.back().start_line < static_cast<int32_t>(start_line));
            }
          } else if (!state.has_last_nonblank && indent_col > 0) {
            FallbackActiveScope sc{nullptr, ScopeRuleKind::INDENT_START, static_cast<int32_t>(ln),
                                   0, indent_col, 0, -1};
            state.scopes.push_back(sc);
            if (vis && state.scopes.back().start_line <= static_cast<int32_t>(end_line)) {
              openGuide(state.scopes.back(), static_cast<int32_t>(state.scopes.size()) - 1, false);
            }
          }
          if (vis) {
            out_result.line_states[ln - start_line].nesting_level = static_cast<int32_t>(state.scopes.size());
          }
          state.has_last_nonblank = true;
          state.last_nonblank_line = static_cast<int32_t>(ln);
          state.last_nonblank_indent = indent_col;
          state.last_nonblank_col = indent_char;
        }
        continue;
      }

      evs.clear();
      scanLineScopes(sv, ln, state.skip_id, evs);
      for (const RawScopeEvent& ev : evs) {
        const int32_t token_col = vis
          ? static_cast<int32_t>(byteColToUnit(sv, ev.byte_col, ColumnUnit::UTF8_CODEPOINTS))
          : indent_char;
        if (ev.kind == 1) {
          for (int32_t i = static_cast<int32_t>(state.scopes.size()) - 1; i >= 0; --i) {
            const FallbackActiveScope& sc = state.scopes[static_cast<size_t>(i)];
            if (sc.rule != nullptr && !sc.rule->end.empty()
                && m_scope_close_group_by_rule_id_[static_cast<size_t>(sc.rule->rule_id)] == ev.close_group_id) {
              if (vis) {
                auto& ls = out_result.line_states[ln - start_line];
                ls.scope_state = ScopeState::END;
                ls.nesting_level = i;
                ls.scope_column = std::min(sc.guide_column, token_col);
              }
              closeScope(static_cast<size_t>(i), static_cast<int32_t>(ln), token_col, true, vis);
              break;
            }
          }
        } else if (ev.kind == 2 && vis) {
          const U8String br_tok(sv.data() + ev.byte_col, ev.token_len);
          for (int32_t i = static_cast<int32_t>(state.scopes.size()) - 1; i >= 0; --i) {
            const FallbackActiveScope& sc = state.scopes[static_cast<size_t>(i)];
            if (sc.rule != nullptr && sc.guide_index >= 0
                && sc.rule->branch_keywords.find(br_tok) != sc.rule->branch_keywords.end()) {
              out_result.guide_lines[static_cast<size_t>(sc.guide_index)]
                .branches.push_back({static_cast<int32_t>(ln), token_col});
              break;
            }
          }
        } else if (ev.kind == 0) {
          const ScopeRule* sr = m_scopes_by_id_[ev.rule_id];
          const int32_t st_ind = blank ? 0 : indent_col;
          const int32_t g_ind = (sr->kind == ScopeRuleKind::INDENT_START) ? (st_ind + m_tab_size_) : token_col;
          FallbackActiveScope sc{sr, sr->kind, static_cast<int32_t>(ln), st_ind, g_ind,
                                 blank ? 0 : indent_char, -1};
          state.scopes.push_back(sc);
          if (vis) {
            openGuide(state.scopes.back(), static_cast<int32_t>(state.scopes.size()) - 1, false);
            auto& ls = out_result.line_states[ln - start_line];
            ls.scope_state = ScopeState::START;
            ls.nesting_level = static_cast<int32_t>(state.scopes.size()) - 1;
            ls.scope_column = (sr->kind == ScopeRuleKind::INDENT_START) ? st_ind : token_col;
          }
        }
      }
    }

    for (const FallbackActiveScope& sc : state.scopes) {
      if (sc.guide_index >= 0) {
        auto& g = out_result.guide_lines[static_cast<size_t>(sc.guide_index)];
        g.end_line = static_cast<int32_t>(end_line);
        g.continues_after = end_line + 1 < m_total_lines_;
      }
    }
  }

  void DyckStructureTree::queryIndentGuides(uint32_t start_line, uint32_t line_count, const InternalBudget& budget,
                                            IndentGuideResult& out_result) {
    out_result.clear();
    out_result.total_line_count = m_total_lines_;
    if (m_total_lines_ == 0 || line_count == 0 || start_line >= m_total_lines_ || m_source_ == nullptr) {
      out_result.start_line = std::min(start_line, m_total_lines_);
      return;
    }
    uint32_t actual_count = std::min(line_count, m_total_lines_ - start_line);
    uint32_t end_line = start_line + actual_count - 1;
    out_result.start_line = start_line;
    out_result.line_states.resize(actual_count);

    if (!m_use_dyck_for_scopes_) {
      queryIndentGuidesFallback(start_line, end_line, budget, out_result);
      return;
    }

    // Fast O(log N) Dyck B-Tree path for delimiter/word scopes!
    advance(end_line, budget);
    LeafLocate start_loc = locateLeaf(start_line);
    if (start_loc.leaf == nullptr || !start_loc.leaf->valid) return;

    DyckSummary b_prefix, s_prefix;
    int32_t unused_b_skip = -1;
    int32_t skip_id = -1;
    computePrefixBeforeLeaf(start_loc.leaf, b_prefix, s_prefix, unused_b_skip, skip_id);

    struct ActiveScopeEntry {
      uint16_t rule_id {0};
      uint16_t close_group_id {0};
      int32_t start_line {0};
      int32_t guide_column {0};
      int32_t guide_index {-1};
    };
    List<ActiveScopeEntry> active;

    const uint32_t prefix_depth = s_prefix.total_opens;
    const uint32_t max_resolved = std::min<uint32_t>(prefix_depth, 64);
    active.reserve(max_resolved + 8);
    for (uint32_t k = max_resolved; k-- > 0;) {
      RawScopeEvent open_ev;
      if (searchScopeOpenLeft(start_loc.leaf, start_loc.leaf_start_line, k, open_ev)) {
        active.push_back({open_ev.rule_id, open_ev.close_group_id,
                          static_cast<int32_t>(open_ev.line), open_ev.indent_char_col, -1});
      }
    }

    // Replay [start_loc.leaf_start_line, start_line) inside the leaf
    List<RawScopeEvent> evs;
    for (uint32_t ln = start_loc.leaf_start_line; ln < start_line; ++ln) {
      std::string_view sv;
      if (!m_source_->readLine(ln, sv, m_line_scratch_)) continue;
      evs.clear();
      scanLineScopes(sv, ln, skip_id, evs);
      for (const RawScopeEvent& ev : evs) {
        if (ev.kind == 0) {
          active.push_back({ev.rule_id, ev.close_group_id, static_cast<int32_t>(ln), ev.indent_char_col, -1});
        } else if (ev.kind == 1) {
          for (int32_t i = static_cast<int32_t>(active.size()) - 1; i >= 0; --i) {
            if (active[static_cast<size_t>(i)].close_group_id == ev.close_group_id) {
              active.erase(active.begin() + i);
              break;
            }
          }
        }
      }
    }

    // Open guides for all scopes continuing from before start_line
    for (size_t i = 0; i < active.size(); ++i) {
      IndentGuideLine g;
      g.column = active[i].guide_column;
      g.start_line = static_cast<int32_t>(start_line);
      g.end_line = static_cast<int32_t>(start_line);
      g.nesting_level = static_cast<int32_t>(i);
      g.scope_rule_id = active[i].rule_id;
      g.continues_before = active[i].start_line < static_cast<int32_t>(start_line);
      active[i].guide_index = static_cast<int32_t>(out_result.guide_lines.size());
      out_result.guide_lines.push_back(std::move(g));
    }

    // Scan visible lines [start_line, end_line]
    for (uint32_t ln = start_line; ln <= end_line; ++ln) {
      std::string_view sv;
      if (!m_source_->readLine(ln, sv, m_line_scratch_)) continue;
      const bool blank = isBlankView(sv);
      const int32_t indent_col = blank ? -1 : leadingWhitespaceCols(sv, m_tab_size_);
      auto& ls = out_result.line_states[ln - start_line];
      ls.indent_level = blank ? static_cast<int32_t>(active.size()) : indent_col / m_tab_size_;
      ls.nesting_level = static_cast<int32_t>(active.size());
      ls.scope_state = ScopeState::CONTENT;
      ls.scope_column = 0;

      evs.clear();
      scanLineScopes(sv, ln, skip_id, evs);
      for (const RawScopeEvent& ev : evs) {
        const int32_t token_col = static_cast<int32_t>(byteColToUnit(sv, ev.byte_col, ColumnUnit::UTF8_CODEPOINTS));
        if (ev.kind == 1) {
          for (int32_t i = static_cast<int32_t>(active.size()) - 1; i >= 0; --i) {
            if (active[static_cast<size_t>(i)].close_group_id == ev.close_group_id) {
              const auto sc = active[static_cast<size_t>(i)];
              const int32_t col = std::min(sc.guide_column, token_col);
              ls.scope_state = ScopeState::END;
              ls.nesting_level = i;
              ls.scope_column = col;
              if (sc.guide_index >= 0) {
                auto& g = out_result.guide_lines[static_cast<size_t>(sc.guide_index)];
                g.column = col;
                g.end_line = static_cast<int32_t>(ln);
                g.continues_after = false;
              }
              active.erase(active.begin() + i);
              break;
            }
          }
        } else if (ev.kind == 2) {
          const U8String br_tok(sv.data() + ev.byte_col, ev.token_len);
          for (int32_t i = static_cast<int32_t>(active.size()) - 1; i >= 0; --i) {
            const ScopeRule* sr = m_scopes_by_id_[active[static_cast<size_t>(i)].rule_id];
            if (sr != nullptr && active[static_cast<size_t>(i)].guide_index >= 0
                && sr->branch_keywords.find(br_tok) != sr->branch_keywords.end()) {
              out_result.guide_lines[static_cast<size_t>(active[static_cast<size_t>(i)].guide_index)]
                .branches.push_back({static_cast<int32_t>(ln), token_col});
              break;
            }
          }
        } else if (ev.kind == 0) {
          ActiveScopeEntry sc{ev.rule_id, ev.close_group_id, static_cast<int32_t>(ln), ev.indent_char_col, -1};
          IndentGuideLine g;
          g.column = sc.guide_column;
          g.start_line = static_cast<int32_t>(ln);
          g.end_line = static_cast<int32_t>(ln);
          g.nesting_level = static_cast<int32_t>(active.size());
          g.scope_rule_id = ev.rule_id;
          sc.guide_index = static_cast<int32_t>(out_result.guide_lines.size());
          out_result.guide_lines.push_back(std::move(g));
          active.push_back(sc);
          ls.scope_state = ScopeState::START;
          ls.nesting_level = static_cast<int32_t>(active.size()) - 1;
          ls.scope_column = token_col;
        }
      }
    }

    for (const ActiveScopeEntry& sc : active) {
      if (sc.guide_index >= 0) {
        auto& g = out_result.guide_lines[static_cast<size_t>(sc.guide_index)];
        g.end_line = static_cast<int32_t>(end_line);
        g.continues_after = end_line + 1 < m_total_lines_;
      }
    }
  }

} // namespace NS_SWEETLINE
