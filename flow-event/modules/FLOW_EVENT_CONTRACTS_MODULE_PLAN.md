# Flow Event Contracts — Production Development Plan

> Document role: normative module implementation plan. The file-level inventory is maintained separately in [FLOW_EVENT_CONTRACTS_SOURCE_MAP.md](./FLOW_EVENT_CONTRACTS_SOURCE_MAP.md).
>
> Scope: \`:flow-event:flow-event-contracts\` in \`ZeroStudio/flow-event/\`.
>
> Package root: \`com.zerostudio.idea.flow.event.contracts\`.
>
> Review baseline: 2026-12-15; main HEAD observed as \`f29baf6b745d816a4e55c054bead59c2a4348a9c\`. The 18 domain contract source files and the first subscription test are already present. Their presence is not proof of full domain coverage, producer/consumer integration, or exact-head Gradle acceptance.

## 1. Purpose

The Contracts module defines the stable, strongly typed vocabulary used when independent ZeroStudio features need to communicate through Flow Event Core.

It describes **what happened, what state snapshot was observed, what operation is progressing, and what outcome was reached**. It does not perform the operation.

The module must remain small enough to be a reusable API boundary and strict enough that downstream modules can depend on its event semantics without importing feature implementations.

### 1.1 Required outcomes

1. A stable topic and payload vocabulary for the 18 business domains defined by the parent plan.
2. Explicit Fact / State Snapshot / Progress / Command Request / Terminal Outcome semantics.
3. Stable identifiers, revisions, correlation fields, failure categories and bounded metadata.
4. Domain ownership and producer/consumer evidence for every public contract.
5. Predictable scope mapping, ordering expectations, cancellation semantics and privacy boundaries.
6. Source and binary API compatibility controls for downstream modules.
7. Deterministic unit tests and consumer compilation tests.
8. A source map that distinguishes existing files from conditional future files.

### 1.2 Non-goals

Contracts is not:
- a second EventBus, Hub, registry, dispatcher, subscription manager or Flow implementation;
- a runtime scheduler, command executor, coroutine scope owner or retry engine;
- a Repository, database, transaction manager, cache or authoritative state store;
- an Android, Compose, Activity, Fragment, View, Context or platform callback adapter;
- a terminal output transport, document delta journal, LSP transport, WebSocket client or AI token-stream transport;
- an IPC protocol, durable queue, event store or cross-process serialization layer by default.

Simple component-local interactions remain callbacks and local state. UI state remains owned by the relevant ViewModel / Store / Repository. Database success is determined by the transaction result, not by event admission.

## 2. Normative architecture and dependency boundaries

### 2.1 Module graph

\`\`\`text
flow-event-core
  ├── flow-event-contracts
  │     ├── flow-event-runtime
  │     └── flow-event-editor
  └── flow-event-android

flow-event-testing       (test support; not an app runtime dependency)
flow-event-benchmark     (isolated benchmark module)
flow-event-diagnostics   (diagnostic tooling; not a business payload dependency)
\`\`\`

The dependency graph must remain acyclic.

The Contracts module may expose Core types through its public API and therefore keeps Core as an \`api(project(":flow-event:flow-event-core"))\` dependency. It must not depend on Android, Compose, Editor implementation, Runtime, Repository, database, Gradle runtime, PTY, Git implementation or AI provider SDKs.

Runtime and Editor may depend on Contracts. They own coordination and feature-specific behavior respectively. Android adapters may consume Core directly; they must not be made a prerequisite of Contracts.

### 2.2 Existing Gradle configuration

The current module is a Kotlin/JVM Java Library using the repository's Kotlin JVM plugin and shared Java toolchain configuration. Preserve the existing convention unless a verified build requirement demands a change.

Expected task surface:

\`\`\`bash
./gradlew :flow-event:flow-event-contracts:compileKotlin
./gradlew :flow-event:flow-event-contracts:compileTestKotlin
./gradlew :flow-event:flow-event-contracts:test
./gradlew :flow-event:flow-event-contracts:check
\`\`\`

Do not add Android plugins or Compose dependencies to this module. Add serialization, reflection, code generation or additional runtime dependencies only after a concrete cross-module use case and compatibility review.

## 3. Contract semantics

Every public event type must document one primary semantic category. A type may carry supporting metadata, but it must not ambiguously combine a request, a state snapshot and a completed fact.

| Category | Meaning | Naming guidance | Authority |
|---|---|---|---|
| Fact | A domain action or transition has already occurred | \`Created\`, \`Opened\`, \`Committed\`, \`Changed\` | Producer confirms the fact |
| State snapshot | A point-in-time view of domain state | \`State\`, \`Snapshot\` | Owner's StateFlow / Store remains authoritative |
| Progress | A non-terminal update for an identified operation | \`Progress\`, \`ProgressUpdated\` | Executor owns progress cadence |
| Command request | A request for another owner to perform work | \`Requested\`, \`Request\` | Receiver decides acceptance and execution |
| Terminal outcome | A request or operation has reached a final result | \`Completed\`, \`Failed\`, \`Cancelled\`, \`Rejected\` | Executor confirms terminal outcome |

Rules:

- Do not name a request \`Completed\` or emit a completion fact before the operation succeeds.
- Do not turn every callback or local UI action into a public event.
- A state snapshot is not an event log and does not promise every intermediate transition.
- A progress event is not a terminal result.
- Cancellation is distinct from failure. It must not be silently mapped to \`INTERNAL\`.
- An event topic's Core \`schemaVersion\`, a domain \`EventVersion\` / revision, and a delivery \`EventSequence\` are different concepts. Never substitute one for another.
- Correlation and causation identifiers connect operations; they do not imply ordering, authorization, deduplication or acknowledgement.

## 4. Topic and payload design rules

### 4.1 Topic design

- Each domain owns one stable typed topic root unless real isolation or independent compatibility requirements justify a separate topic.
- Preserve the existing domain topic object and stable topic ID once downstream consumers depend on it.
- A topic ID must not be reused for a different payload root.
- Topic schema version changes only when the topic contract's compatibility policy requires it; document the reason and migration path.
- Topic naming and payload type names must be stable, domain-qualified and collision-free.
- Do not create a topic for every event class merely to increase topic count.

### 4.2 Payload shape

Public payloads must be immutable Kotlin values:
- use stable value-class identifiers for domain identity;
- use enums or sealed types for finite state transitions;
- use explicit nullable values only where absence has a defined meaning;
- avoid mutable collections, mutable domain objects, arbitrary \`Any?\`, platform objects and implementation types;
- use bounded strings and safe error categories;
- use IDs, ranges, cursors or handles for large data instead of embedding large content;
- keep domain-specific fields in their owning domain rather than introducing a universal event bag.

Do not place Activity, Fragment, View, Context, Intent, WebView, Editor instance, File descriptor, open stream, ClassLoader, Repository implementation, Throwable, raw HTTP headers or credentials in a payload.

### 4.3 Identity and revision

Use the existing strongly typed identifiers in \`common/Identifiers.kt\` where they accurately model identity. Add a new identifier only when a distinct lifecycle or ownership boundary exists.

- IDs identify domain entities or operations; they are not secrets.
- Domain revision describes the version of domain state.
- Core event sequence describes delivery ordering within the Core partition.
- Topic schema version describes payload contract compatibility.
- Do not use wall-clock timestamps as ordering tokens.
- Use UTC wall-clock time for externally meaningful instants and monotonic time for durations/deadlines; keep time fields out of payloads when Core metadata already provides the required fact.

### 4.4 Scope mapping

Each producer must map its event to a Core \`ScopeId\` / \`EventScope\` that reflects the owner boundary. The mapping belongs in the producer or Runtime adapter, not in this module.

Typical scope hierarchy may include application → workspace → project → repository / document / editor instance / operation, but a hierarchy must only be introduced where the actual owner lifecycle and consumer visibility require it.

Do not duplicate the complete scope tree in payload fields. Include domain IDs only when consumers need to identify the affected entity independently of delivery metadata.

### 4.5 Ordering, backpressure and delivery

Contracts describes payload meaning; Core owns delivery semantics.

- Do not promise global ordering across unrelated topics, scopes, partitions or publishers.
- State the required ordering boundary in the event's KDoc when a consumer depends on it.
- Core admission (\`Accepted\`) is not handler completion or business acknowledgement.
- SharedFlow broadcast, StateFlow latest-value state and Channel competing-consumer FIFO are different primitives. Contracts must not imply interchangeable semantics.
- Do not expose silent lossy overflow as a business guarantee.
- High-frequency output, document deltas, profiler samples and model token chunks require feature-owned streams or batches, not unbounded public event payloads.
- Contracts must not claim persistence, replay after process death, per-consumer ACK, retry, exactly-once or durable delivery.

## 5. Common field and privacy standard

| Concern | Standard |
|---|---|
| Entity identity | Strongly typed stable ID |
| Operation identity | OperationId / TaskId / RequestId where the operation truly exists |
| Correlation | CorrelationId and CausationId through Core metadata when available |
| Domain state | EventVersion / domain revision, never delivery sequence |
| Progress | Non-negative completed units; optional total not smaller than completed |
| Failure | Stable FailureCode / category plus safe bounded message only when needed |
| Large payload | ResourceId, cursor, range, page or stream handle |
| Source | Module/provider identity, not a mutable implementation object |
| Privacy | No credential, secret, raw PII, document body, prompt, terminal output or full network headers by default |
| Time | Use Core metadata unless domain semantics require a separate timestamp |

### 5.1 Sensitive data exclusions

Never put these into shared contracts or default diagnostics:
- passwords, private keys, access/refresh tokens, cookies, Authorization values, signing material or raw credentials;
- full AI prompts, private conversation context, model tokens or tool arguments containing user data;
- full document text, source-code buffers, selection contents or complete document snapshots;
- raw terminal stdout/stderr chunks or shell command secrets;
- full HTTP request/response headers, bodies or URLs containing credentials;
- raw file paths outside the workspace boundary where they disclose private locations;
- Activity, View, Context, WebView or other objects that retain a platform lifecycle.

A safe ID is not a substitute for access control. Correlation IDs are not authorization tokens.

### 5.2 WorkspacePath validation

The current implementation rejects blank values, absolute paths, drive-prefixed paths, control characters, parent traversal segments and values above its documented length bound.

Before treating it as a security boundary, add tests for slash normalization, UNC-like inputs, URI-like inputs, dot segments, repeated separators and platform-specific edge cases. Keep validation lexical and workspace-relative; actual filesystem canonicalization and symlink containment belong to the filesystem owner.

### 5.3 Progress and terminal invariants

Where a domain models an operation lifecycle, enforce these rules in the producer and validate them in tests:

\`\`\`text
QUEUED? → STARTED → PROGRESS* → (COMPLETED | FAILED | CANCELLED | CONFLICT)
\`\`\`

- A terminal outcome is emitted at most once for one operation ID.
- Progress must not be emitted after a terminal outcome.
- A terminal outcome must identify the operation and its domain owner.
- A total count, when present, must be consistent with completed units.
- A retry is a new attempt or an explicitly modelled retry transition; it must not silently reopen a terminal operation.
- Do not force this state machine onto simple facts that are not operations.

## 6. Eighteen-domain contract coverage

The following 18 domains are the fixed business map from the parent plan. They are not a mandate to create every candidate type. A public type is admitted only after a real producer, consumer, owner, scope, frequency, payload and privacy review are recorded.

| # | Domain | Contract families | Main boundary |
|---:|---|---|---|
| 01 | IDE Interaction | navigation, window, dialog, tab, panel, menu and cross-module action facts | Local control callbacks stay local; only cross-module coordination is public |
| 02 | Editor | document lifecycle, dirty/save facts, editor instance lifecycle, coarse document state | High-frequency text deltas, revision gates and journals remain in Editor |
| 03 | Workspace / File | workspace lifecycle, file facts/operations, watcher, filesystem, file tree, recent files and metadata | File handles and filesystem operations stay with Workspace/File owners |
| 04 | Project / Module / Build | project/module lifecycle, Gradle sync, build/task/compilation outcomes, dependencies, artifacts and environment | Build executor owns task execution and logs |
| 05 | Terminal / Shell / ADB / Fastboot | terminal/session lifecycle, command outcome, PTY lifecycle, device bridge facts, output availability metadata | Raw output and input use terminal-owned streams |
| 06 | Debugger / Profiler / Runtime / Inspection | debugger, breakpoint, process, inspection, profile batch, memory pressure and performance threshold facts | High-frequency samples remain batches or dedicated streams |
| 07 | Network / HTTP / WebSocket | connectivity, request outcome, transfer lifecycle, WebSocket state | Never publish credentials, full headers or response bodies |
| 08 | Database / Storage / Cache / Persistence | storage availability, storage operation, cache, snapshot and persistence facts | Repository and transaction remain authoritative |
| 09 | Settings / Configuration / Theme | preference/configuration/theme/feature flag changes and snapshots | State owner remains Settings/Repository |
| 10 | Plugin / Extension / Service / Provider | plugin and extension lifecycle, capability, provider and service state | No ClassLoader, plugin instance or secret |
| 11 | LSP / Language Server | server lifecycle/capability, request outcome, diagnostics revision | Request cancellation and stale-response gate remain LSP/Editor responsibilities |
| 12 | Git / Version Control | repository/branch, Git operation, stash and conflict facts | Repository scope and redacted remote identity |
| 13 | Search / Index / Symbol / Workspace Scan | search lifecycle/result page, index lifecycle, symbol/index changes | Large results use paging/cursor/resource handles |
| 14 | AI Assistant / Conversation / Agent / Tool | conversation/message lifecycle, tool call, approval, agent and model stream progress/outcome | Private prompts, tokens and tool payloads stay out of public events |
| 15 | Notification / Permission / Authentication / Security | notification, permission, authentication, account/session and security warning facts | Stable identity only; no credential or raw PII |
| 16 | Preview / WebView / Design / Layout | preview lifecycle, navigation outcome, design selection/property and resource facts | No WebView or renderer object |
| 17 | Application / Lifecycle / Resource | application/component/resource lifecycle, system pressure and app mode | Platform lifecycle objects never enter payloads |
| 18 | Collaboration / Remote / Synchronization | remote session, membership, presence, sync and conflict facts | Do not imply CRDT/OT unless a separate implementation proves it |

### 6.1 Domain implementation order

The implementation order is dependency- and evidence-driven, not a requirement to complete all 18 domains in one batch.

1. **Foundation and Core gates** — close Core exact-head acceptance and P0 legacy EventBus audit; validate the existing IDs and topic API.
2. **Editor integration boundary** — preserve the existing Editor adapter in \`:editor-core:editor-runtime\`; use Contracts only for coarse cross-module facts. Do not duplicate text transactions or high-frequency document deltas.
3. **Workspace / File (03)** — connect real file/workspace producers and consumers; verify watcher and rename/delete lifecycle.
4. **Project / Build (04)** — connect project, module, sync, task and artifact facts; separate operation ID and terminal result.
5. **Settings (09)** — connect settings changes without making events the source of truth.
6. **Application / Lifecycle (17)** — connect resource and application facts without retaining platform owners.
7. **Terminal (05), Network (07), Storage (08), Git (12), Search (13)** — operation and progress domains; establish bounded output and redaction.
8. **Debugger (06), Plugin (10), LSP (11), AI (14), Security (15), Preview (16), Collaboration (18), Interaction (01)** — integrate only after producer/consumer evidence and privacy review.
9. **Compatibility and consolidation** — freeze stable API, run downstream compilation, audit unused contracts and remove speculative types.

A domain may move later or be split into smaller batches when its real feature owner is not ready. Do not fabricate producers or consumers to satisfy a checklist.

## 7. Cross-cutting contract families

The parent plan identifies seven cross-cutting families. They remain attached to their domain owners and do not create seven additional business domains.

| Family | Ownership |
|---|---|
| Account / Session | Security/Auth domain; other domains reference stable IDs |
| Operation | Concrete executor domain; Runtime only owns truly shared cross-domain lifecycle coordination |
| Resource | Workspace/File, Storage, Preview or Lifecycle owner |
| Configuration / Feature Flag / Runtime Mode | Settings |
| Telemetry Consent / Audit | Security / Privacy; diagnostic measurements belong to Diagnostics |
| System Pressure / App Mode | Runtime/Performance and Application/Lifecycle owners |
| Messaging / In-app Notification | Notification/Security owner |

Do not create a global unowned \`CommonEvents\` bucket. Cross-cutting means shared vocabulary or fields, not ownerless event publication.

## 8. Producer / consumer admission process

Before adding or expanding a public event, record the following evidence in the domain's implementation issue or review:

1. Domain owner and source module.
2. Actual producer call site and the point at which the fact becomes true.
3. At least one real consumer in another component/module, or a documented cross-module coordination requirement.
4. Core topic and scope mapping.
5. Event category and state transition.
6. Event frequency, expected burst, payload size and whether a dedicated stream is required.
7. Ordering boundary and whether consumers need every transition or only the latest state.
8. Cancellation, failure, retry and terminal-outcome behavior.
9. Privacy classification and redaction rule.
10. Compatibility impact and tests.

If the event has one local consumer and no cross-module coordination need, keep it local. If no real producer or consumer exists, keep the candidate in documentation; do not create an empty type.

## 9. Testing and verification strategy

### 9.1 Contract unit tests

- All public domain topic IDs are unique.
- Each topic is bound to the intended root event type and schema version.
- Each representative event can be published and received through the Core API.
- Constructors reject invalid IDs, paths, progress and impossible state combinations.
- Cancellation remains distinct from failure.
- Terminal outcomes are unique and progress does not follow terminal state where the producer owns that lifecycle.
- No mutable collection or platform implementation type leaks into public payloads.
- Redaction rules are testable without logging sensitive payload values.

### 9.2 Domain test structure

Keep the existing aggregate smoke test as a topic registry / integration sanity test. Add focused tests by domain or by coherent contract family when meaningful; do not split tests mechanically into 18 empty files.

Test cases should cover:
- stable topic identity and schema version;
- required IDs and scope references;
- legal/illegal transition combinations;
- request/result correlation;
- progress monotonicity and terminal behavior;
- stale revision handling where the domain contract includes revisions;
- safe error categories and redacted diagnostics;
- payload size boundaries for metadata-only events;
- cancellation and retry semantics.

### 9.3 Build and consumer verification

Required before marking the module accepted:

\`\`\`bash
./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check
./gradlew :flow-event:flow-event-contracts:compileKotlin
./gradlew :flow-event:flow-event-contracts:test :flow-event:flow-event-contracts:check
\`\`\`

After Runtime and Editor consumers are available, compile them against the public Contracts API:

\`\`\`bash
./gradlew :flow-event:flow-event-runtime:compileKotlin
./gradlew :editor-core:editor-runtime:compileDebugKotlin
\`\`\`

Run only tasks that exist in the checked-out Gradle graph. Record exact commit SHA, task, result and workflow URL. A source file existing, a workflow being queued, or an alternate offline compiler run is not an exact-head Gradle pass.

### 9.4 API compatibility

- Review public API changes as library API changes, not local refactors.
- Do not rename topic IDs, public payload types, enum entries or constructor fields casually.
- Add a new optional field only after evaluating Kotlin source compatibility, binary compatibility and downstream call sites.
- Prefer additive evolution; when a breaking change is unavoidable, document schema/API version, migration sequence and consumer updates.
- Do not introduce serialization compatibility promises until a serialization boundary is explicitly approved.

## 10. Implementation phases and gates

| Phase | Work | Exit gate |
|---|---|---|
| G0 — prerequisite audit | Exact-head Core compile/test/check; close Core concurrency, backpressure, close/cancel and scope-release regressions; complete P0 old EventBus call-site/dependency/lifecycle audit | CI evidence at the exact head; P0 audit matrix reviewed and closed |
| C1 — current Contracts baseline | Review all 18 current files, identifiers, topic IDs, field constraints and Gradle graph; reconcile docs with actual source | No undocumented public type; current source map matches Git tree |
| C2 — common semantics | Normalize KDoc categories, IDs/revisions, error and progress semantics, scope guidance and privacy checklist | Common contract tests pass; no duplicate identity or ambiguous lifecycle |
| C3 — foundational domains | Editor coarse facts, Workspace/File, Project/Build, Settings, Lifecycle | Real producer/consumer evidence; focused tests and downstream compile |
| C4 — operation domains | Terminal, Network, Storage, Git, Search | Bounded stream decisions, operation lifecycle and redaction tests pass |
| C5 — complex domains | Debugger, Plugin, LSP, AI, Security, Preview, Collaboration, Interaction | Domain-owner review, cancellation/revision semantics and privacy tests pass |
| C6 — compatibility and release | Public API review, consumer compile, docs/source map sync, remove unused speculative types | Definition of Done satisfied; exact-head CI green |

G0 is a hard gate for new production integration and migration. Documentation may be improved while gates are open, but do not use that work to imply Core or legacy migration acceptance.

## 11. Definition of Done

A domain or contract family is complete only when all applicable items are true:

- [ ] Every public type has KDoc, semantic category, owner and scope expectations.
- [ ] Every public topic has a stable unique ID and reviewed schema version.
- [ ] Producer call sites emit only after the fact is authoritative.
- [ ] At least one real consumer or justified cross-module use exists.
- [ ] Payloads are immutable, bounded and free of platform objects/secrets.
- [ ] Revision, correlation, ordering and cancellation semantics are documented.
- [ ] Progress and terminal invariants are tested where applicable.
- [ ] Privacy/redaction tests and safe diagnostics are in place.
- [ ] Focused unit tests and downstream compile checks pass at the exact head.
- [ ] Source map, parent development plan and module plan are synchronized.
- [ ] No placeholder implementation, fake producer or speculative public type remains.

Module-level completion additionally requires the full Contracts task set, Core gate, API compatibility review and a clean consumer dependency graph.

## 12. Repository workflow and maintenance rules

- Work in \`flow-event/\`; do not create another event infrastructure under a business feature.
- Continue one long-lived implementation line and one active PR at a time.
- Work module-by-module and close the current module's acceptance gate before expanding the next module.
- Each implementation round should finish 5–20 complete production/test source files when code work is requested; do not count empty placeholders or partial stubs.
- Keep the plan and standalone source map synchronized in the same change as source additions/removals.
- Do not weaken assertions to make a failing test green. Fix the fixture or implementation and preserve the invariant.
- Do not claim performance, memory-retention or delivery guarantees without measured evidence.
- Keep old EventBus modules until the P0 audit and staged migration acceptance are complete. No \`flow-event-compat\` module is to be introduced.

## 13. Current baseline and open risks

### Confirmed repository facts

- The module is registered as \`:flow-event:flow-event-contracts\`.
- Its current build file applies \`java-library\` and the repository Kotlin JVM plugin, uses the shared Java toolchain, exports Core with \`api(project(...))\`, and uses JUnit for tests.
- The current source tree contains 18 domain aggregate files, \`common/Identifiers.kt\`, and \`DomainTopicSubscriptionTest.kt\`.
- The current test checks topic ID uniqueness, representative typed delivery for all 18 topics, workspace path/progress validation and selected cancellation/failure semantics.
- The module plan records an offline alternate-toolchain run of 25 Contracts/Runtime tests; this is not a substitute for the repository's locked Kotlin 2.4.21 Gradle/JUnit verification.
- The root plan and P0 audit still record legacy EventBus dependencies/call sites and outstanding lifecycle/build audit work.
- PR #636 was merged into main as merge commit \`a4193b4665df56734157b5886b88c45708760668\`. Merge status alone is not the Core acceptance gate.

### Open risks

1. Exact-head Core and Contracts Gradle acceptance must be rechecked against current main.
2. P0 legacy EventBus audit is not closed; production migration must not be inferred from Contracts source presence.
3. The first 18 topic roots do not prove all candidate event families are needed or correctly modelled.
4. Real producer/consumer wiring remains the decisive evidence for domain completion.
5. Current aggregate files may need splitting as real domain complexity grows; splitting is conditional, not a requirement to create empty files.
6. High-volume Editor, Terminal, Profiler, Network and AI streams must remain outside oversized general-purpose event payloads.

## 14. Source map

The authoritative file-by-file inventory is [FLOW_EVENT_CONTRACTS_SOURCE_MAP.md](./FLOW_EVENT_CONTRACTS_SOURCE_MAP.md). Update it whenever a production or test source file is added, renamed, moved or removed. The source map must label actual files separately from conditional future files.
