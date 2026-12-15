# Phase 8/9/10 Production Plan — Registry/Tree/Execution Hardening

> ZeroStudio core/actions PR #632; production-source planning and responsibility map only. Test-source work remains deferred.

## Scope and responsibility

现有owners DefaultActionRegistry/ActionProviderRegistry/ActionTreeResolver/ActionDynamicGroupRegistry/ActionDispatcher/ActionTaskRegistry/ActionTaskOwner/ActionContext/ActionStateStore。硬化atomic snapshots/capacity/generation/duplicate IDs/provider isolation；tree depth/node bounds/deterministic order/cache invalidation/search paging；execution fairness/bounded queue/history/timeout/cancel latency/owner close/idempotency/retry taxonomy；context scope/revision/payload bounds。基准固定device/API/build/workload/dataset/warm-cold/repetitions后测p50/p95/p99、alloc、heap、queue/cancel latency，不先编造阈值。

## Status discipline

This plan is not implementation or acceptance evidence. Feature provider candidates require verified resource owner, real caller/consumer, stable action IDs/schema, revision/scope, typed gateway, permission, idempotency, cancellation/error/partial semantics and deterministic lifecycle. Retire only after caller/reference evidence. No Demo, placeholder success, empty Provider, compatibility Facade/Bridge, or unmeasured performance claims.
