#include <atomic>
#include <chrono>
#include <cstring>
#include <iomanip>
#include <iostream>
#include <thread>
#include <catch2/catch_amalgamated.hpp>
#include "sweetline/c_sweetline.h"
#include "sweetline/sweetline.h"
#include "sweetline/util.h"
#include "internal_syntax.h"
#include "test_helpers.h"

using namespace NS_SWEETLINE;
using namespace NS_SWEETLINE_TEST;

namespace {
  /// Zero-copy mock PieceTree-style LineSource over a vector of lines (zero copy on open/read).
  class MockPieceTreeLineSource : public LineSource {
  public:
    List<U8String> lines;

    uint32_t lineCount() const override { return static_cast<uint32_t>(lines.size()); }

    bool readLine(uint32_t line, std::string_view& out_view, U8String&) const override {
      if (line >= lines.size()) return false;
      out_view = lines[line];
      return true;
    }

    static SharedPtr<MockPieceTreeLineSource> makeCppLines(size_t line_count, bool wrap_outer_brace = true) {
      static const char* kTemplates[] = {
        "    int value = compute_sum(a, b) + 42;",
        "    // regular inline comment here",
        "    std::vector<int> items = {1, 2, 3};",
        "    if (value > 100 && ok) {",
        "        return value * 2;",
        "    }",
        "    const char* msg = \"hello world\";",
        "    auto res = helper::run(items, 0xFF);",
        "    for (size_t i = 0; i < n; ++i) {",
        "        total += items[i];",
        "    }",
        "    /* inline block comment */ total++;",
      };
      constexpr size_t kNumTemplates = sizeof(kTemplates) / sizeof(kTemplates[0]);
      auto src = makeSharedPtr<MockPieceTreeLineSource>();
      src->lines.reserve(line_count);
      for (size_t i = 0; i < line_count; ++i) {
        if (wrap_outer_brace && i == 0) {
          src->lines.emplace_back("namespace bench {");
        } else if (wrap_outer_brace && i + 1 == line_count) {
          src->lines.emplace_back("}");
        } else {
          src->lines.emplace_back(kTemplates[i % kNumTemplates]);
        }
      }
      return src;
    }

    U8String joinAll() const {
      size_t total = 0;
      for (const U8String& l : lines) total += l.size() + 1;
      U8String out;
      out.reserve(total);
      for (size_t i = 0; i < lines.size(); ++i) {
        out += lines[i];
        if (i + 1 < lines.size()) out += '\n';
      }
      return out;
    }
  };

  double elapsedMs(std::chrono::steady_clock::time_point t0, std::chrono::steady_clock::time_point t1) {
    return std::chrono::duration<double, std::milli>(t1 - t0).count();
  }
} // namespace

TEST_CASE("Analyzer bit-exact parity across flagship syntaxes (full vs chunked viewport vs DocumentAnalyzer)") {
  struct Case {
    const char* syntax_file;
    const char* example_file;
  };
  const Case cases[] = {
    {SYNTAX_DIR "/c.json", TESTS_DIR "/files/example.c"},
    {SYNTAX_DIR "/cpp.json", TESTS_DIR "/files/example.cpp"},
    {SYNTAX_DIR "/java.json", TESTS_DIR "/files/example.java"},
    {SYNTAX_DIR "/javascript.json", TESTS_DIR "/files/example.js"},
    {SYNTAX_DIR "/python.json", TESTS_DIR "/files/example.py"},
    {SYNTAX_DIR "/rust.json", TESTS_DIR "/files/example.rs"},
    {SYNTAX_DIR "/typescript.json", TESTS_DIR "/files/example.ts"},
    {SYNTAX_DIR "/go.json", TESTS_DIR "/files/example.go"},
    {SYNTAX_DIR "/kotlin.json", TESTS_DIR "/files/example.kt"},
    {SYNTAX_DIR "/csharp.json", TESTS_DIR "/files/example.cs"},
    {SYNTAX_DIR "/swift.json", TESTS_DIR "/files/example.swift"},
    {SYNTAX_DIR "/tiecode.json", TESTS_DIR "/files/example.t"},
  };

  for (const Case& c : cases) {
    INFO("Syntax: " << c.syntax_file << ", file: " << c.example_file);
    SharedPtr<Engine> engine = makeTestEngine();
    SharedPtr<const Syntax> syntax = engine->compileFile(c.syntax_file);
    REQUIRE(syntax != nullptr);

    U8String code = FileUtil::readString(c.example_file);
    REQUIRE_FALSE(code.empty());

    AnalyzerConfig cfg;
    cfg.max_line_bytes = 0;

    HighlightResult one_shot = engine->highlightText(syntax->name(), code, ColumnUnit::UTF8_CODEPOINTS, cfg);
    REQUIRE(one_shot.spanCount() > 0);

    auto doc = makeSharedPtr<Document>(c.example_file, code);
    Analyzer analyzer(syntax, doc, cfg);

    AdvanceResult adv = analyzer.advanceHighlight(doc->lineCount(), Budget{});
    REQUIRE(adv.status == AdvanceStatus::COMPLETE);
    REQUIRE(adv.exact_frontier_line == doc->lineCount());

    HighlightResult full_res;
    HighlightQueryOptions qopts;
    qopts.column_unit = ColumnUnit::UTF8_CODEPOINTS;
    qopts.mode = HighlightMode::EXACT;
    analyzer.queryHighlight(0, doc->lineCount(), full_res, qopts);
    REQUIRE_FALSE(full_res.is_approximate);
    REQUIRE(full_res.lines.size() == one_shot.lines.size());

    for (size_t i = 0; i < one_shot.lines.size(); ++i) {
      INFO("Line " << i);
      CHECK(lineTokensEqual(full_res, i, one_shot, i));
    }

    // Also verify windowed queries in 17-line chunks match full output identically.
    HighlightResult slice_res;
    for (uint32_t start = 0; start < doc->lineCount(); start += 17) {
      analyzer.queryHighlight(start, 17, slice_res, qopts);
      for (uint32_t rel = 0; rel < slice_res.lines.size(); ++rel) {
        CHECK(lineTokensEqual(slice_res, rel, one_shot, start + rel));
      }
    }
  }
}

TEST_CASE("ColumnUnit UTF8_BYTES vs UTF8_CODEPOINTS vs UTF16_CODE_UNITS with CJK and Emoji") {
  SharedPtr<Engine> engine = makeTestEngine();
  SharedPtr<const Syntax> syntax = engine->compileFile(SYNTAX_DIR "/cpp.json");
  REQUIRE(syntax != nullptr);

  const U8String code = "int x = \"\xE4\xB8\xAD\xE6\x96\x87\xF0\x9F\x98\x80\"; // ok\n"
                        "void f(\xF0\x9F\x9A\x80) { return; }\n";
  auto doc = makeSharedPtr<Document>("emoji.cpp", code);
  Analyzer analyzer(syntax, doc);
  analyzer.advanceHighlight(2);

  HighlightResult buf_bytes, buf_cp, buf_u16;
  HighlightQueryOptions opts;
  opts.mode = HighlightMode::EXACT;

  opts.column_unit = ColumnUnit::UTF8_BYTES;
  analyzer.queryHighlight(0, 1, buf_bytes, opts);
  opts.column_unit = ColumnUnit::UTF8_CODEPOINTS;
  analyzer.queryHighlight(0, 1, buf_cp, opts);
  opts.column_unit = ColumnUnit::UTF16_CODE_UNITS;
  analyzer.queryHighlight(0, 1, buf_u16, opts);

  auto findTokenByStyle = [](const HighlightResult& b, uint16_t sid) -> const Token* {
    for (const Token& t : b.tokensOfLine(0)) {
      if (t.style_id == sid) return &t;
    }
    return nullptr;
  };
  constexpr uint16_t kString = 2;
  constexpr uint16_t kComment = 4;

  const Token* str_b = findTokenByStyle(buf_bytes, kString);
  const Token* str_c = findTokenByStyle(buf_cp, kString);
  const Token* str_u = findTokenByStyle(buf_u16, kString);
  REQUIRE(str_b != nullptr);
  REQUIRE(str_c != nullptr);
  REQUIRE(str_u != nullptr);
  CHECK(str_b->start == 8);  CHECK(str_b->length == 12);
  CHECK(str_c->start == 8);  CHECK(str_c->length == 5);
  CHECK(str_u->start == 8);  CHECK(str_u->length == 6);

  const Token* cmt_b = findTokenByStyle(buf_bytes, kComment);
  const Token* cmt_c = findTokenByStyle(buf_cp, kComment);
  const Token* cmt_u = findTokenByStyle(buf_u16, kComment);
  REQUIRE(cmt_b != nullptr);
  REQUIRE(cmt_c != nullptr);
  REQUIRE(cmt_u != nullptr);
  CHECK(cmt_b->start == 22); CHECK(cmt_b->length == 5);
  CHECK(cmt_c->start == 15); CHECK(cmt_c->length == 5);
  CHECK(cmt_u->start == 16); CHECK(cmt_u->length == 5);

  Range self_r, partner_r;
  REQUIRE(analyzer.findMatchingBracket(1, 6, self_r, partner_r, ColumnUnit::UTF8_BYTES));
  CHECK(partner_r.start.column == 11);
  REQUIRE(analyzer.findMatchingBracket(1, 6, self_r, partner_r, ColumnUnit::UTF8_CODEPOINTS));
  CHECK(partner_r.start.column == 8);
  REQUIRE(analyzer.findMatchingBracket(1, 6, self_r, partner_r, ColumnUnit::UTF16_CODE_UNITS));
  CHECK(partner_r.start.column == 9);
}

TEST_CASE("First-class JSON primitives: keywords, delimited, and PDA push/pop (external & inlineStyle)") {
  const U8String pda_json = R"JSON({
    "name": "pda_demo",
    "fileSuffixes": [".pda"],
    "keywords": {
      "keyword": { "style": "keyword", "words": ["let", "fn", "return"], "caseInsensitive": true },
      "builtin": ["true", "false"]
    },
    "delimited": [
      { "name": "lineComment", "kind": "lineComment", "start": "//", "style": "comment" },
      { "name": "blockComment", "kind": "blockComment", "start": "/*", "end": "*/", "multiLine": true, "style": "comment" },
      { "name": "str", "kind": "string", "start": "\"", "end": "\"", "escape": "\\", "style": "string" }
    ],
    "states": {
      "default": [
        { "useKeywords": ["keyword", "builtin"] },
        { "pattern": "\\{\\|", "style": "punctuation", "push": "nestedBlock" },
        { "useDelimited": ["blockComment", "lineComment", "str"] },
        { "pattern": "[{}()=;]", "style": "punctuation" }
      ],
      "nestedBlock": [
        { "pattern": "\\{\\|", "style": "punctuation", "push": "nestedBlock" },
        { "pattern": "\\|\\}", "style": "punctuation", "pop": 1 },
        { "useDelimited": ["blockComment", "str"] },
        { "pattern": "[a-z]+", "style": "annotation" }
      ]
    },
    "scopeRules": {
      "rules": [
        { "kind": "delimiter", "start": "{", "end": "}" }
      ]
    },
    "bracketRules": {
      "pairs": [
        { "start": "{", "end": "}" }
      ]
    }
  })JSON";

  SharedPtr<Engine> engine = makeTestEngine();
  SharedPtr<const Syntax> syntax = engine->compileJson(pda_json);
  REQUIRE(syntax != nullptr);
  REQUIRE(syntax->hasPdaTransitions());
  SharedPtr<const SyntaxRule> internal_rule = SyntaxAccessor::constRule(syntax);
  CHECK(internal_rule->scope_skip_rules.size() == 3);
  CHECK(internal_rule->bracket_skip_rules.size() == 3);

  const U8String code =
    "LET x = {| alpha {| /* multi\n"
    "comment */ beta |} gamma |} RETURN true\n";
  auto doc = makeSharedPtr<Document>("test.pda", code);
  Analyzer analyzer(syntax, doc);
  analyzer.advanceHighlight(2);

  HighlightResult buf;
  analyzer.queryHighlight(0, 2, buf);
  REQUIRE(buf.lines.size() == 2);

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kComment = 4;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kBuiltin = 10;

  CHECK(styleAtColumn(buf, 0, 0) == kKeyword);    // LET
  CHECK(styleAtColumn(buf, 0, 11) == kAnnotation);// alpha inside nestedBlock
  CHECK(styleAtColumn(buf, 1, 0) == kComment);    // comment */
  CHECK(styleAtColumn(buf, 1, 11) == kAnnotation);// beta (popped back to nestedBlock)
  CHECK(styleAtColumn(buf, 1, 19) == kAnnotation);// gamma (still in outer nestedBlock)
  CHECK(styleAtColumn(buf, 1, 28) == kKeyword);   // RETURN (popped to default)
  CHECK(styleAtColumn(buf, 1, 35) == kBuiltin);   // true

  // Also test inline-style mode with keywords & delimited via Syntax::palette().
  const U8String inline_json = R"JSON({
    "name": "inline_pda",
    "fileSuffixes": [".ipda"],
    "styles": [
      { "name": "kw", "foreground": "#FF0000FF", "tags": ["bold"] },
      { "name": "cmt", "foreground": "#FF00AA00", "tags": ["italic"] }
    ],
    "keywords": { "kw": ["foo", "bar"] },
    "delimited": [ { "name": "lc", "kind": "lineComment", "start": "//", "style": "cmt" } ],
    "states": { "default": [ { "useKeywords": "kw" }, { "useDelimited": "lc" } ] }
  })JSON";
  SharedPtr<const Syntax> isyn = engine->compileJson(inline_json, true);
  REQUIRE(isyn != nullptr);
  REQUIRE(isyn->hasInlineStyles());
  HighlightResult ires = engine->highlightText("inline_pda", "foo // bar");
  REQUIRE(ires.lines.size() == 1);
  REQUIRE(ires.tokensOfLine(0).size() == 2);
  CHECK(isyn->palette().style(ires.tokensOfLine(0)[0].style_id).isBold());
  CHECK(isyn->palette().style(ires.tokensOfLine(0)[1].style_id).isItalic());
}

TEST_CASE("Ultra-long single line (40 KB & 1 MB) linear-time & truncation safety") {
  SharedPtr<Engine> engine = makeTestEngine();
  SharedPtr<const Syntax> syntax = engine->compileFile(SYNTAX_DIR "/cpp.json");
  REQUIRE(syntax != nullptr);

  U8String spaces_40k(40960, ' ');
  U8String cpp_40k;
  cpp_40k.reserve(41200);
  while (cpp_40k.size() < 40960) {
    cpp_40k += "int x = foo(a, b) + 42; ";
  }
  U8String mb_emoji_line(16382, 'a');
  mb_emoji_line += "\xF0\x9F\x98\x80"; // 4-byte emoji straddling byte 16384
  mb_emoji_line.append(1024 * 1024, ' ');

  AnalyzerConfig cfg;
  cfg.max_line_bytes = 16384;

  auto src = makeSharedPtr<MockPieceTreeLineSource>();
  src->lines = {spaces_40k, cpp_40k, mb_emoji_line};
  Analyzer analyzer(syntax, src, cfg);

  auto t0 = std::chrono::steady_clock::now();
  analyzer.advanceHighlight(3);
  HighlightResult buf;
  analyzer.queryHighlight(0, 3, buf);
  auto t1 = std::chrono::steady_clock::now();
  double ms = elapsedMs(t0, t1);

  REQUIRE(buf.lines.size() == 3);
  CHECK(buf.lines[0].isTruncated());
  CHECK(buf.lines[1].isTruncated());
  CHECK(buf.lines[2].isTruncated());
  CHECK(buf.lines[0].token_count == 0);
  CHECK(buf.lines[1].token_count > 100);
  CHECK(ms < 50.0);

  // Also test untruncated 40 KB C++ & 40 KB spaces to verify true O(L) linearity.
  AnalyzerConfig untrunc_cfg;
  untrunc_cfg.max_line_bytes = 0;
  Analyzer untrunc_analyzer(syntax, src, untrunc_cfg);
  auto u0 = std::chrono::steady_clock::now();
  HighlightResult ubuf;
  untrunc_analyzer.queryHighlight(0, 2, ubuf);
  auto u1 = std::chrono::steady_clock::now();
  CHECK(elapsedMs(u0, u1) < 100.0);
  CHECK_FALSE(ubuf.lines[0].isTruncated());
  CHECK_FALSE(ubuf.lines[1].isTruncated());
}

TEST_CASE("Large file (100k lines) incremental edits, budgeted/cancellable advance, and Dyck 100k-line bracket match") {
  SharedPtr<Engine> engine = makeTestEngine();
  SharedPtr<const Syntax> syntax = engine->compileFile(SYNTAX_DIR "/cpp.json");
  REQUIRE(syntax != nullptr);

  constexpr uint32_t kLines = 100000;
  auto src = MockPieceTreeLineSource::makeCppLines(kLines, true);
  Analyzer analyzer(syntax, src);

  // 1. Instant approximate jump to bottom 50 lines before background catch-up.
  HighlightResult buf;
  HighlightQueryOptions approx_opts;
  approx_opts.mode = HighlightMode::APPROXIMATE;
  analyzer.queryHighlight(kLines - 50, 50, buf, approx_opts);
  CHECK(buf.is_approximate);
  CHECK(buf.lines.size() == 50);
  CHECK(buf.exact_frontier_line == 0);

  // 2. Budgeted time-slice advancement + cancellation check.
  std::atomic<bool> cancel_now {true};
  AdvanceResult cancelled_res = analyzer.advanceHighlight(kLines, Budget{0, 0, 0, &cancel_now});
  CHECK(cancelled_res.status == AdvanceStatus::CANCELLED);

  AdvanceResult slice_res = analyzer.advanceHighlight(kLines, Budget{5000, 0, 0, nullptr});
  CHECK(slice_res.status == AdvanceStatus::BUDGET_EXCEEDED);
  CHECK(slice_res.exact_frontier_line == 5000);

  AdvanceResult full_res = analyzer.advanceHighlight(kLines);
  CHECK(full_res.status == AdvanceStatus::COMPLETE);
  CHECK(full_res.exact_frontier_line == kLines);

  // 3. Single-char edit at line 10 -> instant local convergence.
  src->lines[10] += " // x";
  EditResult eres1 = analyzer.applyEdit({10, 10, 10});
  CHECK(eres1.converged);
  CHECK(eres1.exact_frontier_line == kLines);

  // 4. Multiline block comment open at line 12 -> propagates until closed on line 16.
  U8String saved_line12 = src->lines[12];
  src->lines[12] = "/* open multiline comment";
  EditResult eres_open = analyzer.applyEdit({12, 12, 12}, Budget{8, 0, 0, nullptr});
  CHECK_FALSE(eres_open.converged);

  U8String saved_line16 = src->lines[16];
  src->lines[16] = "close */ " + saved_line16;
  analyzer.applyEdit({16, 16, 16}, Budget{32, 0, 0, nullptr});
  analyzer.advanceHighlight(kLines);
  analyzer.queryHighlight(14, 1, buf);
  REQUIRE(buf.lines.size() == 1);
  REQUIRE(buf.tokensOfLine(0).size() == 1);
  CHECK(buf.tokensOfLine(0)[0].style_id == 4);

  // Restore lines 12 and 16.
  src->lines[12] = saved_line12;
  src->lines[16] = saved_line16;
  LineEdit restore_edits[2] = {{12, 12, 12}, {16, 16, 16}};
  analyzer.applyEdits(restore_edits, 2, Budget{64, 0, 0, nullptr});
  analyzer.advanceHighlight(kLines);

  // 5. Dyck Monoid B-Tree: match '{' on line 0 with '}' on line 99,999.
  AdvanceResult sres = analyzer.advanceStructure(kLines);
  CHECK(sres.status == AdvanceStatus::COMPLETE);
  Range self_r, partner_r;
  size_t open_brace_col = src->lines[0].find('{');
  REQUIRE(open_brace_col != U8String::npos);
  REQUIRE(analyzer.findMatchingBracket(0, static_cast<uint32_t>(open_brace_col), self_r, partner_r));
  CHECK(partner_r.start.line == kLines - 1);
  CHECK(partner_r.start.column == 0);
  REQUIRE(analyzer.findMatchingBracket(kLines - 1, 0, self_r, partner_r));
  CHECK(partner_r.start.line == 0);
  CHECK(partner_r.start.column == open_brace_col);

  // Insert a newline at line 10 -> Dyck B-Tree shifts partner to line 100,000 in O(log N).
  src->lines.insert(src->lines.begin() + 11, "    int inserted = 1;");
  analyzer.applyEdit({10, 10, 11});
  REQUIRE(analyzer.findMatchingBracket(0, static_cast<uint32_t>(open_brace_col), self_r, partner_r));
  CHECK(partner_r.start.line == kLines);
}

TEST_CASE("Unified C ABI zero-copy LineSource, reusable output buffers, live cancel_flag, and palette") {
  sl_engine_t engine = sl_engine_create();
  REQUIRE(engine != nullptr);
  sl_engine_register_style(engine, "keyword", 1);
  sl_engine_register_style(engine, "string", 2);
  sl_engine_register_style(engine, "number", 3);
  sl_engine_register_style(engine, "comment", 4);
  sl_engine_register_style(engine, "punctuation", 8);

  sl_error_info_t err {};
  REQUIRE(sl_engine_compile_file(engine, SYNTAX_DIR "/cpp.json", false, &err) == SL_OK);
  CHECK(err.message[0] == '\0');

  uint32_t pal_count = 0;
  bool has_inline = true;
  REQUIRE(sl_engine_get_palette(engine, "cpp", nullptr, 0, &pal_count, &has_inline) == SL_OK);
  CHECK_FALSE(has_inline);
  REQUIRE(pal_count >= 9);
  List<sl_style_t> pal_styles(pal_count);
  REQUIRE(sl_engine_get_palette(engine, "cpp", pal_styles.data(), pal_count, &pal_count, &has_inline) == SL_OK);

  // Zero-copy C callback LineSource.
  struct CSource {
    List<U8String> lines;
  };
  CSource csrc;
  csrc.lines = {
    "int main() {",
    "    return 42;",
    "}"
  };
  sl_line_source_t vtable {};
  vtable.user_data = &csrc;
  vtable.line_count = [](void* ud) -> uint32_t {
    return static_cast<uint32_t>(static_cast<CSource*>(ud)->lines.size());
  };
  vtable.read_line = [](void* ud, uint32_t line, const char** out_ptr, size_t* out_len) -> bool {
    const CSource* s = static_cast<const CSource*>(ud);
    if (line >= s->lines.size()) return false;
    *out_ptr = s->lines[line].data();
    *out_len = s->lines[line].size();
    return true;
  };

  sl_analyzer_t analyzer = sl_analyzer_create(engine, "main.cpp", &vtable, nullptr);
  REQUIRE(analyzer != nullptr);
  sl_analyzer_t by_name = sl_analyzer_create_by_syntax(engine, "cpp", &vtable, nullptr);
  REQUIRE(by_name != nullptr);
  sl_analyzer_destroy(by_name);

  // Live volatile int32_t cancel_flag.
  volatile int32_t cancel_flag = 1;
  sl_budget_t cancel_budget {0, 0, 0, &cancel_flag};
  sl_advance_result_t adv_res {};
  REQUIRE(sl_analyzer_advance_highlight(analyzer, 3, &cancel_budget, &adv_res) == SL_OK);
  CHECK(adv_res.status == SL_ADVANCE_CANCELLED);

  cancel_flag = 0;
  REQUIRE(sl_analyzer_advance_highlight(analyzer, 3, &cancel_budget, &adv_res) == SL_OK);
  CHECK(adv_res.status == SL_ADVANCE_COMPLETE);
  CHECK(adv_res.exact_frontier_line == 3);

  // Probe required capacity -> allocate -> reuse across edits with zero allocations.
  sl_highlight_options_t qopts {};
  qopts.column_unit = SL_COL_UTF8_BYTES;
  qopts.mode = SL_HIGHLIGHT_EXACT;
  sl_highlight_out_t out {};
  CHECK(sl_analyzer_query_highlight(analyzer, 0, 3, &qopts, &out) == SL_ERR_BUFFER_TOO_SMALL);
  REQUIRE(out.lines_count == 3);
  REQUIRE(out.tokens_count > 0);

  List<sl_line_entry_t> line_buf(out.lines_count + 4);
  List<sl_token_t> tok_buf(out.tokens_count + 16);
  out.lines = line_buf.data();
  out.lines_capacity = static_cast<uint32_t>(line_buf.size());
  out.tokens = tok_buf.data();
  out.tokens_capacity = static_cast<uint32_t>(tok_buf.size());
  REQUIRE(sl_analyzer_query_highlight(analyzer, 0, 3, &qopts, &out) == SL_OK);
  CHECK(out.lines_count == 3);
  CHECK(out.tokens_count > 0);

  // Match '{' on line 0 col 11 -> '}' on line 2 col 0.
  sl_bracket_match_t match {};
  REQUIRE(sl_analyzer_find_matching_bracket(analyzer, 0, 11, SL_COL_UTF8_BYTES, nullptr, &match));
  CHECK(match.self_line == 0);
  CHECK(match.self_col == 11);
  CHECK(match.partner_line == 2);
  CHECK(match.partner_col == 0);

  // Edit line 1 and re-query using the exact same caller buffers.
  csrc.lines[1] = "    return 100;";
  sl_line_edit_t edit {1, 1, 1};
  sl_edit_result_t edit_res {};
  REQUIRE(sl_analyzer_apply_edits(analyzer, &edit, 1, nullptr, &edit_res) == SL_OK);
  CHECK(edit_res.converged);
  REQUIRE(sl_analyzer_query_highlight(analyzer, 0, 3, &qopts, &out) == SL_OK);

  // One-shot sl_engine_highlight_text into the same reusable buffers.
  const char* snippet = "int a = 1;";
  REQUIRE(sl_engine_highlight_text(engine, "cpp", snippet, std::strlen(snippet), SL_COL_UTF8_BYTES, &out) == SL_OK);
  CHECK(out.lines_count == 1);
  CHECK(out.tokens_count >= 3);

  sl_analyzer_destroy(analyzer);
  sl_engine_destroy(engine);
}

TEST_CASE("Large file & ultra-long line Release -O3 performance report", "[.perf_report]") {
  SharedPtr<Engine> engine = makeTestEngine();
  SharedPtr<const Syntax> syntax = engine->compileFile(SYNTAX_DIR "/cpp.json");
  REQUIRE(syntax != nullptr);

  std::cout << std::fixed << std::setprecision(3);
  std::cout << "\n================ SweetLine Release -O3 Performance Report ================\n";

  const size_t line_sizes[] = {2048, 10240, 20480, 40960};
  AnalyzerConfig untrunc_cfg;
  untrunc_cfg.max_line_bytes = 0;

  std::cout << "\n[1] Ultra-long single line (untruncated, max_line_bytes=0):\n";
  for (size_t sz : line_sizes) {
    U8String spaces(sz, ' ');
    U8String cpp_line;
    cpp_line.reserve(sz + 64);
    while (cpp_line.size() < sz) cpp_line += "int value = compute_sum(a, b) + 42; ";
    cpp_line.resize(sz);

    auto src_sp = makeSharedPtr<MockPieceTreeLineSource>();
    src_sp->lines = {spaces};
    Analyzer a_sp(syntax, src_sp, untrunc_cfg);
    HighlightResult hb;
    auto t0 = std::chrono::steady_clock::now();
    a_sp.queryHighlight(0, 1, hb);
    auto t1 = std::chrono::steady_clock::now();

    auto src_cp = makeSharedPtr<MockPieceTreeLineSource>();
    src_cp->lines = {cpp_line};
    Analyzer a_cp(syntax, src_cp, untrunc_cfg);
    auto t2 = std::chrono::steady_clock::now();
    a_cp.queryHighlight(0, 1, hb);
    auto t3 = std::chrono::steady_clock::now();

    std::cout << "  " << (sz / 1024) << " KB: C++ = " << elapsedMs(t2, t3)
              << " ms | pure spaces = " << elapsedMs(t0, t1) << " ms\n";
  }

  for (uint32_t nlines : {uint32_t(100000), uint32_t(1000000)}) {
    auto src = MockPieceTreeLineSource::makeCppLines(nlines, true);
    size_t total_bytes = 0;
    for (const U8String& l : src->lines) total_bytes += l.size() + 1;

    std::cout << "\n[2] " << (nlines / 1000) << "k lines (" << (total_bytes / (1024.0 * 1024.0))
              << " MB) - Core Analyzer (zero-copy LineSource):\n";

    auto t_open0 = std::chrono::steady_clock::now();
    Analyzer analyzer(syntax, src);
    auto t_open1 = std::chrono::steady_clock::now();
    std::cout << "  Analyzer open (zero-copy):              " << elapsedMs(t_open0, t_open1) << " ms\n";

    HighlightResult hb;
    auto t_top0 = std::chrono::steady_clock::now();
    analyzer.queryHighlight(0, 50, hb);
    auto t_top1 = std::chrono::steady_clock::now();
    std::cout << "  queryHighlight(0, 50) first frame:      " << elapsedMs(t_top0, t_top1) << " ms\n";

    HighlightQueryOptions approx_opts;
    approx_opts.mode = HighlightMode::APPROXIMATE;
    auto t_app0 = std::chrono::steady_clock::now();
    analyzer.queryHighlight(nlines - 50, 50, hb, approx_opts);
    auto t_app1 = std::chrono::steady_clock::now();
    std::cout << "  queryHighlight(bottom 50, approx):      " << elapsedMs(t_app0, t_app1) << " ms\n";

    auto t_adv0 = std::chrono::steady_clock::now();
    analyzer.advanceHighlight(nlines);
    auto t_adv1 = std::chrono::steady_clock::now();
    HighlightQueryOptions exact_opts;
    exact_opts.mode = HighlightMode::EXACT;
    analyzer.queryHighlight(nlines - 50, 50, hb, exact_opts);
    auto t_adv2 = std::chrono::steady_clock::now();
    std::cout << "  advanceHighlight(0..EOF) exact:         " << elapsedMs(t_adv0, t_adv1) << " ms"
              << " (" << (nlines / (elapsedMs(t_adv0, t_adv1) / 1000.0) / 1e6) << " M lines/s)\n";
    std::cout << "  queryHighlight(bottom 50, exact):       " << elapsedMs(t_adv1, t_adv2) << " ms\n";

    src->lines[10].insert(4, "x");
    auto t_e1_0 = std::chrono::steady_clock::now();
    analyzer.applyEdit({10, 10, 10});
    auto t_e1_1 = std::chrono::steady_clock::now();
    std::cout << "  applyEdit(line 10 +1 char):             " << elapsedMs(t_e1_0, t_e1_1) << " ms\n";

    src->lines.insert(src->lines.begin() + 11, "    int z = 0;");
    auto t_e2_0 = std::chrono::steady_clock::now();
    analyzer.applyEdit({10, 10, 11});
    auto t_e2_1 = std::chrono::steady_clock::now();
    std::cout << "  applyEdit(line 10 +newline):            " << elapsedMs(t_e2_0, t_e2_1) << " ms\n";

    auto t_st0 = std::chrono::steady_clock::now();
    analyzer.advanceStructure(static_cast<uint32_t>(src->lines.size()));
    auto t_st1 = std::chrono::steady_clock::now();
    IndentGuideResult ig;
    analyzer.queryIndentGuides(static_cast<uint32_t>(src->lines.size() - 50), 50, ig);
    auto t_ig1 = std::chrono::steady_clock::now();
    BracketResult bp;
    analyzer.queryBracketPairs(static_cast<uint32_t>(src->lines.size() - 50), 50, bp);
    auto t_bp1 = std::chrono::steady_clock::now();
    Range sr, pr;
    auto t_mb0 = std::chrono::steady_clock::now();
    bool found = analyzer.findMatchingBracket(0, static_cast<uint32_t>(src->lines[0].find('{')), sr, pr);
    auto t_mb1 = std::chrono::steady_clock::now();
    REQUIRE(found);

    src->lines.insert(src->lines.begin() + 12, "    int w = 1;");
    auto t_de0 = std::chrono::steady_clock::now();
    analyzer.applyEdit({11, 11, 12});
    auto t_de1 = std::chrono::steady_clock::now();

    std::cout << "  advanceStructure(0..EOF) Dyck:          " << elapsedMs(t_st0, t_st1) << " ms\n";
    std::cout << "  queryIndentGuides(bottom 50):           " << elapsedMs(t_st1, t_ig1) << " ms\n";
    std::cout << "  queryBracketPairs(bottom 50):           " << elapsedMs(t_ig1, t_bp1) << " ms\n";
    std::cout << "  findMatchingBracket(line 0 -> EOF):     " << elapsedMs(t_mb0, t_mb1) << " ms\n";
    std::cout << "  applyEdit(newline w/ Dyck active):      " << elapsedMs(t_de0, t_de1) << " ms\n";
  }

  // 3. Facade Document + DocumentAnalyzer on 100k lines.
  {
    auto src = MockPieceTreeLineSource::makeCppLines(100000, true);
    U8String full_text = src->joinAll();
    std::cout << "\n[3] 100k lines - Facade Document + DocumentAnalyzer:\n";

    auto t0 = std::chrono::steady_clock::now();
    auto doc = makeSharedPtr<Document>("bench.cpp", full_text);
    auto t1 = std::chrono::steady_clock::now();
    auto ana = engine->createDocumentAnalyzer(doc);
    auto s_top = ana->analyzeRange({0, 50});
    auto t2 = std::chrono::steady_clock::now();
    auto s_inc = ana->patchAndAnalyzeRange({{10, 4}, {10, 4}}, "x", {0, 50});
    auto t3 = std::chrono::steady_clock::now();
    auto s_bot = ana->analyzeRange({99950, 50});
    auto t4 = std::chrono::steady_clock::now();
    auto s_nl = ana->patchAndAnalyzeRange({{10, 4}, {10, 4}}, "\n", {0, 50});
    auto t5 = std::chrono::steady_clock::now();
    auto ig_bot = ana->analyzeIndentGuides({99950, 50});
    auto t6 = std::chrono::steady_clock::now();
    auto bp_bot = ana->analyzeBracketPairs({99950, 50});
    auto t7 = std::chrono::steady_clock::now();
    (void)s_top; (void)s_inc; (void)s_bot; (void)s_nl; (void)ig_bot; (void)bp_bot;

    std::cout << "  Document construct (100k lines):        " << elapsedMs(t0, t1) << " ms\n";
    std::cout << "  analyzeRange({0, 50}):                  " << elapsedMs(t1, t2) << " ms\n";
    std::cout << "  patchAndAnalyzeRange(+1 char line 10):  " << elapsedMs(t2, t3) << " ms\n";
    std::cout << "  analyzeRange(bottom 50, exact):         " << elapsedMs(t3, t4) << " ms\n";
    std::cout << "  patchAndAnalyzeRange(+newline line 10): " << elapsedMs(t4, t5) << " ms\n";
    std::cout << "  analyzeIndentGuides(bottom 50):         " << elapsedMs(t5, t6) << " ms\n";
    std::cout << "  analyzeBracketPairs(bottom 50):         " << elapsedMs(t6, t7) << " ms\n";
  }

  std::cout << "==========================================================================\n";
}
