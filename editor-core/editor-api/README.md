# Editor API

This module defines ZeroStudio's editor contracts, including the stable widget configuration consumed by the production Compose host. The Sora-dependent widget implementation remains in `editor-compose` to preserve the dependency direction: `sora-editor` depends on `editor-api`, so `editor-api` must not depend back on `sora-editor`.

## Design rules

- Document/session/language contracts remain implementation-independent. `widget/EditorWidgetConfiguration` is the stable host configuration contract; the concrete `CodeEditor` type is exposed only by the Sora-backed `editor-compose` integration.
- All document offsets use 64-bit global UTF-8 byte offsets, independent of the file's on-disk charset. Line/column coordinates explicitly declare UTF-8 byte, UTF-16 code-unit, or UTF-32 scalar-value columns; conversions are snapshot/version-bound and reject positions inside a Unicode scalar.
- A document is one logical object. Paging is a bounded cache/window implementation behind `EditorDocument`; callers never see pages as separate documents.
- Commands are typed and implementation-independent.
- Language features report capabilities explicitly. An absent provider must degrade cleanly.
- Async language results must be tied to the document version before being applied.
- Compose hosts the existing Sora `CodeEditor` through `AndroidView`; it must not recreate editor rendering, editing, cursor/selection, IME, keyboard, search, completion or undo/redo systems.

## Public contract areas

| API area | Contracts |
| --- | --- |
| model | document identity/version, byte ranges, positions, stable cursor IDs, directional selections, single-/multi-cursor sets, viewport, extensible source/output charset identity and BOM metadata |
| document | immutable snapshots, bounded text reads, transactions, undo/redo history, save results, fragment leases and encoding-change lifecycle |
| command | typed editing/navigation commands and execution results |
| session | editor state, configuration, atomic multi-cursor state, viewport and language attachment |
| language | syntax tokens, completion lists/resolution, hover, signature help, diagnostics, symbols, highlights, selection ranges, folding, formatting/on-type formatting, code actions/resolution, prepare-rename and workspace rename proposals |
| engine | disjoint supported/experimental/unsupported capability declarations, exhaustive capability snapshots with provider identity/reasons, and session creation |
| encoding | runtime charset registry, pluggable codec providers, bounded detection reports, BOM detection, safe conversion preview and source/output encoding control |
| extension | validated extension identity/version metadata, required-capability resolution, deterministic precedence, language-session ownership and session-scoped command-handler contracts |

## Engine capability availability

`EngineCapabilities` remains the compact compatibility declaration used by existing engines.
`EditorEngine.capabilitySnapshot` exposes an exhaustive, immutable view for orchestration and
presentation consumers:

- `SUPPORTED`: the engine declares the feature production-ready.
- `EXPERIMENTAL`: the feature can be used, but must remain visibly non-production/stability-qualified.
- `UNSUPPORTED`: the engine explicitly rejects the feature and must provide a reason.
- `NOT_DECLARED`: the engine has made no availability claim; consumers must not infer support.

Every snapshot contains one entry for every `EngineFeature`. Provider identity and actionable
availability reasons can be supplied without exposing implementation classes. The default snapshot
is derived from the legacy sets, so existing engine implementations remain source-compatible.
Consumers must use `isProductionReady` when deciding whether a feature can be advertised as stable;
`supports` also returns true for experimental features.

The legacy `EngineCapabilities` value also snapshots all three input sets at construction
and exposes unmodifiable sets. Mutating a caller-owned set after construction, or attempting to
mutate a set through a cast, cannot change the engine's published capability declaration.
The compatibility value retains its component functions, `copy`, equality, hash code and string
representation.

## Command execution contract

`command/EditorCommandHandlerChain` is the production ordered-dispatch primitive for an already assembled handler list. It is deliberately not a registry and does not own extension registration, handler identity, duplicate resolution, enable/disable state or disposal.

- The chain snapshots the supplied handler list at construction and invokes handlers sequentially in that exact order.
- `NotHandled` is the only continuation result. `Applied`, `Rejected` and `Failed` are terminal and are returned unchanged.
- An empty chain, or a chain in which every handler declines, returns `NotHandled`; absence of a handler is never reported as success.
- Handler-thrown exceptions propagate unchanged. Coroutine cancellation is never caught, converted to `Failed`, or followed by another handler.
- `Failed` is the explicit result-value path for an ordinary failure when a handler elects not to throw.
- The chain does not close handlers. Handler and extension lifetime remains with the host runtime.

`EditorSession.execute` is the session/document integration boundary. A text-mutating command must plan against a specific document version and commit through `EditorDocument.apply(EditTransaction)`. The document owns atomic mutation and history recording. Undo/redo must delegate to `EditorDocument.undo()` / `redo()` rather than maintaining a parallel command history. A command may report `Applied` only after its transaction or history operation commits. Cancellation remains structured and is propagated to the caller.
## Legacy IEditor contract coverage

The deprecated `:editor:api` `IEditor` contract was compared against the new facade before adding methods. Existing behavior is reused rather than duplicated:

| Legacy API | New editor-core API |
| --- | --- |
| `getFile()` | `EditorFacade.getFile()` |
| `isModified()` | `EditorFacade.isModified()` |
| `getLineCount()` | `EditorFacade.document.lineCount` / `DocumentSnapshot.lineCount` |
| `getColumnCount(line)` | `EditorFacade.getColumnCount(line, encoding)` |
| `setSelection(Position/Range)` | `EditorFacade.setSelection(TextCoordinate/TextRange)` |
| `setSelectionAround(...)` | `EditorFacade.setSelectionAround(TextCoordinate)` |
| `getSelectionRange()` | `EditorFacade.getSelectionRange()` |
| `getCursorPosition()` | `EditorFacade.getCursorPosition(encoding)` |
| `validateRange()` | `EditorFacade.validateRange()` |
| `isValidRange/Position/Line/Column()` | Matching `EditorFacade` validation methods |
| `append()` / `replaceContent()` | Matching version-checked `EditorFacade` mutations |
| `goToEnd()` | `EditorFacade.goToEnd()` |

`getColumnCount` scans a leased immutable snapshot in bounded 16 KiB windows, stops before CR/LF separators, and reports UTF-8 byte, UTF-16 code-unit or UTF-32 scalar counts. It returns -1 for an invalid line. This avoids flattening a long line or the full document into one string.

Position and range validation compare columns against the actual line length in the coordinate's declared encoding, then ask the snapshot to validate the scalar boundary. This is important for UTF-8: a valid column may advance by two to four bytes for one Unicode scalar, so testing `column + 1` is incorrect. UTF-16 positions inside a surrogate pair and UTF-8 offsets inside a multibyte sequence are rejected.

The legacy `KEY_FILE` intent-extra constant and Sora `CharPosition` overloads are intentionally not copied: they are Android/legacy-widget integration details, not engine-independent editor contracts. File identity is represented by document metadata; callers needing an Android intent key should define it at the Android integration boundary.

## Document history

`EditorDocument.history` is the authoritative undo/redo controller. The selected production design is an indexed history sequence plus an integer cursor; the cursor is an implementation detail and is not exposed as a public array index.

- Each committed state receives a never-reused opaque `HistoryPosition`; document versions remain monotonically increasing and are not used as save-point identities.
- Undo applies the inverse entry immediately before the cursor and moves it backward. Redo applies the forward entry at the cursor and moves it forward.
- A new edit after undo truncates the redo suffix, releases its retained storage references, and appends a new state identity.
- `DocumentHistoryState` reports the current and saved state identities, undo/redo availability and retained resource usage. `isDirty` is true exactly when the current identity differs from the reachable save-point identity.
- `DocumentHistory.markSaved(version)` resolves the exact version serialized by an asynchronous save to its history identity. A save completing after newer edits must not mark those edits as saved.
- Pruning invalidates a save point only when its history state is no longer reachable. Undoing back to a retained save point becomes clean; redoing away from it becomes dirty.
- `DocumentEditGroup` groups multi-step operations into one undo step; closing an unfinished group rolls it back.
- Large deleted ranges must be retained as Piece Tree slice references rather than copied into new strings. Storage owns these references and accounts for their retained bytes; the API does not expose Piece Tree internals.

The low-level `PieceTreeDocumentBuffer` uses one indexed history sequence plus a cursor, retains Piece Tree slice edits, exposes opaque state identities and atomically captures a text snapshot with its owner-bound version checkpoint for asynchronous saves. `PieceTreeEditorDocument` now implements the mutable public `EditorDocument` contract over that storage: byte-range transactions are converted and committed under one owner/storage lock, stale versions are rejected, listeners are notified after commit, immutable snapshots outlive the owner, and save callbacks mark the exact captured history state. `PieceTreeDocumentHistory` maps public history identities and policy to the storage history, including bounded step/payload/retained-slice pruning. `DocumentEditGroup.add()` stages same-base-version edits and commits them as one atomic Piece Tree transaction; rollback discards staged edits without mutating text.

## Symbol resolution

`SymbolResolutionRequest` binds a request to one immutable `DocumentSnapshot`, language descriptor, optional range and explicit symbol budget. Providers borrow the snapshot and must not close it or flatten a large document.

- `DocumentSymbolProvider` declares a stable ID, supported languages and priority.
- `DocumentSymbolResolver` selects the highest-priority compatible provider and returns a version-bound `SymbolResolutionResult`.
- Results distinguish `COMPLETE`, `PARTIAL` and `TRUNCATED`; they are deeply immutable and retain the exact document ID/version.
- The `:editor-core:editor-analysis` resolver validates provider identity, document identity/version, symbol ranges and output budgets, and defers provider disposal until in-flight requests finish.
- Tree-sitter/ATS providers are the next integration layer. The legacy resolver is not considered migrated until its parser behavior is reimplemented against these contracts and covered by grammar fixtures.

## Large-document fragment service

`DocumentFragmentServer` is the public boundary for bounded decoded page windows. It operates on one immutable `DocumentSnapshot` and returns version-bound leases.

- Every fragment uses global UTF-8 byte offsets and validates its decoded UTF-8 payload length.
- A fragment boundary is only a cache boundary; it is not a logical line, Unicode scalar, CRLF, token or edit boundary.
- A `DocumentFragmentLease` pins its pages against eviction until closed. Closing the lease does not close the document or snapshot.
- Fragment windows are ordered and contiguous. An incomplete result may be a prefix, but it may not contain gaps or claim complete coverage.
- Cache policy, prefetch concurrency, hit/miss/eviction counters and pinned-page counts are explicit and bounded.
- The authoritative text remains in Piece Tree storage. Page eviction must never discard edits.

## Sora integration boundary

The Sora dependency is developed in `composite-builds/build-deps/editor`. The `:editor-core:sora-editor` module adapts version-bound document windows and selected language primitives. The production widget host is `:editor-core:editor-compose`.

Dependency direction is intentional:

```text
editor-compose ───────► sora-editor ───────► editor-api
      │                                      ▲
      └──────────────────────────────────────┘
```

- `editor-api` owns stable, engine-independent document/session/language contracts and the `EditorWidgetConfiguration` settings contract.
- `sora-editor` depends on `editor-api`; therefore `editor-api` must not depend back on `sora-editor`.
- `editor-compose` hosts the actual `io.github.rosemoe.sora.widget.CodeEditor` using Compose `AndroidView` and exposes the real CodeEditor instance through lifecycle-aware state/callbacks.
- Sora owns text editing, rendering, cursor/selection, IME, keyboard processing, search, completion components and its own local undo/redo behavior. The Compose layer must not rebuild these systems.
- The Sora view is a bounded-window projection only. Piece Tree and the 64-bit ZeroStudio document API remain authoritative for large files.

The wrapper does not make Sora's Content model 64-bit or paged. Features that require whole-document materialization remain unavailable in large-file mode until a safe adapter exists.
 
## Sora feature inventory and widget delegation

| Sora capability family | ZeroStudio API destination | Widget integration direction |
| --- | --- | --- |
| text model, edits, cursor, selection, undo/redo | document + session + commands | delegate bounded-window widget behavior to Sora CodeEditor; Piece Tree remains authoritative for large documents |
| language, analyzer, tokenizer, styles | language session + syntax tokens | attach supported Sora Language providers to CodeEditor; keep ATS/ZeroStudio analysis version-bound |
| completion and symbol completion | language completion | use Sora CodeEditor completion components where supported; do not build a parallel completion widget |
| formatter and smart Enter | language formatting + command handler | use Sora formatter/input hooks only where bounded-window and document-version semantics are preserved |
| bracket/word/line operations | commands + language helpers | delegate built-in widget behavior to CodeEditor; route document-wide commands through EditorSession |
| diagnostics and highlights | diagnostics + decorations | versioned overlay model rendered in Compose |
| folding and minimap | viewport/decorations extensions | expose only capabilities actually supported by the selected Sora widget version; implement remaining overlays as separate extensions |
| theme, typography and editor settings | EditorConfiguration + presentation theme | map supported settings through EditorWidgetConfiguration and the raw CodeEditor callback |
| text action window / magnifier / handles | selection and action contracts | use Sora's existing selection handles, magnifier and action components |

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

## Editor extension contract

`EditorExtensionDescriptor` validates a stable lowercase extension ID, a Semantic Versioning
2.0.0 version, and immutable required-capability identifiers. Capability resolution reports the
complete missing-requirement set; an absent host capability never implies support.

`EditorExtensionRegistration` binds an executable extension to metadata and rejects identity
mismatches. Its ordering contract is priority descending, then stable extension ID ascending.
This value is intentionally not a registry implementation: registration persistence, duplicate
collision policy, enable/disable state, permission enforcement and extension-wide disposal belong
to the host extension runtime, not the stable editor API contract module.

A language session returned by an extension is owned by the caller and must be closed exactly once
when detached or when its editor session closes. A null language session means the extension does
not handle that language; provider failures must be propagated rather than disguised as an empty
session. Command handlers are scoped to the editor session; hosts snapshot the returned list and
discard it when that session closes. Handlers must honor coroutine cancellation and mutate documents
only through the public transaction contract.

## Text encoding architecture

Text encoding is an extensible subsystem, not a closed enum. The legacy `TextEncoding` enum remains as a compatibility projection for existing callers; new code must use `TextEncodingId` and `DocumentEncodingState`.

- `TextEncodingId` stores a canonical charset name. It is not limited to a predefined set.
- `TextEncodingRegistry` exposes canonical names, aliases, codec lookup and ambiguity handling.
- `PlatformCharsetProvider` discovers every `java.nio.charset.Charset` registered by the active Android/JVM runtime.
- `TextEncodingProvider` allows host applications to add ICU, vendor, legacy, stateful and custom codecs. A name without a real codec is not reported as usable.
- `EncodingDetectionInput` owns a defensive copy of a bounded byte sample (maximum 1 MiB); it never requires loading a complete large file for detection.
- `EncodingDetectionProvider` is pluggable. The built-in BOM detector recognizes UTF-8/16/32 BOM signatures, including when a platform codec is unavailable. Statistical and language-aware detectors are separate providers.
- `EncodingDetectionReport` returns ranked candidates, confidence, evidence, BOM, codec availability and whether user confirmation is required.
- `DocumentEncodingState` tracks source decoding charset separately from output serialization charset, including source/output BOM and detection provenance.
- `DocumentEncodingController` provides preview/apply contracts for reinterpreting original bytes or changing output encoding while preserving Unicode text. The default policies reject invalid byte sequences and unmappable characters; replacement requires explicit opt-in.
- Conversion implementations must stream through codecs, preserve document version checks, and report estimated output size and lossy conversion counts. They must not materialize the complete 100 MiB document.

The registry can expose every charset available to the active runtime, but it cannot manufacture codecs that Android does not ship. Full international legacy-encoding coverage therefore requires additional real codec providers in the host/runtime. Detection and decoding are separate: a detector may identify an encoding for which the current device has no decoder, and the API represents that state explicitly.

## Local syntax highlighting contract

The API exposes version-bound, range-bounded syntax highlighting through
`SyntaxHighlightProvider` and `SyntaxHighlightResult`. Results carry document version,
provider identity, grammar/profile/tree revisions, diagnostics and completeness
(`COMPLETE`, `PARTIAL`, or `TRUNCATED`). Token ranges must remain inside the requested
range; overlapping tokens are permitted for nested scopes and embedded languages.

The production local provider is Windbell TSH from
`Android-Windbell-TreeSitter/android-tree-sitter`. Its adapter belongs in
`:editor-core:editor-language-ats` and must use the TSH parser, ATS/Tree-sitter Query,
capture and style APIs. `editor-api` does not embed a tokenizer, parser, JNI binding,
TSH runtime or renderer. Large-document requests must use version-stable bounded snapshots
and preserve global ranges; a truncated result must never be represented as complete.

## Document and snapshot resource lifetime

`EditorDocument` is the mutable resource owner and is closeable. `snapshot()` returns an
immutable, closeable lease bound to one exact document version. Closing a snapshot releases
its retained storage root without closing the document; snapshots acquired before document
closure remain readable until individually closed. Logical `byteLength` is measured in
canonical UTF-8 bytes of decoded document text, not the original file's source encoding.

## Versioned syntax dispatch and coordinate-index integration status

SyntaxHighlightRouter is the publication boundary for local syntax results. It distinguishes an unavailable provider from a successful empty result, verifies that the session capability and provider agree, rejects stale document-version/range results, verifies provider identity, and enforces the request's token-count and estimated-result-byte budgets. SyntaxHighlightResult defensively copies and exposes unmodifiable token and diagnostic collections, validates diagnostic ranges, and reports a deterministic payload-size estimate. The estimate is a protocol payload budget, not a JVM heap measurement.

The storage layer includes PieceTreeUtf8CoordinateIndex, a sparse, immutable index tied to one PieceTreeDocumentBuffer version. It maps zero-based UTF-8/UTF-16/UTF-32 line columns to canonical UTF-8 byte offsets and back, validates Unicode scalar boundaries, rejects offsets inside CRLF, and rejects use after a document edit. It stores one checkpoint per 256 lines rather than a full per-line table. PieceTreeDocumentBuffer now captures an immutable PieceTreeSnapshot and its matching coordinate index under one read lock. The sparse index is rebound to the immutable snapshot root, including UTF-16 line checkpoints, so an acquired API snapshot remains readable and coordinate-stable after subsequent document edits. PieceTreeDocumentSnapshot in `:editor-core:document-storage` implements the public `DocumentSnapshot` contract over that atomic pair, including bounded UTF-8 reads, scalar-safe truncation, coordinate conversion and idempotent close. The live index is cached by Piece Tree version to avoid rescanning unchanged documents on every snapshot. The mutable owner and public history adapter are now implemented in `:editor-core:document-storage`; the fragment-cache service is implemented there as `PieceTreeDocumentFragmentServer`.

### Piece Tree fragment cache implementation

`:editor-core:document-storage` now provides `PieceTreeDocumentFragmentServer`, the production cache adapter for the public `DocumentFragmentServer` contract.

- Cache entries are keyed by document ID, immutable document version, global UTF-8 start offset and requested byte budget. The cache never mixes fragments from different document versions.
- Reads are bounded by both the caller's `maxBytes` and `DocumentFragmentPolicy.maxReadBytes`; each fragment is additionally bounded by `pageSizeBytes`.
- Fragment reads advance only by the actual returned end offset. A short read at a UTF-8 scalar boundary therefore produces a contiguous prefix and cannot introduce a gap or split a scalar.
- The LRU cache accounts decoded UTF-8 payload bytes. Leases pin cache entries; trimming evicts only unpinned entries. Invalidation detaches matching entries from the cache immediately while already-issued leases retain their immutable fragment objects.
- Prefetch uses a bounded coroutine scope and semaphore, is limited by `prefetchPageCount`, and does not retain a lease after the cache fill completes.
- Cache statistics expose hit/miss, resident bytes/pages, pinned pages, active prefetches and evictions. Closing the service cancels prefetch work and releases cache ownership without invalidating fragment values already held by leases.

Integration tests cover contiguous Unicode-safe paging, cache hits, lease pinning, version invalidation, bounded-prefix results and budget trimming. The fragment cache is a disposable decoded-window layer; it never becomes the authoritative text store.

`PieceTreeEditorDocument` also implements the public `LargeDocumentAccess` contract. `readWindow()` returns a bounded contiguous prefix with explicit completeness; `writeTo()` streams an owner-captured immutable Piece Tree snapshot after releasing the document lock; `storageStatistics()` reports logical bytes, resident storage estimate, cache usage and piece count; `compactIfNeeded()` and `discardCachedPages()` expose explicit maintenance. Closing the mutable owner does not invalidate snapshots or an already captured streaming-write root.


The coordinate index currently builds sparse checkpoints by scanning line contents once per Piece Tree version. The version-keyed cache avoids rebuilding for unchanged documents, and snapshot leases bind the index to the immutable root. Incremental checkpoint maintenance around changed line ranges remains a performance optimization for very large documents; it must preserve the same byte/line mapping and snapshot semantics.


## Cursor and multi-cursor model

The production cursor contract lives in `model/EditorCursor.kt` (`EditorCursor`) and `model/EditorCursorSet.kt` (`EditorCursorSet`) and is independent of Sora:
- `EditorCursor` is the single-caret/selection value: its anchor and active endpoints preserve selection direction and its stable ID survives movement.
- `EditorCursorSet` is the session state: it always has one primary cursor, may contain secondary cursors, and provides immutable add/remove/replace/primary/move/select/collapse operations.
- Single-cursor clients use `EditorCursorSet.single()` and `primary`; multi-cursor clients use the same contract without a separate cursor implementation.
- `CursorAffinity` is defined once in the model package. Input contracts reuse it rather than declaring a competing enum.
- Cursor model operations manipulate canonical UTF-8 byte offsets. Document-boundary and Unicode-scalar validation belongs to the snapshot/session boundary before a cursor set is published.

Sora's `io.github.rosemoe.sora.text.Cursor` is a `final` class bound to one Sora `Content` and 32-bit UTF-16 line/column positions. It cannot be subclassed and is not suitable as the authoritative document cursor. `sora-editor` therefore composes it through `SoraCursorAdapter`; only the primary cursor is mirrored into the bounded Sora window. The full ZeroStudio cursor set remains in the engine-independent API.

- `EditorCursor` represents one logical caret/selection using stable `EditorCursorId`, UTF-8 byte-offset anchor/active endpoints, visual affinity, independent before/after-insertion stickiness for each endpoint, and a retained preferred vertical-navigation column.
- Anchor and active endpoints preserve selection direction. The normalized `range` is derived and never replaces the directional endpoints.
- `EditorCursorSet` is immutable, always non-empty, enforces unique cursor IDs and identifies the primary cursor by stable ID rather than list index.
- Cursor add/remove/replace/primary operations preserve the primary-cursor invariant.
- `coalescedForEditing()` deterministically merges duplicate carets and overlapping selections before a simultaneous edit transaction. Adjacent non-empty selections remain separate. If the primary cursor participates in a merge, its ID and selection direction survive.
- `mapOffsets()` carries every cursor through a document edit transform without losing IDs, affinity or selection direction. `transformOffsets()` additionally supplies each endpoint's insertion stickiness so inserts exactly at a caret/selection boundary are deterministic. Transforms must preserve valid UTF-8 scalar boundaries.
- `EditorSession.updateCursors()` publishes the complete cursor set atomically. Typed commands include `SetCursorSet`, `AddCursor`, `RemoveCursor`, `SetPrimaryCursor` and `RemoveSecondaryCursors`. The old `EditorCursorState` / `SetSelections` surface is compatibility-only.

### Sora source reuse boundary

The Sora source `io.github.rosemoe.sora.text.Cursor` was audited as a behavioral reference. It maintains directional left/right selection endpoints, uses an indexer cache, and updates cursor positions around insert/delete callbacks. However, it is bound to Sora `Content`, uses 32-bit character indices and represents one selection. It is not suitable as the public ZeroStudio cursor implementation and does not provide a multi-cursor collection.

ZeroStudio adopts the useful behavioral ideas—directional anchor/active endpoints, affinity, cached/preferred vertical position and edit-transform updates—but keeps stable IDs and 64-bit canonical UTF-8 offsets. The Sora adapter must translate Sora UTF-16 positions through the version-bound coordinate index; it must never cast Sora character indices to `TextOffset`, expose Sora `Cursor` / `CharPosition`, or let Sora `Content` become the authoritative 100 MiB document.

The public API contract is implemented and unit-tested. `:editor-core:sora-editor` now contains a version-bound single-cursor bridge with LTR/RTL and stale-version tests. Runtime cursor transformation against Piece Tree edit deltas, multi-cursor atomic edit execution, IME composing-region behavior and a concrete snapshot/window mapper remain integration work; the API does not claim those runtime paths are complete.


## Multi-cursor transaction planning

`MultiCursorEditPlanner` converts one immutable `EditorCursorSet` into one version-bound `EditTransaction`:

- It calls `coalescedForEditing()` before producing edits, so overlapping selections and duplicate carets are edited once while adjacent non-empty selections remain independent.
- Per-cursor replacement callbacks execute once in deterministic document order and receive the effective cursor identity/direction.
- The plan retains both the original and effective cursor sets. It does not mutate document or session state.
- The transaction carries one expected document version and is submitted once through `EditorDocument.apply`; the authoritative document implementation must commit all edits atomically.
- `EditTransaction.edits` remains sorted in ascending order for stable validation and diagnostics. `editsInApplicationOrder` exposes the reverse order required by offset-mutating storage engines so later edits cannot shift earlier edit coordinates.
- After commit, the caller must transform the effective cursor set through the actual committed edit delta before publishing the next session state. The planner does not guess post-edit offsets.

This is a transaction planner, not a document engine. Version validation, storage mutation, rollback, history recording and cursor rebasing remain responsibilities of the authoritative document/session implementation.


## Editor widget API

`widget/EditorWidgetConfiguration` is the stable configuration contract for the editor control. It contains only settings that the Sora-backed Compose host can map to real `CodeEditor` methods. The concrete wrapper is implemented in `:editor-core:editor-compose`, not in this module, because the `:editor-core:sora-editor` adapter already depends on `:editor-core:editor-api`; reversing that edge would create a Gradle cycle.

The Compose host exposes the actual `io.github.rosemoe.sora.widget.CodeEditor` instance through lifecycle callbacks. Sora remains responsible for the complete editor widget implementation. The wrapper does not implement a second editor.

## Input event and IME contracts

`input/EditorInputContracts` is the engine-independent input boundary. The session publishes an immutable `EditorInputState` whose cursor collection is `EditorCursorSet`; cursor identity is stable across list reorderings and supports multiple carets/selections. The deprecated index-based `EditorCursorState` is not used by the new input contract.

- Hardware key events carry key code, scan code, modifiers, action and a validated non-negative repeat count.
- IME composing text uses UTF-16 indices because Android `InputConnection` indexes `CharSequence` values in UTF-16. Document composing endpoints remain canonical UTF-8 byte offsets.
- A composing range must provide both endpoints, be ordered, and have a corresponding well-formed UTF-16 composing-text snapshot whose UTF-8 byte length matches the global document range. Selection indices must remain inside that snapshot and cannot split a surrogate pair.
- Delete-surrounding-text and IME selection events reject negative lengths/indices at construction.
- Pointer events reject non-finite pixel coordinates before reaching gesture or selection controllers.
- Dispatchers must serialize state-changing input events and preserve composition ordering. Invalid document state must be rejected before partial mutation.

These are API-boundary invariants; they do not claim that a platform InputConnection, gesture recognizer, selection controller or Sora adapter is already wired. Those implementations remain separately testable integration layers.


## Unicode text boundaries and structural text objects

`textboundary/TextBoundaryContracts.kt` defines the engine-independent contract for Unicode and code-aware segmentation:

- Grapheme, word and code-subword segmentation return global UTF-8 byte ranges bound to an exact `DocumentVersion`.
- Segmentation requests carry explicit result and context budgets. Providers borrow immutable `DocumentSnapshot` leases, honor coroutine cancellation, and report `COMPLETE`, `PARTIAL` or `TRUNCATED`; incomplete results must include a forward continuation offset.
- Grapheme/word segmentation is expected to follow Unicode boundary rules. Code-subword segmentation adds deterministic camelCase, PascalCase, snake_case, kebab-case, acronym and digit transitions.
- Delimiter matching is a separate optional provider contract. Callers supply delimiter pairs and a bounded search range; lexical/AST context can be required to avoid treating comparison operators or delimiters inside strings/comments as structural matches.
- Text-object resolution has separate capabilities and versioned results for quote, delimiter, parameter, expression, statement, block, function, comment and line objects. Results distinguish structural, lexical and fallback precision and order nested selections from inner to outer.
- Result and capability collections are defensively copied and exposed as unmodifiable collections. Ranges, continuation positions and nested selections are validated at construction.

These additions establish the public contract only. They do not claim that ICU-backed segmentation, the Tree-sitter/TSH delimiter provider, AST text objects, incremental boundary caching or editor command integration are implemented. Concrete providers belong in the language/analysis integration modules; no Unicode or syntax engine is embedded in `editor-api`.


### Provider result validation

`EditorState` is a versioned publication: `documentVersion` identifies the exact document snapshot against which its cursor UTF-8 byte offsets and viewport visual-line coordinates are interpreted. A session must not publish a new document version with cursor or viewport coordinates still belonging to the previous version. After an edit that changes offsets or line topology, implementations reconcile the affected state and publish the resulting version, cursor set and viewport together.

`updateConfiguration`, `updateCursors` and `updateViewport` each publish a complete state update. Cursor offsets supplied to `updateCursors` are interpreted against the version in the current state and must be validated/reconciled before publication. Viewport visual-line coordinates are interpreted against the same state version.

Configuration validation is part of the public value contract: `tabWidth`, `fontSizeSp`, `lineHeightMultiplier` and `lineSpacingMultiplier` must be finite where applicable and strictly positive. Invalid values fail at construction rather than being silently normalized by a host.

`EditorSession.stateFlow` is the canonical hot, read-only stream of immutable `EditorState` snapshots. It is exported from this module using `kotlinx-coroutines-core`, so Compose hosts and other consumers do not need an Android-specific coroutine dependency merely to observe editor state.




## Public language metadata ownership

`LanguageDescriptor` copies `fileExtensions`, `mimeTypes` and `aliases` at construction and exposes unmodifiable insertion-ordered snapshots. `SyntaxToken.modifiers` and `DocumentSymbol.children` follow the same ownership rule. The three types preserve the value behavior previously supplied by Kotlin data classes (`componentN`, `copy`, structural equality, hash code and readable `toString`). These guarantees also cover `CompletionItem` (additional edits, commit characters and command arguments), `Diagnostic` (tags and related information), `CodeAction` (edits and diagnostics), `HoverInformation.contents`, `SignatureInformation.parameters`, `SignatureHelp.signatures` and `CompletionList.items`. Each collection-bearing value type preserves the data-class component/copy/structural value behavior. Feature/workspace and input DTO collections remain under separate audit and must not be assumed immutable.


## Symbol resolution result validation

`SymbolResolutionRequest` pins analysis to a borrowed `DocumentSnapshot`; providers must not close it. A provider result is not safe to publish merely because it carries a document ID and version. Call `SymbolResolutionResult.validateAgainst(request)` or use `DocumentSymbolResolver.resolveValidated(request)` before publication.

The checked path requires exact document identity and version equality. A mismatch throws `StaleSymbolResolutionException` and must be discarded/recomputed; it is not treated as an empty result. It also validates the total symbol count against `maxSymbols`, every root and descendant range against the snapshot byte length, child-range containment within the parent, and the `includeChildren` request flag. Traversal is iterative to remain safe for deeply nested symbol trees.

`resolveValidated()` preserves `null` for the no-result case. The raw `resolve()` method remains for compatibility and does not itself wrap arbitrary implementations; hosts publishing its result must call `validateAgainst()` or provide equivalent checks. Provider scheduling, priority arbitration, parser cancellation and close races belong to the host/provider runtime, not this API contract.


## Authoritative committed transaction notifications

`EditorDocument.addCommittedTransactionListener` is the lossless semantic boundary for downstream document-change protocols. It publishes an immutable `CommittedDocumentTransaction` only after the document owner commits and exposes the new version. The record preserves:

- transaction identity, origin and optional operation/editor-instance correlation;
- edit ranges in the transaction's base-version UTF-8 byte coordinate space;
- changed ranges in the resulting version's UTF-8 byte coordinate space;
- explicit full-replacement semantics for history navigation when an inverse edit set is not available.

The listener runs outside the storage mutation lock, is ordered by committed document version, and cannot roll back an already committed mutation. The legacy `addChangeListener` remains available for existing consumers; it is a compact compatibility notification, not a substitute for the richer transaction record. Undo/redo notifications are explicit full replacements and must be reconciled from a versioned snapshot rather than interpreted as ordinary inline edits.
