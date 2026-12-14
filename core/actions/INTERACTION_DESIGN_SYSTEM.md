# ZeroStudio Core Actions — Interaction Design System

> Scope: `:core:actions`, `:core:actions:core`, `:core:actions:compose`, Android/Compose navigation hosts and all Action surfaces.
> Design language: **Precision Tooling** — professional, precise, stable and low-distraction.
> This document is the interaction contract. A component is not complete merely because its static appearance exists.

## 1. Design principles

- Material 3 is the visual and behavioral baseline. Prefer `MaterialTheme.colorScheme`, `typography`, `shapes`, Material 3 components and their native semantics.
- Density target is IDE-oriented (reference 6/10); visual variance is restrained (3/10); motion intensity is restrained (4/10).
- Every effective interaction has a semantic visual response. Haptics are semantic and policy-controlled, never a blanket response to every click.
- State is explicit: default, pressed, focused, hovered, selected, disabled, loading, success, error and (where applicable) indeterminate/progressing.
- Definitions remain immutable. Interaction state is derived from resolved Action snapshots and host-owned state, not written back into ActionDefinition.
- A Renderer never evaluates business handlers or owns Project/Editor task lifetimes.
- Do not add decorative gradients, neon glow, arbitrary high-saturation accents, perpetual animation or exaggerated bounce.

## 2. Color and state layers

Use Material 3 semantic ColorScheme roles. Do not hard-code per-component colors when a semantic token exists.

| Token | Role |
|---|---|
| Primary / OnPrimary | Primary operation and its content |
| Secondary / OnSecondary | Secondary operation |
| Tertiary / OnTertiary | Rare specialized emphasis |
| Surface / OnSurface | Base surfaces and primary content |
| SurfaceContainer* | Toolbars, menus, grouped surfaces and panels |
| OnSurfaceVariant | Supporting content and secondary icons |
| Outline / OutlineVariant | Boundaries and separators |
| Error / OnError | Error and destructive feedback |

State layer contract:
- Hover: low-emphasis state layer.
- Focus: visible focus indication with correct focus order.
- Pressed: Material state layer/ripple; optional restrained scale response.
- Selected/checked: persistent, semantic selected treatment.
- Disabled: reduced emphasis and disabled semantics; no click or haptic.
- Loading: local progress without changing measured control dimensions.
- Success/Error: only when operation result semantics warrant it; text/icon/semantics must supplement color.

Never encode state by color alone.

## 3. Typography and layout

Use Material 3 Typography roles:
- Display: large page-level surfaces only.
- Headline: page and major section headings.
- Title: component/group titles.
- Body: descriptions and ordinary content.
- Label: buttons, tabs, compact controls and metadata.

Rules:
- Buttons use `labelLarge` or `labelMedium`; list titles use `titleMedium`; supporting text uses `bodySmall`.
- Respect system font scaling; do not clip text with fixed-height containers.
- Text overflow must be deliberate and consistent with the surface.
- Layout must adapt to compact/touch/expanded windows, landscape, split-screen, foldables, desktop-like pointer input and IME insets.
- Interactive targets are at least 48dp even when the visual icon is 20–24dp.
- Keep primary and secondary hit regions distinct; do not create nested click targets that dispatch twice.
- Toolbar ordering is stable; primary actions remain visible and secondary actions move to overflow/palette according to explicit priority.

## 4. Component contracts

### 4.1 Buttons and toolbar actions
Applies to ActionButton, ActionIconButton, FAB, segmented buttons and toolbar commands.

States: default, pressed, focused, hovered, disabled, loading, success and error.
- Press feedback reference: 80–120ms; release 120–180ms.
- Optional pressed scale is restrained (reference 0.98); use Material ripple/indication and do not stack duplicate indications.
- Loading preserves size and prevents repeated submission.
- Success and error are tied to the operation result, not merely a click.
- Ordinary click haptic is optional; important confirmation uses Confirm; failure uses Reject.
- Disabled actions and duplicate submissions produce no haptic.

### 4.2 Icon buttons
- Icon artwork normally 20–24dp; hit target at least 48dp.
- Require a meaningful contentDescription. Tooltip supplements but never replaces accessibility semantics.
- Selected/toggle state must be explicit.
- ToggleOn/ToggleOff only when the underlying state actually changes.

### 4.3 Action list items
- Entire primary row meets 48dp minimum touch target.
- Main and trailing actions have independent hit regions.
- Long press is enabled only when a real context operation exists.
- Selected, disabled and error states are semantic, not color-only.
- No duplicate dispatch from nested Surface/Row/IconButton click handlers.

### 4.4 Checkbox, switch, radio and tri-state controls
- State changes are immediate and host/domain state remains authoritative.
- ToggleOn/ToggleOff only on actual transitions.
- Radio uses SegmentTick; tri-state haptic follows the actual transition.
- Disabled controls never trigger haptics.

### 4.5 Tabs and navigation
- Selected indicator is clear and content does not flash during navigation.
- Tab transition is at most 250ms; no excessive elastic/liquid motion.
- Re-selecting the active tab does not emit a duplicate selection event or haptic.
- Discrete selection may use SegmentTick. A swipe must not emit per-frame haptics.
- Navigation state belongs to the navigation host, not the visual tab component.

### 4.6 Menus, dropdowns and context menus
- Material 3 surfaces, anchored to the invoking control/target.
- Short fade and restrained scale; closing animation must not block the next interaction.
- Menu rows satisfy touch target and keyboard focus requirements.
- Context menu opening may use ContextClick; long-press opening may use LongPress.
- Menu dismissal normally has no haptic.
- Nested menus must have bounded depth, deterministic Back/Escape behavior and no focus trap.

### 4.7 Dialogs and bottom sheets
- Explicit title/content/primary/cancel hierarchy.
- Confirm haptic occurs when a consequential operation is confirmed, not when the dialog opens.
- Bottom sheet drag, dismissal, state restoration and predictive Back must be coherent.
- A close animation must never execute the underlying business action a second time.
- Host owns sheet/dialog state and lifecycle when the surface must survive recomposition or navigation.

### 4.8 Slider and segmented controls
- Continuous slider motion emits no per-frame haptics.
- Discrete ticks may use SegmentTick; frequent ticks must be rate-limited.
- Do not repeatedly vibrate at min/max boundaries.
- Displayed value, domain value and accessibility range/value description remain synchronized.
- Segmented selection uses a short transition; selecting the same segment is a no-op.

### 4.9 Drag, reorder and gesture
- Drag start occurs only after the platform/system gesture threshold; then use GestureThresholdActivate where supported.
- Dragged content remains visible/elevated; original position has a stable placeholder.
- Pointer movement updates presentation only; do not execute business actions on every pointer event.
- Reorder boundary crossing may use low-frequency SegmentTick; auto-scroll never vibrates continuously.
- Drop success may use Confirm or GestureEnd; invalid drop may use Reject; cancelled drag restores the prior state.
- No transparent/missing preview, runaway reorder, jumpy auto-scroll or repeated execution.

### 4.10 Asynchronous actions
Canonical lifecycle: `Idle → Pending → Success | Error | Cancelled`.
- Pending displays local progress, preserves dimensions and rejects duplicate submissions.
- Success/Error are emitted once per completed operation.
- Cancellation restores interactivity without being misreported as failure.
- Progress updates have no haptic.
- Retry does not replay a completion haptic automatically.

## 5. Haptic policy

Haptics are a presentation policy, not business logic. The semantic event is selected by the action/interaction boundary; the Compose host maps it to Android Compose HapticFeedbackType.

| Semantic event | Feedback |
|---|---|
| Confirmed operation | Confirm |
| Rejected operation | Reject |
| Toggle on/off | ToggleOn / ToggleOff |
| Long press | LongPress |
| Context menu opened | ContextClick |
| Gesture threshold crossed | GestureThresholdActivate |
| Gesture ended | GestureEnd |
| Tab/radio/discrete selection | SegmentTick |
| High-frequency discrete slider tick | SegmentFrequentTick, rate-limited |

Required policy:
1. A user setting can disable ZeroStudio-originated haptics.
2. Respect platform/system haptic settings and platform capability; unsupported devices silently degrade.
3. Trigger only on semantic state transitions; repeated assignment is not a transition.
4. Avoid duplicate feedback between Material component defaults, Action component and operation result.
5. No haptics for disabled controls, progress updates, scroll frames, pointer frames, loading duplicates or ordinary cancellation.
6. Never block the main thread for haptic feedback.
7. Keep Android-specific feedback in the Compose/Android boundary; Core remains JVM-only.

Planned implementation boundary:
- `core/actions/compose/.../haptics/ActionHapticType.kt`
- `ActionHapticPolicy.kt`
- `ActionHapticDefaults.kt`
- `ActionHapticSettings.kt`
- `ActionHapticFeedback.kt`
- `ActionHapticController.kt` (only if rate limiting/state transition ownership cannot be expressed by the policy facade)
Do not add these as empty shells; each type must have a real consumer and deterministic behavior.

## 6. Motion system

- Prefer Material 3 motion scheme and shared `ActionMotionTokens`; do not introduce a second independent duration table.
- Reference ranges: Instant 0–80ms; Short 100–180ms; Medium 180–250ms; Long 250–350ms; drag follows pointer.
- Use alpha/scale/translation where appropriate. Never animate hit-target coordinates independently of the component.
- Spring damping should avoid overshoot; no long rebound or infinite decorative loop.
- Animations must be interruptible and honor system animator/reduced-motion settings.
- The existing `ActionPresentationTokens.motion` and `ActionTheme` reducedMotion local are the starting point. Audit propagation from system settings and host override before adding new tokens.
- Reduced motion removes nonessential movement while preserving state communication and interaction affordances.

## 7. Accessibility and input

Mandatory:
- TalkBack semantics, meaningful labels, role, selected/checked/disabled/progress state.
- Keyboard and D-pad navigation, deterministic focus traversal and focus restoration.
- Switch Access compatibility.
- 48dp minimum touch target.
- System font scale, high contrast and Light/Dark/Dynamic Color.
- Mouse hover, right-click/context menu, keyboard shortcuts and touch input.
- Reduced motion and haptic-disabled modes remain fully functional.
- No visual-only state; no tooltip-only accessible name.
- Dialog/sheet focus entry, focus containment, dismissal and return focus are defined.
- Predictive Back and Escape/Backspace behavior must not conflict with editor text input.

## 8. Responsive behavior

Renderer and Host must explicitly support:
- Compact phone portrait and landscape.
- Medium tablet and expanded tablet.
- Foldable posture/window changes.
- Split-screen and freeform/multi-window.
- Hardware keyboard and pointer.
- IME-visible and IME-hidden states.
- Large font scale and high contrast.
- RTL layout and locale-dependent labels.
- Reduced motion, no haptic hardware and user-disabled haptics.

Window policy chooses modal/dismissible/permanent navigation presentation; the component must not infer window class from hard-coded pixel thresholds.

## 9. Acceptance contract

For every interactive component, the future test plan must cover:
- Visual states: default/pressed/focused/hovered/disabled/selected/loading/success/error where applicable.
- Light/Dark/Dynamic Color, font scale, RTL, compact/expanded windows and high contrast.
- Haptic enabled/disabled/unsupported, exactly-once transition, no duplicate feedback and no per-frame feedback.
- Hit regions, nested click behavior, keyboard focus, TalkBack semantics and action result consistency.
- Gesture threshold, cancellation, interruption, drag preview and lifecycle disposal.
- Recomposition/performance and no layout-size jump during loading.

Performance claims require profiler/benchmark evidence. This design document does not itself claim implementation or test completion.

## 10. Prohibited patterns

- Blanket haptic on every click.
- Per-frame haptic during scroll/drag/animation.
- Hard-coded arbitrary colors where Material 3 roles exist.
- Color as the sole state signal.
- Touch target below 48dp.
- Inaccessible icon-only controls.
- Nested click targets that double-dispatch.
- Loading controls that resize or accept duplicate submits.
- Unbounded animation, exaggerated bounce or decorative glow.
- Composables that execute handlers or own long-lived business tasks.
- Compatibility facades that preserve the old ActionItem/ActionData model.
- Demo-only components, fake data, TODO stubs or placeholder behavior in production surfaces.
