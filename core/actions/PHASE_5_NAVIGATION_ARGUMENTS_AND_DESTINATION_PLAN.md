# Phase 5/7 Production Plan — Destination 与 Argument Schema

> Production source responsibility map for ZeroStudio core/actions PR #632. Test-source planning and development remain deferred until all production maps and plans pass the Gate.

## Scope and responsibility

Destination identity 与 ScreenEntry identity分离；argument schema typed/versioned/serializable/bounded。Core不得承载Android平台对象、Throwable、大文本或资源句柄。现有责任：navigation/DestinationDefinition.kt、DestinationRegistry.kt、NavigationRequest.kt、NavigationHost.kt、ScreenNavigator.kt（EXTEND/API-gap audit）。Conditional: ArgumentCodec、HostCapabilities、HostFailure。覆盖多项目多窗口、同Destination多实例、unknown/corrupt/oversize参数、schema升级、Host capability缺失、provider unregister、deep link失败。先审API再补validation/failure mapping/scope fence；无consumer不新增。

## Implementation discipline

This is planning, not implementation or acceptance evidence. Candidate files require current Tree/API-gap audit and a real caller/consumer. No Demo, placeholder success, empty Provider, compatibility Facade/Adapter, duplicate navigation stack or unbounded state. Core JVM stays free of Android/Compose; mutations remain at feature resource owners. Sync roadmap and aggregate maps as production code progresses.
