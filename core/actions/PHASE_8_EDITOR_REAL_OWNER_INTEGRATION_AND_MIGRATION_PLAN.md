# Phase 7/8 Production Plan — Editor Real Owner Integration

> ZeroStudio core/actions PR #632; production-source responsibility map. Test-source planning/development is explicitly deferred.

## Scope and source responsibilities

已知EditorActionTrees与History/Selection/Clipboard Providers；Runtime owner包含EditorActionRuntime/SessionHandle/ContextResolver/ContextFactory/Selection-Clipboard-History Gateways；Android factory/EditorActionSurfaceHost/AndroidEditorClipboardPort/ComposeActionHost-State。关键gap：active editor owner真实创建关闭Runtime、attach EditorSession、提供Tree/Invoker/policy、挂载surfaces、消费context StateFlow。覆盖detach/reopen、project/window隔离、revision/secondary cursor stale、readonly、clipboard budget、task after pop、close race。

## Implementation discipline

Documented names are candidates unless Tree/API audit confirms path and gap. Require a real owner, caller, consumer, context/revision, typed gateway, permission/idempotency, cancellation/error and lifecycle contract before creating a Provider. No Demo, placeholder, empty Provider, compatibility bridge or unbounded state. Feature mutations stay in resource-owner modules. This plan is not acceptance evidence.
