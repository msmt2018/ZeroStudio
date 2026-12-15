# Phase 5/7 Production Plan — Atomic Renderer State 与 Semantics

> Production source responsibility map for ZeroStudio core/actions PR #632. Test-source planning and development remain deferred until all production maps and plans pass the Gate.

## Scope and responsibility

扩展ActionButton/Chip/ListItem/MenuItem/Submenu/Tooltip/IconButton（Tree核验）及Catalog。State从host snapshot读取enabled reason、checked/selected、pending、failure；不optimistic mutate、不持Handler/长期TaskOwner。Pending保持尺寸；dispatch rejected不得假报haptic/selection；terminal feedback唯一observer。覆盖rapid repeat、keyboard/D-pad/Switch Access/TalkBack、48dp、RTL、fontScale、contrast、reduced motion、no haptic hardware。

## Implementation discipline

This is planning, not implementation or acceptance evidence. Candidate files require current Tree/API-gap audit and a real caller/consumer. No Demo, placeholder success, empty Provider, compatibility Facade/Adapter, duplicate navigation stack or unbounded state. Core JVM stays free of Android/Compose; mutations remain at feature resource owners. Sync roadmap and aggregate maps as production code progresses.
