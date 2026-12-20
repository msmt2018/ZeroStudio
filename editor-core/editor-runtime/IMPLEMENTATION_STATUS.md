# Editor-domain Flow Event adapter — implementation status

> Latest main HEAD: `5f7c27b1cac06b3b918391f276a6c170f7d429f4` (2026-12-12)
> Production source audit baseline: `8a6ef752b95da1387a72390a54809f9dbc2ef4b5` (subsequent main commits are documentation-only)
> Gradle owner: `:editor-core:editor-runtime`
> Shared delivery dependencies: `:flow-event:flow-event-core`, `:flow-event:flow-event-editor`
> Status: SOURCE + TEST SOURCE. Authoritative commit callback and Flow Event producer bridge are now implemented; exact-head BUILD and UNIT_TEST remain unverified.

## Mainline location

The editor-event capability is a logical component inside the consolidated `:editor-core:editor-runtime` project. It is **not** a standalone `:editor-core:editor-event` Gradle module. The exact branch source inventory contains 30 production Kotlin files and 8 test Kotlin files under `src/main` and `src/test`; this count is a physical file inventory, not a claim that every integration path is complete.

## Production implementation

- `src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDomainEvent.kt`: immutable committed-document and session-lifecycle payloads implementing the shared Flow Event `Event` marker.
- `EditorEventBus.kt`: editor-facing API for publishing, scoped Flow collection and managed subscription handles. Public delivery/envelope/scope types come from flow-event-core.
- `EditorEventHub.kt`: adapter over `EventPublisher` and `EventSubscriber`; it delegates to one typed topic and owns a facade-local `SubscriptionRegistry`. Closing the facade does not close the application-scoped Core bus or caller-owned `CoroutineScope`.
- `EditorEventScopes`: stable application/document scope IDs. The document scope derives from `DocumentId` and is shared across editor instances for the same logical document.
- `EditorEventMetadata`: default provenance factory. Document revision remains in the domain payload; Flow Event schema version remains a separate contract version.

## State/event boundary

- Cursor, selection and viewport are not duplicated as discrete event payloads. `EditorSession.stateFlow` is their canonical version-consistent current-state stream.
- High-rate progress/state publications must use `StateEventStream` or another explicitly conflated contract, not the generic ordered domain topic.
- `DocumentChanged` is emitted only after the authoritative transaction commits; `DocumentVersion` identifies that committed revision.
- The payload contains document identity/version and changed ranges; it does not retain snapshots, text buffers, Android UI objects or provider implementations.

## Test source

`src/test/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHubTest.kt` covers:
- Core envelope and sequence use.
- Document-scope isolation.
- Adapter close ownership and shared-bus survival.
- Managed subscription handle/registry behavior.
- Scope metadata validation and payload invariants.

## Integration gap

This is a production adapter and event contract, not end-to-end session wiring. The current source tree does not show document-model/editor-model runtime producers publishing through the adapter. The authoritative transaction owner must publish only after successful commit and must not publish stale document versions. Workspace/project/session scope factories and high-frequency state stream owners still need explicit integration.

No durable delivery, replay or acknowledgement is claimed.

## Verification

Historical Flow Event Core Verification #308 failed before tests due unresolved `onAwait`, duplicate `EventId`, and duplicate `EventSequence` declarations. The post-merge Core run #309 was cancelled.

Both exact-head Flow Event Core Verification #322 and Editor Core/Flow Event Validation #846 failed at `:flow-event:flow-event-core:compileKotlin` with unresolved `onAwait` and duplicate `EventId` / `EventSequence` declarations; tests did not run. Build Android APK #3352 is in progress. No exact-head Editor Runtime build or unit-test success is recorded.

Required tasks after Core compile blockers are resolved:

```bash
./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check
./gradlew :editor-core:editor-runtime:compileDebugKotlin :editor-core:editor-runtime:testDebugUnitTest
```


## 2026-12-15 exact-head compile correction

Actions Core Validation #49187926838 passed the Core JVM and Compose renderer/test-source compilation steps, then failed in `:editor-core:editor-runtime:compileDebugKotlin`. The source-level causes were:
- `EditorActionContextFactory.kt` imported `ConcurrentModificationException` from the wrong Java package.
- `EditorEventBus.subscribe` used the old non-generic `SubscriptionOptions` constructor shape.
- `EditorEventHub` called a nonexistent `EventSubscriber.subscribe` API and treated the generic `SubscriptionRegistry` as a managed job registry, although Flow Event Core exposes `EventSubscriber.subscribeIn(...)`, typed `SubscriptionOptions<T>` and `SubscriptionHandle`.

The production correction now uses the shared `subscribeIn` extension and tracks only this facade's returned handles. The facade cancels those handles on close without closing the shared publisher/subscriber or caller-owned CoroutineScope. Completed/cancelled handles are removed from the local set; no second event bus or parallel subscription registry is introduced.

Generic Android integration is implemented in `:flow-event:flow-event-android` through `Lifecycle.asEventFlow()` and `EventSubscriber.subscribeWhileAtLeast()`. The generic module does not import editor business types. Editor-specific host lifecycle publication remains in editor-runtime.

Producer readiness is deliberately narrower than API readiness: coarse DocumentChanged is connected to the authoritative post-commit listener. Rich TransactionCommitted still requires a transaction receipt with stable transaction ID, origin and exact UTF-8 inserted/deleted byte deltas. File resource events still require real storage-provider/watch/operation outcome integrations. These facts are not inferred from UI requests.

Branch status remains SOURCE + TEST SOURCE pending exact-head CI. No BUILD / UNIT_TEST success is claimed until the current PR head completes validation.



## Scoped file event publication gateway

`EditorFileEventPublisher` now provides workspace-scoped and opaque-file-scoped publication for `EditorFileEvent` facts. Both suspending and non-blocking paths surface the underlying `DeliveryResult`. It is a publication boundary only: storage providers, watchers and operation coordinators remain the authoritative producers and must publish after observing real outcomes. No filesystem observation or inferred event is claimed by this adapter.

The workspace publication test now exercises both `tryPublish` and suspending publication through this gateway. Exact-head build and test execution remain pending.


## Rich committed transaction producer bridge — 2026-12-15

- `EditorDocumentCommittedTransactionSource.kt` registers the authoritative committed-transaction listener before sampling the initial revision, maps UTF-8 byte ranges and metadata into `CommittedTransactionInput`, and owns a finite callback channel. Overflow closes with `CommittedTransactionBufferOverflowException`; it is not silently dropped.
- `EditorDocumentFlowEventBinding.kt` owns one `EditorEventAdapter`, reports non-cancellation failures and unregisters the callback source on completion. Graceful close drains buffered committed records before the adapter's bounded tail flush; `cancelAndJoin` is the explicit abort path.
- `:editor-core:editor-runtime` now has an API dependency on `:flow-event:flow-event-editor`.
- The source maps committed document version to both DocumentRevision and DocumentSequence; this is valid because PieceTreeEditorDocument advances one document version per successful content/history commit. The caller supplies StreamGeneration and must obtain a newer generation when replacing a producer.
- Oversized edits, descriptor/range budget overflow and undo/redo become explicit full-replacement transitions. They require a version-matched snapshot recovery owner; the runtime bridge does not pretend inline edit details exist.
- Still missing: document runtime generation registry, DocumentStreamRegistry creation/replacement integration, Journal append + payload retention, snapshot/resync wiring, and real renderer/parser/LSP consumers.
- No new test source was added. Build/compile has not yet been run against this exact PR head.


## Stream generation allocator — 2026-12-15

`DocumentStreamGenerationAllocator` now provides a process-wide monotonic generation sequence without retaining one counter per opened document. `next(previous)` guarantees a generation newer than both the allocator high-water mark and any active stream generation supplied by the caller. The default is process-local; deployments that persist journals across process restarts must restore the allocator from durable generation metadata. The allocator is a primitive only; stream creation/replacement and journal coordination remain owned by the runtime orchestration layer.


## Flow Event Editor producer runtime — 2026-12-15

Added Runtime-owned EditorDocument stream orchestration on PR #644:
- Journal factory injection with explicit null/no-journal semantics.
- Bounded callback and stream configuration.
- Session ownership and idempotent producer/Journal teardown.
- Serialized document stream open, generation replacement, close and closeAll.
- Registry/dispatcher/source/binding construction from the authoritative committed document cursor.

Status: source committed, exact-head compilation and integration unverified. Durable Journal storage, payload retention, snapshot/resync consumer binding and concrete Editor consumers remain outstanding. Editor test-source gate remains closed.





## Runtime teardown hardening — 2026-12-15

`EditorDocumentStreamRuntime.closeAll` now uses stable DocumentId ordering and a non-cancellable cleanup boundary. Per-document teardown failures are reported and do not prevent later documents from being closed. Individual close attempts IMMEDIATE closure after a DRAIN failure and removes the session even if Journal close throws. Compile verification is pending.




## Prepared producer rollback hardening — 2026-12-15

Prepared producer rollback now closes both the committed callback source and any Journal returned by the factory, even when one cleanup operation itself fails. Preparation failure preserves the original cause and attaches cleanup failures as suppressed exceptions. This closes the partial-initialization resource leak path. Exact-head compilation remains pending.


## Flow Event Editor consumer runtime — 2026-12-15 (PR #644)

Added the Runtime-owned generic consumer lifecycle and recovery orchestration:

- `EditorDocumentConsumerRuntimeConfig.kt`: bounds Journal replay page size/bytes, replay rounds, snapshot retries and timeout.
- `EditorDocumentConsumerSession.kt`: exposes one consumer's processor, stream registration, collector Job and Journal durability classification; close cancels and joins collection so stream detachment completes.
- `EditorDocumentConsumerRecovery.kt`: attempts Journal replay first; on gaps, replay limits, integrity/storage errors or stale cursor conditions, it enters snapshot recovery. Snapshot installation waits for the authoritative stream head to reach the acquired revision/sequence and rejects a snapshot already behind the live head. The active registration is rebased before the processor resumes.
- `EditorDocumentConsumerRuntime.kt`: creates consumer IDs, requires the initial projection cursor to match the active stream head, owns consumer sessions and performs deterministic close/closeAll.
- `EditorDocumentStreamSession.kt`: exposes the producer-owned Journal internally to the Runtime module; Journal close remains owned by `EditorDocumentStreamRuntime`.

The caller must supply the projection's atomic `DocumentChangeApplier` and `DocumentSnapshotInstaller`. This increment wires generic recovery but does not claim that renderer, parser/LSP, search/index, save/history or file-provider projections are implemented. Durable Journal storage and external payload retention remain outstanding.

No Editor test source or test plan was added. Exact-head compile and integration are unverified.


## Consumer registration handoff hardening — 2026-12-15

The Editor Flow stream now reserves a consumer registration before the Runtime collector attaches. A commit in that window advances the stream head and marks snapshot recovery required rather than silently losing the delta in the no-replay SharedFlow. `DocumentStreamState` distinguishes pending registrations from attached collectors; stale pending cursors may attach only under an explicit gap state. `EditorDocumentConsumerSession.closeAndJoin()` unregisters a reservation if collection was cancelled before start. Stream DRAIN waits for both pending and attached registrations.

This is a production lifecycle correction. No Editor test source or test plan was added; exact-head compile and integration remain unverified.


Consumer attach failure handling is also fenced: setup failures release an unattached reservation, and an unexpected normal collector termination while the producer stream is still OPEN is reported through the Runtime failure callback. Expected cancellation and producer shutdown remain non-error teardown paths.


## PR #644 current branch reconciliation — 2026-12-15

The active implementation branch is `docs/flow-event-editor-mainline-audit`; the PR head audited for this update is `8f267e8b7e12bcef2cbb345288957bf3fa9ab61c`. The historical mainline baseline above is retained as historical context and is not the active branch status.

- `EditorDocumentStreamRuntime` owns stream open/replace/close/closeAll, generation allocation, cursor seeding, registry operations and producer/journal teardown.
- `EditorDocumentConsumerRuntime` owns consumer registration, collector Job and deterministic close/closeAll. Attach requires an exact active-head projection cursor; recovery attempts bounded Journal replay before version-bound snapshot acquisition and rebases before resume.
- Consumer registration now reserves the consumer before Flow collection attaches. A commit in the handoff gap records snapshot-required state rather than relying on a SharedFlow emission with no collector. Pending registrations are included in DRAIN and cleaned up on failed attach/teardown.
- Consumer attach teardown releases reservations on setup failure and reports unexpected collector completion while the producer remains OPEN.
- Still open: durable Journal/payload retention, concrete projection-specific snapshot installers/appliers, and actual renderer visible-range/parser/LSP/search/save/history/file-provider consumers plus legacy EventBus call-site migration.
- No test source or test plan was added in this production tranche. Exact-head Actions runs `49507339187`, `49507339370`, `49507339212`, `49507339200`, `49507339433` were cancelled/pending; BUILD / UNIT_TEST remain unverified.


## Flow Event Contracts documentation checkpoint — 2026-12-16 (PR #644)

Contracts public data-class payload KDoc coverage now spans all 18 domain aggregates. This does not close Editor producer/consumer migration, Durable Journal storage/payload-retention backend, projection installers, Renderer/LSP/Search/Save adapters, or legacy EventBus call-site migration. Existing Editor E9 production-source closure and E10 test-source gate remain closed; no test-source planning/development is added.


## 2026-12-20 exact-source lifecycle audit

- **Batch publication:** the current `EditorEventAdapter` does not only flush from `finally`. `INTERACTIVE_SINGLE` has a one-transaction limit and flushes on each append; `BULK_BURST` uses a timed receive and flushes when the configured delay expires, in addition to count/byte/structural thresholds. The `finally` block is the bounded non-cancellable tail flush. No 64-item idle-buffer defect was reproduced in this source. Keep this distinction in future changes; do not add an unconditional per-event flush to bulk mode.
- **Consumer completion:** `EditorStreamHandle` combines the event flow with `stream.state.takeWhile { lifecycle != CLOSED }`. `DocumentChangeStream.close` completes its close signal and sets lifecycle to `CLOSED`; both merged inputs therefore have a terminal path. `EditorDocumentConsumerSession.closeAndJoin` also joins the handle job before unregistering. The claimed StateFlow leak is not demonstrated by these current implementations. Add a regression test only if an actual non-terminating lifecycle sequence is reproduced.
- **Inventory:** current branch source tree contains 30 production Kotlin files and 8 test Kotlin files under this module. Earlier three/one counts are historical and must not be used as current inventory.
- **Verification:** this audit is source-level only. It does not replace exact-head Gradle compile or unit-test execution.
