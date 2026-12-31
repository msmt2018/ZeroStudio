#include <catch2/catch_amalgamated.hpp>
#include "sweetline/c_sweetline.h"
#include "sweetline/sweetline.h"
#include "test_helpers.h"

using namespace NS_SWEETLINE;
using namespace NS_SWEETLINE_TEST;

namespace {
  U8String makeBracketSyntax() {
    return R"JSON({
  "name": "bracketToy",
  "fileSuffixes": [".bt"],
  "states": {
    "default": [
      { "pattern": "//[^\\n]*", "style": "comment" },
      { "pattern": "\"(?:[^\"\\\\]|\\\\.)*\"", "style": "string" },
      { "pattern": "[()\\[\\]{}]", "style": "punctuation" }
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

  U8String makeMultiCharBracketSyntax() {
    return R"JSON({
  "name": "multiCharBracketToy",
  "fileSuffixes": [".mcbt"],
  "states": {
    "default": [
      { "pattern": ".", "style": "text" }
    ]
  },
  "bracketRules": {
    "pairs": [
      { "start": "<%", "end": "%>" },
      { "start": "<", "end": "%%>" },
      { "start": "a", "end": "xy" },
      { "start": "bbb", "end": "x" }
    ]
  }
})JSON";
  }

  SharedPtr<Engine> makeBracketEngine() {
    SharedPtr<Engine> engine = makeTestEngine();
    REQUIRE_NOTHROW(engine->compileJson(makeBracketSyntax()));
    return engine;
  }
}

TEST_CASE("BracketRules match nested pairs and inherit scope skips") {
  SharedPtr<Engine> engine = makeBracketEngine();

  BracketResult result = engine->analyzeBracketPairs("bracketToy",
    "{\n"
    "  \"[ignored]\" // )\n"
    "  [()]\n"
    "}");
  REQUIRE(result.lines.size() == 4);

  REQUIRE(result.lines[0].tokens.size() == 1);
  const BracketToken& open_brace = result.lines[0].tokens[0];
  CHECK(open_brace.kind == BracketKind::OPEN);
  CHECK(open_brace.state == BracketMatchState::MATCHED);
  CHECK(open_brace.partner_range.start.line == 3);
  CHECK(open_brace.partner_range.start.column == 0);

  CHECK(result.lines[1].tokens.empty());

  REQUIRE(result.lines[2].tokens.size() == 4);
  const BracketToken& open_square = result.lines[2].tokens[0];
  const BracketToken& open_paren = result.lines[2].tokens[1];
  const BracketToken& close_paren = result.lines[2].tokens[2];
  const BracketToken& close_square = result.lines[2].tokens[3];
  CHECK(open_square.range.start.column == 2);
  CHECK(open_square.partner_range.start.column == 5);
  CHECK(open_paren.range.start.column == 3);
  CHECK(open_paren.partner_range.start.column == 4);
  CHECK(close_paren.kind == BracketKind::CLOSE);
  CHECK(close_paren.partner_range.start.column == 3);
  CHECK(close_square.state == BracketMatchState::MATCHED);
  CHECK(close_square.partner_range.start.column == 2);
}

TEST_CASE("BracketRules sort opening and closing markers independently") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileJson(makeMultiCharBracketSyntax()));

  BracketResult open_result = engine->analyzeBracketPairs("multiCharBracketToy", "<%%>");
  REQUIRE(open_result.lines.size() == 1);
  REQUIRE(open_result.lines[0].tokens.size() == 2);
  CHECK(open_result.lines[0].tokens[0].range.start.column == 0);
  CHECK(open_result.lines[0].tokens[0].range.end.column == 2);
  CHECK(open_result.lines[0].tokens[0].state == BracketMatchState::MATCHED);
  CHECK(open_result.lines[0].tokens[1].range.start.column == 2);
  CHECK(open_result.lines[0].tokens[1].range.end.column == 4);
  CHECK(open_result.lines[0].tokens[1].state == BracketMatchState::MATCHED);

  BracketResult close_result = engine->analyzeBracketPairs("multiCharBracketToy", "axy");
  REQUIRE(close_result.lines.size() == 1);
  REQUIRE(close_result.lines[0].tokens.size() == 2);
  CHECK(close_result.lines[0].tokens[0].range.start.column == 0);
  CHECK(close_result.lines[0].tokens[0].state == BracketMatchState::MATCHED);
  CHECK(close_result.lines[0].tokens[1].range.start.column == 1);
  CHECK(close_result.lines[0].tokens[1].range.end.column == 3);
  CHECK(close_result.lines[0].tokens[1].state == BracketMatchState::MATCHED);
}

TEST_CASE("BracketRules line range can match partners outside the visible range") {
  SharedPtr<Engine> engine = makeBracketEngine();
  SharedPtr<Document> document = makeSharedPtr<Document>("example.bt", "{\n  [\n    call()\n  ]\n}");
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  BracketResult result = analyzer->analyzeBracketPairs({3, 1});
  CHECK(result.start_line == 3);
  CHECK(result.total_line_count == 5);
  REQUIRE(result.lines.size() == 1);
  REQUIRE(result.lines[0].tokens.size() == 1);

  const BracketToken& close_square = result.lines[0].tokens[0];
  CHECK(close_square.kind == BracketKind::CLOSE);
  CHECK(close_square.state == BracketMatchState::MATCHED);
  CHECK(close_square.range.start.line == 3);
  CHECK(close_square.range.start.column == 2);
  CHECK(close_square.partner_range.start.line == 1);
  CHECK(close_square.partner_range.start.column == 2);
}

TEST_CASE("BracketRules reports unmatched and budget-limited unknown open brackets") {
  SharedPtr<Engine> engine = makeBracketEngine();

  BracketResult full_result = engine->analyzeBracketPairs("bracketToy", "{\n  value");
  REQUIRE(full_result.lines.size() == 2);
  REQUIRE(full_result.lines[0].tokens.size() == 1);
  CHECK(full_result.lines[0].tokens[0].state == BracketMatchState::UNMATCHED);

  U8String long_text = "{\n";
  for (int i = 0; i < 160; ++i) {
    long_text += "  value\n";
  }
  SharedPtr<Document> document = makeSharedPtr<Document>("long.bt", long_text);
  UniquePtr<DocumentAnalyzer> doc_analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(doc_analyzer != nullptr);

  // With a 128-line budget, forward partner search stops after the first leaf -> UNKNOWN.
  Budget limited_budget;
  limited_budget.max_lines = 128;
  BracketResult limited_result = doc_analyzer->analyzeBracketPairs({0, 1}, ColumnUnit::UTF8_CODEPOINTS, limited_budget);
  REQUIRE(limited_result.lines.size() == 1);
  REQUIRE(limited_result.lines[0].tokens.size() == 1);
  CHECK(limited_result.lines[0].tokens[0].state == BracketMatchState::UNKNOWN);

  // With unlimited budget, Dyck B-Tree finishes scanning to EOF and confirms UNMATCHED.
  BracketResult exact_result = doc_analyzer->analyzeBracketPairs({0, 1});
  REQUIRE(exact_result.lines.size() == 1);
  REQUIRE(exact_result.lines[0].tokens.size() == 1);
  CHECK(exact_result.lines[0].tokens[0].state == BracketMatchState::UNMATCHED);
}

TEST_CASE("C API bracket pair buffer keeps documented field order") {
  sl_engine_t engine = sl_engine_create();
  REQUIRE(engine != nullptr);
  sl_error_info_t err {};
  REQUIRE(sl_engine_compile_json(engine, makeBracketSyntax().c_str(), false, &err) == SL_OK);

  sl_document_t doc = sl_document_create("example.bt", "()", 2);
  REQUIRE(doc != nullptr);
  sl_analyzer_t analyzer = sl_analyzer_create_for_document(engine, nullptr, doc, nullptr);
  REQUIRE(analyzer != nullptr);

  // First probe required length, then populate caller-owned buffer.
  sl_int_buffer_t buf {nullptr, 0, 0};
  CHECK(sl_analyzer_query_bracket_pairs(analyzer, 0, 1, SL_COL_UTF8_CODEPOINTS, nullptr, &buf)
        == SL_ERR_BUFFER_TOO_SMALL);
  REQUIRE(buf.length == 21); // 4 header + 1 token_count + 2 * 8 token fields

  List<int32_t> storage(buf.length);
  buf.data = storage.data();
  buf.capacity = static_cast<uint32_t>(storage.size());
  REQUIRE(sl_analyzer_query_bracket_pairs(analyzer, 0, 1, SL_COL_UTF8_CODEPOINTS, nullptr, &buf) == SL_OK);

  CHECK(storage[0] == 0); // start_line
  CHECK(storage[1] == 1); // total_line_count
  CHECK(storage[2] == 1); // visible_line_count
  CHECK(storage[3] == 8); // token_stride
  CHECK(storage[4] == 2); // token_count on line 0

  // Token 0: '(' at [0, 1), depth 0, OPEN(0), MATCHED(0), partner line 0 [1, 2)
  CHECK(storage[5] == 0);
  CHECK(storage[6] == 1);
  CHECK(storage[7] == 0);
  CHECK(storage[8] == 0);
  CHECK(storage[9] == 0);
  CHECK(storage[10] == 0);
  CHECK(storage[11] == 1);
  CHECK(storage[12] == 2);

  // Token 1: ')' at [1, 2), depth 0, CLOSE(1), MATCHED(0), partner line 0 [0, 1)
  CHECK(storage[13] == 1);
  CHECK(storage[14] == 2);
  CHECK(storage[15] == 0);
  CHECK(storage[16] == 1);
  CHECK(storage[17] == 0);
  CHECK(storage[18] == 0);
  CHECK(storage[19] == 0);
  CHECK(storage[20] == 1);

  sl_analyzer_destroy(analyzer);
  sl_document_destroy(doc);
  sl_engine_destroy(engine);
}
