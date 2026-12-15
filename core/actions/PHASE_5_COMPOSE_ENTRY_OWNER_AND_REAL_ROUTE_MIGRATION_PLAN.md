# Phase 5/7 Production Plan — Compose Entry Owner 与真实 Routes

> Production source responsibility map for ZeroStudio core/actions PR #632. Test-source planning and development remain deferred until all production maps and plans pass the Gate.

## Scope and responsibility

Screen Entry按stable identity隔离LifecycleOwner、SavedStateRegistryOwner、ViewModelStoreOwner；Host负责create/restore/render/pop/close，recomposition不重复dispatch。Conditional ComposeScreenFactory/Entry/Host/EntryOwners/ResultEffect/OverlayHost。真实app routes/sidebar/settings/editor/project与Git AppScreenNavigator为caller audit；feature owner直接迁移，不并入Actions全局栈。覆盖多实例、window/project scope、factory unavailable、teardown、deep link、Back/result。

## Implementation discipline

This is planning, not implementation or acceptance evidence. Candidate files require current Tree/API-gap audit and a real caller/consumer. No Demo, placeholder success, empty Provider, compatibility Facade/Adapter, duplicate navigation stack or unbounded state. Core JVM stays free of Android/Compose; mutations remain at feature resource owners. Sync roadmap and aggregate maps as production code progresses.
