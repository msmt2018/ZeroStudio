# Runtime identity and monitoring invariant audit — PR #644

## Runtime identity boundary

| Owner | Source | Validation |
|---|---|---|
| Hub | `hub/EventHubId.kt` | non-blank, max 256 chars, no ISO controls, no leading/trailing whitespace |
| Resource lease | `resource/ResourceLeaseRegistry.kt` | non-blank, max 256 chars, no ISO controls |
| Startup step | `startup/RuntimeStartupStep.kt` | non-blank, max 256 chars, no ISO controls |
| Failed startup step | `startup/RuntimeStartupException.kt` | same shared policy |
| Rollback step | `RuntimeStartupRollbackFailure` | same shared policy |

Shared implementation: `internal/RuntimeIdentifierValidation.kt`. It rejects invalid representations but does not trim, lowercase or otherwise normalize opaque IDs. EventHubId keeps its explicit boundary-whitespace rejection.

## Monitoring DTO invariants

- Saturating(successCount + failureCount) equals totalCount.
- The saturating sum of delivery outcomes cannot exceed totalCount; delivery outcomes are legal only for PUBLISH / TRY_PUBLISH.
- Saturating sum of latency bucket counts equals sampleCount.
- Monitor metric totals equal the latency histogram sample count; retained trace size cannot exceed that sample count.

These are structural DTO invariants, not queue occupancy/backpressure/consumer fairness evidence. R9 Core queue observation and Diagnostics export remain open. No test source or test plan was added.
