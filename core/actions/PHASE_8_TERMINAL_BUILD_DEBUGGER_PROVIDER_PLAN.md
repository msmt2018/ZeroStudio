# Phase 7/8 Production Plan — Terminal/Build/Debugger

> ZeroStudio core/actions PR #632; production-source responsibility map. Test-source planning/development is explicitly deferred.

## Scope and source responsibilities

Terminal候选feature/terminal，Gateway归PTY/session owner；输出有界、process exit/approval/secret redaction。Build候选feature/build归orchestrator：variant/task discovery/run/cancel/retry/log/artifact、daemon/sync/lock/stale project/partial。Debugger候选feature/debugger归debug session owner：attach/detach/breakpoint/step/continue/pause/stack/variables、target exit/capability mismatch。真实owner/caller/consumer闭环才创建源码；禁止空Provider。

## Implementation discipline

Documented names are candidates unless Tree/API audit confirms path and gap. Require a real owner, caller, consumer, context/revision, typed gateway, permission/idempotency, cancellation/error and lifecycle contract before creating a Provider. No Demo, placeholder, empty Provider, compatibility bridge or unbounded state. Feature mutations stay in resource-owner modules. This plan is not acceptance evidence.
