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
