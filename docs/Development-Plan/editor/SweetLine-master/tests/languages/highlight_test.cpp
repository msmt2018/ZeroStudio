#include <filesystem>
#include <catch2/catch_amalgamated.hpp>
#include "sweetline/sweetline.h"
#include "sweetline/util.h"
#include "../test_helpers.h"

using namespace NS_SWEETLINE;
using namespace NS_SWEETLINE_TEST;

namespace {
  static const char* kKotlinSyntaxPath = SYNTAX_DIR"/kotlin.json";
  static const char* kCangjieExampleFilePath = TESTS_DIR"/files/example.cj";
  static const char* kAbnfSyntaxPath = SYNTAX_DIR"/abnf.json";
  static const char* kAsmAarch64SyntaxPath = SYNTAX_DIR"/asm-aarch64.json";
  static const char* kAsmAttSyntaxPath = SYNTAX_DIR"/asm-att.json";
  static const char* kAsmIntelSyntaxPath = SYNTAX_DIR"/asm-intel.json";
  static const char* kBatchSyntaxPath = SYNTAX_DIR"/batch.json";
  static const char* kBrainfuckSyntaxPath = SYNTAX_DIR"/brainfuck.json";
  static const char* kCangjieSyntaxPath = SYNTAX_DIR"/cangjie.json";
  static const char* kDtsSyntaxPath = SYNTAX_DIR"/dts.json";
  static const char* kGlslSyntaxPath = SYNTAX_DIR"/glsl.json";
  static const char* kGroovySyntaxPath = SYNTAX_DIR"/groovy.json";
  static const char* kHlslSyntaxPath = SYNTAX_DIR"/hlsl.json";
  static const char* kJavascriptSyntaxPath = SYNTAX_DIR"/javascript.json";
  static const char* kJsxSyntaxPath = SYNTAX_DIR"/jsx.json";
  static const char* kJasmSyntaxPath = SYNTAX_DIR"/jasm.json";
  static const char* kTsxSyntaxPath = SYNTAX_DIR"/tsx.json";
  static const char* kTypescriptSyntaxPath = SYNTAX_DIR"/typescript.json";
  static const char* kCssSyntaxPath = SYNTAX_DIR"/css.json";
  static const char* kScssSyntaxPath = SYNTAX_DIR"/scss.json";
  static const char* kLessSyntaxPath = SYNTAX_DIR"/less.json";
  static const char* kJsonSyntaxPath = SYNTAX_DIR"/json-sweetline.json";
  static const char* kJsoncSyntaxPath = SYNTAX_DIR"/jsonc.json";
  static const char* kJson5SyntaxPath = SYNTAX_DIR"/json5.json";
  static const char* kCmakeSyntaxPath = SYNTAX_DIR"/cmake.json";
  static const char* kDockerfileSyntaxPath = SYNTAX_DIR"/dockerfile.json";
  static const char* kMakefileSyntaxPath = SYNTAX_DIR"/makefile.json";
  static const char* kPropertiesSyntaxPath = SYNTAX_DIR"/properties.json";
  static const char* kEnvSyntaxPath = SYNTAX_DIR"/env.json";
  static const char* kProtobufSyntaxPath = SYNTAX_DIR"/protobuf.json";
  static const char* kGraphqlSyntaxPath = SYNTAX_DIR"/graphql.json";
  static const char* kNginxSyntaxPath = SYNTAX_DIR"/nginx.json";
  static const char* kNixSyntaxPath = SYNTAX_DIR"/nix.json";
  static const char* kGitignoreSyntaxPath = SYNTAX_DIR"/gitignore.json";
  static const char* kDiffSyntaxPath = SYNTAX_DIR"/diff.json";
  static const char* kRubySyntaxPath = SYNTAX_DIR"/ruby.json";
  static const char* kHclSyntaxPath = SYNTAX_DIR"/hcl.json";
  static const char* kShellSyntaxPath = SYNTAX_DIR"/shell.json";
  static const char* kSmaliSyntaxPath = SYNTAX_DIR"/smali.json";
  static const char* kSvgSyntaxPath = SYNTAX_DIR"/svg.json";
  static const char* kTerraformSyntaxPath = SYNTAX_DIR"/terraform.json";
  static const char* kVueSyntaxPath = SYNTAX_DIR"/vue.json";
  static const char* kXmlSyntaxPath = SYNTAX_DIR"/xml.json";
  static const char* kZigSyntaxPath = SYNTAX_DIR"/zig.json";
  static const char* kSvelteSyntaxPath = SYNTAX_DIR"/svelte.json";
}

TEST_CASE("Kotlin declaration keywords stay keyword style") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kKotlinSyntaxPath));
  const U8String code = "enum class Color\n"
                        "abstract class Type<T>\n"
                        "interface Service\n"
                        "abstract interface class Weird<T>\n";
  HighlightResult highlight = engine->highlightText("kotlin", code);
  REQUIRE(highlight.lines.size() >= 4);

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kClass = 5;

  CHECK(styleAtColumn(highlight, 0, 0) == kKeyword);   // enum
  CHECK(styleAtColumn(highlight, 0, 5) == kKeyword);   // class
  CHECK(styleAtColumn(highlight, 0, 11) == kClass);    // Color

  CHECK(styleAtColumn(highlight, 1, 0) == kKeyword);   // abstract
  CHECK(styleAtColumn(highlight, 1, 9) == kKeyword);   // class
  CHECK(styleAtColumn(highlight, 1, 15) == kClass);    // Type

  CHECK(styleAtColumn(highlight, 2, 0) == kKeyword);   // interface
  CHECK(styleAtColumn(highlight, 2, 10) == kClass);    // Service

  CHECK(styleAtColumn(highlight, 3, 0) == kKeyword);   // abstract
  CHECK(styleAtColumn(highlight, 3, 9) == kKeyword);   // interface
  CHECK(styleAtColumn(highlight, 3, 19) == kKeyword);  // class
  CHECK(styleAtColumn(highlight, 3, 25) == kClass);    // Weird
}

TEST_CASE("CSS family keeps selectors, properties, variables, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kCssSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kScssSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kLessSyntaxPath));

  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kProperty = 13;
  constexpr int32_t kSelector = 15;
  constexpr int32_t kUrl = 16;

  HighlightResult cssHighlight = engine->highlightText("css", 
    ".card:hover {\n"
    "  content: \"https://example.com\";\n"
    "}\n");
  CHECK(styleAtColumn(cssHighlight, 0, 1) == kClass);
  CHECK(styleAtColumn(cssHighlight, 0, 6) == kSelector);
  CHECK(styleAtColumn(cssHighlight, 1, 2) == kProperty);
  CHECK(styleAtColumn(cssHighlight, 1, 12) == kUrl);

  HighlightResult scssHighlight = engine->highlightText("scss", 
    "$accent-color: #fff;\n"
    "@mixin badge($radius) {\n"
    "  border-radius: $radius;\n"
    "  content: \"See #{$accent-color}\";\n"
    "}\n");
  CHECK(styleAtColumn(scssHighlight, 0, 0) == kVariable);
  CHECK(styleAtColumn(scssHighlight, 1, 0) == 1);
  CHECK(styleAtColumn(scssHighlight, 1, 7) == kMethod);
  CHECK(styleAtColumn(scssHighlight, 2, 2) == kProperty);
  CHECK(styleAtColumn(scssHighlight, 2, 17) == kVariable);
  CHECK(styleAtColumn(scssHighlight, 3, 18) == kAnnotation);

  HighlightResult lessHighlight = engine->highlightText("less", 
    "@brand-color: #409eff;\n"
    ".button(@radius) {\n"
    "  color: @brand-color;\n"
    "  content: \"https://cdn.example.com\";\n"
    "}\n");
  CHECK(styleAtColumn(lessHighlight, 0, 0) == kVariable);
  CHECK(styleAtColumn(lessHighlight, 1, 1) == kMethod);
  CHECK(styleAtColumn(lessHighlight, 1, 9) == kVariable);
  CHECK(styleAtColumn(lessHighlight, 2, 2) == kProperty);
  CHECK(styleAtColumn(lessHighlight, 2, 9) == kVariable);
  CHECK(styleAtColumn(lessHighlight, 3, 12) == kUrl);
}

TEST_CASE("JSON, JSONC, and JSON5 keep keys, values, numbers, comments, and builtins distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kJsonSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kJsoncSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kJson5SyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kNumber = 3;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kUrl = 16;

  HighlightResult jsonHighlight = engine->highlightText("json", 
    "{\n"
    "  \"enabled\": true,\n"
    "  \"fallback\": null\n"
    "}\n");
  CHECK(styleAtColumn(jsonHighlight, 1, 3) == kKeyword);
  CHECK(styleAtColumn(jsonHighlight, 1, 13) == kKeyword);
  CHECK(styleAtColumn(jsonHighlight, 2, 14) == kKeyword);

  HighlightResult jsoncHighlight = engine->highlightText("jsonc", 
    "{\n"
    "  \"site\": \"https://example.com\",\n"
    "  \"enabled\": true,\n"
    "  // mirror https://mirror.example.com\n"
    "}\n");
  CHECK(styleAtColumn(jsoncHighlight, 1, 3) == kKeyword);
  CHECK(styleAtColumn(jsoncHighlight, 1, 11) == kUrl);
  CHECK(styleAtColumn(jsoncHighlight, 2, 13) == kKeyword);
  CHECK(styleAtColumn(jsoncHighlight, 3, 12) == kUrl);

  HighlightResult json5Highlight = engine->highlightText("json5", 
    "{\n"
    "  theme: 'midnight',\n"
    "  special: Infinity,\n"
    "  ratio: .75\n"
    "}\n");
  CHECK(styleAtColumn(json5Highlight, 1, 2) == kKeyword);
  CHECK(styleAtColumn(json5Highlight, 2, 11) == kBuiltin);
  CHECK(styleAtColumn(json5Highlight, 3, 9) == kNumber);
}

TEST_CASE("Config syntaxes keep commands, keys, variables, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kCmakeSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kDockerfileSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kMakefileSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kPropertiesSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kEnvSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kUrl = 16;
  constexpr int32_t kSelector = 15;

  HighlightResult cmakeHighlight = engine->highlightText("cmake", 
    "set(APP_DOCS_URL \"https://example.com\")\n"
    "if(DEFINED APP_DOCS_URL)\n");
  CHECK(styleAtColumn(cmakeHighlight, 0, 0) == kMethod);
  CHECK(styleAtColumn(cmakeHighlight, 0, 4) == kVariable);
  CHECK(styleAtColumn(cmakeHighlight, 0, 18) == kUrl);
  CHECK(styleAtColumn(cmakeHighlight, 1, 0) == kKeyword);

  HighlightResult dockerHighlight = engine->highlightText("dockerfile", 
    "FROM alpine:3.20 AS base\n"
    "ENV APP_HOME=/opt/app\n"
    "ADD https://example.com/config.json ./config.json\n");
  CHECK(styleAtColumn(dockerHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(dockerHighlight, 0, 20) == kClass);
  CHECK(styleAtColumn(dockerHighlight, 1, 4) == kVariable);
  CHECK(styleAtColumn(dockerHighlight, 2, 4) == kUrl);

  HighlightResult makeHighlight = engine->highlightText("makefile", 
    "APP := app\n"
    "build/$(APP): src/main.cpp\n"
    "\t@echo \"https://example.com\"\n");
  CHECK(styleAtColumn(makeHighlight, 0, 0) == kVariable);
  CHECK(styleAtColumn(makeHighlight, 1, 0) == kSelector);
  CHECK(styleAtColumn(makeHighlight, 2, 2) == kMethod);
  CHECK(styleAtColumn(makeHighlight, 2, 8) == kUrl);

  HighlightResult propertiesHighlight = engine->highlightText("properties", 
    "app.docs=https://example.com\n"
    "app.message=Welcome ${app.docs}\n");
  CHECK(styleAtColumn(propertiesHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(propertiesHighlight, 0, 9) == kUrl);
  CHECK(styleAtColumn(propertiesHighlight, 1, 22) == kVariable);

  HighlightResult envHighlight = engine->highlightText("env", 
    "export API_URL=\"https://api.example.com\"\n"
    "DEBUG=true # https://example.com/debug\n");
  CHECK(styleAtColumn(envHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(envHighlight, 0, 7) == kVariable);
  CHECK(styleAtColumn(envHighlight, 0, 16) == kUrl);
  CHECK(styleAtColumn(envHighlight, 1, 6) == kBuiltin);
  CHECK(styleAtColumn(envHighlight, 1, 13) == kUrl);
}

TEST_CASE("Protobuf keeps options, field metadata, rpc signatures, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kProtobufSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kProperty = 13;
  constexpr int32_t kUrl = 16;

  HighlightResult highlight = engine->highlightText("protobuf", 
    "option go_package = \"https://example.com/proto\";\n"
    "message User {\n"
    "  string name = 1 [deprecated = true];\n"
    "}\n"
    "service UserService {\n"
    "  rpc GetUser (GetUserRequest) returns (stream User);\n"
    "}\n"
    "// docs https://example.com/proto\n");

  CHECK(styleAtColumn(highlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 0, 7) == kProperty);
  CHECK(styleAtColumn(highlight, 0, 21) == kUrl);
  CHECK(styleAtColumn(highlight, 2, 9) == kVariable);
  CHECK(styleAtColumn(highlight, 2, 19) == kProperty);
  CHECK(styleAtColumn(highlight, 2, 32) == kBuiltin);
  CHECK(styleAtColumn(highlight, 5, 6) == kMethod);
  CHECK(styleAtColumn(highlight, 5, 47) == kClass);
  CHECK(styleAtColumn(highlight, 7, 8) == kUrl);
}

TEST_CASE("GraphQL keeps operation metadata, directives, variables, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kGraphqlSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kUrl = 16;

  HighlightResult highlight = engine->highlightText("graphql", 
    "\"\"\"Docs https://example.com/graphql\"\"\"\n"
    "query GetUser($id: ID!) {\n"
    "  user(id: $id) @include(if: true)\n"
    "}\n");

  CHECK(styleAtColumn(highlight, 0, 8) == kUrl);
  CHECK(styleAtColumn(highlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 1, 6) == kClass);
  CHECK(styleAtColumn(highlight, 1, 15) == kVariable);
  CHECK(styleAtColumn(highlight, 2, 2) == kMethod);
  CHECK(styleAtColumn(highlight, 2, 12) == kVariable);
  CHECK(styleAtColumn(highlight, 2, 17) == kAnnotation);
  CHECK(styleAtColumn(highlight, 2, 29) == kBuiltin);
}

TEST_CASE("Infra syntaxes keep block heads, properties, traversals, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kHclSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kTerraformSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kClass = 5;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kProperty = 13;
  constexpr int32_t kUrl = 16;

  HighlightResult hclHighlight = engine->highlightText("hcl", 
    "service \"api\" \"primary\" {\n"
    "  endpoint = \"https://api.example.com\"\n"
    "  command  = format(\"%s-%s\", local.service_name, \"v1\")\n"
    "}\n");
  CHECK(styleAtColumn(hclHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(hclHighlight, 0, 9) == kClass);
  CHECK(styleAtColumn(hclHighlight, 1, 2) == kProperty);
  CHECK(styleAtColumn(hclHighlight, 1, 14) == kUrl);
  CHECK(styleAtColumn(hclHighlight, 2, 13) == kBuiltin);

  HighlightResult terraformHighlight = engine->highlightText("terraform", 
    "resource \"aws_s3_bucket\" \"logs\" {\n"
    "  bucket = local.name\n"
    "}\n");
  CHECK(styleAtColumn(terraformHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(terraformHighlight, 0, 10) == kClass);
  CHECK(styleAtColumn(terraformHighlight, 1, 2) == kProperty);
}

TEST_CASE("Markup component syntaxes keep directives, bindings, scripts, styles, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kJavascriptSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kJsxSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kTypescriptSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kTsxSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kCssSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kScssSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kLessSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kVueSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kSvelteSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kClass = 5;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kProperty = 13;
  constexpr int32_t kUrl = 16;

  HighlightResult vueHighlight = engine->highlightText("vue", 
    "<DemoCard :href=\"profileUrl\" title=\"https://example.com\">\n"
    "  {{ total }}\n"
    "</DemoCard>\n"
    "<script setup lang=\"ts\">\n"
    "const total = 1;\n"
    "</script>\n"
    "<style scoped lang=\"scss\">\n"
    ".card { content: \"https://example.com\"; }\n"
    "</style>\n");
  CHECK(styleAtColumn(vueHighlight, 0, 1) == kClass);
  CHECK(styleAtColumn(vueHighlight, 0, 10) == kAnnotation);
  CHECK(styleAtColumn(vueHighlight, 0, 29) == kProperty);
  CHECK(styleAtColumn(vueHighlight, 0, 36) == kUrl);
  CHECK(styleAtColumn(vueHighlight, 1, 5) == kAnnotation);
  CHECK(styleAtColumn(vueHighlight, 4, 0) == kKeyword);
  CHECK(styleAtColumn(vueHighlight, 7, 8) == kProperty);
  CHECK(styleAtColumn(vueHighlight, 7, 18) == kUrl);

  HighlightResult svelteHighlight = engine->highlightText("svelte", 
    "<!-- docs https://example.com -->\n"
    "<button on:click={increment} title=\"https://example.com\" class:active={count > 0}>\n"
    "  Count {count}\n"
    "</button>\n"
    "<script lang=\"ts\">\n"
    "const count = 1;\n"
    "</script>\n");
  CHECK(styleAtColumn(svelteHighlight, 0, 10) == kUrl);
  CHECK(styleAtColumn(svelteHighlight, 1, 8) == kAnnotation);
  CHECK(styleAtColumn(svelteHighlight, 1, 29) == kProperty);
  CHECK(styleAtColumn(svelteHighlight, 1, 36) == kUrl);
  CHECK(styleAtColumn(svelteHighlight, 1, 57) == kAnnotation);
  CHECK(styleAtColumn(svelteHighlight, 2, 10) == kAnnotation);
  CHECK(styleAtColumn(svelteHighlight, 5, 0) == kKeyword);
}

TEST_CASE("Ops syntaxes keep directives, globs, patch metadata, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kNginxSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kGitignoreSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kDiffSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kComment = 4;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kSelector = 15;
  constexpr int32_t kUrl = 16;

  HighlightResult nginxHighlight = engine->highlightText("nginx", 
    "location ~* ^/assets/ {\n"
    "  proxy_pass https://api.example.com;\n"
    "}\n");
  CHECK(styleAtColumn(nginxHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(nginxHighlight, 0, 9) == kAnnotation);
  CHECK(styleAtColumn(nginxHighlight, 1, 2) == kKeyword);
  CHECK(styleAtColumn(nginxHighlight, 1, 13) == kUrl);

  HighlightResult gitignoreHighlight = engine->highlightText("gitignore", 
    "!/dist/keep.txt\n"
    "**/node_modules/\n");
  CHECK(styleAtColumn(gitignoreHighlight, 0, 0) == kAnnotation);
  CHECK(styleAtColumn(gitignoreHighlight, 0, 2) == kSelector);
  CHECK(styleAtColumn(gitignoreHighlight, 1, 0) == kBuiltin);
  CHECK(styleAtColumn(gitignoreHighlight, 1, 3) == kSelector);

  HighlightResult diffHighlight = engine->highlightText("diff", 
    "@@ -1,1 +1,2 @@ title\n"
    "+https://example.com\n"
    "-removed\n");
  CHECK(styleAtColumn(diffHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(diffHighlight, 1, 1) == kUrl);
  CHECK(styleAtColumn(diffHighlight, 2, 1) == kComment);
}

TEST_CASE("Ruby keeps operator defs, regexes, heredocs, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kRubySyntaxPath));

  constexpr int32_t kMethod = 6;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kUrl = 16;

  HighlightResult highlight = engine->highlightText("ruby", 
    "class Demo\n"
    "  def []=(key, value)\n"
    "  end\n"
    "\n"
    "  def call\n"
    "    %q{https://example.com}\n"
    "    %r{https://example.com/items/\\\\d+}i\n"
    "    note = <<~TEXT\n"
    "https://example.com/docs\n"
    "TEXT\n"
    "  end\n"
    "end\n");

  CHECK(styleAtColumn(highlight, 1, 6) == kMethod);
  CHECK(styleAtColumn(highlight, 5, 4) == 2);
  CHECK(styleAtColumn(highlight, 6, 4) == kAnnotation);
  CHECK(styleAtColumn(highlight, 8, 0) == kUrl);
}

TEST_CASE("Grammar syntaxes keep comments, loops, descriptors, and interpolation distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kAbnfSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kBrainfuckSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kJasmSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kNixSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kComment = 4;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPunctuation = 8;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kProperty = 13;
  constexpr int32_t kString = 2;

  HighlightResult abnfHighlight = engine->highlightText("abnf", 
    "rule = [item ; note\n"
    " ] / %x41-5A\n");
  CHECK(styleAtColumn(abnfHighlight, 0, 0) == kVariable);
  CHECK(styleAtColumn(abnfHighlight, 0, 7) == kPunctuation);
  CHECK(styleAtColumn(abnfHighlight, 0, 13) == kComment);
  CHECK(styleAtColumn(abnfHighlight, 1, 1) == kPunctuation);
  CHECK(styleAtColumn(abnfHighlight, 1, 3) == kPunctuation);
  CHECK(styleAtColumn(abnfHighlight, 1, 5) == 3);

  HighlightResult brainfuckHighlight = engine->highlightText("brainfuck", "]+[->+<] note\n");
  CHECK(styleAtColumn(brainfuckHighlight, 0, 0) == kPunctuation);
  CHECK(styleAtColumn(brainfuckHighlight, 0, 1) == kKeyword);
  CHECK(styleAtColumn(brainfuckHighlight, 0, 2) == kPunctuation);
  CHECK(styleAtColumn(brainfuckHighlight, 0, 7) == kPunctuation);
  CHECK(styleAtColumn(brainfuckHighlight, 0, 9) == kComment);

  HighlightResult jasmHighlight = engine->highlightText("jasm", 
    "Method \"main\":\"()V\" public static {\n"
    "@interface com/example/MyAnno {\n");
  CHECK(styleAtColumn(jasmHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(jasmHighlight, 0, 8) == kMethod);
  CHECK(styleAtColumn(jasmHighlight, 0, 20) == kKeyword);
  CHECK(styleAtColumn(jasmHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(jasmHighlight, 1, 11) == 5);

  HighlightResult nixHighlight = engine->highlightText("nix", 
    "config = import <nixpkgs> // { value = \"${name}\"; };\n"
    "size = builtins.length list;\n");
  CHECK(styleAtColumn(nixHighlight, 0, 0) == kProperty);
  CHECK(styleAtColumn(nixHighlight, 0, 9) == kKeyword);
  CHECK(styleAtColumn(nixHighlight, 0, 16) == kString);
  CHECK(styleAtColumn(nixHighlight, 0, 26) == kPunctuation);
  CHECK(styleAtColumn(nixHighlight, 0, 42) == kVariable);
  CHECK(styleAtColumn(nixHighlight, 1, 7) == kBuiltin);
  CHECK(styleAtColumn(nixHighlight, 1, 16) == kMethod);
}

TEST_CASE("Shader syntaxes keep directives, resources, and semantics distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kGlslSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kHlslSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kComment = 4;
  constexpr int32_t kClass = 5;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPreprocessor = 11;
  constexpr int32_t kAnnotation = 9;

  HighlightResult glslHighlight = engine->highlightText("glsl", 
    "#version 450 core\n"
    "layout(location = 0) out vec4 FragColor;\n"
    "uniform samplerCubeArrayShadow shadowMap;\n"
    "gl_Position = vec4(1.0);\n"
    "// hello\n"
    "struct Light { vec3 pos; };\n");
  CHECK(styleAtColumn(glslHighlight, 0, 0) == kPreprocessor);
  CHECK(styleAtColumn(glslHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(glslHighlight, 1, 25) == kBuiltin);
  CHECK(styleAtColumn(glslHighlight, 2, 8) == kBuiltin);
  CHECK(styleAtColumn(glslHighlight, 3, 0) == kVariable);
  CHECK(styleAtColumn(glslHighlight, 3, 14) == kBuiltin);
  CHECK(styleAtColumn(glslHighlight, 4, 0) == kComment);
  CHECK(styleAtColumn(glslHighlight, 5, 0) == kKeyword);
  CHECK(styleAtColumn(glslHighlight, 5, 7) == kClass);

  HighlightResult hlslHighlight = engine->highlightText("hlsl", 
    "#include \"common.hlsl\"\n"
    "Texture2DMS tex : register(t0);\n"
    "float4 color : SV_TARGET;\n"
    "// hello\n"
    "struct Light { float3 pos : POSITION; };\n");
  CHECK(styleAtColumn(hlslHighlight, 0, 0) == kPreprocessor);
  CHECK(styleAtColumn(hlslHighlight, 1, 0) == kBuiltin);
  CHECK(styleAtColumn(hlslHighlight, 1, 18) == kKeyword);
  CHECK(styleAtColumn(hlslHighlight, 1, 27) == kAnnotation);
  CHECK(styleAtColumn(hlslHighlight, 2, 0) == kBuiltin);
  CHECK(styleAtColumn(hlslHighlight, 2, 15) == kAnnotation);
  CHECK(styleAtColumn(hlslHighlight, 3, 0) == kComment);
  CHECK(styleAtColumn(hlslHighlight, 4, 0) == kKeyword);
  CHECK(styleAtColumn(hlslHighlight, 4, 7) == kClass);
}

TEST_CASE("Assembly dialect syntaxes keep directives, labels, and registers distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kAsmAttSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kAsmAarch64SyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kAsmIntelSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kComment = 4;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kPreprocessor = 11;
  constexpr int32_t kMacro = 12;
  constexpr int32_t kAnnotation = 9;

  HighlightResult attHighlight = engine->highlightText("asm-att", 
    ".globl _start\n"
    ".Ltmp0:\n"
    "  vmovaps %zmm16, %zmm17\n"
    "  leaq label(%rip), %rax\n");
  CHECK(styleAtColumn(attHighlight, 0, 1) == kPreprocessor);
  CHECK(styleAtColumn(attHighlight, 1, 0) == kMethod);
  CHECK(styleAtColumn(attHighlight, 2, 11) == kBuiltin);
  CHECK(styleAtColumn(attHighlight, 3, 2) == kKeyword);

  HighlightResult aarch64Highlight = engine->highlightText("asm-aarch64", 
    "@ just comment\n"
    "#ifdef DEBUG\n"
    ".globl _start\n"
    "_start:\n"
    "  adrp x0, _msg@PAGE\n"
    "#endif\n");
  CHECK(styleAtColumn(aarch64Highlight, 0, 0) == kComment);
  CHECK(styleAtColumn(aarch64Highlight, 1, 0) == kPreprocessor);
  CHECK(styleAtColumn(aarch64Highlight, 2, 1) == kPreprocessor);
  CHECK(styleAtColumn(aarch64Highlight, 3, 0) == kMethod);
  CHECK(styleAtColumn(aarch64Highlight, 4, 7) == kBuiltin);
  CHECK(styleAtColumn(aarch64Highlight, 4, 16) == kAnnotation);

  HighlightResult intelHighlight = engine->highlightText("asm-intel", 
    "%define SIZE 4\n"
    "section .data\n"
    "loop.start:\n"
    "  mov zmm31, [rbp+16] ; comment\n");
  CHECK(styleAtColumn(intelHighlight, 0, 1) == kMacro);
  CHECK(styleAtColumn(intelHighlight, 1, 0) == kPreprocessor);
  CHECK(styleAtColumn(intelHighlight, 2, 0) == kMethod);
  CHECK(styleAtColumn(intelHighlight, 3, 6) == kBuiltin);
  CHECK(styleAtColumn(intelHighlight, 3, 14) == kBuiltin);
  CHECK(styleAtColumn(intelHighlight, 3, 18) == 3);
  CHECK(styleAtColumn(intelHighlight, 3, 23) == kComment);
}

TEST_CASE("DTS keeps hash-prefixed and boolean properties distinct from node names") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kDtsSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kProperty = 13;

  HighlightResult highlight = engine->highlightText("dts", 
    "/dts-v1/;\n"
    "/ {\n"
    "  #address-cells = <2>;\n"
    "  status;\n"
    "  /delete-property/ #size-cells;\n"
    "};\n");
  CHECK(styleAtColumn(highlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 2, 2) == kProperty);
  CHECK(styleAtColumn(highlight, 3, 2) == kProperty);
  CHECK(styleAtColumn(highlight, 4, 20) == kProperty);
  CHECK(styleAtColumn(highlight, 4, 31) == 8);
}

TEST_CASE("Smali keeps directives, descriptors, and member references distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kSmaliSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kClass = 5;
  constexpr int32_t kProperty = 13;

  HighlightResult highlight = engine->highlightText("smali", 
    ".field private counter:I\n"
    ".method public constructor <init>()V\n"
    ".end method\n"
    "iget-object v0, p0, Lfoo/bar/Baz;->field-name:Ljava/lang/String;\n"
    "Lcom/example/Foo;->counter:I\n"
    "Lcom/example/Foo;->name()V\n");
  CHECK(styleAtColumn(highlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 0, 15) == kProperty);
  CHECK(styleAtColumn(highlight, 0, 23) == kBuiltin);
  CHECK(styleAtColumn(highlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 1, 8) == kKeyword);
  CHECK(styleAtColumn(highlight, 1, 27) == kMethod);
  CHECK(styleAtColumn(highlight, 1, 35) == kBuiltin);
  CHECK(styleAtColumn(highlight, 3, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 3, 35) == kProperty);
  CHECK(styleAtColumn(highlight, 3, 46) == kClass);
  CHECK(styleAtColumn(highlight, 4, 0) == kClass);
  CHECK(styleAtColumn(highlight, 4, 19) == kProperty);
  CHECK(styleAtColumn(highlight, 5, 19) == kMethod);
}

TEST_CASE("Zig keeps control keywords, line strings, and member access distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kZigSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kNumber = 3;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPunctuation = 8;
  constexpr int32_t kClass = 5;
  constexpr int32_t kProperty = 13;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kString = 2;

  HighlightResult highlight = engine->highlightText("zig", 
    "defer _ = 1;\n"
    "const Point = struct { x: i32 };\n"
    "const p = Point{ .x = 1 };\n"
    "const rgb = Color.red.toRgb();\n"
    "const value = 1.25;\n"
    "\\\\line string\n");
  CHECK(styleAtColumn(highlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 0, 6) == kVariable);
  CHECK(styleAtColumn(highlight, 1, 6) == kClass);
  CHECK(styleAtColumn(highlight, 1, 14) == kKeyword);
  CHECK(styleAtColumn(highlight, 2, 10) == kClass);
  CHECK(styleAtColumn(highlight, 2, 18) == kProperty);
  CHECK(styleAtColumn(highlight, 3, 12) == kClass);
  CHECK(styleAtColumn(highlight, 3, 18) == kProperty);
  CHECK(styleAtColumn(highlight, 3, 22) == kMethod);
  CHECK(styleAtColumn(highlight, 4, 12) == kPunctuation);
  CHECK(styleAtColumn(highlight, 4, 14) == kNumber);
  CHECK(styleAtColumn(highlight, 5, 0) == kString);
}

TEST_CASE("Batch comments only trigger for line-leading comment forms") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kBatchSyntaxPath));

  constexpr int32_t kComment = 4;

  HighlightResult highlight = engine->highlightText("batch", 
    "echo rem\n"
    "set VALUE=prefix::suffix\n"
    "REM real comment\n");
  CHECK(styleAtColumn(highlight, 0, 5) != kComment);
  CHECK(styleAtColumn(highlight, 1, 16) != kComment);
  CHECK(styleAtColumn(highlight, 2, 0) == kComment);
}

TEST_CASE("R and Julia keep package calls, macros, builtins, and URLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/r.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/julia.json"));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kString = 2;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kMacro = 12;
  constexpr int32_t kUrl = 16;

  HighlightResult rHighlight = engine->highlightText("r", 
    "stats::median(values)\n"
    "value <- function(x, y = 1) x + y\n"
    "flag <- TRUE\n"
    "text <- \"https://example.com/r\"\n");
  CHECK(styleAtColumn(rHighlight, 0, 0) == kClass);
  CHECK(styleAtColumn(rHighlight, 0, 7) == kMethod);
  CHECK(styleAtColumn(rHighlight, 1, 0) == kMethod);
  CHECK(styleAtColumn(rHighlight, 1, 9) == kKeyword);
  CHECK(styleAtColumn(rHighlight, 3, 9) == kUrl);

  HighlightResult juliaHighlight = engine->highlightText("julia", 
    "@show value\n"
    "struct Point{T<:Real}\n"
    "cmd = `echo $value`\n"
    "text = \"https://example.com/julia\"\n");
  CHECK(styleAtColumn(juliaHighlight, 0, 1) == kMacro);
  CHECK(styleAtColumn(juliaHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(juliaHighlight, 1, 7) == kClass);
  CHECK(styleAtColumn(juliaHighlight, 2, 6) == kString);
  CHECK(styleAtColumn(juliaHighlight, 3, 8) == kUrl);
}

TEST_CASE("Julia keeps local bindings, typed defaults, where generics, and strings styled") {
  SharedPtr<Engine> engine = makeTestEngine();
  constexpr int32_t kKeyword = 1;
  constexpr int32_t kString = 2;
  constexpr int32_t kClass = 5;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPunctuation = 8;

  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/julia.json"));

  U8String code_txt = FileUtil::readString(TESTS_DIR"/files/example.jl");
  REQUIRE_FALSE(code_txt.empty());

  SharedPtr<Document> document = makeSharedPtr<Document>("example.jl", code_txt);
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  HighlightResult highlight = analyzer->analyze();
  REQUIRE(highlight.lines.size() >= 143);

  CHECK(styleAtColumn(highlight, 20, 8) == kKeyword);
  CHECK(styleAtColumn(highlight, 20, 14) == kVariable);
  CHECK(styleAtColumn(highlight, 20, 20) == kPunctuation);
  CHECK(styleAtColumn(highlight, 46, 46) == kVariable);
  CHECK(styleAtColumn(highlight, 46, 71) == kPunctuation);
  CHECK(styleAtColumn(highlight, 46, 73) == kString);
  CHECK(styleAtColumn(highlight, 54, 50) == kPunctuation);
  CHECK(styleAtColumn(highlight, 54, 71) == kPunctuation);
  CHECK(styleAtColumn(highlight, 64, 44) == kKeyword);
  CHECK(styleAtColumn(highlight, 64, 51) == kClass);
  CHECK(styleAtColumn(highlight, 72, 14) == kKeyword);
  CHECK(styleAtColumn(highlight, 101, 12) == kString);
  CHECK(styleAtColumn(highlight, 105, 16) == kString);
  CHECK(styleAtColumn(highlight, 112, 68) == kKeyword);
  CHECK(styleAtColumn(highlight, 112, 75) == kClass);
  CHECK(styleAtColumn(highlight, 142, 4) == kKeyword);
  CHECK(styleAtColumn(highlight, 142, 8) == kVariable);
  CHECK(styleAtColumn(highlight, 142, 14) == kPunctuation);
}

TEST_CASE("R and Perl sample calls keep method names, punctuation, and sigils distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  constexpr int32_t kKeyword = 1;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPunctuation = 8;
  constexpr int32_t kBuiltin = 10;

  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/r.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/perl.json"));

  U8String rCode = FileUtil::readString(TESTS_DIR"/files/example.r");
  REQUIRE_FALSE(rCode.empty());
  SharedPtr<Document> rDocument = makeSharedPtr<Document>("example.r", rCode);
  UniquePtr<DocumentAnalyzer> rAnalyzer = engine->createDocumentAnalyzer(rDocument);
  REQUIRE(rAnalyzer != nullptr);
  HighlightResult rHighlight = rAnalyzer->analyze();
  CHECK(styleAtColumn(rHighlight, 128, 16) == kMethod);
  CHECK(styleAtColumn(rHighlight, 128, 32) == kPunctuation);
  CHECK(styleAtColumn(rHighlight, 149, 15) == kBuiltin);
  CHECK(styleAtColumn(rHighlight, 149, 21) == kPunctuation);
  CHECK(styleAtColumn(rHighlight, 149, 49) == kKeyword);
  CHECK(styleAtColumn(rHighlight, 149, 57) == kPunctuation);
  CHECK(styleAtColumn(rHighlight, 160, 11) == kBuiltin);
  CHECK(styleAtColumn(rHighlight, 160, 17) == kPunctuation);
  CHECK(styleAtColumn(rHighlight, 164, 24) == kMethod);
  CHECK(styleAtColumn(rHighlight, 164, 29) == kPunctuation);

  U8String perlCode = FileUtil::readString(TESTS_DIR"/files/example.pl");
  REQUIRE_FALSE(perlCode.empty());
  SharedPtr<Document> perlDocument = makeSharedPtr<Document>("example.pl", perlCode);
  UniquePtr<DocumentAnalyzer> perlAnalyzer = engine->createDocumentAnalyzer(perlDocument);
  REQUIRE(perlAnalyzer != nullptr);
  HighlightResult perlHighlight = perlAnalyzer->analyze();
  CHECK(styleAtColumn(perlHighlight, 84, 11) == kVariable);
  CHECK(styleAtColumn(perlHighlight, 84, 24) == kVariable);
  CHECK(styleAtColumn(perlHighlight, 84, 33) == kPunctuation);
  CHECK(styleAtColumn(perlHighlight, 175, 16) == kMethod);
  CHECK(styleAtColumn(perlHighlight, 175, 30) == kPunctuation);
  CHECK(styleAtColumn(perlHighlight, 176, 18) == kMethod);
  CHECK(styleAtColumn(perlHighlight, 176, 29) == kPunctuation);
  CHECK(styleAtColumn(perlHighlight, 176, 30) == kBuiltin);
  CHECK(styleAtColumn(perlHighlight, 176, 36) == kPunctuation);
}

TEST_CASE("Perl and Erlang keep sigils, directives, records, and regexes distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/perl.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/erlang.json"));

  constexpr int32_t kComment = 4;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPreprocessor = 11;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kUrl = 16;

  HighlightResult perlHighlight = engine->highlightText("perl", 
    "sub render {\n"
    "    my $name = \"https://example.com/perl\";\n"
    "    $name =~ qr{^\\\\w+$};\n"
    "}\n");
  CHECK(styleAtColumn(perlHighlight, 0, 4) == kMethod);
  CHECK(styleAtColumn(perlHighlight, 1, 7) == kVariable);
  CHECK(styleAtColumn(perlHighlight, 1, 17) == kUrl);
  CHECK(styleAtColumn(perlHighlight, 2, 4) == kVariable);
  CHECK(styleAtColumn(perlHighlight, 2, 13) == kAnnotation);

  HighlightResult erlangHighlight = engine->highlightText("erlang", 
    "-module(demo).\n"
    "-record(person, {name, age = 0}).\n"
    "render(#person{name = <<\"Ada\">>}) ->\n"
    "    io:format(\"https://example.com/erl~n\"),\n"
    "    ok.\n");
  CHECK(styleAtColumn(erlangHighlight, 0, 1) == kPreprocessor);
  CHECK(styleAtColumn(erlangHighlight, 1, 8) == kClass);
  CHECK(styleAtColumn(erlangHighlight, 2, 0) == kMethod);
  CHECK(styleAtColumn(erlangHighlight, 2, 8) == kClass);
  CHECK(styleAtColumn(erlangHighlight, 3, 4) == kClass);
  CHECK(styleAtColumn(erlangHighlight, 3, 15) == kUrl);
}

TEST_CASE("Starlark, Bazel, and Gradle DSLs keep block heads and calls distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/starlark.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/bazel.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/gradle.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/gradle-kts.json"));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kString = 2;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kProperty = 13;

  HighlightResult starlarkHighlight = engine->highlightText("starlark", 
    "load(\"//tools:defs.bzl\", \"demo_rule\")\n"
    "def build_demo(name):\n"
    "    return struct(enabled = True)\n");
  CHECK(styleAtColumn(starlarkHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(starlarkHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(starlarkHighlight, 1, 4) == kMethod);
  CHECK(styleAtColumn(starlarkHighlight, 2, 28) == kBuiltin);

  HighlightResult bazelHighlight = engine->highlightText("bazel", 
    "cc_binary(\n"
    "    name = \"demo\",\n"
    "    deps = [\":core\"],\n"
    ")\n");
  CHECK(styleAtColumn(bazelHighlight, 0, 0) == kMethod);
  CHECK(styleAtColumn(bazelHighlight, 1, 4) == kProperty);
  CHECK(styleAtColumn(bazelHighlight, 2, 12) == kString);

  HighlightResult gradleHighlight = engine->highlightText("gradle", 
    "plugins {\n"
    "    id 'java'\n"
    "}\n"
    "dependencies {\n"
    "    implementation 'com.google.guava:guava:1.0'\n"
    "}\n");
  CHECK(styleAtColumn(gradleHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(gradleHighlight, 1, 4) == kKeyword);
  CHECK(styleAtColumn(gradleHighlight, 3, 0) == kKeyword);
  CHECK(styleAtColumn(gradleHighlight, 4, 4) == kKeyword);

  HighlightResult gradleKtsHighlight = engine->highlightText("gradle-kts", 
    "plugins {\n"
    "    kotlin(\"jvm\") version \"2.0.21\"\n"
    "}\n"
    "tasks.register(\"demo\") {\n"
    "    doLast {\n"
    "        println(\"https://example.com\")\n"
    "    }\n"
    "}\n");
  CHECK(styleAtColumn(gradleKtsHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(gradleKtsHighlight, 1, 4) == kMethod);
  CHECK(styleAtColumn(gradleKtsHighlight, 3, 6) == kMethod);
  CHECK(styleAtColumn(gradleKtsHighlight, 5, 8) == kMethod);
}

TEST_CASE("QSharp and RISC-V keep declarations, interpolation, directives, and relocations distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/qsharp.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/asm-riscv.json"));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kPreprocessor = 11;
  constexpr int32_t kAnnotation = 9;

  HighlightResult qsharpHighlight = engine->highlightText("qsharp", 
    "newtype Angle = Double;\n"
    "newtype Pair = (Int, Int);\n"
    "function Clamp(value : Int) : Int {\n"
    "    let result = value;\n"
    "    let (first, second) = (1, 2);\n"
    "    Message($\"value={result}\");\n"
    "}\n"
    "operation Main() : Unit is Adj + Ctl {\n"
    "    Message($\"value={1}\");\n"
    "}\n");
  CHECK(styleAtColumn(qsharpHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(qsharpHighlight, 0, 8) == kClass);
  CHECK(styleAtColumn(qsharpHighlight, 0, 16) == kClass);
  CHECK(styleAtColumn(qsharpHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(qsharpHighlight, 1, 8) == kClass);
  CHECK(styleAtColumn(qsharpHighlight, 1, 17) == kClass);
  CHECK(styleAtColumn(qsharpHighlight, 2, 0) == kKeyword);
  CHECK(styleAtColumn(qsharpHighlight, 2, 9) == kMethod);
  CHECK(styleAtColumn(qsharpHighlight, 2, 15) == kVariable);
  CHECK(styleAtColumn(qsharpHighlight, 2, 23) == kClass);
  CHECK(styleAtColumn(qsharpHighlight, 2, 30) == kClass);
  CHECK(styleAtColumn(qsharpHighlight, 3, 4) == kKeyword);
  CHECK(styleAtColumn(qsharpHighlight, 3, 8) == kVariable);
  CHECK(styleAtColumn(qsharpHighlight, 4, 4) == kKeyword);
  CHECK(styleAtColumn(qsharpHighlight, 4, 9) == kVariable);
  CHECK(styleAtColumn(qsharpHighlight, 4, 16) == kVariable);
  CHECK(styleAtColumn(qsharpHighlight, 5, 4) == kMethod);
  CHECK(styleAtColumn(qsharpHighlight, 5, 20) == kAnnotation);
  CHECK(styleAtColumn(qsharpHighlight, 7, 0) == kKeyword);
  CHECK(styleAtColumn(qsharpHighlight, 7, 10) == kMethod);
  CHECK(styleAtColumn(qsharpHighlight, 7, 19) == kClass);
  CHECK(styleAtColumn(qsharpHighlight, 8, 4) == kMethod);
  CHECK(styleAtColumn(qsharpHighlight, 8, 20) == kAnnotation);

  HighlightResult riscvHighlight = engine->highlightText("asm-riscv", 
    ".globl _start\n"
    "_start:\n"
    "    auipc t0, %hi(message)\n"
    "    addi t0, t0, %lo(message)\n");
  CHECK(styleAtColumn(riscvHighlight, 0, 1) == kPreprocessor);
  CHECK(styleAtColumn(riscvHighlight, 1, 0) == kMethod);
  CHECK(styleAtColumn(riscvHighlight, 2, 10) == kBuiltin);
  CHECK(styleAtColumn(riscvHighlight, 2, 14) == kAnnotation);
  CHECK(styleAtColumn(riscvHighlight, 3, 19) == kAnnotation);
}

TEST_CASE("Elixir keeps multiline strings and directive module names styled") {
  SharedPtr<Engine> engine = makeTestEngine();
  constexpr int32_t kKeyword = 1;
  constexpr int32_t kString = 2;
  constexpr int32_t kClass = 5;

  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/elixir.json"));

  U8String code_txt = FileUtil::readString(TESTS_DIR"/files/example.ex");
  REQUIRE_FALSE(code_txt.empty());

  SharedPtr<Document> document = makeSharedPtr<Document>("example.ex", code_txt);
  UniquePtr<DocumentAnalyzer> analyzer = engine->createDocumentAnalyzer(document);
  REQUIRE(analyzer != nullptr);

  HighlightResult highlight = analyzer->analyze();
  REQUIRE(highlight.lines.size() >= 163);

  CHECK(styleAtColumn(highlight, 1, 13) == kString);
  CHECK(styleAtColumn(highlight, 1, 15) == kString);
  CHECK(styleAtColumn(highlight, 2, 2) == kString);
  CHECK(styleAtColumn(highlight, 6, 2) == kString);
  CHECK(styleAtColumn(highlight, 6, 4) == kString);
  CHECK(styleAtColumn(highlight, 8, 2) == kKeyword);
  CHECK(styleAtColumn(highlight, 8, 8) == kClass);
  CHECK(styleAtColumn(highlight, 8, 18) == kClass);
  CHECK(styleAtColumn(highlight, 9, 2) == kKeyword);
  CHECK(styleAtColumn(highlight, 9, 9) == kClass);
  CHECK(styleAtColumn(highlight, 10, 2) == kKeyword);
  CHECK(styleAtColumn(highlight, 10, 10) == kClass);
  CHECK(styleAtColumn(highlight, 12, 13) == kClass);
  CHECK(styleAtColumn(highlight, 97, 16) == kClass);
  CHECK(styleAtColumn(highlight, 100, 11) == kClass);
  CHECK(styleAtColumn(highlight, 159, 6) == kString);
  CHECK(styleAtColumn(highlight, 160, 6) == kString);
  CHECK(styleAtColumn(highlight, 162, 6) == kString);
  CHECK(styleAtColumn(highlight, 162, 8) == kString);
}

TEST_CASE("Haskell, Meson, and Just keep declarations, builtins, and exact-name DSLs distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  constexpr int32_t kKeyword = 1;
  constexpr int32_t kString = 2;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPunctuation = 8;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kAnnotation = 9;

  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/haskell.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/meson.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/just.json"));

  HighlightResult haskellHighlight = engine->highlightText("haskell", 
    "{-# LANGUAGE OverloadedStrings #-}\n"
    "module Example.Syntax where\n"
    "import qualified Data.Text as Text\n"
    "infixl 6 <+>\n"
    "renderTask task = show (TaskId 1)\n");
  CHECK(styleAtColumn(haskellHighlight, 0, 0) == kAnnotation);
  CHECK(styleAtColumn(haskellHighlight, 0, 4) == kKeyword);
  CHECK(styleAtColumn(haskellHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(haskellHighlight, 1, 7) == kClass);
  CHECK(styleAtColumn(haskellHighlight, 1, 22) == kKeyword);
  CHECK(styleAtColumn(haskellHighlight, 2, 0) == kKeyword);
  CHECK(styleAtColumn(haskellHighlight, 2, 7) == kKeyword);
  CHECK(styleAtColumn(haskellHighlight, 2, 17) == kClass);
  CHECK(styleAtColumn(haskellHighlight, 2, 27) == kKeyword);
  CHECK(styleAtColumn(haskellHighlight, 2, 30) == kClass);
  CHECK(styleAtColumn(haskellHighlight, 3, 0) == kKeyword);
  CHECK(styleAtColumn(haskellHighlight, 3, 7) == 3);
  CHECK(styleAtColumn(haskellHighlight, 3, 9) == kMethod);
  CHECK(styleAtColumn(haskellHighlight, 4, 0) == kMethod);
  CHECK(styleAtColumn(haskellHighlight, 4, 11) == kVariable);
  CHECK(styleAtColumn(haskellHighlight, 4, 18) == kBuiltin);
  CHECK(styleAtColumn(haskellHighlight, 4, 24) == kClass);

  HighlightResult mesonHighlight = engine->highlightText("meson", 
    "project('demo', 'c')\n"
    "project_name = meson.project_name()\n"
    "if true\n"
    "  configure_file(input : 'a', output : 'b')\n"
    "endif\n");
  CHECK(styleAtColumn(mesonHighlight, 0, 0) == kBuiltin);
  CHECK(styleAtColumn(mesonHighlight, 0, 7) == kPunctuation);
  CHECK(styleAtColumn(mesonHighlight, 1, 0) == kVariable);
  CHECK(styleAtColumn(mesonHighlight, 1, 13) == kPunctuation);
  CHECK(styleAtColumn(mesonHighlight, 1, 15) == kBuiltin);
  CHECK(styleAtColumn(mesonHighlight, 1, 21) == kMethod);
  CHECK(styleAtColumn(mesonHighlight, 2, 0) == kKeyword);
  CHECK(styleAtColumn(mesonHighlight, 2, 3) == kBuiltin);
  CHECK(styleAtColumn(mesonHighlight, 3, 2) == kBuiltin);
  CHECK(styleAtColumn(mesonHighlight, 3, 17) == 13);
  CHECK(styleAtColumn(mesonHighlight, 3, 30) == 13);
  CHECK(styleAtColumn(mesonHighlight, 4, 0) == kKeyword);

  SharedPtr<Document> justDocument = makeSharedPtr<Document>(
    "Justfile",
    "set shell := [\"bash\", \"-eu\"]\n"
    "mod? tools 'tools.just'\n"
    "alias fmt := clean\n"
    "name := \"sweetline\"\n"
    "[default]\n"
    "default:\n"
    "  just --list\n");
  UniquePtr<DocumentAnalyzer> justAnalyzer = engine->createDocumentAnalyzer(justDocument);
  REQUIRE(justAnalyzer != nullptr);
  HighlightResult justHighlight = justAnalyzer->analyze();
  CHECK(styleAtColumn(justHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(justHighlight, 0, 4) == 13);
  CHECK(styleAtColumn(justHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(justHighlight, 1, 3) == kPunctuation);
  CHECK(styleAtColumn(justHighlight, 2, 0) == kKeyword);
  CHECK(styleAtColumn(justHighlight, 3, 0) == kVariable);
  CHECK(styleAtColumn(justHighlight, 3, 5) == kPunctuation);
  CHECK(styleAtColumn(justHighlight, 3, 8) == kString);
  CHECK(styleAtColumn(justHighlight, 4, 1) == kAnnotation);
  CHECK(styleAtColumn(justHighlight, 5, 0) == kMethod);
  CHECK(styleAtColumn(justHighlight, 6, 2) == kBuiltin);
}

TEST_CASE("SystemVerilog and Solidity keep preprocessors, declarations, and DSL bodies distinct") {
  SharedPtr<Engine> engine = makeTestEngine();
  constexpr int32_t kKeyword = 1;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kPunctuation = 8;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kPreprocessor = 11;

  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/systemverilog.json"));
  REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/solidity.json"));

  HighlightResult systemverilogHighlight = engine->highlightText("systemverilog", 
    "`timescale 1ns/1ps\n"
    "package demo_pkg;\n"
    "  typedef enum logic [2:0] { OP_ADD = 3'd0 } op_t;\n"
    "  function automatic logic [31:0] sat_add(input logic [31:0] a);\n"
    "    $display(\"ok\");\n"
    "  endfunction\n"
    "endpackage\n");
  CHECK(styleAtColumn(systemverilogHighlight, 0, 1) == kPreprocessor);
  CHECK(styleAtColumn(systemverilogHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(systemverilogHighlight, 1, 8) == kClass);
  CHECK(styleAtColumn(systemverilogHighlight, 2, 2) == kKeyword);
  CHECK(styleAtColumn(systemverilogHighlight, 2, 10) == kKeyword);
  CHECK(styleAtColumn(systemverilogHighlight, 2, 15) == kKeyword);
  CHECK(styleAtColumn(systemverilogHighlight, 3, 2) == kKeyword);
  CHECK(styleAtColumn(systemverilogHighlight, 3, 34) == kMethod);
  CHECK(styleAtColumn(systemverilogHighlight, 4, 5) == kBuiltin);

  HighlightResult solidityHighlight = engine->highlightText("solidity", 
    "pragma solidity ^0.8.24;\n"
    "interface IPriceOracle {\n"
    "    function quote(uint256 amount) external view returns (uint256 price);\n"
    "}\n"
    "contract ExampleVault is IPriceOracle {\n"
    "    mapping(address => uint256) private balances;\n"
    "    function quote(uint256 amount) external view returns (uint256 price) {\n"
    "        assembly { let x := amount }\n"
    "    }\n"
    "}\n");
  CHECK(styleAtColumn(solidityHighlight, 0, 0) == kPreprocessor);
  CHECK(styleAtColumn(solidityHighlight, 0, 7) == kKeyword);
  CHECK(styleAtColumn(solidityHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(solidityHighlight, 1, 10) == kClass);
  CHECK(styleAtColumn(solidityHighlight, 2, 4) == kKeyword);
  CHECK(styleAtColumn(solidityHighlight, 2, 13) == kMethod);
  CHECK(styleAtColumn(solidityHighlight, 4, 0) == kKeyword);
  CHECK(styleAtColumn(solidityHighlight, 4, 9) == kClass);
  CHECK(styleAtColumn(solidityHighlight, 4, 25) == kClass);
  CHECK(styleAtColumn(solidityHighlight, 5, 4) == kBuiltin);
  CHECK(styleAtColumn(solidityHighlight, 6, 13) == kMethod);
  CHECK(styleAtColumn(solidityHighlight, 7, 8) == kKeyword);
  CHECK(styleAtColumn(solidityHighlight, 7, 17) == kPunctuation);
}

TEST_CASE("New language samples do not emit transparent spans") {
  SharedPtr<Engine> engine = makeTestEngine();
  const List<U8String> syntax_files = {
    "r.json", "julia.json", "perl.json", "clojure.json", "elixir.json", "erlang.json"
  };
  for (const U8String& syntax_file : syntax_files) {
    CAPTURE(syntax_file);
    REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/" + syntax_file));
  }

  const List<U8String> sample_files = {
    TESTS_DIR"/files/example.r",
    TESTS_DIR"/files/example.jl",
    TESTS_DIR"/files/example.pl",
    TESTS_DIR"/files/example.clj",
    TESTS_DIR"/files/example.ex",
    TESTS_DIR"/files/example.erl"
  };
  for (const U8String& file_path : sample_files) {
    CAPTURE(file_path);
    U8String code_txt = FileUtil::readString(file_path);
    REQUIRE_FALSE(code_txt.empty());
    U8String file_name = std::filesystem::u8path(file_path).filename().u8string();
    REQUIRE(engine->findSyntaxByFileName(file_name) != nullptr);
    HighlightResult highlight = engine->highlightText(file_name, code_txt);
    requireNoTransparentSpans(highlight, file_name);
  }
}

TEST_CASE("Second batch language samples do not emit transparent spans") {
  SharedPtr<Engine> engine = makeTestEngine();
  const List<U8String> syntax_files = {
    "haskell.json", "systemverilog.json", "solidity.json", "meson.json", "just.json"
  };
  for (const U8String& syntax_file : syntax_files) {
    CAPTURE(syntax_file);
    REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/" + syntax_file));
  }

  const List<U8String> sample_files = {
    TESTS_DIR"/files/example.hs",
    TESTS_DIR"/files/example.sv",
    TESTS_DIR"/files/example.sol",
    TESTS_DIR"/files/meson.build",
    TESTS_DIR"/files/Justfile"
  };
  for (const U8String& file_path : sample_files) {
    CAPTURE(file_path);
    U8String code_txt = FileUtil::readString(file_path);
    REQUIRE_FALSE(code_txt.empty());
    U8String file_name = std::filesystem::u8path(file_path).filename().u8string();
    REQUIRE(engine->findSyntaxByFileName(file_name) != nullptr);
    HighlightResult highlight = engine->highlightText(file_name, code_txt);
    requireNoTransparentSpans(highlight, file_name);
  }
}

TEST_CASE("Cangjie declarations and literals keep core styles") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kCangjieSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kString = 2;
  constexpr int32_t kNumber = 3;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPunctuation = 8;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kUrl = 16;

  HighlightResult highlight = engine->highlightText("cangjie", 
    "package demo.routing\n"
    "public class Router<T> where T <: Notifier {\n"
    "  public func route(ticket: Ticket): Result<User> {\n"
    "    let retries: UInt32 = 0x10u32\n"
    "    let ratio = 0x1.fp4f64\n"
    "    let body = \"https://example.com/${ticket.id}\"\n"
    "    match true { case _ => return Result<User>() }\n"
    "  }\n"
    "}\n"
    "main() { println(\"ready\") }\n");
  REQUIRE(highlight.lines.size() >= 10);

  CHECK(styleAtColumn(highlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 0, 8) == kVariable);
  CHECK(styleAtColumn(highlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(highlight, 1, 7) == kKeyword);
  CHECK(styleAtColumn(highlight, 1, 13) == kClass);
  CHECK(styleAtColumn(highlight, 1, 19) == kPunctuation);
  CHECK(styleAtColumn(highlight, 1, 23) == kKeyword);
  CHECK(styleAtColumn(highlight, 1, 40) == kClass);
  CHECK(styleAtColumn(highlight, 2, 2) == kKeyword);
  CHECK(styleAtColumn(highlight, 2, 9) == kKeyword);
  CHECK(styleAtColumn(highlight, 2, 14) == kMethod);
  CHECK(styleAtColumn(highlight, 2, 20) == kVariable);
  CHECK(styleAtColumn(highlight, 2, 28) == kClass);
  CHECK(styleAtColumn(highlight, 2, 37) == kClass);
  CHECK(styleAtColumn(highlight, 2, 44) == kClass);
  CHECK(styleAtColumn(highlight, 3, 4) == kKeyword);
  CHECK(styleAtColumn(highlight, 3, 8) == kVariable);
  CHECK(styleAtColumn(highlight, 3, 17) == kClass);
  CHECK(styleAtColumn(highlight, 3, 26) == kNumber);
  CHECK(styleAtColumn(highlight, 4, 16) == kNumber);
  CHECK(styleAtColumn(highlight, 5, 16) == kUrl);
  CHECK(styleAtColumn(highlight, 5, 37) == kAnnotation);
  CHECK(styleAtColumn(highlight, 6, 4) == kKeyword);
  CHECK(styleAtColumn(highlight, 6, 10) == kBuiltin);
  CHECK(styleAtColumn(highlight, 6, 17) == kKeyword);
  CHECK(styleAtColumn(highlight, 6, 32) == kKeyword);
  CHECK(styleAtColumn(highlight, 6, 39) == kClass);
  CHECK(styleAtColumn(highlight, 9, 0) == kMethod);
  CHECK(styleAtColumn(highlight, 9, 9) == kBuiltin);
  CHECK(styleAtColumn(highlight, 9, 17) == kString);
}

TEST_CASE("Cangjie bindings and member access keep semantic styles") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kCangjieSyntaxPath));

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kString = 2;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPunctuation = 8;
  constexpr int32_t kProperty = 13;

  HighlightResult highlight = engine->highlightText("cangjie", 
    "public class Router {\n"
    "  public init(channel: String, retry: UInt32) {\n"
    "    this.channel = channel\n"
    "    this.headers[\"trace\"] = channel\n"
    "  }\n"
    "  func route(items: Array<String>): Unit {\n"
    "    for item in items {\n"
    "      println(item)\n"
    "    }\n"
    "    try {\n"
    "      send()\n"
    "    } catch (error: Exception) {\n"
    "      println(error)\n"
    "    }\n"
    "  }\n"
    "}\n");
  REQUIRE(highlight.lines.size() >= 16);

  CHECK(styleAtColumn(highlight, 1, 2) == kKeyword);
  CHECK(styleAtColumn(highlight, 1, 9) == kKeyword);
  CHECK(styleAtColumn(highlight, 1, 14) == kVariable);
  CHECK(styleAtColumn(highlight, 1, 23) == kClass);
  CHECK(styleAtColumn(highlight, 1, 31) == kVariable);
  CHECK(styleAtColumn(highlight, 1, 38) == kClass);

  CHECK(styleAtColumn(highlight, 2, 4) == kKeyword);
  CHECK(styleAtColumn(highlight, 2, 8) == kPunctuation);
  CHECK(styleAtColumn(highlight, 2, 9) == kProperty);
  CHECK(styleAtColumn(highlight, 3, 9) == kProperty);
  CHECK(styleAtColumn(highlight, 3, 16) == kPunctuation);
  CHECK(styleAtColumn(highlight, 3, 17) == kString);

  CHECK(styleAtColumn(highlight, 5, 2) == kKeyword);
  CHECK(styleAtColumn(highlight, 5, 7) == kMethod);
  CHECK(styleAtColumn(highlight, 5, 13) == kVariable);
  CHECK(styleAtColumn(highlight, 5, 20) == kClass);
  CHECK(styleAtColumn(highlight, 5, 26) == kClass);
  CHECK(styleAtColumn(highlight, 5, 37) == kClass);

  CHECK(styleAtColumn(highlight, 6, 4) == kKeyword);
  CHECK(styleAtColumn(highlight, 6, 8) == kVariable);
  CHECK(styleAtColumn(highlight, 6, 13) == kKeyword);
  CHECK(styleAtColumn(highlight, 6, 16) == kVariable);

  CHECK(styleAtColumn(highlight, 10, 6) == kMethod);
  CHECK(styleAtColumn(highlight, 11, 6) == kKeyword);
  CHECK(styleAtColumn(highlight, 11, 12) == kPunctuation);
  CHECK(styleAtColumn(highlight, 11, 13) == kVariable);
  CHECK(styleAtColumn(highlight, 11, 20) == kClass);
}

TEST_CASE("Cangjie sample does not emit transparent spans") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kCangjieSyntaxPath));

  U8String code_txt = FileUtil::readString(kCangjieExampleFilePath);
  REQUIRE_FALSE(code_txt.empty());

  HighlightResult highlight = engine->highlightText("cangjie", code_txt);
  requireNoTransparentSpans(highlight, "example.cj");
}

TEST_CASE("AI-era syntaxes keep core declarations and template markers styled") {
  SharedPtr<Engine> engine = makeTestEngine();
  const List<U8String> syntax_files = {
    "moonbit.json", "mojo.json", "bend.json", "baml.json", "lmql.json", "prompty.json"
  };
  for (const U8String& syntax_file : syntax_files) {
    CAPTURE(syntax_file);
    REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/" + syntax_file));
  }

  constexpr int32_t kKeyword = 1;
  constexpr int32_t kString = 2;
  constexpr int32_t kNumber = 3;
  constexpr int32_t kClass = 5;
  constexpr int32_t kMethod = 6;
  constexpr int32_t kVariable = 7;
  constexpr int32_t kPunctuation = 8;
  constexpr int32_t kAnnotation = 9;
  constexpr int32_t kBuiltin = 10;
  constexpr int32_t kProperty = 13;
  constexpr int32_t kUrl = 16;

  HighlightResult moonbitHighlight = engine->highlightText("moonbit", 
    "pub struct Ticket {\n"
    "  id: String\n"
    "}\n"
    "fn route(ticket: Ticket) -> String {\n"
    "  \"https://example.com/mbt\"\n"
    "}\n");
  CHECK(styleAtColumn(moonbitHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(moonbitHighlight, 0, 4) == kKeyword);
  CHECK(styleAtColumn(moonbitHighlight, 0, 11) == kClass);
  CHECK(styleAtColumn(moonbitHighlight, 3, 0) == kKeyword);
  CHECK(styleAtColumn(moonbitHighlight, 3, 3) == kMethod);
  CHECK(styleAtColumn(moonbitHighlight, 4, 3) == kUrl);

  HighlightResult moonbitRecordHighlight = engine->highlightText("moonbit", 
    "pub struct Customer {\n"
    "  id: String\n"
    "  tier: Tier\n"
    "}\n"
    "match tier {\n"
    "  Team => 3\n"
    "}\n"
    "for a in b {\n"
    "}\n"
    "pub fn main {\n"
    "}\n");
  CHECK(styleAtColumn(moonbitRecordHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(moonbitRecordHighlight, 0, 4) == kKeyword);
  CHECK(styleAtColumn(moonbitRecordHighlight, 0, 11) == kClass);
  CHECK(styleAtColumn(moonbitRecordHighlight, 1, 2) == kProperty);
  CHECK(styleAtColumn(moonbitRecordHighlight, 1, 6) == kBuiltin);
  CHECK(styleAtColumn(moonbitRecordHighlight, 2, 2) == kProperty);
  CHECK(styleAtColumn(moonbitRecordHighlight, 2, 8) == kClass);
  CHECK(styleAtColumn(moonbitRecordHighlight, 4, 0) == kKeyword);
  CHECK(styleAtColumn(moonbitRecordHighlight, 4, 6) == -1);
  CHECK(styleAtColumn(moonbitRecordHighlight, 7, 0) == kKeyword);
  CHECK(styleAtColumn(moonbitRecordHighlight, 7, 4) == -1);
  CHECK(styleAtColumn(moonbitRecordHighlight, 7, 6) == kKeyword);
  CHECK(styleAtColumn(moonbitRecordHighlight, 7, 9) == -1);
  CHECK(styleAtColumn(moonbitRecordHighlight, 9, 0) == kKeyword);
  CHECK(styleAtColumn(moonbitRecordHighlight, 9, 4) == kKeyword);
  CHECK(styleAtColumn(moonbitRecordHighlight, 9, 7) == kMethod);

  HighlightResult mojoHighlight = engine->highlightText("mojo", 
    "struct Router:\n"
    "    fn score(self, ticket: Ticket) -> Float64:\n"
    "        return 12.0\n");
  CHECK(styleAtColumn(mojoHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(mojoHighlight, 0, 7) == kClass);
  CHECK(styleAtColumn(mojoHighlight, 1, 4) == kKeyword);
  CHECK(styleAtColumn(mojoHighlight, 1, 7) == kMethod);
  CHECK(styleAtColumn(mojoHighlight, 1, 27) == kClass);

  HighlightResult bendHighlight = engine->highlightText("bend", 
    "def checked route(ticket):\n"
    "  return fork(IO/print(\"https://example.com/bend\"))\n");
  CHECK(styleAtColumn(bendHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(bendHighlight, 0, 4) == kKeyword);
  CHECK(styleAtColumn(bendHighlight, 0, 12) == kMethod);
  CHECK(styleAtColumn(bendHighlight, 1, 2) == kKeyword);
  CHECK(styleAtColumn(bendHighlight, 1, 9) == kBuiltin);
  CHECK(styleAtColumn(bendHighlight, 1, 24) == kUrl);

  HighlightResult bendImportHighlight = engine->highlightText("bend", 
    "import (lib/list/map, lib/list/fold)\n"
    "import ./effects/io as effects_io\n");
  CHECK(styleAtColumn(bendImportHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(bendImportHighlight, 0, 7) == kPunctuation);
  CHECK(styleAtColumn(bendImportHighlight, 0, 8) == kString);
  CHECK(styleAtColumn(bendImportHighlight, 0, 20) == kPunctuation);
  CHECK(styleAtColumn(bendImportHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(bendImportHighlight, 1, 7) == kString);
  CHECK(styleAtColumn(bendImportHighlight, 1, 20) == kKeyword);
  CHECK(styleAtColumn(bendImportHighlight, 1, 23) == kVariable);

  HighlightResult bendFunHighlight = engine->highlightText("bend", 
    "MakePair fst snd = Pair { fst: fst, snd: snd }\n"
    "FunLength (Cons head tail) = (+ 1 (FunLength tail))\n"
    "FunMapMaybe (Option/Some value) fn = (Option/Some (fn value))\n");
  CHECK(styleAtColumn(bendFunHighlight, 0, 0) == kMethod);
  CHECK(styleAtColumn(bendFunHighlight, 0, 9) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 0, 13) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 0, 19) == kClass);
  CHECK(styleAtColumn(bendFunHighlight, 0, 26) == kProperty);
  CHECK(styleAtColumn(bendFunHighlight, 0, 31) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 0, 36) == kProperty);
  CHECK(styleAtColumn(bendFunHighlight, 0, 41) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 1, 0) == kMethod);
  CHECK(styleAtColumn(bendFunHighlight, 1, 11) == kClass);
  CHECK(styleAtColumn(bendFunHighlight, 1, 16) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 1, 21) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 1, 45) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 2, 0) == kMethod);
  CHECK(styleAtColumn(bendFunHighlight, 2, 13) == kClass);
  CHECK(styleAtColumn(bendFunHighlight, 2, 25) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 2, 32) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 2, 51) == kVariable);
  CHECK(styleAtColumn(bendFunHighlight, 2, 54) == kVariable);

  HighlightResult bamlHighlight = engine->highlightText("baml", 
    "function RouteTicket(ticket: SupportTicket) -> RoutingDecision {\n"
    "  prompt #\"Hello {{ ticket.subject }}\"#\n"
    "}\n");
  CHECK(styleAtColumn(bamlHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(bamlHighlight, 0, 9) == kMethod);
  CHECK(styleAtColumn(bamlHighlight, 0, 29) == kClass);
  CHECK(styleAtColumn(bamlHighlight, 1, 2) == kKeyword);
  CHECK(styleAtColumn(bamlHighlight, 1, 17) == kPunctuation);
  CHECK(styleAtColumn(bamlHighlight, 1, 20) == kVariable);
  CHECK(styleAtColumn(bamlHighlight, 1, 27) == kProperty);

  HighlightResult bamlConfigHighlight = engine->highlightText("baml", 
    "client<llm> FastOpenAI {\n"
    "  options {\n"
    "    api_key env.OPENAI_API_KEY\n"
    "  }\n"
    "}\n"
    "retry_policy ShortRetry {\n"
    "  max_retries 2\n"
    "  strategy \"exponential_backoff\"\n"
    "}\n");
  CHECK(styleAtColumn(bamlConfigHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(bamlConfigHighlight, 0, 6) == kPunctuation);
  CHECK(styleAtColumn(bamlConfigHighlight, 0, 7) == kBuiltin);
  CHECK(styleAtColumn(bamlConfigHighlight, 0, 10) == kPunctuation);
  CHECK(styleAtColumn(bamlConfigHighlight, 0, 12) == kClass);
  CHECK(styleAtColumn(bamlConfigHighlight, 2, 4) == kProperty);
  CHECK(styleAtColumn(bamlConfigHighlight, 2, 12) == kBuiltin);
  CHECK(styleAtColumn(bamlConfigHighlight, 2, 15) == kPunctuation);
  CHECK(styleAtColumn(bamlConfigHighlight, 2, 16) == kProperty);
  CHECK(styleAtColumn(bamlConfigHighlight, 5, 0) == kKeyword);
  CHECK(styleAtColumn(bamlConfigHighlight, 5, 13) == kClass);
  CHECK(styleAtColumn(bamlConfigHighlight, 6, 2) == kProperty);
  CHECK(styleAtColumn(bamlConfigHighlight, 6, 14) == kNumber);
  CHECK(styleAtColumn(bamlConfigHighlight, 7, 2) == kProperty);
  CHECK(styleAtColumn(bamlConfigHighlight, 7, 11) == kString);

  HighlightResult bamlTestHighlight = engine->highlightText("baml", 
    "test DraftReplySmoke {\n"
    "  functions [DraftReply]\n"
    "  args {\n"
    "    tone Formal\n"
    "    decision {\n"
    "      priority High\n"
    "      team \"platform-support\"\n"
    "      reason \"Deployment is blocked\"\n"
    "      confidence 0.82\n"
    "    }\n"
    "  }\n"
    "}\n");
  CHECK(styleAtColumn(bamlTestHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(bamlTestHighlight, 0, 5) == kVariable);
  CHECK(styleAtColumn(bamlTestHighlight, 1, 2) == kProperty);
  CHECK(styleAtColumn(bamlTestHighlight, 2, 2) == kProperty);
  CHECK(styleAtColumn(bamlTestHighlight, 3, 4) == kProperty);
  CHECK(styleAtColumn(bamlTestHighlight, 3, 9) == kVariable);
  CHECK(styleAtColumn(bamlTestHighlight, 4, 4) == kProperty);
  CHECK(styleAtColumn(bamlTestHighlight, 5, 6) == kProperty);
  CHECK(styleAtColumn(bamlTestHighlight, 5, 15) == kVariable);
  CHECK(styleAtColumn(bamlTestHighlight, 6, 6) == kProperty);
  CHECK(styleAtColumn(bamlTestHighlight, 6, 11) == kString);
  CHECK(styleAtColumn(bamlTestHighlight, 7, 6) == kProperty);
  CHECK(styleAtColumn(bamlTestHighlight, 7, 13) == kString);
  CHECK(styleAtColumn(bamlTestHighlight, 8, 6) == kProperty);
  CHECK(styleAtColumn(bamlTestHighlight, 8, 17) == kNumber);

  HighlightResult lmqlHighlight = engine->highlightText("lmql", 
    "argmax\n"
    "    \"Tone: [TONE]\" where TONE in [\" calm\"]\n"
    "from\n"
    "    \"openai/gpt-4o-mini\"\n");
  CHECK(styleAtColumn(lmqlHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(lmqlHighlight, 1, 4) == kString);
  CHECK(styleAtColumn(lmqlHighlight, 1, 12) == kVariable);
  CHECK(styleAtColumn(lmqlHighlight, 1, 20) == kKeyword);
  CHECK(styleAtColumn(lmqlHighlight, 2, 0) == kKeyword);

  HighlightResult lmqlPythonHighlight = engine->highlightText("lmql", 
    "import lmql\n"
    "from typing import Any\n"
    "for a in b:\n"
    "    pass\n"
    "\"Summary: [SUMMARY]\" where len(TOKENS(SUMMARY)) < 30\n");
  CHECK(styleAtColumn(lmqlPythonHighlight, 0, 0) == kKeyword);
  CHECK(styleAtColumn(lmqlPythonHighlight, 0, 7) == kVariable);
  CHECK(styleAtColumn(lmqlPythonHighlight, 1, 0) == kKeyword);
  CHECK(styleAtColumn(lmqlPythonHighlight, 1, 5) == kVariable);
  CHECK(styleAtColumn(lmqlPythonHighlight, 1, 12) == kKeyword);
  CHECK(styleAtColumn(lmqlPythonHighlight, 1, 19) == kClass);
  CHECK(styleAtColumn(lmqlPythonHighlight, 2, 0) == kKeyword);
  CHECK(styleAtColumn(lmqlPythonHighlight, 2, 4) == kVariable);
  CHECK(styleAtColumn(lmqlPythonHighlight, 2, 6) == kKeyword);
  CHECK(styleAtColumn(lmqlPythonHighlight, 2, 9) == kVariable);
  CHECK(styleAtColumn(lmqlPythonHighlight, 4, 11) == kVariable);
  CHECK(styleAtColumn(lmqlPythonHighlight, 4, 32) == kBuiltin);
  CHECK(styleAtColumn(lmqlPythonHighlight, 4, 39) == kVariable);

  HighlightResult promptyHighlight = engine->highlightText("prompty", 
    "---\n"
    "name: demo\n"
    "---\n"
    "system:\n"
    "Hello {{ user.name }}\n");
  CHECK(styleAtColumn(promptyHighlight, 0, 0) == kPunctuation);
  CHECK(styleAtColumn(promptyHighlight, 1, 0) == kProperty);
  CHECK(styleAtColumn(promptyHighlight, 3, 0) == kKeyword);
  CHECK(styleAtColumn(promptyHighlight, 4, 6) == kPunctuation);
  CHECK(styleAtColumn(promptyHighlight, 4, 9) == kVariable);
}

TEST_CASE("AI-era language samples do not emit transparent spans") {
  SharedPtr<Engine> engine = makeTestEngine();
  const List<U8String> syntax_files = {
    "moonbit.json", "mojo.json", "bend.json", "baml.json", "lmql.json", "prompty.json"
  };
  for (const U8String& syntax_file : syntax_files) {
    CAPTURE(syntax_file);
    REQUIRE_NOTHROW(engine->compileFile(SYNTAX_DIR"/" + syntax_file));
  }

  const List<U8String> sample_files = {
    TESTS_DIR"/files/example.mbt",
    TESTS_DIR"/files/example.mojo",
    TESTS_DIR"/files/example.bend",
    TESTS_DIR"/files/example.baml",
    TESTS_DIR"/files/example.lmql",
    TESTS_DIR"/files/example.prompty"
  };
  for (const U8String& file_path : sample_files) {
    CAPTURE(file_path);
    U8String code_txt = FileUtil::readString(file_path);
    REQUIRE_FALSE(code_txt.empty());
    U8String file_name = std::filesystem::u8path(file_path).filename().u8string();
    REQUIRE(engine->findSyntaxByFileName(file_name) != nullptr);
    HighlightResult highlight = engine->highlightText(file_name, code_txt);
    requireNoTransparentSpans(highlight, file_name);
  }
}

TEST_CASE("SVG routes cleanly alongside XML") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kXmlSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kSvgSyntaxPath));

  CHECK(engine->findSyntaxByFileName("icon.svg") != nullptr);
  CHECK(engine->findSyntaxByFileName("layout.xml") != nullptr);
}

TEST_CASE("HLSL routes cleanly alongside shell and groovy") {
  SharedPtr<Engine> engine = makeTestEngine();
  REQUIRE_NOTHROW(engine->compileFile(kShellSyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kGroovySyntaxPath));
  REQUIRE_NOTHROW(engine->compileFile(kHlslSyntaxPath));

  CHECK(engine->findSyntaxByFileName("tool.csh") != nullptr);
  CHECK(engine->findSyntaxByFileName("build.gsh") != nullptr);
  CHECK(engine->findSyntaxByFileName("shader.hlsl") != nullptr);
}
