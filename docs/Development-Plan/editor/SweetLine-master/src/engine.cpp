#include <algorithm>
#include "sweetline/engine.h"
#include "sweetline/util.h"
#include "internal_highlight.h"
#include "internal_syntax.h"

namespace NS_SWEETLINE {

  namespace {
    /// Heuristic specificity score used to rank competing fileNamePattern regexes deterministically:
    /// more literal characters win, then fewer wildcard/quantifier constructs, then longer pattern text.
    struct PatternSpecificity {
      size_t literal_count {0};
      size_t generic_count {0};
      size_t pattern_length {0};
    };

    bool isAsciiRouteWordChar(char ch) {
      return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
        || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-';
    }

    bool isGenericRegexEscape(char ch) {
      switch (ch) {
      case 'A': case 'z': case 'b': case 'B': case 'd': case 'D':
      case 's': case 'S': case 'w': case 'W': case 'p': case 'P':
      case 'h': case 'H': case 'v': case 'V': case 'R': case 'X':
      case 'Q': case 'E':
        return true;
      default:
        return false;
      }
    }

    PatternSpecificity computePatternSpecificity(const U8String& pattern_text) {
      PatternSpecificity result;
      result.pattern_length = pattern_text.size();
      for (size_t i = 0; i < pattern_text.size(); ++i) {
        const char ch = pattern_text[i];
        if (ch == '\\' && i + 1 < pattern_text.size()) {
          const char escaped = pattern_text[++i];
          if (isGenericRegexEscape(escaped)) result.generic_count++;
          else result.literal_count++;
          continue;
        }
        if (ch == '[') {
          result.generic_count++;
          while (++i < pattern_text.size()) {
            if (pattern_text[i] == '\\' && i + 1 < pattern_text.size()) {
              ++i;
              continue;
            }
            if (pattern_text[i] == ']') break;
          }
          continue;
        }
        if (isAsciiRouteWordChar(ch)) {
          result.literal_count++;
          continue;
        }
        switch (ch) {
        case '.': case '*': case '+': case '?': case '|':
        case '(': case ')': case '{': case '}': case '^': case '$':
          result.generic_count++;
          break;
        default:
          result.literal_count++;
          break;
        }
      }
      return result;
    }

    bool isBetterPatternSpecificity(const PatternSpecificity& a, const PatternSpecificity& b) {
      if (a.literal_count != b.literal_count) return a.literal_count > b.literal_count;
      if (a.generic_count != b.generic_count) return a.generic_count < b.generic_count;
      return a.pattern_length > b.pattern_length;
    }

    /// Zero-copy read-only LineSource indexing line byte slices inside an existing string_view.
    /// Used by Engine's one-shot helpers to avoid copying input text into a chunked Document.
    class StringViewLineSource : public LineSource {
    public:
      explicit StringViewLineSource(std::string_view text) : m_text_(text) {
        if (text.empty()) return;
        m_lines_.reserve(std::max<size_t>(16, text.size() / 32));
        size_t start = 0;
        for (size_t i = 0; i < text.size(); ++i) {
          if (text[i] != '\n' && text[i] != '\r') continue;
          size_t end = i;
          if (text[i] == '\r' && i + 1 < text.size() && text[i + 1] == '\n') ++i;
          m_lines_.push_back({start, end - start});
          start = i + 1;
        }
        if (start < text.size()) {
          m_lines_.push_back({start, text.size() - start});
        } else if (!text.empty() && (text.back() == '\n' || text.back() == '\r')) {
          m_lines_.push_back({text.size(), 0});
        }
      }

      uint32_t lineCount() const override {
        return static_cast<uint32_t>(m_lines_.size());
      }

      bool readLine(uint32_t line, std::string_view& out_view, U8String&) const override {
        if (line >= m_lines_.size()) return false;
        out_view = m_text_.substr(m_lines_[line].first, m_lines_[line].second);
        return true;
      }

    private:
      std::string_view m_text_;
      List<std::pair<size_t, size_t>> m_lines_;
    };

    /// Snapshot static style names and optional inline Style records into a dense StylePalette
    /// indexed directly by Token::style_id for O(1) lookup during rendering.
    StylePalette buildPaletteForRule(const SharedPtr<SyntaxRule>& rule, const SharedPtr<StyleMapping>& shared_mapping,
                                     bool inline_style) {
      StylePalette palette;
      if (inline_style && rule != nullptr && rule->style_mapping != nullptr) {
        palette.has_inline_styles = true;
        int32_t max_id = 0;
        for (const auto& [id, _] : rule->style_mapping->style_id_name_map) {
          if (id > max_id) max_id = id;
        }
        for (const auto& [id, _] : rule->inline_styles) {
          if (id > max_id) max_id = id;
        }
        palette.names.resize(static_cast<size_t>(max_id) + 1, "default");
        palette.styles.resize(static_cast<size_t>(max_id) + 1);
        for (const auto& [id, name] : rule->style_mapping->style_id_name_map) {
          if (id >= 0) palette.names[static_cast<size_t>(id)] = name;
        }
        for (const auto& [id, st] : rule->inline_styles) {
          if (id >= 0 && static_cast<size_t>(id) < palette.styles.size()) {
            palette.styles[static_cast<size_t>(id)] = st;
          }
        }
        return palette;
      }

      if (shared_mapping != nullptr) {
        int32_t max_id = 0;
        for (const auto& [id, _] : shared_mapping->style_id_name_map) {
          if (id > max_id) max_id = id;
        }
        palette.names.resize(static_cast<size_t>(max_id) + 1, "default");
        for (const auto& [id, name] : shared_mapping->style_id_name_map) {
          if (id >= 0) palette.names[static_cast<size_t>(id)] = name;
        }
      }
      return palette;
    }
  } // namespace

  class EngineImpl : public SyntaxCompileHost {
  public:
    EngineImpl() : m_style_mapping_(makeSharedPtr<StyleMapping>()) {}

    void defineMacro(const U8String& name) { m_macros_.insert(name); }
    void undefineMacro(const U8String& name) { m_macros_.erase(name); }
    bool isMacroDefined(const U8String& name) const override {
      return m_macros_.find(name) != m_macros_.end();
    }

    void registerStyle(const U8String& name, int32_t style_id) {
      m_style_mapping_->registerStyleName(name, style_id);
    }

    const U8String& styleName(int32_t style_id) const {
      return m_style_mapping_->getStyleName(style_id);
    }

    SharedPtr<SyntaxRule> findSyntaxRuleByName(const U8String& name) const override {
      auto it = m_syntax_by_name_.find(name);
      if (it == m_syntax_by_name_.end()) return nullptr;
      return SyntaxAccessor::rule(it->second);
    }

    SharedPtr<const Syntax> registerCompiledRule(SharedPtr<SyntaxRule> rule, bool inline_style) {
      StylePalette palette = buildPaletteForRule(rule, m_style_mapping_, inline_style);
      SharedPtr<const Syntax> syntax = SyntaxAccessor::make(rule, std::move(palette));
      m_syntax_by_name_.insert_or_assign(syntax->name(), syntax);
      return syntax;
    }

    SharedPtr<const Syntax> compileJson(const U8String& json, bool inline_style) {
      SyntaxRuleCompiler compiler(m_style_mapping_, inline_style, this);
      SharedPtr<SyntaxRule> rule = compiler.compileSyntaxFromJson(json);
      return registerCompiledRule(std::move(rule), inline_style);
    }

    SharedPtr<const Syntax> compileFile(const U8String& path, bool inline_style) {
      SyntaxRuleCompiler compiler(m_style_mapping_, inline_style, this);
      SharedPtr<SyntaxRule> rule = compiler.compileSyntaxFromFile(path);
      return registerCompiledRule(std::move(rule), inline_style);
    }

    SharedPtr<const Syntax> findSyntaxByName(const U8String& name) const {
      auto it = m_syntax_by_name_.find(name);
      return it == m_syntax_by_name_.end() ? nullptr : it->second;
    }

    SharedPtr<const Syntax> findSyntaxByFileName(const U8String& file_name) const {
      if (file_name.empty()) return nullptr;
      const U8String base_name = FileUtil::getPathName(file_name);
      if (base_name.empty()) return nullptr;

      // Tier 1: exact base file name match (e.g. "CMakeLists.txt", "Dockerfile"); deterministic tie-break by name.
      SharedPtr<const Syntax> exact_match = nullptr;
      for (const auto& [_, syn] : m_syntax_by_name_) {
        const auto& names = syn->fileNames();
        if (names.find(base_name) != names.end()) {
          if (exact_match == nullptr || syn->name() < exact_match->name()) {
            exact_match = syn;
          }
        }
      }
      if (exact_match != nullptr) return exact_match;

      // Tier 2: longest suffix match so compound extensions (e.g. ".gradle.kts") beat shorter ones (".kts").
      SharedPtr<const Syntax> suffix_match = nullptr;
      size_t best_suffix_len = 0;
      for (const auto& [_, syn] : m_syntax_by_name_) {
        for (const U8String& suffix : syn->fileSuffixes()) {
          if (!StrUtil::endsWith(base_name, suffix)) continue;
          if (suffix_match == nullptr || suffix.size() > best_suffix_len
              || (suffix.size() == best_suffix_len && syn->name() < suffix_match->name())) {
            suffix_match = syn;
            best_suffix_len = suffix.size();
          }
        }
      }
      if (suffix_match != nullptr) return suffix_match;

      // Tier 3: fileNamePattern regex match ranked by specificity score.
      SharedPtr<const Syntax> pattern_match = nullptr;
      PatternSpecificity best_spec;
      U8String best_pattern;
      for (const auto& [_, syn] : m_syntax_by_name_) {
        SharedPtr<const SyntaxRule> rule = SyntaxAccessor::constRule(syn);
        if (rule == nullptr) continue;
        for (size_t i = 0; i < rule->file_name_patterns.size(); ++i) {
          if (!rule->matchesFileNamePattern(base_name, i)) continue;
          const U8String& pat = rule->file_name_patterns[i];
          const PatternSpecificity spec = computePatternSpecificity(pat);
          bool better = false;
          if (pattern_match == nullptr || isBetterPatternSpecificity(spec, best_spec)) {
            better = true;
          } else if (!isBetterPatternSpecificity(best_spec, spec)) {
            better = (syn->name() != pattern_match->name()) ? (syn->name() < pattern_match->name()) : (pat < best_pattern);
          }
          if (better) {
            pattern_match = syn;
            best_spec = spec;
            best_pattern = pat;
          }
        }
      }
      return pattern_match;
    }

    SharedPtr<const Syntax> resolveSyntaxOrFile(const U8String& syntax_or_file) const {
      if (auto s = findSyntaxByName(syntax_or_file)) return s;
      return findSyntaxByFileName(syntax_or_file);
    }

  private:
    SharedPtr<StyleMapping> m_style_mapping_;
    HashSet<U8String> m_macros_;
    HashMap<U8String, SharedPtr<const Syntax>> m_syntax_by_name_;
  };

  Engine::Engine() : m_impl_(makeUniquePtr<EngineImpl>()) {}
  Engine::~Engine() = default;
  Engine::Engine(Engine&&) noexcept = default;
  Engine& Engine::operator=(Engine&&) noexcept = default;

  void Engine::defineMacro(const U8String& name) { m_impl_->defineMacro(name); }
  void Engine::undefineMacro(const U8String& name) { m_impl_->undefineMacro(name); }
  bool Engine::isMacroDefined(const U8String& name) const { return m_impl_->isMacroDefined(name); }

  void Engine::registerStyle(const U8String& name, int32_t style_id) { m_impl_->registerStyle(name, style_id); }
  const U8String& Engine::styleName(int32_t style_id) const { return m_impl_->styleName(style_id); }

  SharedPtr<const Syntax> Engine::compileJson(const U8String& json, bool inline_style) {
    return m_impl_->compileJson(json, inline_style);
  }

  SharedPtr<const Syntax> Engine::compileFile(const U8String& path, bool inline_style) {
    return m_impl_->compileFile(path, inline_style);
  }

  SharedPtr<const Syntax> Engine::findSyntaxByName(const U8String& name) const {
    return m_impl_->findSyntaxByName(name);
  }

  SharedPtr<const Syntax> Engine::findSyntaxByFileName(const U8String& file_name) const {
    return m_impl_->findSyntaxByFileName(file_name);
  }

  UniquePtr<Analyzer> Engine::createAnalyzer(SharedPtr<const Syntax> syntax, SharedPtr<const LineSource> source,
                                             const AnalyzerConfig& config) const {
    if (syntax == nullptr || source == nullptr) return nullptr;
    return makeUniquePtr<Analyzer>(std::move(syntax), std::move(source), config);
  }

  UniquePtr<Analyzer> Engine::createAnalyzerByName(const U8String& syntax_name, SharedPtr<const LineSource> source,
                                                   const AnalyzerConfig& config) const {
    return createAnalyzer(findSyntaxByName(syntax_name), std::move(source), config);
  }

  UniquePtr<Analyzer> Engine::createAnalyzerByFileName(const U8String& file_name, SharedPtr<const LineSource> source,
                                                       const AnalyzerConfig& config) const {
    return createAnalyzer(findSyntaxByFileName(file_name), std::move(source), config);
  }

  UniquePtr<DocumentAnalyzer> Engine::createDocumentAnalyzer(SharedPtr<Document> document,
                                                             const AnalyzerConfig& config) const {
    if (document == nullptr) return nullptr;
    SharedPtr<const Syntax> syn = findSyntaxByFileName(document->uri());
    if (syn == nullptr) return nullptr;
    return makeUniquePtr<DocumentAnalyzer>(std::move(syn), std::move(document), config);
  }

  UniquePtr<DocumentAnalyzer> Engine::createDocumentAnalyzerByName(const U8String& syntax_name,
                                                                   SharedPtr<Document> document,
                                                                   const AnalyzerConfig& config) const {
    if (document == nullptr) return nullptr;
    SharedPtr<const Syntax> syn = findSyntaxByName(syntax_name);
    if (syn == nullptr) return nullptr;
    return makeUniquePtr<DocumentAnalyzer>(std::move(syn), std::move(document), config);
  }

  void Engine::highlightText(const U8String& syntax_or_file, std::string_view text, HighlightResult& out,
                             ColumnUnit column_unit, const AnalyzerConfig& config) const {
    out.clear();
    out.column_unit = column_unit;
    SharedPtr<const Syntax> syn = m_impl_->resolveSyntaxOrFile(syntax_or_file);
    if (syn == nullptr) return;
    auto src = makeSharedPtr<StringViewLineSource>(text);
    // Disable structural tree allocation for pure one-shot syntax highlighting.
    AnalyzerConfig fast_cfg = config;
    fast_cfg.enable_indent_guides = false;
    fast_cfg.enable_bracket_pairs = false;
    Analyzer analyzer(std::move(syn), src, fast_cfg);
    HighlightQueryOptions opts;
    opts.column_unit = column_unit;
    opts.mode = HighlightMode::EXACT;
    analyzer.queryHighlight(0, src->lineCount(), out, opts);
  }

  HighlightResult Engine::highlightText(const U8String& syntax_or_file, std::string_view text,
                                        ColumnUnit column_unit, const AnalyzerConfig& config) const {
    HighlightResult out;
    highlightText(syntax_or_file, text, out, column_unit, config);
    return out;
  }

  LineEntry Engine::analyzeLine(const U8String& syntax_or_file, std::string_view line_text, uint32_t start_state,
                                List<Token>& out_tokens, ColumnUnit column_unit,
                                const AnalyzerConfig& config) const {
    LineEntry entry;
    entry.token_offset = static_cast<uint32_t>(out_tokens.size());
    entry.end_state = start_state;
    SharedPtr<const Syntax> syn = m_impl_->resolveSyntaxOrFile(syntax_or_file);
    if (syn == nullptr) return entry;

    SharedPtr<const SyntaxRule> rule = SyntaxAccessor::constRule(syn);
    LineHighlightAnalyzer line_analyzer(std::move(rule), config.max_line_bytes, config.regex_retry_limit);
    int32_t end_state = static_cast<int32_t>(start_state);
    bool truncated = false;
    line_analyzer.analyzeLine(line_text, static_cast<int32_t>(start_state), column_unit,
                              out_tokens, end_state, truncated);
    entry.token_count = static_cast<uint32_t>(out_tokens.size()) - entry.token_offset;
    entry.end_state = static_cast<uint32_t>(end_state);
    entry.flags = truncated ? kLineFlagTruncated : 0;
    return entry;
  }

  IndentGuideResult Engine::analyzeIndentGuides(const U8String& syntax_or_file, std::string_view text,
                                                const AnalyzerConfig& config) const {
    IndentGuideResult out;
    SharedPtr<const Syntax> syn = m_impl_->resolveSyntaxOrFile(syntax_or_file);
    if (syn == nullptr) return out;
    auto src = makeSharedPtr<StringViewLineSource>(text);
    AnalyzerConfig cfg = config;
    cfg.enable_indent_guides = true;
    cfg.enable_bracket_pairs = false;
    Analyzer analyzer(std::move(syn), src, cfg);
    analyzer.queryIndentGuides(0, src->lineCount(), out);
    return out;
  }

  BracketResult Engine::analyzeBracketPairs(const U8String& syntax_or_file, std::string_view text,
                                            ColumnUnit column_unit, const AnalyzerConfig& config) const {
    BracketResult out;
    SharedPtr<const Syntax> syn = m_impl_->resolveSyntaxOrFile(syntax_or_file);
    if (syn == nullptr) return out;
    auto src = makeSharedPtr<StringViewLineSource>(text);
    AnalyzerConfig cfg = config;
    cfg.enable_indent_guides = false;
    cfg.enable_bracket_pairs = true;
    Analyzer analyzer(std::move(syn), src, cfg);
    analyzer.queryBracketPairs(0, src->lineCount(), out, column_unit);
    return out;
  }

} // namespace NS_SWEETLINE
