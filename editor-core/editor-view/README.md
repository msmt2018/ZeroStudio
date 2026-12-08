# editor-view

Android View host module for the editor widget and controller integration.

## Responsibilities

- Host the editor surface and coordinate editor session lifecycle.
- Connect input, viewport, layout and rendering contracts.
- Expose Android View-facing APIs without owning document storage, parsing or LSP transport.
- Keep rendering and document work bounded to visible/nearby ranges.

## Status

Android Library module scaffold. Runtime APIs and source migration will be added after auditing the existing `editor/impl` implementation and its callers. Do not duplicate the existing editor implementation or introduce a second document model.

## Constraints

- Do not perform whole-file decoding, parsing, search or save on the main thread.
- Do not introduce full-file `String`, `CharArray` or `ByteArray` materialization.
- Preserve upstream license and provenance notices for migrated code.
