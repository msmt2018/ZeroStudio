# Floating Selection Toolbar — Production Design and Integration Contract

## 1. Scope

The Floating Selection Toolbar is the editor's selection-scoped Action presentation. It is not a second action system and it does not own command execution.

It reuses the existing Actions Core, Compose Renderer, EditorActionRuntime, EditorActionSessionHandle and EditorActionSurfaceHost. The canonical tree remains `EditorActionTrees.selectionToolbar`.

The current built-in selection actions are Copy, Cut and Paste. Comment, Format, Rename and Extract Variable must not be displayed until their real providers, gateways, capabilities and tests exist.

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

The toolbar dispatches the resolved Action through `ComposeActionHostScope.invoke`; it never calls an ActionHandler or gateway directly.

## 3. Data and freshness contract

The renderer publishes `EditorSelectionAnchorSnapshot` through the session-owned `EditorSelectionAnchorState`.

The snapshot binds geometry to editor session ID, ActionContext ID/revision, a monotonic geometry revision, document ID/version, directional primary-selection UTF-8 byte endpoints and visible root-local pixel bounds. The geometry revision orders scroll/layout updates within one unchanged ActionContext, so a delayed older layout callback cannot overwrite a newer position. It contains no selected text, document snapshot, EditorSession, View, Activity or LayoutCoordinates.

The host accepts an anchor only when all identities, revisions, document versions and directional endpoints exactly match the current ActionContext. A collapsed selection is hidden. An older context revision cannot replace a newer anchor for the same editor session; within one context revision, an older geometry revision is also rejected. The publisher retains the last accepted freshness fence even when a collapsed selection clears the visible anchor, preventing a delayed old layout callback from resurrecting it.

## 4. Coordinate contract

`boundsInRoot` and `viewportBounds` use the same root-local pixel coordinate space.

`EditorSelectionAnchorGeometryMapper` reuses `EditorLayoutGeometryMapper` and exact grapheme-safe caret stops to union the measured selection fragments, then translates that union by the viewport's root-local origin. It rejects both document-ID and document-version mismatches and returns null for collapsed or unmeasurable ranges.

The renderer must derive geometry from its authoritative text layout, include wrapped/multi-line fragments, convert local coordinates exactly once, account for gutters/content padding, and publish updates after selection-handle movement, text edits, font/line-height changes, scrolling, viewport resize, folding and zoom. It must publish null when the selection is collapsed or has no visible intersection.

## 5. Placement algorithm

`FloatingSelectionToolbarPositioner.calculate` is deterministic and independent of Android Views:

1. Reject invalid/empty geometry, an unmeasured toolbar or a selection fully outside the viewport.
2. Intersect the selection bounds with the viewport.
3. Horizontally center the toolbar over the visible selection and clamp it to the viewport edge inset.
4. Prefer the area above the selection.
5. Fall below when the upper side is insufficient and the lower side fits.
6. If neither side fits, choose the side with more available space and clamp into the viewport.
7. Return an absolute root-local pixel offset and ABOVE, BELOW or CLAMPED placement.

The default gap and edge inset are 8 dp converted at the active density. `SubcomposeLayout` measures the toolbar and editor content in one pass, avoiding an initial frame at the origin. The overlay is clipped to the editor viewport.

## 6. Presentation

The renderer uses Material 3 Expressive `HorizontalFloatingToolbar`:

- up to four compact inline icon actions, with remaining actions in a Material 3 overflow menu;
- existing 48 dp minimum touch targets;
- accessible labels from ActionDefinition;
- host-resolved icons through `ActionIconContent`;
- ActionState-controlled visibility, enabled and busy/progress behavior;
- Material 3 theme colors and surface elevation.

No new Action execution state, selection text cache, editor focus owner or task owner is created.

## 7. Lifecycle

| Condition | Behavior |
|---|---|
| No selection / collapsed primary selection | Hidden |
| Anchor/context/document/endpoint mismatch | Hidden |
| Editor Action Host Loading / Failed / Detached | Hidden; editor content remains composed |
| Selection partially outside viewport | Position against visible intersection |
| Selection completely outside viewport | Hidden |
| Scroll or layout change | Renderer publishes new geometry; position recalculates |
| Action disabled or busy | Existing ActionState controls the icon button |
| Action dispatch rejected | Host receives ActionDispatchResult; no local success is fabricated |
| Async action | Existing ActionTaskOwner retains task ownership |

The geometry stream should be updated atomically with the editor's authoritative selection/context publication where possible. Each renderer layout/scroll publication must advance its geometry revision. If the streams publish at different times, the toolbar remains hidden until revisions and endpoints agree.

## 8. Implementation files

- Compose: `FloatingSelectionToolbarPositioner.kt`, `FloatingSelectionToolbarTemplate.kt`, `ActionSelectionToolbar.kt`, `ActionToolbar.kt`.
- Editor binding: `EditorFloatingSelectionToolbar.kt`, `EditorSelectionAnchorState`, `EditorActionSurfaceHost.kt`.
- Geometry: `EditorSelectionAnchorGeometryMapper.kt` in Editor Presentation.
- Tests: `FloatingSelectionToolbarTemplateTest.kt`, `ActionTemplateCatalogTest.kt`, `EditorSelectionAnchorSnapshotTest.kt`, `EditorSelectionAnchorGeometryMapperTest.kt`.

## 9. Remaining live-editor integration gate

The native Compose editor input/layout/rendering host is still transitional/incomplete. The toolbar binding consumes renderer-published geometry; it does not invent coordinates from byte offsets or use the deprecated `editor/impl` runtime.

To complete end-to-end editor wiring, the real editor owner must call the geometry mapper with its current `EditorLayoutSnapshot`, primary selection `TextRange`, matching `DocumentVersion` and viewport root origin, then publish the result through `EditorSelectionAnchorState` on selection, scroll and layout changes. Until that producer is mounted by the real editor owner, the toolbar renderer, geometry mapper and Action Host binding are implemented, but automatic display in the live editor is not accepted.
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
- [ ] Root-local coordinate conversion on phone, tablet, split-screen and landscape.
- [ ] Multi-line and soft-wrapped selection bounds from the actual text layout.
- [ ] Position refresh on drag handles, vertical/horizontal scroll, font metrics and viewport resize.
- [ ] Toolbar does not cover the selection when a valid side is available.
- [ ] Copy/Cut/Paste state comes from real providers.
- [ ] Dispatch remains through ComposeActionHost and ActionDispatcher.
- [ ] Host-resolved icon rendering and TalkBack labels.
- [ ] Light/dark/dynamic color and font scaling.
- [ ] Compose renderer and Editor Core exact-head validation.
- [ ] Device-level interaction and accessibility verification.

Source presence, template catalog registration and compilation are separate from device acceptance. No phase is complete until its exact-head CI and runtime gates pass.
