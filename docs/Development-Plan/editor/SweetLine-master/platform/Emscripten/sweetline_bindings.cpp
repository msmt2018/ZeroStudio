#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <utility>
#include <emscripten/bind.h>
#include <emscripten/val.h>
#include "sweetline/sweetline.h"

using namespace NS_SWEETLINE;

namespace {

  using emscripten::optional_override;
  using emscripten::val;

  static_assert(offsetof(Token, start) == 0 && offsetof(Token, length) == 4
                && offsetof(Token, style_id) == 8 && offsetof(Token, flags) == 10,
                "Token layout must remain 12-byte packed for rawTokensView");

  // JS-friendly value wrappers replace 64-bit integer fields with double (53-bit exact JS number)
  // to avoid BigInt conversion errors, and store sequences as native JS arrays to prevent manual delete().

  struct JsBudget {
    uint32_t max_lines {0};
    uint32_t max_bytes {0};
    double max_microseconds {0.0};
  };

  struct JsAnalyzerConfig {
    int32_t tab_size {4};
    uint32_t max_line_bytes {16384};
    double regex_retry_limit {100000.0};
    uint32_t approximate_lookback {64};
    bool enable_indent_guides {true};
    bool enable_bracket_pairs {true};
  };

  struct JsHighlightQueryOptions {
    ColumnUnit column_unit {ColumnUnit::UTF16_CODE_UNITS};
    HighlightMode mode {HighlightMode::APPROXIMATE};
    JsBudget budget {};
  };

  struct JsStyle {
    int32_t foreground {0};
    int32_t background {0};
    uint16_t flags {0};
    bool is_bold {false};
    bool is_italic {false};
    bool is_strikethrough {false};
  };

  struct JsStylePalette {
    val names {val::array()};
    val styles {val::array()};
    bool has_inline_styles {false};
  };

  struct JsLineEntry {
    uint32_t token_offset {0};
    uint32_t token_count {0};
    uint32_t end_state {0};
    uint8_t flags {0};
    bool is_truncated {false};
  };

  struct JsIndentGuideLine {
    int32_t column {0};
    int32_t start_line {0};
    int32_t end_line {0};
    int32_t nesting_level {0};
    int32_t scope_rule_id {-1};
    bool continues_before {false};
    bool continues_after {false};
    val branches {val::array()};
  };

  struct JsIndentGuideResult {
    uint32_t start_line {0};
    uint32_t total_line_count {0};
    val guide_lines {val::array()};
    val line_states {val::array()};
  };

  struct JsLineBrackets {
    val tokens {val::array()};
  };

  struct JsBracketResult {
    uint32_t start_line {0};
    uint32_t total_line_count {0};
    val lines {val::array()};
  };

  struct BracketMatch {
    bool matched {false};
    Range self_range {};
    Range partner_range {};
  };

  struct JsLineAnalyzeResult {
    JsLineEntry entry {};
    val tokens {val::array()};
    uint32_t end_state {0};
    bool is_truncated {false};
  };

  struct JsSyntaxInfo {
    U8String name;
    val file_names {val::array()};
    val file_suffixes {val::array()};
    val file_name_patterns {val::array()};
    bool has_inline_styles {false};
    bool has_pda_transitions {false};
    bool has_default_state {false};
    JsStylePalette palette {};
  };

  void throwSyntaxCompileError(const SyntaxCompileError& error) {
    const U8String msg = error.message().empty() ? U8String(error.what()) : error.message();
    val err_obj = val::global("Error").new_(msg);
    err_obj.set("name", val("SyntaxCompileError"));
    err_obj.set("errorCode", val(error.code()));
    err_obj.throw_();
  }

  // Bridge a JS object `{ lineCount(), readLine(line) }` into a C++ LineSource.
  // Holding `emscripten::val` retains the JS object in Emval until the owning Analyzer is deleted.
  class JsLineSource final : public LineSource {
  public:
    explicit JsLineSource(val source_obj) : m_source_(std::move(source_obj)) {}

    uint32_t lineCount() const override {
      if (m_source_.isUndefined() || m_source_.isNull()) return 0;
      val count_val = m_source_.call<val>("lineCount");
      if (count_val.isUndefined() || count_val.isNull()) return 0;
      const double count = count_val.as<double>();
      return count > 0.0 ? static_cast<uint32_t>(count) : 0;
    }

    bool readLine(uint32_t line, std::string_view& out_view, U8String& scratch) const override {
      if (m_source_.isUndefined() || m_source_.isNull()) return false;
      val line_val = m_source_.call<val>("readLine", line);
      if (line_val.isUndefined() || line_val.isNull() || line_val.isFalse()) {
        out_view = {};
        return false;
      }
      // Embind transcodes JS UTF-16 string to UTF-8 into the caller-owned reusable scratch buffer.
      scratch = line_val.as<U8String>();
      out_view = scratch;
      return true;
    }

  private:
    val m_source_;
  };

  SharedPtr<const LineSource> makeJsLineSource(const val& obj) {
    if (obj.isUndefined() || obj.isNull()
        || obj["lineCount"].typeOf().as<U8String>() != "function"
        || obj["readLine"].typeOf().as<U8String>() != "function") {
      val err = val::global("TypeError").new_(
        val("lineSource must implement lineCount() and readLine(line)"));
      err.throw_();
      return nullptr;
    }
    return makeSharedPtr<JsLineSource>(obj);
  }

  bool isPresent(const val& v) {
    return !v.isUndefined() && !v.isNull();
  }

  uint32_t readUint32Field(const val& obj, const char* key, uint32_t fallback) {
    val f = obj[key];
    if (!isPresent(f)) return fallback;
    const double d = f.as<double>();
    return d >= 0.0 ? static_cast<uint32_t>(d) : 0;
  }

  int32_t readInt32Field(const val& obj, const char* key, int32_t fallback) {
    val f = obj[key];
    return isPresent(f) ? f.as<int32_t>() : fallback;
  }

  uint64_t readUint64Field(const val& obj, const char* key, uint64_t fallback) {
    val f = obj[key];
    if (!isPresent(f)) return fallback;
    const double d = f.as<double>();
    return d >= 0.0 ? static_cast<uint64_t>(d) : 0;
  }

  bool readBoolField(const val& obj, const char* key, bool fallback) {
    val f = obj[key];
    return isPresent(f) ? f.as<bool>() : fallback;
  }

  bool parseBoolArg(const val& v, bool fallback) {
    return isPresent(v) ? v.as<bool>() : fallback;
  }

  // Accepts either an Embind enum value (object with numeric `.value`) or a raw integer.
  int extractEnumInt(const val& v, int fallback) {
    if (!isPresent(v)) return fallback;
    if (v.isNumber()) return v.as<int>();
    val inner = v["value"];
    return inner.isNumber() ? inner.as<int>() : fallback;
  }

  ColumnUnit parseColumnUnit(const val& v, ColumnUnit fallback = ColumnUnit::UTF16_CODE_UNITS) {
    switch (extractEnumInt(v, static_cast<int>(fallback))) {
    case 0: return ColumnUnit::UTF8_BYTES;
    case 1: return ColumnUnit::UTF8_CODEPOINTS;
    case 2: return ColumnUnit::UTF16_CODE_UNITS;
    default: return fallback;
    }
  }

  HighlightMode parseHighlightMode(const val& v, HighlightMode fallback = HighlightMode::EXACT) {
    switch (extractEnumInt(v, static_cast<int>(fallback))) {
    case 0: return HighlightMode::EXACT;
    case 1: return HighlightMode::APPROXIMATE;
    default: return fallback;
    }
  }

  Position parsePosition(const val& v) {
    if (!isPresent(v)) return {};
    return {readUint32Field(v, "line", 0), readUint32Field(v, "column", 0)};
  }

  Range parseRange(const val& v) {
    if (!isPresent(v)) return {};
    return {parsePosition(v["start"]), parsePosition(v["end"])};
  }

  LineRange parseLineRange(const val& v) {
    if (!isPresent(v)) return {};
    return {readUint32Field(v, "startLine", 0), readUint32Field(v, "lineCount", 0)};
  }

  LineEdit parseLineEdit(const val& v) {
    if (!isPresent(v)) return {};
    return {
      readUint32Field(v, "startLine", 0),
      readUint32Field(v, "oldEndLine", 0),
      readUint32Field(v, "newEndLine", 0)
    };
  }

  List<LineEdit> parseLineEdits(const val& arr) {
    List<LineEdit> edits;
    if (!isPresent(arr)) return edits;
    const uint32_t len = arr["length"].as<uint32_t>();
    edits.reserve(len);
    for (uint32_t i = 0; i < len; ++i) {
      edits.push_back(parseLineEdit(arr[i]));
    }
    return edits;
  }

  Budget parseBudget(const val& v, const Budget& fallback = {}) {
    if (!isPresent(v)) return fallback;
    Budget b;
    b.max_lines = readUint32Field(v, "maxLines", 0);
    b.max_bytes = readUint32Field(v, "maxBytes", 0);
    b.max_microseconds = readUint64Field(v, "maxMicroseconds", 0);
    return b;
  }

  AnalyzerConfig parseAnalyzerConfig(const val& v) {
    AnalyzerConfig cfg;
    if (!isPresent(v)) return cfg;
    cfg.tab_size = readInt32Field(v, "tabSize", cfg.tab_size);
    cfg.max_line_bytes = readUint32Field(v, "maxLineBytes", cfg.max_line_bytes);
    cfg.regex_retry_limit = readUint64Field(v, "regexRetryLimit", cfg.regex_retry_limit);
    cfg.approximate_lookback = readUint32Field(v, "approximateLookback", cfg.approximate_lookback);
    cfg.enable_indent_guides = readBoolField(v, "enableIndentGuides", cfg.enable_indent_guides);
    cfg.enable_bracket_pairs = readBoolField(v, "enableBracketPairs", cfg.enable_bracket_pairs);
    return cfg;
  }

  HighlightQueryOptions parseHighlightQueryOptions(const val& v) {
    HighlightQueryOptions opts;
    opts.column_unit = ColumnUnit::UTF16_CODE_UNITS;
    opts.mode = HighlightMode::APPROXIMATE;
    if (!isPresent(v)) return opts;
    opts.column_unit = parseColumnUnit(v["columnUnit"], ColumnUnit::UTF16_CODE_UNITS);
    opts.mode = parseHighlightMode(v["mode"], HighlightMode::APPROXIMATE);
    opts.budget = parseBudget(v["budget"]);
    return opts;
  }

  JsAnalyzerConfig toJsAnalyzerConfig(const AnalyzerConfig& cfg) {
    return {
      cfg.tab_size, cfg.max_line_bytes, static_cast<double>(cfg.regex_retry_limit),
      cfg.approximate_lookback, cfg.enable_indent_guides, cfg.enable_bracket_pairs
    };
  }

  JsStyle toJsStyle(const Style& s) {
    return {s.foreground, s.background, s.flags, s.isBold(), s.isItalic(), s.isStrikethrough()};
  }

  JsStylePalette toJsStylePalette(const StylePalette& palette) {
    JsStylePalette out;
    out.has_inline_styles = palette.has_inline_styles;
    out.names = val::array();
    for (size_t i = 0; i < palette.names.size(); ++i) {
      out.names.set(static_cast<uint32_t>(i), palette.names[i]);
    }
    out.styles = val::array();
    for (size_t i = 0; i < palette.styles.size(); ++i) {
      out.styles.set(static_cast<uint32_t>(i), toJsStyle(palette.styles[i]));
    }
    return out;
  }

  JsLineEntry toJsLineEntry(const LineEntry& entry) {
    return {entry.token_offset, entry.token_count, entry.end_state, entry.flags, entry.isTruncated()};
  }

  val tokensToJsArray(const Token* ptr, size_t count) {
    val arr = val::array();
    for (size_t i = 0; i < count; ++i) {
      arr.set(static_cast<uint32_t>(i), ptr[i]);
    }
    return arr;
  }

  // Copy packed token fields `[start, length, styleId, flags, ...]` into an independent JS Int32Array
  // via a single typed-array memcpy so callers stay safe across WASM memory growth and delete().
  val packTokensInt32(const Token* ptr, size_t count) {
    if (ptr == nullptr || count == 0) {
      return val::global("Int32Array").new_(0);
    }
    List<int32_t> flat(count * 4);
    for (size_t i = 0; i < count; ++i) {
      const size_t base = i * 4;
      flat[base + 0] = static_cast<int32_t>(ptr[i].start);
      flat[base + 1] = static_cast<int32_t>(ptr[i].length);
      flat[base + 2] = static_cast<int32_t>(ptr[i].style_id);
      flat[base + 3] = static_cast<int32_t>(ptr[i].flags);
    }
    return val::global("Int32Array").new_(val(emscripten::typed_memory_view(flat.size(), flat.data())));
  }

  val packLineEntriesInt32(const List<LineEntry>& lines) {
    if (lines.empty()) {
      return val::global("Int32Array").new_(0);
    }
    List<int32_t> flat(lines.size() * 4);
    for (size_t i = 0; i < lines.size(); ++i) {
      const size_t base = i * 4;
      flat[base + 0] = static_cast<int32_t>(lines[i].token_offset);
      flat[base + 1] = static_cast<int32_t>(lines[i].token_count);
      flat[base + 2] = static_cast<int32_t>(lines[i].end_state);
      flat[base + 3] = static_cast<int32_t>(lines[i].flags);
    }
    return val::global("Int32Array").new_(val(emscripten::typed_memory_view(flat.size(), flat.data())));
  }

  val getHighlightLines(const HighlightResult& self) {
    val arr = val::array();
    for (size_t i = 0; i < self.lines.size(); ++i) {
      arr.set(static_cast<uint32_t>(i), toJsLineEntry(self.lines[i]));
    }
    return arr;
  }

  val getHighlightTokens(const HighlightResult& self) {
    return tokensToJsArray(self.tokens.data(), self.tokens.size());
  }

  JsIndentGuideResult toJsIndentGuideResult(const IndentGuideResult& res) {
    JsIndentGuideResult out;
    out.start_line = res.start_line;
    out.total_line_count = res.total_line_count;
    out.guide_lines = val::array();
    for (size_t i = 0; i < res.guide_lines.size(); ++i) {
      const IndentGuideLine& g = res.guide_lines[i];
      JsIndentGuideLine jg{
        g.column, g.start_line, g.end_line, g.nesting_level, g.scope_rule_id,
        g.continues_before, g.continues_after, val::array()
      };
      for (size_t b = 0; b < g.branches.size(); ++b) {
        jg.branches.set(static_cast<uint32_t>(b), g.branches[b]);
      }
      out.guide_lines.set(static_cast<uint32_t>(i), jg);
    }
    out.line_states = val::array();
    for (size_t i = 0; i < res.line_states.size(); ++i) {
      out.line_states.set(static_cast<uint32_t>(i), res.line_states[i]);
    }
    return out;
  }

  JsBracketResult toJsBracketResult(const BracketResult& res) {
    JsBracketResult out;
    out.start_line = res.start_line;
    out.total_line_count = res.total_line_count;
    out.lines = val::array();
    for (size_t i = 0; i < res.lines.size(); ++i) {
      JsLineBrackets lb{val::array()};
      const auto& toks = res.lines[i].tokens;
      for (size_t t = 0; t < toks.size(); ++t) {
        lb.tokens.set(static_cast<uint32_t>(t), toks[t]);
      }
      out.lines.set(static_cast<uint32_t>(i), lb);
    }
    return out;
  }

  JsSyntaxInfo toJsSyntaxInfo(const SharedPtr<const Syntax>& syn) {
    JsSyntaxInfo info;
    if (!syn) return info;
    info.name = syn->name();
    info.has_inline_styles = syn->hasInlineStyles();
    info.has_pda_transitions = syn->hasPdaTransitions();
    info.has_default_state = syn->hasDefaultState();
    info.palette = toJsStylePalette(syn->palette());

    info.file_names = val::array();
    uint32_t idx = 0;
    for (const U8String& name : syn->fileNames()) {
      info.file_names.set(idx++, name);
    }
    info.file_suffixes = val::array();
    idx = 0;
    for (const U8String& suffix : syn->fileSuffixes()) {
      info.file_suffixes.set(idx++, suffix);
    }
    info.file_name_patterns = val::array();
    for (size_t i = 0; i < syn->fileNamePatterns().size(); ++i) {
      info.file_name_patterns.set(static_cast<uint32_t>(i), syn->fileNamePatterns()[i]);
    }
    return info;
  }

  SharedPtr<const Syntax> resolveSyntax(const Engine& engine, const U8String& syntax_or_file,
                                        bool prefer_file_name = false) {
    if (prefer_file_name) {
      if (auto syn = engine.findSyntaxByFileName(syntax_or_file)) return syn;
      return engine.findSyntaxByName(syntax_or_file);
    }
    if (auto syn = engine.findSyntaxByName(syntax_or_file)) return syn;
    return engine.findSyntaxByFileName(syntax_or_file);
  }

  JsAnalyzerConfig defaultAnalyzerConfig() { return toJsAnalyzerConfig(AnalyzerConfig{}); }
  JsBudget defaultBudget() { return {}; }

  SharedPtr<Document> createDocument0() { return makeSharedPtr<Document>(); }
  SharedPtr<Document> createDocument1(const U8String& uri) { return makeSharedPtr<Document>(uri); }
  SharedPtr<Document> createDocument2(const U8String& uri, const U8String& text) {
    return makeSharedPtr<Document>(uri, text);
  }

  SharedPtr<Engine> createEngine() { return makeSharedPtr<Engine>(); }

  JsLineAnalyzeResult runAnalyzeLine(const Engine& self, const U8String& syntax_or_file, const U8String& line_text,
                                     uint32_t start_state, ColumnUnit column_unit, const AnalyzerConfig& config) {
    List<Token> tokens;
    LineEntry entry = self.analyzeLine(syntax_or_file, line_text, start_state, tokens, column_unit, config);
    return {toJsLineEntry(entry), tokensToJsArray(tokens.data(), tokens.size()), entry.end_state, entry.isTruncated()};
  }

  BracketMatch runFindMatchingBracket(Analyzer& self, uint32_t line, uint32_t col,
                                      ColumnUnit column_unit, const Budget& budget = {}) {
    BracketMatch match;
    match.matched = self.findMatchingBracket(line, col, match.self_range, match.partner_range, column_unit, budget);
    return match;
  }

  BracketMatch runDocFindMatchingBracket(DocumentAnalyzer& self, uint32_t line, uint32_t col, ColumnUnit column_unit) {
    BracketMatch match;
    match.matched = self.findMatchingBracket(line, col, match.self_range, match.partner_range, column_unit);
    return match;
  }

  JsSyntaxInfo runCompileJson(Engine& self, const U8String& json, bool inline_style) {
    try {
      return toJsSyntaxInfo(self.compileJson(json, inline_style));
    } catch (const SyntaxCompileError& err) {
      throwSyntaxCompileError(err);
      return {};
    }
  }

  JsSyntaxInfo runCompileFile(Engine& self, const U8String& path, bool inline_style) {
    try {
      return toJsSyntaxInfo(self.compileFile(path, inline_style));
    } catch (const SyntaxCompileError& err) {
      throwSyntaxCompileError(err);
      return {};
    }
  }

  SharedPtr<Analyzer> runCreateAnalyzer(const Engine& self, const U8String& target, const val& line_source_obj,
                                        const AnalyzerConfig& config, bool by_name_only, bool by_file_only) {
    SharedPtr<const LineSource> source = makeJsLineSource(line_source_obj);
    if (!source) return {};
    if (by_name_only) return SharedPtr<Analyzer>(self.createAnalyzerByName(target, std::move(source), config));
    if (by_file_only) return SharedPtr<Analyzer>(self.createAnalyzerByFileName(target, std::move(source), config));
    SharedPtr<const Syntax> syn = resolveSyntax(self, target, true);
    return SharedPtr<Analyzer>(self.createAnalyzer(std::move(syn), std::move(source), config));
  }

  SharedPtr<DocumentAnalyzer> runCreateDocumentAnalyzer(const Engine& self, const SharedPtr<Document>& doc,
                                                        const val& syntax_or_file, const AnalyzerConfig& config) {
    if (!doc) return {};
    if (!isPresent(syntax_or_file)) {
      return SharedPtr<DocumentAnalyzer>(self.createDocumentAnalyzer(doc, config));
    }
    const U8String target = syntax_or_file.as<U8String>();
    if (target.empty()) {
      return SharedPtr<DocumentAnalyzer>(self.createDocumentAnalyzer(doc, config));
    }
    SharedPtr<const Syntax> syn = resolveSyntax(self, target, false);
    if (!syn) return {};
    return makeSharedPtr<DocumentAnalyzer>(std::move(syn), doc, config);
  }

} // namespace

EMSCRIPTEN_BINDINGS(sweetline) {
  emscripten::constant("STYLE_BOLD", kStyleBold);
  emscripten::constant("STYLE_ITALIC", kStyleItalic);
  emscripten::constant("STYLE_STRIKETHROUGH", kStyleStrikeThrough);
  emscripten::constant("LINE_FLAG_TRUNCATED", kLineFlagTruncated);

  emscripten::constant("ERR_JSON_PROPERTY_MISSED", SyntaxCompileError::ERR_JSON_PROPERTY_MISSED);
  emscripten::constant("ERR_JSON_PROPERTY_INVALID", SyntaxCompileError::ERR_JSON_PROPERTY_INVALID);
  emscripten::constant("ERR_PATTERN_INVALID", SyntaxCompileError::ERR_PATTERN_INVALID);
  emscripten::constant("ERR_STATE_INVALID", SyntaxCompileError::ERR_STATE_INVALID);
  emscripten::constant("ERR_JSON_INVALID", SyntaxCompileError::ERR_JSON_INVALID);
  emscripten::constant("ERR_FILE_NOT_EXISTS", SyntaxCompileError::ERR_FILE_NOT_EXISTS);
  emscripten::constant("ERR_FILE_INVALID", SyntaxCompileError::ERR_FILE_INVALID);
  emscripten::constant("ERR_IMPORT_SYNTAX_NOT_FOUND", SyntaxCompileError::ERR_IMPORT_SYNTAX_NOT_FOUND);
  emscripten::constant("ERR_STATE_REFERENCE_NOT_FOUND", SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND);
  emscripten::constant("ERR_INLINE_STYLE_REFERENCE_NOT_FOUND",
                       SyntaxCompileError::ERR_INLINE_STYLE_REFERENCE_NOT_FOUND);

  emscripten::enum_<ColumnUnit>("ColumnUnit")
    .value("UTF8_BYTES", ColumnUnit::UTF8_BYTES)
    .value("UTF8_CODEPOINTS", ColumnUnit::UTF8_CODEPOINTS)
    .value("UTF16_CODE_UNITS", ColumnUnit::UTF16_CODE_UNITS);

  emscripten::enum_<LineEnding>("LineEnding")
    .value("NONE", LineEnding::NONE)
    .value("LF", LineEnding::LF)
    .value("CRLF", LineEnding::CRLF)
    .value("CR", LineEnding::CR);

  emscripten::enum_<AdvanceStatus>("AdvanceStatus")
    .value("COMPLETE", AdvanceStatus::COMPLETE)
    .value("BUDGET_EXCEEDED", AdvanceStatus::BUDGET_EXCEEDED)
    .value("CANCELLED", AdvanceStatus::CANCELLED);

  emscripten::enum_<HighlightMode>("HighlightMode")
    .value("EXACT", HighlightMode::EXACT)
    .value("APPROXIMATE", HighlightMode::APPROXIMATE);

  emscripten::enum_<ScopeState>("ScopeState")
    .value("START", ScopeState::START)
    .value("END", ScopeState::END)
    .value("CONTENT", ScopeState::CONTENT);

  emscripten::enum_<BracketKind>("BracketKind")
    .value("OPEN", BracketKind::OPEN)
    .value("CLOSE", BracketKind::CLOSE);

  emscripten::enum_<BracketMatchState>("BracketMatchState")
    .value("MATCHED", BracketMatchState::MATCHED)
    .value("UNMATCHED", BracketMatchState::UNMATCHED)
    .value("UNKNOWN", BracketMatchState::UNKNOWN);

  emscripten::value_object<Position>("Position")
    .field("line", &Position::line)
    .field("column", &Position::column);

  emscripten::value_object<Range>("Range")
    .field("start", &Range::start)
    .field("end", &Range::end);

  emscripten::value_object<LineRange>("LineRange")
    .field("startLine", &LineRange::start_line)
    .field("lineCount", &LineRange::line_count);

  emscripten::value_object<LineEdit>("LineEdit")
    .field("startLine", &LineEdit::start_line)
    .field("oldEndLine", &LineEdit::old_end_line)
    .field("newEndLine", &LineEdit::new_end_line);

  emscripten::value_object<JsBudget>("Budget")
    .field("maxLines", &JsBudget::max_lines)
    .field("maxBytes", &JsBudget::max_bytes)
    .field("maxMicroseconds", &JsBudget::max_microseconds);

  emscripten::value_object<JsAnalyzerConfig>("AnalyzerConfig")
    .field("tabSize", &JsAnalyzerConfig::tab_size)
    .field("maxLineBytes", &JsAnalyzerConfig::max_line_bytes)
    .field("regexRetryLimit", &JsAnalyzerConfig::regex_retry_limit)
    .field("approximateLookback", &JsAnalyzerConfig::approximate_lookback)
    .field("enableIndentGuides", &JsAnalyzerConfig::enable_indent_guides)
    .field("enableBracketPairs", &JsAnalyzerConfig::enable_bracket_pairs);

  emscripten::value_object<JsHighlightQueryOptions>("HighlightQueryOptions")
    .field("columnUnit", &JsHighlightQueryOptions::column_unit)
    .field("mode", &JsHighlightQueryOptions::mode)
    .field("budget", &JsHighlightQueryOptions::budget);

  emscripten::value_object<JsStyle>("Style")
    .field("foreground", &JsStyle::foreground)
    .field("background", &JsStyle::background)
    .field("flags", &JsStyle::flags)
    .field("isBold", &JsStyle::is_bold)
    .field("isItalic", &JsStyle::is_italic)
    .field("isStrikethrough", &JsStyle::is_strikethrough);

  emscripten::value_object<JsStylePalette>("StylePalette")
    .field("names", &JsStylePalette::names)
    .field("styles", &JsStylePalette::styles)
    .field("hasInlineStyles", &JsStylePalette::has_inline_styles);

  emscripten::value_object<Token>("Token")
    .field("start", &Token::start)
    .field("length", &Token::length)
    .field("styleId", &Token::style_id)
    .field("flags", &Token::flags);

  emscripten::value_object<JsLineEntry>("LineEntry")
    .field("tokenOffset", &JsLineEntry::token_offset)
    .field("tokenCount", &JsLineEntry::token_count)
    .field("endState", &JsLineEntry::end_state)
    .field("flags", &JsLineEntry::flags)
    .field("isTruncated", &JsLineEntry::is_truncated);

  emscripten::value_object<EditResult>("EditResult")
    .field("converged", &EditResult::converged)
    .field("dirtyStartLine", &EditResult::dirty_start_line)
    .field("dirtyLineCount", &EditResult::dirty_line_count)
    .field("exactFrontierLine", &EditResult::exact_frontier_line);

  emscripten::value_object<AdvanceResult>("AdvanceResult")
    .field("status", &AdvanceResult::status)
    .field("exactFrontierLine", &AdvanceResult::exact_frontier_line)
    .field("processedLines", &AdvanceResult::processed_lines)
    .field("hasStateChange", &AdvanceResult::has_state_change)
    .field("changedStartLine", &AdvanceResult::changed_start_line)
    .field("changedLineCount", &AdvanceResult::changed_line_count);

  emscripten::value_object<LineScopeState>("LineScopeState")
    .field("nestingLevel", &LineScopeState::nesting_level)
    .field("scopeState", &LineScopeState::scope_state)
    .field("scopeColumn", &LineScopeState::scope_column)
    .field("indentLevel", &LineScopeState::indent_level);

  emscripten::value_object<IndentGuideLine::BranchPoint>("BranchPoint")
    .field("line", &IndentGuideLine::BranchPoint::line)
    .field("column", &IndentGuideLine::BranchPoint::column);

  emscripten::value_object<JsIndentGuideLine>("IndentGuideLine")
    .field("column", &JsIndentGuideLine::column)
    .field("startLine", &JsIndentGuideLine::start_line)
    .field("endLine", &JsIndentGuideLine::end_line)
    .field("nestingLevel", &JsIndentGuideLine::nesting_level)
    .field("scopeRuleId", &JsIndentGuideLine::scope_rule_id)
    .field("continuesBefore", &JsIndentGuideLine::continues_before)
    .field("continuesAfter", &JsIndentGuideLine::continues_after)
    .field("branches", &JsIndentGuideLine::branches);

  emscripten::value_object<JsIndentGuideResult>("IndentGuideResult")
    .field("startLine", &JsIndentGuideResult::start_line)
    .field("totalLineCount", &JsIndentGuideResult::total_line_count)
    .field("guideLines", &JsIndentGuideResult::guide_lines)
    .field("lineStates", &JsIndentGuideResult::line_states);

  emscripten::value_object<BracketToken>("BracketToken")
    .field("range", &BracketToken::range)
    .field("partnerRange", &BracketToken::partner_range)
    .field("depth", &BracketToken::depth)
    .field("kind", &BracketToken::kind)
    .field("state", &BracketToken::state);

  emscripten::value_object<JsLineBrackets>("LineBrackets")
    .field("tokens", &JsLineBrackets::tokens);

  emscripten::value_object<JsBracketResult>("BracketResult")
    .field("startLine", &JsBracketResult::start_line)
    .field("totalLineCount", &JsBracketResult::total_line_count)
    .field("lines", &JsBracketResult::lines);

  emscripten::value_object<BracketMatch>("BracketMatch")
    .field("matched", &BracketMatch::matched)
    .field("selfRange", &BracketMatch::self_range)
    .field("partnerRange", &BracketMatch::partner_range);

  emscripten::value_object<JsLineAnalyzeResult>("LineAnalyzeResult")
    .field("entry", &JsLineAnalyzeResult::entry)
    .field("tokens", &JsLineAnalyzeResult::tokens)
    .field("endState", &JsLineAnalyzeResult::end_state)
    .field("isTruncated", &JsLineAnalyzeResult::is_truncated);

  emscripten::value_object<JsSyntaxInfo>("SyntaxInfo")
    .field("name", &JsSyntaxInfo::name)
    .field("fileNames", &JsSyntaxInfo::file_names)
    .field("fileSuffixes", &JsSyntaxInfo::file_suffixes)
    .field("fileNamePatterns", &JsSyntaxInfo::file_name_patterns)
    .field("hasInlineStyles", &JsSyntaxInfo::has_inline_styles)
    .field("hasPdaTransitions", &JsSyntaxInfo::has_pda_transitions)
    .field("hasDefaultState", &JsSyntaxInfo::has_default_state)
    .field("palette", &JsSyntaxInfo::palette);

  emscripten::function("defaultAnalyzerConfig", &defaultAnalyzerConfig);
  emscripten::function("defaultBudget", &defaultBudget);

  emscripten::class_<HighlightResult>("HighlightResult")
    .constructor<>()
    .property("startLine", &HighlightResult::start_line)
    .property("totalLineCount", &HighlightResult::total_line_count)
    .property("exactFrontierLine", &HighlightResult::exact_frontier_line)
    .property("columnUnit", &HighlightResult::column_unit)
    .property("status", &HighlightResult::status)
    .property("isApproximate", &HighlightResult::is_approximate)
    .property("lines", &getHighlightLines)
    .property("tokens", &getHighlightTokens)
    .function("spanCount", &HighlightResult::spanCount)
    .function("lineCount", optional_override([](const HighlightResult& self) { return self.lines.size(); }))
    .function("lineAt", optional_override([](const HighlightResult& self, size_t relative_line) {
      return relative_line < self.lines.size() ? toJsLineEntry(self.lines[relative_line]) : JsLineEntry{};
    }))
    .function("tokenAt", optional_override([](const HighlightResult& self, size_t index) {
      return index < self.tokens.size() ? self.tokens[index] : Token{};
    }))
    .function("tokensOfLine", optional_override([](const HighlightResult& self, size_t relative_line) {
      if (relative_line >= self.lines.size()) return val::array();
      HighlightResult::TokenView view = self.tokensOfLine(relative_line);
      return tokensToJsArray(view.ptr, view.count);
    }))
    .function("tokensInt32", optional_override([](const HighlightResult& self) {
      return packTokensInt32(self.tokens.data(), self.tokens.size());
    }))
    .function("lineTokensInt32", optional_override([](const HighlightResult& self, size_t relative_line) {
      if (relative_line >= self.lines.size()) return val::global("Int32Array").new_(0);
      HighlightResult::TokenView view = self.tokensOfLine(relative_line);
      return packTokensInt32(view.ptr, view.count);
    }))
    .function("lineEntriesInt32", optional_override([](const HighlightResult& self) {
      return packLineEntriesInt32(self.lines);
    }))
    // Zero-copy Uint32Array view over WASM heap (`[start, length, styleId | (flags << 16)]` per token).
    // Valid until this HighlightResult is mutated/deleted or WASM memory grows.
    .function("rawTokensView", optional_override([](const HighlightResult& self) {
      if (self.tokens.empty()) return val::global("Uint32Array").new_(0);
      const auto* words = reinterpret_cast<const uint32_t*>(self.tokens.data());
      return val(emscripten::typed_memory_view(self.tokens.size() * 3, words));
    }))
    .function("clear", &HighlightResult::clear);

  emscripten::class_<Document>("Document")
    .smart_ptr<SharedPtr<Document>>("SharedPtr<Document>")
    .constructor(&createDocument0)
    .constructor(&createDocument1)
    .constructor(&createDocument2)
    .function("uri", optional_override([](const Document& self) { return self.uri(); }))
    .function("lineCount", &Document::lineCount)
    .function("setText", optional_override([](Document& self, const U8String& text) { self.setText(text); }))
    .function("getText", &Document::getText)
    .function("lineText", optional_override([](const Document& self, uint32_t line) {
      return U8String(self.lineText(line));
    }))
    .function("lineEnding", &Document::lineEnding)
    .function("lineTextWithEnding", &Document::lineTextWithEnding)
    .function("patch", optional_override([](Document& self, const val& range, const U8String& new_text) {
      return self.patch(parseRange(range), new_text, ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("patch", optional_override([](Document& self, const val& range, const U8String& new_text,
                                            const val& column_unit) {
      return self.patch(parseRange(range), new_text, parseColumnUnit(column_unit));
    }))
    .function("insert", optional_override([](Document& self, const val& pos, const U8String& text) {
      return self.insert(parsePosition(pos), text, ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("insert", optional_override([](Document& self, const val& pos, const U8String& text,
                                             const val& column_unit) {
      return self.insert(parsePosition(pos), text, parseColumnUnit(column_unit));
    }))
    .function("remove", optional_override([](Document& self, const val& range) {
      return self.remove(parseRange(range), ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("remove", optional_override([](Document& self, const val& range, const val& column_unit) {
      return self.remove(parseRange(range), parseColumnUnit(column_unit));
    }))
    .function("append", optional_override([](Document& self, const U8String& text) { return self.append(text); }));

  emscripten::class_<Analyzer>("Analyzer")
    .smart_ptr<SharedPtr<Analyzer>>("SharedPtr<Analyzer>")
    .function("applyEdit", optional_override([](Analyzer& self, const val& edit) {
      return self.applyEdit(parseLineEdit(edit));
    }))
    .function("applyEdit", optional_override([](Analyzer& self, const val& edit, const val& local_budget) {
      return self.applyEdit(parseLineEdit(edit), parseBudget(local_budget, {16, 0, 150, nullptr}));
    }))
    .function("applyEdits", optional_override([](Analyzer& self, const val& edits_val) {
      List<LineEdit> edits = parseLineEdits(edits_val);
      return self.applyEdits(edits.data(), edits.size());
    }))
    .function("applyEdits", optional_override([](Analyzer& self, const val& edits_val, const val& local_budget) {
      List<LineEdit> edits = parseLineEdits(edits_val);
      return self.applyEdits(edits.data(), edits.size(), parseBudget(local_budget, {16, 0, 150, nullptr}));
    }))
    .function("advanceHighlight", optional_override([](Analyzer& self, uint32_t target_line) {
      return self.advanceHighlight(target_line);
    }))
    .function("advanceHighlight", optional_override([](Analyzer& self, uint32_t target_line, const val& budget) {
      return self.advanceHighlight(target_line, parseBudget(budget));
    }))
    .function("advanceStructure", optional_override([](Analyzer& self, uint32_t target_line) {
      return self.advanceStructure(target_line);
    }))
    .function("advanceStructure", optional_override([](Analyzer& self, uint32_t target_line, const val& budget) {
      return self.advanceStructure(target_line, parseBudget(budget));
    }))
    .function("queryHighlight", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count) {
      HighlightResult out;
      HighlightQueryOptions opts{ColumnUnit::UTF16_CODE_UNITS, HighlightMode::APPROXIMATE, {}};
      self.queryHighlight(start_line, line_count, out, opts);
      return out;
    }))
    .function("queryHighlight", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count,
                                                     const val& options) {
      HighlightResult out;
      self.queryHighlight(start_line, line_count, out, parseHighlightQueryOptions(options));
      return out;
    }))
    .function("queryHighlightInto", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count,
                                                         HighlightResult& out) {
      HighlightQueryOptions opts{ColumnUnit::UTF16_CODE_UNITS, HighlightMode::APPROXIMATE, {}};
      self.queryHighlight(start_line, line_count, out, opts);
    }))
    .function("queryHighlightInto", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count,
                                                         HighlightResult& out, const val& options) {
      self.queryHighlight(start_line, line_count, out, parseHighlightQueryOptions(options));
    }))
    .function("queryIndentGuides", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count) {
      IndentGuideResult out;
      self.queryIndentGuides(start_line, line_count, out);
      return toJsIndentGuideResult(out);
    }))
    .function("queryIndentGuides", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count,
                                                        const val& budget) {
      IndentGuideResult out;
      self.queryIndentGuides(start_line, line_count, out, parseBudget(budget));
      return toJsIndentGuideResult(out);
    }))
    .function("queryBracketPairs", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count) {
      BracketResult out;
      self.queryBracketPairs(start_line, line_count, out, ColumnUnit::UTF16_CODE_UNITS);
      return toJsBracketResult(out);
    }))
    .function("queryBracketPairs", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count,
                                                        const val& column_unit) {
      BracketResult out;
      self.queryBracketPairs(start_line, line_count, out, parseColumnUnit(column_unit));
      return toJsBracketResult(out);
    }))
    .function("queryBracketPairs", optional_override([](Analyzer& self, uint32_t start_line, uint32_t line_count,
                                                        const val& column_unit, const val& budget) {
      BracketResult out;
      self.queryBracketPairs(start_line, line_count, out, parseColumnUnit(column_unit), parseBudget(budget));
      return toJsBracketResult(out);
    }))
    .function("findMatchingBracket", optional_override([](Analyzer& self, uint32_t line, uint32_t col) {
      return runFindMatchingBracket(self, line, col, ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("findMatchingBracket", optional_override([](Analyzer& self, uint32_t line, uint32_t col,
                                                          const val& column_unit) {
      return runFindMatchingBracket(self, line, col, parseColumnUnit(column_unit));
    }))
    .function("findMatchingBracket", optional_override([](Analyzer& self, uint32_t line, uint32_t col,
                                                          const val& column_unit, const val& budget) {
      return runFindMatchingBracket(self, line, col, parseColumnUnit(column_unit), parseBudget(budget));
    }))
    .function("highlightFrontier", &Analyzer::highlightFrontier)
    .function("structureFrontier", &Analyzer::structureFrontier)
    .function("config", optional_override([](const Analyzer& self) { return toJsAnalyzerConfig(self.config()); }))
    .function("palette", optional_override([](const Analyzer& self) {
      SharedPtr<const Syntax> syn = self.syntax();
      return syn ? val(toJsStylePalette(syn->palette())) : val::null();
    }));

  emscripten::class_<DocumentAnalyzer>("DocumentAnalyzer")
    .smart_ptr<SharedPtr<DocumentAnalyzer>>("SharedPtr<DocumentAnalyzer>")
    .function("analyze", optional_override([](DocumentAnalyzer& self) {
      return self.analyze(ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("analyze", optional_override([](DocumentAnalyzer& self, const val& column_unit) {
      return self.analyze(parseColumnUnit(column_unit));
    }))
    .function("analyzeRange", optional_override([](DocumentAnalyzer& self, const val& line_range) {
      return self.analyzeRange(parseLineRange(line_range), ColumnUnit::UTF16_CODE_UNITS, HighlightMode::EXACT);
    }))
    .function("analyzeRange", optional_override([](DocumentAnalyzer& self, const val& line_range,
                                                   const val& column_unit) {
      return self.analyzeRange(parseLineRange(line_range), parseColumnUnit(column_unit), HighlightMode::EXACT);
    }))
    .function("analyzeRange", optional_override([](DocumentAnalyzer& self, const val& line_range,
                                                   const val& column_unit, const val& mode) {
      return self.analyzeRange(parseLineRange(line_range), parseColumnUnit(column_unit),
                               parseHighlightMode(mode, HighlightMode::EXACT));
    }))
    .function("patchAndAnalyze", optional_override([](DocumentAnalyzer& self, const val& range,
                                                      const U8String& new_text) {
      return self.patchAndAnalyze(parseRange(range), new_text, ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("patchAndAnalyze", optional_override([](DocumentAnalyzer& self, const val& range,
                                                      const U8String& new_text, const val& column_unit) {
      return self.patchAndAnalyze(parseRange(range), new_text, parseColumnUnit(column_unit));
    }))
    .function("patchAndAnalyzeRange", optional_override([](DocumentAnalyzer& self, const val& range,
                                                           const U8String& new_text, const val& visible_range) {
      return self.patchAndAnalyzeRange(parseRange(range), new_text, parseLineRange(visible_range),
                                       ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("patchAndAnalyzeRange", optional_override([](DocumentAnalyzer& self, const val& range,
                                                           const U8String& new_text, const val& visible_range,
                                                           const val& column_unit) {
      return self.patchAndAnalyzeRange(parseRange(range), new_text, parseLineRange(visible_range),
                                       parseColumnUnit(column_unit));
    }))
    .function("analyzeIndentGuides", optional_override([](DocumentAnalyzer& self) {
      return toJsIndentGuideResult(self.analyzeIndentGuides());
    }))
    .function("analyzeIndentGuides", optional_override([](DocumentAnalyzer& self, const val& line_range) {
      return toJsIndentGuideResult(self.analyzeIndentGuides(parseLineRange(line_range)));
    }))
    .function("analyzeIndentGuidesRange", optional_override([](DocumentAnalyzer& self, const val& line_range) {
      return toJsIndentGuideResult(self.analyzeIndentGuides(parseLineRange(line_range)));
    }))
    .function("analyzeBracketPairs", optional_override([](DocumentAnalyzer& self) {
      return toJsBracketResult(self.analyzeBracketPairs(ColumnUnit::UTF16_CODE_UNITS));
    }))
    .function("analyzeBracketPairs", optional_override([](DocumentAnalyzer& self, const val& column_unit) {
      return toJsBracketResult(self.analyzeBracketPairs(parseColumnUnit(column_unit)));
    }))
    .function("analyzeBracketPairsRange", optional_override([](DocumentAnalyzer& self, const val& line_range) {
      return toJsBracketResult(self.analyzeBracketPairs(parseLineRange(line_range), ColumnUnit::UTF16_CODE_UNITS));
    }))
    .function("analyzeBracketPairsRange", optional_override([](DocumentAnalyzer& self, const val& line_range,
                                                               const val& column_unit) {
      return toJsBracketResult(self.analyzeBracketPairs(parseLineRange(line_range), parseColumnUnit(column_unit)));
    }))
    .function("analyzeBracketPairsRange", optional_override([](DocumentAnalyzer& self, const val& line_range,
                                                               const val& column_unit, const val& budget) {
      return toJsBracketResult(self.analyzeBracketPairs(parseLineRange(line_range), parseColumnUnit(column_unit),
                                                        parseBudget(budget)));
    }))
    .function("findMatchingBracket", optional_override([](DocumentAnalyzer& self, uint32_t line, uint32_t col) {
      return runDocFindMatchingBracket(self, line, col, ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("findMatchingBracket", optional_override([](DocumentAnalyzer& self, uint32_t line, uint32_t col,
                                                          const val& column_unit) {
      return runDocFindMatchingBracket(self, line, col, parseColumnUnit(column_unit));
    }))
    .function("document", optional_override([](const DocumentAnalyzer& self) { return self.documentPtr(); }))
    // Aliasing shared_ptr keeps the owning DocumentAnalyzer alive as long as the returned core Analyzer handle exists.
    .function("core", optional_override([](const SharedPtr<DocumentAnalyzer>& self) {
      return SharedPtr<Analyzer>(self, &self->core());
    }))
    .function("palette", optional_override([](const DocumentAnalyzer& self) {
      SharedPtr<const Syntax> syn = self.syntax();
      return syn ? val(toJsStylePalette(syn->palette())) : val::null();
    }));

  emscripten::class_<Engine>("Engine")
    .smart_ptr<SharedPtr<Engine>>("SharedPtr<Engine>")
    .constructor(&createEngine)
    .function("defineMacro", &Engine::defineMacro)
    .function("undefineMacro", &Engine::undefineMacro)
    .function("isMacroDefined", &Engine::isMacroDefined)
    .function("registerStyle", &Engine::registerStyle)
    .function("styleName", optional_override([](const Engine& self, int32_t style_id) {
      return self.styleName(style_id);
    }))
    .function("compileJson", optional_override([](Engine& self, const U8String& json) {
      return runCompileJson(self, json, false);
    }))
    .function("compileJson", optional_override([](Engine& self, const U8String& json, const val& inline_style) {
      return runCompileJson(self, json, parseBoolArg(inline_style, false));
    }))
    .function("compileFile", optional_override([](Engine& self, const U8String& path) {
      return runCompileFile(self, path, false);
    }))
    .function("compileFile", optional_override([](Engine& self, const U8String& path, const val& inline_style) {
      return runCompileFile(self, path, parseBoolArg(inline_style, false));
    }))
    .function("findSyntaxByName", optional_override([](const Engine& self, const U8String& name) {
      SharedPtr<const Syntax> syn = self.findSyntaxByName(name);
      return syn ? val(toJsSyntaxInfo(syn)) : val::null();
    }))
    .function("findSyntaxByFileName", optional_override([](const Engine& self, const U8String& file_name) {
      SharedPtr<const Syntax> syn = self.findSyntaxByFileName(file_name);
      return syn ? val(toJsSyntaxInfo(syn)) : val::null();
    }))
    .function("getPalette", optional_override([](const Engine& self, const U8String& syntax_name) {
      SharedPtr<const Syntax> syn = resolveSyntax(self, syntax_name, false);
      return syn ? val(toJsStylePalette(syn->palette())) : val::null();
    }))
    .function("highlightText", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                    const U8String& text) {
      return self.highlightText(syntax_or_file, text, ColumnUnit::UTF16_CODE_UNITS);
    }))
    .function("highlightText", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                    const U8String& text, const val& column_unit) {
      return self.highlightText(syntax_or_file, text, parseColumnUnit(column_unit));
    }))
    .function("highlightText", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                    const U8String& text, const val& column_unit, const val& config) {
      return self.highlightText(syntax_or_file, text, parseColumnUnit(column_unit), parseAnalyzerConfig(config));
    }))
    .function("analyzeLine", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                  const U8String& line_text) {
      return runAnalyzeLine(self, syntax_or_file, line_text, 0, ColumnUnit::UTF16_CODE_UNITS, {});
    }))
    .function("analyzeLine", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                  const U8String& line_text, uint32_t start_state) {
      return runAnalyzeLine(self, syntax_or_file, line_text, start_state, ColumnUnit::UTF16_CODE_UNITS, {});
    }))
    .function("analyzeLine", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                  const U8String& line_text, uint32_t start_state,
                                                  const val& column_unit) {
      return runAnalyzeLine(self, syntax_or_file, line_text, start_state, parseColumnUnit(column_unit), {});
    }))
    .function("analyzeLine", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                  const U8String& line_text, uint32_t start_state,
                                                  const val& column_unit, const val& config) {
      return runAnalyzeLine(self, syntax_or_file, line_text, start_state, parseColumnUnit(column_unit),
                            parseAnalyzerConfig(config));
    }))
    .function("analyzeIndentGuides", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                          const U8String& text) {
      return toJsIndentGuideResult(self.analyzeIndentGuides(syntax_or_file, text));
    }))
    .function("analyzeIndentGuides", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                          const U8String& text, const val& config) {
      return toJsIndentGuideResult(self.analyzeIndentGuides(syntax_or_file, text, parseAnalyzerConfig(config)));
    }))
    .function("analyzeBracketPairs", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                          const U8String& text) {
      return toJsBracketResult(self.analyzeBracketPairs(syntax_or_file, text, ColumnUnit::UTF16_CODE_UNITS));
    }))
    .function("analyzeBracketPairs", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                          const U8String& text, const val& column_unit) {
      return toJsBracketResult(self.analyzeBracketPairs(syntax_or_file, text, parseColumnUnit(column_unit)));
    }))
    .function("analyzeBracketPairs", optional_override([](const Engine& self, const U8String& syntax_or_file,
                                                          const U8String& text, const val& column_unit,
                                                          const val& config) {
      return toJsBracketResult(self.analyzeBracketPairs(syntax_or_file, text, parseColumnUnit(column_unit),
                                                        parseAnalyzerConfig(config)));
    }))
    .function("createAnalyzer", optional_override([](const Engine& self, const U8String& file_name,
                                                     const val& line_source_obj) {
      return runCreateAnalyzer(self, file_name, line_source_obj, {}, false, false);
    }))
    .function("createAnalyzer", optional_override([](const Engine& self, const U8String& file_name,
                                                     const val& line_source_obj, const val& config) {
      return runCreateAnalyzer(self, file_name, line_source_obj, parseAnalyzerConfig(config), false, false);
    }))
    .function("createAnalyzerByName", optional_override([](const Engine& self, const U8String& syntax_name,
                                                           const val& line_source_obj) {
      return runCreateAnalyzer(self, syntax_name, line_source_obj, {}, true, false);
    }))
    .function("createAnalyzerByName", optional_override([](const Engine& self, const U8String& syntax_name,
                                                           const val& line_source_obj, const val& config) {
      return runCreateAnalyzer(self, syntax_name, line_source_obj, parseAnalyzerConfig(config), true, false);
    }))
    .function("createAnalyzerByFileName", optional_override([](const Engine& self, const U8String& file_name,
                                                               const val& line_source_obj) {
      return runCreateAnalyzer(self, file_name, line_source_obj, {}, false, true);
    }))
    .function("createAnalyzerByFileName", optional_override([](const Engine& self, const U8String& file_name,
                                                               const val& line_source_obj, const val& config) {
      return runCreateAnalyzer(self, file_name, line_source_obj, parseAnalyzerConfig(config), false, true);
    }))
    .function("createDocumentAnalyzer", optional_override([](const Engine& self, const SharedPtr<Document>& doc) {
      return doc ? SharedPtr<DocumentAnalyzer>(self.createDocumentAnalyzer(doc)) : SharedPtr<DocumentAnalyzer>{};
    }))
    .function("createDocumentAnalyzer", optional_override([](const Engine& self, const SharedPtr<Document>& doc,
                                                             const val& syntax_or_config) {
      if (!doc) return SharedPtr<DocumentAnalyzer>{};
      if (!isPresent(syntax_or_config) || syntax_or_config.isString()) {
        return runCreateDocumentAnalyzer(self, doc, syntax_or_config, {});
      }
      // Allow 2-arg calls as `(doc, config)` when the second argument is a config object.
      return SharedPtr<DocumentAnalyzer>(self.createDocumentAnalyzer(doc, parseAnalyzerConfig(syntax_or_config)));
    }))
    .function("createDocumentAnalyzer", optional_override([](const Engine& self, const SharedPtr<Document>& doc,
                                                             const val& syntax_or_file, const val& config) {
      return runCreateDocumentAnalyzer(self, doc, syntax_or_file, parseAnalyzerConfig(config));
    }))
    .function("createDocumentAnalyzerByName", optional_override([](const Engine& self, const U8String& syntax_name,
                                                                   const SharedPtr<Document>& doc) {
      return doc ? SharedPtr<DocumentAnalyzer>(self.createDocumentAnalyzerByName(syntax_name, doc))
                 : SharedPtr<DocumentAnalyzer>{};
    }))
    .function("createDocumentAnalyzerByName", optional_override([](const Engine& self, const U8String& syntax_name,
                                                                   const SharedPtr<Document>& doc, const val& config) {
      return doc ? SharedPtr<DocumentAnalyzer>(self.createDocumentAnalyzerByName(syntax_name, doc,
                                                                                 parseAnalyzerConfig(config)))
                 : SharedPtr<DocumentAnalyzer>{};
    }));
}
