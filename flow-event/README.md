# ZeroStudio Flow Event

Flow Event is ZeroStudio's typed, in-process event infrastructure. The Core source is on main; exact-head compile/test verification is pending. It is built on
Kotlin Coroutines and Flow; it does not replace repositories, database transactions, UI callbacks,
task execution, or IPC.

## Module boundaries

- `:flow-event:flow-event-core`: typed event contracts, metadata, scoped broadcast API, bounded
  in-memory implementation, StateFlow state stream, Channel work queue, stream factory, and
  subscription cancellation primitives.
- `:flow-event:flow-event-contracts`: business-domain event contracts (subsequent phase).
- `:flow-event:flow-event-android`: AndroidX Lifecycle callback Flow, lifecycle-scoped managed subscriptions, bounded callbackFlow/listener adapters, Main-thread dispatch, Activity/Fragment helpers and Compose lifecycle collection.
- Editor-domain adapter source currently lives inside `:editor-core:editor-runtime` (not a separate
  `:flow-event:flow-event-editor` project). A separate incremental editor stream/journal module is
  only a future option after producer and recovery requirements are validated.
- `:flow-event:flow-event-runtime`: domain assembly and hierarchical lifecycle management
  (subsequent phase).
- Testing, benchmark, and diagnostics modules remain outside normal application runtime
  dependencies.

The active development branch includes `:flow-event:flow-event-core` and `:flow-event:flow-event-android` under `flow-event/`. Android adapters provide cold `Lifecycle.asEventFlow()` streams, lifecycle-state-scoped managed subscriptions, bounded callback bridges, idempotent listener teardown, Main-thread dispatch, Activity/Fragment/viewLifecycleOwner helpers and Compose lifecycle collectors. The module does not own an event bus or Android application state. Exact-head compilation and tests remain the completion gate.

Editor-domain `EditorDomainEvent` / `EditorEventBus` / `EditorEventHub` and the typed subscription facade live inside `:editor-core:editor-runtime`, which exports the Core dependency. The facade exposes document commit, text transaction, document-session, workspace/file resource and Android host lifecycle streams, including envelope-preserving and managed subscriptions. Android host callbacks are translated by the editor-runtime adapter without retaining Activity/Fragment/View/Context objects. Authoritative text transaction and file-provider/watch producers remain integration work; contracts, generic Runtime, testing utilities, benchmark and diagnostics remain future phases.

## Core delivery contract

- Topics are strongly typed. A topic ID is bound to both payload class and positive
  `schemaVersion` while any partition for that topic is active. Publish and tryPublish require
  `EventMetadata.schemaVersion` to match the topic. The schema registry is released with the
  final partition to avoid retaining plugin class loaders or dynamically created topic IDs.
- The legacy `ScopeId` publisher/subscriber API remains exact-scope only. `ScopedEventBus` supports `EXACT` and `SELF_AND_DESCENDANTS` matching through the registered `EventScope` ancestry; each topic/scope/match-mode partition has an independent bounded SharedFlow and sequence.
- Within one topic, a registered `ScopeId` must keep one stable scope type and parent identity. Conflicting event or subscription ancestry is rejected before dispatch callbacks run. Topology metadata is reference-counted and released with the final registration.
- A partition exists only while it has active collectors and is removed after the last collector
  leaves. Publishing with no active collectors does not allocate a partition.
- Collectors in one partition share one bounded buffer. Backpressure is shared, not isolated per
  collector.
- `SharedEventStream` is a reusable typed broadcast primitive with configurable replay and bounded
  extra capacity. Its admission results distinguish no-subscriber, accepted and buffer-full states.
  `StateEventStream` is a conflated latest-value state holder with atomic updates; it does not
  promise delivery of every intermediate value. `ChannelEventStream` is a bounded FIFO work queue:
  multiple collectors compete for elements, each element is handed to at most one collector, and
  close drains buffered work while cancel discards it. It is not a broadcast or durable queue.
  `EventStreamFactory` creates the three primitives without taking ownership of their lifetimes.
- The initial implementation uses suspending backpressure only. Lossy overflow modes are not
  silently exposed.
- `publish` may suspend while the shared buffer is full. `tryPublish` never suspends.
- `Accepted` reports stream admission and the active collector count at admission time. It is not
  an acknowledgement that handlers completed processing.
- Bus events are ephemeral: no persistence, per-consumer acknowledgement, or retry is implied. The reusable `SharedEventStream` may be configured with in-memory replay; this is not durable delivery.
- Cancelling a collection releases its registration. `SubscriptionHandle.close()` requests
  cancellation; `cancelAndJoin()` waits for upstream cleanup. Closing the bus completes active
  upstream collections without cancelling caller-owned collection jobs.
- Event IDs are correlation identifiers, not secrets or authentication tokens. In the audited main source tree, `EventId` and `EventSequence` are each declared once in `model/EventIdentity.kt`; the source map reflects that canonical location. Earlier CI duplicate-declaration reports remain historical evidence and must be checked against the exact current build.
- `subscribeIn` gives each subscription a child `SupervisorJob`: an uncaught handler failure
  terminates that subscription, is reported to the inherited `CoroutineExceptionHandler`, and does
  not cancel the owner scope or sibling subscriptions. Direct `Flow.collect` calls retain normal
  Kotlin structured-concurrency exception propagation.
- Cancellation is never converted into a delivery result or swallowed by the bus. Publisher
  cancellation releases the partition publisher lock.

## Dependencies

Core is a Kotlin/JVM library. Its public API exposes Kotlin Coroutines Flow types and therefore
exports `kotlinx-coroutines-core` as an API dependency. Android, Compose, and business modules are
not dependencies of Core.

## Verification

Run:

```bash
./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check
```

## Implementation and verification status

The P1 Core source map is maintained in [`DEVELOPMENT_PLAN.md`](./DEVELOPMENT_PLAN.md#7-源码地图). A source-map checkbox means the file exists, not that it has passed review or CI.

## Mainline status (2026-12-12)

Latest audited main HEAD: `5f7c27b1cac06b3b918391f276a6c170f7d429f4`. The production source baseline is `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`; ten later main commits changed documentation only.

- PR [#620](https://github.com/msmt2018/ZeroStudio/pull/620) merged the P1 Core source into main. PR [#621](https://github.com/msmt2018/ZeroStudio/pull/621) merged the prior documentation refresh.
- Core source inventory: 43 production Kotlin files and 20 test Kotlin files.
- Editor-domain adapter inventory: 3 production Kotlin files and 1 test Kotlin file under `editor-core/editor-runtime`; this is a logical component of `:editor-core:editor-runtime`, not a standalone `:editor-core:editor-event` Gradle project.
- Editor adapter uses the shared Core publisher/subscriber/topic/envelope/scope/subscription APIs. Document/session producer wiring is not present; it is not end-to-end integrated.
- Historical Core Verification #308 failed before tests at `:flow-event:flow-event-core:compileKotlin`: unresolved `onAwait`, duplicate `EventId`, and duplicate `EventSequence` declarations. Post-merge Core run #309 was cancelled.
- On current main HEAD, both exact-head Flow Event Core Verification #322 and Editor Core/Flow Event Validation #846 failed at `:flow-event:flow-event-core:compileKotlin` with unresolved `onAwait` and duplicate `EventId` / `EventSequence` declarations; tests did not run. Build Android APK #3352 is in progress.
- `settings.gradle.kts` still includes `:flow-event:flow-event-core` twice. Old Greenrobot EventBus modules and callers remain; P0 audit is open.
- No `flow-event-compat` bridge is planned. Migrate real producers/consumers directly by domain; do not expose legacy EventBus APIs.

Run focused checks after resolving the compile blockers:

```bash
./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check
./gradlew :editor-core:editor-runtime:compileDebugKotlin :editor-core:editor-runtime:testDebugUnitTest
```



## Android Lifecycle adapter

The Android module is an adapter over the existing Core; it does not create a second event bus.


### Current development branch additions

The ongoing editor/Flow Event integration branch extends the Android adapter beyond the base Lifecycle stream with callback registration adapters, main-thread dispatch, Activity/Fragment conveniences and Compose collection/effect helpers. It also adds editor-scoped typed subscriptions for committed document changes, session lifecycle, text transaction receipts, workspace/file-provider facts and Android host lifecycle events. These remain adapters over the same Core topic/scope/metadata contract; they do not create another event bus.

The in-memory Core bus also retains scoped sequence cursors across idle partition eviction and exposes explicit scope release plus bounded lifecycle diagnostics. This state is ephemeral and is cleared by explicit scope release or bus close; it is not a durable event journal.

The editor renderer now has a separate suspendable snapshot/layout preparation path. That work is part of `editor-core:editor-presentation`, not a Flow Event dependency: Flow Event transports invalidation facts, while the versioned document/layout snapshots remain authoritative.

- `Lifecycle.asEventFlow()` exposes immutable lifecycle signals as a cold Flow. Each collector registers one observer and removes it when collection ends. ON_ANY is omitted; ON_DESTROY is delivered before completion. If collection begins after the owner is already DESTROYED, the flow completes immediately; Lifecycle does not replay a historical ON_DESTROY callback to late observers, so no synthetic transition is emitted.
- `EventSubscriber.subscribeWhileAtLeast(...)` creates a managed subscription only while the lifecycle is at least the requested state. When the state drops, the handle is cancelled and joined.
- UI state collection in Compose should use the AndroidX Lifecycle Compose integration already provided by the platform; this module focuses on event/callback lifecycle semantics.

Verification target:

```bash
./gradlew :flow-event:flow-event-android:testDebugUnitTest :flow-event:flow-event-android:compileDebugKotlin
```


## Android adapter behavior

- Callback-based APIs use `callbackFlowFromListener` with a finite buffer and an idempotent `ListenerRegistration`. Since callback threads cannot suspend, a full buffer closes the Flow with `CallbackFlowOverflowException` rather than silently dropping events or allocating an unbounded queue.
- `subscribeWhileAtLeast` creates a managed Core subscription only during active lifecycle intervals and joins it on stop/destroy. `LifecycleSubscription.close()` is non-blocking; `cancelAndJoin()` waits for teardown. All lifecycle collection entry points reject `INITIALIZED` and `DESTROYED` as minimum active states before starting collection, matching AndroidX `repeatOnLifecycle` constraints.
- Compose helpers use AndroidX Lifecycle Compose collection semantics. They do not replay events emitted while stopped; use StateFlow for recoverable current state.
- `MainThreadEventDispatcher` provides thread affinity for short UI handlers only. It does not replace ordered delivery, backpressure, or durable acknowledgement.
- Fragment helpers distinguish Fragment lifecycle from `viewLifecycleOwner`; view-bound handlers should use the view-lifecycle variant.


## Android adapter behavior

- Callback-based APIs use `callbackFlowFromListener` with a finite buffer and an idempotent `ListenerRegistration`. Since callback threads cannot suspend, a full buffer closes the Flow with `CallbackFlowOverflowException` rather than silently dropping events or allocating an unbounded queue.
- `subscribeWhileAtLeast` creates a managed Core subscription only during active lifecycle intervals and joins it on stop/destroy. `LifecycleSubscription.close()` is non-blocking; `cancelAndJoin()` waits for teardown.
- Compose helpers use AndroidX Lifecycle Compose collection semantics. They do not replay events emitted while stopped; use StateFlow for recoverable current state.
- `MainThreadEventDispatcher` provides thread affinity for short UI handlers only. It does not replace ordered delivery, backpressure, or durable acknowledgement.
- Fragment helpers distinguish Fragment lifecycle from `viewLifecycleOwner`; view-bound handlers should use the view-lifecycle variant.
