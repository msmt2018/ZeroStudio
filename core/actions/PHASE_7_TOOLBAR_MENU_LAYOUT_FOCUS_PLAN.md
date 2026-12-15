# Phase 5/7 Production Plan — Toolbar/Menu/Overflow/Focus

> Production source responsibility map for ZeroStudio core/actions PR #632. Test-source planning and development remain deferred until all production maps and plans pass the Gate.

## Scope and responsibility

扩展ActionToolbar/AdaptiveToolbar/LayoutPlanner/OverflowMenu/DropdownMenu/ContextMenu/SelectionToolbar及dispatched版本（Tree核验）。Mandatory/optional allocation与overflow order deterministic；nested menu anchor、focus transfer/restore、stale target fallback明确。覆盖窄窗、long localization、missing icon、nested submenu、RTL方向、Escape、hover/right-click、anchor离窗、resize、pending、focus target删除。

## Implementation discipline

This is planning, not implementation or acceptance evidence. Candidate files require current Tree/API-gap audit and a real caller/consumer. No Demo, placeholder success, empty Provider, compatibility Facade/Adapter, duplicate navigation stack or unbounded state. Core JVM stays free of Android/Compose; mutations remain at feature resource owners. Sync roadmap and aggregate maps as production code progresses.
