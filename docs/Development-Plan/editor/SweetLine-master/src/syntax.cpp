#ifdef SWEETLINE_DEBUG
#include <iostream>
#endif
#include <algorithm>
#include <cstring>
#include <mutex>
#include <queue>
#include <shared_mutex>

#include "internal_syntax.h"
#include "sweetline/util.h"

namespace NS_SWEETLINE {
  struct StateStackTable {
    static constexpr uint16_t kMaxDepth = 64;

    struct StackNode {
      int32_t parent_id {0};
      int32_t top_state {0};
      uint16_t depth {1};
    };

    int32_t base_state_count {1};
    bool has_pda {false};
    mutable std::shared_mutex mutex;
    List<StackNode> nodes;
    HashMap<uint64_t, int32_t> push_cache;

    void init(int32_t state_count, bool pda_used) {
      std::unique_lock<std::shared_mutex> lock(mutex);
      base_state_count = std::max<int32_t>(1, state_count);
      has_pda = pda_used;
      nodes.clear();
      push_cache.clear();
    }

    int32_t topState(int32_t stack_id) const {
      if (stack_id < base_state_count) {
        return stack_id;
      }
      std::shared_lock<std::shared_mutex> lock(mutex);
      size_t idx = static_cast<size_t>(stack_id - base_state_count);
      if (idx < nodes.size()) {
        return nodes[idx].top_state;
      }
      return SyntaxRule::kDefaultStateId;
    }

    int32_t push(int32_t cur_stack_id, int32_t state_id) {
      if (state_id < 0) return cur_stack_id;
      const uint64_t key = (static_cast<uint64_t>(static_cast<uint32_t>(cur_stack_id)) << 32)
        | static_cast<uint32_t>(state_id);
      {
        std::shared_lock<std::shared_mutex> lock(mutex);
        auto it = push_cache.find(key);
        if (it != push_cache.end()) {
          return it->second;
        }
      }
      std::unique_lock<std::shared_mutex> lock(mutex);
      auto it = push_cache.find(key);
      if (it != push_cache.end()) {
        return it->second;
      }
      uint16_t parent_depth = 1;
      int32_t effective_parent = cur_stack_id;
      if (cur_stack_id >= base_state_count) {
        size_t pidx = static_cast<size_t>(cur_stack_id - base_state_count);
        if (pidx < nodes.size()) {
          parent_depth = nodes[pidx].depth;
          if (parent_depth >= kMaxDepth) {
            // Cap depth safely by replacing top frame
            effective_parent = nodes[pidx].parent_id;
            parent_depth = parent_depth - 1;
          }
        } else {
          effective_parent = SyntaxRule::kDefaultStateId;
        }
      }
      if (effective_parent == SyntaxRule::kDefaultStateId && parent_depth == 0) {
        return state_id;
      }
      const int32_t new_id = base_state_count + static_cast<int32_t>(nodes.size());
      nodes.push_back(StackNode{effective_parent, state_id, static_cast<uint16_t>(parent_depth + 1)});
      push_cache.emplace(key, new_id);
      return new_id;
    }

    int32_t pop(int32_t cur_stack_id, int32_t count) const {
      if (count <= 0) return cur_stack_id;
      if (cur_stack_id < base_state_count) {
        return SyntaxRule::kDefaultStateId;
      }
      std::shared_lock<std::shared_mutex> lock(mutex);
      int32_t id = cur_stack_id;
      for (int32_t i = 0; i < count; ++i) {
        if (id < base_state_count) {
          return SyntaxRule::kDefaultStateId;
        }
        size_t idx = static_cast<size_t>(id - base_state_count);
        if (idx >= nodes.size()) {
          return SyntaxRule::kDefaultStateId;
        }
        id = nodes[idx].parent_id;
      }
      return id;
    }

    int32_t replaceTop(int32_t cur_stack_id, int32_t target_state) {
      if (target_state < 0) return cur_stack_id;
      if (cur_stack_id < base_state_count) {
        return target_state;
      }
      int32_t parent_id = pop(cur_stack_id, 1);
      return push(parent_id, target_state);
    }
  };

  struct SyntaxRuleRuntimeData {
    List<OnigRegex> file_name_pattern_regexes;
    StateStackTable stack_table;
  };

  namespace {
    ScopeRuleKind parseScopeRuleKind(const U8String& kind) {
      if (kind == "delimiter") {
        return ScopeRuleKind::DELIMITER;
      }
      if (kind == "word") {
        return ScopeRuleKind::WORD;
      }
      if (kind == "indentStart") {
        return ScopeRuleKind::INDENT_START;
      }
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].kind");
    }

    ScopeSkipKind parseScopeSkipKind(const U8String& kind, const U8String& property_name) {
      if (kind == "lineComment") {
        return ScopeSkipKind::LINE_COMMENT;
      }
      if (kind == "blockComment") {
        return ScopeSkipKind::BLOCK_COMMENT;
      }
      if (kind == "string") {
        return ScopeSkipKind::STRING;
      }
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, property_name);
    }

    ScopeSkipRule parseSkipRuleJson(const nlohmann::json& skip_json, const U8String& path, int32_t rule_id) {
      if (!skip_json.is_object()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path);
      }
      if (!skip_json.contains("kind")) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, path + ".kind");
      }
      if (!skip_json["kind"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".kind");
      }
      if (!skip_json.contains("start")) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, path + ".start");
      }
      if (!skip_json["start"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".start");
      }

      ScopeSkipRule skip_rule;
      skip_rule.kind = parseScopeSkipKind(skip_json["kind"], path + ".kind");
      skip_rule.start = skip_json["start"];
      if (skip_rule.start.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".start");
      }
      if (skip_json.contains("end")) {
        if (!skip_json["end"].is_string()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".end");
        }
        skip_rule.end = skip_json["end"];
      } else if (skip_rule.kind == ScopeSkipKind::STRING) {
        skip_rule.end = skip_rule.start;
      }
      if (skip_rule.kind != ScopeSkipKind::LINE_COMMENT && skip_rule.end.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, path + ".end");
      }
      if (skip_json.contains("escape")) {
        if (!skip_json["escape"].is_string()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".escape");
        }
        skip_rule.escape = skip_json["escape"];
      }
      if (skip_json.contains("multiLine")) {
        if (!skip_json["multiLine"].is_boolean()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".multiLine");
        }
        skip_rule.multi_line = skip_json["multiLine"];
      }
      if (skip_rule.kind == ScopeSkipKind::BLOCK_COMMENT) {
        skip_rule.multi_line = true;
      }
      skip_rule.rule_id = rule_id;
      return skip_rule;
    }

    OnigRegex compileRegexOrThrow(const U8String& pattern_text, const U8String& error_context) {
      OnigRegex regex = nullptr;
      OnigErrorInfo error_info;
      OnigUChar error_buf[ONIG_MAX_ERROR_MESSAGE_LEN];
      OnigUChar* pattern = reinterpret_cast<OnigUChar*>(const_cast<char*>(pattern_text.c_str()));
      OnigUChar* pattern_end = pattern + pattern_text.size();
      int status = onig_new(&regex, pattern, pattern_end,
        ONIG_OPTION_DEFAULT, ONIG_ENCODING_UTF8, ONIG_SYNTAX_DEFAULT, &error_info);
      if (status != ONIG_NORMAL) {
        onig_error_code_to_str(error_buf, status, &error_info);
        throw SyntaxCompileError(SyntaxCompileError::ERR_PATTERN_INVALID,
          error_context + " (" + reinterpret_cast<const char*>(error_buf) + ")");
      }
      return regex;
    }

    bool matchesRegex(OnigRegex regex, const U8String& text) {
      if (regex == nullptr) {
        return false;
      }
      OnigRegion* region = onig_region_new();
      OnigUChar* text_ptr = reinterpret_cast<OnigUChar*>(const_cast<char*>(text.c_str()));
      OnigUChar* text_end = text_ptr + text.size();
      int status = onig_search(regex, text_ptr, text_end, text_ptr, text_end, region, ONIG_OPTION_NONE);
      onig_region_free(region, 1);
      return status >= 0;
    }

    void freeRegex(OnigRegex regex) {
      if (regex != nullptr) {
        onig_free(regex);
      }
    }

    void resetCompiledTokenRuleRuntime(TokenRule& token_rule) {
      token_rule.group_count = 0;
      token_rule.group_offset_start = 0;
      token_rule.exec_kind = FastExecKind::ONIG_ANCHORED;
      token_rule.single_regex = nullptr; // non-owning reset (used after copy)
      token_rule.fast_style_id = 0;
      token_rule.has_sub_states = false;
      token_rule.needs_line_start = false;
      token_rule.needs_word_start = false;
      token_rule.has_ident_prefix = false;
      token_rule.ident_follow_require_space = false;
      token_rule.ident_follow_allow_space = false;
      token_rule.ident_follow_char = '\0';
      token_rule.req_ascii[0] = 0;
      token_rule.req_ascii[1] = 0;
      token_rule.literal_prefix.clear();
      token_rule.keyword_table.reset();
      token_rule.token_dfa.reset();
      std::memset(token_rule.first_bytes, 0, 256);
      token_rule.can_match_empty = false;
      token_rule.branch_required_literals.clear();
    }

    void clearCompiledStateRuntime(StateRule& state_rule) {
      state_rule.regex = nullptr; // non-owning reset (used after copy)
      state_rule.group_count = 0;
      state_rule.merged_pattern.clear();
      state_rule.token_group_offsets.clear();
      state_rule.has_g_anchor = false;
      state_rule.use_fast_dispatch = false;
      state_rule.has_bulk_fallback = false;
      state_rule.bulk_fallback_style_id = 0;
      state_rule.bulk_fallback_rule_idx = -1;
      std::memset(state_rule.bulk_stop_mask, 0, 256);
      std::memset(state_rule.any_rule_first_mask, 0, 256);
      for (auto& bucket : state_rule.dispatch_table) bucket.clear();
      state_rule.state_skip_kind = StateSkipFilterKind::NONE;
      state_rule.state_skip_eol_state = -1;
      state_rule.state_skip_literals.clear();
      std::memset(state_rule.state_skip_mask, 0, 256);
      for (TokenRule& token_rule : state_rule.token_rules) {
        resetCompiledTokenRuleRuntime(token_rule);
      }
    }

    bool hasSameSkipRule(const List<ScopeSkipRule>& list, const DelimitedSpec& spec) {
      for (const ScopeSkipRule& r : list) {
        if (r.kind == spec.kind && r.start == spec.start && r.end == spec.end
            && r.escape == spec.escape && r.multi_line == spec.multi_line) {
          return true;
        }
      }
      return false;
    }

    void appendDelimitedSkipRule(List<ScopeSkipRule>& list, const DelimitedSpec& spec) {
      if (hasSameSkipRule(list, spec)) return;
      ScopeSkipRule skip;
      skip.kind = spec.kind;
      skip.start = spec.start;
      skip.end = spec.end;
      skip.escape = spec.escape;
      skip.multi_line = (spec.kind == ScopeSkipKind::BLOCK_COMMENT) ? true : spec.multi_line;
      skip.rule_id = static_cast<int32_t>(list.size());
      list.push_back(std::move(skip));
    }

    bool patternUsesGAnchor(const U8String& pattern) {
      for (size_t i = 0; i + 1 < pattern.size(); ++i) {
        if (pattern[i] == '\\') {
          if (pattern[i + 1] == 'G') {
            return true;
          }
          ++i; // skip escaped char
        }
      }
      return false;
    }

    int32_t resolveInlineStyleIdOrThrow(const SharedPtr<SyntaxRule>& rule,
      const U8String& style_name, const U8String& property_name) {
      auto it = rule->style_mapping->style_name_id_map.find(style_name);
      if (it == rule->style_mapping->style_name_id_map.end()
        || rule->inline_styles.find(it->second) == rule->inline_styles.end()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_INLINE_STYLE_REFERENCE_NOT_FOUND,
          property_name + ": undefined inline style " + style_name);
      }
      return it->second;
    }
  }

  SyntaxCompileError::SyntaxCompileError(const int err_code): m_err_code_(err_code) {
  }

  SyntaxCompileError::SyntaxCompileError(const int err_code, const U8String& message): m_err_code_(err_code), m_message_(message) {
  }

  SyntaxCompileError::SyntaxCompileError(const int err_code, const char* message): m_err_code_(err_code), m_message_(message) {
  }

  const char* SyntaxCompileError::what() const noexcept {
    switch (m_err_code_) {
    case ERR_JSON_PROPERTY_MISSED:
      return "Miss property";
    case ERR_JSON_PROPERTY_INVALID:
      return "Property invalid";
    case ERR_PATTERN_INVALID:
      return "Pattern invalid";
    case ERR_STATE_INVALID:
      return "State invalid";
    case ERR_JSON_INVALID:
      return "Json invalid";
    case ERR_FILE_NOT_EXISTS:
      return "File not exists";
    case ERR_FILE_INVALID:
      return "File invalid";
    case ERR_IMPORT_SYNTAX_NOT_FOUND:
      return "Import syntax not found";
    case ERR_STATE_REFERENCE_NOT_FOUND:
      return "State reference not found";
    case ERR_INLINE_STYLE_REFERENCE_NOT_FOUND:
      return "Inline style reference not found";
    default:
      return "Unknown error";
    }
  }

  const U8String& SyntaxCompileError::message() const noexcept {
    return m_message_;
  }

  int SyntaxCompileError::code() const noexcept {
    return m_err_code_;
  }

  int32_t TokenRule::getGroupStyleId(const int32_t group) const {
    auto it = style_ids.find(group);
    if (it == style_ids.end()) {
      return kDefaultStyleId;
    }
    return it->second;
  }

  int32_t TokenRule::getGroupSubState(const int32_t group) const {
    auto it = sub_states.find(group);
    if (it == sub_states.end()) {
      return -1;
    }
    return it->second;
  }

  int32_t TokenRule::kDefaultStyleId = 0;
  TokenRule TokenRule::kEmpty;
#ifdef SWEETLINE_DEBUG
  NLOHMANN_DEFINE_TYPE_NON_INTRUSIVE(TokenRule, pattern, style_ids, goto_state_str, group_count, group_offset_start, goto_state);
  void TokenRule::dump() const {
    const nlohmann::json json = *this;
    std::cout << json.dump(2) << std::endl;
  }
#endif

  StateRule StateRule::kEmpty;
#ifdef SWEETLINE_DEBUG
  NLOHMANN_DEFINE_TYPE_NON_INTRUSIVE(StateRule, name, token_rules, merged_pattern, group_count);
  void StateRule::dump() const {
    nlohmann::json json = *this;
    std::cout << json.dump(2) << std::endl;
  }
#endif

  Syntax::Syntax(SharedPtr<SyntaxRule> rule, StylePalette palette)
    : m_rule_(std::move(rule)), m_palette_(std::move(palette)) {
  }

  Syntax::~Syntax() = default;

  const U8String& Syntax::name() const {
    static const U8String kEmpty;
    return m_rule_ ? m_rule_->name : kEmpty;
  }

  const HashSet<U8String>& Syntax::fileNames() const {
    static const HashSet<U8String> kEmpty;
    return m_rule_ ? m_rule_->file_names : kEmpty;
  }

  const HashSet<U8String>& Syntax::fileSuffixes() const {
    static const HashSet<U8String> kEmpty;
    return m_rule_ ? m_rule_->file_suffixes : kEmpty;
  }

  const List<U8String>& Syntax::fileNamePatterns() const {
    static const List<U8String> kEmpty;
    return m_rule_ ? m_rule_->file_name_patterns : kEmpty;
  }

  const StylePalette& Syntax::palette() const {
    return m_palette_;
  }

  bool Syntax::hasInlineStyles() const {
    return m_palette_.has_inline_styles;
  }

  bool Syntax::hasPdaTransitions() const {
    return m_rule_ != nullptr && m_rule_->hasPdaTransitions();
  }

  bool Syntax::hasDefaultState() const {
    return m_rule_ != nullptr && m_rule_->containsRule(SyntaxRule::kDefaultStateId);
  }

  bool SyntaxRule::containsInlineStyle(int32_t style_id) const {
    if (style_id <= 0) {
      return false;
    }
    return inline_styles.find(style_id) != inline_styles.end();
  }

  Style SyntaxRule::getInlineStyle(int32_t style_id) const {
    auto it = inline_styles.find(style_id);
    if (it == inline_styles.end()) {
      return {};
    }
    return it->second;
  }

  int32_t SyntaxRule::getOrCreateStateId(const U8String& state_name) {
    auto it = state_id_map.find(state_name);
    if (it == state_id_map.end()) {
      int32_t new_state_id_ = m_state_id_counter_++;
      state_id_map.insert_or_assign(state_name, new_state_id_);
      return new_state_id_;
    } else {
      return it->second;
    }
  }

  bool SyntaxRule::containsRule(int32_t state_id) const {
    return state_rules_map.find(state_id) != state_rules_map.end();
  }

  StateRule& SyntaxRule::getStateRule(int32_t state_id) {
    return state_rules_map[state_id];
  }

  const StateRule& SyntaxRule::getStateRule(int32_t state_id) const {
    auto it = state_rules_map.find(state_id);
    return it == state_rules_map.end() ? StateRule::kEmpty : it->second;
  }

  bool SyntaxRule::matchesFileNamePattern(const U8String& file_name, size_t index) const {
    if (m_runtime_data_ == nullptr || index >= m_runtime_data_->file_name_pattern_regexes.size()) {
      return false;
    }
    return matchesRegex(m_runtime_data_->file_name_pattern_regexes[index], file_name);
  }

  bool SyntaxRule::hasPdaTransitions() const {
    return m_runtime_data_ != nullptr && m_runtime_data_->stack_table.has_pda;
  }

  int32_t SyntaxRule::resolveTopState(int32_t stack_id) const {
    if (m_runtime_data_ == nullptr || !m_runtime_data_->stack_table.has_pda) {
      return stack_id;
    }
    return m_runtime_data_->stack_table.topState(stack_id);
  }

  int32_t SyntaxRule::applyStateTransition(int32_t stack_id, int32_t goto_state, int32_t push_state, int32_t pop_count) const {
    if (m_runtime_data_ == nullptr || !m_runtime_data_->stack_table.has_pda) {
      return goto_state >= 0 ? goto_state : stack_id;
    }
    int32_t result = stack_id;
    if (pop_count > 0) {
      result = m_runtime_data_->stack_table.pop(result, pop_count);
    }
    if (push_state >= 0) {
      result = m_runtime_data_->stack_table.push(result, push_state);
    } else if (goto_state >= 0) {
      result = m_runtime_data_->stack_table.replaceTop(result, goto_state);
    }
    return result;
  }

  int32_t SyntaxRule::applyLineEndState(int32_t stack_id) const {
    int32_t top_state = resolveTopState(stack_id);
    auto it = state_rules_map.find(top_state);
    if (it == state_rules_map.end()) {
      return stack_id;
    }
    const StateRule& state_rule = it->second;
    if (state_rule.line_end_pop_count > 0) {
      return applyStateTransition(stack_id, -1, -1, state_rule.line_end_pop_count);
    }
    if (state_rule.line_end_state >= 0) {
      return applyStateTransition(stack_id, state_rule.line_end_state, -1, 0);
    }
    return stack_id;
  }

  SyntaxRule::SyntaxRule(): m_runtime_data_(makeUniquePtr<SyntaxRuleRuntimeData>()) {
    state_id_map.insert_or_assign(kDefaultStateName, kDefaultStateId);
  }

  SyntaxRule::~SyntaxRule() {
    for (auto& [state_id, state_rule] : state_rules_map) {
      freeRegex(state_rule.regex);
      state_rule.regex = nullptr;
      for (TokenRule& tr : state_rule.token_rules) {
        freeRegex(tr.single_regex);
        tr.single_regex = nullptr;
      }
    }
    if (m_runtime_data_ == nullptr) {
      return;
    }
    for (OnigRegex regex : m_runtime_data_->file_name_pattern_regexes) {
      freeRegex(regex);
    }
    m_runtime_data_->file_name_pattern_regexes.clear();
  }

#ifdef SWEETLINE_DEBUG
  NLOHMANN_DEFINE_TYPE_NON_INTRUSIVE(SyntaxRule, name, file_names, file_suffixes, file_name_patterns,
    variables_map, state_rules_map, state_id_map);
  void SyntaxRule::dump() const {
    nlohmann::json json = *this;
    std::cout << json.dump(2) << std::endl;
  }
#endif

  int32_t StyleMapping::kDefaultStyleId = 0;
  U8String StyleMapping::kDefaultStyleName = "default";

  StyleMapping::StyleMapping() {
    registerStyleName(kDefaultStyleName, kDefaultStyleId);
  }

  void StyleMapping::registerStyleName(const U8String& style_name, int32_t style_id) {
    style_id_name_map.insert_or_assign(style_id, style_name);
    style_name_id_map.insert_or_assign(style_name, style_id);
  }

  int32_t StyleMapping::getStyleId(const U8String& style_name) const {
    auto it = style_name_id_map.find(style_name);
    if (it == style_name_id_map.end()) {
      return kDefaultStyleId;
    }
    return it->second;
  }

  int32_t StyleMapping::getOrCreateStyleId(const U8String& style_name) {
    if (auto it = style_name_id_map.find(style_name); it != style_name_id_map.end()) {
      return it->second;
    }
    while (style_id_name_map.find(m_style_id_counter_) != style_id_name_map.end()) {
      m_style_id_counter_++;
    }
    style_id_name_map.insert_or_assign(m_style_id_counter_, style_name);
    style_name_id_map.insert_or_assign(style_name, m_style_id_counter_);
    return m_style_id_counter_;
  }

  const U8String& StyleMapping::getStyleName(int32_t style_id) const {
    auto it = style_id_name_map.find(style_id);
    if (it == style_id_name_map.end()) {
      return kDefaultStyleName;
    }
    return it->second;
  }

  SyntaxRuleCompiler::SyntaxRuleCompiler(const SharedPtr<StyleMapping>& style_mapping, bool inline_style,
                                         const SyntaxCompileHost* host)
    : m_style_mapping_(style_mapping), m_inline_style_(inline_style), m_host_(host) {
  }

  int32_t SyntaxRuleCompiler::resolveStyleIdOrThrow(const SharedPtr<SyntaxRule>& rule,
    const U8String& style_name, const U8String& property_name) const {
    if (m_inline_style_) {
      return resolveInlineStyleIdOrThrow(rule, style_name, property_name);
    }
    return m_style_mapping_->getOrCreateStyleId(style_name);
  }

  SharedPtr<SyntaxRule> SyntaxRuleCompiler::compileSyntaxFromJson(const U8String& json) {
    SharedPtr<SyntaxRule> syntax_rule = makeSharedPtr<SyntaxRule>();
    nlohmann::json root;
    try {
      root = nlohmann::json::parse(json);
    } catch (nlohmann::json::parse_error& e) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_INVALID, e.what());
    }
    parseSyntaxName(syntax_rule, root);
    parseFileNames(syntax_rule, root);
    parseFileSuffixes(syntax_rule, root);
    parseFileNamePatterns(syntax_rule, root);
    if (m_inline_style_) {
      syntax_rule->style_mapping = makeUniquePtr<StyleMapping>();
      parseInlineStyles(syntax_rule, root);
    }
    parseVariables(syntax_rule, root);
    KeywordGroupMap keywords_map = parseKeywordsSection(syntax_rule, root);
    List<DelimitedSpec> all_delimited_specs;
    DelimitedMap delimited_map = parseDelimitedSection(syntax_rule, root, all_delimited_specs);
    parseStates(syntax_rule, root, keywords_map, delimited_map, all_delimited_specs);
    // Process importSyntax requests (after state id parsing, before compiling patterns)
    processImportSyntaxRequests(syntax_rule);
    compileFileNamePatterns(syntax_rule);
    // Finalize PDA StateStackTable metadata
    {
      int32_t max_state_id = 0;
      bool has_pda = false;
      for (const auto& [state_id, state_rule] : syntax_rule->state_rules_map) {
        if (state_id > max_state_id) max_state_id = state_id;
        if (state_rule.line_end_pop_count > 0 || state_rule.is_delim_continuation) has_pda = true;
        for (const TokenRule& tr : state_rule.token_rules) {
          if (tr.push_state >= 0 || tr.pop_count > 0
              || (tr.kind == TokenRuleKind::DELIMITED && tr.delim_spec.multi_line)) {
            has_pda = true;
          }
        }
      }
      syntax_rule->m_runtime_data_->stack_table.init(max_state_id + 1, has_pda);
    }
    // Compile each state into fast dispatch tables + Lazy DFA / KeywordTable / Oniguruma
    for (std::pair<const int32_t, StateRule>& pair : syntax_rule->state_rules_map) {
      compileStatePattern(pair.second);
    }
    // Build compile-time State-Only Boundary Skip Filters across state graph
    buildStateSkipFilters(syntax_rule);
    // Parse structure rules after state compilation (inheriting skips from delimited rules)
    parseScopeRules(syntax_rule, root, all_delimited_specs);
    parseBracketRules(syntax_rule, root, all_delimited_specs);
#ifdef SWEETLINE_DEBUG
    //syntax_rule->dump();
#endif
    return syntax_rule;
  }

  SharedPtr<SyntaxRule> SyntaxRuleCompiler::compileSyntaxFromFile(const U8String& file) {
    if (!FileUtil::isFile(file)) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_FILE_NOT_EXISTS, "File does not exist: " + file);
    }
    U8String content = FileUtil::readString(file);
    if (content.empty()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_FILE_INVALID, "File invalid: " + file);
    }
    return compileSyntaxFromJson(content);
  }

  void SyntaxRuleCompiler::parseSyntaxName(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root) {
    if (!root.contains("name")) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "name");
    }
    nlohmann::json name_json = root["name"];
    if (name_json.is_string()) {
      rule->name = name_json;
    } else {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "name");
    }
  }

  void SyntaxRuleCompiler::parseFileNames(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root) {
    if (root.contains("fileNames")) {
      nlohmann::json file_names_json = root["fileNames"];
      if (!file_names_json.is_array()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileNames");
      }
      for (const nlohmann::json& element_json : file_names_json) {
        if (element_json.is_string()) {
          rule->file_names.emplace(element_json);
        } else {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileNames");
        }
      }
    }
    if (root.contains("fileName")) {
      nlohmann::json file_name_json = root["fileName"];
      if (file_name_json.is_string()) {
        rule->file_names.emplace(file_name_json);
      } else {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileName");
      }
    }
  }

  void SyntaxRuleCompiler::parseFileSuffixes(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root) {
    if (root.contains("fileSuffixes")) {
      nlohmann::json suffixes_json = root["fileSuffixes"];
      if (!suffixes_json.is_array()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileSuffixes");
      }
      for (const nlohmann::json& element_json : suffixes_json) {
        if (!element_json.is_string()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileSuffixes");
        }
        U8String suffix = element_json;
        if (suffix.empty()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileSuffixes");
        }
        rule->file_suffixes.emplace(suffix);
      }
    }
    if (root.contains("fileSuffix")) {
      nlohmann::json suffix_json = root["fileSuffix"];
      if (!suffix_json.is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileSuffix");
      }
      U8String suffix = suffix_json;
      if (suffix.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileSuffix");
      }
      rule->file_suffixes.emplace(suffix);
    }
  }

  void SyntaxRuleCompiler::parseFileNamePatterns(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root) {
    auto append_pattern = [&rule](const U8String& property_name, const nlohmann::json& pattern_json) {
      if (!pattern_json.is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, property_name);
      }
      U8String pattern_text = pattern_json;
      U8String error;
      PatternUtil::countCaptureGroups("\\A(?:" + pattern_text + ")\\z", error);
      if (!error.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_PATTERN_INVALID,
          property_name + ": " + pattern_text + " (" + error + ")");
      }
      rule->file_name_patterns.emplace_back(pattern_text);
    };
    if (root.contains("fileNamePatterns")) {
      nlohmann::json patterns_json = root["fileNamePatterns"];
      if (!patterns_json.is_array()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fileNamePatterns");
      }
      for (const nlohmann::json& element_json : patterns_json) {
        append_pattern("fileNamePatterns", element_json);
      }
    }
    if (root.contains("fileNamePattern")) {
      append_pattern("fileNamePattern", root["fileNamePattern"]);
    }
    if (rule->file_names.empty() && rule->file_suffixes.empty() && rule->file_name_patterns.empty()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED,
        "fileName/fileNames or fileSuffix/fileSuffixes or fileNamePattern/fileNamePatterns");
    }
  }

  void SyntaxRuleCompiler::compileFileNamePatterns(const SharedPtr<SyntaxRule>& rule) {
    if (rule == nullptr || rule->m_runtime_data_ == nullptr) {
      return;
    }
    rule->m_runtime_data_->file_name_pattern_regexes.clear();
    for (const U8String& pattern_text : rule->file_name_patterns) {
      const U8String full_pattern = "\\A(?:" + pattern_text + ")\\z";
      rule->m_runtime_data_->file_name_pattern_regexes.push_back(
        compileRegexOrThrow(full_pattern, "fileNamePattern: " + pattern_text));
    }
  }

  void SyntaxRuleCompiler::parseVariables(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root) {
    if (!root.contains("variables")) {
      return;
    }
    nlohmann::json variables_json = root["variables"];
    if (!variables_json.is_object()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "variables");
    }
    for (const auto& item : variables_json.items()) {
      const U8String& key = item.key();
      const nlohmann::json& variable_json = item.value();
      if (!variable_json.is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, key);
      }
      rule->variables_map.insert_or_assign(key, variable_json);
    }
    // Variables may reference other variables transitively; resolve via memoized DFS
    // so expansion is deterministic and independent of HashMap iteration order.
    HashMap<U8String, U8String> resolved;
    resolved.reserve(rule->variables_map.size());
    HashSet<U8String> visiting;
    const auto resolve_var = [&](const auto& self, const U8String& key) -> const U8String& {
      auto it_done = resolved.find(key);
      if (it_done != resolved.end()) {
        return it_done->second;
      }
      const U8String& raw = rule->variables_map.at(key);
      if (!visiting.insert(key).second) {
        return raw;
      }
      U8String out;
      out.reserve(raw.size());
      size_t pos = 0;
      while (pos < raw.size()) {
        size_t start = raw.find("${", pos);
        if (start == U8String::npos) {
          out.append(raw, pos, U8String::npos);
          break;
        }
        out.append(raw, pos, start - pos);
        size_t close = raw.find('}', start + 2);
        if (close == U8String::npos) {
          out.append(raw, start, U8String::npos);
          break;
        }
        U8String ref_name = raw.substr(start + 2, close - (start + 2));
        if (rule->variables_map.find(ref_name) != rule->variables_map.end()
            && visiting.find(ref_name) == visiting.end()) {
          out += self(self, ref_name);
          pos = close + 1;
        } else {
          out.push_back('$');
          pos = start + 1;
        }
      }
      visiting.erase(key);
      return resolved.emplace(key, std::move(out)).first->second;
    };
    for (const auto& [key, _] : rule->variables_map) {
      resolve_var(resolve_var, key);
    }
    rule->variables_map = std::move(resolved);
  }

  void SyntaxRuleCompiler::parseInlineStyles(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root) {
    if (!root.contains("styles")) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "styles");
    }
    const nlohmann::json& styles_json = root["styles"];
    if (!styles_json.is_array()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "styles");
    }
    for (const nlohmann::json& style_json : styles_json) {
      if (!style_json.is_object()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "styles[i]");
      }
      if (!style_json.contains("name")) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "styles[i].name");
      }
      U8String style_name = style_json["name"];
      Style style;
      if (style_json.contains("foreground")) {
        U8String color_str = style_json["foreground"];
        style.foreground = parseColorSafe(color_str);
      }
      if (style_json.contains("background")) {
        U8String color_str = style_json["background"];
        style.background = parseColorSafe(color_str);
      }
      if (style_json.contains("tags")) {
        const nlohmann::json& tags_json = style_json["tags"];
        if (!tags_json.is_array()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "styles[i].tags");
        }
        for (const nlohmann::json& tag_json : tags_json) {
          if (!tag_json.is_string()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "styles[i].tags[i]");
          }
          if (tag_json == "bold") {
            style.flags |= kStyleBold;
          }
          if (tag_json == "italic") {
            style.flags |= kStyleItalic;
          }
          if (tag_json == "strikethrough") {
            style.flags |= kStyleStrikeThrough;
          }
        }
      }
      int32_t style_id = rule->style_mapping->getOrCreateStyleId(style_name);
      rule->inline_styles.insert_or_assign(style_id, std::move(style));
    }
  }

  U8String SyntaxRuleCompiler::makeJsonPath(const U8String& parent_path, const size_t index) {
    return parent_path + "[" + std::to_string(index) + "]";
  }

  void SyntaxRuleCompiler::appendFragmentEntries(const U8String& fragment_name, const U8String& reference_path,
    const FragmentMap& fragments, List<U8String>& include_stack, nlohmann::json& expanded_entries) {
    auto it = fragments.find(fragment_name);
    if (it == fragments.end()) {
      throw SyntaxCompileError(
        SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
        "fragment not found: " + fragment_name + " at " + reference_path);
    }
    auto stack_it = std::find(include_stack.begin(), include_stack.end(), fragment_name);
    if (stack_it != include_stack.end()) {
      U8String chain;
      for (auto iter = stack_it; iter != include_stack.end(); ++iter) {
        if (!chain.empty()) {
          chain += " -> ";
        }
        chain += *iter;
      }
      if (!chain.empty()) {
        chain += " -> ";
      }
      chain += fragment_name;
      throw SyntaxCompileError(
        SyntaxCompileError::ERR_STATE_INVALID,
        "circular fragments include: " + chain);
    }
    include_stack.push_back(fragment_name);
    resolveIncludesInEntries(it->second, "fragments." + fragment_name, fragments, include_stack, expanded_entries);
    include_stack.pop_back();
  }

  void SyntaxRuleCompiler::resolveIncludesInEntries(const nlohmann::json& entries_json, const U8String& source_path,
    const FragmentMap& fragments, List<U8String>& include_stack, nlohmann::json& expanded_entries) {
    if (!entries_json.is_array()) {
      throw SyntaxCompileError(
        SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
        source_path + " must be an array");
    }
    for (size_t i = 0; i < entries_json.size(); ++i) {
      const nlohmann::json& entry_json = entries_json[i];
      const U8String entry_path = makeJsonPath(source_path, i);
      if (!entry_json.is_object()) {
        throw SyntaxCompileError(
          SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
          entry_path + " must be an object");
      }
      const bool has_include = entry_json.contains("include");
      const bool has_includes = entry_json.contains("includes");
      if (!has_include && !has_includes) {
        expanded_entries.push_back(entry_json);
        continue;
      }
      if (has_include && has_includes) {
        throw SyntaxCompileError(
          SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
          entry_path + " cannot contain both include and includes");
      }
      if (entry_json.size() != 1) {
        throw SyntaxCompileError(
          SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
          entry_path + " include/includes rule must not contain other fields");
      }
      if (has_include) {
        const nlohmann::json& include_json = entry_json["include"];
        if (!include_json.is_string()) {
          throw SyntaxCompileError(
            SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
            entry_path + ".include must be a string");
        }
        appendFragmentEntries(include_json.get<U8String>(), entry_path + ".include", fragments, include_stack, expanded_entries);
        continue;
      }
      const nlohmann::json& includes_json = entry_json["includes"];
      if (!includes_json.is_array()) {
        throw SyntaxCompileError(
          SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
          entry_path + ".includes must be an array");
      }
      for (size_t j = 0; j < includes_json.size(); ++j) {
        if (!includes_json[j].is_string()) {
          throw SyntaxCompileError(
            SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
            makeJsonPath(entry_path + ".includes", j) + " must be a string");
        }
        appendFragmentEntries(includes_json[j].get<U8String>(),
          makeJsonPath(entry_path + ".includes", j), fragments, include_stack, expanded_entries);
      }
    }
  }

  SyntaxRuleCompiler::FragmentMap SyntaxRuleCompiler::collectFragments(nlohmann::json& root) {
    FragmentMap fragments;
    if (!root.contains("fragments")) {
      return fragments;
    }
    const nlohmann::json& fragments_json = root["fragments"];
    if (!fragments_json.is_object()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "fragments");
    }
    for (const auto& item : fragments_json.items()) {
      if (!item.value().is_array()) {
        throw SyntaxCompileError(
          SyntaxCompileError::ERR_JSON_PROPERTY_INVALID,
          "fragments." + item.key());
      }
      fragments.insert_or_assign(item.key(), item.value());
    }
    return fragments;
  }

  SyntaxRuleCompiler::KeywordGroupMap SyntaxRuleCompiler::parseKeywordsSection(
    const SharedPtr<SyntaxRule>& rule, nlohmann::json& root) const {
    KeywordGroupMap result;
    if (!root.contains("keywords")) {
      return result;
    }
    const nlohmann::json& kw_json = root["keywords"];
    if (!kw_json.is_object()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords");
    }
    for (const auto& item : kw_json.items()) {
      const U8String& group_name = item.key();
      const nlohmann::json& val = item.value();
      KeywordGroupSpec spec;
      if (val.is_array()) {
        int32_t sid = resolveStyleIdOrThrow(rule, group_name, "keywords." + group_name);
        for (const nlohmann::json& w : val) {
          if (!w.is_string() || w.get<U8String>().empty()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords." + group_name + "[]");
          }
          spec.words.push_back({w.get<U8String>(), sid});
        }
      } else if (val.is_object()) {
        U8String style_name = group_name;
        if (val.contains("style")) {
          if (!val["style"].is_string()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords." + group_name + ".style");
          }
          style_name = val["style"].get<U8String>();
        }
        int32_t sid = resolveStyleIdOrThrow(rule, style_name, "keywords." + group_name + ".style");
        if (val.contains("caseInsensitive")) {
          if (!val["caseInsensitive"].is_boolean()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords." + group_name + ".caseInsensitive");
          }
          spec.case_insensitive = val["caseInsensitive"].get<bool>();
        }
        if (val.contains("extraWordChars")) {
          if (!val["extraWordChars"].is_string()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords." + group_name + ".extraWordChars");
          }
          spec.extra_word_chars = val["extraWordChars"].get<U8String>();
        }
        if (!val.contains("words") || !val["words"].is_array()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords." + group_name + ".words");
        }
        for (const nlohmann::json& w : val["words"]) {
          if (!w.is_string() || w.get<U8String>().empty()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords." + group_name + ".words[]");
          }
          spec.words.push_back({w.get<U8String>(), sid});
        }
      } else {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords." + group_name);
      }
      result.insert_or_assign(group_name, std::move(spec));
    }
    return result;
  }

  DelimitedSpec SyntaxRuleCompiler::parseOneDelimitedObject(const SharedPtr<SyntaxRule>& rule,
    const nlohmann::json& obj, const U8String& path, bool require_name) const {
    if (!obj.is_object()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path);
    }
    DelimitedSpec spec;
    if (obj.contains("name")) {
      if (!obj["name"].is_string() || obj["name"].get<U8String>().empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".name");
      }
      spec.name = obj["name"].get<U8String>();
    } else if (require_name) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, path + ".name");
    }
    if (!obj.contains("start") || !obj["start"].is_string() || obj["start"].get<U8String>().empty()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".start");
    }
    spec.start = obj["start"].get<U8String>();

    bool has_kind = false;
    if (obj.contains("kind")) {
      if (!obj["kind"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".kind");
      }
      spec.kind = parseScopeSkipKind(obj["kind"].get<U8String>(), path + ".kind");
      has_kind = true;
    }
    if (obj.contains("end")) {
      if (!obj["end"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".end");
      }
      spec.end = obj["end"].get<U8String>();
    }
    if (obj.contains("multiLine")) {
      if (!obj["multiLine"].is_boolean()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".multiLine");
      }
      spec.multi_line = obj["multiLine"].get<bool>();
    }
    if (!has_kind) {
      if (spec.end.empty()) {
        spec.kind = ScopeSkipKind::LINE_COMMENT;
      } else if (spec.multi_line) {
        spec.kind = ScopeSkipKind::BLOCK_COMMENT;
      } else {
        spec.kind = ScopeSkipKind::STRING;
      }
    }
    if (spec.kind == ScopeSkipKind::STRING && spec.end.empty()) {
      spec.end = spec.start;
    }
    if (spec.kind == ScopeSkipKind::BLOCK_COMMENT) {
      spec.multi_line = true;
    }
    if (spec.kind != ScopeSkipKind::LINE_COMMENT && spec.end.empty()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, path + ".end");
    }
    if (obj.contains("escape")) {
      if (!obj["escape"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".escape");
      }
      spec.escape = obj["escape"].get<U8String>();
    }
    if (!obj.contains("style") || !obj["style"].is_string()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, path + ".style");
    }
    spec.style_id = resolveStyleIdOrThrow(rule, obj["style"].get<U8String>(), path + ".style");
    if (obj.contains("innerState")) {
      if (!obj["innerState"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".innerState");
      }
      spec.inner_state_str = obj["innerState"].get<U8String>();
    }
    if (obj.contains("skipInScope")) {
      if (!obj["skipInScope"].is_boolean()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".skipInScope");
      }
      spec.skip_in_scope = obj["skipInScope"].get<bool>();
    }
    if (obj.contains("skipInBracket")) {
      if (!obj["skipInBracket"].is_boolean()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, path + ".skipInBracket");
      }
      spec.skip_in_bracket = obj["skipInBracket"].get<bool>();
    }
    return spec;
  }

  SyntaxRuleCompiler::DelimitedMap SyntaxRuleCompiler::parseDelimitedSection(
    const SharedPtr<SyntaxRule>& rule, nlohmann::json& root, List<DelimitedSpec>& ordered_delimited) const {
    DelimitedMap result;
    if (!root.contains("delimited")) {
      return result;
    }
    const nlohmann::json& delim_json = root["delimited"];
    if (!delim_json.is_array()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "delimited");
    }
    for (size_t i = 0; i < delim_json.size(); ++i) {
      DelimitedSpec spec = parseOneDelimitedObject(rule, delim_json[i], makeJsonPath("delimited", i), true);
      ordered_delimited.push_back(spec);
      result.insert_or_assign(spec.name, std::move(spec));
    }
    return result;
  }

  void SyntaxRuleCompiler::parseStates(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root,
    const KeywordGroupMap& keywords_map, const DelimitedMap& delimited_map,
    List<DelimitedSpec>& all_delimited_specs) {
    if (!root.contains("states")) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "states");
    }
    FragmentMap fragments = collectFragments(root);
    const nlohmann::json& states_json = root["states"];
    if (!states_json.is_object()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "states");
    }
    for (const auto& item : states_json.items()) {
      const U8String& key = item.key();
      const nlohmann::json& state_json = item.value();
      if (!state_json.is_array()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, key);
      }
      StateRule state_rule;
      state_rule.name = key;
      nlohmann::json expanded_state_json = nlohmann::json::array();
      List<U8String> include_stack;
      resolveIncludesInEntries(state_json, "states." + key, fragments, include_stack, expanded_state_json);
      parseState(rule, state_rule, expanded_state_json, keywords_map, delimited_map, all_delimited_specs);
      int32_t state_id = rule->getOrCreateStateId(state_rule.name);
      rule->state_rules_map.insert_or_assign(state_id, std::move(state_rule));
    }

    // Collect auto-generated continuation states for multiLine DELIMITED rules
    List<std::pair<int32_t, StateRule>> generated_cont_states;
    int32_t inline_delim_counter = 0;

    // After states parsing, resolve state references & create delimited continuation states
    for (std::pair<const int32_t, StateRule>& pair : rule->state_rules_map) {
      StateRule& state_rule = pair.second;
      for (TokenRule& token_rule : state_rule.token_rules) {
        if (!token_rule.goto_state_str.empty()) {
          token_rule.goto_state = rule->getOrCreateStateId(token_rule.goto_state_str);
          if (!rule->containsRule(token_rule.goto_state)) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND,
              "state: " + token_rule.goto_state_str);
          }
        }
        if (!token_rule.push_state_str.empty()) {
          token_rule.push_state = rule->getOrCreateStateId(token_rule.push_state_str);
          if (!rule->containsRule(token_rule.push_state)) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND,
              "push: " + token_rule.push_state_str);
          }
        }
        for (const auto& [group, state_name] : token_rule.sub_state_strs) {
          int32_t sub_state_id = rule->getOrCreateStateId(state_name);
          if (!rule->containsRule(sub_state_id)) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND,
              "subState: " + state_name);
          }
          token_rule.sub_states.insert_or_assign(group, sub_state_id);
        }
        if (token_rule.kind == TokenRuleKind::DELIMITED) {
          if (!token_rule.delim_spec.inner_state_str.empty()) {
            int32_t inner_id = rule->getOrCreateStateId(token_rule.delim_spec.inner_state_str);
            if (!rule->containsRule(inner_id)) {
              throw SyntaxCompileError(SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND,
                "delimited.innerState: " + token_rule.delim_spec.inner_state_str);
            }
            token_rule.delim_spec.inner_state = inner_id;
          }
          if (token_rule.delim_spec.multi_line) {
            U8String cont_name = token_rule.delim_spec.name.empty()
              ? ("__delim_cont_inline_" + std::to_string(inline_delim_counter++))
              : ("__delim_cont_" + token_rule.delim_spec.name);
            int32_t cont_id = rule->getOrCreateStateId(cont_name);
            token_rule.delim_spec.cont_state_id = cont_id;
            bool already_exists = rule->containsRule(cont_id);
            if (!already_exists) {
              for (const auto& [gid, _] : generated_cont_states) {
                if (gid == cont_id) { already_exists = true; break; }
              }
            }
            if (!already_exists) {
              StateRule cont_state;
              cont_state.name = cont_name;
              cont_state.is_delim_continuation = true;
              cont_state.delim_cont_spec = token_rule.delim_spec;
              generated_cont_states.push_back({cont_id, std::move(cont_state)});
            }
          }
        }
      }
      if (!state_rule.line_end_state_str.empty()) {
        state_rule.line_end_state = rule->getOrCreateStateId(state_rule.line_end_state_str);
        if (!rule->containsRule(state_rule.line_end_state)) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND,
            "onLineEndState: " + state_rule.line_end_state_str);
        }
      }
    }
    for (auto& [cid, cstate] : generated_cont_states) {
      rule->state_rules_map.insert_or_assign(cid, std::move(cstate));
    }
  }

  void SyntaxRuleCompiler::parseState(const SharedPtr<SyntaxRule>& rule, StateRule& state_rule,
    const nlohmann::json& state_json, const KeywordGroupMap& keywords_map, const DelimitedMap& delimited_map,
    List<DelimitedSpec>& all_delimited_specs) {
    for (const nlohmann::json& token_json : state_json) {
      if (!token_json.is_object()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "state element");
      }
      if (token_json.contains("onLineEndState")) {
        const nlohmann::json& line_end_json = token_json["onLineEndState"];
        if (!line_end_json.is_string()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "onLineEndState");
        }
        state_rule.line_end_state_str = token_json["onLineEndState"];
        continue;
      }
      if (token_json.contains("onLineEndPop")) {
        const nlohmann::json& pop_json = token_json["onLineEndPop"];
        if (pop_json.is_boolean()) {
          state_rule.line_end_pop_count = pop_json.get<bool>() ? 1 : 0;
        } else if (pop_json.is_number_integer() && pop_json.get<int32_t>() >= 0) {
          state_rule.line_end_pop_count = pop_json.get<int32_t>();
        } else {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "onLineEndPop");
        }
        continue;
      }
      // importSyntax
      if (token_json.contains("importSyntax")) {
        ImportSyntaxRequest request;
        request.syntax_name = token_json["importSyntax"];
        if (token_json.contains("#ifdef")) {
          request.ifdef_macro = token_json["#ifdef"];
        }
        state_rule.import_requests.push_back(std::move(request));
        continue;
      }
      // useKeywords: string or array of top-level keyword group names (merged into one O(1) table)
      if (token_json.contains("useKeywords")) {
        const nlohmann::json& uk = token_json["useKeywords"];
        List<U8String> names;
        if (uk.is_string()) {
          names.push_back(uk.get<U8String>());
        } else if (uk.is_array()) {
          for (const nlohmann::json& el : uk) {
            if (!el.is_string()) {
              throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "useKeywords[]");
            }
            names.push_back(el.get<U8String>());
          }
        } else {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "useKeywords");
        }
        TokenRule kw_rule;
        kw_rule.kind = TokenRuleKind::KEYWORD_GROUP;
        bool first_group = true;
        for (const U8String& gname : names) {
          auto it = keywords_map.find(gname);
          if (it == keywords_map.end()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "useKeywords: unknown group " + gname);
          }
          if (first_group) {
            kw_rule.keyword_spec.case_insensitive = it->second.case_insensitive;
            kw_rule.keyword_spec.extra_word_chars = it->second.extra_word_chars;
            first_group = false;
          } else {
            for (char ch : it->second.extra_word_chars) {
              if (kw_rule.keyword_spec.extra_word_chars.find(ch) == U8String::npos) {
                kw_rule.keyword_spec.extra_word_chars.push_back(ch);
              }
            }
          }
          for (const auto& wp : it->second.words) {
            kw_rule.keyword_spec.words.push_back(wp);
          }
        }
        if (token_json.contains("state")) kw_rule.goto_state_str = token_json["state"];
        if (token_json.contains("push")) kw_rule.push_state_str = token_json["push"];
        if (token_json.contains("pop")) {
          const nlohmann::json& pj = token_json["pop"];
          kw_rule.pop_count = pj.is_boolean() ? (pj.get<bool>() ? 1 : 0) : pj.get<int32_t>();
        }
        state_rule.token_rules.push_back(std::move(kw_rule));
        continue;
      }
      // Inline keywords entry: { "keywords": ["if", "else"], "style": "keyword" }
      if (token_json.contains("keywords") && !token_json.contains("pattern")) {
        const nlohmann::json& kw_arr = token_json["keywords"];
        if (!kw_arr.is_array() || !token_json.contains("style") || !token_json["style"].is_string()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords");
        }
        TokenRule kw_rule;
        kw_rule.kind = TokenRuleKind::KEYWORD_GROUP;
        int32_t sid = resolveStyleIdOrThrow(rule, token_json["style"].get<U8String>(), "keywords.style");
        if (token_json.contains("caseInsensitive") && token_json["caseInsensitive"].is_boolean()) {
          kw_rule.keyword_spec.case_insensitive = token_json["caseInsensitive"].get<bool>();
        }
        if (token_json.contains("extraWordChars") && token_json["extraWordChars"].is_string()) {
          kw_rule.keyword_spec.extra_word_chars = token_json["extraWordChars"].get<U8String>();
        }
        for (const nlohmann::json& w : kw_arr) {
          if (!w.is_string() || w.get<U8String>().empty()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "keywords[]");
          }
          kw_rule.keyword_spec.words.push_back({w.get<U8String>(), sid});
        }
        if (token_json.contains("state")) kw_rule.goto_state_str = token_json["state"];
        if (token_json.contains("push")) kw_rule.push_state_str = token_json["push"];
        if (token_json.contains("pop")) {
          const nlohmann::json& pj = token_json["pop"];
          kw_rule.pop_count = pj.is_boolean() ? (pj.get<bool>() ? 1 : 0) : pj.get<int32_t>();
        }
        state_rule.token_rules.push_back(std::move(kw_rule));
        continue;
      }
      // useDelimited: string or array of top-level delimited rule names
      if (token_json.contains("useDelimited")) {
        const nlohmann::json& ud = token_json["useDelimited"];
        List<U8String> names;
        if (ud.is_string()) {
          names.push_back(ud.get<U8String>());
        } else if (ud.is_array()) {
          for (const nlohmann::json& el : ud) {
            if (!el.is_string()) {
              throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "useDelimited[]");
            }
            names.push_back(el.get<U8String>());
          }
        } else {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "useDelimited");
        }
        for (const U8String& dname : names) {
          auto it = delimited_map.find(dname);
          if (it == delimited_map.end()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "useDelimited: unknown rule " + dname);
          }
          TokenRule dr;
          dr.kind = TokenRuleKind::DELIMITED;
          dr.delim_spec = it->second;
          state_rule.token_rules.push_back(std::move(dr));
        }
        continue;
      }
      // Inline delimited entry: { "delimited": { ... } }
      if (token_json.contains("delimited") && !token_json.contains("pattern")) {
        DelimitedSpec spec = parseOneDelimitedObject(rule, token_json["delimited"], "delimited", false);
        all_delimited_specs.push_back(spec);
        TokenRule dr;
        dr.kind = TokenRuleKind::DELIMITED;
        dr.delim_spec = std::move(spec);
        state_rule.token_rules.push_back(std::move(dr));
        continue;
      }

      if (!token_json.contains("pattern")) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "pattern");
      }
      TokenRule token_rule;
      token_rule.kind = TokenRuleKind::REGEX;
      token_rule.pattern = token_json["pattern"];
      // Pattern may reference variables, perform variable substitution
      replaceVariable(token_rule.pattern, rule->variables_map);
      // state / push / pop
      if (token_json.contains("state")) {
        if (!token_json["state"].is_string()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "state");
        }
        token_rule.goto_state_str = token_json["state"];
      }
      if (token_json.contains("push")) {
        if (!token_json["push"].is_string()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "push");
        }
        if (!token_rule.goto_state_str.empty()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "cannot specify both state and push");
        }
        token_rule.push_state_str = token_json["push"];
      }
      if (token_json.contains("pop")) {
        const nlohmann::json& pop_json = token_json["pop"];
        if (pop_json.is_boolean()) {
          token_rule.pop_count = pop_json.get<bool>() ? 1 : 0;
        } else if (pop_json.is_number_integer() && pop_json.get<int32_t>() >= 0) {
          token_rule.pop_count = pop_json.get<int32_t>();
        } else {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "pop");
        }
      }
      // style / styles
      if (token_json.contains("style")) {
        U8String style_name = token_json["style"];
        int32_t style_id = resolveStyleIdOrThrow(rule, style_name, "style");
        token_rule.style_ids.insert_or_assign(0, style_id);
      } else if (token_json.contains("styles")) {
        const nlohmann::json& styles_json = token_json["styles"];
        if (!styles_json.is_array()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "styles");
        }
        size_t size = styles_json.size();
        if (size % 2 != 0) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "styles elements count % 2 != 0");
        }
        for (size_t i = 0; i < size; i += 2) {
          U8String style_name = styles_json[i + 1];
          int32_t style_id = resolveStyleIdOrThrow(rule, style_name, "styles");
          token_rule.style_ids.insert_or_assign(styles_json[i], style_id);
        }
      }
      // subState / subStates
      if (token_json.contains("subState")) {
        U8String sub_state_name = token_json["subState"];
        token_rule.sub_state_strs.insert_or_assign(0, sub_state_name);
      } else if (token_json.contains("subStates")) {
        const nlohmann::json& sub_states_json = token_json["subStates"];
        if (!sub_states_json.is_array()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "subStates");
        }
        size_t sub_size = sub_states_json.size();
        if (sub_size % 2 != 0) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "subStates elements count % 2 != 0");
        }
        for (size_t i = 0; i < sub_size; i += 2) {
          U8String sub_state_name = sub_states_json[i + 1];
          token_rule.sub_state_strs.insert_or_assign(static_cast<int32_t>(sub_states_json[i].get<int>()), sub_state_name);
        }
      }
      // Must have at least one of style, subState, or PDA transition
      if (token_rule.style_ids.empty() && token_rule.sub_state_strs.empty()
        && token_rule.push_state_str.empty() && token_rule.pop_count == 0) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "must have style/styles or subState/subStates");
      }
      state_rule.token_rules.push_back(std::move(token_rule));
    }
  }

  void SyntaxRuleCompiler::parseScopeRules(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root,
    const List<DelimitedSpec>& all_delimited_specs) {
    if (!root.contains("scopeRules")) {
      return;
    }
    const nlohmann::json& scope_rules_json = root["scopeRules"];
    if (!scope_rules_json.is_object()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules");
    }

    // Auto-inherit skips declared via first-class "delimited" (deduplicated with explicit skips)
    for (const DelimitedSpec& dspec : all_delimited_specs) {
      if (dspec.skip_in_scope) {
        appendDelimitedSkipRule(rule->scope_skip_rules, dspec);
      }
    }

    if (scope_rules_json.contains("skips")) {
      if (!scope_rules_json["skips"].is_array()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.skips");
      }
      int32_t skip_id_counter = static_cast<int32_t>(rule->scope_skip_rules.size());
      for (const nlohmann::json& skip_json : scope_rules_json["skips"]) {
        ScopeSkipRule sr = parseSkipRuleJson(skip_json, "scopeRules.skips[]", skip_id_counter);
        bool dup = false;
        for (const ScopeSkipRule& existing : rule->scope_skip_rules) {
          if (existing.kind == sr.kind && existing.start == sr.start && existing.end == sr.end
              && existing.escape == sr.escape && existing.multi_line == sr.multi_line) {
            dup = true;
            break;
          }
        }
        if (!dup) {
          sr.rule_id = skip_id_counter++;
          rule->scope_skip_rules.push_back(std::move(sr));
        }
      }
    }

    if (!scope_rules_json.contains("rules")) {
      return;
    }
    if (!scope_rules_json["rules"].is_array()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules");
    }
    int32_t rule_id_counter = 0;
    for (const nlohmann::json& scope_rule_json : scope_rules_json["rules"]) {
      if (!scope_rule_json.is_object()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[]");
      }
      ScopeRule scope_rule;
      if (!scope_rule_json.contains("kind")) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "scopeRules.rules[].kind");
      }
      if (!scope_rule_json["kind"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].kind");
      }
      scope_rule.kind = parseScopeRuleKind(scope_rule_json["kind"]);
      if (!scope_rule_json.contains("start")) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "scopeRules.rules[].start");
      }
      if (!scope_rule_json["start"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].start");
      }
      scope_rule.start = scope_rule_json["start"];
      if (scope_rule.start.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].start");
      }
      if (scope_rule_json.contains("end")) {
        if (!scope_rule_json["end"].is_string()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].end");
        }
        scope_rule.end = scope_rule_json["end"];
      } else if (scope_rule.kind != ScopeRuleKind::INDENT_START) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "scopeRules.rules[].end");
      }
      if (scope_rule.kind == ScopeRuleKind::INDENT_START && !scope_rule.end.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].end");
      }
      if (scope_rule.kind != ScopeRuleKind::INDENT_START && scope_rule.end.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].end");
      }
      if (scope_rule_json.contains("branches")) {
        if (!scope_rule_json["branches"].is_array()) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].branches");
        }
        for (const nlohmann::json& branch_json : scope_rule_json["branches"]) {
          if (!branch_json.is_string()) {
            throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "scopeRules.rules[].branches[]");
          }
          scope_rule.branch_keywords.emplace(branch_json);
        }
      }
      scope_rule.rule_id = rule_id_counter;
      rule->scope_rules.push_back(std::move(scope_rule));
      rule_id_counter++;
    }
  }

  void SyntaxRuleCompiler::parseBracketRules(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root,
    const List<DelimitedSpec>& all_delimited_specs) {
    if (!root.contains("bracketRules")) {
      return;
    }
    const nlohmann::json& bracket_rules_json = root["bracketRules"];
    if (!bracket_rules_json.is_object()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules");
    }

    bool inherit_scope_skips = true;
    if (bracket_rules_json.contains("inheritScopeSkips")) {
      if (!bracket_rules_json["inheritScopeSkips"].is_boolean()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules.inheritScopeSkips");
      }
      inherit_scope_skips = bracket_rules_json["inheritScopeSkips"];
    }

    int32_t skip_id_counter = 0;
    if (inherit_scope_skips) {
      for (const ScopeSkipRule& skip_rule : rule->scope_skip_rules) {
        ScopeSkipRule inherited_rule = skip_rule;
        inherited_rule.rule_id = skip_id_counter++;
        rule->bracket_skip_rules.push_back(std::move(inherited_rule));
      }
    }
    for (const DelimitedSpec& dspec : all_delimited_specs) {
      if (dspec.skip_in_bracket) {
        appendDelimitedSkipRule(rule->bracket_skip_rules, dspec);
      }
    }
    skip_id_counter = static_cast<int32_t>(rule->bracket_skip_rules.size());
    if (bracket_rules_json.contains("skips")) {
      if (!bracket_rules_json["skips"].is_array()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules.skips");
      }
      for (const nlohmann::json& skip_json : bracket_rules_json["skips"]) {
        rule->bracket_skip_rules.push_back(parseSkipRuleJson(skip_json, "bracketRules.skips[]", skip_id_counter++));
      }
    }

    if (!bracket_rules_json.contains("pairs")) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "bracketRules.pairs");
    }
    if (!bracket_rules_json["pairs"].is_array() || bracket_rules_json["pairs"].empty()) {
      throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules.pairs");
    }

    int32_t rule_id_counter = 0;
    for (const nlohmann::json& pair_json : bracket_rules_json["pairs"]) {
      if (!pair_json.is_object()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules.pairs[]");
      }
      if (!pair_json.contains("start")) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "bracketRules.pairs[].start");
      }
      if (!pair_json["start"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules.pairs[].start");
      }
      if (!pair_json.contains("end")) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_MISSED, "bracketRules.pairs[].end");
      }
      if (!pair_json["end"].is_string()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules.pairs[].end");
      }

      BracketRule bracket_rule;
      bracket_rule.start = pair_json["start"];
      bracket_rule.end = pair_json["end"];
      if (bracket_rule.start.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules.pairs[].start");
      }
      if (bracket_rule.end.empty() || bracket_rule.start == bracket_rule.end) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_JSON_PROPERTY_INVALID, "bracketRules.pairs[].end");
      }
      bracket_rule.start_char_len = static_cast<int32_t>(Utf8Util::countCharsFast(bracket_rule.start));
      bracket_rule.end_char_len = static_cast<int32_t>(Utf8Util::countCharsFast(bracket_rule.end));
      bracket_rule.start_utf16_len = static_cast<int32_t>(Utf8Util::countUtf16UnitsFast(bracket_rule.start));
      bracket_rule.end_utf16_len = static_cast<int32_t>(Utf8Util::countUtf16UnitsFast(bracket_rule.end));
      bracket_rule.rule_id = rule_id_counter++;
      rule->bracket_rules.push_back(std::move(bracket_rule));
    }
  }

  void SyntaxRuleCompiler::compileStatePattern(StateRule& state_rule) {
    freeRegex(state_rule.regex);
    state_rule.regex = nullptr;
    for (TokenRule& tr : state_rule.token_rules) {
      freeRegex(tr.single_regex);
      tr.single_regex = nullptr;
    }
    state_rule.token_group_offsets.clear();
    state_rule.has_g_anchor = false;
    state_rule.use_fast_dispatch = false;
    state_rule.has_bulk_fallback = false;
    state_rule.bulk_fallback_style_id = 0;
    state_rule.bulk_fallback_rule_idx = -1;
    std::memset(state_rule.bulk_stop_mask, 0, 256);
    std::memset(state_rule.any_rule_first_mask, 0, 256);
    for (auto& bucket : state_rule.dispatch_table) bucket.clear();
    state_rule.state_skip_kind = StateSkipFilterKind::NONE;
    state_rule.state_skip_eol_state = -1;
    state_rule.state_skip_literals.clear();
    std::memset(state_rule.state_skip_mask, 0, 256);

    if (state_rule.is_delim_continuation) {
      state_rule.use_fast_dispatch = true;
      state_rule.state_skip_kind = StateSkipFilterKind::LITERALS;
      state_rule.state_skip_literals = {state_rule.delim_cont_spec.end};
      if (!state_rule.delim_cont_spec.end.empty()) {
        state_rule.state_skip_mask[static_cast<unsigned char>(state_rule.delim_cont_spec.end[0])] = 1;
      }
      return;
    }

    size_t token_size = state_rule.token_rules.size();
    bool has_non_regex_rules = false;

    for (size_t i = 0; i < token_size; ++i) {
      TokenRule& token_rule = state_rule.token_rules[i];
      token_rule.keyword_table.reset();
      token_rule.token_dfa.reset();
      token_rule.has_sub_states = !token_rule.sub_states.empty();
      token_rule.needs_line_start = false;
      token_rule.needs_word_start = false;
      token_rule.has_ident_prefix = false;
      token_rule.ident_follow_require_space = false;
      token_rule.ident_follow_allow_space = false;
      token_rule.ident_follow_char = '\0';
      token_rule.req_ascii[0] = 0;
      token_rule.req_ascii[1] = 0;
      token_rule.literal_prefix.clear();
      token_rule.can_match_empty = false;
      token_rule.branch_required_literals.clear();
      std::memset(token_rule.first_bytes, 0, 256);

      if (token_rule.kind == TokenRuleKind::DELIMITED) {
        has_non_regex_rules = true;
        token_rule.exec_kind = FastExecKind::DELIMITED;
        token_rule.fast_style_id = token_rule.delim_spec.style_id;
        if (!token_rule.delim_spec.start.empty()) {
          token_rule.first_bytes[static_cast<unsigned char>(token_rule.delim_spec.start[0])] = 1;
          token_rule.literal_prefix = token_rule.delim_spec.start;
          token_rule.branch_required_literals.push_back(token_rule.delim_spec.start);
        }
        continue;
      }

      if (token_rule.kind == TokenRuleKind::KEYWORD_GROUP) {
        has_non_regex_rules = true;
        token_rule.exec_kind = FastExecKind::KEYWORD_TABLE;
        auto kt = makeSharedPtr<KeywordTable>();
        kt->configure(token_rule.keyword_spec.case_insensitive, token_rule.keyword_spec.extra_word_chars);
        for (const auto& [w, sid] : token_rule.keyword_spec.words) {
          kt->addWord(w, sid);
        }
        kt->finalize();
        kt->populateFirstBytes(token_rule.first_bytes);
        token_rule.keyword_table = std::move(kt);
        continue;
      }

      // TokenRuleKind::REGEX
      U8String err;
      int group_count = PatternUtil::countCaptureGroups(token_rule.pattern, err);
      if (!err.empty()) {
        throw SyntaxCompileError(SyntaxCompileError::ERR_PATTERN_INVALID, err + ": " + token_rule.pattern);
      }
      token_rule.group_count = group_count;

      // Always validate & compile individual OnigRegex (also serves as non-ASCII bailout target)
      token_rule.single_regex = compileRegexOrThrow(token_rule.pattern, token_rule.pattern);

      RegexStaticInfo sinfo = analyzeRegexStatic(token_rule.pattern);
      if (sinfo.has_g_anchor) {
        state_rule.has_g_anchor = true;
      }
      std::memcpy(token_rule.first_bytes, sinfo.first_bytes, 256);
      token_rule.can_match_empty = sinfo.can_match_empty;
      token_rule.needs_line_start = sinfo.needs_line_start;
      token_rule.needs_word_start = sinfo.needs_word_start;
      token_rule.has_ident_prefix = sinfo.has_ident_prefix;
      token_rule.ident_follow_require_space = sinfo.ident_follow_require_space;
      token_rule.ident_follow_allow_space = sinfo.ident_follow_allow_space;
      token_rule.ident_follow_char = sinfo.ident_follow_char;
      token_rule.req_ascii[0] = sinfo.req_ascii[0];
      token_rule.req_ascii[1] = sinfo.req_ascii[1];
      token_rule.literal_prefix = sinfo.literal_prefix;
      token_rule.branch_required_literals = std::move(sinfo.branch_required_literals);

      const bool single_style_group0 = !token_rule.has_sub_states
        && (token_rule.group_count == 0
            || (token_rule.style_ids.size() == 1 && token_rule.style_ids.count(0) == 1));

      if (sinfo.is_any_single_char && single_style_group0) {
        token_rule.exec_kind = FastExecKind::ANY_SINGLE_CHAR;
        token_rule.fast_style_id = token_rule.getGroupStyleId(0);
      } else if (sinfo.exact_literal && single_style_group0) {
        token_rule.exec_kind = FastExecKind::EXACT_LITERAL;
        token_rule.fast_style_id = token_rule.getGroupStyleId(0);
      } else if (sinfo.is_keyword_alternation && !token_rule.has_sub_states
                 && token_rule.style_ids.size() == 1
                 && token_rule.style_ids.count(sinfo.keyword_capture_group) == 1) {
        int32_t sid = token_rule.style_ids.at(sinfo.keyword_capture_group);
        auto kt = makeSharedPtr<KeywordTable>();
        kt->configure(false);
        for (const U8String& w : sinfo.extracted_keywords) {
          kt->addWord(w, sid);
        }
        kt->finalize();
        token_rule.keyword_table = std::move(kt);
        token_rule.exec_kind = FastExecKind::KEYWORD_TABLE;
        token_rule.fast_style_id = sid;
        // Re-populate tighter first_bytes directly from keyword table
        std::memset(token_rule.first_bytes, 0, 256);
        token_rule.keyword_table->populateFirstBytes(token_rule.first_bytes);
      } else if (single_style_group0) {
        auto dfa = makeSharedPtr<TokenDfa>();
        if (dfa->compile(token_rule.pattern)) {
          token_rule.token_dfa = std::move(dfa);
          token_rule.exec_kind = FastExecKind::TOKEN_DFA;
          token_rule.fast_style_id = token_rule.getGroupStyleId(0);
        } else {
          token_rule.exec_kind = FastExecKind::ONIG_ANCHORED;
        }
      } else {
        token_rule.exec_kind = FastExecKind::ONIG_ANCHORED;
      }
    }

    // Use Fast First-Byte Anchored Dispatch unless state uses \G or exceeds 65535 rules
    if (!state_rule.has_g_anchor && token_size <= 65535) {
      state_rule.use_fast_dispatch = true;

      size_t active_rule_count = token_size;
      if (token_size > 0) {
        const TokenRule& last = state_rule.token_rules.back();
        if (last.exec_kind == FastExecKind::ANY_SINGLE_CHAR
            && last.goto_state < 0 && last.push_state < 0 && last.pop_count == 0) {
          state_rule.has_bulk_fallback = true;
          state_rule.bulk_fallback_rule_idx = static_cast<int32_t>(token_size - 1);
          state_rule.bulk_fallback_style_id = last.fast_style_id;
          active_rule_count = token_size - 1;
        }
      }

      for (size_t i = 0; i < active_rule_count; ++i) {
        const TokenRule& tr = state_rule.token_rules[i];
        const uint16_t idx16 = static_cast<uint16_t>(i);
        for (int b = 0; b < 256; ++b) {
          if (tr.first_bytes[b]) {
            state_rule.dispatch_table[b].push_back(idx16);
            state_rule.any_rule_first_mask[b] = 1;
            if (state_rule.has_bulk_fallback) {
              state_rule.bulk_stop_mask[b] = 1;
            }
          }
        }
      }
      return;
    }

    // Legacy fallback: compile merged regex for states using \G
    if (!has_non_regex_rules) {
      U8String merged_pattern;
      int32_t total_group_count {0};
      state_rule.token_group_offsets.reserve(token_size);
      for (size_t i = 0; i < token_size; ++i) {
        TokenRule& token_rule = state_rule.token_rules[i];
        token_rule.group_offset_start = 1 + total_group_count;
        state_rule.token_group_offsets.push_back(token_rule.group_offset_start);
        total_group_count += 1 + token_rule.group_count;
        if (i > 0) merged_pattern += "|";
        merged_pattern += "(";
        merged_pattern += token_rule.pattern;
        merged_pattern += ")";
      }
      state_rule.group_count = total_group_count;
      state_rule.regex = compileRegexOrThrow(merged_pattern, merged_pattern);
      state_rule.merged_pattern = std::move(merged_pattern);
    }
  }

  void SyntaxRuleCompiler::buildStateSkipFilters(const SharedPtr<SyntaxRule>& rule) {
    if (rule == nullptr) return;

    auto eolStateOf = [&](int32_t sid) -> int32_t {
      auto it = rule->state_rules_map.find(sid);
      if (it == rule->state_rules_map.end()) return sid;
      const StateRule& sr = it->second;
      return sr.line_end_state >= 0 ? sr.line_end_state : sid;
    };

    for (auto& [state_id, state_rule] : rule->state_rules_map) {
      if (state_rule.is_delim_continuation) {
        state_rule.state_skip_eol_state = state_id;
        continue;
      }
      if (state_rule.has_g_anchor || state_rule.line_end_pop_count > 0 || !state_rule.use_fast_dispatch) {
        state_rule.state_skip_kind = StateSkipFilterKind::NONE;
        continue;
      }

      const int32_t expected_eol = eolStateOf(state_id);

      // BFS within the SameEol equivalence class (flat non-PDA states whose EOL resolves to expected_eol)
      HashSet<int32_t> same_eol_visited;
      std::queue<int32_t> q;
      same_eol_visited.insert(state_id);
      q.push(state_id);

      List<const TokenRule*> boundary_rules;
      bool can_filter = true;

      while (!q.empty() && can_filter) {
        int32_t u = q.front();
        q.pop();
        auto uit = rule->state_rules_map.find(u);
        if (uit == rule->state_rules_map.end()) continue;
        const StateRule& usr = uit->second;
        if (usr.has_g_anchor || usr.line_end_pop_count > 0 || usr.is_delim_continuation) {
          can_filter = false;
          break;
        }
        for (const TokenRule& tr : usr.token_rules) {
          if (tr.kind == TokenRuleKind::DELIMITED) {
            if (tr.delim_spec.multi_line) {
              boundary_rules.push_back(&tr);
            }
            continue;
          }
          if (tr.push_state >= 0 || tr.pop_count > 0) {
            boundary_rules.push_back(&tr);
            continue;
          }
          if (tr.goto_state >= 0 && tr.goto_state != u) {
            int32_t v = tr.goto_state;
            auto vit = rule->state_rules_map.find(v);
            if (vit != rule->state_rules_map.end()
                && !vit->second.has_g_anchor
                && vit->second.line_end_pop_count == 0
                && !vit->second.is_delim_continuation
                && eolStateOf(v) == expected_eol) {
              if (same_eol_visited.insert(v).second) {
                q.push(v);
              }
            } else {
              boundary_rules.push_back(&tr);
            }
          }
        }
      }

      if (!can_filter) {
        state_rule.state_skip_kind = StateSkipFilterKind::NONE;
        continue;
      }

      if (boundary_rules.empty()) {
        state_rule.state_skip_kind = StateSkipFilterKind::NEVER_CHANGES;
        state_rule.state_skip_eol_state = expected_eol;
        continue;
      }

      bool any_empty = false;
      bool all_have_literals = true;
      for (const TokenRule* br : boundary_rules) {
        if (br->can_match_empty) {
          any_empty = true;
          break;
        }
        if (br->branch_required_literals.empty()) {
          all_have_literals = false;
        }
      }
      if (any_empty) {
        state_rule.state_skip_kind = StateSkipFilterKind::NONE;
        continue;
      }

      if (all_have_literals) {
        List<U8String> lits;
        for (const TokenRule* br : boundary_rules) {
          for (const U8String& lit : br->branch_required_literals) {
            if (lit.empty()) continue;
            if (std::find(lits.begin(), lits.end(), lit) == lits.end()) {
              lits.push_back(lit);
            }
          }
        }
        if (!lits.empty() && lits.size() <= 16) {
          state_rule.state_skip_kind = StateSkipFilterKind::LITERALS;
          state_rule.state_skip_eol_state = expected_eol;
          state_rule.state_skip_literals = std::move(lits);
          std::memset(state_rule.state_skip_mask, 0, 256);
          for (const U8String& lit : state_rule.state_skip_literals) {
            state_rule.state_skip_mask[static_cast<unsigned char>(lit[0])] = 1;
          }
          continue;
        }
      }

      // Fall back to boundary first-byte mask
      uint8_t mask[256] {};
      for (const TokenRule* br : boundary_rules) {
        for (int b = 0; b < 256; ++b) {
          mask[b] |= br->first_bytes[b];
        }
      }
      int set_count = 0;
      for (int b = 0; b < 256; ++b) set_count += mask[b];
      if (set_count < 256) {
        state_rule.state_skip_kind = StateSkipFilterKind::BYTE_MASK;
        state_rule.state_skip_eol_state = expected_eol;
        std::memcpy(state_rule.state_skip_mask, mask, 256);
      } else {
        state_rule.state_skip_kind = StateSkipFilterKind::NONE;
      }
    }
  }

  void SyntaxRuleCompiler::processImportSyntaxRequests(const SharedPtr<SyntaxRule>& rule) {
    struct PendingImportState {
      int32_t state_id {SyntaxRule::kDefaultStateId};
      List<ImportSyntaxRequest> requests;
    };

    List<PendingImportState> pending_states;
    pending_states.reserve(rule->state_rules_map.size());
    for (auto& [state_id, state_rule] : rule->state_rules_map) {
      if (state_rule.import_requests.empty()) {
        continue;
      }
      PendingImportState pending_state;
      pending_state.state_id = state_id;
      pending_state.requests = state_rule.import_requests;
      pending_states.push_back(std::move(pending_state));
      state_rule.import_requests.clear();
    }

    for (const PendingImportState& pending_state : pending_states) {
      for (const ImportSyntaxRequest& request : pending_state.requests) {
        // #ifdef
        if (!request.ifdef_macro.empty()) {
          if (m_host_ == nullptr || !m_host_->isMacroDefined(request.ifdef_macro)) {
            continue;
          }
        }
        if (m_host_ == nullptr) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_STATE_INVALID,
            "importSyntax requires Engine, syntax: " + request.syntax_name);
        }
        SharedPtr<SyntaxRule> source_rule = m_host_->findSyntaxRuleByName(request.syntax_name);
        if (source_rule == nullptr) {
          throw SyntaxCompileError(SyntaxCompileError::ERR_IMPORT_SYNTAX_NOT_FOUND,
            "importSyntax not found: " + request.syntax_name);
        }
        importSyntaxRule(rule, pending_state.state_id, source_rule);
      }
    }
  }

  void SyntaxRuleCompiler::importSyntaxRule(const SharedPtr<SyntaxRule>& target_rule, int32_t target_state_id,
    const SharedPtr<SyntaxRule>& source_rule) {
    // Offset is the current max state id + 1 in target_rule
    int32_t max_state_id = 0;
    for (const auto& [id, _] : target_rule->state_rules_map) {
      if (id > max_state_id) {
        max_state_id = id;
      }
    }
    // Also check pre-allocated IDs in state_id_map
    for (const auto& [_, id] : target_rule->state_id_map) {
      if (id > max_state_id) {
        max_state_id = id;
      }
    }
    int32_t state_id_offset = max_state_id + 1;

    // Max style id tracking
    int32_t max_style_id = 0;
    int32_t style_id_offset = 0;
    if (m_inline_style_) {
      for (const auto& [id, _] : target_rule->style_mapping->style_id_name_map) {
        if (id > max_style_id) {
          max_style_id = id;
        }
      }
      style_id_offset = max_style_id;
      for (auto& [id, inline_style] : source_rule->inline_styles) {
        target_rule->inline_styles.emplace(id + style_id_offset, inline_style);
      }
      if (source_rule->style_mapping != nullptr) {
        for (const auto& [id, name] : source_rule->style_mapping->style_id_name_map) {
          if (id > 0) {
            target_rule->style_mapping->style_id_name_map.emplace(id + style_id_offset, name);
          }
        }
      }
    }

    // Merge default state TokenRules from importSyntax into the current state
    auto source_default_it = source_rule->state_rules_map.find(SyntaxRule::kDefaultStateId);
    if (source_default_it != source_rule->state_rules_map.end()) {
      const StateRule& source_default = source_default_it->second;
      StateRule& target_state = target_rule->getStateRule(target_state_id);
      for (const TokenRule& src_token : source_default.token_rules) {
        TokenRule new_token = src_token;
        resetCompiledTokenRuleRuntime(new_token);
        // goto_state offset
        if (new_token.goto_state >= 0) {
          if (new_token.goto_state == SyntaxRule::kDefaultStateId) {
            new_token.goto_state = target_state_id;
          } else {
            new_token.goto_state += state_id_offset;
          }
        }
        // push_state offset
        if (new_token.push_state >= 0) {
          if (new_token.push_state == SyntaxRule::kDefaultStateId) {
            new_token.push_state = target_state_id;
          } else {
            new_token.push_state += state_id_offset;
          }
        }
        // sub_states offset
        for (auto& [group, sub_state_id] : new_token.sub_states) {
          if (sub_state_id == SyntaxRule::kDefaultStateId) {
            sub_state_id = target_state_id;
          } else {
            sub_state_id += state_id_offset;
          }
        }
        // style id offset
        if (m_inline_style_) {
          for (auto& [_, style_id] : new_token.style_ids) {
            style_id += style_id_offset;
          }
          for (auto& [_, style_id] : new_token.keyword_spec.words) {
            style_id += style_id_offset;
          }
          if (new_token.kind == TokenRuleKind::DELIMITED) {
            new_token.delim_spec.style_id += style_id_offset;
          }
        }
        if (new_token.kind == TokenRuleKind::DELIMITED) {
          if (new_token.delim_spec.inner_state >= 0) {
            new_token.delim_spec.inner_state = (new_token.delim_spec.inner_state == SyntaxRule::kDefaultStateId)
              ? target_state_id : (new_token.delim_spec.inner_state + state_id_offset);
          }
          if (new_token.delim_spec.cont_state_id >= 0) {
            new_token.delim_spec.cont_state_id += state_id_offset;
          }
          new_token.delim_spec.inner_state_str.clear();
        }
        // Clear goto_state_str, push_state_str and sub_state_strs (already compiled to IDs)
        new_token.goto_state_str.clear();
        new_token.push_state_str.clear();
        new_token.sub_state_strs.clear();
        target_state.token_rules.push_back(std::move(new_token));
      }
    }

    // Move other states from importSyntax to target_rule with state_id offset
    for (const auto& [source_state_id, source_state_rule] : source_rule->state_rules_map) {
      if (source_state_id == SyntaxRule::kDefaultStateId) {
        continue;
      }
      int32_t new_state_id = source_state_id + state_id_offset;
      StateRule new_state = source_state_rule;
      clearCompiledStateRuntime(new_state);
      for (TokenRule& token_rule : new_state.token_rules) {
        // Fix goto_state for each TokenRule
        if (token_rule.goto_state >= 0) {
          if (token_rule.goto_state == SyntaxRule::kDefaultStateId) {
            token_rule.goto_state = target_state_id; // goto default -> goto current state
          } else {
            token_rule.goto_state += state_id_offset;
          }
        }
        if (token_rule.push_state >= 0) {
          if (token_rule.push_state == SyntaxRule::kDefaultStateId) {
            token_rule.push_state = target_state_id;
          } else {
            token_rule.push_state += state_id_offset;
          }
        }
        // sub_states offset
        for (auto& [group, sub_state_id] : token_rule.sub_states) {
          if (sub_state_id == SyntaxRule::kDefaultStateId) {
            sub_state_id = target_state_id;
          } else {
            sub_state_id += state_id_offset;
          }
        }
        // style id offset
        if (m_inline_style_) {
          for (auto& [_, style_id] : token_rule.style_ids) {
            style_id += style_id_offset;
          }
          for (auto& [_, style_id] : token_rule.keyword_spec.words) {
            style_id += style_id_offset;
          }
          if (token_rule.kind == TokenRuleKind::DELIMITED) {
            token_rule.delim_spec.style_id += style_id_offset;
          }
        }
        if (token_rule.kind == TokenRuleKind::DELIMITED) {
          if (token_rule.delim_spec.inner_state >= 0) {
            token_rule.delim_spec.inner_state = (token_rule.delim_spec.inner_state == SyntaxRule::kDefaultStateId)
              ? target_state_id : (token_rule.delim_spec.inner_state + state_id_offset);
          }
          if (token_rule.delim_spec.cont_state_id >= 0) {
            token_rule.delim_spec.cont_state_id += state_id_offset;
          }
          token_rule.delim_spec.inner_state_str.clear();
        }
        token_rule.goto_state_str.clear();
        token_rule.push_state_str.clear();
        token_rule.sub_state_strs.clear();
      }
      // Fix delim_cont_spec if this imported state is a delimited continuation state
      if (new_state.is_delim_continuation) {
        if (m_inline_style_) {
          new_state.delim_cont_spec.style_id += style_id_offset;
        }
        if (new_state.delim_cont_spec.inner_state >= 0) {
          new_state.delim_cont_spec.inner_state = (new_state.delim_cont_spec.inner_state == SyntaxRule::kDefaultStateId)
            ? target_state_id : (new_state.delim_cont_spec.inner_state + state_id_offset);
        }
        new_state.delim_cont_spec.cont_state_id = new_state_id;
        new_state.delim_cont_spec.inner_state_str.clear();
      }
      // Fix line_end_state
      if (new_state.line_end_state >= 0) {
        if (new_state.line_end_state == SyntaxRule::kDefaultStateId) {
          new_state.line_end_state = target_state_id;
        } else {
          new_state.line_end_state += state_id_offset;
        }
      }
      new_state.line_end_state_str.clear();

      U8String new_state_name = "__imported_" + source_rule->name + "_" + source_state_rule.name;
      target_rule->state_id_map.insert_or_assign(new_state_name, new_state_id);
      target_rule->state_rules_map.insert_or_assign(new_state_id, std::move(new_state));
    }
  }

  void SyntaxRuleCompiler::replaceVariable(U8String& text, HashMap<U8String, U8String>& variables_map) {
    if (variables_map.empty() || text.find("${") == U8String::npos) {
      return;
    }
    U8String out;
    out.reserve(text.size());
    size_t pos = 0;
    while (pos < text.size()) {
      size_t start = text.find("${", pos);
      if (start == U8String::npos) {
        out.append(text, pos, U8String::npos);
        break;
      }
      out.append(text, pos, start - pos);
      size_t close = text.find('}', start + 2);
      if (close == U8String::npos) {
        out.append(text, start, U8String::npos);
        break;
      }
      U8String ref_name = text.substr(start + 2, close - (start + 2));
      auto it = variables_map.find(ref_name);
      if (it != variables_map.end()) {
        out += it->second;
        pos = close + 1;
      } else {
        out.push_back('$');
        pos = start + 1;
      }
    }
    text = std::move(out);
  }

  int32_t SyntaxRuleCompiler::parseColorSafe(const U8String& color_str) {
    if (color_str.empty()) {
      return 0;
    }
    const char* str = color_str.c_str();
    if (*str == '#') {
      str++;
    }
    size_t len = 0;
    const char* ptr = str;
    while(*ptr) {
      len++;
      ptr++;
    }
    char* end_ptr;
    uint32_t color = strtoul(str, &end_ptr, 16);
    // Check if the entire string was parsed (end_ptr should point to end of string)
    if (*end_ptr != '\0') {
      // Parse failed, or contains non-hexadecimal characters
      return 0;
    }
    if (len == 6) {
      color |= 0xFF000000;
    } else if (len != 8) {
      return 0;
    }
    return static_cast<int32_t>(color);
  }
}
