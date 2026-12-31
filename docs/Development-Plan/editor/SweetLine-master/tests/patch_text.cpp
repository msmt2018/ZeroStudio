#include <catch2/catch_amalgamated.hpp>
#include "sweetline/document.h"

using namespace NS_SWEETLINE;

namespace {
  const char* kMultilineText = R"(
行1: 你好
行2: World
行3: 结束)";
}

TEST_CASE("Document patch, insert, and remove with UTF-8 codepoints") {
  Document document("test.txt", kMultilineText);
  REQUIRE(document.lineCount() == 4);
  REQUIRE(document.lineText(0).empty());
  REQUIRE(document.lineText(1) == "行1: 你好");
  REQUIRE(document.lineText(2) == "行2: World");
  REQUIRE(document.lineText(3) == "行3: 结束");

  // Single-line patch replaces "你好" with "您不好".
  LineEdit single_edit = document.patch({{1, 4}, {1, 6}}, "您不好");
  CHECK(single_edit.start_line == 1);
  CHECK(single_edit.old_end_line == 1);
  CHECK(single_edit.new_end_line == 1);
  REQUIRE(document.lineText(1) == "行1: 您不好");

  // Multi-line patch replaces "World\n行3" with "宇宙\n最后一行".
  LineEdit multi_edit = document.patch({{2, 4}, {3, 2}}, "宇宙\n最后一行");
  CHECK(multi_edit.start_line == 2);
  CHECK(multi_edit.old_end_line == 3);
  CHECK(multi_edit.new_end_line == 3);
  REQUIRE(document.lineCount() == 4);
  REQUIRE(document.lineText(2) == "行2: 宇宙");
  REQUIRE(document.lineText(3) == "最后一行: 结束");

  // Insert text within a line.
  document.insert({2, 1}, "=====");
  REQUIRE(document.lineText(2) == "行=====2: 宇宙");

  // Delete across lines.
  LineEdit remove_edit = document.remove({{1, 0}, {2, 9}});
  CHECK(remove_edit.start_line == 1);
  CHECK(remove_edit.old_end_line == 2);
  CHECK(remove_edit.new_end_line == 1);
  REQUIRE(document.lineCount() == 3);
  REQUIRE(document.lineText(0).empty());
  REQUIRE(document.lineText(1) == "宇宙");
  REQUIRE(document.lineText(2) == "最后一行: 结束");
}

TEST_CASE("Document append preserves line endings") {
  Document document("test.txt", "第一行");

  LineEdit edit = document.append("\n第二行");
  CHECK(edit.start_line == 0);
  CHECK(edit.old_end_line == 0);
  CHECK(edit.new_end_line == 1);
  REQUIRE(document.lineCount() == 2);
  REQUIRE(document.lineText(0) == "第一行");
  REQUIRE(document.lineEnding(0) == LineEnding::LF);
  REQUIRE(document.lineText(1) == "第二行");
  REQUIRE(document.lineEnding(1) == LineEnding::NONE);
  REQUIRE(document.getText() == "第一行\n第二行");
}

TEST_CASE("Document split preserves explicit line endings only") {
  Document single_line("test.txt", "abc");
  REQUIRE(single_line.lineCount() == 1);
  REQUIRE(single_line.lineEnding(0) == LineEnding::NONE);
  REQUIRE(single_line.getText() == "abc");

  Document lf_doc("test.txt", "a\nb");
  REQUIRE(lf_doc.lineCount() == 2);
  REQUIRE(lf_doc.lineEnding(0) == LineEnding::LF);
  REQUIRE(lf_doc.lineEnding(1) == LineEnding::NONE);
  REQUIRE(lf_doc.getText() == "a\nb");
}

TEST_CASE("Single-line patch preserves inserted newline endings") {
  Document document("test.txt", "hello world");

  LineEdit edit = document.patch({{0, 5}, {0, 5}}, "\n");
  CHECK(edit.start_line == 0);
  CHECK(edit.old_end_line == 0);
  CHECK(edit.new_end_line == 1);
  REQUIRE(document.lineCount() == 2);
  REQUIRE(document.lineText(0) == "hello");
  REQUIRE(document.lineEnding(0) == LineEnding::LF);
  REQUIRE(document.lineText(1) == " world");
  REQUIRE(document.lineEnding(1) == LineEnding::NONE);
  REQUIRE(document.getText() == "hello\n world");
}

TEST_CASE("Multi-line patch preserves merged line endings") {
  Document document("test.txt", "ab\ncd\nef");

  LineEdit delete_edit = document.patch({{0, 1}, {1, 1}}, "");
  CHECK(delete_edit.old_end_line == 1);
  CHECK(delete_edit.new_end_line == 0);
  REQUIRE(document.lineCount() == 2);
  REQUIRE(document.lineText(0) == "ad");
  REQUIRE(document.lineEnding(0) == LineEnding::LF);
  REQUIRE(document.lineText(1) == "ef");
  REQUIRE(document.lineEnding(1) == LineEnding::NONE);
  REQUIRE(document.getText() == "ad\nef");

  Document replace_doc("test.txt", "ab\ncd\nef");
  LineEdit replace_edit = replace_doc.patch({{0, 1}, {1, 1}}, "X\nY");
  CHECK(replace_edit.old_end_line == 1);
  CHECK(replace_edit.new_end_line == 1);
  REQUIRE(replace_doc.lineCount() == 3);
  REQUIRE(replace_doc.lineText(0) == "aX");
  REQUIRE(replace_doc.lineEnding(0) == LineEnding::LF);
  REQUIRE(replace_doc.lineText(1) == "Yd");
  REQUIRE(replace_doc.lineEnding(1) == LineEnding::LF);
  REQUIRE(replace_doc.lineText(2) == "ef");
  REQUIRE(replace_doc.lineEnding(2) == LineEnding::NONE);
  REQUIRE(replace_doc.getText() == "aX\nYd\nef");
}

TEST_CASE("Patch Benchmark") {
  BENCHMARK("Patch Performance") {
    Document document("test.txt", kMultilineText);
    document.patch({{1, 0}, {1, 1}}, "您");
  };
}
