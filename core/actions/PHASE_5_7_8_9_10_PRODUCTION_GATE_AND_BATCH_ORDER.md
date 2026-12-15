# Phase 8/9/10 Production Plan — Production Source Gate 与 Batch Order

> ZeroStudio core/actions PR #632; production-source planning and responsibility map only. Test-source work remains deferred.

## Scope and responsibility

Gate每个源路径标注EXISTING/EXTEND/CONDITIONAL NEW/MIGRATE/RETIRE CANDIDATE/AUDIT ONLY、module、owner、caller、consumer、scenario、context/revision、lifecycle、failure policy。Interaction Design System逐component覆盖state/haptic/motion/semantics/focus/input/window。批次顺序：Phase5 contracts/actual host→lifecycle/back/result/restore/routes；Phase7 atomic/menu/navigation/dialog/palette/task/templates/accessibility parity；Phase8 Editor owner integration与caller migration→其余真实feature owners；Phase9 caller-first retire；Phase10 cross-layer hardening与measurement。测试源码地图/规划/开发严格后置于生产地图Gate；现有CI可用于构建根因修复，不绕过失败。

## Status discipline

This plan is not implementation or acceptance evidence. Feature provider candidates require verified resource owner, real caller/consumer, stable action IDs/schema, revision/scope, typed gateway, permission, idempotency, cancellation/error/partial semantics and deterministic lifecycle. Retire only after caller/reference evidence. No Demo, placeholder success, empty Provider, compatibility Facade/Bridge, or unmeasured performance claims.
