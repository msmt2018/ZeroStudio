# Grammar-Kit build integration

## Scope

ZeroStudio uses Grammar-Kit as a **build-time source generator**. The convention
plugin does not add IntelliJ Platform runtime artifacts to Android application
or editor modules. Android runtime parsing/highlighting remains owned by the
existing editor language and Tree-sitter/ATS layers.

## Module convention

Place grammar sources in:

```text
<android-library-module>/
└── src/main/grammarkit/
    ├── LanguageLexer.flex
    └── LanguageParser.bnf
```

The convention currently supports at most one `.flex` and one `.bnf` file per
Android library module because the upstream Grammar-Kit plugin registers one
`generateLexer` and one `generateParser` task per project. Put independent
grammars in separate modules, or register additional task instances explicitly.

## Generated source locations

Generated files stay in the module build directory:

- Lexer: `build/generated/sources/grammarkit/lexer/java/main`
- Parser and PSI: `build/generated/sources/grammarkit/parser/java/main`

The generated task providers are attached to the Android main Java source set.
Gradle can therefore infer generation-before-compilation dependencies from
the task outputs; the convention does not guess compile task names.

## BNF requirements

A parser grammar must declare `parserClass`.

When Grammar-Kit generates PSI, declare `psiPackage` as well. If PSI is
implemented manually, set `generatePsi=false`; in that mode the convention
does not configure the parser/PSI split paths, which must be supplied together
by Grammar-Kit's task API when explicitly customized.

The convention also configures the parser output root and enables stale-output
purging for the generated output owned by the task.

## Lexer requirements

The lexer task receives the discovered `.flex` file and the dedicated lexer
output directory. Generated Java must compile against dependencies intentionally
provided by that module. This convention does not silently add IntelliJ lexer,
PSI, or platform runtime dependencies.

## Android runtime boundary

Grammar-Kit-generated IntelliJ PSI is not an Android editor runtime API.
Before connecting any generated parser to an Android module, verify that its
runtime dependencies are Android-compatible and intentionally included. Do not
copy IntelliJ Platform runtime classes into the app merely to make generated
sources compile. For the Android editor's production parser/highlighter path,
continue using the repository's Tree-sitter/TSH/ATS architecture.

## Validation checklist

1. Confirm the module applies `com.zerostudio.idea.build.grammarkit` and
   `com.android.library`.
2. Run `generateLexer` and/or `generateParser` for modules containing grammar
   sources.
3. Inspect generated package declarations and output paths.
4. Run the module's Java/Kotlin compilation to verify generated source
   compatibility with its declared dependencies.
5. Inspect the runtime dependency graph separately; successful code generation
   does not establish Android runtime compatibility.
