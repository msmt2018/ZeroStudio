# Editor Core Lab

`:editor-core:editor-app` is an independent Android application used to compile, install and
exercise the editor implementation without depending on `:core:app`.

## Included integration surface

- `:editor-core:editor-api`: public document, editor, widget and language contracts.
- `:editor-core:document-engine`, `:document-paging`, `:document-io`: authoritative document storage,
  bounded windows, paging and streaming I/O.
- `:editor-core:editor-runtime`: runtime actions, document streams and event integration.
- `:editor-core:editor-presentation`: layout, viewport, rendering and decoration implementation.
- `:editor-core:editor-tools`: editor tooling implementation.
- `:editor-core:editor-language`, `:editor-lsp`, `:editor-lsp-android`: language and LSP integration.
- `:editor-core:editor-core` and `:editor-core:sora-editor`: current Compose host and isolated Sora
  compatibility implementation.

## Device pages

- **Interactive editing** mounts the current `SoraCodeEditor` Compose host and exercises text input,
  selection, undo/redo and widget configuration.
- **Large document** builds an approximately 16 MiB document in bounded chunks using
  `PieceTreeDocumentBuffer.Builder`, reads a 4 KiB window, reports storage statistics and closes
  the document.

The Sora AndroidView bridge is transitional and explicitly does not provide a Piece Tree edit
transaction bridge. It must not be used as the large-document editing path. The large-document
page validates the Piece Tree storage/window path independently; it does not claim that a complete
native Compose renderer or bidirectional Piece Tree-to-widget transaction bridge is already
implemented.


## Actions menu bar integration

The top chrome uses the shared `:core:actions:compose` menu host. Editor App owns an
Activity-scoped `EditorAppMenuRuntime` that composes the existing `ActionRuntime`,
`ActionTaskOwner`, and `DefaultActionMenuBarRegistry`; it does not implement a second action
dispatcher or invoke handlers from Compose.

- `EditorAppActionProvider` registers the actual Editor App demo commands in Actions Core.
- `EditorAppMenuBarProvider` contributes the View, Run, and Help menu trees. Every menu leaf
  references a registered action ID; unavailable product features are not represented as fake
  File, Build, Run, Git, or project operations.
- `EditorAppMenuCommandBus` is a bounded buffered bridge from framework-neutral action handlers
  to the Compose screen. Handlers retain the command bus only, not an Activity or Compose state.
- View actions select the requested project or AI tool before opening its window, and toggle the
  window only when that tool is already selected. Run enqueues the existing Piece Tree
  large-document validation. A screen-lifetime request consumer drains queued runs serially, so
  hiding and reopening the Engine panel cannot replay a completed request; manual and menu runs
  share the same mutex. Help opens the Actions Runtime inspector.
- `EditorCoreActivity.onDestroy()` closes menu registrations, action-provider registration,
  task owner, menu registry, action runtime, and command channel. `ActionMenuBarHost` borrows these
  objects and does not own their lifecycle.

The Editor App integration tests verify menu resolution against registered action definitions and
verify that an invocation dispatched with `ActionSource.MENU` publishes the matching host command.
The `editor-app-actions-menu-ci.yml` workflow runs those tests and assembles the independent APK.
