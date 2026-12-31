---
name: sweetline-syntax-profile
description: Use when adding or refining SweetLine syntax rules, routing behavior, example files, style mapping, or syntax-focused tests. Covers repository-specific paths, declarative/PDA grammar primitives, style vocabulary, validation, failure modes, and the SweetLine file-name routing model.
---

# SweetLine Syntax Profile

Use this skill when editing syntax rules in the SweetLine repository.

Read [repo-map.md](references/repo-map.md) before editing files.
Read [scope-decision-guide.md](references/scope-decision-guide.md) before deciding whether the task is a refinement, a new syntax, a dialect split, or a routing problem.
Read [style-vocabulary-policy.md](references/style-vocabulary-policy.md) before assigning style names or proposing a new style name.
Read [validation-checklist.md](references/validation-checklist.md) before closing the task.
Read [common-failures.md](references/common-failures.md) before final review.

## Language Syntax Rules

Before working on a language syntax task, you must understand the target language first:

- read the target language's official documentation first
- then inspect TextMate or other mature grammar-engine rule files for the same language
- use the official documentation as the primary source of truth
- use grammar-engine rule files as secondary references only
- use nearby SweetLine syntaxes as repository references, not as the primary source for language rules

Complete this learning step before following the repository-specific rules in this skill.

## Repository-specific rules

- Syntax files live in `syntaxes/*.json`.
- Example files usually live in `tests/files/example.*`.
- A small number of syntax-specific self-hosting assets such as `syntaxes/json-sweetline.json` also exist outside `tests/files`.
- New examples and modified examples should end within `120` to `250` lines.
- Syntax compilation and routing coverage belongs in `tests/syntax_test.cpp`.
- Focused highlight assertions belong in `tests/highlight_test.cpp` and `tests/languages/*.cpp` (such as `tests/languages/highlight_test.cpp`).
- If the syntax affects indentation/scope or bracket behavior, inspect `tests/indent_test.cpp` and `tests/bracket_pair_test.cpp`.

## Required workflow

1. Inspect at least two nearby syntaxes or the closest existing family before writing new rules.
2. Decide the correct scope first. Use [scope-decision-guide.md](references/scope-decision-guide.md) to determine whether the task is:
   - extend an existing syntax
   - create a new syntax
   - split a dialect or DSL from a base language
   - solve a file-routing problem
3. Decide file-name-based routing before token work. Do not assume suffix-only routing is enough.
4. Prefer SweetLine declarative primitives (`keywords` / `useKeywords`, `delimited` / `useDelimited`) and PDA stack transitions (`push` / `pop` / `onLineEndPop`) over ad-hoc regex alternations and brittle flat state jumps.
5. Reuse existing fragments and states when they already express the needed comment, string, escape, or embedded-token behavior.
6. Keep tokenization fine-grained. Split meaningful token classes instead of relying on one broad fallback pattern.
7. Add or expand a realistic example file when the task introduces a new syntax, a major syntax split, or leaves the current example clearly under-covered. Keep any new or modified example within the SweetLine target range.
8. Add or update syntax compilation coverage, analyzer-selection coverage, and at least one focused highlight assertion when the task changes syntax behavior or analyzer routing.
9. Run validation before finishing.
10. Review the common failure list and confirm that none of the known failure modes are present.

## SweetLine core boundary

For syntax additions and normal syntax refinements, do not modify these areas by default:
- `include/sweetline/`
- `src/`
- public C/C++ APIs
- platform bindings under `platform/`
- demo asset manifests or built-in demo lists (unless demo asset exposure is part of delivery)

Exhaust the existing SweetLine syntax JSON model first:
- `fileName` / `fileNames`
- `fileSuffix` / `fileSuffixes`
- `fileNamePattern` / `fileNamePatterns`
- `variables`
- `keywords` / `useKeywords` (plus inline `keywords` entries)
- `delimited` / `useDelimited` (with `kind`, `start`, `end`, `escape`, `multiLine`, `style`, `innerState`, `skipInScope`, `skipInBracket`)
- `fragments` (`include` / `includes`)
- `states`
- `style` / `styles`
- `state` (FSM transition) and `push` / `pop` (PDA stack transitions)
- `subState` / `subStates`
- `importSyntax` (with optional `#ifdef`)
- `onLineEndState` / `onLineEndPop`
- `scopeRules`
- `bracketRules`

Delivery work may still be required after a syntax-only solution:
- syntax tests
- highlight, indent, and bracket tests
- demo asset exposure

Only consider core or API changes when the requirement cannot be expressed with the current SweetLine syntax model and routing behavior.

If a core or binding change seems necessary, stop and get explicit user confirmation before editing any of those files.

## Declarative & PDA Authoring Preferences

- **Keywords (`keywords` / `useKeywords`)**:
  - Declare plain word-bounded keyword, builtin, and primitive/std type lists in top-level `keywords` and reference them via `{ "useKeywords": "group" }` or `{ "useKeywords": ["keyword", "builtin"] }`.
  - Multiple groups in one `useKeywords` array are merged into a single O(1) `KeywordTable` lookup with zero regex backtracking.
  - Group entries accept either a shorthand array (style defaults to the group key) or an object `{ "style": "...", "caseInsensitive": false, "extraWordChars": "...", "words": [...] }`.
  - Keep regex rules only when keywords need surrounding syntactic context (e.g., `class Foo`, `import pkg.*`, or hyphenated tokens without `extraWordChars`).
- **Delimited spans (`delimited` / `useDelimited`)**:
  - Prefer top-level `delimited` + `{ "useDelimited": [...] }` for line comments, block comments, and plain/escaped/multi-line string literals.
  - `delimited` rules compile to a native scanner (no regex backtracking), automatically synthesize PDA continuation states when `multiLine: true`, and support `innerState` for embedded tokens (e.g., `urlOnly`, escape sequences, format specifiers).
  - Automatic skip inheritance: every `delimited` rule has `skipInScope: true` and `skipInBracket: true` by default, so `scopeRules` and `bracketRules` automatically skip strings and comments without duplicating `skips[]`. Set `skipInScope: false` / `skipInBracket: false` explicitly for specialized or prefix-overlapping rules (such as `///` doc comments when `//` is already skipped, or multi-quote text blocks when scope/bracket skipping should exclude them).
- **PDA stack transitions (`push` / `pop` / `onLineEndPop`)**:
  - Use `push` and `pop` (`true` or positive integer pop count) for genuinely nested constructs such as nested block comments (e.g., OCaml `(* ... *)`), string interpolation (`${...}`), and JSX/TSX nested tags and embedded expressions.
  - Use `{ "onLineEndPop": true }` (or integer count) when a pushed state must unwind automatically at end-of-line.
  - Do not specify both `state` and `push` on the same token rule (rejected at compile time).
- **Regex backtracking safety**:
  - Avoid catastrophic mid-pattern greedy `(.*)` (such as `foo(.*)bar(.*)baz`) and overlapping nested quantifiers that cause quadratic/exponential backtracking or hit `AnalyzerConfig::regex_retry_limit` on long/minified lines.
  - Prefer negated character classes (`[^"\\]*`, `[^<>()]*`), anchored prefixes, `delimited` rules, or dedicated states instead.

## Hard constraints

- Do not add a new syntax before checking whether the request is actually a refinement, a dialect split, a DSL split, or a file-routing problem.
- Do not ship a syntax that only works for one happy-path snippet.
- Do not use a giant catch-all regex when the language has separable tokens such as directives, labels, properties, attributes, tags, or builtins.
- Do not write huge regex alternations like `\b(kw1|kw2|...)\b` when top-level `keywords` / `useKeywords` expresses the exact same word-bounded match faster and more cleanly.
- Do not introduce catastrophic mid-pattern greedy `(.*)` or nested ambiguous quantifiers.
- Prefer non-capturing groups by default, but keep structural capturing groups when they are needed to preserve stable downstream group numbering for `styles` or `subStates`.
- Do not rewrite helper captures to non-capturing groups if that would shift the token-local capture indices consumed by `styles` or `subStates`.
- Do not leave repeated constructs duplicated across states when a fragment, `keywords` group, or `delimited` rule can express them once.
- Do not write filler examples.
- Do not leave new or modified example files outside the SweetLine target range.
- Do not skip routing checks when file names, suffixes, or patterns are ambiguous, overloaded, or multi-part.
- Do not introduce duplicate exact file names or duplicate syntax names; core does not report those as routing ambiguity.
- Do not expand a syntax task into engine, parser, routing-infrastructure, or public-API changes unless the current SweetLine syntax model cannot express the requirement.
- Do not close the task without exact-style assertions for at least one representative language-specific feature.
- Do not treat line-count compliance as sufficient example quality.
- Do not stop after syntax JSON compiles if analyzer routing, examples, or focused assertions are still missing.
- Do not treat style assertions as complete unless representative tokens are mapped to the correct shared style class from [style-vocabulary-policy.md](references/style-vocabulary-policy.md).

## SweetLine style names

Prefer the existing shared style vocabulary:
- `keyword`
- `string`
- `number`
- `comment`
- `class`
- `method`
- `variable`
- `punctuation`
- `annotation`
- `builtin`
- `preprocessor`
- `macro`
- `property`
- `lifetime`
- `selector`
- `url`

## SweetLine-specific routing model

SweetLine routing is basename-based.

Prefer these fields in syntax JSON:
- `fileName` / `fileNames`
- `fileSuffix` / `fileSuffixes`
- `fileNamePattern` / `fileNamePatterns`

Routing only considers the basename from the `Document` URI or file name:
- directory segments do not participate
- mixed or alternate path separators are not normalized for you
- `fileNamePattern` / `fileNamePatterns` are full-string matches, not substring matches

Resolve routes in this order:
- exact file names
- file suffixes
- file name patterns

Ambiguity behavior matters:
- exact-name duplicates are silent one-wins, so avoid them entirely
- equal-length suffix collisions return no analyzer
- overlapping file-name patterns return no analyzer

This matters for syntaxes such as:
- `gradle` and `gradle-kts`
- assembly dialects
- any syntax that depends on multi-part names or conventional file names
- exact-name routes such as `CMakeLists.txt`, `Dockerfile`, `Containerfile`, `Makefile`, `GNUmakefile`, `BSDmakefile`, and `.gitignore`

## Capture groups, fragments, and imports

- `style` applies to group `0`, which is the whole token match.
- `styles` and `subStates` use the token pattern's own capture-group indices, not the merged state regex indices.
- Do not leave unused capturing groups in a token that only uses `style`; those extra groups produce unstyled spans in SweetLine.
- If a group is not explicitly consumed by `styles` or `subStates`, make it non-capturing `(?:...)`.
- Helper captures without a style are valid when they intentionally preserve numbering for later groups.
- Keep capturing groups when they are needed for group-indexed styling, sub-state routing, or stable numbering.
- `include` / `includes` entries must be standalone objects with no sibling fields.
- `includes` preserves declared order.
- Missing fragments and circular fragment includes are compile-time failures.
- `onLineEndState`, `onLineEndPop`, and `importSyntax` entries are standalone directives, not mix-ins for normal token objects.
- `importSyntax` resolves at compile time against syntaxes already compiled into the same `Engine`.
- `#ifdef` on `importSyntax` is macro-gated. Missing macros do not fall back automatically, so verify compile order and macros together.

## Scope rules, bracket rules, and indent behavior

- `scopeRules.rules[].kind` is `"delimiter"`, `"word"`, or `"indentStart"`; `start` is always a non-empty string, `end` is required for `"delimiter"` and `"word"` (and omitted for `"indentStart"`), and `branches` (when present) must be an array of strings.
- `bracketRules.pairs[]` defines `{ "start": "...", "end": "..." }` pairs and inherits `scopeRules` skip rules by default (`inheritScopeSkips: true`).
- Structural analysis (`DyckStructureTree`) runs independently of highlighting and uses `scope_skip_rules` / `bracket_skip_rules` — which are automatically populated from `delimited` rules (`skipInScope` / `skipInBracket`, both defaulting to `true`) plus any explicit `scopeRules.skips` / `bracketRules.skips`.
- If a syntax changes `delimited` rules, block heads, branch markers, or brackets, validate `scopeRules`, `bracketRules`, `tests/indent_test.cpp`, and `tests/bracket_pair_test.cpp`, not just highlight output.

## Inline-style variants

- Inline-style syntaxes require top-level `styles[]`.
- Every inline style name referenced by `style`, `styles`, `keywords`, or `delimited` must exist in `styles[]`.
- `style_id == 0` means `unstyled`, not a renderable inline style.

## SweetLine delivery bar

For every new syntax or major syntax split:
- add the syntax file
- add or expand the example file
- compile the syntax in `tests/syntax_test.cpp`
- cover analyzer selection in `tests/syntax_test.cpp`
- add at least one exact-style highlight test
- update demo asset exposure when the syntax should appear in shipped demos

## Definition of done

The task is not complete until every applicable item below is true:

- The syntax JSON is valid.
- The syntax compiles from file via `Engine::compileFile`.
- Imported syntaxes are available in a valid compile order.
- Analyzer selection works for every intended routing path.
- Plain keywords and comments/strings use `keywords` / `delimited` where appropriate, nested constructs use PDA `push` / `pop` / `onLineEndPop`, and patterns avoid catastrophic mid-pattern `(.*)`.
- New or modified example files are within the SweetLine target range.
- New or modified example files cover hard branches of the grammar instead of only declarations and strings.
- At least one exact-style assertion proves a changed or language-specific token category.
- Representative style assignments follow [style-vocabulary-policy.md](references/style-vocabulary-policy.md).
- Known failure modes from [common-failures.md](references/common-failures.md) have been checked and ruled out.
- Demo asset exposure is updated when the syntax appears in shipped demos.

## Demo note

Most SweetLine demos now precompile common syntaxes and rely on core file-name routing.

Shipped demo asset exposure should stay aligned with the common-syntax set:
- exclude `*-inlineStyle.json` from shipped demo common syntax bundles unless the task explicitly targets inline-style demo work
- do not bundle route-colliding variants together in shipped common syntax sets
- keep branch-specific exclusions such as `yaml(non zero width).json` aligned with the current branch

If a new syntax should be selectable in shipped demos, update only the demo-side asset exposure layer that still enumerates shipped content in the current branch, such as:
- Flutter synced assets and generated manifest
- Emscripten built-in syntax and example lists
