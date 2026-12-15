# Phase 5/7 Production Plan — Host Registry 与 Platform Adapters

> Production source responsibility map for ZeroStudio core/actions PR #632. Test-source planning and development remain deferred until all production maps and plans pass the Gate.

## Scope and responsibility

实际app/navigation owner负责Android adapters，不预设Actions建立独立栈。现有Core contracts NavigationHost/DestinationRegistry/NavigationRequest/ScreenNavigator。Conditional候选AndroidActionHostRegistry、Activity/Fragment/ViewNavigationHostAdapter、AndroidNavigationResultBridge、AndroidSavedStateBridge、AndroidBackDispatcherBridge、AndroidHostLifecycleBinding、AndroidNavigationErrorMapper。匹配capability/scope/priority/generation；处理Activity task/result、Fragment state-saved、viewLifecycleOwner、ComposeView attach/detach、Host replace/unregister、window split/freeform。先owner/caller inventory。

## Implementation discipline

This is planning, not implementation or acceptance evidence. Candidate files require current Tree/API-gap audit and a real caller/consumer. No Demo, placeholder success, empty Provider, compatibility Facade/Adapter, duplicate navigation stack or unbounded state. Core JVM stays free of Android/Compose; mutations remain at feature resource owners. Sync roadmap and aggregate maps as production code progresses.
