#include <catch2/catch_amalgamated.hpp>
#include "sweetline/document.h"

using namespace NS_SWEETLINE;

TEST_CASE("Document preserves CRLF line endings and round-trips cleanly") {
  Document document("test.txt", "a\r\nb\rc\nd");

  REQUIRE(document.lineCount() == 4);
  CHECK(document.lineText(0) == "a");
  CHECK(document.lineEnding(0) == LineEnding::CRLF);
  CHECK(document.lineTextWithEnding(0) == "a\r\n");
  CHECK(Document::lineEndingWidth(document.lineEnding(0)) == 2);

  CHECK(document.lineText(1) == "b");
  CHECK(document.lineEnding(1) == LineEnding::CR);
  CHECK(document.lineTextWithEnding(1) == "b\r");
  CHECK(Document::lineEndingWidth(document.lineEnding(1)) == 1);

  CHECK(document.lineText(2) == "c");
  CHECK(document.lineEnding(2) == LineEnding::LF);
  CHECK(document.lineTextWithEnding(2) == "c\n");

  CHECK(document.lineText(3) == "d");
  CHECK(document.lineEnding(3) == LineEnding::NONE);
  CHECK(document.lineTextWithEnding(3) == "d");
  CHECK(Document::lineEndingWidth(document.lineEnding(3)) == 0);

  CHECK(document.getText() == "a\r\nb\rc\nd");
}
