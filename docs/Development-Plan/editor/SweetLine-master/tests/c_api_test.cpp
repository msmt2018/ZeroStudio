#include <cstring>
#include <vector>
#include <catch2/catch_amalgamated.hpp>
#include "sweetline/c_sweetline.h"

namespace {
  constexpr const char* kDocumentSyntax = R"({
    "name": "cApiDocument",
    "fileSuffix": ".remove",
    "states": {
      "default": [
        { "pattern": "\\bfirst\\b", "style": "keyword" }
      ]
    }
  })";
}

TEST_CASE("C API returns null handles when analyzer creation fails") {
  sl_engine_t engine = sl_engine_create();
  REQUIRE(engine != nullptr);

  sl_document_t missing_doc = sl_document_create("missing.unknown", "text", 4);
  REQUIRE(missing_doc != nullptr);

  CHECK(sl_analyzer_create_for_document(engine, "missing", missing_doc, nullptr) == nullptr);
  CHECK(sl_analyzer_create_for_document(engine, nullptr, missing_doc, nullptr) == nullptr);

  sl_line_source_t empty_src {nullptr, nullptr, nullptr};
  CHECK(sl_analyzer_create(engine, "missing.unknown", &empty_src, nullptr) == nullptr);
  CHECK(sl_analyzer_create_by_syntax(engine, "missing", &empty_src, nullptr) == nullptr);

  sl_document_destroy(missing_doc);
  sl_engine_destroy(engine);
}

TEST_CASE("C API handles lifecycle, compile error info, and document patching") {
  sl_engine_t engine = sl_engine_create();
  REQUIRE(engine != nullptr);
  REQUIRE(sl_engine_register_style(engine, "keyword", 1) == SL_OK);
  CHECK(std::strcmp(sl_engine_style_name(engine, 1), "keyword") == 0);

  sl_error_info_t err {};
  CHECK(sl_engine_compile_json(engine, "{ invalid json", false, &err) == SL_ERR_JSON_INVALID);
  CHECK(err.code == SL_ERR_JSON_INVALID);
  CHECK(err.message[0] != '\0');

  REQUIRE(sl_engine_compile_json(engine, kDocumentSyntax, false, &err) == SL_OK);
  CHECK(err.code == SL_OK);

  sl_document_t doc = sl_document_create("sample.remove", "first", 5);
  REQUIRE(doc != nullptr);
  CHECK(sl_document_line_count(doc) == 1);

  sl_analyzer_t analyzer = sl_analyzer_create_for_document(engine, nullptr, doc, nullptr);
  REQUIRE(analyzer != nullptr);

  std::vector<sl_line_entry_t> line_buf(4);
  std::vector<sl_token_t> tok_buf(16);
  sl_highlight_out_t out {};
  out.lines = line_buf.data();
  out.lines_capacity = static_cast<uint32_t>(line_buf.size());
  out.tokens = tok_buf.data();
  out.tokens_capacity = static_cast<uint32_t>(tok_buf.size());

  sl_highlight_options_t opts {};
  opts.column_unit = SL_COL_UTF8_BYTES;
  opts.mode = SL_HIGHLIGHT_EXACT;
  REQUIRE(sl_analyzer_query_highlight(analyzer, 0, 1, &opts, &out) == SL_OK);
  REQUIRE(out.lines_count == 1);
  REQUIRE(out.tokens_count == 1);
  CHECK(tok_buf[0].style_id == 1);
  CHECK(tok_buf[0].start == 0);
  CHECK(tok_buf[0].length == 5);

  // Patch "first" -> "second", notify analyzer, verify tokens update to 0.
  sl_line_edit_t edit {};
  REQUIRE(sl_document_patch(doc, {0, 0, 0, 5}, "second", 6, SL_COL_UTF8_BYTES, &edit) == SL_OK);
  sl_edit_result_t edit_res {};
  REQUIRE(sl_analyzer_apply_edits(analyzer, &edit, 1, nullptr, &edit_res) == SL_OK);
  CHECK(edit_res.converged);

  REQUIRE(sl_analyzer_query_highlight(analyzer, 0, 1, &opts, &out) == SL_OK);
  REQUIRE(out.lines_count == 1);
  CHECK(out.tokens_count == 0);

  sl_analyzer_destroy(analyzer);
  sl_analyzer_destroy(nullptr);
  sl_document_destroy(doc);
  sl_document_destroy(nullptr);
  sl_engine_destroy(engine);
  sl_engine_destroy(nullptr);
}

TEST_CASE("C API passes tab size to indent guide analysis") {
  sl_engine_t engine = sl_engine_create();
  REQUIRE(engine != nullptr);
  sl_error_info_t err {};
  REQUIRE(sl_engine_compile_json(engine, kDocumentSyntax, false, &err) == SL_OK);

  const char* sample = "\t    first";
  sl_document_t doc = sl_document_create("tab.remove", sample, std::strlen(sample));
  REQUIRE(doc != nullptr);

  sl_analyzer_config_t cfg {};
  cfg.tab_size = 8;
  cfg.max_line_bytes = 16384;
  cfg.regex_retry_limit = 100000;
  cfg.approximate_lookback = 64;
  cfg.enable_indent_guides = true;
  cfg.enable_bracket_pairs = false;

  sl_analyzer_t analyzer = sl_analyzer_create_for_document(engine, "cApiDocument", doc, &cfg);
  REQUIRE(analyzer != nullptr);

  sl_int_buffer_t buf {nullptr, 0, 0};
  CHECK(sl_analyzer_query_indent_guides(analyzer, 0, 1, nullptr, &buf) == SL_ERR_BUFFER_TOO_SMALL);
  REQUIRE(buf.length > 4);

  std::vector<int32_t> storage(buf.length);
  buf.data = storage.data();
  buf.capacity = static_cast<uint32_t>(storage.size());
  REQUIRE(sl_analyzer_query_indent_guides(analyzer, 0, 1, nullptr, &buf) == SL_OK);

  const int32_t guide_count = storage[0];
  const int32_t line_state_count = storage[1];
  REQUIRE(line_state_count == 1);

  size_t offset = 4;
  for (int32_t g = 0; g < guide_count; ++g) {
    int32_t branch_count = storage[offset + 7];
    offset += 8 + static_cast<size_t>(branch_count) * 2;
  }
  // Tab width 8 + 4 spaces = 12 leading visual cols -> 12 / 8 == 1 indent_level.
  CHECK(storage[offset + 3] == 1);

  sl_analyzer_destroy(analyzer);
  sl_document_destroy(doc);
  sl_engine_destroy(engine);
}

TEST_CASE("C API covers one-shot line/indent/bracket helpers, document getters, and analyzer frontiers") {
  sl_engine_t engine = sl_engine_create();
  REQUIRE(engine != nullptr);
  REQUIRE(sl_engine_register_style(engine, "keyword", 1) == SL_OK);
  REQUIRE(sl_engine_register_style(engine, "comment", 4) == SL_OK);
  sl_error_info_t err {};
  REQUIRE(sl_engine_compile_file(engine, SYNTAX_DIR "/cpp.json", false, &err) == SL_OK);

  // One-shot sl_engine_analyze_line with multi-line comment state chaining + buffer probe.
  const char* l0 = "int x = 1; /* open";
  uint32_t tok_cnt = 0;
  uint32_t end_state = 0;
  bool truncated = false;
  CHECK(sl_engine_analyze_line(engine, "cpp", l0, std::strlen(l0), 0, SL_COL_UTF16_CODE_UNITS,
                               nullptr, 0, &tok_cnt, &end_state, &truncated) == SL_ERR_BUFFER_TOO_SMALL);
  REQUIRE(tok_cnt >= 2);
  REQUIRE(end_state != 0);
  CHECK_FALSE(truncated);

  std::vector<sl_token_t> l0_toks(tok_cnt);
  REQUIRE(sl_engine_analyze_line(engine, "cpp", l0, std::strlen(l0), 0, SL_COL_UTF16_CODE_UNITS,
                                 l0_toks.data(), tok_cnt, &tok_cnt, &end_state, &truncated) == SL_OK);
  CHECK(l0_toks[0].style_id == 1);

  const char* l1 = "still comment */";
  uint32_t tok_cnt1 = 0;
  uint32_t end_state1 = 0;
  std::vector<sl_token_t> l1_toks(8);
  REQUIRE(sl_engine_analyze_line(engine, "cpp", l1, std::strlen(l1), end_state, SL_COL_UTF16_CODE_UNITS,
                                 l1_toks.data(), 8, &tok_cnt1, &end_state1, &truncated) == SL_OK);
  REQUIRE(tok_cnt1 == 1);
  CHECK(l1_toks[0].style_id == 4);
  CHECK(end_state1 == 0);

  // One-shot sl_engine_analyze_indent_guides and sl_engine_analyze_bracket_pairs.
  const char* code = "void f() {\n  int a = 1;\n}\n";
  sl_int_buffer_t ig_buf {nullptr, 0, 0};
  CHECK(sl_engine_analyze_indent_guides(engine, "cpp", code, std::strlen(code), 4, &ig_buf) == SL_ERR_BUFFER_TOO_SMALL);
  std::vector<int32_t> ig_storage(ig_buf.length);
  ig_buf.data = ig_storage.data();
  ig_buf.capacity = static_cast<uint32_t>(ig_storage.size());
  REQUIRE(sl_engine_analyze_indent_guides(engine, "cpp", code, std::strlen(code), 4, &ig_buf) == SL_OK);
  CHECK(ig_storage[0] >= 1);

  sl_int_buffer_t br_buf {nullptr, 0, 0};
  CHECK(sl_engine_analyze_bracket_pairs(engine, "cpp", code, std::strlen(code), SL_COL_UTF16_CODE_UNITS, &br_buf)
        == SL_ERR_BUFFER_TOO_SMALL);
  std::vector<int32_t> br_storage(br_buf.length);
  br_buf.data = br_storage.data();
  br_buf.capacity = static_cast<uint32_t>(br_storage.size());
  REQUIRE(sl_engine_analyze_bracket_pairs(engine, "cpp", code, std::strlen(code), SL_COL_UTF16_CODE_UNITS, &br_buf)
          == SL_OK);
  CHECK(br_storage[2] >= 3);

  // Document getters (uri, full text, single line) and analyzer frontiers.
  sl_document_t doc = sl_document_create("test.cpp", code, std::strlen(code));
  REQUIRE(doc != nullptr);
  CHECK(std::strcmp(sl_document_get_uri(doc), "test.cpp") == 0);
  CHECK(sl_document_get_uri(nullptr) == nullptr);

  size_t full_len = 0;
  CHECK(sl_document_get_text(doc, nullptr, 0, &full_len) == SL_ERR_BUFFER_TOO_SMALL);
  REQUIRE(full_len == std::strlen(code));
  std::string full_out(full_len, '\0');
  REQUIRE(sl_document_get_text(doc, full_out.data(), full_out.size(), &full_len) == SL_OK);
  CHECK(full_out == code);

  size_t line_len = 0;
  CHECK(sl_document_get_line(doc, 1, nullptr, 0, &line_len) == SL_ERR_BUFFER_TOO_SMALL);
  std::string line_out(line_len, '\0');
  REQUIRE(sl_document_get_line(doc, 1, line_out.data(), line_out.size(), &line_len) == SL_OK);
  CHECK(line_out == "  int a = 1;");
  CHECK(sl_document_get_line(doc, 999, line_out.data(), line_out.size(), &line_len) == SL_ERR_INVALID_ARG);

  sl_analyzer_t ana = sl_analyzer_create_for_document(engine, nullptr, doc, nullptr);
  REQUIRE(ana != nullptr);
  CHECK(sl_analyzer_highlight_frontier(ana) == 0);
  CHECK(sl_analyzer_structure_frontier(ana) == 0);
  CHECK(sl_analyzer_highlight_frontier(nullptr) == 0);
  CHECK(sl_analyzer_structure_frontier(nullptr) == 0);

  REQUIRE(sl_analyzer_advance_highlight(ana, 2, nullptr, nullptr) == SL_OK);
  REQUIRE(sl_analyzer_advance_structure(ana, 2, nullptr, nullptr) == SL_OK);
  CHECK(sl_analyzer_highlight_frontier(ana) >= 3);
  CHECK(sl_analyzer_structure_frontier(ana) >= 3);

  sl_analyzer_destroy(ana);
  sl_document_destroy(doc);
  sl_engine_destroy(engine);
}
