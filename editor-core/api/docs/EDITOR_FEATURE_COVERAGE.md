# ZeroEditor Feature Coverage and Non-Duplication Matrix

This matrix is the implementation baseline for the ZeroEditor feature work. Before adding a feature, inspect the listed implementation and extend it in place. Do not create a second controller or move the capability into an unrelated package merely because a requirement uses a different name.

Status meanings:

- **Implemented**: a usable implementation exists in this branch.
- **Sora-native**: the checked-in Sora engine provides the behavior; ZeroEditor exposes/configures it rather than reimplementing it.
- **Partial**: only the stated subset is implemented.
- **Pending**: no complete implementation exists yet.

## Settings application

| Requirement | Status | Existing implementation / boundary |
|---|---|---|
| Validate and apply immutable editor settings | Implemented | `ZeroEditor.applySettings()` validates first and skips Sora setters/layout invalidation for an identical snapshot |
| Reconcile `.editorconfig` overrides | Implemented | `applyEditorConfig()` invalidates the settings snapshot when non-empty configuration directly overrides editor state |
| Generic language indentation | Implemented | `ZeroEditorLanguageAdapter` delegates the complete Sora `Language` contract and applies EditorConfig tab-versus-space behavior through `useTab()`; optional `ZeroEditorConfigurableLanguage` receives the resolved size |

## Smart editing engine

| Requirement | Status | Existing implementation / boundary |
|---|---|---|
| HTML/XML opening-tag auto-close | Implemented | `ZeroEditorHtmlTagAutoCloser.kt`; bounded parser, void/self-closing/declaration exclusions, lifecycle-managed subscription |
| Markdown list continuation | Partial | `ZeroEditorMarkdownEditing.kt`; ordered/unordered lists, task markers and blockquotes; does not yet cover every Markdown list dialect or editor-specific indentation policy |
| Bracket pairing | Sora-native | Sora `SymbolPairMatch` and `symbolPairAutoCompletion` setting; do not add a competing bracket engine |
| Quote handling | Sora-native | Sora symbol-pair auto-completion; language-specific quote rules should be supplied through the generic Sora `Language` contract |
| Automatic indentation | Sora-native | Sora `autoIndent`, `indentLines` and `unindentSelection`; ZeroEditor settings configure the behavior |

## P0 editing operations

| Requirement | Status | Existing implementation / extension point |
|---|---|---|
| Copy current/selected lines | Implemented | `ZeroEditorEditingActions.copyCurrentOrSelectedLines()`; Android clipboard |
| Delete current/selected lines | Implemented | `deleteCurrentOrSelectedLines()`; line-range transaction over Sora `Content` |
| Duplicate current/selected lines | Implemented | `duplicateCurrentOrSelectedLines()`; line-range transaction over Sora `Content` |
| Move current line up/down | Implemented | `ZeroEditorLineActions.moveCurrentLineUp/Down()`; multi-line selection is intentionally rejected |
| Move selected line ranges | Implemented | `ZeroEditorLineActions` moves contiguous selected line blocks in one `Content` batch and restores the selection range |
| Upper/lower/toggle case and reverse selected text | Implemented | `ZeroEditorTextTransforms` and `transformSelectedText()` |
| Sort current/selected lines | Implemented | `ZeroEditorLineSorting` and `sortCurrentOrSelectedLines()` |
| Go to line/column | Implemented | `goToLine()`; line is one-based and column zero-based |

## Search and replace

| Requirement | Status | Existing implementation / boundary |
|---|---|---|
| Current-document search | Implemented | `ZeroEditorSearchController` over Sora `EditorSearcher` |
| Next/previous match | Implemented | Sora asynchronous search navigation |
| Case-insensitive search | Implemented | `SearchOptions` |
| Whole-word search | Implemented | Sora whole-word mode |
| Regular-expression search | Implemented | Sora regular-expression mode |
| Replace current match | Implemented | Sora `replaceCurrentMatch` |
| Replace all | Implemented | Sora asynchronous `replaceAll`; custom UI/progress remains a host responsibility |

## Commands, shortcuts and snippets

| Requirement | Status | Existing implementation / boundary |
|---|---|---|
| Editor-local command registration | Implemented | `ZeroEditorCommandRegistry` |
| Availability/visibility checks | Implemented | `ZeroEditorCommandAvailability` |
| Shortcut conflict detection | Implemented | Delegated to `:core:shortcuts`; no second keymap implementation |
| Scoped shortcut resolution | Implemented | Shared `ShortcutRegistry` and `ShortcutSequenceResolver` |
| Snippet insertion and variables | Sora-native / Partial facade | `ZeroEditorSnippetController` validates before mutation and groups selection replacement plus insertion into one Sora Content batch; Sora owns variables and tab-stop tracking |
| Placeholder navigation | Sora-native | Next/previous tab-stop via Sora `SnippetController` |
| Multi-cursor snippet placeholders | Pending | Sora's current cursor model is single-cursor; do not claim multi-cursor support |

## Editor visuals

| Requirement | Status | Existing implementation / boundary |
|---|---|---|
| Git line marks | Implemented (host-fed) | `ZeroEditorGitLineMarkerController` accepts immutable line-indexed Git diff snapshots and renders added/modified/deleted/conflicted gutter backgrounds through Sora `LineGutterBackground`; Git diff computation and refresh remain host responsibilities |
| Diagnostics | Implemented | `ZeroEditorDiagnosticsController` and Sora `DiagnosticProvider`; snapshots are version-gated and capped at 5,000 entries; mapped `DiagnosticRegion` instances are cached per immutable snapshot because Sora merges diagnostics with shifting disabled |
| Inline decorations | Partial | Color previews scan a bounded viewport-plus-prefetch window, refresh on scroll/layout, and invalidate after document edits; Sora `ExtraStylesProvider` remains available |
| Bookmarks/gutter marks | Implemented | `ZeroEditorBookmarkController` with Sora `LineSideIcon` |
| Code-block visuals | Sora-native | Sora code-block styling and renderer |
| Bracket-pair visuals | Sora-native | Sora bracket-pair highlighting setting |

## Multi-cursor editing

**Cursor tracking, selection range tracking and batch edit primitives implemented; interactive runtime remains disabled.** `ZeroEditorCursor` directly subclasses Sora `Cursor` without replacing its existing methods. `ZeroEditorContent` installs that subtype through Sora's protected cursor factory. `ZeroEditorMultiCursorController` creates/removes collapsed secondary cursors and secondary selections, rejects duplicate positions and overlapping selections using half-open UTF-16 range semantics (a caret at a selection's exclusive end is adjacent, not inside), prevents a selection from covering an existing cursor, enforces the configured total cursor limit, and maps both selection endpoints through UTF-16 Content insertion/deletion callbacks. Secondary cursors refresh their inherited `CachedIndexer` before positions are remapped. Whole-document replacement clears secondary cursor state. When the editor switches to a different `Content` instance, the controller detaches from the previous document, clears stale secondary cursors, binds the new document and notifies the host so stale cursor UI is invalidated. `ZeroEditor.resolveSecondaryCursorPositionAtScreenPoint()` now resolves a screen point through Sora's active Layout and returns a defensive `CharPosition`; this reuses Sora's soft-wrap, bidi, sticky-line and scroll mapping instead of duplicating coordinate math. It is only a position-resolution primitive, not a touch gesture or activation path. `ZeroEditorMultiCursorController.setSelection(id, startIndex, endIndex)` and `setCursorPosition(id, index)` now provide invariant-checked transitions between collapsed and selected secondary cursor states, rejecting collisions with the primary selection and other secondary cursors/selections. These APIs continue to use UTF-16 Content offsets and remap through the existing ContentListener pipeline. `ZeroEditor.resolveSecondarySelectionRangeAtScreenPoints()` now resolves two screen points through Sora's hit-testing path and returns `ZeroEditorResolvedSelectionRange`, an explicit half-open UTF-16 range (`startIndex`, `endIndexExclusive`). It remains a coordinate resolver only; it does not attach gestures, mutate cursor state or enable the multi-cursor runtime. `ZeroEditorRenderer` is installed through Sora's `onCreateRenderer()` factory and extends `EditorRenderer`; it delegates the base text pass to Sora and reserves the protected text-region background patcher for future secondary-selection outlines. That overlay is gated by `isMultiCursorAvailable`, which remains false. Sora's patcher is the chosen geometry path because it iterates the active layout rows and text regions rather than approximating selection rectangles from character endpoints. Secondary-cursor rendering is explicitly gated by `isMultiCursorAvailable`, which remains false, so stored secondary cursor state is not presented as a working interactive feature. Secondary selection rendering, touch gesture integration, logical active-cursor switching is implemented as a controller state transition; actual Host gesture routing, IME synchronization, clipboard semantics, accessibility exposure and full end-to-end lifecycle integration remain pending.

`ZeroEditorMultiCursorEditing` currently provides:
- `insertAtAllCursors(...)`: inserts at all collapsed cursors in descending offset order.
- `deleteSelectionsAtAllCursors(...)`: deletes all non-empty primary/secondary selections, merging overlapping or adjacent ranges.
- `replaceSelectionsAtAllCursors(...)`: replaces normalized selection ranges from document end to start.

All edits use `Content.beginBatchEdit()/endBatchEdit()`, preserve Sora's Content listener pipeline, and have tests for selection endpoint synchronization, overlap rejection, replacement, deletion and one-step Undo/Redo of a multi-selection replacement. The test assertions require CI execution before treating Undo/Redo grouping as validated on the current branch.

`ZeroEditorMultiCursorSettings` remains a host-persisted contract. `ZeroEditorMultiCursorActionProvider` exposes five stable Actions Core operations through a host-owned `ZeroEditorMultiCursorActionGateway`. `ActionRuntime.registerZeroEditorMultiCursorActions(gateway)` now installs the provider into the shared Actions Core runtime and returns the provider registration lease; the host must retain and close that lease with the editor feature/session scope. `ZeroEditorMultiCursorActionProviderTest` covers stable IDs, unavailable-session hiding, capability-driven state, gateway dispatch, cancellation propagation and registration-lease cleanup. The concrete product-host gateway and its session call site remain pending; the standalone editor application module does not yet expose a product editor-session owner to wire without inventing one. Runtime availability remains false: touch hit-testing/activation, secondary-selection rendering, logical active-cursor switching is implemented as a controller state transition; actual Host gesture routing, IME synchronization, clipboard semantics, accessibility exposure and full end-to-end lifecycle integration remain pending. Do not enable the runtime until those paths are implemented and validated.

## P2 advanced editing and performance

| Requirement | Status | Existing implementation / boundary |
|---|---|---|
| Diff display | Pending | Must be a read-only/change-decoration layer over document snapshots; do not mutate the live document to represent a diff |
| Visual code folding | Partial | `ZeroEditorFoldingModel` plus `ZeroEditorFoldingLayout` filters hidden Sora rows and translates row iteration, row lookup, character geometry, hit-testing, vertical navigation and layout height. `ZeroEditor.foldLines()`, `unfoldLine()` and `clearFolds()` own layout refresh; edits map or invalidate affected fold ranges. `ZeroEditorFoldingGutterController` projects collapsed headers into Sora's native `LineSideIcon` gutter extension and is closed with the editor. Gutter gesture dispatch, fold-region discovery and broader soft-wrap/Bidi instrumentation remain pending |
| Quick-fix actions | Pending | Diagnostics are rendered, but diagnostic code actions and edit application are not implemented |
| Editing history/undo/redo | Partial / Sora-native | Sora `Content` undo manager; multi-selection replacement now has a one-step Undo/Redo regression test; durable cross-session history/recovery belongs to the document/session layer |
| Large-file/long-line benchmarks | Pending | No benchmark suite currently validates memory, latency or rendering limits |
| Frequent edits/complex selection/rendering benchmarks | Pending | Add reproducible macro/JVM benchmarks after multi-cursor and visual folding contracts stabilize |


## Application host integration

| Requirement | Status | Existing implementation / boundary |
|---|---|---|
| Use ZeroEditor in the editor-core application Activity | Pending | `editor-core/application` still contains the legacy `ZeroCodeEditor` Compose call and does not explicitly depend on `:editor-core:api`. After the API/runtime contract is validated, migrate the editor canvas to `AndroidView` hosting the actual `ZeroEditor` View, preserve document open/save and theme behavior, and bind/unbind editor state with the Activity/Compose lifecycle. |

## Development constraints

1. Extend the existing files and public contracts above; do not add parallel implementations for already-covered capabilities.
2. Keep editor-local behavior in `editor-core/api`; project persistence, Git model ownership, global command routing and document recovery remain host/service responsibilities.
3. Perform document mutations through Sora `Content` so undo and content listeners remain authoritative.
4. A feature is not complete merely because its model exists. Rendering, cursor/selection mapping, accessibility, IME and lifecycle behavior are part of completion.
5. Sora-native capabilities should be configured or adapted, not reimplemented unless a verified engine limitation requires an explicit extension.


## Multi-cursor concurrency and pointer input bridge

The controller now acquires the current Sora `Content` write lock before its own state lock. Sora dispatches `ContentListener` callbacks synchronously while holding the document write lock, so this establishes one lock order for controller entry points and mutation callbacks. `Content.runWithWriteLock(Supplier)` exposes the existing lock as a scoped integration primitive; it does not create a second document lock. Host change notifications are drained after the controller state lock is released.

The controller no longer returns mutable secondary `Cursor` instances. Callers receive immutable `ZeroEditorCursorSnapshot` values and mutate positions through `setCursorPosition` / `setSelection`, which retain collision validation. The concurrency regression test runs document insert/delete operations alongside controller snapshot and cursor-management calls and fails if either worker remains blocked.

`ZeroEditor` now provides pointer-coordinate adapters for adding a secondary cursor, adding a secondary selection, moving a secondary cursor and replacing a secondary selection. They resolve coordinates through Sora's active layout and pass normalized UTF-16 offsets to the controller. Gesture recognition and dispatch remain host-owned: coordinate adapters do not define a gesture policy. `ZeroEditor.setPointerInputListener()` adds an observation-only bridge; `ZeroEditor.onTouchEvent()` first delegates to Sora and then notifies the listener without consuming the event or changing Sora's gesture behavior. The callback receives a borrowed `MotionEvent` that must not be retained or recycled; Host code must call `MotionEvent.obtain(event)` if it needs an independent copy. Releasing the editor clears the listener. The secondary renderer remains installed through `onCreateRenderer()`, but its selection overlay and cursor rendering remain gated by `isMultiCursorAvailable == false`. Runtime enablement remains blocked on actual gesture routing, active cursor switching, IME, clipboard, accessibility and full lifecycle validation.


Content listener registration now uses a `CopyOnWriteArrayList`. Sora dispatches listener callbacks synchronously while iterating the listener collection under the document write lock; copy-on-write iteration allows a document rebind to detach the controller without corrupting an in-flight listener iteration. A callback already captured by an earlier iterator may still arrive after removal, so controller callbacks re-check the exact bound `Content` instance under the controller state lock and ignore stale-document events.

Cursor-change notifications produced by document listener callbacks are now only marked pending inside the callback. Public controller operations drain that notification after the scoped `Content.runWithWriteLock` call has returned. This keeps arbitrary Host callbacks outside both the controller state lock and the document write lock. Sora's own document mutation/invalidation path remains responsible for repainting after direct document edits.


### Logical active-cursor switching

The controller now exposes `activeCursorId` and `activateCursor(id)`; `ZeroEditor` exposes these as `activeCursorId` and `activateSecondaryCursor(id)`. Promotion swaps the selected secondary cursor's endpoints into Sora's canonical primary cursor and moves the previous primary endpoints into the same tracked cursor slot. Logical IDs follow their positions across repeated promotions, including when the previous primary had no ID yet. The operation preserves anchor/lead orientation and does not create an additional cursor, so the configured cursor-count limit is unchanged. The complete multi-cursor runtime remains disabled until Host pointer routing, IME, accessibility and rendering validation are complete.
