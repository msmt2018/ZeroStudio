#ifndef SWEETLINE_INTERNAL_SYNTAX_H
#define SWEETLINE_INTERNAL_SYNTAX_H

#include <array>
#include <cstdint>
#include <oniguruma.h>
#include <nlohmann/json.hpp>
#include "sweetline/syntax.h"
#include "lazy_dfa.h"

namespace NS_SWEETLINE {

  /// Bidirectional registry between highlight style names and positive integer style IDs.
  struct StyleMapping {
    StyleMapping();

    HashMap<U8String, int32_t> style_name_id_map;
    HashMap<int32_t, U8String> style_id_name_map;

    void registerStyleName(const U8String& style_name, int32_t style_id);
    int32_t getStyleId(const U8String& style_name) const;
    int32_t getOrCreateStyleId(const U8String& style_name);
    const U8String& getStyleName(int32_t style_id) const;

  private:
    int32_t m_style_id_counter_ {1};
    static int32_t kDefaultStyleId;
    static U8String kDefaultStyleName;
  };

  /// Lexical skip category shared by delimited rules, scope rules, and bracket rules.
  enum struct ScopeSkipKind : int8_t {
    LINE_COMMENT = 0,
    BLOCK_COMMENT,
    STRING
  };

  /// Declaration kind of a TokenRule parsed from JSON.
  enum class TokenRuleKind : uint8_t {
    REGEX = 0,
    KEYWORD_GROUP = 1,
    DELIMITED = 2
  };

  /// Compiled execution tier chosen for a TokenRule during fast first-byte dispatch.
  enum class FastExecKind : uint8_t {
    ONIG_ANCHORED = 0,
    EXACT_LITERAL = 1,
    KEYWORD_TABLE = 2,
    TOKEN_DFA = 3,
    DELIMITED = 4,
    ANY_SINGLE_CHAR = 5
  };

  /// Declarative keyword table specification (`"keywords"` section or inline `"keywordGroup"`).
  struct KeywordGroupSpec {
    List<std::pair<U8String, int32_t>> words;
    bool case_insensitive {false};
    U8String extra_word_chars;
  };

  /// Declarative delimited span specification (`"delimited"` section for strings and comments).
  struct DelimitedSpec {
    ScopeSkipKind kind {ScopeSkipKind::STRING};
    U8String name;
    U8String start;
    U8String end;
    U8String escape;
    bool multi_line {false};
    int32_t style_id {0};
    U8String inner_state_str;
    int32_t inner_state {-1};
    int32_t cont_state_id {-1}; ///< Auto-generated PDA continuation state for multi-line delimited spans.
    bool skip_in_scope {true};
    bool skip_in_bracket {true};
  };

  /// Single token matching rule inside a lexical state.
  struct TokenRule {
    TokenRuleKind kind {TokenRuleKind::REGEX};
    U8String pattern;
    KeywordGroupSpec keyword_spec;
    DelimitedSpec delim_spec;
    HashMap<int32_t, int32_t> style_ids;
    U8String goto_state_str;
    int32_t group_count {0};
    int32_t group_offset_start {0};
    int32_t goto_state {-1};
    U8String push_state_str;
    int32_t push_state {-1};
    int32_t pop_count {0};

    HashMap<int32_t, U8String> sub_state_strs;
    HashMap<int32_t, int32_t> sub_states;

    // Compiled runtime acceleration tables (reset on importSyntax copy, rebuilt at compile time).
    FastExecKind exec_kind {FastExecKind::ONIG_ANCHORED};
    OnigRegex single_regex {nullptr};
    int32_t fast_style_id {0};
    bool has_sub_states {false};
    bool needs_line_start {false};
    bool needs_word_start {false};
    bool has_ident_prefix {false};
    bool ident_follow_require_space {false};
    bool ident_follow_allow_space {false};
    char ident_follow_char {'\0'};
    uint64_t req_ascii[2] {0, 0};
    U8String literal_prefix;
    SharedPtr<KeywordTable> keyword_table;
    SharedPtr<TokenDfa> token_dfa;
    uint8_t first_bytes[256] {};
    bool can_match_empty {false};
    List<U8String> branch_required_literals;

    int32_t getGroupStyleId(int32_t group) const;
    int32_t getGroupSubState(int32_t group) const;

    static int32_t kDefaultStyleId;
    static TokenRule kEmpty;
#ifdef SWEETLINE_DEBUG
    void dump() const;
#endif
  };

  /// Deferred `importSyntax` request resolved after local state IDs are allocated.
  struct ImportSyntaxRequest {
    U8String syntax_name;
    U8String ifdef_macro;
  };

  /// Compile-time state-only line skip filter strategy used by advanceLineStateOnly().
  enum class StateSkipFilterKind : uint8_t {
    NONE = 0,          ///< Cannot skip; run full state-only scanner.
    NEVER_CHANGES = 1, ///< End-of-line state is guaranteed constant without inspecting bytes.
    LITERALS = 2,      ///< Skip line unless one of state_skip_literals appears in the line.
    BYTE_MASK = 3      ///< Skip line unless any byte flagged in state_skip_mask appears in the line.
  };

  /// Compiled rule set for a single lexical state.
  struct StateRule {
    U8String name;
    List<TokenRule> token_rules;
    U8String line_end_state_str;
    int32_t line_end_state {-1};
    int32_t line_end_pop_count {0};
    bool is_delim_continuation {false};
    DelimitedSpec delim_cont_spec;
    U8String merged_pattern;
    OnigRegex regex {nullptr};
    int32_t group_count {0};
    List<int32_t> token_group_offsets;
    bool has_g_anchor {false};
    List<ImportSyntaxRequest> import_requests;

    // Compiled first-byte dispatch & bulk-fallback tables.
    bool use_fast_dispatch {false};
    bool has_bulk_fallback {false};
    int32_t bulk_fallback_style_id {0};
    int32_t bulk_fallback_rule_idx {-1};
    uint8_t bulk_stop_mask[256] {};
    uint8_t any_rule_first_mask[256] {};
    std::array<List<uint16_t>, 256> dispatch_table;

    // Compiled state-only boundary skip filter.
    StateSkipFilterKind state_skip_kind {StateSkipFilterKind::NONE};
    int32_t state_skip_eol_state {-1};
    List<U8String> state_skip_literals;
    uint8_t state_skip_mask[256] {};

    static StateRule kEmpty;
#ifdef SWEETLINE_DEBUG
    void dump() const;
#endif
  };

  /// Scope rule matching strategy for indent guides.
  enum struct ScopeRuleKind : int8_t {
    DELIMITER = 0,
    WORD,
    INDENT_START
  };

  /// Lexical skip rule preventing strings/comments from triggering scope or bracket markers.
  struct ScopeSkipRule {
    ScopeSkipKind kind {ScopeSkipKind::STRING};
    U8String start;
    U8String end;
    U8String escape;
    bool multi_line {false};
    int32_t rule_id {0};

#ifdef SWEETLINE_DEBUG
    void dump() const;
#endif
  };

  /// Scope rule defining an indent guide block.
  struct ScopeRule {
    ScopeRuleKind kind {ScopeRuleKind::DELIMITER};
    U8String start;
    U8String end;
    std::unordered_set<U8String> branch_keywords;
    int32_t rule_id {0};

#ifdef SWEETLINE_DEBUG
    void dump() const;
#endif
  };

  /// Opening/closing bracket marker pair rule with precomputed column lengths.
  struct BracketRule {
    U8String start;
    U8String end;
    int32_t start_char_len {0};
    int32_t end_char_len {0};
    int32_t start_utf16_len {0};
    int32_t end_utf16_len {0};
    int32_t rule_id {0};

#ifdef SWEETLINE_DEBUG
    void dump() const;
#endif
  };

  struct SyntaxRuleRuntimeData;
  class SyntaxRuleCompiler;

  /// Internal compiled syntax representation wrapped by public immutable Syntax.
  struct SyntaxRule {
    U8String name;
    HashSet<U8String> file_names;
    HashSet<U8String> file_suffixes;
    List<U8String> file_name_patterns;
    HashMap<int32_t, Style> inline_styles;
    UniquePtr<StyleMapping> style_mapping;
    HashMap<U8String, U8String> variables_map;
    HashMap<int32_t, StateRule> state_rules_map;
    HashMap<U8String, int32_t> state_id_map;
    List<ScopeRule> scope_rules;
    List<ScopeSkipRule> scope_skip_rules;
    List<BracketRule> bracket_rules;
    List<ScopeSkipRule> bracket_skip_rules;

    bool containsInlineStyle(int32_t style_id) const;
    Style getInlineStyle(int32_t style_id) const;

    int32_t getOrCreateStateId(const U8String& state_name);
    bool containsRule(int32_t state_id) const;
    StateRule& getStateRule(int32_t state_id);
    const StateRule& getStateRule(int32_t state_id) const;
    bool matchesFileNamePattern(const U8String& file_name, size_t index) const;

    bool hasPdaTransitions() const;
    int32_t resolveTopState(int32_t stack_id) const;
    int32_t applyStateTransition(int32_t stack_id, int32_t goto_state, int32_t push_state, int32_t pop_count) const;
    int32_t applyLineEndState(int32_t stack_id) const;

    SyntaxRule();
    ~SyntaxRule();
    SyntaxRule(const SyntaxRule&) = delete;
    SyntaxRule& operator=(const SyntaxRule&) = delete;
    SyntaxRule(SyntaxRule&&) = delete;
    SyntaxRule& operator=(SyntaxRule&&) = delete;

    constexpr static int32_t kDefaultStateId = 0;
    constexpr static const char* kDefaultStateName = "default";
#ifdef SWEETLINE_DEBUG
    void dump() const;
#endif
  private:
    int32_t m_state_id_counter_ {1};
    UniquePtr<SyntaxRuleRuntimeData> m_runtime_data_;

    friend class SyntaxRuleCompiler;
  };

  /// Internal friend bridge constructing and unwrapping public immutable Syntax handles.
  struct SyntaxAccessor {
    static SharedPtr<const Syntax> make(SharedPtr<SyntaxRule> rule, StylePalette palette) {
      return SharedPtr<const Syntax>(new Syntax(std::move(rule), std::move(palette)));
    }
    static SharedPtr<SyntaxRule> rule(const SharedPtr<const Syntax>& syntax) {
      return syntax ? syntax->m_rule_ : nullptr;
    }
    static SharedPtr<const SyntaxRule> constRule(const SharedPtr<const Syntax>& syntax) {
      return syntax ? syntax->m_rule_ : nullptr;
    }
  };

  /// Compile-time lookup interface supplied by EngineImpl for macros and importSyntax resolution.
  class SyntaxCompileHost {
  public:
    virtual ~SyntaxCompileHost() = default;
    virtual bool isMacroDefined(const U8String& macro_name) const = 0;
    virtual SharedPtr<SyntaxRule> findSyntaxRuleByName(const U8String& name) const = 0;
  };

  /// Compiler transforming a JSON syntax definition into an immutable runtime SyntaxRule.
  class SyntaxRuleCompiler {
  public:
    explicit SyntaxRuleCompiler(const SharedPtr<StyleMapping>& style_mapping, bool inline_style,
                                const SyntaxCompileHost* host = nullptr);

    SharedPtr<SyntaxRule> compileSyntaxFromJson(const U8String& json);
    SharedPtr<SyntaxRule> compileSyntaxFromFile(const U8String& file);

  private:
    using FragmentMap = HashMap<U8String, nlohmann::json>;
    using KeywordGroupMap = HashMap<U8String, KeywordGroupSpec>;
    using DelimitedMap = HashMap<U8String, DelimitedSpec>;

    SharedPtr<StyleMapping> m_style_mapping_;
    bool m_inline_style_ {false};
    const SyntaxCompileHost* m_host_ {nullptr};

    int32_t resolveStyleIdOrThrow(const SharedPtr<SyntaxRule>& rule, const U8String& style_name,
                                  const U8String& property_name) const;
    static void parseSyntaxName(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root);
    static void parseFileNames(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root);
    static void parseFileSuffixes(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root);
    static void parseFileNamePatterns(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root);
    static void compileFileNamePatterns(const SharedPtr<SyntaxRule>& rule);
    static void parseVariables(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root);
    static void parseInlineStyles(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root);
    KeywordGroupMap parseKeywordsSection(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root) const;
    DelimitedMap parseDelimitedSection(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root,
                                       List<DelimitedSpec>& ordered_delimited) const;
    DelimitedSpec parseOneDelimitedObject(const SharedPtr<SyntaxRule>& rule, const nlohmann::json& obj,
                                          const U8String& path, bool require_name) const;
    static U8String makeJsonPath(const U8String& parent_path, size_t index);
    static void appendFragmentEntries(const U8String& fragment_name, const U8String& reference_path,
                                      const FragmentMap& fragments, List<U8String>& include_stack,
                                      nlohmann::json& expanded_entries);
    static void resolveIncludesInEntries(const nlohmann::json& entries_json, const U8String& source_path,
                                         const FragmentMap& fragments, List<U8String>& include_stack,
                                         nlohmann::json& expanded_entries);
    static FragmentMap collectFragments(nlohmann::json& root);
    void parseStates(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root, const KeywordGroupMap& keywords_map,
                     const DelimitedMap& delimited_map, List<DelimitedSpec>& all_delimited_specs);
    void parseState(const SharedPtr<SyntaxRule>& rule, StateRule& state_rule, const nlohmann::json& state_json,
                    const KeywordGroupMap& keywords_map, const DelimitedMap& delimited_map,
                    List<DelimitedSpec>& all_delimited_specs);
    void parseScopeRules(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root,
                         const List<DelimitedSpec>& all_delimited_specs);
    static void parseBracketRules(const SharedPtr<SyntaxRule>& rule, nlohmann::json& root,
                                  const List<DelimitedSpec>& all_delimited_specs);
    static void compileStatePattern(StateRule& state_rule);
    static void buildStateSkipFilters(const SharedPtr<SyntaxRule>& rule);
    void processImportSyntaxRequests(const SharedPtr<SyntaxRule>& rule);
    void importSyntaxRule(const SharedPtr<SyntaxRule>& target_rule, int32_t target_state_id,
                          const SharedPtr<SyntaxRule>& source_rule);
    static void replaceVariable(U8String& text, HashMap<U8String, U8String>& variables_map);
    static int32_t parseColorSafe(const U8String& color_str);
  };

} // namespace NS_SWEETLINE

#endif // SWEETLINE_INTERNAL_SYNTAX_H
