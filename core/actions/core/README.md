# Actions Core

The :core:actions:core module is the framework-independent Kotlin/JVM domain and registry layer for ZeroStudio Actions.

## Dependency contract

- Kotlin/JVM and kotlinx-coroutines-core only.
- No Android SDK, AndroidX UI, Compose, Material 3, Fragment, View, Drawable or Android Menu types.
- Android and Compose integrations belong in adapter modules and consume the contracts exported here.

## Implemented contracts

- Stable typed IDs for actions, providers, groups, contexts, revisions and task identities.
- Immutable action metadata, context snapshots, state values and typed execution arguments.
- Explicit execution outcomes, navigation requests and host-interaction requests.
- Stateless handler contract separating context evaluation from execution.
- Context-scoped ActionStateStore with immutable snapshots and session/action cleanup.
- Thread-safe copy-on-write registry with immutable versioned snapshots, atomic batch registration, explicit duplicate policy, provider-scoped removal and generation-safe registration handles.
- Feature provider lifecycle registry that validates provider ownership and atomically installs/removes complete provider action sets.
- Owner-scoped coroutine execution with injected Main/CPU/IO dispatchers, serial lanes, LimitedParallelism semaphores, bounded event delivery, execution-time visibility/enabled checks, timeout and typed cancellation/failure results.
- Task handles with StateFlow status/progress, await/cancel, a bounded retained task index, provider-scoped cancellation on unload and DROP/JOIN/REPLACE/QUEUE/PARALLEL admission policies.
- Action Tree resolution with bounded worker count, failure isolation, deterministic ordering, visibility/enabled propagation, separator normalization, opt-in context-revision caching and provider-backed paginated DynamicGroups with recursion/node/page limits.
- Host-neutral destination contracts, typed argument schemas/defaults, versioned DestinationRegistry, Activity/Fragment/View/Compose/Dialog/BottomSheet/External Host boundary, transactional ScreenNavigator back stack, single-top/single-instance policies, pop-to rollback, bounded stack and state restoration.
- Renderer-neutral Material 3 semantic tokens for color roles, touch/layout geometry, typography, shapes, motion/reduced-motion, surface/component/action override precedence.
- `ActionRuntime` composition root that owns the registries, dispatcher and tree resolver; serializes provider lifecycle against shutdown, clears provider-scoped ActionState on lease removal, exposes immutable action snapshots, and resolves trees from captured immutable registry snapshots.

## Runtime guarantees

- Registry mutation is serialized; readers only access immutable snapshots.
- Duplicate ActionIds are rejected unless replacement is explicitly requested.
- A registration handle can only remove the exact generation it created.
- Provider removal is scoped to the provider identity captured at registration.
- Closing the registry is idempotent, clears the published snapshot and rejects later mutations.
- Context, query, definition and result collection inputs are defensively copied at the boundary.

## Verification

The module owns JVM unit tests for contracts, state isolation/stale revisions, duplicate and batch registration, replacement, stale handles, provider ownership, deterministic query ordering, concurrent registration, tree resolution/cache safety, execution lifecycle, cancellation, timeout, duplicate invocation policies and progress. Navigation hosts must treat rejected open/close operations as no-op and restore as an atomic replacement. Android/Compose Host adapters are separate modules and are not yet implemented. `ActionRuntime` is the Core service composition root only; it does not construct the new Editor Host, supply editor-session Context/Gateway implementations, or bind Compose pages. These tests are source coverage only until CI executes them. A module is not considered validated until its Gradle test task and dependent Android compilation have completed successfully.

## Action Tree resolution

The tree model supports stable action-node identities, groups, submenus, separators and headers. Tree construction rejects duplicate node identities and bounds the graph to 64 nesting levels and 10,000 nodes. Resolution evaluates each unique ActionId once, bounds concurrent evaluations, propagates coroutine cancellation, isolates ordinary handler failures and produces an immutable snapshot tied to the exact context revision and registry version. Hidden actions are omitted and adjacent/leading/trailing separators are normalized.

The resolver supports static and provider-backed DynamicGroups. Dynamic providers are versioned, return bounded pages, expose continuation tokens, and are cycle/depth/node-count guarded. Dynamic-group caching is opt-in and requires every provider in the expanded tree to declare CONTEXT_REVISION; otherwise results are recomputed. The resolver is deliberately independent of Compose and Android Menu. Renderers consume ActionTreeSnapshot and do not call handler evaluation during composition. Caching is opt-in per handler: the default is NEVER; CONTEXT_REVISION is valid only when every evaluation dependency is represented by the immutable ActionContext revision. Cache keys include tree ID/revision, context ID/revision and registry version, with bounded LRU storage and explicit invalidation.


## Semantic context, recommendations and diagnostics

- `ActionContext.semantic` provides immutable typed slots for selection ranges, diagnostics, AST node types and Git diff hunks. Byte ranges are validated against the document identity/version/length; slots contain bounded metadata, never selected source text or parser/editor objects.
- `ActionRecommender` is a scoring extension point. `SemanticActionRecommender` supplies deterministic local ranking for diagnostic, AST, Git-hunk and selection slots; hosts may add AI-backed recommenders. `ActionRecommendationResolver` runs recommenders with bounded concurrency/timeouts, validates candidate IDs, merges duplicate scores deterministically and propagates cancellation. It ranks actions only; it never executes them.
- `ActionTreeResolver.resolve(..., captureDiagnostics = true)` optionally retains hidden/disabled source-node traces in `ActionTreeSnapshot.diagnostics`. `ActionState.disabledReason` and `visibilityReason` are carried into the trace, with ancestor/group policy reasons added by the resolver. Normal rendering still consumes only visible `nodes`; the default is false and diagnostic resolution bypasses the normal snapshot cache.
- `ActionTaskSnapshot.startedAt/completedAt` provide authoritative timing boundaries for queue-wait and execution-duration metrics. Dispatcher events remain best-effort; task StateFlows are authoritative.
