简体中文 | [English](./README.md)

# SweetLine 语法高亮引擎

## 概述

SweetLine 是一款跨平台、高性能、可扩展的语法高亮与代码结构分析引擎，专为现代代码编辑器（支持百万行级大文件）和代码展示场景设计。引擎核心结合了多级词法调度（O(1) 关键字表、预确定化 ASCII 字节 DFA、原生分隔符扫描器与 Oniguruma 回退）、下推自动机（PDA）状态栈、分块 4 字节/行增量状态缓存以及 Dyck Monoid B-Tree，能够实时提供精准高亮、作用域缩进引导线和 O(log N) 任意距离括号匹配。

## 效果展示

<p align="center">
  <img src="docs/snapshot/swing-java.png" width="45%" alt="Swing 示例（Java）" />
  <img src="docs/snapshot/winforms-c.png" width="45%" alt="WinForms 示例（C#）" />
</p>
<p align="center">
  <img src="docs/snapshot/web-kt.png" width="90%" alt="Html Web Demo" />
</p>
<p align="center">
  <img src="docs/snapshot/android-cpp.png" width="45%" alt="Android 示例（C++）" />
  <img src="docs/snapshot/android-toml.png" width="45%" alt="Android 示例（TOML）" />
</p>

## 核心特性

### 高性能
- 多级词法执行引擎：结合 O(1) 扁平 `KeywordTable`、无锁预确定化 `TokenDfa`、原生 `delimited` 扫描器、首字节分发与 [Oniguruma](https://github.com/kkos/oniguruma) 回退
- 支持通过 `LineSource` 零拷贝对接宿主编辑器文本存储（如 Rope / PieceTree），也提供内置分块 `Document`
- 紧凑增量状态缓存（`ChunkedStateTable` 每行仅 4 字节），按可见视口实时生成扁平 12 字节 `Token` 数组
- 协作式 `Budget` 预算（行数、字节数、微秒时间与原子取消标志）以及近似回溯高亮（`HighlightMode::APPROXIMATE`），大文件跳转首帧即出
- 统一 Dyck Monoid B-Tree（`DyckStructureTree`），独立于高亮提供 O(log N) 任意距离括号匹配查找（`findMatchingBracket`）、视口级彩虹括号与作用域缩进引导线
- 原生支持多种列坐标单位（`ColumnUnit::UTF8_BYTES`、`UTF8_CODEPOINTS`、`UTF16_CODE_UNITS`），直接对齐各宿主语言字符串索引

### 高精度
- 下推自动机（PDA）状态栈（`push`、`pop`、`onLineEndPop`）与 FSM 状态转移协同，完整支持嵌套注释、字符串插值和嵌套语法（如 JSX/TSX、Markdown 代码块）
- 声明式 `keywords` / `useKeywords` 与 `delimited` / `useDelimited` 原语，自动向 `scopeRules` / `bracketRules` 继承跳过规则
- 多捕获组样式映射（`styles`）与子状态（`subStates`），精准处理泛型、模板参数与行内表达式
- 支持零宽匹配（zero-width match）以及单行安全护栏（`max_line_bytes`、`regex_retry_limit`）

### 高度可扩展
- 使用 JSON 配置语法规则，无需编写代码即可新增语言支持
- 支持变量替换、`keywords`、`delimited`、`fragments`（`include` / `includes`）以及带 `#ifdef` 条件宏的 `importSyntax` 组合
- 内置 `112` 个语法规则文件，覆盖主流编程语言、标记语言、配置语言、模板语言与专用语法

### 跨平台
- 核心引擎使用 C++17 编写（同时原生兼容 C++23 模块，提供 `mcpp` 包 `scave.sweetline`）；编译后的 `Syntax` 与 `Engine` 不可变且线程安全，可在多个分析器与线程间并发共享
- 稳定的 C API（`c_sweetline.h`），采用调用方自持输出缓冲区，便于零额外开销的 FFI 集成
- 原生支持 CMake、`mcpp`（`import sweetline;` 与传统头文件）以及全部 8 个平台：Android（JNI）、Java 22（FFM）、Kotlin Multiplatform（KMP：Android/iOS/JVM 桌面）、.NET/C#（P/Invoke）、Flutter/Dart（FFI）、HarmonyOS/ArkTS（N-API）、WebAssembly（Emscripten）以及 Apple（iOS/macOS SwiftPM）
- 支持 Windows、Linux、macOS、移动端、WebAssembly 与各类桌面编辑器场景

## 架构总览

```text
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                               SweetLine Architecture                                   │
├────────────────────────────────────────────────────────────────────────────────────────┤
│ Application / Platform Bindings (8 Platforms + C / C++17)                              │
│  Android (JNI) | Java 22 (FFM) | KMP (Android/iOS/JVM) | .NET / C# (P/Invoke)          │
│  Flutter (Dart FFI) | HarmonyOS (N-API) | WebAssembly (Emscripten) | Apple (SwiftPM)   │
│  C API (c_sweetline.h) | C++17 Native API (sweetline.h)                                │
├────────────────────────────────────────────────────────────────────────────────────────┤
│                              SweetLine C++ Core (C++17)                                │
│                                                                                        │
│  ┌──────────────────────────────┐        ┌──────────────────────────────────────────┐  │
│  │           Engine             │ ─────► │  Syntax Compiler (JSON -> Immutable      │  │
│  │ (Compiler / Palette /        │        │  Syntax: Keywords, Delimited, PDA, DFA)  │  │
│  │  One-Shot / Factory)         │        └────────────────────┬─────────────────────┘  │
│  └──────────────┬───────────────┘                             │                        │
│                 │ creates                                     │ shared (thread-safe)   │
│                 ▼                                             ▼                        │
│  ┌──────────────────────────────┐        ┌──────────────────────────────────────────┐  │
│  │      DocumentAnalyzer        │ wraps  │                Analyzer                  │  │
│  │  (High-Level Facade +        │ ─────► │      (Core Incremental Engine)           │  │
│  │   Built-in Chunked Document) │        │   ◄─── Zero-Copy LineSource / Document   │  │
│  └──────────────────────────────┘        └───────────┬──────────────────┬───────────┘  │
│                                                      │                  │              │
│                        ┌─────────────────────────────▼───┐   ┌──────────▼───────────┐  │
│                        │   Tiered Lexical + PDA Runtime  │   │  DyckStructureTree   │  │
│                        │  KeywordTable · TokenDfa ·      │   │ (Dyck Monoid B-Tree) │  │
│                        │  Delimited · Oniguruma +        │   │                      │  │
│                        │  ChunkedStateTable (4 B/line)   │   │                      │  │
│                        └─────────────────────────────┬───┘   └──────────┬───────────┘  │
│                                                      ▼                  ▼              │
│                        HighlightResult (Flat 12 B Tokens)    IndentGuideResult +       │
│                        (Exact / Approximate / Budgeted)      BracketResult + O(log N)  │
│                                                              findMatchingBracket       │
└────────────────────────────────────────────────────────────────────────────────────────┘
```

## 快速开始

### C++ 使用

```cpp
#include "sweetline/sweetline.h"
using namespace sweetline;

// 1. 创建引擎、注册样式并编译语法规则
Engine engine;
engine.registerStyle("keyword", 1);
engine.registerStyle("string", 2);
engine.registerStyle("comment", 4);
engine.compileFile("syntaxes/java.json");

// 2. 创建内置分块文档和 DocumentAnalyzer
auto document = std::make_shared<Document>("example.java", R"(
public class HelloWorld {
    public static void main(String[] args) {
        System.out.println("Hello, World!");
    }
}
)");

auto analyzer = engine.createDocumentAnalyzer(document);
HighlightResult highlight = analyzer->analyze(ColumnUnit::UTF8_CODEPOINTS);

// 3. 通过零拷贝行视图遍历扁平 Token
for (size_t i = 0; i < highlight.lines.size(); ++i) {
    for (const Token& token : highlight.tokensOfLine(i)) {
        // token.start、token.length（按请求的 ColumnUnit 计）、token.style_id
    }
}

// 也支持不创建 Document 直接一次性高亮文本：
HighlightResult quick = engine.highlightText("example.java", "int x = 42;");
```

### mcpp 集成（C++23 模块与头文件）

SweetLine 原生适配 [mcpp](https://github.com/mcpp-community/mcpp)，包名为 `scave.sweetline`（面向 `mcpp-index`），以私有依赖复用 `compat.oniguruma`、`compat.nlohmann-json` 与 `compat.utfcpp`。

在 `mcpp.toml` 中声明依赖（上架 `mcpp-index` 后也可直接运行 `mcpp add scave.sweetline@2.0.1`）：

```toml
[dependencies]
scave.sweetline = "2.0.1"
```

通过 `import sweetline;` 即可使用全部公开 C++ API（`sweetline::*`）与 C API（`sl_*`），同时完整保留传统 `#include "sweetline/sweetline.h"` 与 `#include "sweetline/c_sweetline.h"` 用法：

```cpp
import std;
import sweetline;

int main() {
    sweetline::Engine engine;
    engine.registerStyle("keyword", 1);
    engine.registerStyle("string", 2);
    engine.compileFile("syntaxes/cpp.json");

    sweetline::HighlightResult result = engine.highlightText("main.cpp", R"(int x = 42;)");
    std::println("highlighted tokens: {}", result.spanCount());
    return 0;
}
```

> **提示**：在 GCC/Clang 下使用 C++23 模块时，建议将 `import sweetline;` 与 `import std;` 搭配使用，避免在同一翻译单元中混用文本 `#include` 标准库头文件。

若需要在下游项目的 `build.mcpp` 中读取 SweetLine 内置的 `112` 个语法配置文件（`syntaxes/*.json`），可通过 `mcpp::dep_dir("sweetline")` 获取依赖包根目录：

```cpp
import std;
import mcpp;

std::filesystem::path findSweetLineSyntaxes() {
    std::filesystem::path root(mcpp::dep_dir("sweetline"));
    if (std::filesystem::is_directory(root / "syntaxes")) {
        return root / "syntaxes";
    }
    for (const auto& entry : std::filesystem::directory_iterator(root)) {
        if (entry.is_directory() && std::filesystem::is_directory(entry.path() / "syntaxes")) {
            return entry.path() / "syntaxes";
        }
    }
    return {};
}
```

### 增量更新与零拷贝 `LineSource`

对于托管文档，可使用 `DocumentAnalyzer` 进行视口级增量补丁与结构查询：

```cpp
// 应用补丁并仅重新高亮可见视口
Range change_range { {2, 4}, {2, 8} };
LineRange visible_range { 0, 60 };
HighlightResult updated_slice = analyzer->patchAndAnalyzeRange(
    change_range, "modified", visible_range, ColumnUnit::UTF16_CODE_UNITS);

// 缩进引导线与括号对独立于高亮，均支持可见视口切片
IndentGuideResult visible_guides = analyzer->analyzeIndentGuides(visible_range);
BracketResult visible_brackets = analyzer->analyzeBracketPairs(visible_range, ColumnUnit::UTF16_CODE_UNITS);

// O(log N) 任意距离匹配括号查找
Range self_bracket, partner_bracket;
if (analyzer->findMatchingBracket(1, 24, self_bracket, partner_bracket, ColumnUnit::UTF16_CODE_UNITS)) {
    // self_bracket 与 partner_bracket 即匹配的括号位置范围
}
```

如果宿主编辑器自带文本存储（如 PieceTree 或 Rope），可实现零拷贝 `LineSource`，并配合可复用 `HighlightResult`、协作式 `Budget` 与 `HighlightMode::APPROXIMATE` 直接驱动核心 `Analyzer`：

```cpp
class EditorLineSource : public LineSource {
public:
    explicit EditorLineSource(const std::vector<std::string>& lines) : m_lines_(lines) {}
    uint32_t lineCount() const override { return static_cast<uint32_t>(m_lines_.size()); }
    bool readLine(uint32_t line, std::string_view& out_view, U8String& /*scratch*/) const override {
        if (line >= m_lines_.size()) return false;
        out_view = m_lines_[line];
        return true;
    }
private:
    const std::vector<std::string>& m_lines_;
};

auto source = std::make_shared<EditorLineSource>(editor_lines);
auto core = engine.createAnalyzerByFileName("example.java", source);

// 跨帧复用同一个 HighlightResult，配合 2ms 预算与近似回溯快速渲染远端视口
HighlightResult frame_buf;
HighlightQueryOptions opts;
opts.column_unit = ColumnUnit::UTF16_CODE_UNITS;
opts.mode = HighlightMode::APPROXIMATE;
opts.budget = Budget{/*max_lines=*/256, /*max_bytes=*/0, /*max_microseconds=*/2000, /*cancel=*/nullptr};

core->queryHighlight(/*start_line=*/50000, /*line_count=*/60, frame_buf, opts);

// 修改 editor_lines 后通知增量编辑，再分片推进精确词法前沿
EditResult edit = core->applyEdit(LineEdit{/*start_line=*/10, /*old_end_line=*/10, /*new_end_line=*/11});
AdvanceResult progress = core->advanceHighlight(/*target_line=*/50060, opts.budget);
```

### 平台指南

各平台 README 是安装方式、API 用法（`Engine`、`Analyzer`、`DocumentAnalyzer`、`LineSource`、`Budget`）与原生资源生命周期说明的唯一维护入口。

| 平台 | 指南 |
|------|------|
| Android | [Android README](platform/Android/sweetline/README.md) |
| Java 22 FFM | [Java 22 README](platform/Java22/sweetline/README.md) |
| Kotlin Multiplatform | [KMP README](platform/KMP/sweetline/README.md) |
| .NET / C# | [.NET README](platform/CSharp/SweetLine/README.md) |
| Flutter / Dart | [Flutter README](platform/Flutter/sweetline/README.md) |
| HarmonyOS / ArkTS | [HarmonyOS README](platform/OHOS/sweetline/README.md) |
| WebAssembly | [Emscripten README](platform/Emscripten/README.md) |
| Apple / SwiftPM | [Apple README](platform/Apple/README.md) · [SweetLine-Apple](https://github.com/FinalScave/SweetLine-Apple) |

### 自定义语法规则

SweetLine 使用 JSON 定义语法规则。推荐优先使用声明式原语 `keywords` / `useKeywords`（编译为 O(1) 查找表）与 `delimited` / `useDelimited`（原生扫描器，并自动向 `scopeRules` 和 `bracketRules` 继承跳过规则），再结合正则规则与 PDA 状态栈转移（`push`、`pop`、`onLineEndPop`）。

路由元数据采用基于文件名的匹配模型。优先使用 `fileName` / `fileNames` 做精确 basename 匹配，使用 `fileSuffix` / `fileSuffixes` 做后缀匹配，只有在前两者都不够表达时才使用 `fileNamePattern` / `fileNamePatterns`。

```json
{
  "name": "myLanguage",
  "fileSuffixes": [".mylang"],
  "variables": {
    "identifier": "[a-zA-Z_]\\w*"
  },
  "keywords": {
    "keyword": ["if", "else", "while", "return", "fn"],
    "builtin": ["true", "false", "null"]
  },
  "delimited": [
    {
      "name": "doubleString",
      "kind": "string",
      "start": "\"",
      "end": "\"",
      "escape": "\\",
      "multiLine": false,
      "style": "string"
    },
    {
      "name": "blockComment",
      "kind": "blockComment",
      "start": "/*",
      "end": "*/",
      "multiLine": true,
      "style": "comment"
    },
    {
      "name": "lineComment",
      "kind": "lineComment",
      "start": "//",
      "style": "comment"
    }
  ],
  "states": {
    "default": [
      { "useKeywords": ["keyword", "builtin"] },
      { "useDelimited": ["doubleString", "blockComment", "lineComment"] },
      {
        "pattern": "\\b(${identifier})\\s*(?=\\()",
        "styles": [1, "method"]
      }
    ]
  },
  "scopeRules": {
    "rules": [
      { "kind": "delimiter", "start": "{", "end": "}", "branches": ["else"] }
    ]
  },
  "bracketRules": {
    "pairs": [
      { "start": "{", "end": "}" },
      { "start": "(", "end": ")" }
    ]
  }
}
```

完整语法规则配置说明请参见 [语法规则配置文档](docs/zh/syntax_rule.md)。

如果您希望更快、更规范地新增或完善语法规则，也可以直接使用仓库内的 [`skills/`](skills)。推荐入口是：
- [`sweetline-syntax-profile`](skills/sweetline-syntax-profile/SKILL.md)：SweetLine 语法规则编写与仓库约束总入口，覆盖语法规则、路由、style vocabulary、example、测试和 demo 注册

## 文档

| 文档 | 说明 |
|------|------|
| [语法规则配置文档](docs/zh/syntax_rule.md) | 详细介绍如何编写 JSON 语法规则文件 |
| [引擎对比报告](docs/zh/engine_comparison.md) | 与主流语法高亮引擎的多维度对比报告 |
| [API 文档（索引）](docs/zh/api.md) | API 总入口与阅读顺序 |
| [核心 API](docs/zh/api_core.md) | 核心概念与 C++ API |
| [C API](docs/zh/api_c.md) | 面向 FFI 的 C 接口 |
| [Apple Swift API](platform/Apple/README.md) | iOS 与 macOS 平台 Swift Package API（[SweetLine-Apple](https://github.com/FinalScave/SweetLine-Apple)） |
| [Android API](platform/Android/sweetline/README.md) | Android 平台 Java/Kotlin API |
| [Kotlin Multiplatform API](platform/KMP/sweetline/README.md) | Android、iOS 与 JVM 桌面的 Kotlin API |
| [Flutter API](platform/Flutter/sweetline/README.md) | Dart FFI 封装 API |
| [Java 22 API](platform/Java22/sweetline/README.md) | Java 22 FFM API |
| [.NET API](platform/CSharp/SweetLine/README.md) | C# API（P/Invoke 封装） |
| [WebAssembly API](platform/Emscripten/README.md) | JavaScript/TypeScript API |
| [HarmonyOS API](platform/OHOS/sweetline/README.md) | ArkTS/NAPI API 使用说明 |
| [构建文档](docs/zh/api_build.md) | 多平台构建命令与参数 |
| [项目协作说明](docs/zh/join.md) | 参与项目共建指南，包含使用仓库 skills 快速编写语法规则的说明 |

## 语法规则集

SweetLine 内置 `112` 个语法规则文件，覆盖主流编程语言、标记语言、配置语言、模板语言和专用语法。

无论是仓库自带的语法规则，还是开发者自定义编写的语法规则，都通过 `Engine`（`compileFile` / `compileJson`）编译为不可变且线程安全的 `Syntax` 后使用。

完整规则集可参考 `syntaxes/` 目录，语法规则编写方式请参见 [语法规则配置文档](docs/zh/syntax_rule.md)。

## 性能建议

- **启动时一次性预编译语法规则**：通过 `Engine` 预编译所需语法，编译后的 `Syntax` 不可变且可在多个分析器与线程间并发复用
- **使用零拷贝 `LineSource` 并复用 `HighlightResult`**：将宿主编辑器的文本存储直接接入 `Analyzer`，跨帧复用同一个 `HighlightResult` 缓冲区以消除文本复制与每帧分配
- **结合 `Budget` 与 `HighlightMode::APPROXIMATE` 控制帧耗时**：在百万行大文件快速滚动时先以近似回溯立即渲染视口，再在后台按时间预算推进 `advanceHighlight` / `advanceStructure`
- **优先使用声明式原语**：用 `keywords` / `useKeywords` 与 `delimited` / `useDelimited` 替代超长正则分支，并避免在正则中间出现贪婪回溯的 `(.*)` 模式

## 开源协议

SweetLine 基于 [MIT License](./LICENSE) 发布。

## 共建

欢迎一起共建 SweetLine 高亮引擎！如果您有参与项目的想法，可直接拉分支修改并提交合并请求。对于语法规则相关工作，建议结合仓库中的 [`skills/`](skills) 与 [项目协作说明](docs/zh/join.md) 一起使用。
