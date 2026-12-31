#pragma once

#include <catch2/catch_amalgamated.hpp>
#include "sweetline/sweetline.h"

namespace NS_SWEETLINE_TEST {
  using namespace NS_SWEETLINE;

  inline SharedPtr<Engine> makeTestEngine() {
    SharedPtr<Engine> engine = makeSharedPtr<Engine>();
    engine->registerStyle("keyword", 1);
    engine->registerStyle("string", 2);
    engine->registerStyle("number", 3);
    engine->registerStyle("comment", 4);
    engine->registerStyle("class", 5);
    engine->registerStyle("method", 6);
    engine->registerStyle("variable", 7);
    engine->registerStyle("punctuation", 8);
    engine->registerStyle("annotation", 9);
    engine->registerStyle("builtin", 10);
    engine->registerStyle("preprocessor", 11);
    engine->registerStyle("macro", 12);
    engine->registerStyle("property", 13);
    engine->registerStyle("lifetime", 14);
    engine->registerStyle("selector", 15);
    engine->registerStyle("url", 16);
    return engine;
  }

  inline int32_t styleAtColumn(const HighlightResult& result, size_t line_index, size_t column) {
    if (line_index >= result.lines.size()) {
      return -1;
    }
    for (const Token& tok : result.tokensOfLine(line_index)) {
      if (column >= tok.start && column < static_cast<size_t>(tok.start) + tok.length) {
        return tok.style_id;
      }
    }
    return -1;
  }

  inline bool lineTokensEqual(const HighlightResult& a, size_t line_a, const HighlightResult& b, size_t line_b) {
    auto va = a.tokensOfLine(line_a);
    auto vb = b.tokensOfLine(line_b);
    if (va.size() != vb.size()) return false;
    for (size_t i = 0; i < va.size(); ++i) {
      if (va[i] != vb[i]) return false;
    }
    return true;
  }

  inline const IndentGuideLine* findGuideByColumn(const IndentGuideResult& result, int32_t column) {
    for (const IndentGuideLine& guide : result.guide_lines) {
      if (guide.column == column) {
        return &guide;
      }
    }
    return nullptr;
  }

  inline const IndentGuideLine* findGuideByPosition(const IndentGuideResult& result, int32_t column,
                                                    int32_t start_line, int32_t end_line) {
    for (const IndentGuideLine& guide : result.guide_lines) {
      if (guide.column == column && guide.start_line == start_line && guide.end_line == end_line) {
        return &guide;
      }
    }
    return nullptr;
  }

  inline void requireNoTransparentSpans(const HighlightResult& highlight, const U8String& file_name) {
    for (size_t line_index = 0; line_index < highlight.lines.size(); ++line_index) {
      for (const Token& tok : highlight.tokensOfLine(line_index)) {
        CAPTURE(file_name, line_index, tok.start, tok.length, tok.style_id);
        REQUIRE(tok.style_id > 0);
      }
    }
  }
}
