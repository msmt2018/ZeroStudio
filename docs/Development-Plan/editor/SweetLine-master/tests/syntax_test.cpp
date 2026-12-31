#include <filesystem>
#include <unordered_set>
#include <vector>
#include <catch2/catch_amalgamated.hpp>
#include "sweetline/sweetline.h"
#include "sweetline/util.h"
#include "test_helpers.h"

using namespace NS_SWEETLINE;
using namespace NS_SWEETLINE_TEST;

namespace {
  U8String syntaxPath(const U8String& file_name) {
    return U8String(SYNTAX_DIR) + "/" + file_name;
  }
}

TEST_CASE("Compile built-in syntaxes from syntaxes directory") {
  SharedPtr<Engine> engine = makeTestEngine();
  const List<U8String> files = {
    "abnf.json", "asm-aarch64.json", "asm-att.json", "asm-intel.json", "batch.json", "brainfuck.json", "c.json",
    "cangjie.json", "cpp.json", "csharp.json", "csv.json", "dart.json", "dts.json", "glsl.json", "go.json", "groovy.json",
    "hlsl.json", "iapp.json", "jasm.json", "java.json", "javascript.json", "jsx.json", "json-sweetline.json", "kotlin.json",
    "latex.json", "less.json", "lua.json", "lyrics.json", "nix.json", "objc.json", "php.json",
    "powershell.json", "python.json", "rust.json", "shell.json", "smali.json", "sql.json", "svg.json", "swift.json",
    "tiecode.json", "toml.json", "typescript.json", "tsx.json", "vb.json", "wenyan.json", "xml.json", "yaml.json", "html.json",
    "zig.json", "scala.json", "css.json", "scss.json", "jsonc.json", "json5.json", "cmake.json",
    "dockerfile.json", "makefile.json", "properties.json", "env.json", "protobuf.json", "graphql.json",
    "nginx.json", "gitignore.json", "diff.json", "ruby.json", "hcl.json", "terraform.json", "vue.json",
    "svelte.json", "fsharp.json", "r.json", "julia.json", "perl.json", "clojure.json", "elixir.json",
    "erlang.json", "asm-riscv.json", "starlark.json", "bazel.json", "gradle.json", "gradle-kts.json",
    "qsharp.json", "haskell.json", "systemverilog.json", "solidity.json", "meson.json", "just.json",
    "moonbit.json", "mojo.json", "bend.json", "baml.json", "lmql.json", "prompty.json",
    "java-inlineStyle.json", "tiecode-inlineStyle.json", "yaml(non zero width).json"
  };

  for (const U8String& file_name : files) {
    CAPTURE(file_name);
    SharedPtr<const Syntax> rule;
    REQUIRE_NOTHROW(rule = engine->compileFile(syntaxPath(file_name)));
    REQUIRE(rule != nullptr);
    REQUIRE(rule->hasDefaultState());
    REQUIRE_FALSE(rule->name().empty());
  }

  SharedPtr<const Syntax> markdown_rule;
  REQUIRE_NOTHROW(markdown_rule = engine->compileFile(syntaxPath("markdown.json")));
  REQUIRE(markdown_rule != nullptr);
  REQUIRE(markdown_rule->hasDefaultState());
}

TEST_CASE("Create analyzers by file name for sample files") {
  SharedPtr<Engine> engine = makeTestEngine();
  const List<U8String> files = {
    "abnf.json", "asm-aarch64.json", "asm-att.json", "asm-intel.json", "batch.json", "brainfuck.json", "c.json",
    "cangjie.json", "cpp.json", "csharp.json", "csv.json", "dart.json", "dts.json", "glsl.json", "go.json", "groovy.json",
    "hlsl.json", "iapp.json", "jasm.json", "java.json", "javascript.json", "jsx.json", "json-sweetline.json", "kotlin.json",
    "latex.json", "less.json", "lua.json", "lyrics.json", "nix.json", "objc.json", "php.json",
    "powershell.json", "python.json", "rust.json", "shell.json", "smali.json", "sql.json", "svg.json", "swift.json",
    "tiecode.json", "toml.json", "typescript.json", "tsx.json", "vb.json", "wenyan.json", "xml.json", "yaml.json", "html.json",
    "zig.json", "scala.json", "css.json", "scss.json", "jsonc.json", "json5.json", "cmake.json",
    "dockerfile.json", "makefile.json", "properties.json", "env.json", "protobuf.json", "graphql.json",
    "nginx.json", "gitignore.json", "diff.json", "ruby.json", "hcl.json", "terraform.json", "vue.json",
    "svelte.json", "fsharp.json", "r.json", "julia.json", "perl.json", "clojure.json", "elixir.json",
    "erlang.json", "asm-riscv.json", "starlark.json", "bazel.json", "gradle.json", "gradle-kts.json",
    "qsharp.json", "haskell.json", "systemverilog.json", "solidity.json", "meson.json", "just.json",
    "moonbit.json", "mojo.json", "bend.json", "baml.json", "lmql.json", "prompty.json"
  };
  for (const U8String& file_name : files) {
    CAPTURE(file_name);
    REQUIRE_NOTHROW(engine->compileFile(syntaxPath(file_name)));
  }

  REQUIRE_NOTHROW(engine->compileFile(syntaxPath("markdown.json")));
  REQUIRE(engine->findSyntaxByFileName("README.mbt.md") != nullptr);
  CHECK(engine->findSyntaxByFileName("README.mbt.md")->name() == "markdown");
  REQUIRE(engine->findSyntaxByFileName("summary.genai.md") != nullptr);
  CHECK(engine->findSyntaxByFileName("summary.genai.md")->name() == "markdown");

  const List<U8String> sample_files = {
    TESTS_DIR"/files/example.abnf",
    TESTS_DIR"/files/example.aarch64",
    TESTS_DIR"/files/example.bat",
    TESTS_DIR"/files/example.bf",
    TESTS_DIR"/files/example.c",
    TESTS_DIR"/files/example.cj",
    TESTS_DIR"/files/example.cpp",
    TESTS_DIR"/files/example.cs",
    TESTS_DIR"/files/example.csv",
    TESTS_DIR"/files/example.dart",
    TESTS_DIR"/files/example.dts",
    TESTS_DIR"/files/example.glsl",
    TESTS_DIR"/files/example.go",
    TESTS_DIR"/files/example.r",
    TESTS_DIR"/files/example.groovy",
    TESTS_DIR"/files/example.hlsl",
    TESTS_DIR"/files/example.html",
    TESTS_DIR"/files/example.jasm",
    TESTS_DIR"/files/example.java",
    TESTS_DIR"/files/example.js",
    TESTS_DIR"/files/example.jl",
    TESTS_DIR"/files/example.kt",
    TESTS_DIR"/files/example.lrc",
    TESTS_DIR"/files/example.lua",
    TESTS_DIR"/files/example.m",
    TESTS_DIR"/files/example.md",
    TESTS_DIR"/files/example.myu",
    TESTS_DIR"/files/example.nasm",
    TESTS_DIR"/files/example.nix",
    TESTS_DIR"/files/example.php",
    TESTS_DIR"/files/example.pl",
    TESTS_DIR"/files/example.ps1",
    TESTS_DIR"/files/example.py",
    TESTS_DIR"/files/example.rs",
    TESTS_DIR"/files/example.s",
    TESTS_DIR"/files/example.scala",
    TESTS_DIR"/files/example.sh",
    TESTS_DIR"/files/example.smali",
    TESTS_DIR"/files/example.sql",
    TESTS_DIR"/files/example.svg",
    TESTS_DIR"/files/example.swift",
    TESTS_DIR"/files/example.t",
    TESTS_DIR"/files/example.tex",
    TESTS_DIR"/files/example.toml",
    TESTS_DIR"/files/example.ts",
    TESTS_DIR"/files/example.vb",
    TESTS_DIR"/files/example.wenyan",
    TESTS_DIR"/files/example.xml",
    TESTS_DIR"/files/example.yaml",
    TESTS_DIR"/files/example.zig",
    TESTS_DIR"/files/example.css",
    TESTS_DIR"/files/example.scss",
    TESTS_DIR"/files/example.less",
    TESTS_DIR"/files/example.jsonc",
    TESTS_DIR"/files/example.json5",
    TESTS_DIR"/files/example.cmake",
    TESTS_DIR"/files/example.dockerfile",
    TESTS_DIR"/files/example.mk",
    TESTS_DIR"/files/example.properties",
    TESTS_DIR"/files/example.env",
    TESTS_DIR"/files/example.proto",
    TESTS_DIR"/files/example.graphql",
    TESTS_DIR"/files/example.nginx",
    TESTS_DIR"/files/example.gitignore",
    TESTS_DIR"/files/example.diff",
    TESTS_DIR"/files/example.rb",
    TESTS_DIR"/files/example.hcl",
    TESTS_DIR"/files/example.tf",
    TESTS_DIR"/files/example.vue",
    TESTS_DIR"/files/example.svelte",
    TESTS_DIR"/files/example.fs",
    TESTS_DIR"/files/example.clj",
    TESTS_DIR"/files/example.ex",
    TESTS_DIR"/files/example.erl",
    TESTS_DIR"/files/example.hs",
    TESTS_DIR"/files/example.sv",
    TESTS_DIR"/files/example.sol",
    TESTS_DIR"/files/meson.build",
    TESTS_DIR"/files/Justfile",
    TESTS_DIR"/files/example.bzl",
    TESTS_DIR"/files/BUILD.bazel",
    TESTS_DIR"/files/build.gradle.kts",
    TESTS_DIR"/files/example.qs",
    TESTS_DIR"/files/example.riscv.s",
    TESTS_DIR"/files/example.mbt",
    TESTS_DIR"/files/example.mojo",
    TESTS_DIR"/files/example.bend",
    TESTS_DIR"/files/example.baml",
    TESTS_DIR"/files/example.lmql",
    TESTS_DIR"/files/example.prompty"
  };

  for (const U8String& file_path : sample_files) {
    CAPTURE(file_path);
    std::filesystem::path path = std::filesystem::u8path(file_path);
    SharedPtr<const Syntax> analyzer = engine->findSyntaxByFileName(path.filename().u8string());
    REQUIRE(analyzer != nullptr);
  }
}

TEST_CASE("New syntax routes avoid suffix collisions with existing families") {
  SharedPtr<Engine> engine = makeTestEngine();
  const List<U8String> files = {
    "shell.json", "groovy.json", "hlsl.json", "xml.json", "svg.json", "objc.json", "tiecode.json",
    "kotlin.json", "asm-aarch64.json", "asm-att.json", "asm-intel.json", "asm-riscv.json",
    "starlark.json", "bazel.json", "gradle.json", "gradle-kts.json", "perl.json"
  };
  for (const U8String& file_name : files) {
    CAPTURE(file_name);
    REQUIRE_NOTHROW(engine->compileFile(syntaxPath(file_name)));
  }

  CHECK(engine->findSyntaxByFileName("script.csh") != nullptr);
  CHECK(engine->findSyntaxByFileName("pipeline.gsh") != nullptr);
  CHECK(engine->findSyntaxByFileName("shader.hlsl") != nullptr);

  CHECK(engine->findSyntaxByFileName("icon.svg") != nullptr);
  CHECK(engine->findSyntaxByFileName("layout.xml") != nullptr);

  CHECK(engine->findSyntaxByFileName("example.nasm") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.s") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.aarch64") != nullptr);
  CHECK(engine->findSyntaxByFileName("module.arm64.S") != nullptr);
  REQUIRE(engine->findSyntaxByFileName("module.rv64.s") != nullptr);
  CHECK(engine->findSyntaxByFileName("module.rv64.s")->name() == "asm-riscv");
  REQUIRE(engine->findSyntaxByFileName("example.bzl") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.bzl")->name() == "starlark");
  REQUIRE(engine->findSyntaxByFileName("BUILD.bazel") != nullptr);
  CHECK(engine->findSyntaxByFileName("BUILD.bazel")->name() == "bazel");
  REQUIRE(engine->findSyntaxByFileName("build.gradle.kts") != nullptr);
  CHECK(engine->findSyntaxByFileName("build.gradle.kts")->name() == "gradle-kts");
  REQUIRE(engine->findSyntaxByFileName("example.m") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.m")->name() == "objc");
  REQUIRE(engine->findSyntaxByFileName("example.t") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.t")->name() == "tiecode");
  REQUIRE(engine->findSyntaxByFileName("example.pl") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.pl")->name() == "perl");
}

TEST_CASE("New syntaxes create analyzers for exact-name and safe-suffix routes") {
  SharedPtr<Engine> engine = makeTestEngine();
  const List<U8String> files = {
    "r.json", "julia.json", "perl.json", "clojure.json", "elixir.json", "erlang.json",
    "asm-riscv.json", "starlark.json", "bazel.json", "gradle.json", "gradle-kts.json", "qsharp.json",
    "haskell.json", "systemverilog.json", "solidity.json", "meson.json", "just.json",
    "moonbit.json", "mojo.json", "bend.json", "baml.json", "lmql.json", "prompty.json",
    "cangjie.json",
    "javascript.json", "typescript.json"
  };
  for (const U8String& file_name : files) {
    CAPTURE(file_name);
    REQUIRE_NOTHROW(engine->compileFile(syntaxPath(file_name)));
  }

  CHECK(engine->findSyntaxByFileName("example.r") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.jl") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.pl") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.clj") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.ex") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.erl") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.hs") != nullptr);
  CHECK(engine->findSyntaxByFileName("Setup.hs") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.sv") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.sol") != nullptr);
  CHECK(engine->findSyntaxByFileName("meson.build") != nullptr);
  CHECK(engine->findSyntaxByFileName("meson_options.txt") != nullptr);
  CHECK(engine->findSyntaxByFileName("Justfile") != nullptr);
  CHECK(engine->findSyntaxByFileName(".justfile") != nullptr);
  CHECK(engine->findSyntaxByFileName("module.just") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.bzl") != nullptr);
  CHECK(engine->findSyntaxByFileName("BUILD.bazel") != nullptr);
  CHECK(engine->findSyntaxByFileName("build.gradle") != nullptr);
  CHECK(engine->findSyntaxByFileName("build.gradle.kts") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.qs") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.riscv.s") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.mbt") != nullptr);
  CHECK(engine->findSyntaxByFileName("interface.mbti") != nullptr);
  CHECK(engine->findSyntaxByFileName("script.mbtx") != nullptr);
  CHECK(engine->findSyntaxByFileName("proof.mbtp") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.mojo") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.bend") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.baml") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.lmql") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.prompty") != nullptr);
  REQUIRE(engine->findSyntaxByFileName("example.cj") != nullptr);
  CHECK(engine->findSyntaxByFileName("example.cj")->name() == "cangjie");
  REQUIRE(engine->findSyntaxByFileName("proofreader.genai.mjs") != nullptr);
  CHECK(engine->findSyntaxByFileName("proofreader.genai.mjs")->name() == "javascript");
  REQUIRE(engine->findSyntaxByFileName("audit.genai.js") != nullptr);
  CHECK(engine->findSyntaxByFileName("audit.genai.js")->name() == "javascript");
  REQUIRE(engine->findSyntaxByFileName("review.genai.mts") != nullptr);
  CHECK(engine->findSyntaxByFileName("review.genai.mts")->name() == "typescript");
}

TEST_CASE("Exact file names take priority over suffix routing") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(syntaxPath("cmake.json")));
  REQUIRE_NOTHROW(engine->compileFile(syntaxPath("dockerfile.json")));
  REQUIRE_NOTHROW(engine->compileFile(syntaxPath("makefile.json")));
  REQUIRE_NOTHROW(engine->compileFile(syntaxPath("gitignore.json")));

  CHECK(engine->findSyntaxByFileName("CMakeLists.txt") != nullptr);
  CHECK(engine->findSyntaxByFileName("Dockerfile") != nullptr);
  CHECK(engine->findSyntaxByFileName("Containerfile") != nullptr);
  CHECK(engine->findSyntaxByFileName("Makefile") != nullptr);
  CHECK(engine->findSyntaxByFileName("GNUmakefile") != nullptr);
  CHECK(engine->findSyntaxByFileName(".gitignore") != nullptr);
}

TEST_CASE("File name patterns are full matches and can create analyzers") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "patternLang",
  "fileNamePattern": "(?:generated|templated)\\.route",
  "states": {
    "default": [
      { "pattern": "\\b(route)\\b", "styles": [1, "keyword"] }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(syntax));
  CHECK(engine->findSyntaxByFileName("generated.route") != nullptr);
  CHECK(engine->findSyntaxByFileName("templated.route") != nullptr);
  CHECK(engine->findSyntaxByFileName("generated.route.bak") == nullptr);
  CHECK(engine->findSyntaxByFileName("prefix-generated.route") == nullptr);
}

TEST_CASE("Duplicate file suffix routing chooses deterministic syntax") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax_a = R"({
  "name": "dupSuffixA",
  "fileSuffix": ".dup",
  "states": {
    "default": [
      { "pattern": "\\b(a)\\b", "styles": [1, "keyword"] }
    ]
  }
})";
  const U8String syntax_b = R"({
  "name": "dupSuffixB",
  "fileSuffix": ".dup",
  "states": {
    "default": [
      { "pattern": "\\b(b)\\b", "styles": [1, "keyword"] }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(syntax_a));
  REQUIRE_NOTHROW(engine->compileJson(syntax_b));
  SharedPtr<const Syntax> rule = engine->findSyntaxByFileName("sample.dup");
  REQUIRE(rule != nullptr);
  CHECK(rule->name() == "dupSuffixA");
  CHECK(engine->findSyntaxByFileName("sample.dup") != nullptr);
}

TEST_CASE("More specific file name patterns win over generic matches") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax_a = R"({
  "name": "patternA",
  "fileNamePattern": ".*\\.route",
  "states": {
    "default": [
      { "pattern": "\\b(a)\\b", "styles": [1, "keyword"] }
    ]
  }
})";
  const U8String syntax_b = R"({
  "name": "patternB",
  "fileNamePattern": "example\\.route",
  "states": {
    "default": [
      { "pattern": "\\b(b)\\b", "styles": [1, "keyword"] }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(syntax_a));
  REQUIRE_NOTHROW(engine->compileJson(syntax_b));
  SharedPtr<const Syntax> rule = engine->findSyntaxByFileName("example.route");
  REQUIRE(rule != nullptr);
  CHECK(rule->name() == "patternB");
  CHECK(engine->findSyntaxByFileName("example.route") != nullptr);
}

TEST_CASE("Duplicate exact file names choose deterministic syntax") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax_a = R"JSON({
  "name": "exactA",
  "fileName": "same.route",
  "states": {
    "default": [
      { "pattern": "\\b(a)\\b", "styles": [1, "keyword"] }
    ]
  }
})JSON";
  const U8String syntax_b = R"JSON({
  "name": "exactB",
  "fileName": "same.route",
  "states": {
    "default": [
      { "pattern": "\\b(b)\\b", "styles": [1, "keyword"] }
    ]
  }
})JSON";

  REQUIRE_NOTHROW(engine->compileJson(syntax_a));
  REQUIRE_NOTHROW(engine->compileJson(syntax_b));
  SharedPtr<const Syntax> rule = engine->findSyntaxByFileName("same.route");
  REQUIRE(rule != nullptr);
  CHECK(rule->name() == "exactA");
  CHECK(engine->findSyntaxByFileName("same.route") != nullptr);
}

TEST_CASE("importSyntax merges rules from source syntax") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String source_syntax = R"({
  "name": "sourceLang",
  "fileSuffixes": [".src"],
  "states": {
    "default": [
      { "pattern": "\\b(foo)\\b", "styles": [1, "keyword"] }
    ]
  }
})";
  const U8String host_syntax = R"({
  "name": "hostLang",
  "fileSuffixes": [".host"],
  "states": {
    "default": [
      { "pattern": "\\b(bar)\\b", "styles": [1, "number"] },
      { "importSyntax": "sourceLang" }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(source_syntax));
  REQUIRE_NOTHROW(engine->compileJson(host_syntax));

  HighlightResult highlight = engine->highlightText("hostLang", "foo bar");

  std::unordered_set<int32_t> style_ids;
  for (const Token& tok : highlight.tokens) {
    style_ids.insert(tok.style_id);
  }
  REQUIRE(style_ids.find(1) != style_ids.end()); // keyword from imported syntax
  REQUIRE(style_ids.find(3) != style_ids.end()); // number from host syntax
}

TEST_CASE("fragments include and includes expand reusable rules") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "fragmentLang",
  "fileSuffixes": [".frag"],
  "fragments": {
    "keywordRule": [
      { "pattern": "\\b(foo)\\b", "styles": [1, "keyword"] }
    ],
    "numberRule": [
      { "pattern": "\\b([0-9]+)\\b", "styles": [1, "number"] }
    ],
    "combinedRules": [
      { "includes": ["keywordRule", "numberRule"] }
    ]
  },
  "states": {
    "default": [
      { "include": "combinedRules" }
    ]
  }
})";
  SharedPtr<const Syntax> rule;
  REQUIRE_NOTHROW(rule = engine->compileJson(syntax));
  REQUIRE(rule != nullptr);

  HighlightResult highlight = engine->highlightText("fragmentLang", "foo 42");

  std::unordered_set<int32_t> style_ids;
  for (const Token& tok : highlight.tokens) {
    style_ids.insert(tok.style_id);
  }
  REQUIRE(style_ids.find(1) != style_ids.end()); // keyword
  REQUIRE(style_ids.find(3) != style_ids.end()); // number
}

TEST_CASE("fragments includes keeps declared order") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "fragmentOrder",
  "fileSuffixes": [".fgo"],
  "fragments": {
    "first": [
      { "pattern": "\\b(foo)\\b", "styles": [1, "keyword"] }
    ],
    "second": [
      { "pattern": "\\b(foo)\\b", "styles": [1, "number"] }
    ]
  },
  "states": {
    "default": [
      { "includes": ["second", "first"] }
    ]
  }
})";
  SharedPtr<const Syntax> rule;
  REQUIRE_NOTHROW(rule = engine->compileJson(syntax));
  REQUIRE(rule != nullptr);

  HighlightResult highlight = engine->highlightText("fragmentOrder", "foo");
  REQUIRE_FALSE(highlight.lines.empty());
  REQUIRE_FALSE(highlight.tokensOfLine(0).empty());
  CHECK(highlight.tokensOfLine(0)[0].style_id == 3); // "second" matches first
}

TEST_CASE("fragments include rejects missing fragment") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "fragmentMissing",
  "fileSuffixes": [".fgm"],
  "states": {
    "default": [
      { "include": "notExists" }
    ]
  }
})";
  try {
    engine->compileJson(syntax);
    FAIL("Expected SyntaxCompileError");
  } catch (const SyntaxCompileError& e) {
    CHECK(e.code() == SyntaxCompileError::ERR_JSON_PROPERTY_INVALID);
    CHECK(e.message().find("fragment not found") != U8String::npos);
  }
}

TEST_CASE("fragments include rejects circular references") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "fragmentCycle",
  "fileSuffixes": [".fgc"],
  "fragments": {
    "a": [
      { "include": "b" }
    ],
    "b": [
      { "include": "a" }
    ]
  },
  "states": {
    "default": [
      { "include": "a" }
    ]
  }
})";
  try {
    engine->compileJson(syntax);
    FAIL("Expected SyntaxCompileError");
  } catch (const SyntaxCompileError& e) {
    CHECK(e.code() == SyntaxCompileError::ERR_STATE_INVALID);
    CHECK(e.message().find("circular fragments include") != U8String::npos);
  }
}

TEST_CASE("importSyntax missing dependency reports dedicated error code") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String host_syntax = R"({
  "name": "hostMissingImport",
  "fileSuffixes": [".hmi"],
  "states": {
    "default": [
      { "importSyntax": "sourceLang" }
    ]
  }
})";

  try {
    engine->compileJson(host_syntax);
    FAIL("Expected SyntaxCompileError");
  } catch (const SyntaxCompileError& e) {
    CHECK(e.code() == SyntaxCompileError::ERR_IMPORT_SYNTAX_NOT_FOUND);
    CHECK(e.message().find("importSyntax not found") != U8String::npos);
  }
}

TEST_CASE("failed importSyntax retry does not invalidate imported source states") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String source_syntax = R"({
  "name": "sourceRetry",
  "fileSuffixes": [".srt"],
  "states": {
    "default": [
      { "pattern": "\"", "style": "punctuation", "state": "string" }
    ],
    "string": [
      { "pattern": "\"", "style": "punctuation", "state": "default" },
      { "pattern": ".", "style": "string" }
    ]
  }
})";
  const U8String host_syntax = R"({
  "name": "hostRetry",
  "fileSuffixes": [".hrt"],
  "states": {
    "default": [
      { "importSyntax": "sourceRetry" },
      { "importSyntax": "missingRetry" }
    ]
  }
})";
  const U8String missing_syntax = R"({
  "name": "missingRetry",
  "fileSuffixes": [".mrs"],
  "states": {
    "default": [
      { "pattern": "\\b(bar)\\b", "styles": [1, "keyword"] }
    ]
  }
})";

  REQUIRE_NOTHROW(engine->compileJson(source_syntax));
  try {
    engine->compileJson(host_syntax);
    FAIL("Expected SyntaxCompileError");
  } catch (const SyntaxCompileError& e) {
    CHECK(e.code() == SyntaxCompileError::ERR_IMPORT_SYNTAX_NOT_FOUND);
    CHECK(e.message().find("missingRetry") != U8String::npos);
  }

  HighlightResult source_highlight = engine->highlightText("sourceRetry", "\"x\"");

  std::unordered_set<int32_t> source_style_ids;
  for (const Token& tok : source_highlight.tokens) {
    source_style_ids.insert(tok.style_id);
  }
  CHECK(source_style_ids.find(8) != source_style_ids.end()); // punctuation
  CHECK(source_style_ids.find(2) != source_style_ids.end()); // string

  REQUIRE_NOTHROW(engine->compileJson(missing_syntax));
  REQUIRE_NOTHROW(engine->compileJson(host_syntax));

  HighlightResult host_highlight = engine->highlightText("hostRetry", "\"x\" bar");

  std::unordered_set<int32_t> host_style_ids;
  for (const Token& tok : host_highlight.tokens) {
    host_style_ids.insert(tok.style_id);
  }
  CHECK(host_style_ids.find(8) != host_style_ids.end()); // punctuation from imported source
  CHECK(host_style_ids.find(2) != host_style_ids.end()); // string from imported source state
  CHECK(host_style_ids.find(1) != host_style_ids.end()); // keyword from newly resolved import
}

TEST_CASE("missing state references report dedicated error code") {
  SharedPtr<Engine> engine = makeTestEngine();

  SECTION("missing state target") {
    const U8String syntax = R"({
  "name": "missingState",
  "fileSuffixes": [".mst"],
  "states": {
    "default": [
      { "pattern": "\\b(foo)\\b", "style": "keyword", "state": "unknownState" }
    ]
  }
})";
    try {
      engine->compileJson(syntax);
      FAIL("Expected SyntaxCompileError");
    } catch (const SyntaxCompileError& e) {
      CHECK(e.code() == SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND);
      CHECK(e.message().find("state: unknownState") != U8String::npos);
    }
  }

  SECTION("missing subState target") {
    const U8String syntax = R"({
  "name": "missingSubState",
  "fileSuffixes": [".mss"],
  "states": {
    "default": [
      { "pattern": "\\b(foo)\\b", "subState": "unknownSubState" }
    ]
  }
})";
    try {
      engine->compileJson(syntax);
      FAIL("Expected SyntaxCompileError");
    } catch (const SyntaxCompileError& e) {
      CHECK(e.code() == SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND);
      CHECK(e.message().find("subState: unknownSubState") != U8String::npos);
    }
  }

  SECTION("missing onLineEndState target") {
    const U8String syntax = R"({
  "name": "missingLineEndState",
  "fileSuffixes": [".mle"],
  "states": {
    "default": [
      { "onLineEndState": "unknownLineEndState" },
      { "pattern": "\\b(foo)\\b", "style": "keyword" }
    ]
  }
})";
    try {
      engine->compileJson(syntax);
      FAIL("Expected SyntaxCompileError");
    } catch (const SyntaxCompileError& e) {
      CHECK(e.code() == SyntaxCompileError::ERR_STATE_REFERENCE_NOT_FOUND);
      CHECK(e.message().find("onLineEndState: unknownLineEndState") != U8String::npos);
    }
  }
}

TEST_CASE("inline style references must be declared in styles") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"({
  "name": "inlineMissingStyle",
  "fileSuffixes": [".ims"],
  "styles": [
    { "name": "keyword", "foreground": "#FF569CD6" }
  ],
  "states": {
    "default": [
      { "pattern": "\\b(true)\\b", "styles": [1, "builtin"] }
    ]
  }
})";

  try {
    engine->compileJson(syntax, true);
    FAIL("Expected SyntaxCompileError");
  } catch (const SyntaxCompileError& e) {
    CHECK(e.code() == SyntaxCompileError::ERR_INLINE_STYLE_REFERENCE_NOT_FOUND);
    CHECK(e.message().find("undefined inline style builtin") != U8String::npos);
  }
}

TEST_CASE("inline style analysis preserves direct unstyled spans") {
  SharedPtr<Engine> engine = makeTestEngine();
  SECTION("direct capture groups") {
    const U8String syntax = R"JSON({
  "name": "inlineSparseGroups",
  "fileSuffixes": [".isg"],
  "styles": [
    { "name": "keyword", "foreground": "#FF569CD6" },
    { "name": "punctuation", "foreground": "#FFD69D85" }
  ],
  "states": {
    "default": [
      { "pattern": "(<)([^>]*)(>)", "styles": [1, "punctuation", 3, "punctuation"] }
    ]
  }
})JSON";

    SharedPtr<const Syntax> rule;
    REQUIRE_NOTHROW(rule = engine->compileJson(syntax, true));
    REQUIRE(rule != nullptr);

    HighlightResult highlight;
    REQUIRE_NOTHROW(highlight = engine->highlightText("inlineSparseGroups", "<tag>"));
    REQUIRE(highlight.lines.size() == 1);
    REQUIRE(highlight.tokensOfLine(0).size() == 3);
    CHECK(highlight.tokensOfLine(0)[0].style_id > 0);
    CHECK(highlight.tokensOfLine(0)[1].style_id == 0);
    CHECK(highlight.tokensOfLine(0)[2].style_id > 0);
  }

  SECTION("subState-expanded capture groups") {
    const U8String syntax = R"JSON({
  "name": "inlineSparseSubState",
  "fileSuffixes": [".iss"],
  "styles": [
    { "name": "keyword", "foreground": "#FF569CD6" },
    { "name": "punctuation", "foreground": "#FFD69D85" }
  ],
  "states": {
    "default": [
      { "pattern": ".+", "subState": "inner" }
    ],
    "inner": [
      { "pattern": "(<)([^>]*)(>)", "styles": [1, "punctuation", 3, "punctuation"] }
    ]
  }
})JSON";

    SharedPtr<const Syntax> rule;
    REQUIRE_NOTHROW(rule = engine->compileJson(syntax, true));
    REQUIRE(rule != nullptr);

    HighlightResult highlight;
    REQUIRE_NOTHROW(highlight = engine->highlightText("inlineSparseSubState", "<tag>"));
    REQUIRE(highlight.lines.size() == 1);
    REQUIRE(highlight.tokensOfLine(0).size() == 2);
    CHECK(highlight.tokensOfLine(0)[0].style_id > 0);
    CHECK(highlight.tokensOfLine(0)[1].style_id > 0);
  }
}

TEST_CASE("importSyntax with #ifdef is controlled by macros") {
  const U8String source_syntax = R"({
  "name": "sourceLang",
  "fileSuffixes": [".src"],
  "states": {
    "default": [
      { "pattern": "\\b(foo)\\b", "styles": [1, "keyword"] }
    ]
  }
})";
  const U8String host_syntax = R"({
  "name": "hostIfdef",
  "fileSuffixes": [".hid"],
  "states": {
    "default": [
      { "pattern": "\\b(bar)\\b", "styles": [1, "number"] },
      { "importSyntax": "sourceLang", "#ifdef": "FEATURE_X" }
    ]
  }
})";

  SECTION("Without macro only host rules are active") {
    SharedPtr<Engine> engine = makeTestEngine();
    REQUIRE_NOTHROW(engine->compileJson(source_syntax));
    REQUIRE_NOTHROW(engine->compileJson(host_syntax));
    HighlightResult highlight = engine->highlightText("hostIfdef", "foo bar");

    std::unordered_set<int32_t> style_ids;
    for (const Token& tok : highlight.tokens) {
    style_ids.insert(tok.style_id);
  }
    REQUIRE(style_ids.find(3) != style_ids.end()); // number from host syntax
    REQUIRE(style_ids.find(1) == style_ids.end()); // keyword from source syntax should be absent
  }

  SECTION("With macro imported rules are active") {
    SharedPtr<Engine> engine = makeTestEngine();
    engine->defineMacro("FEATURE_X");
    REQUIRE_NOTHROW(engine->compileJson(source_syntax));
    REQUIRE_NOTHROW(engine->compileJson(host_syntax));
    HighlightResult highlight = engine->highlightText("hostIfdef", "foo bar");

    std::unordered_set<int32_t> style_ids;
    for (const Token& tok : highlight.tokens) {
    style_ids.insert(tok.style_id);
  }
    REQUIRE(style_ids.find(3) != style_ids.end()); // number from host syntax
    REQUIRE(style_ids.find(1) != style_ids.end()); // keyword from source syntax should be present
  }
}

TEST_CASE("Inline-style syntax produces inline style palette entries") {
  SharedPtr<Engine> engine = makeTestEngine();

  SharedPtr<const Syntax> syntax;
  REQUIRE_NOTHROW(syntax = engine->compileFile(syntaxPath("tiecode-inlineStyle.json"), true));
  REQUIRE(syntax != nullptr);
  REQUIRE(syntax->hasInlineStyles());

  HighlightResult highlight = engine->highlightText("tiecode", "类 示例\n");
  REQUIRE(highlight.spanCount() > 0);

  bool has_inline_style = false;
  for (const Token& tok : highlight.tokens) {
    Style st = syntax->palette().style(tok.style_id);
    if (st.foreground != 0 || st.background != 0 || st.isBold() || st.isItalic() || st.isStrikethrough()) {
      has_inline_style = true;
    }
  }
  REQUIRE(has_inline_style);
}

TEST_CASE("Nested variables expand transitively regardless of map order") {
  SharedPtr<Engine> engine = makeTestEngine();
  const U8String syntax = R"JSON({
  "name": "nestedVarLang",
  "fileSuffixes": [".nvl"],
  "variables": {
    "deepRef": "(#)(${midRef})",
    "midRef": "${baseStart}${basePart}",
    "baseStart": "[A-Za-z_]",
    "basePart": "[A-Za-z0-9_]*",
    "cycleA": "${cycleB}",
    "cycleB": "${cycleA}"
  },
  "states": {
    "default": [
      { "pattern": "${deepRef}", "styles": [1, "punctuation", 2, "variable"] }
    ]
  }
})JSON";

  REQUIRE_NOTHROW(engine->compileJson(syntax));
  HighlightResult highlight = engine->highlightText("nestedVarLang", "#hello_123");
  REQUIRE(highlight.lines.size() == 1);
  CHECK(styleAtColumn(highlight, 0, 0) == 8); // '#' punctuation
  CHECK(styleAtColumn(highlight, 0, 1) == 7); // 'hello_123' variable
}
