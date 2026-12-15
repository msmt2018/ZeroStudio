# Phase 8/9/10 Production Plan — Git/Designer/AI/Extensions

> ZeroStudio core/actions PR #632; production-source planning and responsibility map only. Test-source work remains deferred.

## Scope and responsibility

Git候选feature/git，mutations归PuppyGit :core:git与app owner；覆盖auth/offline/conflict/partial、credential redaction。Designer/Markdown/Preview由document owner持revision fence、preview invalidation、selection sync、parse/export failure、large input。AI归ChatAI session owner处理budget/quota/privacy/consent/untrusted input/cancel。Extensions归manager处理capability/version/permission/generation-safe unload/failure isolation。每个Provider需stable IDs/schema/context/Gateway/lifecycle证明。

## Status discipline

This plan is not implementation or acceptance evidence. Feature provider candidates require verified resource owner, real caller/consumer, stable action IDs/schema, revision/scope, typed gateway, permission, idempotency, cancellation/error/partial semantics and deterministic lifecycle. Retire only after caller/reference evidence. No Demo, placeholder success, empty Provider, compatibility Facade/Bridge, or unmeasured performance claims.
