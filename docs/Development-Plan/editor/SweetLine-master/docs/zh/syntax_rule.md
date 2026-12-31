# SweetLine 语法规则配置文档

SweetLine 使用 JSON 格式定义语法高亮、作用域与括号匹配规则。每个 JSON 文件描述一种语言的语法规则，由 `Engine` 在运行时编译（`compileJson` / `compileFile`）为不可变、线程安全的 `Syntax` 对象，并交由 SweetLine 的分层词法引擎与下推自动机（PDA）运行时执行。

## 目录

- [基本结构](#基本结构)
- [顶层字段](#顶层字段)
- [variables - 变量定义](#variables---变量定义)
- [keywords - 声明式关键字表](#keywords---声明式关键字表)
- [delimited - 声明式字符串与注释](#delimited---声明式字符串与注释)
- [fragments - 规则片段复用](#fragments---规则片段复用)
- [states - 状态机与 PDA 定义](#states---状态机与-pda-定义)
- [Pattern 匹配规则](#pattern-匹配规则)
- [样式系统](#样式系统)
- [状态转换与下推自动机（PDA）](#状态转换与下推自动机pda)
- [语法导入 importSyntax](#语法导入-importsyntax)
- [子状态 subState 与 subStates](#子状态-substate-与-substates)
- [行尾转换 onLineEndState 与 onLineEndPop](#行尾转换-onlineendstate-与-onlineendpop)
- [scopeRules - 作用域规则](#scoperules---作用域规则)
- [bracketRules - 括号匹配规则](#bracketrules---括号匹配规则)
- [内联样式模式 styles](#内联样式模式-styles)
- [完整示例](#完整示例)
- [最佳实践与性能清单](#最佳实践与性能清单)

---

## 基本结构

一个完整的 SweetLine 语法规则 JSON 文件结构如下：

```json
{
  "name": "languageName",
  "fileNames": ["SpecialFile"],
  "fileSuffixes": [".ext1", ".ext2"],
  "fileNamePatterns": ["(?:generated|templated)\\.ext1"],
  "variables": { ... },
  "keywords": {
    "keyword": ["if", "else", "return"],
    "builtin": ["true", "false", "null"]
  },
  "delimited": [
    { "name": "doubleString", "kind": "string", "start": "\"", "end": "\"", "escape": "\\", "style": "string" },
    { "name": "blockComment", "kind": "blockComment", "start": "/*", "end": "*/", "multiLine": true, "style": "comment" },
    { "name": "lineComment", "kind": "lineComment", "start": "//", "style": "comment" }
  ],
  "fragments": { ... },
  "styles": [ ... ],
  "states": {
    "default": [ ... ],
    "stateName": [ ... ]
  },
  "scopeRules": {
    "skips": [ ... ],
    "rules": [ ... ]
  },
  "bracketRules": {
    "pairs": [ ... ]
  }
}
```

---

## 顶层字段

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `name` | string | 是 | 语法规则名称，用于 `Engine::findSyntaxByName()` 查找和 `importSyntax` 引用 |
| `fileName` | string | 否 | 精确 basename 匹配，是单个 `fileNames` 条目的简写 |
| `fileNames` | string[] | 否 | 精确 basename 列表，用于 `Engine::findSyntaxByFileName()` 匹配 |
| `fileSuffix` | string | 否 | basename 后缀匹配，是单个 `fileSuffixes` 条目的简写 |
| `fileSuffixes` | string[] | 否 | basename 后缀列表，例如 `.java`、`.gradle.kts` |
| `fileNamePattern` | string | 否 | 完整 basename 正则匹配，是单个 `fileNamePatterns` 条目的简写 |
| `fileNamePatterns` | string[] | 否 | 完整 basename 正则列表，仅在精确文件名和后缀都不够表达时使用 |
| `variables` | object | 否 | 可复用的正则表达式变量定义（`${变量名}`） |
| `keywords` | object | 否 | 声明式 O(1) 关键字分组，在状态中通过 `useKeywords` 引用 |
| `delimited` | array | 否 | 声明式 `memchr` 加速字符串/注释规则，在状态中通过 `useDelimited` 引用，并自动继承为作用域/括号跳过规则 |
| `fragments` | object | 否 | 可复用的规则数组，可通过 `include` / `includes` 原地展开 |
| `styles` | array | 否 | 内联样式定义（在以 `inline_style = true` 编译时使用） |
| `states` | object | 是 | 状态机 / PDA 定义，包含 `"default"` 及其他状态 |
| `scopeRules` | object | 否 | 缩进导引线使用的作用域分析规则 |
| `bracketRules` | object | 否 | 彩虹括号和 O(log N) 括号匹配分析使用的括号规则 |

> `fileName`、`fileNames`、`fileSuffix`、`fileSuffixes`、`fileNamePattern`、`fileNamePatterns` 中至少需要提供一项。文件路由仅基于 basename 且区分大小写，`Engine::findSyntaxByFileName()` 按顺序优先匹配精确 `fileNames`，其次是最长匹配的 `fileSuffixes`，最后是 `fileNamePatterns`。

---

## variables - 变量定义

`variables` 用于定义可复用的正则表达式片段，在 `pattern` 中通过 `${变量名}` 引用。变量可以引用其他变量（支持嵌套展开）。

```json
{
  "variables": {
    "identifier": "[a-zA-Z_]\\w*",
    "whiteSpace": "[ \\t\\f]",
    "any": "[\\S\\s]",
    "primitiveType": "void|boolean|byte|char|short|int|long|float|double"
  }
}
```

**在 pattern 中使用：**

```json
{
  "pattern": "\\b(${primitiveType})\\b${whiteSpace}+(${identifier})",
  "styles": [1, "keyword", 2, "variable"]
}
```

展开后等价于：

```text
\b(void|boolean|byte|char|short|int|long|float|double)\b[ \t\f]+([a-zA-Z_]\w*)
```

**注意事项：**
- 变量名区分大小写。
- 变量支持嵌套引用（如 `"identifier": "${identifierStart}${identifierPart}"`）。
- JSON 中的反斜杠需要双重转义：正则 `\b` 在 JSON 中写作 `\\b`。
- 变量仅在 `pattern` 字段中展开（不作用于 `keywords`、`delimited`、`scopeRules`、`bracketRules` 等字面量字段）。

---

## keywords - 声明式关键字表

SweetLine 提供一等公民的声明式关键字表，在编译期直接构建为扁平开放寻址的 **O(1) 哈希表（`KeywordTable`）**，避免使用庞大的正则多分支（`\b(if|else|...)\b`）。

### 顶层 `keywords` 定义

顶层 `"keywords"` 对象中的每个条目表示一个关键字分组，支持两种写法：

1. **数组简写形式**——键名同时作为分组名与样式名：

```json
{
  "keywords": {
    "keyword": ["public", "private", "if", "else", "for", "while", "return"],
    "builtin": ["true", "false", "null"]
  }
}
```

2. **完整对象形式**——可显式指定 `style`、大小写敏感性与额外词字符：

```json
{
  "keywords": {
    "primitiveKeyword": {
      "style": "keyword",
      "words": ["void", "boolean", "byte", "char", "short", "int", "long", "float", "double"]
    },
    "sqlKeyword": {
      "style": "keyword",
      "caseInsensitive": true,
      "words": ["SELECT", "FROM", "WHERE", "JOIN", "GROUP", "ORDER"]
    },
    "kebabKeyword": {
      "style": "keyword",
      "extraWordChars": "-",
      "words": ["flex-direction", "align-items", "justify-content"]
    }
  }
}
```

| 字段 | 类型 | 必填 | 默认值 | 说明 |
|------|------|------|--------|------|
| `style` | string | 否 | 分组键名 | 匹配成功时应用的样式名 |
| `words` | string[] | 是 | — | 非空字面关键字列表（非正则） |
| `caseInsensitive` | boolean | 否 | `false` | 是否忽略 ASCII 字母大小写 |
| `extraWordChars` | string | 否 | `""` | 除 `[A-Za-z0-9_]` 外额外视作单词字符的字符集 |

### 在状态中引用（`useKeywords`）

在状态数组中，可以引用单个分组，也可以**将多个相邻分组直接合并为一个 O(1) 哈希表**：

```json
{
  "states": {
    "default": [
      { "useKeywords": ["keyword", "stdClass", "builtin"] }
    ],
    "genericType": [
      { "useKeywords": "genericKeyword" }
    ]
  }
}
```

当 `"useKeywords"` 传入分组名数组（如 `["keyword", "builtin"]`）时，编译器会把所有词条及其各自的 style ID 合并进**同一张 `KeywordTable`**：
- 词法扫描只需切分一次标识符并进行一次 O(1) 哈希查找，即可直接得到对应的样式 ID。
- 若多个合并分组包含同一个词，靠前的分组优先。
- 合并后的 `caseInsensitive` 取自第一个分组，`extraWordChars` 为所有合并分组的并集。
- `useKeywords` 条目同样支持可选的 `"state"`、`"push"`、`"pop"` 状态转换字段。

### 状态内联 `keywords`

如果某组关键字只在单一状态使用，可以直接内联声明而无需写入顶层 `keywords`：

```json
{
  "keywords": ["extends", "implements", "permits"],
  "style": "keyword",
  "caseInsensitive": false,
  "extraWordChars": ""
}
```

内联 `keywords` 同样支持可选的 `"state"`、`"push"`、`"pop"` 字段。

### 词边界注意事项（避免混入带连字符的词）

`KeywordTable` 会将 `[A-Za-z0-9_]`、`extraWordChars` 以及**表中任意词条出现的所有字符**都加入单词延续字符掩码（`m_cont_mask_`），并在左右两侧据此检查词边界。

> **重要提示：** 不要将包含连字符或其他标点的词（例如 Java 的 `"non-sealed"`）与普通 ASCII 关键字（例如 `"return"`、`"if"`）混放在同一个关键字分组中，除非你明确希望 `-` 对整张表都作为词字符生效。否则 `-` 会被视作词内字符，导致 `return-1` 或 `a-if` 无法匹配 `return` / `if`。

对于零星带连字符的关键字，建议像 `syntaxes/java.json` 那样在 `useKeywords` 之前用单独的正则规则匹配；对于整组均为 kebab-case 的语言（如 CSS），再将其放入声明了 `extraWordChars: "-"` 的独立分组：

```json
[
  { "pattern": "\\bnon-sealed\\b", "style": "keyword" },
  { "useKeywords": ["keyword", "builtin"] }
]
```

---

## delimited - 声明式字符串与注释

SweetLine 提供一等公民的声明式 `delimited` 规则，专门用于描述字符串与注释。引擎不再依赖正则循环或逐字符兜底状态，而是通过 **`memchr` 加速的原生扫描器**线性扫描结束分隔符，并自动提供跨行 PDA 续行状态和结构分析跳过规则继承。

### 顶层 `delimited` 定义

顶层 `"delimited"` 是一个规则对象数组：

```json
{
  "delimited": [
    {
      "name": "textBlock",
      "kind": "string",
      "start": "\"\"\"",
      "end": "\"\"\"",
      "escape": "\\",
      "multiLine": true,
      "style": "string",
      "innerState": "stringInner",
      "skipInScope": false,
      "skipInBracket": false
    },
    {
      "name": "doubleString",
      "kind": "string",
      "start": "\"",
      "end": "\"",
      "escape": "\\",
      "multiLine": false,
      "style": "string",
      "innerState": "stringInner"
    },
    {
      "name": "blockComment",
      "kind": "blockComment",
      "start": "/*",
      "end": "*/",
      "multiLine": true,
      "style": "comment",
      "innerState": "urlOnly"
    },
    {
      "name": "lineComment",
      "kind": "lineComment",
      "start": "//",
      "style": "comment",
      "innerState": "urlOnly"
    }
  ]
}
```

| 字段 | 类型 | 必填 | 默认值 | 说明 |
|------|------|------|--------|------|
| `name` | string | 顶层必填 / 内联可选 | — | 规则名称，供 `useDelimited` 引用 |
| `kind` | string | 否 | 自动推断* | `"lineComment"`、`"blockComment"` 或 `"string"` |
| `start` | string | 是 | — | 字面起始分隔符（非正则） |
| `end` | string | 条件必填 | `string` 默认等于 `start` | 字面结束分隔符；`lineComment` 省略，`blockComment` 必填 |
| `escape` | string | 否 | `""` | 扫描结束分隔符时跳过的字面转义前缀（如 `"\\"`） |
| `multiLine` | boolean | 否 | `false`（`blockComment` 恒为 `true`） | 未闭合时是否跨行延续 |
| `style` | string | 是 | — | 分隔符及内部默认文本的样式名 |
| `innerState` | string | 否 | — | 可选的内部子状态（如 `"urlOnly"`、`"stringInner"`、`"doubleStringInner"`） |
| `skipInScope` | boolean | 否 | `true` | 是否自动继承到 `scopeRules.skips` |
| `skipInBracket` | boolean | 否 | `true` | 是否自动继承到 `bracketRules.skips` |

> `*` 省略 `kind` 时：`end` 为空推断为 `"lineComment"`；否则 `multiLine` 为 `true` 推断为 `"blockComment"`；其余推断为 `"string"`。

### 在状态中引用（`useDelimited`）与内联 `delimited`

在状态数组中使用 `useDelimited` 引用一条或多条顶层规则：

```json
{ "useDelimited": ["textBlock", "doubleString", "singleString"] }
```

```json
{ "useDelimited": "lineComment" }
```

也可以在状态内直接内联定义（无需 `name`）：

```json
{
  "delimited": {
    "kind": "string",
    "start": "'",
    "end": "'",
    "escape": "\\",
    "style": "string"
  }
}
```

> **顺序建议：** 共享前缀的分隔符务必把更长的排在前面（例如 `["textBlock", "doubleString"]`，确保 `"""` 先于 `"` 匹配）。如果语言另有专用文档注释状态（如 Java/Kotlin 的 `/** ... */`），请将其放在 `{ "useDelimited": ["blockComment", "lineComment"] }` 之前。

### `innerState` 内容子状态高亮

当配置了 `innerState`（例如注释中的 `"urlOnly"`，或字符串中的 `"stringInner"` 用于转义与 `${...}` 插值）时，引擎仍先以 `memchr` 定位整段文本，再通过首字节触发掩码快速检查内部是否出现 `innerState` 的触发字节；若未出现则直接输出整段合并后的 token，完全不触发子状态匹配。内部未被 `innerState` 命中的区间会自动回填父 `delimited` 的 `style`。

```json
"urlOnly": [
  { "include": "urlRule" }
],
"doubleStringInner": [
  { "include": "urlRule" },
  { "pattern": "\\$\\{[^}]*\\}", "style": "annotation" },
  { "pattern": "\\$${identifier}", "style": "annotation" },
  { "pattern": "\\\\.", "style": "string" }
]
```

### 多行跨行自动 PDA 续行状态

对于所有 `multiLine: true` 的 `delimited` 规则（包含所有 `blockComment`），编译器会自动生成一个内部续行状态，并采用 **PDA `push` / `pop`** 语义运行：
- 若当前行未遇到结束分隔符，引擎自动将该续行状态压栈（`push`）。
- 后续行直接由 `memchr` 扫描 `end`（并按需执行 `innerState`）。
- 遇到 `end` 时自动弹栈（`pop`），精确返回到**当初打开该注释或字符串的调用状态**（例如回到 `classHeader` 或嵌套代码块），不再像传统 FSM 那样丢失外层上下文。

### 自动继承到 `scopeRules` 与 `bracketRules`

所有 `delimited` 规则（顶层或内联）都会自动生成对应的词法跳过规则，并合并到：
- `scopeRules.skips`（当 `skipInScope` 为 `true`，默认值），以及
- `bracketRules.skips`（当 `skipInBracket` 为 `true`，默认值）。

与显式手写 `skips` 重复的条目会自动去重。若某条分隔符不应加入结构扫描跳过集合，可显式设置 `"skipInScope": false` 或 `"skipInBracket": false`。

---

## fragments - 规则片段复用

`fragments` 用于定义可复用的规则数组，并通过 `include` / `includes` 在 `states`（或其他 fragments）中原地展开。fragment 内部可包含任意合法状态条目（`pattern`、`useKeywords`、`useDelimited`、PDA 转换等）。

```json
{
  "fragments": {
    "urlRule": [
      {
        "pattern": "(?:(?:https?|ftp)://|www\\.)[A-Za-z0-9._~:/?#\\[\\]@!$&()*+,;=%-]*[A-Za-z0-9_~/#@%=+-]",
        "style": "url"
      }
    ],
    "numberLiteralRule": [
      { "pattern": "\\b(?:[0-9][0-9_]*\\.?[0-9_]*(?:[eE][+-]?[0-9_]+)?[fFlL]?)\\b", "style": "number" }
    ]
  },
  "states": {
    "default": [
      { "include": "numberLiteralRule" },
      { "includes": ["urlRule"] }
    ]
  }
}
```

**规则说明：**
- `include`：引用单个 fragment（`string`）。
- `includes`：按数组顺序引用多个 fragment（`string[]`）。
- 展开在当前位置原地完成，保持原有规则优先级不变。
- `include` / `includes` 对象不能与其他字段混写。
- 循环引用 fragment 会在编译期抛出 `SyntaxCompileError`。

---

## states - 状态机与 PDA 定义

`states` 是语法规则的核心。在 SweetLine 中，`states` 定义了一个**下推自动机（PDA）**（当语法未使用 `push`、`pop`、`onLineEndPop` 或多行 `delimited` 时，自动零开销退化为平面有限状态机）。

### 必须包含 `default` 状态

`default` 是初始状态（状态 ID `0`），所有文档解析均从此状态开始。每个状态是一个有序规则数组 `[]`，引擎在当前位置按数组顺序评估适用规则，并采纳第一条成功匹配的规则。

```json
{
  "states": {
    "default": [
      { "useKeywords": ["keyword", "builtin"] },
      { "useDelimited": ["doubleString", "blockComment", "lineComment"] },
      { "pattern": "[{}()\\[\\];,.]", "style": "punctuation" }
    ]
  }
}
```

---

## Pattern 匹配规则

状态数组中的每个元素可以是**正则匹配规则**，也可以是**声明式/特殊规则**：

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `pattern` | string | 是* | Oniguruma 正则表达式，支持 `${变量名}` 替换 |
| `style` | string | 否 | 整个匹配的样式名称（与 `styles` 二选一） |
| `styles` | array | 否 | 捕获组样式映射 `[组号, "样式名", ...]`（与 `style` 二选一） |
| `subState` | string | 否 | 将整个匹配文本（组 `0`）交给子状态处理 |
| `subStates` | array | 否 | 将指定捕获组 `[组号, "状态名", ...]` 交给子状态处理 |
| `state` | string | 否 | 匹配后替换栈顶状态（与 `push` 互斥） |
| `push` | string | 否 | 匹配后向 PDA 状态栈压入目标状态（与 `state` 互斥） |
| `pop` | boolean \| integer | 否 | 匹配后弹出 `1` 层（`true`）或 `N` 层状态栈 |
| `useKeywords` | string \| string[] | 否* | 引用（并合并）一个或多个顶层 `keywords` 分组 |
| `keywords` | string[] | 否* | 内联关键字表条目（需配 `style`，可选 `caseInsensitive`/`extraWordChars`/`state`/`push`/`pop`） |
| `useDelimited` | string \| string[] | 否* | 引用一个或多个顶层 `delimited` 规则 |
| `delimited` | object | 否* | 内联 `delimited` 规则对象 |
| `importSyntax` | string | 否* | 将另一个已编译语法的 `default` 规则及其依赖状态导入当前状态 |
| `#ifdef` | string | 否 | 配合 `importSyntax` 使用，仅在 `Engine` 定义了对应宏时导入 |
| `onLineEndState` | string | 否* | 行尾替换栈顶状态（特殊规则，不含 `pattern`） |
| `onLineEndPop` | boolean \| integer | 否* | 行尾弹出 `1` 层（`true`）或 `N` 层状态栈（特殊规则，不含 `pattern`） |
| `include` | string | 否* | 原地展开单个已命名 fragment（特殊规则，不含 `pattern`） |
| `includes` | string[] | 否* | 原地展开多个已命名 fragment（特殊规则，不含 `pattern`） |

> `*` 普通正则规则必须提供 `pattern`，且至少包含 `style`、`styles`、`subState`、`subStates`、`push` 或 `pop` 之一。声明式规则与特殊规则不含 `pattern`。

### 正则表达式说明

SweetLine 使用 [Oniguruma](https://github.com/kkos/oniguruma) 正则语法（UTF-8 编码），支持：
- 标准正则：`\b`、`\w`、`\d`、`\s`、`.`、`*`、`+`、`?`、`|`、`()`、`[]`、`(?:...)`
- Unicode 属性：`\p{Han}`、`\p{L}`、`\p{N}` 等
- 零宽前瞻与变长后顾断言：`(?=...)`、`(?!...)`、`(?<=...)`、`(?<!...)`
- 非贪婪量词：`*?`、`+?`、`??`

### 分层编译与匹配优先级

同一状态内的匹配严格遵循**数组顺序优先（最先列出的规则优先）**原则。

在 SweetLine 内部，编译器会为每个状态构建 **256 项首字节分发表**，并自动把每条规则编译到语义完全等价的最快执行层级：
1. `DELIMITED`：`memchr` 加速原生扫描器（`useDelimited` / 内联 `delimited`）
2. `EXACT_LITERAL`：固定字面量直接字节比较
3. `KEYWORD_TABLE`：O(1) 哈希查表（`useKeywords` / 内联 `keywords`，以及自动识别的 `\b(?:a|b|...)\b` 正则）
4. `TOKEN_DFA`：编译期预确定化、运行时无锁的 ASCII 字节 DFA（最多 256 状态），覆盖单样式正则
5. `ANY_SINGLE_CHAR`：末尾 `.` / `${any}` 兜底规则的批量快跳优化
6. `ONIG_ANCHORED`：多捕获组、`subStates`、前后顾断言、Unicode 属性或非 ASCII 回退时使用锚定 Oniguruma 正则（包含 `\G` 锚点的状态自动回退为合并 Oniguruma 正则）

因此更具体的规则应放在更通用的规则之前：

```json
[
  { "pattern": "\\b(class)\\b${whiteSpace}+(${identifier})", "styles": [1, "keyword", 2, "class"] },
  { "useKeywords": ["keyword", "builtin"] }
]
```

---

## 样式系统

### 方式一：`style` - 整体样式

将整个匹配文本应用同一个样式：

```json
{
  "pattern": "@${identifier}",
  "style": "annotation"
}
```

### 方式二：`styles` - 捕获组样式映射

将不同捕获组映射到不同样式，格式为 `[组号, "样式名", ...]`：

```json
{
  "pattern": "\\b(class)\\b${whiteSpace}+(${identifier})",
  "styles": [1, "keyword", 2, "class"]
}
```

- 组号从 **1** 开始（对应正则中的第一个 `()` 捕获组）。
- 未被任何捕获组覆盖的文本（包括组间空白）保持默认未着色状态（`style_id = 0`）。

### 常用样式名称约定

SweetLine 不限制样式名，可完全自定义。内置语法通常使用如下约定：

| 名称 | 典型用途 | 名称 | 典型用途 |
|------|----------|------|----------|
| `keyword` | 语言关键字 | `string` | 字符串字面量 |
| `number` | 数字字面量 | `comment` | 注释 |
| `class` | 类/类型名 | `method` | 方法/函数名 |
| `variable` | 变量名 | `property` | 属性/特性名 |
| `punctuation` | 标点/运算符 | `annotation` | 注解/装饰器/插值 |
| `builtin` | 内置常量/函数 | `preprocessor` | 预处理器指令 |
| `url` | 字符串/注释中的链接 | | |

在默认的外部样式 ID 模式下，通过 `Engine::registerStyle()` 注册名称与 ID 映射：

```cpp
engine.registerStyle("keyword", 1);
engine.registerStyle("string", 2);
```

---

## 状态转换与下推自动机（PDA）

SweetLine 采用由驻留式 `StateStackTable` 驱动的**下推自动机（PDA）**状态模型：
- 每条唯一的状态栈路径会被驻留（intern）为一个紧凑的 32 位状态 ID，因此每行状态缓存依然保持 4 字节/行（`ChunkedStateTable`）。
- 状态栈最大深度为 **64** 层；达到 64 层继续压栈时会安全替换栈顶帧，防止无限增长。
- 仅使用平面 `"state"` 的语法不会启用栈表查找，无额外运行时开销。

### 转换字段说明

| 字段 | 语义 |
|------|------|
| `"state": "<目标状态>"` | **替换栈顶状态**，保留其下方的父栈帧（深度为 1 时与平面 FSM 切换完全一致）。不能与 `"push"` 同时出现在同一条规则中。 |
| `"push": "<目标状态>"` | 将 `<目标状态>` **压入状态栈**，后续可通过 `"pop"` 精确返回当前调用状态。 |
| `"pop": true \| <N>` | 从状态栈**弹出** `1` 层（`true`）或 `N` 层；深度为 1 时继续弹栈会安全回到 `"default"`。若同一条规则同时指定 `"pop"` 和 `"push"` / `"state"`，会先执行 `"pop"`。 |

### 示例 1：任意深度嵌套块注释（OCaml / Rust / Kotlin）

借助 `push` / `pop`，嵌套注释只需定义一个状态，不再需要手写 `blockComment1..4` 之类的深度展开状态：

```json
{
  "states": {
    "default": [
      { "pattern": "\\(\\*", "style": "comment", "push": "blockComment" }
    ],
    "blockComment": [
      { "pattern": "\\(\\*", "style": "comment", "push": "blockComment" },
      { "pattern": "\\*\\)", "style": "comment", "pop": true },
      { "pattern": "${any}", "style": "comment" }
    ]
  }
}
```

### 示例 2：嵌套 JSX/TSX 标签与 `{ ... }` 嵌入表达式

在 `syntaxes/jsx.json` 中，进入标签时 `push` `jsxTag`，遇到 `>` 用 `"state": "jsxBody"` 原位替换栈顶，子标签再次 `push` `jsxTag`，`{` 压入 `embeddedExpr`，闭合标签或 `}` 直接 `pop` 回外层——无需 `jsxTag1..4` 即可优雅支持最多 64 层嵌套：

```json
{
  "states": {
    "default": [
      { "pattern": "(<)(${componentTag})(?=(?:${whiteSpace}|/|>|$))", "styles": [1, "punctuation", 2, "class"], "push": "jsxTag" },
      { "importSyntax": "javascript" }
    ],
    "jsxTag": [
      { "pattern": "(/>)", "style": "punctuation", "pop": true },
      { "pattern": "(>)", "style": "punctuation", "state": "jsxBody" },
      { "pattern": "(${attrName})${whiteSpace}*(=)${whiteSpace}*(\\{)", "styles": [1, "property", 2, "punctuation", 3, "punctuation"], "push": "embeddedExpr" },
      { "pattern": "${attrName}", "style": "property" }
    ],
    "jsxBody": [
      { "pattern": "(</)(${componentTag})${whiteSpace}*(>)", "styles": [1, "punctuation", 2, "class", 3, "punctuation"], "pop": true },
      { "pattern": "(<)(${componentTag})(?=(?:${whiteSpace}|/|>|$))", "styles": [1, "punctuation", 2, "class"], "push": "jsxTag" },
      { "pattern": "(\\{)", "styles": [1, "punctuation"], "push": "embeddedExpr" }
    ],
    "embeddedExpr": [
      { "pattern": "(\\{)", "styles": [1, "punctuation"], "push": "embeddedExpr" },
      { "pattern": "(\\})", "styles": [1, "punctuation"], "pop": true },
      { "importSyntax": "javascript" }
    ]
  }
}
```

### 示例 3：多入口共享子状态

当同一个状态（如 `syntaxes/kotlin.json` 中的 `docComment`）可能从 `default` 或 `classHeader` 等多个状态进入时，入口统一写 `"push": "docComment"`、出口写 `"pop": 1`（或 `"pop": true`），即可在结束时准确恢复原状态。

### 零宽匹配与状态切换

SweetLine 支持长度为 `0` 的零宽匹配，用于“只检查不消耗字符”的状态切换：

```json
{
  "pattern": "^(?=[^ \\t])",
  "style": "string",
  "state": "default"
}
```

引擎内置防死循环保护：同一字节位置最多允许一次连续零宽匹配。

---

## 语法导入 importSyntax

`importSyntax` 会将另一个已编译语法的 `default` 状态规则（包括其中的 `useKeywords`、`useDelimited` 与 PDA 规则）合并到当前状态，并自动偏移其依赖状态 ID。被导入的语法必须先于宿主语法在 `Engine` 中完成编译。

### 基本语法

```json
{
  "importSyntax": "python"
}
```

### 条件导入（`#ifdef`）

```json
{
  "importSyntax": "java",
  "#ifdef": "ANDROID"
}
```

仅当 `Engine` 定义了对应宏（`engine.defineMacro("ANDROID")`）时才会执行导入，否则忽略该规则。

**注意：**
- `importSyntax` 是特殊规则，不含 `pattern` / `style` / `styles`。
- `#ifdef` 仅在 `importSyntax` 规则上生效。
- 被导入状态中跳回其自身 `default` 的转换会自动重映射到发起 `importSyntax` 的宿主状态。

---

## 子状态 subState 与 subStates

`subState` 与 `subStates` 允许将匹配到的局部文本交给另一个状态继续细分高亮，而不改变外层行状态。

### `subState`（整体匹配委托）

将整个匹配区间（组 `0`）交给子状态处理：

```json
{
  "pattern": "\\$\\{[^}]*\\}",
  "subState": "embeddedExpr"
}
```

### `subStates`（指定捕获组委托）

按 `[捕获组号, "状态名", ...]` 委托指定捕获组：

```json
{
  "pattern": "(${identifier})${whiteSpace}*(<)([^()]*)(>)${whiteSpace}+(${identifier})",
  "styles": [1, "class", 2, "punctuation", 4, "punctuation", 5, "variable"],
  "subStates": [3, "genericType"]
}
```

对于 `List<String> names`：
- 组 1（`List`）→ `class`
- 组 2（`<`）→ `punctuation`
- 组 3（`String`）→ 递归交给 `genericType` 状态处理
- 组 4（`>`）→ `punctuation`
- 组 5（`names`）→ `variable`

`genericType` 可递归调用自身，处理嵌套泛型（如 `Map<String, List<Integer>>`）：

```json
"genericType": [
  { "useKeywords": "genericKeyword" },
  {
    "pattern": "(${identifier})${whiteSpace}*(<)([^()]*)(>)",
    "styles": [1, "class", 2, "punctuation", 4, "punctuation"],
    "subStates": [3, "genericType"]
  },
  { "pattern": "${identifier}", "style": "class" },
  { "pattern": "[,\\[\\]?]", "style": "punctuation" }
]
```

> **注意：** 不要将同一个捕获组同时写入 `styles` 和 `subStates`，否则 `styles` 会覆盖子状态结果。

---

## 行尾转换 onLineEndState 与 onLineEndPop

默认情况下，**当前状态（及 PDA 状态栈）会在行尾保持不变并延续到下一行**。当需要在行尾自动离开、切换或弹出状态时，请在状态数组中使用 `onLineEndState` 或 `onLineEndPop`。

### `onLineEndState` - 行尾替换栈顶状态

在当前行结束时，将栈顶帧替换为目标状态：

```json
"returnType": [
  { "include": "genericTypeRefRule" },
  { "pattern": "[={]", "style": "punctuation", "state": "default" },
  { "pattern": "${identifier}", "style": "class" },
  { "onLineEndState": "default" }
]
```

如果该行未遇到 `{` 或 `=`，下一行会自动回到 `default`。如果希望明确表达状态跨行保持，也可以显式写出 `{ "onLineEndState": "classHeader" }`。

### `onLineEndPop` - 行尾弹栈

在当前行结束时弹出 `1` 层（`true`）或 `N` 层状态栈，非常适合从多个不同调用状态进入的单行子上下文：

```json
"singleLineDirective": [
  { "useKeywords": "directiveKeyword" },
  { "onLineEndPop": true }
]
```

也支持非负整数（如 `{ "onLineEndPop": 2 }`）。若同一状态同时写了 `onLineEndPop`（`> 0`）与 `onLineEndState`，`onLineEndPop` 优先。

> 建议将 `onLineEndState` / `onLineEndPop` 放在状态规则数组的**最后一个元素**。

---

## scopeRules - 作用域规则

`scopeRules` 定义缩进导引线分析使用的词法跳过区域和作用域标记。引擎直接扫描原始文本（通过 Dyck 幺半群 B-Tree 或缩进检查点扫描器），无需先执行语法高亮。

```json
{
  "scopeRules": {
    "skips": [
      { "kind": "string", "start": "\"", "end": "\"", "escape": "\\" }
    ],
    "rules": [
      { "kind": "delimiter", "start": "{", "end": "}", "branches": ["case"] }
    ]
  }
}
```

### 从 `delimited` 自动继承跳过规则

所有 `skipInScope` 为 `true`（默认）的 `delimited` 规则都会**自动继承**到 `scopeRules.skips` 中，并与显式声明的 `skips` 自动去重。当所有注释和字符串都通过 `delimited` 声明时，通常可以完全省略 `scopeRules.skips`（见 `syntaxes/java.json` 和 `syntaxes/kotlin.json`）。

### 显式 Skip 规则（`scopeRules.skips`）

| 字段 | 类型 | 说明 |
|------|------|------|
| `kind` | string | `lineComment`、`blockComment` 或 `string` |
| `start` | string | 跳过区域的字面起始文本 |
| `end` | string | 跳过区域的字面结束文本；`lineComment` 省略，`string` 默认等于 `start` |
| `escape` | string | 可选，字符串类跳过规则使用的字面转义序列 |
| `multiLine` | boolean | 是否允许跨行（`blockComment` 恒为跨行） |

### Scope 规则（`scopeRules.rules`）

| 字段 | 类型 | 说明 |
|------|------|------|
| `kind` | string | `delimiter`、`word` 或 `indentStart` |
| `start` | string | 字面作用域开始标记 |
| `end` | string | 字面作用域结束标记；`delimiter` 和 `word` 必填，`indentStart` 省略 |
| `branches` | string[] | 可选，代码块内的分支关键字（如 `case`、`else`、`elif`） |

- `delimiter`：按字面文本匹配（如 `{` / `}`）。
- `word`：按字面文本匹配并要求两侧单词边界（如 `begin` / `end`、`if` / `fi`）。
- `indentStart`：遇到如 `:`（Python）这类起始标记开启作用域，并在缩进回退时关闭。

```json
{
  "scopeRules": {
    "skips": [
      { "kind": "string", "start": "\"", "end": "\"", "escape": "\\" },
      { "kind": "string", "start": "'", "end": "'", "escape": "\\" }
    ],
    "rules": [
      { "kind": "indentStart", "start": ":" }
    ]
  }
}
```

> `start`、`end`、`branches` 均为字面文本，不是正则表达式。

---

## bracketRules - 括号匹配规则

`bracketRules` 定义彩虹括号渲染和 O(log N) 任意距离 `findMatchingBracket()` 查找使用的字面括号对。它基于 Dyck 幺半群 B-Tree 直接扫描原始文本，不依赖高亮 token 或 style ID。

```json
{
  "bracketRules": {
    "inheritScopeSkips": true,
    "pairs": [
      { "start": "(", "end": ")" },
      { "start": "[", "end": "]" },
      { "start": "{", "end": "}" }
    ]
  }
}
```

### 括号规则字段

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `pairs` | object[] | 是 | 非空字面括号对数组（`start` 与 `end` 均不能为空且不能相同） |
| `inheritScopeSkips` | boolean | 否 | 是否复用 `scopeRules.skips`，默认 `true` |
| `skips` | object[] | 否 | 额外显式跳过规则，格式与 `scopeRules.skips` 相同 |

与 `scopeRules` 一样，所有 `skipInBracket` 为 `true`（默认）的 `delimited` 规则也会**自动加入** `bracketRules.skips` 并与继承的跳过规则去重——即便没有定义 `scopeRules` 或将 `inheritScopeSkips` 设为 `false` 同样生效。较长的括号或跳过标记优先于较短标记匹配。

---

## 内联样式模式 styles

在内联样式模式下，颜色和字体属性直接写在 JSON 的 `styles` 数组中，无需外部调用 `Engine::registerStyle()`。

```json
{
  "styles": [
    {
      "name": "keyword",
      "foreground": "#FF569CD6",
      "background": "#00000000",
      "tags": ["bold"]
    },
    {
      "name": "string",
      "foreground": "#FFBD63C5"
    },
    {
      "name": "comment",
      "foreground": "#FF60AE6F",
      "tags": ["italic"]
    }
  ]
}
```

| 字段 | 类型 | 说明 |
|------|------|------|
| `name` | string | 样式名，供各类规则、`keywords` 与 `delimited` 引用 |
| `foreground` | string | 前景色，支持 `#AARRGGBB`（或 `#RRGGBB`，Alpha 默认为 `FF`） |
| `background` | string | 可选背景色，格式为 `#AARRGGBB`（或 `#RRGGBB`） |
| `tags` | string[] | 可选字体标记：`"bold"`、`"italic"`、`"strikethrough"` |

在 `Engine` 编译语法时传入 `inline_style = true` 即可启用内联样式模式：

```cpp
auto syntax = engine.compileFile("my_lang.json", /*inline_style=*/true);
// 或：auto syntax = engine.compileJson(json_text, /*inline_style=*/true);

// 通过 Syntax::palette() 查询输出 Token::style_id 对应的颜色与字体标记：
Style s = syntax->palette().style(token.style_id);
```

> 内联样式模式下，规则中引用的每个样式名都必须在顶层 `styles[]` 中声明，否则编译会抛出 `SyntaxCompileError`（`ERR_INLINE_STYLE_REFERENCE_NOT_FOUND`）。

---

## 完整示例

下面是一个符合 SweetLine 推荐写法的简化版 Java 语法示例，涵盖 `keywords` + `useKeywords`、`delimited` + `useDelimited`（含 `innerState` 与自动跳过继承）、`fragments`、文档注释的 PDA `push`/`pop`、`subStates`、`scopeRules` 与 `bracketRules`：

```json
{
  "name": "java",
  "fileSuffixes": [".java"],
  "variables": {
    "identifier": "[a-zA-Z_$][\\w$]*",
    "whiteSpace": "[ \\t\\f]",
    "any": "[\\S\\s]",
    "primitiveType": "void|boolean|byte|char|short|int|long|float|double"
  },
  "keywords": {
    "keyword": [
      "public", "private", "protected", "static", "final", "abstract",
      "sealed", "permits", "extends", "implements", "new", "return",
      "if", "else", "for", "while", "switch", "case", "var"
    ],
    "primitiveKeyword": {
      "style": "keyword",
      "words": ["void", "boolean", "byte", "char", "short", "int", "long", "float", "double"]
    },
    "genericKeyword": {
      "style": "keyword",
      "words": ["extends", "super"]
    },
    "builtin": ["true", "false", "null"]
  },
  "delimited": [
    {
      "name": "textBlock",
      "kind": "string",
      "start": "\"\"\"",
      "end": "\"\"\"",
      "escape": "\\",
      "multiLine": true,
      "style": "string",
      "innerState": "stringInner",
      "skipInScope": false,
      "skipInBracket": false
    },
    {
      "name": "doubleString",
      "kind": "string",
      "start": "\"",
      "end": "\"",
      "escape": "\\",
      "multiLine": false,
      "style": "string",
      "innerState": "stringInner"
    },
    {
      "name": "singleString",
      "kind": "string",
      "start": "'",
      "end": "'",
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
      "style": "comment",
      "innerState": "urlOnly"
    },
    {
      "name": "lineComment",
      "kind": "lineComment",
      "start": "//",
      "style": "comment",
      "innerState": "urlOnly"
    }
  ],
  "fragments": {
    "urlRule": [
      {
        "pattern": "(?:(?:https?|ftp)://|www\\.)[A-Za-z0-9._~:/?#\\[\\]@!$&()*+,;=%-]*[A-Za-z0-9_~/#@%=+-]",
        "style": "url"
      }
    ]
  },
  "states": {
    "default": [
      {
        "pattern": "\\b(class|interface|enum|record)\\b${whiteSpace}+(${identifier})",
        "styles": [1, "keyword", 2, "class"],
        "state": "classHeader"
      },
      {
        "pattern": "\\b(new)\\b${whiteSpace}+(${identifier})${whiteSpace}*(<)([^()]*)(>)${whiteSpace}*(\\()",
        "styles": [1, "keyword", 2, "class", 3, "punctuation", 5, "punctuation", 6, "punctuation"],
        "subStates": [4, "genericType"]
      },
      {
        "pattern": "\\b(new)\\b${whiteSpace}+(${identifier})${whiteSpace}*(\\()",
        "styles": [1, "keyword", 2, "class", 3, "punctuation"]
      },
      { "pattern": "\\bnon-sealed\\b", "style": "keyword" },
      { "useKeywords": ["keyword", "builtin"] },
      { "pattern": "@${identifier}", "style": "annotation" },
      {
        "pattern": "\\b(${primitiveType})\\b${whiteSpace}+(${identifier})${whiteSpace}*(\\()",
        "styles": [1, "keyword", 2, "method", 3, "punctuation"]
      },
      {
        "pattern": "\\b(${primitiveType})\\b${whiteSpace}+(${identifier})${whiteSpace}*([;=,)])",
        "styles": [1, "keyword", 2, "variable", 3, "punctuation"]
      },
      { "useKeywords": "primitiveKeyword" },
      {
        "pattern": "(${identifier})${whiteSpace}*(\\()",
        "styles": [1, "method", 2, "punctuation"]
      },
      { "useDelimited": ["textBlock", "doubleString", "singleString"] },
      {
        "pattern": "\\b(?:[0-9][0-9_]*\\.?[0-9_]*(?:[eE][+-]?[0-9_]+)?[fFdDlL]?)\\b",
        "style": "number"
      },
      { "pattern": "/\\*\\*(?!/)", "style": "comment", "push": "docComment" },
      { "useDelimited": ["blockComment", "lineComment"] },
      { "pattern": "[.()\\[\\]{}+\\-*/<>=!&|;:,?~^%@]", "style": "punctuation" }
    ],
    "classHeader": [
      { "pattern": "/\\*\\*(?!/)", "style": "comment", "push": "docComment" },
      { "useDelimited": ["blockComment", "lineComment"] },
      {
        "pattern": "(<)([^()]*)(>)",
        "styles": [1, "punctuation", 3, "punctuation"],
        "subStates": [2, "genericType"]
      },
      { "useKeywords": "keyword" },
      { "pattern": "${identifier}", "style": "class" },
      { "pattern": "[,:]", "style": "punctuation" },
      { "pattern": "\\{", "style": "punctuation", "state": "default" },
      { "onLineEndState": "classHeader" }
    ],
    "genericType": [
      { "useKeywords": "genericKeyword" },
      {
        "pattern": "(${identifier})${whiteSpace}*(<)([^()]*)(>)",
        "styles": [1, "class", 2, "punctuation", 4, "punctuation"],
        "subStates": [3, "genericType"]
      },
      { "pattern": "${identifier}", "style": "class" },
      { "pattern": "[,\\[\\]?]", "style": "punctuation" }
    ],
    "stringInner": [
      { "include": "urlRule" },
      { "pattern": "\\\\.", "style": "string" }
    ],
    "urlOnly": [
      { "include": "urlRule" }
    ],
    "docComment": [
      { "pattern": "\\*/", "style": "comment", "pop": true },
      { "include": "urlRule" },
      { "pattern": "(@param)${whiteSpace}+(${identifier})", "styles": [1, "annotation", 2, "variable"] },
      { "pattern": "(@return|@throws|@since|@deprecated)\\b", "styles": [1, "annotation"] },
      { "pattern": "${any}", "style": "comment" }
    ]
  },
  "scopeRules": {
    "rules": [
      { "kind": "delimiter", "start": "{", "end": "}", "branches": ["case"] }
    ]
  },
  "bracketRules": {
    "pairs": [
      { "start": "(", "end": ")" },
      { "start": "[", "end": "]" },
      { "start": "{", "end": "}" }
    ]
  }
}
```

---

## 最佳实践与性能清单

### 性能最佳实践清单

- **优先使用 `keywords` + 合并 `useKeywords` 代替正则多分支：** 将相邻的关键字/内置类型/常量分组通过 `{ "useKeywords": ["keyword", "builtin"] }` 合并为单张 O(1) 哈希表，可大幅减少候选规则数并获得紧凑的首字节分发。
- **优先使用 `delimited` + `useDelimited` 描述字符串与注释：** 自动享受 `memchr` 加速、无触发字节时跳过 `innerState`、自动生成多行 PDA 续行状态，以及自动同步到 `scopeRules` 和 `bracketRules` 的跳过规则。
- **避免在正则中间使用灾难性贪婪 `(.*)` / `(.+)`：** 无界通配符或嵌套歧义量词会在超长行上引发二次方回溯（甚至触发 `AnalyzerConfig::regex_retry_limit`）。应改用否定字符类（如 `[^()]*`、`[^<>()]*`、`[^}]*`）：
  ```json
  // 推荐（有界字符类，线性时间）
  "(${identifier})${whiteSpace}*(<)([^()]*)(>)"

  // 避免（贪婪通配符跨整行回溯）
  "(${identifier})${whiteSpace}*(<)(.*)(>)"
  ```
- **用 PDA `push` / `pop` / `onLineEndPop` 处理嵌套结构：** 对嵌套块注释、模板字符串插值与 JSX/TSX 使用单状态 `push`/`pop` 替代人工展开的 `jsxTag1..4`、`blockComment1..4`；多入口共享子状态同样建议使用 `push`/`pop`。
- **避免把带连字符的词混入普通 ASCII 关键字表：** 零星连字符关键字（如 `non-sealed`）使用独立正则规则，或单独放入明确配置了 `extraWordChars` 的分组。
- **尽量保持单样式正则简洁：** 纯 ASCII 的单样式正则会自动编译为运行时无锁的 `TokenDfa`，在 ASCII 行上完全绕过 Oniguruma。

### 规则排列顺序与状态设计

1. **`default` 状态推荐规则顺序：**
   1. 需要切换状态或多捕获组着色的上下文声明（`class`、`fun`/`def`、`new`、`import`/`package`）
   2. 零星特殊字符关键字（如 `non-sealed`）与合并的 `useKeywords`
   3. 注解/装饰器与带类型声明/函数调用
   4. 字符串的 `useDelimited`（更长分隔符如 `"""` 放在 `"` 之前）
   5. 数字字面量
   6. 专用文档注释入口（如 `/**`），随后是块注释和行注释的 `useDelimited`
   7. 多字符运算符与单字符标点（兜底规则）
2. **状态生命周期设计原则：**
   - 未写 `onLineEndState` 或 `onLineEndPop` 时，状态默认跨行保持；若只想持续到行尾，请显式指定 `onLineEndState: "default"` 或 `onLineEndPop: true`。
   - 手写多行正则状态（如 `docComment`）应具备明确的退出规则（`pop: true` 或 `state: "default"`）和末尾 `${any}` 兜底（引擎会自动将其优化为批量快跳路径）。
   - 用 `variables` 抽离重复正则片段，用 `fragments` 复用规则块。
