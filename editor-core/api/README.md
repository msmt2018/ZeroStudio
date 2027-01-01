# ZeroEditor API

`ZeroEditor` is the product-facing Android editor View and directly subclasses
Sora's `CodeEditor`. It does not wrap or delegate to another editor instance.

## Scope

- Product settings and per-instance Material 3 color-scheme mapping.
- Native Sora editing capabilities remain available through inheritance:
  text editing, cursor and selection, undo/redo, search, formatting,
  completion, snippets, bracket matching, indentation, diagnostics,
  inlay hints, minimap, soft wrapping, scrolling and rendering controls. Sora's current
  `CodeEditor` does not expose native visual code folding or multi-cursor editing.
- ZeroEditor settings expose common Sora rendering and interaction controls,
  including ligatures, font features, current-line/block highlighting,
  bracket-pair highlighting, sticky selection, scrollbar visibility,
  line-number panel, cursor blink timing and viewport extra space.
- Optional Sora `Language` installation supplied by the host.
- Selection-toolbar extension using Sora's native popup component.
- Local CSS-style hexadecimal color-literal inlay previews, with bounded
  viewport-plus-prefetch scanning, scroll/layout refresh, stale-hint invalidation
  and correct RGBA-to-ARGB conversion.
- Asynchronous, bounded-cache font loading from application assets or local
  files, plus URI-aware word selection and explicit lifecycle cleanup.
- Editor-local line copy to the Android clipboard, single/multi-line duplication and deletion,
  indentation, selected-line sorting, one-based go-to-line navigation and selected-text
  transforms through Sora Content so undo history and document listeners remain integrated.
- A search/replace facade over Sora's asynchronous EditorSearcher, including
  case-insensitive, whole-word, regular-expression, next/previous and replacement APIs.

## Language integration boundary

This module does not implement or depend on ZeroStudio TextMate or LSP language
adapters. A host may provide any Sora `Language` instance through
`configureLanguage`. EditorConfig values are applied to editor-level settings. A per-editor
`ZeroEditorLanguageAdapter` delegates generic Sora language behavior while
applying tab-versus-space semantics; languages implementing
`ZeroEditorConfigurableLanguage` additionally receive the resolved indent size.

## Responsibility boundary

`ZeroEditor` owns the editor View and editor-local interaction behavior.
Project-wide file operations, document persistence, command palette,
application-wide keybinding dispatch, Git actions, terminal/runner actions,
extension marketplace and AI workflows belong to their respective IDE
application/service layers. They may target a `ZeroEditor` instance through
stable editor commands or action contracts; they should not become View-owned
global services.

## Settings application

- `applySettings` validates every supplied value before comparing it with the last successfully applied immutable snapshot.
- An identical snapshot returns without re-running Sora setters, layout creation, or invalidation. A changed `.editorconfig` snapshot invalidates this cache because it may directly override tab width, line separator, or final-newline behavior.
- Nullable advanced settings retain their existing Sora value when omitted; callers should pass an explicit value to change a previously configured option.

## Lifecycle

Call `release()` when the View is permanently discarded. This cancels
ZeroEditor-owned coroutine work, unregisters its local color-preview provider,
clears custom selection actions, and then delegates resource release to Sora.
Font cache entries are process-wide and bounded; they do not retain editor
instances or Views. Search and editing facades are lazy per-editor helpers; the
search worker is stopped during release.


## Markdown, snippets and line editing

- `ZeroEditor.markdownEditing` enables Markdown continuation for nested unordered/ordered lists, task lists and nested blockquotes (including lists inside blockquotes). It posts edits after Sora's content-change dispatch, and its subscription is closed by `ZeroEditor.release()`.
- `ZeroEditor.snippets` delegates placeholder tracking and tab-stop navigation to Sora's native `SnippetController`. It validates the snippet before changing the document and groups selection replacement plus insertion into one Sora Content batch edit.
- `ZeroEditor.lineActions` provides line splitting, joining, current-line movement and selected-line-range movement through Sora `Content` batch transactions. Selected ranges preserve relative selection columns and handle a range ending at the next line start.
- `ZeroEditor.editingActions` supports copying the current or selected lines to the Android clipboard, duplicating/deleting current or selected line ranges, indent/unindent, selected-line sorting, one-based line navigation and selected-text transformations.

These APIs do not introduce a TextMate or LSP dependency. Language-specific behavior remains injectable through Sora's generic `Language` contract.


## Intelligent editing

- `ZeroEditor.intelligentFeatures` owns editor-scoped intelligent features and closes registered features during `release()`.
- HTML/XML opening-tag completion is enabled by default through `ZeroEditor.htmlTagAutoCloser`. It handles a newly typed `>` after a bounded, simple opening tag; closing tags, declarations, self-closing tags and standard HTML void elements are ignored.
- Markdown list continuation is registered as a built-in feature and can be enabled or disabled through `ZeroEditor.markdownEditing.isEnabled`.
- The registry supports explicit feature registration and unregistration. Each feature owns and releases its event subscriptions.
- `ZeroEditor.lineActions` additionally supports moving the current line up or down. It declines to move a multi-line selection.

## Editor-local commands and shared shortcuts

- `ZeroEditor.commandRegistry` adapts editor-local command availability and execution to the shared `:core:shortcuts:core` registry and sequence resolver.
- Register command identities with `register(ZeroEditorCommand)`, then attach one or more shared `Shortcut` definitions with an explicit `ShortcutScope` through `registerShortcut`.
- Shortcut resolution supports the shared one-to-four-stroke model, scope inheritance, exact-collision rejection and deferred prefix matches. Hosts must preserve pending `Prefix`/`Deferred` states in their sequence handling rather than executing a shorter binding prematurely.
- Android event translation uses `:core:shortcuts:android` and `AndroidShortcutKeyMapper`; the editor does not duplicate key-code, modifier, physical-layout or virtual-input mapping.
- The IDE host owns global scope, application/project scope creation, keymap profiles, persistence and event routing. It should offer an event to the editor only after Sora's native editing handler has had the opportunity to consume it.
- The adapter does not install a key listener or override `CodeEditor.onKeyDown`. `ZeroEditor.release()` closes its command and shortcut registrations.

## Flow Event integration

- `observeDocumentChanges(documentId, subscriber, options, onChange)` attaches to the shared `:flow-event:flow-event-editor` committed document-change topic through `EditorChangeSubscriber`.
- The host supplies the stable `DocumentId` and runtime `EventSubscriber`; ZeroEditor does not instantiate a parallel event bus or claim local uncommitted Sora edits are committed document events.
- The subscription is a managed Flow subscription owned by the editor lifecycle. Its returned `SubscriptionHandle` can also be closed early; `release()` cancels it with the editor scope.

## Bookmarks

- `ZeroEditor.bookmarks` manages editor-local line bookmarks and renders their gutter-side markers using Sora's `ExtraStylesProvider` and `LineSideIcon` APIs.
- Insertions and deletions update bookmark line anchors from Sora `ContentChangeEvent`; replacing the document clears bookmarks.
- `next`, `previous`, `goToNext` and `goToPrevious` support navigation with optional wrapping. Persistence and document identity remain host responsibilities.
- The controller unregisters its style provider and event subscription when closed or when `ZeroEditor.release()` runs.

## Git line markers

- `ZeroEditor.gitLineMarkers` accepts host-computed line-diff snapshots and renders added, modified, deleted and conflicted lines through Sora's `LineGutterBackground` extension.
- The controller filters out-of-range line indices, publishes immutable snapshots, and unregisters its `ExtraStylesProvider` during `ZeroEditor.release()`.
- Git repository discovery, diff computation, document identity and refresh scheduling remain host responsibilities. The host should replace the snapshot after each committed diff update; the editor does not perform Git I/O or maintain a second diff engine.

## Diagnostics

- `ZeroEditor.diagnosticController` adapts host-produced immutable diagnostics to Sora's native `DiagnosticProvider` and `DiagnosticsContainer` rendering pipeline.
- Diagnostic ranges use current-document UTF-16 indices, matching Sora `Content` indices; severity and detail are mapped to Sora `DiagnosticRegion`.
- Snapshots can be submitted from background analysis. Provider invalidation is marshalled to the editor thread.
- Every text mutation increments `currentDocumentVersion` and clears the current snapshot. Analysis owners capture that version before analysis and must pass it to `setDiagnostics(expectedDocumentVersion, diagnostics)`; late results from older versions are rejected. Incremental add/remove operations also require the captured version.
- The controller unregisters its provider and event subscription during `ZeroEditor.release()`.
- Converted Sora `DiagnosticRegion` objects are cached per immutable snapshot. This is safe because the current Sora `CodeEditor.invalidateDiagnostics()` merges into a `DiagnosticsContainer(false)`, so published regions are not position-shifted; the cache is replaced whenever the source snapshot changes.

## Folding model groundwork

- `ZeroEditorFoldingModel` stores zero-based inclusive folding ranges, merges nested/overlapping hidden-line intervals, reveals enclosing folds, and maps ranges across committed line edits.
- The model is deliberately independent from the View and does not claim to hide rendered rows. The Sora fork now provides protected `wrapLayout`/`unwrapLayout` extension hooks that preserve native layout reuse; visual folding remains unavailable until a complete decorator implements row iteration, cursor/selection mapping, hit testing, scrolling and IME cursor-anchor geometry.
- Hosts must not present this model alone as an active visual folding feature. A future integration must preserve wrapped-row semantics and delegate layout work to Sora's existing layout implementations.


## Feature coverage

See [EDITOR_FEATURE_COVERAGE.md](docs/EDITOR_FEATURE_COVERAGE.md) for the implementation matrix, existing extension points and pending work. Check it before adding features to avoid duplicating Sora-native or already implemented behavior.


## Sora Cursor inheritance and multi-cursor contract

- `ZeroEditor` remains a direct `CodeEditor` subclass. Its owned text is created as `ZeroEditorContent`, whose cursor factory returns `ZeroEditorCursor`.
- `ZeroEditorCursor` directly extends Sora `Cursor` and intentionally adds no replacement cursor methods or duplicated position logic. Existing cursor behavior remains inherited from Sora.
- Sora `Cursor` is no longer final, and `Content.createCursor()` / `CodeEditor.createContent()` are protected extension points. Ordinary Sora `Content` and `CodeEditor` continue to use their original cursor/content implementations.
- `ZeroEditorMultiCursorSettings` is a host-persisted contract only. Read it through `multiCursorSettings`, update it with `setMultiCursorSettings(...)`, and check `isMultiCursorAvailable` before presenting enabled controls. Multi-cursor editing remains unavailable until secondary cursor tracking, edit transactions, rendering, IME, clipboard and accessibility are implemented.
- `ZeroEditorMultiCursorActionProvider` contributes stable Add Above, Add Below, Add Next Occurrence, Clear Secondary Cursors and Manage Cursors action IDs through `:core:actions:core`. These actions are deliberately visible-but-disabled until the engine implementation is complete. The IDE host registers the provider in its shared `ActionRegistry`; no parallel registry or editor View reference is retained.


### Multi-cursor settings and Actions Core registration example

```kotlin
// Persist the preference through the host settings repository; this does not enable editing yet.
editor.setMultiCursorSettings(
    editor.multiCursorSettings.copy(
        enabled = true,
        maximumCursorCount = 48,
        showManagementActions = true,
    ),
)

// Do not enable editor controls until the complete engine capability is available.
val canUseMultiCursor = editor.multiCursorSettings.enabled && editor.isMultiCursorAvailable

// The host owns the shared registry and lifecycle of the action provider.
val multiCursorActions = ZeroEditorMultiCursorActionProvider(multiCursorActionGateway)
val multiCursorRegistrations = actionRegistry.registerAll(multiCursorActions.actions())

// Close these handles when the host editor-action scope is disposed.
multiCursorRegistrations.forEach(AutoCloseable::close)
```

The provider resolves editor-session capabilities and execution through `ZeroEditorMultiCursorActionGateway`. The host gateway must re-resolve the active editor for every call, check `editor.isMultiCursorAvailable` and the current settings, then route operations to the editor-owned controller. The current runtime capability remains false, so production evaluations remain unavailable until rendering and input integration are complete. The host should close the returned registrations when its editor-action scope ends.


### Secondary cursor tracking foundation

```kotlin
val controller = editor.multiCursorController
val added = controller.addCursorAt(index = 24)
val allSecondaryCursors: List<ZeroEditorCursorSnapshot> = editor.secondaryCursors
if (added != null) controller.removeCursor(added.id)
controller.clearSecondaryCursors()
```

The controller owns secondary `ZeroEditorCursor` instances and maps their UTF-16 offsets through
Sora `ContentListener` insertion/deletion callbacks. Insertions at a cursor move it after inserted
text; deletions before it shift it left; deletions spanning it clamp it to the deletion start.
Replacing the editor's Content causes the controller to rebind on its next operation and discard
cursors belonging to the old document. The primary cursor remains Sora's canonical cursor.
Secondary cursors are not yet painted, exposed to IME, used for clipboard operations, or included in
multi-cursor edits. Keep the feature unavailable until those integrations and their tests land.
