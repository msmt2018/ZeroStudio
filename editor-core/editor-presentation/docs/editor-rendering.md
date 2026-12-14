# editor-presentation rendering

Compose-native visible-frame rendering primitives and frame scheduling for the ZeroStudio Editor Core.

## Production implementation

The module contains the production rendering path components:

- `EditorDrawFrame`: immutable, version-bound visible frame with bounded glyph, selection, caret, decoration, whitespace, widget and gutter payloads.
- `EditorTextRenderer` / `EditorSurfaceRenderer`: Compose `TextMeasurer` glyph rendering and deterministic surface layer composition.
- Gutter, selection, decoration, whitespace, inline-widget and error-stripe renderers: consume already-resolved viewport geometry; they do not convert pixels to document offsets.
- Minimap model, renderer, viewport mapper and sample cache: consume bounded pre-aggregated samples; they never enumerate the full document or materialize source text.
- Text-layout and font-metrics caches: bounded renderer-local caches with explicit statistics and clear operations.
- `EditorDrawScheduler`: thread-safe dirty-region coalescing, bounded rectangle retention, full-frame escalation and cancellation.
- `EditorFrameWorkBudget`: frame-thread-confined time budget for deferrable work, with guaranteed first-operation progress and an explicit deferred-work signal.
- `EditorRenderFrameStore`: one-frame immutable hand-off per editor session, fenced by document identity, attachment generation, document version and frame generation.
- `EditorRenderFramePipeline`: production coordinator joining dirty-region scheduling, frame-budgeted work and version/session-fenced frame publication.

## Pipeline boundaries

The intended frame path is:

`post-commit document/layout invalidation → EditorRenderFramePipeline / EditorDrawScheduler → bounded layout snapshot → EditorFrameWorkBudget → EditorDrawFrame → EditorRenderFrameStore → Compose DrawScope renderer`

The host owns frame scheduling and attachment lifecycle. The layout engine owns byte-offset/pixel geometry and visible text extraction. Renderers only paint the immutable frame. The Flow Event subsystem may notify invalidation consumers, but the current document state remains authoritative in the versioned document/layout snapshots.

## Correctness and resource constraints

- Never create a document-wide `String`, `CharArray` or `ByteArray` for rendering.
- Every frame is bounded by `EditorDrawFrame` payload limits and belongs to one `DocumentVersion`.
- Reject stale asynchronous frame publications after document switch, detach or version regression.
- Use the existing `EditorDrawScheduler` generation as the host frame generation when wiring the frame store.
- Mandatory work is not skipped. Deferrable styling/sampling may continue on later frames; callers must request another frame when the budget reports deferred work.
- Keep previously visible styled content until replacement geometry is ready; do not flash stale rows as unstyled content during deferred work.
- Pixel-to-document hit testing remains in layout/hit-testing components, not paint renderers.
- Minimap samples are produced by sparse document/layout indexes and are never synthesized by scanning the complete file.

## Verification status

JVM and Compose test sources exist for renderer models, caches, layout, frame budget, frame-store fencing and frame-pipeline coordination. Source presence is not execution evidence. BUILD, UNIT_TEST, ANDROID_INSTRUMENTED, DEVICE and PERF states require exact-head CI/device reports.



## Failure recovery

When a frame builder throws after `EditorDrawScheduler` has handed off an invalidation, `EditorRenderFramePipeline` re-arms the dirty work for the same still-attached render session before propagating the original failure. The retry receives a newer generation; a replaced or detached session is never re-armed. If scheduling the retry also fails, the dispatch failure is attached as a suppressed exception so the original assembly failure remains primary. A null frame without deferred work is not retried automatically; the producer must signal readiness with a later invalidation to avoid a busy frame loop.


## Folding transaction rebasing and state reconciliation

The folding subsystem now has two additional production owners:

- `FoldingEditRebaser` consumes exact old/new UTF-8 byte-range mappings for one committed version transition. It verifies cumulative coordinate consistency, shifts untouched regions after edits, preserves regions before edits, drops touched regions, and rebuilds nearest-parent relationships. Range-scoped snapshots are rejected when their computation scope intersects an edit.
- `FoldingStateReconciler` reconciles user collapse choices without allowing partial provider refreshes to erase out-of-scope state. It prunes removed IDs from full snapshots, prunes only the refreshed range for same-version partial results, and conservatively retains state across newer partial versions when no exact edit mapping is available. Default-collapsed state is applied only to newly discovered region IDs.

Both implementations use the existing API's immutable versioned folding snapshots and canonical UTF-8 Long coordinates. Their JVM tests cover multi-edit mapping, half-open insertion affinity, invalidated folds, partial-snapshot completeness, Long offsets, state pruning and version/document fences. Build/test status must be read from exact-head CI; source presence is not a passing result.


## Folding visibility and state ownership

The folding visibility adapter converts version-matched fold state into a bounded viewport row mapping. `FoldingVisibilityIndex` receives the unfolded `VisualLineIndex` and a byte-offset-to-logical-position resolver backed by the same document snapshot. It merges hidden logical-line intervals, hides every wrapped fragment after the fold-start line, maps inner/folded visual row indices in both directions, and exposes visible placeholder anchors at the final wrapped fragment of each fold's start line. A placeholder whose start line is hidden by a collapsed ancestor is omitted.

`FoldingCommandController` owns immutable state transitions for fold/unfold/toggle, recursive commands, all-fold commands and reveal-at-offset, with a monotonic generation and version fencing. `FoldingStateCodec` and `FoldingPersistenceAdapter` persist stable known IDs separately from collapsed IDs, preserving explicit expansion across sessions and preventing partial provider results from pruning out-of-scope state.

The mapping follows the checked-in legacy `FoldingModel` / `FoldedLayout` behavior but uses the current API's UTF-8 byte ranges, Long logical lines and Compose visual-line index. Placeholder paint geometry and gutter/selection/accessibility integration remain explicit follow-up owners; the index does not mutate or re-layout the underlying `EditorLayoutSnapshot`.


Viewport edge handling is explicit: if every row in the current viewport belongs to a collapsed body whose fold start is outside the viewport, the visibility index reports zero visible rows and no placeholder anchor. It returns no visible-row index for hidden rows without a preceding visible row. Partial provider snapshots do not invalidate retained out-of-scope user collapse IDs.


The byte-offset-to-logical-position resolver is itself fenced by DocumentId and DocumentVersion. A layout cannot be combined with a coordinate resolver sampled from another document revision.
