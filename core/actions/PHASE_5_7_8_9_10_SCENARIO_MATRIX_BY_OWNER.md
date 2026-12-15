# Phase 8/9/10 Production Plan — Scenario Matrix by Owner

> ZeroStudio core/actions PR #632; production-source planning and responsibility map only. Test-source work remains deferred.

## Scope and responsibility

Navigation覆盖destination/entry/project/window、attach/recreate/restore/close、host unavailable/schema mismatch/result duplicate、Back/IME/focus与payload bounds。Renderer覆盖tree revision/recompose/dispose、pending/error/cancel、keyboard/mouse/touch/TalkBack/RTL与search/frame bounds。Editor覆盖document/session、readonly/stale/clipboard budget、selection/cursor与bounded text。LSP覆盖server restart/capability/partial edits；FileTree覆盖URI grant revoke/external deletion/collision/partial；Terminal覆盖process exit/permission/timeout/output cap/redaction；Build覆盖daemon/sync/retry/artifact；Debugger覆盖target detach/exit；Git覆盖auth/offline/conflict/credential redaction；Designer/AI/extensions覆盖revision/budget/consent/unload/untrusted input。N/A必须写理由。仅生产规划，不是test-source map。

## Status discipline

This plan is not implementation or acceptance evidence. Feature provider candidates require verified resource owner, real caller/consumer, stable action IDs/schema, revision/scope, typed gateway, permission, idempotency, cancellation/error/partial semantics and deterministic lifecycle. Retire only after caller/reference evidence. No Demo, placeholder success, empty Provider, compatibility Facade/Bridge, or unmeasured performance claims.
