# ZeroStudio Capability Gap Map — Editor Core

> Baseline: `feat/compose-editor-api`, 2026-12-11.
> This is an evidence-based implementation map, not a feature-completion claim. A capability is
> considered implemented only after its production path is wired and its required tests/builds
> pass. API declarations alone are marked as contracts, not runtime implementations.

## Status vocabulary

- **CONTRACT** — public types and invariants exist; no complete runtime implementation is implied.
- **PARTIAL** — a real implementation exists, but important integration or correctness work remains.
- **IMPLEMENTED-UNVERIFIED** — implementation and tests exist in source, but current branch CI/device
  verification has not established the acceptance criteria.
- **MISSING** — no production implementation is present in the inspected branch.
- **BLOCKED** — implementation depends on an upstream module/provider or architectural decision.

## 1. Document API and state

| Capability | Current evidence | Status | Required next work |
|---|---|---|---|
| Stable editor API independent of Compose/View/Sora | `editor-core/editor-api` model, document, session, command, feature, language and extension contracts | CONTRACT | API compatibility review; verify no platform/UI implementation leaks |
| 64-bit canonical UTF-8 byte offsets | `TextOffset`, `TextRange`, coordinate encoding contracts | CONTRACT | Wire all document operations through version-bound storage coordinate indexes |
| UTF-8/UTF-16/UTF-32 coordinate conversion | API coordinate contracts and LSP position mapper; sparse storage coordinate index exists | PARTIAL | Incremental checkpoint maintenance and document snapshot integration |
| Immutable versioned snapshots | `DocumentSnapshot` contract | CONTRACT | Implement retained Piece Tree roots, close semantics and concurrent-read tests |
| Edit transactions and version conflicts | `EditTransaction` validation and `EditApplyResult` | CONTRACT | Implement atomic transaction coordinator over document storage |
| Dirty state and save point | `EditorDocument.isDirty` derives from history state; `HistoryPosition` is separate from document version | CONTRACT | Implement cursor-backed history and exact-version save completion |
| Undo/redo | Public history contract; `PieceTreeDocumentBuffer` now uses one indexed history sequence plus an integer cursor, opaque state IDs, retained `SliceEdit` payloads and atomic snapshot/checkpoint capture; undo/redo and redo-branch truncation tests added | PARTIAL | Wire the storage cursor into `EditorDocument.history`; add grouping/coalescing, policy budgets and pruning |
| Edit grouping/coalescing | `DocumentEditGroup` and policy contract | CONTRACT | Runtime group rollback/commit and safe coalescing implementation |
| Document lifecycle and external changes | Lifecycle contracts exist | CONTRACT | File watcher/provider integration, conflict handling and reload/merge path |

## 2. Text storage, large documents and paging

| Capability | Current evidence | Status | Required next work |
|---|---|---|---|
| Piece Tree authoritative text storage | `document-storage/PieceTreeDocumentBuffer` wraps `:editor-core:piecetable` | PARTIAL | Integrate with a concrete `EditorDocument` implementation |
| 64 KiB streaming decode | Piece Tree buffer reads through `InputStreamReader` chunks | PARTIAL | Preserve source bytes/invalid sequences and test cancellation/failure paths |
| Piece Tree immutable snapshots and bounded windows | Snapshot/window methods exist | PARTIAL | Connect to public `DocumentSnapshot` and retained-root lifetime |
| Large deletion undo without String copy | Piece Tree slice undo API is used by storage adapter | PARTIAL | Integrate with unified cursor history and storage reference accounting |
| Sparse UTF-8 coordinate index | `PieceTreeUtf8CoordinateIndex` has 256-line checkpoints and Unicode boundary checks | IMPLEMENTED-UNVERIFIED | Incremental index updates and 100 MiB benchmarks |
| Bounded LRU page cache | `PieceTreePageCache` and unit tests exist | IMPLEMENTED-UNVERIFIED | Integrate with fragment leases, document version invalidation and real viewport demand |
| Public fragment/window leases | `DocumentFragmentServer` contract exists | CONTRACT | Implement server, pin accounting, prefetch cancellation and eviction |
| Streaming save | Piece-wise writer exists in storage adapter | PARTIAL | Implement public save pipeline, encoding/BOM/EOL/final-newline fidelity and SAF destination semantics |
| 100 MiB production acceptance | No complete end-to-end acceptance evidence | MISSING | Byte-exact round trip, mixed EOL, huge lines, search/edit/undo/save, heap/PSS and device tests |

**Non-negotiable storage rule:** the logical document remains one document. Page windows are caches only;
they must never become independently editable documents or discard dirty text on eviction.

## 3. Undo/redo and dirty-state architecture

The production target is an indexed history stack with a cursor, not two independent stacks:

1. Keep retained history entries in an indexed sequence and maintain an integer cursor.
2. Each committed state receives a never-reused opaque `HistoryPosition`.
3. Undo applies the inverse entry immediately before the cursor and moves the cursor backward.
4. Redo applies the forward entry at the cursor and moves the cursor forward.
5. A new edit after undo truncates the redo suffix, releases its retained slices, and appends a new state identity.
6. A successful save records the history identity corresponding to the exact version serialized.
7. Dirty state is `currentPosition != savePointPosition`; it is not derived from version equality or a cursor integer.
8. History pruning releases retained Piece Tree slices and invalidates a save point only when its state is no longer reachable.

The public contract and low-level Piece Tree storage now use one indexed history sequence plus an integer cursor. `PieceTreeDocumentBuffer` exposes owner-bound atomic snapshot/save checkpoints. The remaining work is the public `DocumentHistory` controller, edit groups/coalescing, policy budgets/pruning and `EditorDocument` wiring.

## 4. Encoding and lossless file I/O

| Capability | Current evidence | Status | Required next work |
|---|---|---|---|
| Extensible charset identity and platform registry | `TextEncodingId`, registry and provider contracts/implementation | PARTIAL | Add real ICU/vendor legacy codec providers where required |
| BOM recognition | UTF-8/16/32 BOM provider and tests | IMPLEMENTED-UNVERIFIED | Verify end-to-end source byte preservation |
| Strict UTF-8 candidate detection | Bounded strict UTF-8 detector | IMPLEMENTED-UNVERIFIED | Add statistical detectors as optional evidence providers |
| Ambiguous encoding confirmation | Detection report and confidence/evidence contracts | CONTRACT | Connect to user-facing encoding decision flow |
| Source vs output encoding | Separate fields in `DocumentEncodingState` | CONTRACT | Implement streaming conversion executor and preview |
| Invalid/unmappable byte policy | Explicit reject/replace policies | CONTRACT | Verify no silent lossy conversion |
| Mixed LF/CRLF/CR preservation | Architecture requirement; current Piece Tree builder normalizes EOL | BLOCKED | Store per-line EOL metadata or another lossless representation before claiming fidelity |
| Final newline fidelity | Metadata contract | CONTRACT | Preserve and test through edit/save |
| SAF streaming save | Not verified as complete | MISSING | Implement content resolver/provider streaming and failure recovery |

## 5. Language intelligence and symbol resolution

| Capability | Current evidence | Status | Required next work |
|---|---|---|---|
| Language identity and capability model | `LanguageDescriptor`, `LanguageCapabilities` | CONTRACT | Provider registration and real capability discovery |
| Document symbols API | `DocumentSymbol`, versioned `DocumentSymbolProvider` contracts and deeply immutable result model | CONTRACT | Implement concrete Tree-sitter/ATS providers and grammar fixtures |
| New symbol resolver routing | `editor-core/editor-analysis/DocumentSymbolResolverImpl.kt` selects providers by language/priority, validates document/version/ranges/budget, defers close during active requests; unit tests added | PARTIAL | Add real Tree-sitter/ATS providers and run analysis module CI |
| Legacy `TreeSitterSymbolResolver` | Still located at `editor/impl/src/main/java/com/zerostudio/idea/actions/code/jumpsymbol/TreeSitterSymbolResolver.kt`; coupled to Android Context, legacy ANTLR Java/Kotlin parsers and old Tree-sitter provider | BLOCKED | Replace old call sites with snapshot-based provider pipeline in `editor-core/editor-analysis`; do not copy old implementation or expose legacy SymbolInfo |
| Tree-sitter runtime adapter | `editor-treesitter` module is registered, but no complete provider implementation was verified | MISSING | Parser/grammar lifecycle, bounded snapshot input and versioned tree management |
| ATS/TSH symbol extraction | `editor-language-ats` module is registered; no complete symbol provider verified | MISSING | Implement query/capture-to-symbol mapping with provenance and range validation |
| Outline hierarchy and incremental refresh | API models exist | CONTRACT | Incremental affected-range recomputation and stale-result rejection |
| Cross-file symbol identity/type resolution | No complete implementation verified | MISSING | Build/import model, symbol index and compiler/LSP-backed semantic layer |
| LSP4J protocol/session foundation | LSP4J-based model, client and session sources exist | PARTIAL | End-to-end server process, URI/workspace synchronization and feature facade tests |
| Full LSP feature facade | API surface is broad; not all features are wired | CONTRACT | Implement capability-gated routing, cancellation and result validation |

## 6. Editor interaction and Compose surface

| Capability | Current evidence | Status | Required next work |
|---|---|---|---|
| Editor session/configuration contracts | `EditorState` and `EditorSession` now publish `EditorCursorSet`; `updateCursors()` atomically replaces cursor state | PARTIAL | Implement concrete session state owner and persistence |
| Cursor and multi-cursor public API | `EditorCursor`, `EditorCursorSet`, stable IDs, primary identity, visual affinity, endpoint insertion stickiness, directional endpoints, overlap coalescing and offset mapping; unit tests added. `sora-editor/SoraCursorAdapter` maps bounded Sora UTF-16 positions to versioned UTF-8 offsets and preserves selection direction; `SoraContentCursorCoordinateMapper` now maps actual bounded Sora `Content` lines using host-supplied absolute UTF-8 line starts, Unicode-boundary validation and stale-content detection. `MultiCursorEditPlanner` now produces one version-bound transaction after overlap coalescing and exposes descending application order; unit tests added | PARTIAL | Add concrete Piece Tree snapshot/window mapper, edit-delta rebasing, atomic multi-cursor transactions, undo/redo and IME |
| Input/IME pipeline | Contract/module boundaries exist | MISSING | Compose-native IME, composing region, hardware keyboard and selection pipeline |
| Viewport and layout engine | Module boundaries exist | MISSING | Incremental visual-line mapping, wrapping and long-line segmentation |
| Rendering and decorations | Contract/module boundaries exist | MISSING | Compose-native text renderer, token/decor layers and invalidation |
| Folding model and user state | `editor-api` now defines source-classified, version-bound `FoldingSnapshot`, nested/disjoint range validation, stable region IDs and separate immutable `FoldingState`; contract regression tests added | PARTIAL | Implement LSP4J FoldingRange and local AST/indentation/region-marker providers, stale-result rejection, edit rebasing, viewport/gutter rendering, commands and persistence |
| Compose editor surface | No production surface verified | MISSING | Implement Material 3 Compose editor; no AndroidView/Sora CodeEditor wrapper |
| Adaptive/responsive layout | Required by architecture baseline | MISSING | Window-size classes, panes, responsive toolbars and foldable support |
| Accessibility and keyboard navigation | Required by architecture baseline | MISSING | Semantics, focus order, magnifier/selection handles and automated UI tests |

## 7. Build, test and delivery gates

| Gate | Current evidence | Status | Required next work |
|---|---|---|---|
| Editor API unit tests | Coordinate, language, history, encoding and symbol API tests exist | IMPLEMENTED-UNVERIFIED | Run current-head workflow and fix failures |
| Storage/paging unit tests | Piece Tree coordinate and page cache tests exist | IMPLEMENTED-UNVERIFIED | Add randomized edits, cursor history and cache concurrency tests |
| LSP integration tests | Transport and mapping tests exist | PARTIAL | Real LSP4J loopback and child-process fixtures |
| 100 MiB benchmark suite | No accepted device benchmark report verified | MISSING | Add repeatable benchmark dataset and heap/PSS/latency thresholds |
| Android instrumentation | No current-head device evidence verified | MISSING | IME, touch, lifecycle and storage-provider tests |
| Editor API CI workflow | `.github/workflows/editor-core-validation.yml` now includes editor-analysis unit tests and Kotlin compilation | PARTIAL | Verify latest PR head run; add runtime history and concrete Tree-sitter provider tests |

## 8. Ordered implementation priorities

### P0 — Make the document engine real
- Implement `EditorDocument` over Piece Tree with retained immutable snapshots.
- Wire the existing indexed Piece Tree history cursor and version-pinned checkpoints into public `DocumentHistory`.
- Implement exact-version save-point tracking, edit groups/coalescing and asynchronous save race tests.
- Implement cursor edit-delta rebasing and atomic multi-cursor transaction execution.
- Integrate sparse coordinate index into snapshot reads and incremental edits.
- Preserve source EOL distribution and final newline without normalization loss.

### P1 — Complete public symbol and analysis pipeline
- Implemented the initial `DocumentSymbolResolverImpl` registry and stale-result validation in `editor-analysis`.
- Rewrite/migrate the legacy symbol resolver to new snapshot-based provider contracts.
- Add Tree-sitter parser lifecycle and ATS/TSH symbol extraction adapters.
- Publish versioned symbols and reject stale/partial results accurately.

### P2 — Complete large-document path
- Implement fragment server with pinning, prefetch and bounded LRU.
- Implement streaming open/save and SAF adapters with encoding/BOM fidelity.
- Validate 1/10/100 MiB, millions of lines and extremely long lines.

### P3 — Connect language services
- Complete LSP4J session lifecycle, workspace URI mapping and all supported feature facades.
- Implement local/LSP capability arbitration and cancellation.

### P4 — Build the Compose editor
- Implement input/IME, viewport, layout, rendering and Material 3 Compose surface.
- Complete adaptive/responsive layouts and accessibility.
- Integrate app workspace, search, diff, Git and IDE workflows.

## 9. Acceptance rule

Never mark a row complete because a type, interface, README or empty Gradle module exists. Production status
requires a real implementation, tests, CI on the current head, and device/performance evidence where the
capability touches Android runtime or the 100 MiB requirement.
