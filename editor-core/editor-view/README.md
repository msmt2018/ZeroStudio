# Editor View

Android View-based editor widget and platform rendering adapter.

## Responsibilities

- Own the concrete Android View surface used to display and interact with editor content.
- Bridge Android drawing, touch, focus, accessibility, scrolling and input-method integration to editor contracts.
- Render only bounded viewport/layout output rather than decoding or retaining the entire document.
- Keep widget lifecycle and Android framework integration at this presentation boundary.

## Boundaries

- Canonical document content, snapshots, transactions and undo history belong to document modules.
- Shared editor orchestration and host-facing contracts belong to `editor-ui`.
- Do not create a second document model or a second Piece Tree.
- Compose UI should integrate through a separate adapter rather than forcing Compose dependencies into this View module.
- Do not perform whole-file I/O, parsing or search on the UI thread.
