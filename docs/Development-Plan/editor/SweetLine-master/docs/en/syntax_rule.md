# SweetLine Syntax Rule Configuration Guide

SweetLine uses JSON to define syntax highlighting, scope, and bracket rules. Each JSON file describes a language grammar that `Engine` compiles at runtime (`compileJson` / `compileFile`) into an immutable, thread-safe `Syntax` object backed by SweetLine's tiered lexer and Pushdown Automaton (PDA) runtime.

## Table of Contents

- [Basic Structure](#basic-structure)
- [Top-Level Fields](#top-level-fields)
- [variables - Variable Definitions](#variables---variable-definitions)
- [keywords - Declarative Keyword Tables](#keywords---declarative-keyword-tables)
- [delimited - Declarative Strings and Comments](#delimited---declarative-strings-and-comments)
- [fragments - Rule Fragment Reuse](#fragments---rule-fragment-reuse)
- [states - State Machine and PDA Definition](#states---state-machine-and-pda-definition)
- [Pattern Matching Rules](#pattern-matching-rules)
- [Style System](#style-system)
- [State Transitions and Pushdown Automaton (PDA)](#state-transitions-and-pushdown-automaton-pda)
- [importSyntax - Syntax Import](#importsyntax---syntax-import)
- [subState and subStates](#substate-and-substates)
- [onLineEndState and onLineEndPop](#onlineendstate-and-onlineendpop)
- [scopeRules - Scope Rules](#scoperules---scope-rules)
- [bracketRules - Bracket Pair Rules](#bracketrules---bracket-pair-rules)
- [Inline Style Mode](#inline-style-mode)
- [Complete Example](#complete-example)
- [Best Practices & Performance Checklist](#best-practices--performance-checklist)

---

## Basic Structure

A complete SweetLine syntax rule JSON file has the following structure:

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

## Top-Level Fields

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| `name` | string | Yes | Unique syntax name used for `Engine::findSyntaxByName()` and `importSyntax` |
| `fileName` | string | No | Exact basename match, shorthand for a single `fileNames` entry |
| `fileNames` | string[] | No | Exact basenames used for `Engine::findSyntaxByFileName()` matching |
| `fileSuffix` | string | No | Basename suffix match, shorthand for a single `fileSuffixes` entry |
| `fileSuffixes` | string[] | No | Basename suffix matches such as `.java` or `.gradle.kts` |
| `fileNamePattern` | string | No | Full-basename regex match, shorthand for a single `fileNamePatterns` entry |
| `fileNamePatterns` | string[] | No | Full-basename regex matches used only when exact names and suffixes are not enough |
| `variables` | object | No | Reusable regex pattern variable definitions (`${variableName}`) |
| `keywords` | object | No | Declarative O(1) keyword groups referenced in states via `useKeywords` |
| `delimited` | array | No | Declarative `memchr`-accelerated string/comment rules referenced in states via `useDelimited` and auto-inherited as scope/bracket skips |
| `fragments` | object | No | Reusable rule arrays expanded in-place via `include` / `includes` |
| `styles` | array | No | Inline style definitions (used when compiling with `inline_style = true`) |
| `states` | object | Yes | State machine / PDA definitions containing `"default"` and any additional states |
| `scopeRules` | object | No | Scope analysis rules used for indent guides |
| `bracketRules` | object | No | Bracket pair rules used for rainbow brackets and O(log N) bracket matching |

> At least one of `fileName`, `fileNames`, `fileSuffix`, `fileSuffixes`, `fileNamePattern`, or `fileNamePatterns` is required. File routing is basename-based and case-sensitive. `Engine::findSyntaxByFileName()` resolves exact `fileNames` first, then longest matching `fileSuffixes`, then `fileNamePatterns`.

---

## variables - Variable Definitions

`variables` defines reusable regex fragments that can be referenced in `pattern` strings using `${variableName}`. Variables can reference other variables (nested expansion is supported).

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

**Usage in patterns:**

```json
{
  "pattern": "\\b(${primitiveType})\\b${whiteSpace}+(${identifier})",
  "styles": [1, "keyword", 2, "variable"]
}
```

After expansion, this is equivalent to:

```text
\b(void|boolean|byte|char|short|int|long|float|double)\b[ \t\f]+([a-zA-Z_]\w*)
```

**Notes:**
- Variable names are case-sensitive.
- Variables support nested references (e.g. `"identifier": "${identifierStart}${identifierPart}"`).
- Backslashes must be double-escaped in JSON: regex `\b` is written as `\\b`.
- Variables only expand inside `pattern` fields (not in literal fields such as `keywords`, `delimited`, `scopeRules`, or `bracketRules`).

---

## keywords - Declarative Keyword Tables

SweetLine provides first-class declarative keyword groups that compile into flat, open-addressed **O(1) hash tables** (`KeywordTable`) instead of regex alternations (`\b(if|else|...)\b`).

### Top-Level `keywords` Definitions

Each entry in top-level `"keywords"` has a group name and supports two forms:

1. **Shorthand array form** — the key is both the group name and the style name:

```json
{
  "keywords": {
    "keyword": ["public", "private", "if", "else", "for", "while", "return"],
    "builtin": ["true", "false", "null"]
  }
}
```

2. **Full object form** — specifies an explicit `style`, case sensitivity, and optional extra word characters:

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

| Field | Type | Required | Default | Description |
|-------|------|----------|---------|-------------|
| `style` | string | No | Group key name | Style name applied when a word in this group matches |
| `words` | string[] | Yes | — | Non-empty list of literal keywords (not regexes) |
| `caseInsensitive` | boolean | No | `false` | Match ASCII letters case-insensitively |
| `extraWordChars` | string | No | `""` | Additional characters treated as word characters alongside `[A-Za-z0-9_]` |

### Referencing Groups in States (`useKeywords`)

Inside any state array, reference one group or **merge multiple groups into a single O(1) lookup table**:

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

When `"useKeywords"` receives an array of group names (e.g. `["keyword", "builtin"]`), the compiler merges all words and their respective style IDs into **one shared `KeywordTable`**:
- The lexer scans an identifier once and performs a single O(1) hash probe to resolve the matching style ID.
- If the same word appears in multiple merged groups, the earlier group wins.
- `caseInsensitive` is inherited from the first group in the list; `extraWordChars` is the union of all merged groups.
- Optional `"state"`, `"push"`, and `"pop"` transition fields are also supported on `useKeywords` entries.

### Inline State-Level `keywords`

For a one-off keyword list used only in a single state, you can declare it inline without a top-level entry:

```json
{
  "keywords": ["extends", "implements", "permits"],
  "style": "keyword",
  "caseInsensitive": false,
  "extraWordChars": ""
}
```

Inline `keywords` entries also support optional `"state"`, `"push"`, and `"pop"` fields.

### Word-Boundary Caveat (Avoid Mixing Hyphenated Words)

`KeywordTable` builds its word-continuation character mask from `[A-Za-z0-9_]`, `extraWordChars`, and **every character appearing in any word of that table**. It checks both the preceding byte and the following byte against this mask to enforce word boundaries.

> **Important:** Do **not** mix hyphenated or punctuation-containing words (such as Java's `"non-sealed"`) into the same keyword group as normal ASCII keywords (such as `"return"` or `"if"`), unless you intentionally want `-` treated as a word character for the entire group. Otherwise, `-` becomes a word-continuation character and expressions like `return-1` or `a-if` will fail to match `return` / `if`.

Keep isolated hyphenated keywords as a dedicated regex rule before `useKeywords` (as in `syntaxes/java.json`), or place kebab-case keywords in a separate group where `extraWordChars: "-"` is intended:

```json
[
  { "pattern": "\\bnon-sealed\\b", "style": "keyword" },
  { "useKeywords": ["keyword", "builtin"] }
]
```

---

## delimited - Declarative Strings and Comments

SweetLine provides first-class declarative `delimited` rules for comments and string literals. Instead of regex loops or hand-written single-character fallback states, `delimited` rules execute in a **`memchr`-accelerated native scanner** with automatic multi-line PDA continuation and automatic skip-rule sharing.

### Top-Level `delimited` Definitions

Top-level `"delimited"` is an array of rule objects:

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

| Field | Type | Required | Default | Description |
|-------|------|----------|---------|-------------|
| `name` | string | Yes (top-level) / No (inline) | — | Rule identifier referenced by `useDelimited` |
| `kind` | string | No | Inferred* | `"lineComment"`, `"blockComment"`, or `"string"` |
| `start` | string | Yes | — | Literal opening delimiter (not a regex) |
| `end` | string | Conditional | `start` (for `string`) | Literal closing delimiter; omitted for `lineComment`, required for `blockComment` |
| `escape` | string | No | `""` | Literal escape sequence skipped during end-delimiter scanning (e.g. `"\\"`) |
| `multiLine` | boolean | No | `false` (`true` for `blockComment`) | Whether an unclosed span continues across lines (`blockComment` is always multi-line) |
| `style` | string | Yes | — | Style name for opening/closing delimiters and unmatched body spans |
| `innerState` | string | No | — | Optional state applied to the span body (e.g. `"urlOnly"`, `"stringInner"`, `"doubleStringInner"`) |
| `skipInScope` | boolean | No | `true` | Automatically add this rule to `scopeRules.skips` |
| `skipInBracket` | boolean | No | `true` | Automatically add this rule to `bracketRules.skips` |

> `*` If `kind` is omitted, it is inferred as `"lineComment"` when `end` is empty, `"blockComment"` when `multiLine` is `true`, and `"string"` otherwise.

### Referencing in States (`useDelimited`) & Inline `delimited`

Reference one or more named rules inside any state using `useDelimited`:

```json
{ "useDelimited": ["textBlock", "doubleString", "singleString"] }
```

```json
{ "useDelimited": "lineComment" }
```

Or define an unnamed delimited rule inline inside a state:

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

> **Ordering tip:** Always place longer delimiters sharing a prefix before shorter ones (e.g. `["textBlock", "doubleString"]` so `"""` is tested before `"`). If a language also has a specialized doc-comment state (e.g. Java/Kotlin `/** ... */`), place the `/**` rule before `{ "useDelimited": ["blockComment", "lineComment"] }`.

### `innerState` Body Highlighting

When `innerState` is set (such as `"urlOnly"` for URLs inside comments, or `"stringInner"` for escapes and `${...}` interpolations inside strings), the engine still finds the closing delimiter using the fast `memchr` scanner first. It then checks whether any trigger byte of `innerState` appears in the body slice — if not, it emits a single merged span without running sub-state matching at all. Unmatched gaps inside the body automatically receive the parent `delimited` rule's `style`.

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

### Automatic Multi-Line PDA Continuation

For every `delimited` rule with `multiLine: true` (including all `blockComment` rules), the compiler automatically generates an internal continuation state and transitions via **PDA `push` / `pop`**:
- If the closing delimiter is not found before end-of-line, the engine pushes the continuation state onto the state stack.
- On subsequent lines, the continuation state scans directly for `end` via `memchr` (and runs `innerState` on the body if configured).
- When `end` is found, the engine pops back to **the exact caller state** that opened the comment or string (for example, returning to `classHeader` or an embedded block instead of blindly jumping to `default`).

### Automatic Skip Inheritance into `scopeRules` and `bracketRules`

Every `delimited` rule (top-level or inline) automatically registers an equivalent lexical skip rule in:
- `scopeRules.skips` when `skipInScope` is `true` (default), and
- `bracketRules.skips` when `skipInBracket` is `true` (default).

Duplicates matching explicit `skips` entries are deduplicated automatically. Set `"skipInScope": false` / `"skipInBracket": false` when a delimiter should not be added to structural skip scanning (for example, if a shorter delimiter or custom skip rule already covers it).

---

## fragments - Rule Fragment Reuse

`fragments` defines reusable rule arrays and expands them in-place inside `states` (or other fragments) via `include` / `includes`. Fragments can contain any valid state entry, including `pattern` rules, `useKeywords`, `useDelimited`, and PDA transitions.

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

**Rules:**
- `include` takes one fragment name (`string`).
- `includes` takes multiple fragment names (`string[]`) and expands them in array order.
- Expansion happens in-place, preserving exact rule priority.
- `include` / `includes` entries cannot be combined with any other fields in the same JSON object.
- Circular fragment references are rejected at compile time with `SyntaxCompileError`.

---

## states - State Machine and PDA Definition

`states` is the core of a syntax definition. In SweetLine, `states` defines a **Pushdown Automaton (PDA)** (which degrades to a zero-overhead Finite State Machine when no `push`, `pop`, `onLineEndPop`, or multi-line `delimited` rules are used).

### The `default` State is Required

`default` is the initial state (state ID `0`) where every document starts. Each state is an ordered JSON array `[]` of rule objects. At every position on a line, the engine evaluates applicable rules in **array order** and commits the first match.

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

## Pattern Matching Rules

Every entry inside a state array is either a **regex pattern rule** or one of the **special/declarative rules**:

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| `pattern` | string | Yes* | Oniguruma regex supporting `${variableName}` substitution |
| `style` | string | No | Style name for the entire match (mutually exclusive with `styles`) |
| `styles` | array | No | Capture group style mapping `[group, "style", ...]` (mutually exclusive with `style`) |
| `subState` | string | No | Delegate the entire matched text (group `0`) to another state |
| `subStates` | array | No | Delegate specific capture groups `[group, "state", ...]` to sub-states |
| `state` | string | No | Replace the top state on the stack after a match (mutually exclusive with `push`) |
| `push` | string | No | Push a new state onto the PDA stack after a match (mutually exclusive with `state`) |
| `pop` | boolean \| integer | No | Pop `1` (`true`) or `N` frames off the PDA stack after a match |
| `useKeywords` | string \| string[] | No* | Reference (and merge) one or more top-level `keywords` groups |
| `keywords` | string[] | No* | Inline keyword table entry (paired with `style`, optional `caseInsensitive`/`extraWordChars`/`state`/`push`/`pop`) |
| `useDelimited` | string \| string[] | No* | Reference one or more top-level `delimited` rules |
| `delimited` | object | No* | Inline `delimited` rule object |
| `importSyntax` | string | No* | Import another compiled syntax's `default` rules and dependent states into the current state |
| `#ifdef` | string | No | Used with `importSyntax`; import only when the macro is defined on `Engine` |
| `onLineEndState` | string | No* | Replace top state at end of line (special rule, no `pattern`) |
| `onLineEndPop` | boolean \| integer | No* | Pop `1` (`true`) or `N` frames at end of line (special rule, no `pattern`) |
| `include` | string | No* | Expand one named fragment in-place (special rule, no `pattern`) |
| `includes` | string[] | No* | Expand multiple named fragments in-place (special rule, no `pattern`) |

> `*` Regular pattern rules require `pattern` and at least one of `style`, `styles`, `subState`, `subStates`, `push`, or `pop`. Declarative and special rules (`useKeywords`, `keywords`, `useDelimited`, `delimited`, `importSyntax`, `onLineEndState`, `onLineEndPop`, `include`, `includes`) do not use `pattern`.

### Regex Reference

SweetLine uses [Oniguruma](https://github.com/kkos/oniguruma) regex syntax (UTF-8 encoding), supporting:
- Standard regex constructs: `\b`, `\w`, `\d`, `\s`, `.`, `*`, `+`, `?`, `|`, `()`, `[]`, `(?:...)`
- Unicode properties: `\p{Han}`, `\p{L}`, `\p{N}`, etc.
- Lookaheads and variable-length lookbehinds: `(?=...)`, `(?!...)`, `(?<=...)`, `(?<!...)`
- Non-greedy quantifiers: `*?`, `+?`, `??`

### Tiered Compilation and Priority Semantics

Rule priority is strictly **first-listed rule wins at the current byte position**.

Internally, SweetLine compiles each state into a **256-entry first-byte dispatch table** and automatically selects the fastest exact execution tier for every rule:
1. `DELIMITED` — `memchr`-accelerated native scanner (`useDelimited` / inline `delimited`)
2. `EXACT_LITERAL` — direct byte comparison for fixed literal regexes
3. `KEYWORD_TABLE` — O(1) hash lookup (`useKeywords` / inline `keywords`, plus auto-detected `\b(?:a|b|...)\b` regexes)
4. `TOKEN_DFA` — compile-time pre-determinized, lock-free ASCII byte DFA (up to 256 states) for single-style regexes
5. `ANY_SINGLE_CHAR` — bulk-skip fallback optimization for trailing `.` / `${any}` catch-all rules
6. `ONIG_ANCHORED` — anchored Oniguruma regex evaluation for multi-capture groups, `subStates`, lookarounds, Unicode properties, or non-ASCII bailout (states using `\G` anchors use the merged Oniguruma fallback)

Because priority always follows array order, place more specific rules before more general ones:

```json
[
  { "pattern": "\\b(class)\\b${whiteSpace}+(${identifier})", "styles": [1, "keyword", 2, "class"] },
  { "useKeywords": ["keyword", "builtin"] }
]
```

---

## Style System

### Option 1: `style` - Whole Match Style

Applies a single style to the entire matched text:

```json
{
  "pattern": "@${identifier}",
  "style": "annotation"
}
```

### Option 2: `styles` - Capture Group Style Mapping

Maps specific capture groups to distinct styles using `[groupNumber, "styleName", ...]`:

```json
{
  "pattern": "\\b(class)\\b${whiteSpace}+(${identifier})",
  "styles": [1, "keyword", 2, "class"]
}
```

- Group numbers start at **1** (corresponding to the first `()` capture group).
- Text outside mapped capture groups (including whitespace gaps between groups) remains unstyled (`style_id = 0`).

### Style Names

Style names are user-defined. Common conventions across the bundled syntaxes include:

| Name | Typical Usage | Name | Typical Usage |
|------|---------------|------|---------------|
| `keyword` | Language keywords | `string` | String literals |
| `number` | Numeric literals | `comment` | Comments |
| `class` | Class/type names | `method` | Method/function names |
| `variable` | Variable names | `property` | Property/attribute names |
| `punctuation` | Punctuation/operators | `annotation` | Annotations/decorators/interpolation |
| `builtin` | Built-in constants/functions | `preprocessor` | Preprocessor directives |
| `url` | URLs inside strings/comments | | |

In external style ID mode (the default), bind style names to integer IDs on `Engine`:

```cpp
engine.registerStyle("keyword", 1);
engine.registerStyle("string", 2);
```

---

## State Transitions and Pushdown Automaton (PDA)

SweetLine supports a **Pushdown Automaton (PDA)** backed by an interned `StateStackTable` alongside flat state transitions:
- Each distinct state stack path is interned into a compact 32-bit state ID, preserving SweetLine's 4-byte-per-line `ChunkedStateTable` memory footprint.
- Maximum stack depth is **64** levels. Pushing when already at depth 64 safely replaces the top frame instead of overflowing.
- If a grammar uses only flat `"state"` transitions (no `push`, `pop`, `onLineEndPop`, or multi-line `delimited`), the PDA stack table adds zero runtime overhead.

### Transition Fields

| Field | Semantics |
|-------|-----------|
| `"state": "<target>"` | **Replaces the top frame** of the stack with `<target>`, preserving any caller frames underneath (identical to flat FSM transition at depth 1). Cannot be combined with `"push"` on the same rule. |
| `"push": "<target>"` | **Pushes** `<target>` onto the stack so a later `"pop"` returns to the exact caller state. |
| `"pop": true \| <N>` | **Pops** `1` (`true`) or `N` frames off the stack. Popping on a depth-1 stack safely returns to `"default"`. If combined with `"push"` or `"state"`, `"pop"` executes first. |

### Example 1: Arbitrarily Nested Block Comments (OCaml / Rust / Kotlin)

With `push` and `pop`, nested comments require only a single state instead of manual depth-unrolled states (`blockComment1..4`):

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

### Example 2: Nested JSX/TSX Tags and Embedded `{ ... }` Expressions

In `syntaxes/jsx.json`, entering a tag pushes `jsxTag`, `>` replaces the top frame with `jsxBody` (using `"state"`), nested tags push another `jsxTag`, `{` pushes `embeddedExpr`, and closing tags or `}` pop back to the enclosing level — handling arbitrary nesting up to depth 64 cleanly:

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

### Example 3: Shared Sub-States Entered from Multiple Callers

When a state like `docComment` can be entered from both `default` and `classHeader` (as in `syntaxes/kotlin.json`), use `"push": "docComment"` on entry and `"pop": 1` (or `"pop": true`) on `*/` so closing the doc comment restores whichever caller state was active.

### Zero-Width Matches and State Transitions

SweetLine supports zero-width matches (length `0`) for lookahead-driven transitions without consuming characters:

```json
{
  "pattern": "^(?=[^ \\t])",
  "style": "string",
  "state": "default"
}
```

The engine prevents infinite loops by allowing at most one consecutive zero-width match at the same byte offset.

---

## importSyntax - Syntax Import

`importSyntax` merges another compiled syntax's `default` state rules (including its `useKeywords`, `useDelimited`, and PDA rules) and offsets all of its dependent states into the target syntax. The referenced syntax must already be compiled in `Engine` before compiling the host syntax.

### Basic Syntax

```json
{
  "importSyntax": "python"
}
```

### Conditional Import (`#ifdef`)

```json
{
  "importSyntax": "java",
  "#ifdef": "ANDROID"
}
```

The import is applied only when the macro is defined on `Engine` (via `engine.defineMacro("ANDROID")`); otherwise the rule is skipped.

**Notes:**
- `importSyntax` is a special rule and does not take `pattern` / `style` / `styles`.
- `#ifdef` only takes effect on `importSyntax` rules.
- Within imported states, transitions back to the imported syntax's `default` state are automatically remapped to the host state that issued `importSyntax`.

---

## subState and subStates

`subState` and `subStates` delegate matched text to another state for sub-range highlighting without changing the outer line state.

### `subState` (Whole Match)

Delegates the entire matched text (group `0`) to a sub-state:

```json
{
  "pattern": "\\$\\{[^}]*\\}",
  "subState": "embeddedExpr"
}
```

### `subStates` (Specific Capture Groups)

Delegates individual capture groups using `[groupNumber, "stateName", ...]`:

```json
{
  "pattern": "(${identifier})${whiteSpace}*(<)([^()]*)(>)${whiteSpace}+(${identifier})",
  "styles": [1, "class", 2, "punctuation", 4, "punctuation", 5, "variable"],
  "subStates": [3, "genericType"]
}
```

For `List<String> names`:
- Group 1 (`List`) → `class`
- Group 2 (`<`) → `punctuation`
- Group 3 (`String`) → highlighted recursively in `genericType`
- Group 4 (`>`) → `punctuation`
- Group 5 (`names`) → `variable`

`genericType` can reference itself recursively to highlight nested generics such as `Map<String, List<Integer>>`:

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

> **Note:** Do not map the same capture group in both `styles` and `subStates`, or `styles` will override the sub-state result.

---

## onLineEndState and onLineEndPop

By default, **the current state (or PDA stack) persists unchanged across line boundaries**. Use `onLineEndState` or `onLineEndPop` inside a state array when you want the engine to leave, switch, or pop the state automatically at the end of a line.

### `onLineEndState` - Switch Top State at Line End

Replaces the top frame of the stack with the specified state when the line ends:

```json
"returnType": [
  { "include": "genericTypeRefRule" },
  { "pattern": "[={]", "style": "punctuation", "state": "default" },
  { "pattern": "${identifier}", "style": "class" },
  { "onLineEndState": "default" }
]
```

If `{` or `=` is not seen before the end of the line, the next line automatically resets back to `default`. Conversely, writing `{ "onLineEndState": "classHeader" }` explicitly documents that `classHeader` stays active across lines.

### `onLineEndPop` - Pop Stack Frame(s) at Line End

Pops `1` (`true`) or `N` frames off the PDA stack when the line ends — ideal for single-line sub-contexts that may be entered from multiple caller states:

```json
"singleLineDirective": [
  { "useKeywords": "directiveKeyword" },
  { "onLineEndPop": true }
]
```

You can also specify a non-negative integer count (e.g. `{ "onLineEndPop": 2 }`). If both `onLineEndPop` (`> 0`) and `onLineEndState` are present in a state, `onLineEndPop` takes precedence.

> Place `onLineEndState` or `onLineEndPop` as the **last entry** in the state array for clarity.

---

## scopeRules - Scope Rules

`scopeRules` defines lexical skip regions and scope markers for incremental indent guide analysis. It scans raw text directly (via the Dyck Monoid B-Tree or indentation-checkpoint scanner) and does not require highlight analysis.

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

### Automatic Skip Inheritance from `delimited`

All `delimited` rules whose `skipInScope` is `true` (the default) are **automatically inherited** into `scopeRules.skips` and deduplicated with any explicit entries. When all comments and strings are declared via `delimited`, you can omit `scopeRules.skips` completely (as in `syntaxes/java.json` and `syntaxes/kotlin.json`).

### Explicit Skip Rules (`scopeRules.skips`)

| Field | Type | Description |
|-------|------|-------------|
| `kind` | string | `lineComment`, `blockComment`, or `string` |
| `start` | string | Literal text that starts the skipped region |
| `end` | string | Literal text that ends the skipped region; omitted for `lineComment`, defaults to `start` for `string` |
| `escape` | string | Optional literal escape sequence for string skips |
| `multiLine` | boolean | Whether the skip continues across lines (`blockComment` is always multi-line) |

### Scope Rules (`scopeRules.rules`)

| Field | Type | Description |
|-------|------|-------------|
| `kind` | string | `delimiter`, `word`, or `indentStart` |
| `start` | string | Literal scope start marker |
| `end` | string | Literal scope end marker; required for `delimiter` and `word`, omitted for `indentStart` |
| `branches` | string[] | Optional branch keywords attached to the scope (e.g. `case`, `else`, `elif`) |

- `delimiter`: matches literal markers (e.g. `{` / `}`).
- `word`: matches literal markers requiring word boundaries (e.g. `begin` / `end`, `if` / `fi`).
- `indentStart`: starts a scope at a marker such as `:` (Python) and closes it when indentation decreases.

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

> `start`, `end`, and `branches` are literal strings, not regex patterns.

---

## bracketRules - Bracket Pair Rules

`bracketRules` defines literal bracket pairs for rainbow brackets and O(log N) arbitrary-distance `findMatchingBracket()` queries. It scans raw text directly using the Dyck Monoid B-Tree and does not depend on highlight tokens or style IDs.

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

### Bracket Rule Fields

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| `pairs` | object[] | Yes | Non-empty array of literal bracket pairs (`start` and `end` must be non-empty and distinct) |
| `inheritScopeSkips` | boolean | No | Reuse `scopeRules.skips`; defaults to `true` |
| `skips` | object[] | No | Additional explicit skip rules using the same schema as `scopeRules.skips` |

Just like `scopeRules`, all `delimited` rules with `skipInBracket: true` (default) are **automatically added** to `bracketRules.skips` (deduplicated against inherited scope skips), even if `scopeRules` is omitted or `inheritScopeSkips` is `false`. Longer bracket or skip markers match before shorter ones.

---

## Inline Style Mode

In inline style mode, colors and font flags are embedded directly in the JSON `styles` array instead of registering external style IDs on `Engine`.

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

| Field | Type | Description |
|-------|------|-------------|
| `name` | string | Style name referenced by rules, `keywords`, and `delimited` |
| `foreground` | string | Foreground color in `#AARRGGBB` (or `#RRGGBB`, alpha defaults to `FF`) |
| `background` | string | Optional background color in `#AARRGGBB` (or `#RRGGBB`) |
| `tags` | string[] | Optional font flags: `"bold"`, `"italic"`, `"strikethrough"` |

Enable inline style mode when compiling the syntax via `Engine`:

```cpp
auto syntax = engine.compileFile("my_lang.json", /*inline_style=*/true);
// Or: auto syntax = engine.compileJson(json_text, /*inline_style=*/true);

// Look up inline color/flags for emitted Token::style_id:
Style s = syntax->palette().style(token.style_id);
```

> In inline style mode, every style name referenced by any rule must exist in top-level `styles[]`; otherwise compilation throws `SyntaxCompileError` (`ERR_INLINE_STYLE_REFERENCE_NOT_FOUND`).

---

## Complete Example

Below is an idiomatic SweetLine Java syntax rule demonstrating `keywords` + `useKeywords`, `delimited` + `useDelimited` (with `innerState` and automatic skip inheritance), `fragments`, PDA `push`/`pop` for doc comments, `subStates`, `scopeRules`, and `bracketRules`:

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

## Best Practices & Performance Checklist

### Performance Checklist

- **Prefer `keywords` + merged `useKeywords` over regex alternations:** Merging adjacent keyword/type/builtin lists into `{ "useKeywords": ["keyword", "builtin"] }` gives a single O(1) hash lookup per identifier and tight first-byte dispatch.
- **Prefer `delimited` + `useDelimited` for strings and comments:** Uses `memchr` scanning, skips `innerState` expansion when no trigger bytes exist, auto-generates PDA multi-line continuation states, and shares skips with `scopeRules` and `bracketRules`.
- **Avoid catastrophic greedy `(.*)` / `(.+)` in the middle of patterns:** Unbounded wildcards or nested ambiguous quantifiers cause quadratic backtracking on long lines (and can trip `AnalyzerConfig::regex_retry_limit`). Use negated character classes such as `[^()]*`, `[^<>()]*`, or `[^}]*` instead:
  ```json
  // Recommended (bounded, linear time)
  "(${identifier})${whiteSpace}*(<)([^()]*)(>)"

  // Avoid (greedy wildcard backtracking across the entire line)
  "(${identifier})${whiteSpace}*(<)(.*)(>)"
  ```
- **Use PDA `push` / `pop` / `onLineEndPop` for nested constructs:** Replace depth-unrolled duplicate states (`jsxTag1..4`, `blockComment1..4`) with a single recursive state using `push` and `pop`, and use `push`/`pop` for sub-states reachable from multiple callers.
- **Keep hyphenated words out of standard ASCII keyword tables:** Match isolated hyphenated keywords (like `non-sealed`) with a dedicated rule, or group them separately with explicit `extraWordChars`.
- **Keep single-style regexes simple when possible:** Simple ASCII single-style patterns compile into lock-free `TokenDfa` tables automatically, completely bypassing Oniguruma on ASCII lines.

### Rule Ordering and State Design

1. **Recommended order inside `default`:**
   1. Contextual declarations that transition states or highlight multiple capture groups (`class`, `fun`/`def`, `new`, `import`/`package`)
   2. Isolated special-character keywords (e.g. `non-sealed`) and merged `useKeywords`
   3. Annotations/decorators and typed declarations / method calls
   4. `useDelimited` for strings (longer delimiters such as `"""` before `"`)
   5. Numeric literals
   6. Specialized doc-comment openers (`/**`) followed by `useDelimited` for block and line comments
   7. Multi-character operators and single-character punctuation (fallback)
2. **State lifecycle clarity:**
   - Remember that states persist across lines unless you add `onLineEndState` or `onLineEndPop`.
   - Every custom multi-line regex state (such as `docComment`) should include an explicit exit rule (`pop: true` or `state: "default"`) and a trailing `${any}` catch-all (which SweetLine optimizes into a bulk-skip fast path).
   - Extract repeated regex pieces into `variables` and repeated rule blocks into `fragments`.
