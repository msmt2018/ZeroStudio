# Phase 7/8 Production Plan — LSP/FileTree/FileTabs/Project

> ZeroStudio core/actions PR #632; production-source responsibility map. Test-source planning/development is explicitly deferred.

## Scope and source responsibilities

feature/lsp,filetree,tabs,project仅为conditional路径，需真实owner/caller/consumer审计。LSP quickfix/refactor/format/import/definition/reference/symbol；document/diagnostic/server revision fence、restart/capability/timeout/workspace partial edits。FileTree/Project create/rename/delete/move/copy/paste/open/close/pin/reorder/sync、SAF/URI grant revoke、readonly/collision/external delete/multi-root/partial。Provider gate需typed Gateway/schema/scope/permission/idempotency/cancel/error/close contract。

## Implementation discipline

Documented names are candidates unless Tree/API audit confirms path and gap. Require a real owner, caller, consumer, context/revision, typed gateway, permission/idempotency, cancellation/error and lifecycle contract before creating a Provider. No Demo, placeholder, empty Provider, compatibility bridge or unbounded state. Feature mutations stay in resource-owner modules. This plan is not acceptance evidence.
