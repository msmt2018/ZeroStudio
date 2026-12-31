# SweetLine Validation Checklist

Do not finish syntax work until you have checked the items that apply.

## Syntax definition checks

- JSON syntax is valid (`jq empty syntaxes/<name>.json`).
- The syntax compiles from file via `Engine::compileFile`.
- Imported syntaxes are available in the same `Engine` before the dependent syntax is compiled.
- Plain word-bounded keyword/builtin/type lists use top-level `keywords` / `useKeywords` where suitable.
- Standard line comments, block comments, and strings prefer top-level `delimited` / `useDelimited` (with `innerState` for embedded tokens like URLs/escapes when needed).
- Nested constructs (nested comments, string interpolation, JSX/TSX) use PDA `push` / `pop` / `onLineEndPop` cleanly with balanced exits, and no token rule specifies both `state` and `push`.
- Regex patterns avoid catastrophic mid-pattern greedy `(.*)` and overlapping nested quantifiers that could hit `AnalyzerConfig::regex_retry_limit` on long lines.
- New fragments and states are actually reachable.
- Group numbering intent is explicit: `styles` and `subStates` use token-local capture indices, helper captures are preserved when needed to stabilize numbering, and non-capturing groups are used everywhere else.
- `include` / `includes`, `importSyntax`, `onLineEndState`, and `onLineEndPop` directive objects are written as standalone objects rather than mixed with token fields.
- For inline-style syntaxes, every referenced inline style name (in `style`, `styles`, `keywords`, or `delimited`) exists in top-level `styles[]`.
- If the syntax uses `scopeRules` or `bracketRules`, `start` / `end` are valid strings, `branches` is a string array when present, and `delimited` skip inheritance (`skipInScope` / `skipInBracket`, both defaulting to `true`) matches the intended structural skipping behavior.

## Routing checks

- Analyzer selection works for every intended exact file name, file suffix, or basename-level file-name pattern.
- Ambiguous file names, suffixes, or patterns do not route to the wrong syntax.
- Exact-name duplicates and duplicate syntax names have not been introduced.
- File-name patterns were validated as full matches rather than substring matches.
- Analyzer-selection tests cover the intended core routing path with the real routed file names, and sample files or demo assets remain aligned with the syntax family they are meant to exercise.

## Example checks

- If an example is added or modified, its final line count is within the SweetLine target range (`120` to `250` lines).
- If an example is added or modified, it covers the hard parts of the grammar (including nested/multiline constructs when applicable).
- If an example is added or modified, representative embedded inline tokens are present when the syntax intentionally highlights them.

## Highlight checks

- At least one focused test asserts exact style IDs for language-specific tokens.
- The assertion covers something more specific than plain keywords or strings.
- Representative tokens map to the correct shared style classes from `style-vocabulary-policy.md`.
- Grouped rules have been checked so `style`, `styles`, and `subStates` align with the intended full-match or subgroup tokenization.
- Tokens that use only `style` do not leave unused capturing groups behind; helper groups are non-capturing unless they are intentionally consumed by `styles` or `subStates`.
- Meaningful tokens do not fall back to default style because of grouping, ordering, or fallback mistakes.

## Regression checks

- Syntax-related tests compile (`cmake --build build --target unit_tests`).
- The relevant test subset passes when the environment permits it (including `tests/indent_test.cpp` and `tests/bracket_pair_test.cpp` whenever delimiters, strings, comments, or block heads change).
- Macro-gated imports are verified with the intended `Engine::defineMacro` definitions when the syntax uses `#ifdef`.
- Demo asset sync, generated manifest, or built-in syntax/example list is updated when the project exposes examples in a demo.
