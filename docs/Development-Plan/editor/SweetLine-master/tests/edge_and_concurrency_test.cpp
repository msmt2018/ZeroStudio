#include <atomic>
#include <chrono>
#include <cstring>
#include <mutex>
#include <thread>
#include <vector>
#include <catch2/catch_amalgamated.hpp>
#include "sweetline/c_sweetline.h"
#include "sweetline/sweetline.h"
#include "sweetline/util.h"
#include "internal_syntax.h"
#include "test_helpers.h"

using namespace NS_SWEETLINE;
using namespace NS_SWEETLINE_TEST;

namespace {
  class VecLineSource : public LineSource {
  public:
    List<U8String> lines;

    uint32_t lineCount() const override { return static_cast<uint32_t>(lines.size()); }

    bool readLine(uint32_t line, std::string_view& out_view, U8String&) const override {
      if (line >= lines.size()) return false;
      out_view = lines[line];
      return true;
    }
  };

  U8String makePdaNestedSyntax() {
    return R"JSON({
  "name": "pdaStress",
  "fileSuffixes": [".pdas"],
  "keywords": {
    "keyword": ["let", "return", "end"]
  },
  "delimited": [
    { "name": "blk", "kind": "blockComment", "start": "/*", "end": "*/", "multiLine": true, "style": "comment" }
  ],
  "states": {
    "default": [
      { "useKeywords": "keyword" },
      { "useDelimited": "blk" },
      { "pattern": "\\{\\|", "style": "punctuation", "push": "nest" },
      { "pattern": "[0-9]+", "style": "number" }
    ],
    "nest": [
      { "useDelimited": "blk" },
      { "pattern": "\\{\\|", "style": "punctuation", "push": "nest" },
      { "pattern": "\\|\\}", "style": "punctuation", "pop": 1 },
      { "pattern": "[a-z]+", "style": "annotation" }
    ]
  },
  "bracketRules": {
    "pairs": [
      { "start": "(", "end": ")" },
      { "start": "[", "end": "]" },
      { "start": "{", "end": "}" }
    ]
  }
})JSON";
  }
} // namespace

TEST_CASE("Multithreaded concurrent highlighting and PDA stack interning share immutable Syntax safely") {
  SharedPtr<Engine> engine = makeTestEngine();
  SharedPtr<const Syntax> cpp_syn = engine->compileFile(SYNTAX_DIR "/cpp.json");
  SharedPtr<const Syntax> pda_syn = engine->compileJson(makePdaNestedSyntax());
  REQUIRE(cpp_syn != nullptr);
  REQUIRE(pda_syn != nullptr);

  const U8String cpp_code = FileUtil::readString(TESTS_DIR "/files/example.cpp");
  REQUIRE_FALSE(cpp_code.empty());
  const HighlightResult cpp_oracle = engine->highlightText("cpp", cpp_code);

  // Build deeply nested PDA source exercising concurrent StateStackTable pushes across threads.
  U8String pda_code;
  for (int i = 0; i < 20; ++i) {
    pda_code += "let {| /* cmt\n";
    pda_code += "end */ alpha ";
  }
  for (int i = 0; i < 20; ++i) {
    pda_code += "|} ";
  }
  pda_code += "return 42\n";
  const HighlightResult pda_oracle = engine->highlightText("pdaStress", pda_code);

  constexpr int kThreads = 8;
  constexpr int kIters = 12;
  std::atomic<int> failures {0};
  List<std::thread> workers;
  workers.reserve(kThreads);

  for (int t = 0; t < kThreads; ++t) {
    workers.emplace_back([&, t]() {
      for (int it = 0; it < kIters; ++it) {
        auto doc = makeSharedPtr<Document>("t.cpp", cpp_code);
        Analyzer ana(cpp_syn, doc);
        HighlightResult res;
        HighlightQueryOptions opts;
        opts.column_unit = ColumnUnit::UTF8_CODEPOINTS;
        opts.mode = HighlightMode::EXACT;
        ana.queryHighlight(0, doc->lineCount(), res, opts);
        if (res.lines.size() != cpp_oracle.lines.size() || res.tokens != cpp_oracle.tokens) {
          failures.fetch_add(1, std::memory_order_relaxed);
        }

        // Also stress PDA stack interning concurrently with varying depths per thread.
        U8String varied = pda_code;
        if ((t + it) % 2 == 0) {
          varied = "{| " + varied + " |}\n";
        }
        auto pdoc = makeSharedPtr<Document>("t.pdas", varied);
        Analyzer pana(pda_syn, pdoc);
        HighlightResult pres;
        pana.queryHighlight(0, pdoc->lineCount(), pres, opts);
        if ((t + it) % 2 != 0) {
          if (pres.lines.size() != pda_oracle.lines.size() || pres.tokens != pda_oracle.tokens) {
            failures.fetch_add(1, std::memory_order_relaxed);
          }
        } else if (pres.lines.empty() || pres.spanCount() == 0) {
          failures.fetch_add(1, std::memory_order_relaxed);
        }
      }
    });
  }
  for (auto& th : workers) th.join();
  CHECK(failures.load() == 0);
}

TEST_CASE("Document handles multi-block splits, merges, empty reset, and all ColumnUnits") {
  // Build a 3500-line document spanning 4 chunks (kBlockMaxLines = 1024).
  U8String initial;
  initial.reserve(3500 * 16);
  for (int i = 0; i < 3500; ++i) {
    initial += "line_" + std::to_string(i);
    if (i + 1 < 3500) initial += '\n';
  }
  Document doc("big.txt", initial);
  REQUIRE(doc.lineCount() == 3500);
  CHECK(doc.lineText(0) == "line_0");
  CHECK(doc.lineText(1024) == "line_1024");
  CHECK(doc.lineText(3499) == "line_3499");

  // Insert 2500 lines at line 1500 -> triggers block split across multiple new blocks.
  U8String bulk_insert;
  for (int i = 0; i < 2500; ++i) {
    bulk_insert += "\nins_" + std::to_string(i);
  }
  LineEdit split_edit = doc.patch({{1500, 9}, {1500, 9}}, bulk_insert);
  CHECK(split_edit.start_line == 1500);
  CHECK(split_edit.old_end_line == 1500);
  CHECK(split_edit.new_end_line == 4000);
  REQUIRE(doc.lineCount() == 6000);
  CHECK(doc.lineText(1501) == "ins_0");
  CHECK(doc.lineText(4000) == "ins_2499");
  CHECK(doc.lineText(4001) == "line_1501");
  CHECK(doc.lineText(5999) == "line_3499");

  // Delete 3200 lines spanning across 4 blocks -> triggers intermediate block removal & merge.
  LineEdit del_edit = doc.remove({{900, 0}, {4100, 0}});
  CHECK(del_edit.start_line == 900);
  CHECK(del_edit.old_end_line == 4100);
  CHECK(del_edit.new_end_line == 900);
  REQUIRE(doc.lineCount() == 2800);
  CHECK(doc.lineText(899) == "line_899");
  CHECK(doc.lineText(900) == "line_1600");
  CHECK(doc.lineText(2799) == "line_3499");

  // Reset to empty document, then patch & append back to valid content.
  doc.setText("");
  CHECK(doc.lineCount() == 0);
  CHECK(doc.getText().empty());
  LineEdit from_empty = doc.patch({{0, 0}, {0, 0}}, "alpha\nbeta");
  CHECK(from_empty.new_end_line == 1);
  REQUIRE(doc.lineCount() == 2);
  doc.append("\ngamma");
  REQUIRE(doc.lineCount() == 3);
  CHECK(doc.getText() == "alpha\nbeta\ngamma");

  // ColumnUnit patch precision on CJK + 4-byte Emoji: "中😀a"
  // Bytes:      中[0..3) 😀[3..7) a[7..8)
  // Codepoints: 中[0..1) 😀[1..2) a[2..3)
  // UTF-16:     中[0..1) 😀[1..3) a[3..4)
  const U8String utf_line = "\xE4\xB8\xAD\xF0\x9F\x98\x80" "a";
  {
    Document d("u.txt", utf_line);
    d.patch({{0, 3}, {0, 7}}, "X", ColumnUnit::UTF8_BYTES);
    CHECK(d.lineText(0) == "\xE4\xB8\xAD" "Xa");
  }
  {
    Document d("u.txt", utf_line);
    d.patch({{0, 1}, {0, 2}}, "Y", ColumnUnit::UTF8_CODEPOINTS);
    CHECK(d.lineText(0) == "\xE4\xB8\xAD" "Ya");
  }
  {
    Document d("u.txt", utf_line);
    d.patch({{0, 1}, {0, 3}}, "Z", ColumnUnit::UTF16_CODE_UNITS);
    CHECK(d.lineText(0) == "\xE4\xB8\xAD" "Za");
  }
}

TEST_CASE("ChunkedStateTable multi-chunk edits, empty transition, and approximate-to-exact catch-up closure") {
  SharedPtr<Engine> engine = makeTestEngine();
  SharedPtr<const Syntax> cpp = engine->compileFile(SYNTAX_DIR "/cpp.json");
  REQUIRE(cpp != nullptr);

  auto src = makeSharedPtr<VecLineSource>();
  src->lines.reserve(6000);
  for (int i = 0; i < 6000; ++i) {
    src->lines.push_back("int v = 42;");
  }
  Analyzer ana(cpp, src);

  // Open an unclosed block comment at line 5, then jump directly to line 5500 in APPROXIMATE mode.
  src->lines[5] = "/* unclosed far above";
  HighlightResult approx_res;
  HighlightQueryOptions approx_opts;
  approx_opts.mode = HighlightMode::APPROXIMATE;
  ana.queryHighlight(5500, 10, approx_res, approx_opts);
  CHECK(approx_res.is_approximate);
  CHECK(approx_res.exact_frontier_line == 0);
  // Under approximation, line 5500 still looks like code (keyword "int" = 1).
  CHECK(styleAtColumn(approx_res, 0, 0) == 1);

  // Background catch-up in 2000-line slices reports state changes cleanly until exact frontier passes 5510.
  AdvanceResult s1 = ana.advanceHighlight(5999, Budget{2000, 0, 0, nullptr});
  CHECK(s1.status == AdvanceStatus::BUDGET_EXCEEDED);
  CHECK(s1.exact_frontier_line == 2000);
  CHECK(s1.has_state_change);
  CHECK(s1.changed_start_line == 5);

  AdvanceResult s2 = ana.advanceHighlight(5999, Budget{4000, 0, 0, nullptr});
  CHECK(s2.status == AdvanceStatus::COMPLETE);
  CHECK(s2.exact_frontier_line == 6000);

  // Re-query line 5500 -> now exact and colored purely as comment (style_id == 4)!
  HighlightResult exact_res;
  HighlightQueryOptions exact_opts;
  exact_opts.mode = HighlightMode::EXACT;
  ana.queryHighlight(5500, 10, exact_res, exact_opts);
  CHECK_FALSE(exact_res.is_approximate);
  CHECK(styleAtColumn(exact_res, 0, 0) == 4);

  // Delete lines 100..4500 spanning > 2 full 2048-line chunks, and close comment on line 10.
  src->lines.erase(src->lines.begin() + 100, src->lines.begin() + 4501);
  src->lines[10] = "*/ int ok = 1;";
  LineEdit batch[2] = {{100, 4500, 99}, {10, 10, 10}};
  ana.applyEdits(batch, 2, Budget{});
  AdvanceResult after_del = ana.advanceHighlight(src->lineCount());
  CHECK(after_del.status == AdvanceStatus::COMPLETE);
  CHECK(after_del.exact_frontier_line == src->lineCount());
  ana.queryHighlight(150, 1, exact_res, exact_opts);
  CHECK(styleAtColumn(exact_res, 0, 0) == 1); // restored back to keyword "int"

  // Clear entire document to 0 lines and verify clean empty queries + repopulation.
  const uint32_t old_last = src->lineCount() - 1;
  src->lines.clear();
  ana.applyEdit({0, old_last, 0}, Budget{});
  ana.queryHighlight(0, 10, exact_res, exact_opts);
  CHECK(exact_res.lines.empty());
  CHECK(exact_res.total_line_count == 0);

  src->lines = {"return 0;"};
  ana.applyEdit({0, 0, 0}, Budget{});
  ana.queryHighlight(0, 1, exact_res, exact_opts);
  REQUIRE(exact_res.lines.size() == 1);
  CHECK(styleAtColumn(exact_res, 0, 0) == 1);
}

TEST_CASE("Dyck B-Tree handles cross-leaf deletions, crossed brackets, deep RLE nesting, skip propagation, and budgets") {
  SharedPtr<Engine> engine = makeTestEngine();
  SharedPtr<const Syntax> cpp = engine->compileFile(SYNTAX_DIR "/cpp.json");
  REQUIRE(cpp != nullptr);

  SECTION("Crossed brackets, extra closes, and 10,000-deep RLE nesting") {
    BracketResult crossed = engine->analyzeBracketPairs("cpp", "([)]\n)))");
    REQUIRE(crossed.lines.size() == 2);
    REQUIRE(crossed.lines[0].tokens.size() == 4);
    CHECK(crossed.lines[0].tokens[0].state == BracketMatchState::MATCHED);   // '(' matched with ')'
    CHECK(crossed.lines[0].tokens[1].state == BracketMatchState::UNMATCHED); // '[' skipped by ')'
    CHECK(crossed.lines[0].tokens[2].state == BracketMatchState::MATCHED);   // ')' matched with '('
    CHECK(crossed.lines[0].tokens[3].state == BracketMatchState::UNMATCHED); // ']' unmatched
    REQUIRE(crossed.lines[1].tokens.size() == 3);
    for (const BracketToken& tok : crossed.lines[1].tokens) {
      CHECK(tok.state == BracketMatchState::UNMATCHED);
    }

    // 10,000 unclosed '(' across 200 lines followed by 1 closing ')' at EOF.
    auto src = makeSharedPtr<VecLineSource>();
    for (int i = 0; i < 200; ++i) {
      src->lines.emplace_back(50, '(');
    }
    src->lines.emplace_back(")");
    Analyzer ana(cpp, src);
    Range self_r, partner_r;
    REQUIRE(ana.findMatchingBracket(200, 0, self_r, partner_r));
    CHECK(partner_r.start.line == 199);
    CHECK(partner_r.start.column == 49);
  }

  SECTION("Cross-leaf deletion (>5 leaves) and multi-line comment skip propagation across leaves") {
    auto src = makeSharedPtr<VecLineSource>();
    src->lines.resize(1000, "  int x = 1;");
    src->lines[0] = "namespace top {";
    src->lines[250] = "  if (a) {";
    src->lines[260] = "  }";
    src->lines[999] = "}";

    Analyzer ana(cpp, src);
    REQUIRE(ana.advanceStructure(999).status == AdvanceStatus::COMPLETE);

    // Verify inner and outer brackets initially match.
    Range sr, pr;
    REQUIRE(ana.findMatchingBracket(250, 9, sr, pr));
    CHECK(pr.start.line == 260);
    REQUIRE(ana.findMatchingBracket(0, 14, sr, pr));
    CHECK(pr.start.line == 999);

    // Insert a multi-line comment spanning lines 10..300 (across 3 leaves) -> masks lines 250..260 brackets!
    src->lines[10] = "/* start comment";
    src->lines[300] = "end comment */";
    LineEdit cmt_edits[2] = {{10, 10, 10}, {300, 300, 300}};
    ana.applyEdits(cmt_edits, 2);

    BracketResult masked;
    ana.queryBracketPairs(250, 11, masked);
    CHECK(masked.lines[0].tokens.empty());
    CHECK(masked.lines[10].tokens.empty());
    // Outer brace still matches across the masked comment!
    REQUIRE(ana.findMatchingBracket(0, 14, sr, pr));
    CHECK(pr.start.line == 999);

    // Remove the comment -> brackets on lines 250..260 reappear!
    src->lines[10] = "  int x = 1;";
    src->lines[300] = "  int x = 1;";
    ana.applyEdits(cmt_edits, 2);
    REQUIRE(ana.findMatchingBracket(250, 9, sr, pr));
    CHECK(pr.start.line == 260);

    // Delete lines 100..699 (600 lines spanning 5 leaves) -> outer '}' shifts from 999 to 399!
    src->lines.erase(src->lines.begin() + 100, src->lines.begin() + 700);
    ana.applyEdit({100, 699, 99});
    REQUIRE(ana.findMatchingBracket(0, 14, sr, pr));
    CHECK(pr.start.line == 399);
    CHECK(pr.start.column == 0);

    // Non-adjacent edits across separate leaves followed by partial then full queries must never skip dirty leaves.
    src->lines[5] = "  if (x) {";
    src->lines[350] = "  }";
    LineEdit non_adj[2] = {{5, 5, 5}, {350, 350, 350}};
    ana.applyEdits(non_adj, 2);
    // Querying line 0 only advances Leaf 0; querying line 5 then walks right across valid leaves into dirty Leaf 2+.
    REQUIRE(ana.findMatchingBracket(5, 9, sr, pr));
    CHECK(pr.start.line == 350);
    REQUIRE(ana.findMatchingBracket(0, 14, sr, pr));
    CHECK(pr.start.line == 399);

    // Opening an unclosed comment on Leaf 0 of a fully-warmed tree must invalidate stale right-sibling skip states
    // even when findMatchingBracket(0, 14) is called directly without an upfront advanceStructure(EOF).
    src->lines[10] = "/* masks line 350 and line 399";
    ana.applyEdit({10, 10, 10});
    CHECK_FALSE(ana.findMatchingBracket(0, 14, sr, pr));
  }

  SECTION("advanceStructure supports immediate cancellation and line budgets") {
    auto src = makeSharedPtr<VecLineSource>();
    src->lines.resize(2000, "{ int a = 1; }");
    Analyzer ana(cpp, src);

    std::atomic<bool> cancel_flag {true};
    AdvanceResult c_res = ana.advanceStructure(1999, Budget{0, 0, 0, &cancel_flag});
    CHECK(c_res.status == AdvanceStatus::CANCELLED);
    CHECK(c_res.processed_lines == 0);

    AdvanceResult b_res = ana.advanceStructure(1999, Budget{256, 0, 0, nullptr});
    CHECK(b_res.status == AdvanceStatus::BUDGET_EXCEEDED);
    CHECK(b_res.exact_frontier_line >= 256);
    CHECK(b_res.exact_frontier_line < 2000);

    AdvanceResult done = ana.advanceStructure(1999);
    CHECK(done.status == AdvanceStatus::COMPLETE);
    CHECK(done.exact_frontier_line == 2000);
  }

  SECTION("Python indentStart checkpoints invalidate accurately after edits past line 256") {
    SharedPtr<const Syntax> py = engine->compileFile(SYNTAX_DIR "/python.json");
    REQUIRE(py != nullptr);
    U8String code = "def outer():\n";
    for (int i = 0; i < 600; ++i) {
      code += "    x = 1\n";
    }
    code += "done = True\n";
    auto doc = makeSharedPtr<Document>("big.py", code);
    auto ana = engine->createDocumentAnalyzer(doc);
    REQUIRE(ana != nullptr);

    // Warm up checkpoints past line 512.
    IndentGuideResult before = ana->analyzeIndentGuides({580, 22});
    REQUIRE(before.guide_lines.size() == 1);
    CHECK(before.guide_lines[0].column == 0);

    // Break out of `outer` at line 100 -> line 580 is no longer inside `outer`!
    LineEdit e = doc->patch({{100, 0}, {100, 9}}, "top_break = 0");
    ana->core().applyEdit(e);
    IndentGuideResult after = ana->analyzeIndentGuides({580, 22});

    // Compare against a fresh cold analyzer on the mutated document.
    auto fresh = engine->createDocumentAnalyzer(doc);
    IndentGuideResult oracle = fresh->analyzeIndentGuides({580, 22});
    CHECK(after.guide_lines == oracle.guide_lines);
    CHECK(after.line_states == oracle.line_states);
  }
}

TEST_CASE("JSON grammar edge primitives: onLineEndPop, >64 PDA depth cap, delimited innerState/skip flags, importSyntax with inlineStyle, and compile validation") {
  SharedPtr<Engine> engine = makeTestEngine();

  SECTION("onLineEndPop pops PDA stack at line end") {
    const U8String json = R"JSON({
  "name": "eolPopDemo",
  "fileSuffixes": [".epd"],
  "states": {
    "default": [
      { "pattern": "\\{\\|", "style": "punctuation", "push": "block" },
      { "pattern": "\\b(word)\\b", "style": "keyword" }
    ],
    "block": [
      { "pattern": "#", "style": "preprocessor", "push": "lineTag" },
      { "pattern": "\\|\\}", "style": "punctuation", "pop": 1 },
      { "pattern": "\\b(word)\\b", "style": "annotation" }
    ],
    "lineTag": [
      { "onLineEndPop": true },
      { "pattern": "[a-z]+", "style": "macro" }
    ]
  }
})JSON";
    REQUIRE_NOTHROW(engine->compileJson(json));
    HighlightResult res = engine->highlightText("eolPopDemo", "{| #tag\nword |} word");
    REQUIRE(res.lines.size() == 2);
    CHECK(styleAtColumn(res, 0, 4) == 12); // "tag" inside lineTag -> macro
    CHECK(styleAtColumn(res, 1, 0) == 9);  // "word" popped back to block -> annotation
    CHECK(styleAtColumn(res, 1, 8) == 1);  // "word" popped back to default -> keyword
  }

  SECTION("PDA nesting deeper than 64 frames caps safely without crashing") {
    REQUIRE_NOTHROW(engine->compileJson(makePdaNestedSyntax()));
    U8String deep;
    for (int i = 0; i < 80; ++i) deep += "{| ";
    deep += "inner";
    for (int i = 0; i < 80; ++i) deep += " |}";
    HighlightResult res = engine->highlightText("pdaStress", deep);
    REQUIRE(res.lines.size() == 1);
    CHECK(styleAtColumn(res, 0, 80 * 3) == 9); // annotation
  }

  SECTION("delimited innerState multi-line and skipInScope/skipInBracket false flags") {
    const U8String json = R"JSON({
  "name": "delimFlags",
  "fileSuffixes": [".df"],
  "delimited": [
    {
      "name": "tmpl", "kind": "string", "start": "`", "end": "`", "multiLine": true,
      "style": "string", "innerState": "tmplInner", "skipInScope": false, "skipInBracket": false
    }
  ],
  "states": {
    "default": [
      { "useDelimited": "tmpl" }
    ],
    "tmplInner": [
      { "pattern": "\\$[a-z]+", "style": "variable" }
    ]
  },
  "scopeRules": { "rules": [ { "kind": "delimiter", "start": "{", "end": "}" } ] },
  "bracketRules": { "pairs": [ { "start": "(", "end": ")" } ] }
})JSON";
    SharedPtr<const Syntax> syn = engine->compileJson(json);
    REQUIRE(syn != nullptr);
    SharedPtr<const SyntaxRule> internal_rule = SyntaxAccessor::constRule(syn);
    CHECK(internal_rule->scope_skip_rules.empty());
    CHECK(internal_rule->bracket_skip_rules.empty());

    HighlightResult hl = engine->highlightText("delimFlags", "`hello $name\nworld $end`");
    REQUIRE(hl.lines.size() == 2);
    CHECK(styleAtColumn(hl, 0, 1) == 2); // string
    CHECK(styleAtColumn(hl, 0, 7) == 7); // $name -> variable
    CHECK(styleAtColumn(hl, 1, 0) == 2); // world -> string
    CHECK(styleAtColumn(hl, 1, 6) == 7); // $end -> variable

    // Because skipInBracket == false, parens inside backtick string ARE matched as brackets.
    BracketResult br = engine->analyzeBracketPairs("delimFlags", "`(x)`");
    REQUIRE(br.lines.size() == 1);
    REQUIRE(br.lines[0].tokens.size() == 2);
    CHECK(br.lines[0].tokens[0].state == BracketMatchState::MATCHED);
  }

  SECTION("importSyntax imports child keywords, multi-line delimited, and inline styles with shifted IDs") {
    const U8String child_inline = R"JSON({
  "name": "childInline",
  "fileSuffixes": [".ci"],
  "styles": [
    { "name": "ckw", "foreground": "#FF112233", "tags": ["bold"] },
    { "name": "ccmt", "foreground": "#FF445566", "tags": ["italic"] }
  ],
  "keywords": { "ckw": ["alpha"] },
  "delimited": [
    { "name": "cblk", "kind": "blockComment", "start": "/*", "end": "*/", "multiLine": true, "style": "ccmt" }
  ],
  "states": {
    "default": [
      { "useKeywords": "ckw" },
      { "useDelimited": "cblk" }
    ]
  }
})JSON";
    const U8String host_inline = R"JSON({
  "name": "hostInline",
  "fileSuffixes": [".hi"],
  "styles": [
    { "name": "hkw", "foreground": "#FFAA0000" }
  ],
  "states": {
    "default": [
      { "pattern": "\\bbeta\\b", "style": "hkw" },
      { "importSyntax": "childInline" }
    ]
  }
})JSON";
    REQUIRE_NOTHROW(engine->compileJson(child_inline, true));
    SharedPtr<const Syntax> host_syn = engine->compileJson(host_inline, true);
    REQUIRE(host_syn != nullptr);
    REQUIRE(host_syn->hasInlineStyles());

    HighlightResult res = engine->highlightText("hostInline", "beta alpha /* line1\nline2 */ beta");
    REQUIRE(res.lines.size() == 2);
    const Style s_beta = host_syn->palette().style(styleAtColumn(res, 0, 0));
    const Style s_alpha = host_syn->palette().style(styleAtColumn(res, 0, 5));
    const Style s_cmt_l2 = host_syn->palette().style(styleAtColumn(res, 1, 0));
    CHECK(s_beta.foreground == static_cast<int32_t>(0xFFAA0000));
    CHECK(s_alpha.foreground == static_cast<int32_t>(0xFF112233));
    CHECK(s_alpha.isBold());
    CHECK(s_cmt_l2.foreground == static_cast<int32_t>(0xFF445566));
    CHECK(s_cmt_l2.isItalic());
  }

  SECTION("Invalid JSON declarations for new primitives throw expected SyntaxCompileError codes") {
    auto expectErr = [&](const U8String& json, int expected_code) {
      try {
        engine->compileJson(json);
        FAIL("Expected SyntaxCompileError");
      } catch (const SyntaxCompileError& e) {
        CHECK(e.code() == expected_code);
      }
    };

    // Unknown useKeywords group
    expectErr(R"({"name":"e1","fileSuffix":".e1","states":{"default":[{"useKeywords":"nope"}]}})",
              SyntaxCompileError::ERR_JSON_PROPERTY_INVALID);
    // Unknown useDelimited rule
    expectErr(R"({"name":"e2","fileSuffix":".e2","states":{"default":[{"useDelimited":"nope"}]}})",
              SyntaxCompileError::ERR_JSON_PROPERTY_INVALID);
    // Delimited missing style
    expectErr(R"({"name":"e3","fileSuffix":".e3","delimited":[{"name":"d","start":"//"}],"states":{"default":[]}})",
              SyntaxCompileError::ERR_JSON_PROPERTY_MISSED);
    // push targeting unknown state
    expectErr(R"({"name":"e4","fileSuffix":".e4","states":{"default":[{"pattern":"a","style":"keyword","push":"missing"}]}})",
              SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND);
    // Both state and push on same rule
    expectErr(R"({"name":"e5","fileSuffix":".e5","states":{"default":[{"pattern":"a","style":"keyword","state":"s","push":"s"}],"s":[]}})",
              SyntaxCompileError::ERR_JSON_PROPERTY_INVALID);
    // Negative pop count
    expectErr(R"({"name":"e6","fileSuffix":".e6","states":{"default":[{"pattern":"a","style":"keyword","pop":-1}]}})",
              SyntaxCompileError::ERR_JSON_PROPERTY_INVALID);
    // Invalid onLineEndPop type
    expectErr(R"({"name":"e7","fileSuffix":".e7","states":{"default":[{"onLineEndPop":"yes"}]}})",
              SyntaxCompileError::ERR_JSON_PROPERTY_INVALID);
  }
}

TEST_CASE("Engine::analyzeLine, empty inputs, ReDoS retry limit, and full C ABI surface") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR "/cpp.json"));

  SECTION("Engine::analyzeLine matches multi-line highlightText state and tokens") {
    const List<U8String> lines = {
      "int a = 1; /* start",
      "still comment",
      "end */ return a;"
    };
    HighlightResult full = engine->highlightText("cpp", lines[0] + "\n" + lines[1] + "\n" + lines[2]);
    REQUIRE(full.lines.size() == 3);

    uint32_t state = 0;
    List<Token> line_tokens;
    for (size_t i = 0; i < lines.size(); ++i) {
      line_tokens.clear();
      LineEntry entry = engine->analyzeLine("cpp", lines[i], state, line_tokens, ColumnUnit::UTF8_CODEPOINTS);
      state = entry.end_state;
      CHECK(entry.end_state == full.lines[i].end_state);
      auto expected = full.tokensOfLine(i);
      REQUIRE(line_tokens.size() == expected.size());
      for (size_t k = 0; k < line_tokens.size(); ++k) {
        CHECK(line_tokens[k] == expected[k]);
      }
    }

    // Empty text and unknown syntax safely return empty results.
    CHECK(engine->highlightText("cpp", "").lines.empty());
    CHECK(engine->highlightText("does_not_exist", "int x;").lines.empty());
  }

  SECTION("ReDoS backtracking pattern is bounded by regex_retry_limit") {
    const U8String evil_json = R"JSON({
  "name": "evilReDoS",
  "fileSuffix": ".redos",
  "states": {
    "default": [
      { "pattern": "(a+)+b", "style": "keyword" }
    ]
  }
})JSON";
    REQUIRE_NOTHROW(engine->compileJson(evil_json));
    U8String pathological(36, 'a');
    pathological += 'X';

    AnalyzerConfig cfg;
    cfg.regex_retry_limit = 5000;
    auto t0 = std::chrono::steady_clock::now();
    HighlightResult res = engine->highlightText("evilReDoS", pathological, ColumnUnit::UTF8_BYTES, cfg);
    auto t1 = std::chrono::steady_clock::now();
    double ms = std::chrono::duration<double, std::milli>(t1 - t0).count();
    CHECK(res.lines.size() == 1);
    CHECK(res.tokens.empty());
    CHECK(ms < 100.0);
  }

  SECTION("C ABI negative paths, macros, inline palette ARGB/flags, set_text, advance_structure, and max_bytes budget") {
    // Null handle guards
    CHECK(sl_engine_define_macro(nullptr, "X") == SL_ERR_INVALID_HANDLE);
    CHECK(sl_engine_undefine_macro(nullptr, "X") == SL_ERR_INVALID_HANDLE);
    CHECK(sl_engine_register_style(nullptr, "kw", 1) == SL_ERR_INVALID_HANDLE);
    CHECK(sl_engine_style_name(nullptr, 1) == nullptr);
    CHECK(sl_document_set_text(nullptr, "a", 1) == SL_ERR_INVALID_HANDLE);
    CHECK(sl_document_line_count(nullptr) == 0);
    CHECK(sl_analyzer_advance_structure(nullptr, 10, nullptr, nullptr) == SL_ERR_INVALID_HANDLE);

    sl_engine_t ce = sl_engine_create();
    REQUIRE(ce != nullptr);
    CHECK(sl_engine_register_style(ce, nullptr, 1) == SL_ERR_INVALID_ARG);
    CHECK(sl_engine_compile_json(ce, nullptr, false, nullptr) == SL_ERR_INVALID_ARG);
    CHECK(sl_engine_get_palette(ce, "missing", nullptr, 0, nullptr, nullptr) == SL_ERR_SYNTAX_NOT_FOUND);

    sl_highlight_out_t empty_out {};
    CHECK(sl_engine_highlight_text(ce, "missing", "abc", 3, SL_COL_UTF8_BYTES, &empty_out) == SL_ERR_SYNTAX_NOT_FOUND);

    // Inline style palette ARGB & flags verification over C ABI
    const char* inline_json = R"JSON({
      "name": "cInline",
      "fileSuffix": ".cin",
      "styles": [
        { "name": "k", "foreground": "#FF123456", "background": "#FF654321", "tags": ["bold", "italic", "strikethrough"] }
      ],
      "states": { "default": [ { "pattern": "\\bhi\\b", "style": "k" } ] }
    })JSON";
    REQUIRE(sl_engine_compile_json(ce, inline_json, true, nullptr) == SL_OK);
    uint32_t pcount = 0;
    bool has_in = false;
    REQUIRE(sl_engine_get_palette(ce, "cInline", nullptr, 0, &pcount, &has_in) == SL_OK);
    CHECK(has_in);
    REQUIRE(pcount >= 2);
    List<sl_style_t> styles(pcount);
    CHECK(sl_engine_get_palette(ce, "cInline", styles.data(), 1, &pcount, &has_in) == SL_ERR_BUFFER_TOO_SMALL);
    REQUIRE(sl_engine_get_palette(ce, "cInline", styles.data(), pcount, &pcount, &has_in) == SL_OK);
    CHECK(styles[1].foreground == static_cast<int32_t>(0xFF123456));
    CHECK(styles[1].background == static_cast<int32_t>(0xFF654321));
    CHECK(styles[1].flags == (SL_STYLE_BOLD | SL_STYLE_ITALIC | SL_STYLE_STRIKETHROUGH));

    // Macro define / undefine controlling #ifdef importSyntax over C ABI
    const char* src_j = R"({"name":"cmSrc","fileSuffix":".cms","states":{"default":[{"pattern":"\\bfoo\\b","style":"keyword"}]}})";
    const char* host_j = R"({"name":"cmHost","fileSuffix":".cmh","states":{"default":[{"importSyntax":"cmSrc","#ifdef":"EN"}]}})";
    REQUIRE(sl_engine_register_style(ce, "keyword", 1) == SL_OK);
    REQUIRE(sl_engine_compile_json(ce, src_j, false, nullptr) == SL_OK);
    REQUIRE(sl_engine_define_macro(ce, "EN") == SL_OK);
    REQUIRE(sl_engine_compile_json(ce, host_j, false, nullptr) == SL_OK);

    List<sl_line_entry_t> lb(8);
    List<sl_token_t> tb(32);
    sl_highlight_out_t hout {};
    hout.lines = lb.data();
    hout.lines_capacity = static_cast<uint32_t>(lb.size());
    hout.tokens = tb.data();
    hout.tokens_capacity = static_cast<uint32_t>(tb.size());
    REQUIRE(sl_engine_highlight_text(ce, "cmHost", "foo", 3, SL_COL_UTF8_BYTES, &hout) == SL_OK);
    CHECK(hout.tokens_count == 1);

    // Undefine macro and recompile host -> foo no longer matched
    REQUIRE(sl_engine_undefine_macro(ce, "EN") == SL_OK);
    REQUIRE(sl_engine_compile_json(ce, host_j, false, nullptr) == SL_OK);
    REQUIRE(sl_engine_highlight_text(ce, "cmHost", "foo", 3, SL_COL_UTF8_BYTES, &hout) == SL_OK);
    CHECK(hout.tokens_count == 0);

    // sl_document_set_text + sl_analyzer_advance_structure + max_bytes budget
    REQUIRE(sl_engine_compile_file(ce, SYNTAX_DIR "/cpp.json", false, nullptr) == SL_OK);
    U8String many_lines;
    for (int i = 0; i < 400; ++i) many_lines += "{\n  int x = 123456789;\n}\n";
    sl_document_t doc = sl_document_create("x.cpp", "int a;", 6);
    REQUIRE(sl_document_set_text(doc, many_lines.data(), many_lines.size()) == SL_OK);
    CHECK(sl_document_line_count(doc) == 1201);

    sl_analyzer_t ana = sl_analyzer_create_for_document(ce, nullptr, doc, nullptr);
    REQUIRE(ana != nullptr);

    sl_budget_t byte_budget {0, 200, 0, nullptr};
    sl_advance_result_t adv {};
    REQUIRE(sl_analyzer_advance_highlight(ana, 1200, &byte_budget, &adv) == SL_OK);
    CHECK(adv.status == SL_ADVANCE_BUDGET_EXCEEDED);
    CHECK(adv.processed_lines > 0);
    CHECK(adv.processed_lines < 1200);

    sl_budget_t struct_budget {128, 0, 0, nullptr};
    REQUIRE(sl_analyzer_advance_structure(ana, 1200, &struct_budget, &adv) == SL_OK);
    CHECK(adv.status == SL_ADVANCE_BUDGET_EXCEEDED);
    REQUIRE(sl_analyzer_advance_structure(ana, 1200, nullptr, &adv) == SL_OK);
    CHECK(adv.status == SL_ADVANCE_COMPLETE);

    sl_analyzer_destroy(ana);
    sl_document_destroy(doc);
    sl_engine_destroy(ce);
  }
}
