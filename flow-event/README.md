# ZeroStudio Flow Event

Flow Event is the typed, in-process event infrastructure planned for ZeroStudio. It is built on
Kotlin Coroutines and Flow; it does not replace repositories, database transactions, UI callbacks,
task execution, or IPC.

## Module boundaries

- `:flow-event:flow-event-core`: typed event contracts, metadata, scoped broadcast API, bounded
  in-memory implementation, and subscription cancellation primitives.
- `:flow-event:flow-event-contracts`: business-domain event contracts (subsequent phase).
- `:flow-event:flow-event-android`: Android Lifecycle and Compose integration (subsequent phase).
- `:flow-event:flow-event-editor`: ordered document changes, version checks, and editor journal
  (subsequent phase).
- `:flow-event:flow-event-runtime`: domain assembly and hierarchical lifecycle management
  (subsequent phase).
- Testing, benchmark, and diagnostics modules remain outside normal application runtime
  dependencies.

Only the Core module is introduced by the P1 implementation. Other modules are not included until
their production APIs and tests are implemented.

## Core delivery contract

- Topics are strongly typed and their IDs cannot be reused for a different payload class.
- Broadcast partitions are isolated by exact `ScopeId`.
- A partition exists only while it has active collectors and is removed after the last collector
  leaves. Publishing with no active collectors does not allocate a partition.
- Collectors in one partition share one bounded buffer. Backpressure is shared, not isolated per
  collector.
- The initial implementation uses suspending backpressure only. Lossy overflow modes are not
  silently exposed.
- `publish` may suspend while the shared buffer is full. `tryPublish` never suspends.
- `Accepted` reports stream admission and the active collector count at admission time. It is not
  an acknowledgement that handlers completed processing.
- Events are ephemeral: no persistence, replay, per-consumer acknowledgement, or retry is implied.
- Cancelling a collection releases its registration. Closing the bus completes active upstream
  collections without cancelling caller-owned collection jobs.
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
