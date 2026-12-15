# Phase 7/8 Production Plan — Command Palette/Search/Recent/Shortcut

> ZeroStudio core/actions PR #632; production-source responsibility map. Test-source planning/development is explicitly deferred.

## Scope and source responsibilities

扩展ActionCommandPalette/QuickActions/SearchResults/RecentItems与Core Shortcut/Conflict/Registry/Scope/SequenceResolver。query/debounce/result cap/recent retention有界；chord定义prefix timeout/fallback/mismatch/KeyDown repeat/KeyUp/IME/focus/scope。覆盖empty/huge results、provider churn、stale revision、IME Search、Escape、rapid query、shortcut conflicts、多project/window；palette dispatch selected interactable result。

## Implementation discipline

Documented names are candidates unless Tree/API audit confirms path and gap. Require a real owner, caller, consumer, context/revision, typed gateway, permission/idempotency, cancellation/error and lifecycle contract before creating a Provider. No Demo, placeholder, empty Provider, compatibility bridge or unbounded state. Feature mutations stay in resource-owner modules. This plan is not acceptance evidence.
