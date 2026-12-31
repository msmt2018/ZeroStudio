#include <catch2/catch_amalgamated.hpp>
#include "sweetline/sweetline.h"
#include "test_helpers.h"

using namespace NS_SWEETLINE;
using namespace NS_SWEETLINE_TEST;

namespace {
  U8String makeBraceScopeSyntax(const U8String& name, const U8String& suffix) {
    return R"({
  "name": ")" + name + R"(",
  "fileSuffixes": [")" + suffix + R"("],
  "states": {
    "default": [
      { "pattern": "[{}]", "style": "punctuation" }
    ]
  },
  "scopeRules": {
    "skips": [],
    "rules": [
      { "kind": "delimiter", "start": "{", "end": "}" }
    ]
  }
})";
  }

  U8String makeIndentOnlySyntax(const U8String& name, const U8String& suffix) {
    return R"({
  "name": ")" + name + R"(",
  "fileSuffixes": [")" + suffix + R"("],
  "states": {
    "default": [
      { "pattern": "[^\\n]+", "style": "keyword" }
    ]
  }
})";
  }
}

TEST_CASE("ScopeRules ignores markers in string/comment without highlight") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "toy",
  "fileSuffixes": [".toy"],
  "states": {
    "default": [
      { "pattern": "//[^\\n]*", "style": "comment" },
      { "pattern": "\"(?:[^\"\\\\]|\\\\.)*\"", "style": "string" },
      { "pattern": "[{}]", "style": "punctuation" }
    ]
  },
  "scopeRules": {
    "skips": [
      { "kind": "lineComment", "start": "//" },
      { "kind": "string", "start": "\"", "end": "\"", "escape": "\\" }
    ],
    "rules": [
      { "kind": "delimiter", "start": "{", "end": "}" }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(syntax));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.toy", "{\n  \"}\" // comment {\n}");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);

  const IndentGuideLine& guide = result.guide_lines[0];
  CHECK(guide.start_line == 0);
  CHECK(guide.end_line == 2);
  CHECK(guide.nesting_level == 0);
  CHECK(guide.scope_rule_id == 0);
}

TEST_CASE("ScopeRules closes innermost block when end token is shared") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "luaLike",
  "fileSuffixes": [".ll"],
  "states": {
    "default": [
      { "pattern": "\\b(function|then|else|end)\\b", "style": "keyword" }
    ]
  },
  "scopeRules": {
    "skips": [],
    "rules": [
      { "kind": "word", "start": "function", "end": "end" },
      { "kind": "word", "start": "then", "end": "end", "branches": ["else"] }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(syntax));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.ll", "function\n  then\n  else\n  end\nend");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 2);

  const IndentGuideLine* outer = nullptr;
  const IndentGuideLine* inner = nullptr;
  for (const IndentGuideLine& line : result.guide_lines) {
    if (line.start_line == 0) outer = &line;
    else if (line.start_line == 1) inner = &line;
  }
  REQUIRE(outer != nullptr);
  REQUIRE(inner != nullptr);

  CHECK(outer->end_line == 4);
  CHECK(outer->nesting_level == 0);
  CHECK(inner->end_line == 3);
  CHECK(inner->nesting_level == 1);
  REQUIRE(inner->branches.size() == 1);
  CHECK(inner->branches[0].line == 2);
}

TEST_CASE("ScopeRules keeps nesting level for unclosed blocks at EOF") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeBraceScopeSyntax("brace", ".br")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.br", "{\n  {");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 2);

  bool has_level0 = false;
  bool has_level1 = false;
  for (const IndentGuideLine& line : result.guide_lines) {
    if (line.nesting_level == 0) has_level0 = true;
    if (line.nesting_level == 1) has_level1 = true;
    CHECK(line.end_line == 1);
  }
  CHECK(has_level0);
  CHECK(has_level1);
}

TEST_CASE("ScopeRules guide column starts at opening line indentation") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeBraceScopeSyntax("braceCol", ".bc")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.bc", "if (ok) {\n    run();");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].column == 0);
}

TEST_CASE("ScopeRules guide column uses character indentation for tabs") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeBraceScopeSyntax("braceTabCol", ".btc")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.btc", "\tif (ok) {\n\t\twork();");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].column == 1);
}

TEST_CASE("ScopeRules visible end can move guide left of opening indentation") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeBraceScopeSyntax("braceEndCol", ".bec")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.bec", "    if (ok) {\n        run();\n}");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].column == 0);
  CHECK(result.guide_lines[0].end_line == 2);
}

TEST_CASE("ScopeRules invisible end does not affect visible guide column") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeBraceScopeSyntax("braceStableCol", ".bsc")));
  U8String text = "    if (ok) {\n";
  for (int32_t line = 0; line < 130; ++line) {
    text += "        run();\n";
  }
  text += "}";
  SharedPtr<Document> document = makeSharedPtr<Document>("example.bsc", text);
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult shorter = analyzer->analyzeIndentGuides({0, 3});
  IndentGuideResult longer = analyzer->analyzeIndentGuides({0, 4});
  REQUIRE(shorter.guide_lines.size() == 1);
  REQUIRE(longer.guide_lines.size() == 1);
  CHECK(shorter.guide_lines[0].column == 4);
  CHECK(longer.guide_lines[0].column == 4);
  CHECK(shorter.guide_lines[0].continues_after);
  CHECK(longer.guide_lines[0].continues_after);
}

TEST_CASE("Word scope guide column uses opening line indentation") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "wordColumn",
  "fileSuffixes": [".wc"],
  "states": {
    "default": [
      { "pattern": "\\b(if|then|end)\\b", "style": "keyword" }
    ]
  },
  "scopeRules": {
    "skips": [],
    "rules": [
      { "kind": "word", "start": "then", "end": "end" }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(syntax));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.wc", "if ready then\n    work()");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].column == 0);
}

TEST_CASE("ScopeRules indentStart uses parent indent column") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "indentStartColumn",
  "fileSuffixes": [".isc"],
  "states": {
    "default": [
      { "pattern": "[:]", "style": "punctuation" },
      { "pattern": "[^\\n]+", "style": "keyword" }
    ]
  },
  "scopeRules": {
    "skips": [],
    "rules": [
      { "kind": "indentStart", "start": ":" }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(syntax));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.isc", "if ok:\n    run()\nend");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].column == 0);
  CHECK(result.guide_lines[0].start_line == 0);
  CHECK(result.guide_lines[0].end_line == 2);
}

TEST_CASE("ScopeRules indentStart word tokens require word boundaries") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "wordIndentStart",
  "fileSuffixes": [".wis"],
  "states": {
    "default": [
      { "pattern": "[^\\n]+", "style": "keyword" }
    ]
  },
  "scopeRules": {
    "skips": [],
    "rules": [
      { "kind": "indentStart", "start": "do" }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(syntax));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.wis", "todo\n    ignored\ndo\n    child\nnext");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].column == 0);
  CHECK(result.guide_lines[0].start_line == 2);
  CHECK(result.guide_lines[0].end_line == 4);
}

TEST_CASE("Indentation fallback anchors guides to previous nonblank line") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeIndentOnlySyntax("indentOnly", ".io")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.io", "event\n    first\n    second\ndone");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);

  const IndentGuideLine& guide = result.guide_lines[0];
  CHECK(guide.column == 0);
  CHECK(guide.start_line == 0);
  CHECK(guide.end_line == 3);
  CHECK(guide.start_line + 1 == 1);
  CHECK(guide.end_line - 1 == 2);
  CHECK(guide.scope_rule_id == -1);
}

TEST_CASE("Indentation fallback uses parent indent columns") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeIndentOnlySyntax("indentColumns", ".ic")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.ic", "root\n  child\n      grand\n  sibling\ndone");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 2);

  const IndentGuideLine* outer = findGuideByColumn(result, 0);
  const IndentGuideLine* inner = findGuideByColumn(result, 2);
  REQUIRE(outer != nullptr);
  REQUIRE(inner != nullptr);
  CHECK(outer->start_line == 0);
  CHECK(outer->end_line == 4);
  CHECK(inner->start_line == 1);
  CHECK(inner->end_line == 3);
}

TEST_CASE("Indentation fallback reports parent columns for tabs") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeIndentOnlySyntax("indentTabs", ".it")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.it", "root\n\tchild\n\t\tgrand\n\tchild2\ndone");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 2);

  const IndentGuideLine* outer = findGuideByColumn(result, 0);
  const IndentGuideLine* inner = findGuideByColumn(result, 1);
  REQUIRE(outer != nullptr);
  REQUIRE(inner != nullptr);
  CHECK(outer->start_line == 0);
  CHECK(outer->end_line == 4);
  CHECK(inner->start_line == 1);
  CHECK(inner->end_line == 3);
}

TEST_CASE("Indentation fallback keeps guides through blank lines") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeIndentOnlySyntax("indentBlank", ".ib")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.ib", "root\n\n    child\n\nnext");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides();
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].start_line == 0);
  CHECK(result.guide_lines[0].end_line == 4);
}

TEST_CASE("Indentation fallback reports continuation for visible slices") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeIndentOnlySyntax("indentVisible", ".iv")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.iv", "root\n    child1\n    child2\ndone");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides({1, 1});
  CHECK(result.start_line == 1);
  CHECK(result.total_line_count == 4);
  REQUIRE(result.line_states.size() == 1);
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].column == 0);
  CHECK(result.guide_lines[0].start_line == 1);
  CHECK(result.guide_lines[0].end_line == 1);
  CHECK(result.guide_lines[0].continues_before);
  CHECK(result.guide_lines[0].continues_after);
}

TEST_CASE("One-shot indent guides are independent from highlight analysis") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeBraceScopeSyntax("braceText", ".bt")));

  const U8String text = "{\n    x\n}";
  IndentGuideResult before = engine->analyzeIndentGuides("braceText", text);
  REQUIRE(before.guide_lines.size() == 1);

  HighlightResult hl = engine->highlightText("braceText", text);
  REQUIRE(hl.lines.size() == 3);

  IndentGuideResult after = engine->analyzeIndentGuides("braceText", text);
  CHECK(after.guide_lines == before.guide_lines);
  CHECK(after.line_states == before.line_states);
  CHECK(after.guide_lines[0].start_line == 0);
  CHECK(after.guide_lines[0].end_line == 2);
  CHECK(after.guide_lines[0].column == 0);
  CHECK(after.guide_lines[0].scope_rule_id == 0);
}

TEST_CASE("DocumentAnalyzer analyzes visible indent guides without highlight") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeBraceScopeSyntax("braceVisible", ".bv")));
  SharedPtr<Document> document = makeSharedPtr<Document>("example.bv", "{\n  a\n  b\n}");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  IndentGuideResult result = analyzer->analyzeIndentGuides({1, 2});
  CHECK(result.start_line == 1);
  CHECK(result.total_line_count == 4);
  REQUIRE(result.line_states.size() == 2);
  REQUIRE(result.guide_lines.size() == 1);
  CHECK(result.guide_lines[0].start_line == 1);
  CHECK(result.guide_lines[0].end_line == 2);
  CHECK(result.guide_lines[0].continues_before);
  CHECK(result.guide_lines[0].continues_after);
}
