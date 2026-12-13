# Android Widget Extension & Action Presentation Architecture

> Project: ZeroStudio  
> Scope: Android platform widgets, AndroidX/Material components, third-party View/Compose widgets, user-defined components, editor/dynamic renderer integration, and the unified Actions presentation surfaces.  
> Status: architecture and implementation plan. This document does **not** claim that the widget registry, widget designer, all menu variants, or third-party adapters are implemented. Implementation status is tracked in the source map and roadmap.  
> Primary UI: Jetpack Compose + Material 3; Android View interoperability remains an explicit renderer backend, not a second source of business metadata.

## 1. Architecture decision

Do not build one giant reflection-based renderer and do not put widget metadata into the Action execution Core. Use two adjacent but independent registries that share stable presentation identifiers and host services:

1. **Widget Catalog / Widget Runtime** describes what can be placed in an editor or dynamic UI: identity, category, supported renderer, property schema, layout capabilities, version/API constraints, defaults, icon key and provider ownership.
2. **Unified Actions** describes what a user can invoke: ActionDefinition, ActionState, ActionTreeSnapshot, Dispatcher, task ownership and result lifecycle. Actions may be attached to a widget as event bindings or editor commands, but widget properties are not Actions and widget instances are not Action nodes.

Both systems expose immutable snapshots and provider-scoped registration. The editor/design surface consumes the Widget Catalog; its property inspector consumes WidgetPropertySchema; runtime rendering resolves a WidgetDefinition to an allowlisted View or Compose factory. Action surfaces consume ActionTreeSnapshot and dispatch through the existing host-owned Actions runtime.

### 1.1 Dependency direction

```text
                   Feature / Plugin Providers
                     /                   \
                    v                     v
          Widget Catalog Core       Actions Core
          - WidgetDefinition        - ActionDefinition
          - Property Schema         - ActionRegistry
          - Layout capabilities     - ActionTreeSnapshot
          - Version constraints     - Dispatcher / Task
                    |                     |
                    v                     v
          Widget Runtime/Host       Actions Presentation
          - View factory            - Menu/Toolbar/Palette
          - Compose renderer        - Sheet/Context/Rail
          - Property codecs         - Status/Progress feedback
                    \                     /
                     \                   /
                      Editor / Dynamic UI Host
                      - canvas + inspector
                      - preview + runtime
                      - action bindings
```

**Hard dependency rules**

- Widget Core is pure Kotlin and must not depend on Android View, Compose Runtime, Material3, Activity, Context, Drawable or third-party UI libraries.
- Actions Core remains independent of Widget Core. A separate integration layer may associate Widget IDs with Action IDs and event bindings.
- Widget Compose renderer depends on Widget Core plus Compose/Material3; Android View renderer depends on Widget Core plus Android SDK/AndroidX.
- Third-party adapters depend on their library and the Widget extension API. Core never adds a hard dependency on Lottie, Coil, Glide, Media3, MPAndroidChart, SmartRefreshLayout or similar optional libraries.
- A Compose component is rendered through an explicit composable provider. It is not instantiated by trying to reflectively call a composable function from a class-name string.
- View and Compose instances, Context, Activity, Fragment, View, Painter, Drawable, player/controller objects and mutable state never enter serializable WidgetDefinition or project documents.

## 2. Full widget coverage model

"All known Android controls" is an extensible catalog target, not a promise that every third-party library/version can be loaded automatically. Android platform APIs and third-party libraries evolve independently. Every catalog entry must declare its source, supported version/API range, renderer backend, capabilities and validation state. Unknown controls remain discoverable as metadata only until an approved provider supplies a runtime factory.

### 2.1 Android framework Views

Catalog the platform View and ViewGroup families, including (not limited to):

| Family | Representative controls | Metadata and runtime concerns |
|---|---|---|
| Text and display | TextView, CheckedTextView, DigitalClock, Chronometer | text, appearance, typography, gravity, autosize, accessibility |
| Buttons and selection | Button, ImageButton, ToggleButton, CheckBox, RadioButton, RadioGroup, Switch, SwitchCompat where supplied by AndroidX | checked state, group constraints, click/change event contracts |
| Text input | EditText, AutoCompleteTextView, MultiAutoCompleteTextView | inputType, IME options, filters, validation, selection and secure-input policy |
| Images and media | ImageView, VideoView, TextureView, SurfaceView | resource/URI model, scale type, lifecycle, surface ownership and permission boundaries |
| Progress and range | ProgressBar, SeekBar, RatingBar | determinate/indeterminate semantics, range constraints and accessibility |
| Containers | View, ViewGroup, FrameLayout, LinearLayout, RelativeLayout, GridLayout, ScrollView, HorizontalScrollView | child ownership, clipping, scrolling, nested measurement and child ordering |
| Adapter/recycling | ListView, GridView, Spinner, ExpandableListView | adapter/data-source contract, stable item identity, virtualization and recycling |
| Platform special | WebView, CalendarView, DatePicker, TimePicker, SearchView, DrawerLayout (AndroidX), FragmentContainerView | process/network security, lifecycle, saved state and host integration |

The framework catalog must distinguish the class API from XML styleable metadata. Runtime reflection over public methods does not reconstruct the complete XML attribute contract, theme defaults, resource formats or API-level availability.

### 2.2 AndroidX, Material and adaptive components

Use independent provider artifacts / feature modules grouped by library family:

- AndroidX Core/AppCompat: AppCompat widgets, Toolbar, ActionMenuView, SwitchCompat, AppCompatEditText and resource/theme compatibility.
- RecyclerView: RecyclerView, ListAdapter/AsyncListDiffer integration metadata, LayoutManager choices, ItemDecoration and item factory contracts.
- ViewPager2: page adapter, orientation, offscreen policy and user-input policy.
- ConstraintLayout: ConstraintLayout container plus constraint-specific child layout parameters; constraints are not ordinary View properties.
- CoordinatorLayout / DrawerLayout / SlidingPaneLayout: behavior, anchor and nested-scroll capabilities.
- CardView: card shape/elevation/content padding, where Material Card is not selected.
- Material Components for Android: MaterialButton, MaterialCardView, Chip/ChipGroup, TextInputLayout, MaterialAutoCompleteTextView, MaterialToolbar, NavigationView, NavigationRailView, BottomNavigationView, TabLayout, BottomSheetBehavior and Snackbar.
- Compose Material3 / Foundation: Button variants, IconButton variants, FAB variants, menus, list items, text fields, selection controls, progress/feedback, dialogs, sheets, navigation components, lazy lists/grids, Surface and adaptive scaffolds.
- Material3 Adaptive: use adaptive navigation suite and list-detail/supporting-pane scaffolds when the editor window and posture require responsive navigation/panes; do not hand-code breakpoint-only replacements when the official adaptive primitives meet the interaction contract.

Each family is an optional provider module. A project that does not use a library must not pull its artifact into Widget Core or the base renderer.

### 2.3 Third-party components

Use a provider/adapter bridge; do not treat every library as a framework widget. Examples of adapter families:

| Third-party family | Example component | Adapter boundary |
|---|---|---|
| Animation | LottieAnimationView / Compose Lottie | animation source reference, playback policy and lifecycle; animation runtime stays in adapter |
| Image loading | Coil AsyncImage / Glide integration | model/cache/placeholder/error request schema; loader instance and request execution stay host-owned |
| Charts | MPAndroidChart chart Views and Compose chart libraries | chart type, series/data references, axes, formatting and interaction schema; data set and renderer are adapter-owned |
| Refresh | SmartRefreshLayout and Compose pull-to-refresh | refresh/load-more intents, thresholds and nested-scroll policy |
| Video | AndroidX Media3 PlayerView and Compose player surfaces | media reference, playback configuration and controller policy; Player/ExoPlayer lifetime stays with host |
| Maps / Web | Maps SDK views, WebView wrappers | API key, origin/domain policy, permission/network policy and lifecycle must be declared; never execute arbitrary HTML/JS from a widget property |

Library names above are examples of adapter categories, not dependencies approved for the base application. Select an adapter only after license, maintenance, minimum SDK, binary size, transitive dependencies, Compose/View support, accessibility, security and performance review.

### 2.4 User-defined components

Support two explicit extension kinds:

- **Custom View provider:** a trusted application/plugin module registers a View factory and a typed property/event bridge for a View or ViewGroup class.
- **Custom Compose provider:** a trusted module registers a composable renderer function through a typed interface and declares its property schema. It must not be discovered by reflective invocation of arbitrary Kotlin functions.

A plugin may publish a catalog descriptor without an installed runtime implementation. The editor should show it as unavailable/metadata-only and explain the missing provider/version rather than attempting unsafe class loading.

## 3. Pure-data widget model

The following is the target contract family. Names are canonical design names; they are not yet implemented source declarations.

### 3.1 WidgetDefinition

```kotlin
data class WidgetDefinition(
    val id: WidgetId,
    val qualifiedName: String,
    val displayName: LocalizedText,
    val category: WidgetCategory,
    val providerId: WidgetProviderId,
    val rendererKinds: Set<WidgetRendererKind>,
    val iconKey: IconKey,
    val defaultProperties: Map<WidgetPropertyId, WidgetValue>,
    val propertySchemaVersion: Int,
    val capabilities: Set<WidgetCapability>,
    val constraints: WidgetCompatibility,
    val childPolicy: WidgetChildPolicy,
    val documentation: WidgetDocumentationRef?,
)
```

Required invariants:

- `id` is a stable namespaced identifier independent of the JVM class name, e.g. `android.widget.text-view`, `androidx.recyclerview.recycler-view`, `material.button`, `plugin.vendor.chart`.
- `qualifiedName` records the implementation class when a View exists; Compose-only definitions may use a stable renderer/provider qualified name, not a fake View class.
- `providerId` and `rendererKinds` identify who can instantiate it and where.
- Default properties must be typed immutable values and validated against the schema at registration time.
- Category is a taxonomy/display field, not a substitute for renderer, capability or trust checks.
- Compatibility records min/max Android API, dependency coordinates/version range, Compose compiler/runtime compatibility where applicable, and optional feature availability.
- Widget Definition contains no live instance, callback, Context, resource integer, arbitrary Class object or serialized executable code.

### 3.2 WidgetPropertySchema

A property schema is a versioned, typed descriptor, not a list of reflected setter names.

```kotlin
data class WidgetPropertySchema(
    val id: WidgetPropertyId,
    val label: LocalizedText,
    val valueType: WidgetValueType,
    val defaultValue: WidgetValue?,
    val required: Boolean,
    val mutability: WidgetPropertyMutability,
    val editor: PropertyEditorHint,
    val constraints: WidgetPropertyConstraints,
    val visibility: PropertyVisibilityRule?,
    val binding: WidgetPropertyBinding?,
    val documentation: WidgetDocumentationRef?,
)
```

Value types must cover at least:

- String / multiline text / localized text
- Boolean
- Integer / Long / Float / Double with finite/range/step constraints
- Enum with stable serialized values and localized labels
- Color token / literal color (with alpha and color-space policy)
- Dimension (dp, sp, px only when explicitly required) and dimension resource reference
- Resource reference (drawable, mipmap, string, color, font, style, layout) using symbolic package/type/name rather than runtime integer IDs
- URI/media reference with scheme and origin policy
- Text style / typography token
- Insets, padding, margin and gravity/alignment
- Collection and typed object values with schema version
- Widget reference, Action reference and event-binding reference
- Data binding expression only through a restricted typed expression model; never arbitrary Kotlin/Java/JS snippets in project files.

Property editor hints include text field, multiline editor, number field, slider, switch, checkbox, radio group, dropdown, color picker, resource picker, dimension editor, typography editor, URI picker, collection editor, nested object editor and custom editor provider key.

### 3.3 Layout parameters are a separate schema

Do not flatten parent-specific LayoutParams into a child's ordinary attributes. Define a separate `WidgetLayoutSchema` selected by the parent container:

- FrameLayout: width/height, gravity, margins.
- LinearLayout: weight, gravity, margins, orientation-dependent constraints.
- ConstraintLayout: start/end/top/bottom/baseline links, margins, bias, chain style, dimension ratio, constrained width/height, circle constraints and guideline/barrier references.
- CoordinatorLayout: behavior provider key, anchor ID, gravity and inset-dodge policy.
- RecyclerView: span/group/layout-manager-specific item parameters.
- Compose layout: Modifier/parent-data contracts declared by the composable provider; do not serialize arbitrary Modifier lambdas.

A child is validated against the parent layout schema before preview or code generation. Unknown parent parameters are retained only as explicitly versioned extension data; they are not silently dropped.

### 3.4 Events, bindings and instance state

Separate these records:

- `WidgetEventSchema`: event ID, payload schema, delivery policy and accessibility meaning.
- `WidgetEventBinding`: event ID → ActionId / navigation intent / typed host command.
- `WidgetInstanceState`: transient runtime state (selection, scroll, playback position, loading) held by host state store, not in WidgetDefinition.
- `WidgetDocumentNode`: project-level node ID, WidgetId, property values, parent/children and layout values.
- `WidgetRendererState`: transient preview/runtime rendering diagnostics.

Event binding invokes Actions through the host ActionInvoker/Dispatcher. A Widget provider must never execute an Action handler directly from a View click listener.

## 4. Schema generation and discovery strategy

### 4.1 Preferred: build-time metadata generation + curated platform catalog

Do not scan every class on the device at runtime. The preferred pipeline is:

1. Maintain a versioned platform catalog for supported Android API levels and selected AndroidX/Material artifacts.
2. Use source annotations and KSP for first-party/custom provider declarations.
3. Use a Gradle catalog-generation task to merge curated platform metadata, provider-generated metadata and dependency descriptors into a deterministic registry index.
4. Generate Kotlin metadata constants / schema tables and a machine-readable JSON catalog for editor search, documentation and tests.
5. Add explicit curated overrides for XML attributes, theme defaults, resource formats, parent LayoutParams and API-specific behavior that cannot be inferred from method signatures.
6. Validate class existence, factory availability, schema references, default values and dependency/version constraints during build/test.

Reflection is allowed only as a constrained implementation aid after a trusted provider has been selected: resolve a registered factory or inspect a known public setter/constructor contract. It is not a global discovery mechanism and must never load a class named by an untrusted project document.

### 4.2 Why runtime reflection alone is insufficient

- Public setters do not fully describe XML styleable attributes, theme overlays, resource formats, parent LayoutParams, default style attributes or API-level behavior.
- Platform and dependency classpaths vary by compile SDK and installed optional artifacts.
- R8/shrinking can rename/remove classes and members unless rules are supplied; reflection creates brittle runtime coupling.
- Constructors can require themed Context, AttributeSet, parent, lifecycle owner, resources or library-specific initialization.
- Compose functions are not normal View constructors.
- Arbitrary class loading from imported project files is a code-execution and trust-boundary problem.

For XML-backed View creation, use a host-configured LayoutInflater/Factory2 or provider factory only inside a trusted Android renderer. Android's LayoutInflater is not thread-safe and runtime XML inflation depends on compiled resources; it is not a generic parser for arbitrary XML strings.

### 4.3 Property binding pipeline

```text
Editor property edit
   -> parse to WidgetValue
   -> schema validation + compatibility check
   -> immutable WidgetDocument revision
   -> renderer diff
   -> typed PropertyCodec
   -> provider-owned setter / Compose parameter projection
   -> diagnostics + semantics verification
```

Property codecs must be typed and deterministic. They handle conversion, validation, application and read-back where supported. Unknown properties are surfaced as diagnostics; no silent reflection-based best effort. Property application occurs on the renderer's required thread and is batched to avoid repeated layout passes.

### 4.4 Catalog registration and lifecycle

- Registry reads use immutable snapshots with monotonically increasing version.
- Provider registration is atomic and rejects duplicate WidgetId unless an explicit replace policy is supplied.
- Registration handles are generation-safe and idempotently closeable.
- Provider unload prevents new instances, disposes provider-owned instances/resources through host lifecycle, and marks persisted nodes unresolved rather than silently replacing their renderer.
- Optional feature modules register only after dependency installation/feature activation.
- A provider declares required permissions/capabilities; the host obtains user consent and validates again at instantiation.
- Provider version/schema migration is explicit and testable. Never mutate saved documents in place during catalog discovery.

## 5. Renderer backends and lifecycle

### 5.1 Android View renderer

A View renderer resolves a WidgetId to a registered factory, creates the View on the main thread with a host-provided themed Context, applies typed properties, installs event bindings and attaches it to the host container. It owns View measurement/layout, attach/detach, saved-state and disposal hooks.

Use AndroidView only where an existing View implementation is required or no equivalent Compose component exists. The Compose host owns the AndroidView lifecycle; the adapter must define update, reset/reuse and release behavior for reusable lazy content. SurfaceView/TextureView/WebView/player-backed widgets require specialized host policies and cannot be treated as ordinary leaf Views.

### 5.2 Compose renderer

A Compose provider exposes a typed `@Composable Render(props, modifier, events, state)` entry point. The runtime resolves a provider key and calls the registered function; no reflection. Properties are immutable inputs; event callbacks are host bridges; instance state is hoisted or stored in the host's state holder. Stable keys are mandatory in lazy containers.

Prefer native Compose implementations when available. Use AndroidView interop for missing SDK or third-party View components; do not wrap every platform widget merely to claim universal coverage. Compose semantics must expose labels, roles, state, ranges and actions for accessibility and UI tests.

### 5.3 Unsupported and failure states

A renderer must return typed outcomes: Rendered, UnsupportedBackend, MissingProvider, IncompatibleVersion, MissingPermission, InvalidProperties, InitializationFailure. The editor shows a deterministic placeholder with diagnostic details; it must not crash the entire canvas or substitute a different widget silently.

## 6. Property inspector and dynamic editor integration

Reuse the existing Forms/Settings rendering primitives as the property-inspector renderer, but do not hard-code a separate panel for each widget.

- Schema groups: General, Layout, Appearance, Typography, Behavior, Accessibility, Events, Advanced.
- Dynamic form fields are produced from PropertyEditorHint and WidgetValueType.
- Conditional visibility is evaluated from the current immutable property snapshot, not from arbitrary code.
- Validation errors are field-local and form-level; invalid properties cannot be committed to the document.
- Resource pickers resolve symbolic references using the current project/module namespace.
- Layout inspector switches schema when the selected node's parent container changes.
- Multi-selection shows common properties and supports mixed-value state; applying a value is a single document transaction.
- Undo/redo operates on document/property transactions, not on transient View setter calls.
- Preview and generated source use the same validated WidgetDocument model to avoid preview/code divergence.

## 7. Unified Actions menu and presentation surfaces

Actions remain a separate invocation system. All menu renderers consume the existing immutable ActionTreeSnapshot/ResolvedActionTreeNode and emit resolved Action intents. They must not rebuild ActionDefinitions from widgets or run handlers during composition.

### 7.1 Six primary surface families and implementation status

| Surface family | Canonical behavior | Current repository evidence | Planned completion work |
|---|---|---|---|
| Grouped / cascading dropdown | groups, separators, headers, nested levels, shortcuts, checkbox/radio state, dynamic groups | ActionMenuTemplateKind includes STANDARD/GROUPED/ICON_TEXT/CHECKBOX/RADIO/NESTED; GroupedMenu and NestedMenu exist | Add first-class submenu hover/keyboard policy for desktop, robust search/filter slot and shortcut badge/selection semantics; verify menu tree state and focus restoration |
| Bottom sheet actions | modal list/grid sheet, drag/dismiss policy, destructive confirmation, optional details | ActionBottomSheet and ActionBottomSheetActions exist | Add LIST/GRID presentation, section headers, action descriptions, adaptive max-height and explicit confirmation route; reuse one sheet host/state |
| Floating context bar / bubble menu | selection-anchored horizontal actions, overflow, collision avoidance, anchor invalidation | Selection toolbar and DispatchedActionSelectionToolbar exist | Add selection-anchor geometry contract, window/inset/collision placement, overflow collapse, touch target and selection-change dismissal; do not use Popup overlay that steals editor gestures |
| Command palette | global Action query, fuzzy matching, categories, shortcuts, recent/frequent ranking, keyboard navigation | ActionCommandPalette exists and consumes ActionTreeSnapshot | Move ranking/search to a reusable indexed query service; support provider-supplied transliteration/pinyin initials, aliases and locale tokenization; bounded results and deterministic score explanations |
| Navigation rail / toolbar | icon-only, icon+label, adaptive priority overflow and keyboard navigation | ActionNavigationRail, ActionToolbar, NavigationBar/Drawer components exist | Add a unified responsive allocation model for rail/toolbar, priority/order-based overflow, selected destination projection and adaptive Material3 navigation suite integration |
| Radial / expandable FAB | radial sectors or FAB fan-out with keyboard/touch alternatives | No canonical radial renderer is recorded in current source inventory | Add only if editor canvas/immersive UX justifies it; define bounded item count, collision/safe-area geometry, animation/reduced-motion, accessibility linear alternative and dismiss/back policy |

Existing implementations must be extended rather than duplicated. A surface family is not considered complete merely because a similarly named component exists; its interaction, state, adaptive and accessibility contracts must be covered.

### 7.2 Additional useful Action surfaces

- **ToolbarActionBar:** compact and extended toolbar, split primary/overflow action, title/navigation slots, scroll behavior and priority-based overflow.
- **Context menu:** pointer/keyboard/touch anchoring, nested submenus, selection preservation and anchor disappearance handling.
- **Inline action row:** editor gutter, diagnostics, code action, list row and property-inspector action surfaces.
- **Multi-selection action bar:** selection count, mixed capability state, batch action and explicit destructive confirmation.
- **Status/message menu:** inline notice, snackbar, banner, task queue, progress and error details with retry/cancel intents.
- **Grid action sheet:** icon-led share/plugin launcher for high-density action collections.
- **Split-button / segmented action:** one primary action plus explicit alternate choices, or mutually exclusive modes.
- **Overflow and adaptive navigation:** same Action tree, different surface projection; no duplicate ActionDefinition or separate execution path.

### 7.3 Menu interaction contracts

Every renderer must specify:

- Anchor and positioning: window coordinates, insets, safe areas, RTL mirroring, clipping and anchor invalidation.
- Focus: initial focus, focus traversal, keyboard activation, Escape/Back behavior, return focus and focus restoration after submenu/palette dismissal.
- Input: touch target, mouse hover, keyboard navigation, long-press and stylus policy where relevant.
- Selection: checked, indeterminate, radio-group identity, disabled reason and state refresh after dispatch.
- Dismissal: dismiss-on-action per template kind, outside tap, Back, window focus loss and action completion policy.
- Search: bounded query, clear, empty/loading/error state, stable ranking and locale-aware normalization.
- Overflow: stable priority/order, deterministic allocation, never hide destructive or currently running task controls without a discoverable alternate route.
- Accessibility: role, label, state, range, collection semantics, announcement policy and non-radial linear alternative.
- Lifecycle: renderer does not own ActionTaskOwner, task cancellation, navigation stack, recent-use persistence or provider lifecycle.

### 7.4 Command search and pinyin

Pinyin/initial-letter matching is a search-index capability, not a hard-coded string transform inside a Composable. Each Action contributes normalized title, aliases, keywords, category, shortcut and optional provider-supplied search tokens. A locale-aware index may add transliteration tokens (including pinyin and initials) when the provider/library is available. Ranking should combine exact ID/title, prefix, token match, alias, transliteration, recent/frequent and provider priority. The host owns recent/frequent persistence. All result lists are bounded and deterministic.

### 7.5 Radial menu acceptance

Radial menus are optional, not a default replacement for standard menus. Require:
- bounded visible sectors and overflow strategy;
- geometry derived from available window bounds, density, insets and anchor position;
- safe placement near edges and in split-screen/resizable windows;
- deterministic keyboard and accessibility list alternative;
- reduced-motion mode and cancellation-safe animation;
- touch target and sector separation tests;
- no hidden-only gesture: every command remains reachable without long press.

## 8. Security, compatibility and plugin trust

- Only trusted, installed providers can register executable factories. Project files may refer to WidgetId but cannot name a Java class to instantiate.
- Apply allowlists for provider IDs, class names and dependency versions; do not use arbitrary Class.forName on imported metadata.
- Validate URI schemes, WebView origins, file access, media permissions, network policy and API keys at the host boundary.
- Third-party adapter licensing, supply-chain provenance, transitive dependency and CVE review are release gates.
- Schema evolution uses explicit versioned migrations. Unknown fields may be preserved as opaque extension data only when the format defines forward-compatibility semantics.
- Plugin unload must detach View/Compose instances, cancel provider tasks, close resources and unregister Actions/event bindings atomically.
- R8/ProGuard rules are generated only for providers that genuinely require reflection; explicit factories are preferred.

## 9. Performance and correctness requirements

- Catalog registration and schema validation happen off the interactive composition path.
- Registry snapshots are immutable; renderer lookup is O(1) by WidgetId/provider key.
- Property changes are diffed and batched; only affected nodes are re-rendered.
- Large editor canvases use virtualization/viewport culling and stable node keys; do not instantiate every View in a large document.
- View recycling must define reset behavior for listeners, text selection, accessibility state, animation, image requests and player references.
- Image/media/network resources are host-scoped and cancellable; no resource leak on node removal or provider unload.
- Property inspector search and Action command search are indexed and bounded.
- Benchmark catalog lookup, document-to-renderer diff, property application, canvas scroll/frame time, memory per node and plugin register/unregister.
- Test API-level matrix, dependency version matrix, process recreation, configuration changes, provider unload, RTL, fontScale, TalkBack, keyboard/mouse, touch, reduced motion and window resizing.

## 10. Recommended module and source map (target paths)

These are target locations, not claims that the files already exist:

| Target module/path | Responsibility |
|---|---|
| `:core:widgets:core` | Pure Kotlin WidgetId, WidgetDefinition, WidgetPropertySchema, WidgetLayoutSchema, WidgetDocumentNode, WidgetValue, WidgetEventSchema, WidgetCompatibility and immutable registry snapshots |
| `:core:widgets:catalog-android` | Curated Android framework / AndroidX / Material metadata packs and API compatibility tables |
| `:core:widgets:processor` | KSP annotations and deterministic catalog/code generation for first-party/custom providers |
| `:core:widgets:android` | View factory, LayoutInflater/Factory2 bridge, typed View property codecs, lifecycle/disposal and View renderer |
| `:core:widgets:compose` | Compose provider registry, typed composable renderers, AndroidView interop and Material3 property editor renderer |
| `:core:widgets:extensions:lottie` | Optional Lottie adapter |
| `:core:widgets:extensions:images` | Optional Coil/Glide adapter |
| `:core:widgets:extensions:charts` | Optional chart adapters |
| `:core:widgets:extensions:refresh` | Optional refresh adapter |
| `:core:widgets:extensions:media3` | Optional Media3 player adapter |
| `:editor-core:widget-designer` | Canvas, selection, document transactions, property inspector and preview host |
| `:core:actions:compose` | Existing Action menu, toolbar, palette, feedback and navigation renderers; add missing surface families here |

Avoid creating these modules until the current repository module graph, Gradle convention plugins and version catalog are inspected. The first implementation slice should establish pure contracts and generator tests without adding optional third-party dependencies to the base app.

## 11. Implementation sequence and gates

1. **Inventory and baseline:** scan current AndroidX/Material/third-party dependencies and existing editor/dynamic renderer contracts; classify existing controls and providers; produce duplicate/unsupported reports.
2. **Widget Core contracts:** typed IDs/values/schemas/document nodes/compatibility/capabilities; immutable registry, duplicate handling and versioned registration.
3. **Catalog generation:** curated platform metadata + KSP provider metadata + deterministic generated catalog; validate schemas/defaults and API/dependency compatibility.
4. **Android View renderer:** allowlisted factories, View property codecs, LayoutParams schemas, lifecycle and failure placeholders.
5. **Compose renderer:** composable provider API, Material3 primitives and AndroidView interop only where necessary.
6. **Property inspector:** schema-driven Forms/Settings fields, multi-selection, validation, resource references, undo/redo transactions.
7. **First-party catalog coverage:** platform controls by family, then AndroidX/Material packs; measure real control coverage rather than counting names.
8. **Third-party adapters:** add only reviewed libraries as optional provider modules; implement adapter-specific lifecycle and security tests.
9. **Action surface completion:** finish the six families in §7.1 and additional menu variants; reuse current ActionTreeSnapshot and host ActionInvoker.
10. **Editor integration and hardening:** preview/runtime parity, import/export/schema migration, performance/accessibility/device matrix and plugin lifecycle.
11. **Migration/retirement:** only after the complete widget/action contracts and tests are stable, migrate actual editor callers and remove obsolete implementations. No compatibility wrapper layer.

Acceptance is based on implementation + automated tests + runtime evidence. A catalog entry or source-map row alone is not implementation completion.

## 12. Official references and source policy

Use current official API references and release notes as the source of truth for API availability and behavior. Re-check dependency versions against the repository Version Catalog before implementation.

- Android `LayoutInflater` and Factory/Factory2: https://developer.android.com/reference/android/view/LayoutInflater
- Compose View interoperability / AndroidView: https://developer.android.com/develop/ui/compose/migrate/interoperability-apis/views-in-compose
- Compose accessibility semantics: https://developer.android.com/develop/ui/compose/accessibility/semantics
- Material 3 Compose components: https://developer.android.com/develop/ui/compose/components
- Material 3 Adaptive release/API reference: https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive
- Adaptive navigation guide: https://developer.android.com/develop/adaptive-apps/guides/build-adaptive-navigation
- ViewStub lazy inflation: https://developer.android.com/reference/android/view/ViewStub

Third-party sources must be reviewed individually; no third-party library is treated as an Android platform control or mandatory dependency solely because it is popular.
