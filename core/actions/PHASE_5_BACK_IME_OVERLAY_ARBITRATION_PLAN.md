# Phase 5/7 Production Plan — Back/IME/Overlay Arbitration

> Production source responsibility map for ZeroStudio core/actions PR #632. Test-source planning and development remain deferred until all production maps and plans pass the Gate.

## Scope and responsibility

单一Host owner仲裁Back；一次事件只hide IME、dismiss overlay或pop entry其一。Predictive Back progress/cancel不提前pop，commit才执行。现有NavigationHost/ScreenNavigator与ActionDialog/BottomSheet renderer。Conditional AndroidBackDispatcherBridge、ComposePredictiveBackHandler、ComposeOverlayHost。覆盖IME、nested Dialog/Sheet、Escape、system gesture cancel/commit、focus菜单、overlay disabled、快速重复Back、owner detach。禁止多个handler竞争或dismiss隐式cancel task。

## Implementation discipline

This is planning, not implementation or acceptance evidence. Candidate files require current Tree/API-gap audit and a real caller/consumer. No Demo, placeholder success, empty Provider, compatibility Facade/Adapter, duplicate navigation stack or unbounded state. Core JVM stays free of Android/Compose; mutations remain at feature resource owners. Sync roadmap and aggregate maps as production code progresses.
