# ZeroEditor Visual Folding: Sora Layout Integration Audit

## Status

Visual folding is not implemented. `ZeroEditorFoldingModel` is a document-line state model only. This document records the checked-in Sora integration surface and the requirements for a correct visual implementation. It is not a claim that the current editor hides folded rows.

## Audited source surface

The audit was performed against the Sora sources checked into `:editor-core:sora-editor` on the ZeroEditor feature branch:

- `io.github.rosemoe.sora.widget.layout.Layout`
- `AbstractLayout`
- `RowIterator`
- `Row`
- `WordwrapLayout`
- `LineBreakLayout`
- `CodeEditor`

### Layout contract

Sora's `Layout` is not just a drawing-row provider. A correct implementation must preserve all of these operations:

- Lifecycle and document listener: `destroyLayout`, `beforeReplace`, `afterInsert`, `afterDelete`.
- Row sequence: `getLineNumberForRow`, `obtainRowIterator`, `getRowAt`, `getRowCount`, `getRowCountForLine`.
- Extents: `getLayoutWidth`, `getLayoutHeight`.
- Hit testing and geometry: `getVisualPositionForLayoutOffset`, `getCharPositionForLayoutOffset`, `getCharLayoutOffset`.
- Cursor navigation and mapping: `getUpPosition`, `getDownPosition`, `getRowIndexForPosition`.
- Style invalidation: `invalidateLines`.

A wrapper that only filters `RowIterator` output is incorrect: all other methods must agree with the filtered visual-row sequence.

### Row and word-wrap semantics

A `Row` identifies a source document line through `lineIndex`; a logical line may contribute multiple visual rows. Each row carries `startColumn`, `endColumn`, `isLeadingRow`, `isTrailingRow`, inlay hints and render translation. Folding must remove every visual row belonging to a hidden logical line while preserving all wrapped rows of visible lines.

The wrapper must also preserve iterator reset behavior and the Sora contract that iterator implementations may reuse a single mutable `Row` instance. It must not retain iterator-returned rows as stable objects.

### CodeEditor integration constraint and implemented extension point

`CodeEditor.layout` remains package-private, so an external subclass must not access it directly. The checked-in Sora fork now exposes two protected hooks:

- `wrapLayout(Layout baseLayout)`: returns the layout instance used by rendering, cursor geometry, hit testing and scrolling.
- `unwrapLayout(Layout decoratedLayout)`: returns the original base layout so Sora can preserve concrete `LineBreakLayout` reuse and `WordwrapLayout` cache reuse.

The base `createLayout(boolean)` path applies the wrapper after initial creation, line-break reuse and word-wrap replacement. It destroys/reuses the base layout rather than mistaking an existing decorator for a concrete Sora layout. The default implementations are identity operations, so existing Sora clients retain their previous behavior.

This removes the former package-visibility blocker without reflection. It does not itself implement visual folding; the full decorator and row/geometry mapping remain pending.

## Required implementation shape

The preferred implementation is a small, explicit extension point in the checked-in Sora fork, followed by a ZeroEditor-owned decorator:

1. **Completed:** add protected `wrapLayout` and `unwrapLayout` hooks to Sora `CodeEditor`, preserving base-layout reuse and destruction ordering.
2. **Completed:** apply the hooks to initial creation, line-break reuse and word-wrap relayout/replacement. Decorated layouts are unwrapped before Sora checks concrete layout types.
3. Implement `ZeroEditorFoldedLayout` as a complete `Layout` decorator. Delegate measurement and source-document operations to the base layout while translating every visual-row operation through one immutable fold snapshot.
4. Build a bidirectional mapping between visible visual rows and source logical lines. A visible logical line can map to multiple wrapped rows; a hidden logical line maps to no visual rows.
5. Translate hit testing, character geometry, up/down navigation, position-to-row lookup, row count per line and line-for-row lookup through the same mapping.
6. Rebuild or invalidate mapping atomically after text edits, fold changes, line-wrap changes and style invalidation. Do not expose a partially updated row map to the renderer.
7. Keep the fold model's line-edit update tied to committed Sora content transactions. The current model API expects one committed transaction and must not be called once per low-level character callback when a batch is in progress.
8. Validate cursor and selection behavior when a cursor is inside a newly folded range. The host policy must either reveal the containing fold or move the cursor to a defined visible boundary before publishing the new layout.
9. Verify IME cursor-anchor geometry, selection handles, accessibility bounds, minimap, scroll range, scrollbar thumb and renderer row caches against the same visible-row mapping.

## Required tests before enabling the feature

- Non-wrapped and word-wrapped documents, including a logical line spanning several visual rows.
- Nested, overlapping, adjacent and disjoint folds.
- Fold changes at document start/end and on the final line.
- Insert/delete/replace above, at the header, inside and below folded ranges.
- Batch edits and undo/redo transactions.
- Cursor and selection before, inside and after a fold; keyboard up/down navigation across a fold.
- Hit testing and character geometry on both sides of a fold.
- Inlay hints, diagnostics, bookmarks, line numbers, bracket matching and selection rendering on visible lines.
- Resize, text-size change, font change, soft-wrap toggle and RTL rows.
- IME composing text, cursor-anchor updates, selection handles and accessibility traversal.
- Scroll extents and row iterator reset/reuse behavior.

## Non-goals and safety rules

- Do not fake folding by hiding line numbers, changing gutter icons, overlaying the text, or skipping renderer callbacks.
- Do not claim visual folding is supported while only `ZeroEditorFoldingModel` is available.
- Do not modify document text to simulate folding; this would corrupt undo history, diagnostics, language analysis, selection and document synchronization.
- Do not add a second text buffer or a second layout engine alongside Sora.
- Do not copy Xed's implementation. Xed is a behavioral reference only; this implementation must follow the checked-in Sora contracts.

## Current public contract

The existing `ZeroEditorFoldingModel` remains independently testable and usable for future parser/persistence integration. Hosts must treat it as fold-state groundwork, not as a visual editor feature. Visual-folding APIs should be added to `ZeroEditor` only in the same change that installs and validates the complete layout decorator.
