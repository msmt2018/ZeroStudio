# Phase 7/8 Production Plan — Dialog/Sheet/Picker/SidePanel

> ZeroStudio core/actions PR #632; production-source responsibility map. Test-source planning/development is explicitly deferred.

## Scope and source responsibilities

扩展ActionDialog、ActionDialogPicker、ActionDestructiveConfirmationDialog、ActionBottomSheet与catalog sidepanel/picker源。Host持validation/async task/state；Renderer明确focus trap/restore、IME inset、Back/dismiss arbitration。异步确认只dispatch一次，dismiss不隐式cancel owner task。覆盖single/multi choice、search/empty/large options、max-selection removal、IME/outside click、gesture cancel、recreation、pending/failure/partial、owner detach。

## Implementation discipline

Documented names are candidates unless Tree/API audit confirms path and gap. Require a real owner, caller, consumer, context/revision, typed gateway, permission/idempotency, cancellation/error and lifecycle contract before creating a Provider. No Demo, placeholder, empty Provider, compatibility bridge or unbounded state. Feature mutations stay in resource-owner modules. This plan is not acceptance evidence.
