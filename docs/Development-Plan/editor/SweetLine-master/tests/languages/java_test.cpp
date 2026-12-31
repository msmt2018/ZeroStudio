#include <catch2/catch_amalgamated.hpp>
#include "sweetline/sweetline.h"
#include "sweetline/util.h"
#include "../test_helpers.h"

using namespace NS_SWEETLINE;
using namespace NS_SWEETLINE_TEST;

namespace {
  static const char* kJavaSyntaxPath = SYNTAX_DIR"/java.json";
  static const char* kJavaExampleFilePath = TESTS_DIR"/files/example.java";
}

TEST_CASE("Java sample has indent guides") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kJavaSyntaxPath));
  U8String code_txt = FileUtil::readString(kJavaExampleFilePath);
  REQUIRE_FALSE(code_txt.empty());
  SharedPtr<Document> document = makeSharedPtr<Document>("example.java", code_txt);
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);
  IndentGuideResult res = analyzer->analyzeIndentGuides();
  REQUIRE_FALSE(res.guide_lines.empty());
  REQUIRE(res.line_states.size() == document->lineCount());
}

TEST_CASE("Highlight example.java") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kJavaSyntaxPath));
  U8String code_txt = FileUtil::readString(kJavaExampleFilePath);
  REQUIRE_FALSE(code_txt.empty());
  SharedPtr<Document> document = makeSharedPtr<Document>("example.java", code_txt);
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);
  HighlightResult highlight = analyzer->analyze();
  REQUIRE(highlight.lines.size() == document->lineCount());
  REQUIRE(highlight.spanCount() > 0);
}

TEST_CASE("URL inside string and comment gets dedicated style") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kJavaSyntaxPath));

  HighlightResult highlight = engine->highlightText("java",
    "String site = \"Visit https://example.com/docs?q=1\";\n"
    "// mirror http://mirror.example.org/path");
  REQUIRE(highlight.lines.size() == 2);

  constexpr int32_t kUrl = 16;
  CHECK(styleAtColumn(highlight, 0, 21) == kUrl);
  CHECK(styleAtColumn(highlight, 1, 10) == kUrl);
}

TEST_CASE("Highlight example.java Benchmark") {
  SharedPtr<Engine> engine = makeTestEngine();
  engine->compileFile(kJavaSyntaxPath);
  U8String code_txt = FileUtil::readString(kJavaExampleFilePath);
  SharedPtr<Document> document = makeSharedPtr<Document>("example.java", code_txt);
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  BENCHMARK("Highlight Test.java Performance") {
    return analyzer->analyze().spanCount();
  };
}

TEST_CASE("Visible range example.java Benchmarks") {
  SharedPtr<Engine> engine = makeTestEngine();
  engine->compileFile(kJavaSyntaxPath);
  U8String code_txt = FileUtil::readString(kJavaExampleFilePath);
  REQUIRE_FALSE(code_txt.empty());
  const LineRange visible_range = {0, 80};
  const Range insert_range = {{0, 0}, {0, 0}};
  const U8String inserted_text = "// inserted\n";

  BENCHMARK_ADVANCED("AnalyzeRange example.java Performance")(Catch::Benchmark::Chronometer meter) {
    meter.measure([&] {
      SharedPtr<Document> doc = makeSharedPtr<Document>("example.java", code_txt);
      UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(doc);
      return analyzer->analyzeRange(visible_range).spanCount();
    });
  };

  BENCHMARK_ADVANCED("PatchAndAnalyzeRange example.java Performance")(Catch::Benchmark::Chronometer meter) {
    meter.measure([&] {
      SharedPtr<Document> doc = makeSharedPtr<Document>("example.java", code_txt);
      UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(doc);
      return analyzer->patchAndAnalyzeRange(insert_range, inserted_text, visible_range).spanCount();
    });
  };

  BENCHMARK_ADVANCED("PatchAndAnalyze example.java Performance")(Catch::Benchmark::Chronometer meter) {
    meter.measure([&] {
      SharedPtr<Document> doc = makeSharedPtr<Document>("example.java", code_txt);
      UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(doc);
      analyzer->analyze();
      return analyzer->patchAndAnalyze(insert_range, inserted_text).spanCount();
    });
  };
}

TEST_CASE("Analyze Java comment transitions incrementally") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kJavaSyntaxPath));
  const U8String code_txt =
    "class Main {\n"
    "  int value = 1;\n"
    "  int other = 2;\n"
    "  int third = 3;\n"
    "}\n";
  SharedPtr<Document> document = makeSharedPtr<Document>("Main.java", code_txt);
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);
  HighlightResult highlight = analyzer->analyze();
  REQUIRE(highlight.lines.size() >= 5);

  HighlightResult updated = analyzer->patchAndAnalyze({{1, 16}, {1, 16}}, "//aaa");
  REQUIRE_FALSE(updated.tokensOfLine(1).empty());
  REQUIRE(updated.tokensOfLine(1)[updated.tokensOfLine(1).size() - 1].style_id == 4);

  updated = analyzer->patchAndAnalyze({{2, 2}, {2, 2}}, "/*");
  REQUIRE(updated.tokensOfLine(2)[updated.tokensOfLine(2).size() - 1].style_id == 4);
  REQUIRE(updated.tokensOfLine(3)[updated.tokensOfLine(3).size() - 1].style_id == 4);
  REQUIRE(updated.tokensOfLine(4)[updated.tokensOfLine(4).size() - 1].style_id == 4);

  updated = analyzer->patchAndAnalyze({{3, 16}, {3, 16}}, "*/");
  REQUIRE(updated.tokensOfLine(3)[updated.tokensOfLine(3).size() - 1].style_id == 4);
  REQUIRE(updated.tokensOfLine(4)[0].style_id == 8);
}

TEST_CASE("DocumentAnalyzer handles EOF append and empty-document insert") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kJavaSyntaxPath));

  SECTION("append at EOF on non-empty document") {
    SharedPtr<Document> document = makeSharedPtr<Document>("Main.java", "class Main {}");
    UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
    REQUIRE(analyzer != nullptr);
    REQUIRE(analyzer->analyze().lines.size() == 1);

    HighlightResult appended = analyzer->patchAndAnalyze({{0, 13}, {0, 13}}, "\n// tail");
    REQUIRE(appended.lines.size() == 2);
    REQUIRE(analyzer->document().getText() == "class Main {}\n// tail");

    HighlightResult trimmed = analyzer->patchAndAnalyze({{1, 2}, {1, 7}}, "");
    REQUIRE(trimmed.lines.size() == 2);
    REQUIRE(analyzer->document().getText() == "class Main {}\n//");
  }

  SECTION("insert into empty document") {
    SharedPtr<Document> document = makeSharedPtr<Document>("Empty.java", "");
    UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
    REQUIRE(analyzer != nullptr);

    HighlightResult updated = analyzer->patchAndAnalyze({{0, 0}, {0, 0}}, "class Empty {}");
    REQUIRE(updated.lines.size() == 1);
    REQUIRE(analyzer->document().getText() == "class Empty {}");
    REQUIRE(analyzer->document().lineCount() == 1);
  }
}

TEST_CASE("Analyze incremental in visible line range") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kJavaSyntaxPath));
  U8String code_txt = FileUtil::readString(kJavaExampleFilePath);
  REQUIRE_FALSE(code_txt.empty());

  auto doc1 = makeSharedPtr<Document>("Main.java", code_txt);
  auto doc2 = makeSharedPtr<Document>("Main2.java", code_txt);
  auto doc3 = makeSharedPtr<Document>("Main3.java", code_txt);
  auto doc4 = makeSharedPtr<Document>("Main4.java", code_txt);
  auto analyzer1 = engine->createDocumentAnalyzer(doc1);
  auto analyzer2 = engine->createDocumentAnalyzer(doc2);
  auto analyzer3 = engine->createDocumentAnalyzer(doc3);
  auto analyzer4 = engine->createDocumentAnalyzer(doc4);
  REQUIRE(analyzer1 != nullptr);
  REQUIRE(analyzer2 != nullptr);
  REQUIRE(analyzer3 != nullptr);
  REQUIRE(analyzer4 != nullptr);

  HighlightResult initial = analyzer1->analyze();
  HighlightResult initial2 = analyzer2->analyze();
  REQUIRE(initial.lines.size() == doc1->lineCount());
  REQUIRE(initial2.lines.size() == doc2->lineCount());

  LineRange visible_range = {1, 6};
  HighlightResult initial_slice = analyzer1->analyzeRange(visible_range);
  REQUIRE(initial_slice.start_line == visible_range.start_line);
  REQUIRE(initial_slice.total_line_count == doc1->lineCount());
  REQUIRE(initial_slice.lines.size() == visible_range.line_count);
  for (size_t i = 0; i < initial_slice.lines.size(); ++i) {
    CHECK(lineTokensEqual(initial_slice, i, initial, initial_slice.start_line + i));
  }

  // Cold range query matches full document analysis identically.
  HighlightResult cold_range_slice = analyzer3->analyzeRange(visible_range);
  REQUIRE(cold_range_slice.start_line == visible_range.start_line);
  REQUIRE(cold_range_slice.total_line_count == doc3->lineCount());
  REQUIRE(cold_range_slice.lines.size() == visible_range.line_count);
  for (size_t i = 0; i < cold_range_slice.lines.size(); ++i) {
    CHECK(lineTokensEqual(cold_range_slice, i, initial, cold_range_slice.start_line + i));
  }

  // Incremental range patch matches full incremental patch identically.
  Range range = {{0, 0}, {0, 0}};
  HighlightResult slice = analyzer1->patchAndAnalyzeRange(range, "// inserted\n", visible_range);
  HighlightResult full = analyzer2->patchAndAnalyze(range, "// inserted\n");
  REQUIRE(slice.start_line == visible_range.start_line);
  REQUIRE(slice.total_line_count == doc1->lineCount());
  REQUIRE(slice.lines.size() == visible_range.line_count);
  for (size_t i = 0; i < slice.lines.size(); ++i) {
    CHECK(lineTokensEqual(slice, i, full, slice.start_line + i));
  }

  HighlightResult cold_incremental_slice = analyzer4->patchAndAnalyzeRange(range, "// inserted\n", visible_range);
  REQUIRE(cold_incremental_slice.start_line == visible_range.start_line);
  REQUIRE(cold_incremental_slice.total_line_count == doc4->lineCount());
  REQUIRE(cold_incremental_slice.lines.size() == visible_range.line_count);
  for (size_t i = 0; i < cold_incremental_slice.lines.size(); ++i) {
    CHECK(lineTokensEqual(cold_incremental_slice, i, full, cold_incremental_slice.start_line + i));
  }

  LineRange out_of_bound_range = {static_cast<uint32_t>(full.lines.size() + 10), 5};
  HighlightResult empty_slice = analyzer1->patchAndAnalyzeRange(range, "", out_of_bound_range);
  CHECK(empty_slice.start_line == empty_slice.total_line_count);
  CHECK(empty_slice.lines.empty());
}
