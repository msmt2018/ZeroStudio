# Floating Selection Toolbar — Production Design and Integration Contract

## 1. Scope

The Floating Selection Toolbar is the editor's selection-scoped Action presentation. It is not a second action system and it does not own command execution.

It reuses:

- `:core:actions:core` Action definitions, providers, immutable Action trees, resolved snapshots and dispatcher.
- `:core:actions:compose` Compose Action Host, ActionSelectionToolbar, icon resolver contract and Material 3 renderer.
- `:editor-core:editor-runtime` EditorActionRuntime, EditorActionSessionHandle and versioned ActionContext.
- `:editor-core:editor-core` EditorActionSurfaceHost and the editor-facing floating toolbar binding.

The existing `EditorActionTrees.selectionToolbar` remains the canonical tree. Its current built-in actions are Copy, Cut and Paste. Comment, Format, Rename and Extract Variable must not be displayed until their real providers, gateways, capabilities and tests exist.

## 2. Ownership

| Concern | Owner |
|---|---|
| Action identity, visibility, enabled/busy state | Core Action Provider / Dispatcher |
| Action tree and ordering | `EditorActionTrees.selectionToolbar` |
| Session/context freshness | `EditorActionRuntime` and `EditorActionSessionHandle` |
| Selection geometry | Active editor layout/renderer |
| Toolbar measurement and placement | `FloatingSelectionToolbarPositioner` + template |
| Material 3 rendering and accessibility | Compose renderer |
| Icon resources | Host `ActionIconContent` |
| Task lifecycle and terminal feedback | Existing ActionTaskOwner / Action Runtime |
| Scroll, selection and layout subscriptions | Editor renderer / editor host |

The toolbar must never call an ActionHandler or gateway directly. It dispatches the resolved Action through `ComposeActionHostScope.invoke`.

## 3. Data contract

The editor renderer publishes `EditorSelectionAnchorSnapshot` through a host-owned `StateFlow`.

The snapshot binds geometry to:

- stable editor session ID;
- ActionContext ID and revision;
- document ID and document version;
- directional primary-selection anchor and active UTF-8 byte offsets;
- visible selection bounds in root-local pixels.

The toolbar accepts the anchor only when all identities, revisions, document versions and directional endpoints exactly match the current ActionContext. A collapsed selection is never shown. This closes the race where an old layout callback arrives after a newer selection or document update.

The snapshot contains no selected text, document snapshot, EditorSession, View, Activity, LayoutCoordinates or other UI object.

## 4. Coordinate contract

`boundsInRoot` and `viewportBounds` are both expressed in the same root-local pixel coordinate space.

The active `:editor-core:editor-presentation` module now provides `EditorSelectionAnchorGeometryMapper`. It reuses `EditorLayoutGeometryMapper` and exact grapheme-safe caret stops to union the measured selection fragments, then translates that union by the viewport's root-local origin. It rejects a layout/document version mismatch and returns null for collapsed or unmeasurable ranges.

The renderer must:

1. derive visual selection bounds from its authoritative text layout, not estimate them from character count;
2. include visual wrapping and multi-line selection fragments;
3. convert local text-layout coordinates into the floating-toolbar root coordinate system exactly once;
4. account for editor content padding and text gutters;
5. publish updated bounds after selection-handle movement, text edits, font/line-height changes, horizontal or vertical scrolling, viewport resize, folding and zoom;
6. publish null when the primary selection is collapsed, removed or has no visible intersection with the viewport.

For multi-line selections, the anchor rectangle is the union of the visible selection fragments. The toolbar positioner intersects that rectangle with the viewport before placement. The anchor must not be reported in screen coordinates while the viewport is reported in local coordinates.

## 5. Placement algorithm

`FloatingSelectionToolbarPositioner.calculate` is deterministic and independent of Android Views:

1. Reject invalid/empty geometry, an unmeasured toolbar or a selection fully outside the viewport.
2. Intersect the selection bounds with the viewport.
3. Horizontally center the toolbar over the visible selection and clamp it to the viewport's edge inset.
4. Prefer the area above the selection.
5. If the upper area cannot fit the toolbar, place it below when possible.
6. If neither side fits, choose the side with more available space and clamp the toolbar into the viewport.
7. Return an absolute root-local pixel offset and the chosen side (ABOVE, BELOW or CLAMPED).

The default gap and edge inset are 8 dp converted to pixels at the active density. The caller may tune these values without changing the algorithm.

The template uses `SubcomposeLayout` to measure the toolbar and place it in the same layout pass. This avoids an initial frame at the origin while waiting for an `onSizeChanged` callback.

## 6. Presentation

The `ActionFloatingToolbar` renderer uses Material 3 Expressive `HorizontalFloatingToolbar` rather than a hand-built generic popup. It promotes matching contextual recommendations and folds remaining selection actions into a controlled overflow menu.

- Compact icon-only Action buttons.
- 48 dp minimum touch targets through the existing ActionIconButton.
- Accessible action labels from ActionDefinition.
- Host-resolved icons through `ActionIconContent`.
- Existing ActionState controls visibility, enabled state and busy/progress feedback.
- The toolbar is drawn above editor content and remains clipped to the editor host's viewport.
- The host provides the root-local viewport after applying editor/system insets.
- Light/dark/dynamic Material 3 color behavior comes from the current Material theme.

No extra action execution state, selection text cache, editor focus owner or task owner is created.

## 7. Lifecycle and stale-state behavior

| Condition | Behavior |
|---|---|
| No selection / collapsed primary selection | Hidden |
| Anchor does not match context ID/revision | Hidden |
| Document ID/version mismatch | Hidden |
| Directional byte endpoints mismatch | Hidden |
| Editor Action Host Loading / Failed / Detached | Hidden; editor content remains composed |
| Selection partially outside viewport | Position against visible intersection |
| Selection completely outside viewport | Hidden |
| Scroll or layout change | Renderer publishes new geometry; position recalculates |
| Action becomes disabled or busy | Existing ActionState controls the icon button |
| Action dispatch rejected | Host receives ActionDispatchResult; no local success is fabricated |
| Action executes asynchronously | Existing ActionTaskOwner and Action Runtime retain task ownership |

The selection geometry stream must be updated atomically with the editor's authoritative selection/context publication where possible. If the two streams publish at different times, the exact revision and endpoint comparison intentionally hides the toolbar until they agree.

## 8. Current implementation files

### Compose renderer

- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/FloatingSelectionToolbarPositioner.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/FloatingSelectionToolbarTemplate.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionSelectionToolbar.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionFloatingToolbar.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/recommendation/rememberActionRecommendations.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionToolbar.kt`

### Editor binding

- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorFloatingSelectionToolbar.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorSelectionAnchorGeometryMapper.kt`
- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionSurfaceHost.kt`

### Tests

- `core/actions/compose/src/androidTest/kotlin/com/zerostudio/idea/actions/compose/templates/menu/FloatingSelectionToolbarTemplateTest.kt`
- `core/actions/compose/src/androidTest/kotlin/com/zerostudio/idea/actions/compose/catalog/ActionTemplateCatalogTest.kt`
- `editor-core/editor-core/src/test/kotlin/com/zerostudio/idea/editorcore/actions/EditorSelectionAnchorSnapshotTest.kt`
- `editor-core/editor-presentation/src/test/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorSelectionAnchorGeometryMapperTest.kt`

## 9. Remaining editor-renderer integration gate

The active `:editor-core:editor-presentation` module now provides `EditorSelectionAnchorGeometryMapper`. It reuses `EditorLayoutGeometryMapper` and exact grapheme-safe caret stops to union the measured selection fragments, rejects layout/document version mismatches, and translates the result by the viewport's root-local origin. `EditorSelectionAnchorState` publishes context-fenced snapshots and rejects an older context revision replacing a newer anchor.

The current editor architecture still records the native Compose input/layout/rendering host as transitional/incomplete. The toolbar binding therefore consumes renderer-published geometry; it does not invent coordinates from byte offsets or use the deprecated `editor/impl` runtime. To complete end-to-end editor wiring, the real editor owner must call the geometry mapper with its current `EditorLayoutSnapshot`, primary selection `TextRange`, matching `DocumentVersion`, and viewport root origin, then publish the result through `EditorSelectionAnchorState` on selection, scroll and layout changes. Until that producer is mounted by the real editor owner, the toolbar renderer, geometry mapper and Action Host binding are implemented, but automatic display in the live editor is not accepted.

## 10. Acceptance gates

- [ ] Exact session/context/document/selection fencing.
- [ ] Above/below/clamped placement and fully offscreen rejection.
- [ ] Root-local coordinate conversion verified on phone, tablet, split-screen and landscape.
- [ ] Multi-line and soft-wrapped selection bounds supplied by the actual text layout.
- [ ] Position refresh on drag handles, vertical/horizontal scroll, font metrics and viewport resize.
- [ ] Toolbar never covers the selection when a valid side is available.
- [ ] Copy/Cut/Paste visibility and enabled state come from real providers.
- [ ] Action dispatch remains through ComposeActionHost and ActionDispatcher.
- [ ] Host-resolved icon rendering and TalkBack labels.
- [ ] Light/dark/dynamic color and font scaling.
- [ ] Compose renderer unit/instrumentation source compilation.
- [ ] Editor Runtime and Editor Core exact-head validation.
- [ ] Device-level interaction and accessibility verification.

Source presence, template catalog registration and compilation are separate from device acceptance. No phase is considered complete until its exact-head CI and runtime gates pass.
