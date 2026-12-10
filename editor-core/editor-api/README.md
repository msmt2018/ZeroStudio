# Editor API

This module defines ZeroStudio's new editor contracts from scratch. It is intentionally independent of Compose UI, Android View widgets, Activity, and Sora implementation classes.

## Design rules

- The public API must not expose `CodeEditor`, `EditorView`, `View`, `Content`, or any Sora-specific class.
- All document offsets use 64-bit global UTF-8 byte offsets, independent of the file's on-disk charset. Line/column coordinates explicitly declare UTF-8 byte, UTF-16 code-unit, or UTF-32 scalar-value columns; conversions are snapshot/version-bound and reject positions inside a Unicode scalar.
- A document is one logical object. Paging is a bounded cache/window implementation behind `EditorDocument`; callers never see pages as separate documents.
- Commands are typed and implementation-independent.
- Language features report capabilities explicitly. An absent provider must degrade cleanly.
- Async language results must be tied to the document version before being applied.
- Compose controls consume `EditorSession` and state snapshots; they do not own document storage or parsing.

## Public contract areas

| API area | Contracts |
| --- | --- |
| model | document identity/version, byte ranges, positions, selections, viewport and encoding metadata |
| document | immutable snapshots, bounded text reads, transactions, undo/redo and save results |
| command | typed editing/navigation commands and execution results |
| session | editor state, configuration, cursor, viewport and language attachment |
| language | syntax tokens, completion lists/resolution, hover, signature help, diagnostics, symbols, highlights, selection ranges, folding, formatting/on-type formatting, code actions/resolution, prepare-rename and workspace rename proposals |
| engine | disjoint supported/experimental/unsupported capability declarations and session creation |
| extension | language and command extension points |

## Sora integration boundary

The Sora dependency is developed in `composite-builds/build-deps/editor`. The new `:editor-core:sora-editor` module is an adapter boundary, not a Sora View wrapper.

The Xed-Editor reference `Editor.kt` subclasses Sora's `CodeEditor` and customizes settings, theme, language, completion, text actions and selection. That is a useful inventory of behavior, but the inheritance mechanism is deliberately not reused. ZeroStudio's public API must remain independent of Sora and its View hierarchy.

The adapter may reuse Sora language/parser/completion/formatting contracts where they can operate without a `CodeEditor` View. It must not embed or subclass `CodeEditor`, use `AndroidView` as the editor surface, or make Sora's View renderer the Compose implementation.

Sora's current document and coordinate model must be audited before being used as the authoritative document engine. The 100 MiB target remains owned by ZeroStudio's 64-bit document model, Piece Tree storage, bounded paging and streaming I/O. Any Sora feature that requires a full in-memory `Content` or 32-bit offsets must be adapted through bounded snapshots/windows or marked unsupported for large-file mode.

## Sora feature inventory to map

| Sora capability family | ZeroStudio API destination | Compose implementation direction |
| --- | --- | --- |
| text model, edits, cursor, selection, undo/redo | document + session + commands | authoritative document engine; Compose input state |
| language, analyzer, tokenizer, styles | language session + syntax tokens | background parser adapter; versioned token ranges |
| completion and symbol completion | language completion | Compose popup/list, keyboard and IME aware |
| formatter and smart Enter | language formatting + command handler | transactional edits against document version |
| bracket/word/line operations | commands + language helpers | native Compose gestures and command routing |
| diagnostics and highlights | diagnostics + decorations | versioned overlay model rendered in Compose |
| folding and minimap | viewport/decorations extensions | native Compose layout/rendering, not Sora View components |
| theme, typography and editor settings | EditorConfiguration + presentation theme | Material 3 color roles and Compose typography |
| text action window / magnifier / handles | selection and action contracts | native Compose selection handles and contextual toolbar |

This table is an audit checklist, not a claim that every row has already been implemented.

## Capability coverage planned by contract

The API is intended to cover the capability domains in `docs/Development-Plan/editor/EDITOR_FEATURES_AND_ATS_ROADMAP.md`:

| Domain | Contract surface |
| --- | --- |
| Text input and editing | document transactions, typed commands, multiple selections/cursors, IME state, hardware-keyboard commands, indentation, pair insertion and clipboard operations |
| Cursor and selection | byte-offset selections, UTF-16 position conversion, rectangular selection, selection expansion and navigation commands |
| Viewport and presentation | viewport state, visual-line coordinates, line-number/wrap/folding configuration, decorations and minimap capability |
| Document reliability | 64-bit offsets, versioned snapshots, undo/redo, streaming save result, encoding/EOL metadata, external-change and recovery extension points |
| Search and replace | literal/regex/case/whole-word query options, next/all matches and versioned result ranges |
| Diff and merge foundation | versioned diff hunks and coordinate ranges; three-way merge remains a follow-up contract |
| Language intelligence | syntax tokens, completion, signature help, hover, diagnostics, symbols, folding, formatting, code actions and semantic token extension points |
| Navigation | definition, declaration, references, implementations and workspace symbol search |
| Refactoring | preview-first rename/extract/organize-imports, multi-document version checks and atomic workspace edit proposals |
| Editor extensions | language providers, command handlers, snippets, keymaps, inlay hints, code lens and custom decorations |
| IDE integration | LSP, project index, build/test/debug, Git, terminal and workspace services remain separate providers; the editor API only defines the editor-facing boundary |

Not every item above has a concrete implementation in this first API slice. A feature must not be advertised as available until its provider is wired and its behavior is tested.

## Initial implementation status

This first API slice establishes stable primitives and extension contracts only. It does not claim that the document engine, Sora adapter, Compose renderer, IME pipeline, language services, or large-file behavior are complete. Each feature must pass source audit, wiring, unit tests, Android instrumentation, and performance validation. Language feature calls carry a document version; consumers must discard results when the active document version no longer matches. The language contract includes completion resolve, hover, signature help, document highlights, selection ranges, format-on-type, code-action resolve, prepare-rename and workspace rename proposals.
