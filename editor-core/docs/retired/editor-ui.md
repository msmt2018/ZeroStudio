# Editor UI

Shared UI-facing editor integration layer.

## Responsibilities

- Provide the shared editor UI facade and host-facing contracts.
- Coordinate editor session state with document, input, viewport, layout and rendering services.
- Keep Android Activity/Fragment/Compose host lifecycle outside the document engine.
- Expose stable integration points without owning canonical document bytes.

## Boundaries

- The document model and storage remain in sibling document modules.
- Concrete Android View widgets belong in `editor-view`.
- Compose-specific host integration must not be introduced here unless explicitly designed as a separate presentation adapter.
- Do not materialize complete large documents into a String, CharArray or ByteArray.
- Do not perform blocking I/O, parsing or whole-document work on the main thread.

This module replaces the former `core` scaffold. The existing source tree is preserved during the rename.
