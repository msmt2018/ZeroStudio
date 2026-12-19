# ZeroStudio Flow Event Runtime — Architecture and Development Plan

- Gradle module: `:flow-event:flow-event-runtime`
- Package: `com.zerostudio.idea.flow.event.runtime`
- Module kind: pure Kotlin/JVM library using the shared Java toolchain
- Required production dependencies: `:flow-event:flow-event-core`, `:flow-event:flow-event-contracts`
- Test dependency: `libs.tests.junit`
- Canonical source map: [FLOW_EVENT_RUNTIME_SOURCE_MAP.md](./FLOW_EVENT_RUNTIME_SOURCE_MAP.md)
- Related module plan: [FLOW_EVENT_RUNTIME_MODULE_PLAN.md](./FLOW_EVENT_RUNTIME_MODULE_PLAN.md)

## 1. Purpose and ownership boundary

Runtime is the lifecycle ownership, scope orchestration, and runtime governance layer above Core and Contracts. It assembles Core delivery primitives and Contracts event types into explicitly owned Hub and Domain trees. It does not implement another EventBus, route events independently, execute business work, or claim persistence and durable delivery.

Runtime owns:
1. Explicit Hub creation, lookup, registration, and reverse-order shutdown.
2. Parent/child Domain lifecycle and Core EventScope release.
3. Domain-owned subscriptions, operation tracking, pending request correlation, and resource leases.
4. Startup sequencing, readiness verification, and reverse-order compensation.
5. Optional bounded monitoring and consent-gated, allow-listed in-memory diagnostics export.
6. Extension points only when real authoritative adapters and producer/consumer call sites exist.

Runtime does not own Android lifecycle objects, Hilt, repositories, databases, Gradle/PTY/SSH/HTTP/Git/LSP/AI execution, logging, IPC, durable ACK, WAL, replay, or cross-process recovery. Scope routing is not authorization.

## 2. Dependency and module contract

```text
flow-event-core
      ↑ api
flow-event-contracts
      ↑ api
flow-event-runtime
      ↑
Application composition root / platform adapters
```

The Runtime Gradle module must remain a Kotlin/JVM library. Production dependencies are restricted to Core and Contracts. Tests use JUnit. Android, Compose, Hilt/Dagger, business feature modules, repository/database implementations, Gradle Tooling API, transport SDKs, logging frameworks, and Diagnostics implementation modules are prohibited.

## 3. Ownership tree

```text
ApplicationEventRuntime
  └── EventHubRegistry (optional, explicit multi-Hub owner)
       └── FlowEventHub
            └── EventDomain [APPLICATION]
                 ├── Account / Window / Session domains
                 └── Workspace
                      └── Project
                           ├── Document / File
                           ├── BuildTask [EXT]
                           ├── TerminalSession [EXT]
                           ├── DebugSession [EXT]
                           └── LanguageServer [EXT]
```

Every Domain owns four bounded lifecycle registries: SubscriptionGroup, OperationLifecycleRegistry, PendingRequestRegistry, and ResourceLeaseRegistry. A Hub owns its Core ScopedEventBus adapter, Domain registry, optional per-Hub observer, optional periodic sampler, and independent shutdown owner. No global singleton is permitted.

## 4. Lifecycle state machines

### Hub
`OPEN → CLOSING → CLOSED`. Concurrent close callers observe one shared completion. Teardown order is sampler, Domains deepest-first, bus shutdown, Hub Job, final observation, observer close. A close initiated from the Hub's own Job subtree must fail fast. Parent cancellation initiates cleanup from an independently owned shutdown scope, never GlobalScope.

### Domain
`OPEN → CLOSING → CLOSED`. Entering CLOSING rejects new publish, subscribe, operation, request, and lease registration. Ancestor close marks the subtree CLOSING under the Hub registry lock, then releases descendants deepest-first. Teardown waits for in-flight publications, operations, requests, subscriptions, the Domain Job, leases, and finally Core scope release. A failed Core scope release is a teardown failure and must be propagated.

### Operation
`CREATED → QUEUED → RUNNING ↔ PAUSED`, with explicit terminal states `COMPLETED`, `FAILED`, `PARTIAL`, or `CANCELLED`. The worker is created by the business executor and must be a descendant of the Domain Job. Runtime tracks but never launches business work. Progress is monotonic, total work is immutable once set, and a worker that exits without an explicit outcome must not be treated as successful.

### Pending request
`PENDING → COMPLETING → COMPLETED | FAILED | TIMED_OUT | CANCELLED`. Exactly one terminal transition wins. Deadlines use an injected monotonic clock and are bounded to at most `Long.MAX_VALUE / 2` nanoseconds. Late and duplicate responses are rejected. Transport cancellation is invoked at most once. Caller cancellation performs cleanup in NonCancellable and then rethrows the original cancellation.

### Resource lease
`ACTIVE → RELEASING → RELEASED` or `UNAVAILABLE`. Release is idempotent; concurrent and later callers observe the same failure. Rejected duplicate or post-close registrations self-release in NonCancellable. Registry close releases leases in reverse acquisition order and aggregates all failures.

### Startup transaction
`NEW → STARTING → STARTED`, or `STARTING → ROLLING_BACK → ROLLED_BACK | ROLLBACK_FAILED | CANCELLED`. All step IDs are validated before side effects. Every successful step returns a compensation. All compensations run in reverse order under NonCancellable; rollback failures are retained. Caller CancellationException and JVM Error are rethrown unchanged with rollback failures suppressed.

## 5. Concurrency and hot-path rules

- Keep lock scopes narrow. Never call suspend functions while holding a JVM monitor; do not run external callbacks under registry locks.
- Hub and Registry health snapshots copy member references under their mutex, then sample members after releasing it.
- Do not use GlobalScope, polling loops, fixed sleeps as test barriers, or unbounded collections.
- Disabled observation must bypass `System.nanoTime()`, observation object allocation, and observer invocation.
- Preserve raw signed `System.nanoTime()` values. Use signed subtraction for elapsed/age comparisons; do not clamp timestamps to zero.
- Use one shared failure aggregation helper; avoid self-suppression.
- Public snapshots and failure lists must be defensive Java-level immutable copies.
- Domain close must cancel only Domain-owned in-flight publish children, not unrelated caller coroutines.

## 6. Monitoring and privacy

Metrics are fixed-cardinality by RuntimeEventKind and fixed delivery outcome. Latency uses a fixed six-bucket histogram. Trace storage is bounded to 1–4096 entries (default 256), and evictions saturating-increment a drop counter. Sampling is bounded to 30 seconds–24 hours (default 60 seconds); Scope aggregation is bounded. Diagnostic retention is memory-only, default 12 snapshots / one hour, hard cap 256.

Export is disabled by default and requires explicit consent. Export snapshots are allow-listed and exclude trace records, topic IDs, concrete scope IDs, payloads, Throwable/message text, paths, and account identity. Consent revocation must serialize against active sink writes; after revocation returns, no old export may still be writing. Runtime itself performs no file, database, network, or logging I/O.

## 7. Contracts integration

Domain contract helpers must resolve a real Contracts-owned catalog descriptor and validate:
- the descriptor's schema version against the topic schema version;
- the Domain's EventScopeType against the descriptor's allowed scope types;
- the metadata scope ID against the Domain's Core scope ID.

The current Contracts tree contains per-domain event declarations and ContractSchemaVersions, but no `DomainContractCatalog` or descriptor API. Therefore `DomainContractExtensions.kt` is intentionally blocked until that Contracts API is added and reviewed. Runtime must not create a parallel hard-coded catalog that can drift from Contracts.

## 8. Scope managers and optional extensions

Core managers cover Workspace, Project, Document, File, Account, Window, and Session. Plugin, BuildTask, TerminalSession, DebugSession, and LanguageServer managers remain [EXT] until real owner call sites exist. Recovery SPI, DomainCapabilities, and BatchSubscriptionOwner are also [EXT]. No empty facade or placeholder source file should be created merely to match a planned file count.

## 9. Verification and acceptance

Required command:

```bash
./gradlew :flow-event:flow-event-runtime:test :flow-event:flow-event-runtime:check
```

Acceptance additionally requires deterministic race tests for Hub/Domain close, SubscriptionGroup automatic eviction, Operation terminal outcomes, PendingRequest timeout/response/cancel races, ResourceLease reverse release and aggregation, Startup rollback, monitoring consent revocation, and plugin unload GC when the corresponding extension is enabled. No fixed sleep may be used as a concurrency barrier.

## 10. Current implementation audit — 2026-12-19

Working branch: `feat/flow-event-runtime-r1-hardening`.

Implemented in this branch:
- Shared `internal/FailureAggregation.kt`, used by Hub, Hub Registry, Domain, SubscriptionGroup, PendingRequestRegistry, ResourceLeaseRegistry, and ScopeLifecycleManager.
- Dedicated `ScopeManagerState.kt` and `RequestRegistryState.kt` source files.
- Disabled-observer fast path: no start timestamp is captured and no observation is allocated or dispatched when the observer is `RuntimeEventObserver.NONE`.
- Hub Registry lookup evicts entries whose Hub is no longer OPEN.
- Pending request timeout is constrained to `1..Long.MAX_VALUE/2` nanoseconds before deadline addition.

Outstanding:
- Contracts-owned `DomainContractCatalog` and descriptor types are absent; DomainContractExtensions is blocked on that prerequisite.
- Runtime test tree currently has 9 test files versus the 14-file target map. File count alone is not acceptance; missing coverage must be implemented.
- The full R1–R4 matrix, exact-head Gradle verification, host composition-root verification, and device-side overhead measurements remain unaccepted.
- No durable delivery, persistence, cross-process recovery, or exactly-once guarantee is implemented.

Source counts on this working branch after the R1 source extraction: 67 production Kotlin files and 9 test Kotlin files. Planned EXT files are intentionally not created without real call sites. These counts are a tree inventory, not a quality or test-pass claim.


### R1 follow-up correction

- `EventHubRegistry.find` now hides a non-OPEN Hub from lookup without removing it from the registry's ownership collection. This is deliberate: `EventHubRegistry.close` must still await the Hub's shared close completion and propagate an independently initiated Hub shutdown failure.
- Automatic SubscriptionGroup eviction is still blocked on the Core completion-aware subscription contract being merged from PR #658. The Runtime branch is based on main and does not pretend the current main-branch `SubscriptionHandle` exposes a completion callback. After Core PR #658 is integrated, Runtime must register completion callbacks and add the 1,000-cycle zero-residual test.
