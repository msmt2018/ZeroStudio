# PR #644 Runtime diagnostics composition audit — 2026-12-18

Repository: `msmt2018/ZeroStudio`  
Branch: `docs/flow-event-editor-mainline-audit`  
PR: #644  
Audit reference HEAD before this document commit: `ed406d08dfc264fdfb69a6e5c63a21e4915ee653`

## Scope

This increment closes the R9 source-wiring gap between Runtime monitoring primitives and the real Android application composition root. It does not claim R9 acceptance, exact-head compilation, binary API compatibility or device performance evidence.

## Production sources

Runtime production additions:

- `DiagnosticsExportConsent`: serializes consent checks/export writes/revocation.
- `DiagnosticsEventSnapshotProvider`: optional monitor snapshot boundary.
- `DiagnosticsRetentionPolicy`: count and monotonic-age bounds.
- `InMemoryDiagnosticsEventSink`: process-local bounded retention; no disk/network.
- `DiagnosticsSamplingPolicy`: 30-second minimum, 24-hour maximum, 60-second default, bounded scope count.
- `DiagnosticsEventSnapshot`: fixed-cardinality and aggregate-only export DTO.
- `DiagnosticsEventExporter`: consent-gated projection of monitor, Hub and Core aggregates.
- `ApplicationEventRuntime.startPeriodicSampling`: public owner-level access to the Hub-owned sampler.

Application sources:

- `SharedPreferencesDiagnosticsExportConsent`: default-off persisted consent bit only.
- `ConsentAwareRuntimeEventObserver`: lazy EventMonitor creation; clears retained monitor state on revoke.
- `ApplicationDiagnosticsController`: starts only after Runtime readiness, applies bounded Core Scope aggregation, stops/clears on revoke.
- `FlowEventRuntimeModule`: Hilt graph for consent, observer, exporter, retention sink, sampling policy and controller.
- `IDEApplication`: invokes `startIfConsented` after startup transaction commit.

## Operational policy

| Concern | Implemented policy |
|---|---|
| Consent | Disabled by default; explicit opt-in required |
| Monitor creation | Lazy; no monitor state while consent is disabled |
| Sampling cadence | 60s default; 30s hard minimum; 24h maximum |
| Initial delay | One sampling interval by default |
| Scope aggregation | 64 default; hard maximum 256; IDs are input-only |
| Retention | In-memory only; 12 snapshots / 1 hour defaults |
| Revocation | Serialized against in-flight export; cancel/join sampler; clear observer and sink |
| Export contents | Fixed metrics, latency histogram, Hub/Core aggregate counts, monotonic capture time |
| Excluded contents | Trace, Topic/Scope IDs, payloads, Throwable/message, paths, account/user identities |
| Persistence/transport | No disk, database, log, crash reporter or network sink |

Core aggregate counters are best-effort lifecycle diagnostics. They are not SharedFlow buffer occupancy, per-topic queue depth, delivery receipt, admission control or synchronization signals.

## Remaining acceptance

- No user-facing Settings control currently calls `ApplicationDiagnosticsController.setExportConsent`.
- `samplingDurationNanos` measures Core projection work and does not include Diagnostics sink latency.
- Target-device sampling/callback-cost evidence is not available.
- Exact-head Gradle compile, API compatibility and Android app verification are not available.
- R8 failure injection and teardown acceptance remain open.
- Contracts C1 remains partial.

No test source or test plan was added. This audit is production-source and documentation evidence only.
