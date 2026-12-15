# Phase 5/7 Production Plan — Navigation surfaces adaptive behavior

> Production source responsibility map for ZeroStudio core/actions PR #632. Test-source planning and development remain deferred until all production maps and plans pass the Gate.

## Scope and responsibility

扩展ActionNavigationBar/Rail/Drawer/Tabs；只呈现ActionTree items，不是Screen Host/backstack。Selection/badge/enabled/reselect/overflow从host输入；breakpoint/window class与selected owner归host。覆盖compact/medium/expanded、fold/unfold、split/freeform、RTL、fontScale、badge overflow、selected item removed、tree stale、focus与reselect repeat。

## Implementation discipline

This is planning, not implementation or acceptance evidence. Candidate files require current Tree/API-gap audit and a real caller/consumer. No Demo, placeholder success, empty Provider, compatibility Facade/Adapter, duplicate navigation stack or unbounded state. Core JVM stays free of Android/Compose; mutations remain at feature resource owners. Sync roadmap and aggregate maps as production code progresses.
