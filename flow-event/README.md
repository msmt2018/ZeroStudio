# ZeroStudio Flow Event

This directory contains the planned Kotlin Flow event infrastructure. Module creation and migration follow the phase gates in [DEVELOPMENT_PLAN.md](DEVELOPMENT_PLAN.md); planned domains are not treated as implemented until their contracts, implementation, tests, and build evidence exist.

## Current implementation status

- **P0 legacy-system audit:** tracked in [PR #593](https://github.com/msmt2018/ZeroStudio/pull/593). The audit still has outstanding exhaustive local scan, lifecycle runtime verification, and build-baseline tasks.
- **P1 core:** the dedicated feature branch now contains typed topics, metadata/envelopes, partitioned SharedFlow delivery, hierarchical scope matching, dispatcher policies, subscriber failure handling, managed subscription handles/registry, and reusable Shared/State/Channel stream primitives with explicit semantics.
- **P1 contract tests:** cover scoped delivery, multi-collector broadcast, 1,000-subscriber fan-out, 1,000 inactive scopes without partition allocation, partition eviction and sequence continuity, explicit scope release, concurrent publish/close, concurrent subscription registration/registry close, buffer admission, close/backpressure behavior, publication ordering, subscription cancellation/registry ownership, scope matching, subscriber failure continuation/isolation, parent-scope cancellation propagation, handler CancellationException isolation, state updates, SharedFlow capacity arithmetic validation, competing Channel consumers, and undelivered Channel elements. The latest successful CI run predates these additions; a fresh run against the current head is still required.
- **Not implemented:** durable storage, acknowledgements, retry, replay, persistent journal, Android lifecycle/Compose adapters, business-domain contracts, legacy EventBus migration, diagnostics/benchmark modules.

## Core semantics

The in-memory bus partitions streams by `(topicId, scopeId)`. Partitions are created lazily when a flow is collected, not by unsuccessful publishes; the final collector/operation lease evicts the SharedFlow instance while retaining its sequence counter. The bus exposes active partition and retained sequence counts for diagnostics. A flow obtained before close but first collected after close completes empty. Scope owners call `releaseScope(scopeId)` after all child subscriptions and publishers stop to release that sequence metadata; the scope ID must not be reused after release. Each active partition serializes publishers and assigns contiguous, bus-owned sequence numbers in delivery order; caller-supplied sequence values are replaced at publication. Non-blocking publication reports `PUBLISH_IN_PROGRESS` when a suspending publisher currently owns the partition. A topic ID is bound to both its event class and positive schema version; reusing the ID with a different class or version is rejected. Publish validates payload runtime type and metadata schema version before admission. Payloads implement `Event` and are expected to be immutable, strongly typed values without Android UI objects or unbounded document snapshots.

`publish` suspends according to the configured SharedFlow buffer capacity. `tryPublish` returns an explicit acceptance/rejection result. The current generic bus deliberately accepts only `SUSPEND` overflow: SharedFlow reports `tryEmit=true` for lossy overflow modes even when `DROP_LATEST` discards the new event, which would make an `Accepted` result dishonest. Lossy state/telemetry streams require a dedicated implementation with explicit drop accounting. A successful result does **not** mean every consumer completed processing. `NoSubscribers` means the event was not emitted because no collector was present at the point of admission. The stream is process-local and ephemeral: it does not persist, replay, or acknowledge events. Inactive partition instances are evicted after their final lease; scope sequence metadata is explicitly released by the scope owner. `close()` is an admission boundary: stream acquisition before close may finish, new publish attempts are rejected, active upstream subscriptions are cancelled, releasing the bus even when downstream processing is backpressured. The caller-owned collector job is not forcibly cancelled; its Flow completes after any in-flight downstream action returns. A previously obtained flow collected after close completes immediately.

Collectors in one `(topic, scope)` partition share a buffer. This is not per-subscriber backpressure isolation; high-volume work streams (editor edits, terminal output, build logs) must use domain-specific queue/stream designs with explicit ordering, resynchronization, and overflow contracts. The reusable `SharedEventStream` follows the same broadcast rule, `StateEventStream` exposes conflated current state with atomic updates, and `ChannelEventStream` is a competing-consumer work queue (not broadcast). Channel cancellation can report buffered undelivered elements through its `onUndeliveredElement` callback. SharedFlow subscriber counts are snapshots, not acknowledgements.

## Build and verification

The dedicated [Flow Event Validation workflow](../.github/workflows/flow-event-validation.yml) runs the module's `test` and `check` tasks for changes under this directory. Run the same repository-configured Gradle tasks locally:

```shell
./gradlew :flow-event:flow-event-core:test
./gradlew :flow-event:flow-event-core:check
```

These commands are verification instructions, not a claim that they have been executed in this environment. Build and test results must be recorded in the PR before the phase is considered complete.
