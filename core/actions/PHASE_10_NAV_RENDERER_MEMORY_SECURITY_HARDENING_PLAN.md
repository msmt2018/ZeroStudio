# Phase 8/9/10 Production Plan — Navigation/Renderer/Memory/Security Hardening

> ZeroStudio core/actions PR #632; production-source planning and responsibility map only. Test-source work remains deferred.

## Scope and responsibility

Navigation/Host负责restore transaction/result exactly-once/Back/teardown；ComposeActionHost/State负责stale dispatch与resolution cancel；Toolbar planner/Palette/Search/Motion/Haptic负责bounded layout/local recomposition/interruptible motion/haptic rate limits；feature Gateway负责bounded IO/permission/retry/redaction。检查entry/provider/task/collector/listener/VMStore retain paths与deterministic close。日志不记录clipboard全文、terminal secrets、Git credentials、AI prompts/tokens、file content。指标先baseline后阈值。

## Status discipline

This plan is not implementation or acceptance evidence. Feature provider candidates require verified resource owner, real caller/consumer, stable action IDs/schema, revision/scope, typed gateway, permission, idempotency, cancellation/error/partial semantics and deterministic lifecycle. Retire only after caller/reference evidence. No Demo, placeholder success, empty Provider, compatibility Facade/Bridge, or unmeasured performance claims.
