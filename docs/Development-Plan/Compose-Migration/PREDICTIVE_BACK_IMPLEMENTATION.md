# ZeroStudio 预测性返回：实现与验收

## 1. 设置项定义

设置项 key：`idepref_general_predictive_back`（`GeneralPreferences.PREDICTIVE_BACK_ENABLED`），默认值为 `true`。

该选项只控制 ZeroStudio 自己的应用内返回进度动画。它不控制 Android 系统预测性返回是否开启，不更改系统开发者选项，不得通过关闭系统手势来模拟关闭应用动画。

| 状态 | 应用内导航行为 | Android 系统行为 |
|---|---|---|
| 开启 | 收集手势进度并驱动当前设置页面的轻微缩放/位移，完成后 pop | 正常保留 |
| 关闭 | 普通 BackHandler 处理应用内 pop，不应用自定义 progress transform | 正常保留 |
| 根页面 | 不消费返回，交还系统 | 返回桌面/上一个 Activity |
| 手势取消 | progress 重置为 0，不执行 pop | 系统继续当前导航 |

## 2. 当前实现文件

- `utilities/preferences/src/main/java/com/zerostudio/idea/preferences/internal/GeneralPreferences.kt`：持久化 key 和默认开启的读写属性。
- `core/app/src/main/java/com/zerostudio/idea/ui/settings/PredictiveBackPreference.kt`：Material 3 设置控件与系统版本说明。
- `core/app/src/main/java/com/zerostudio/idea/ui/settings/PersonalizationScreen.kt`：个性化页面入口。
- `core/app/src/main/java/com/zerostudio/idea/ui/settings/SettingsNavigationHost.kt`：使用 `PredictiveBackHandler` 收集 Flow 进度；用 `graphicsLayer` 更新内容容器；手势完成才 pop；取消时恢复。
  - Handler 必须无条件保持在组合树中，通过 enabled 参数控制激活。
  - 普通 BackHandler 与预测性 Handler 互斥。
  - 根页面不消费返回，保留系统返回首页动画。

## 3. API 选择原则

- 优先使用 Navigation Compose 原生 predictive-back 支持；导航栈返回不重复自建手势识别。
- Material3 的 SearchBar、ModalBottomSheet、ModalNavigationDrawer 等优先使用组件自身支持的预测性返回。
- 只有自定义页面容器、面板、抽屉或编辑器专属过渡确实需要手势进度时，才使用 `PredictiveBackHandler`。
- 不使用旧式 Activity `onBackPressed` 覆盖或根 Activity 无条件拦截作为新方案。
- Android 15+ 系统级返回桌面/跨 Activity/跨任务动画要求应用迁移到受支持 API；根 Activity 拦截返回会破坏系统动画。
- Android 13/14 系统动画还受开发者选项影响，应用设置不能代替系统配置。

## 4. 性能要求

- 进度 Flow 每次事件只更新一个 Float；不在手势回调中执行 IO、日志格式化、导航图构建或复杂集合计算。
- 使用 `graphicsLayer` 属性层更新 transform，避免每帧重新布局。
- 完成/取消统一重置进度；取消异常必须重新抛出，不能吞掉协程取消信号。
- 动画仅作用于当前设置内容容器，不对整个 Activity 做额外模糊、阴影或离屏合成。
- 设置偏好变更即时作用于当前 Host，并持久化供下一次启动读取。

## 5. 测试清单

1. 进入个性化设置，确认开关默认开启；切换后退出并重进仍保留。
2. 进入二级设置页，从屏幕边缘缓慢滑动：页面连续响应位移/缩放。
3. 手势滑动到一半后回撤：页面恢复原位，不 pop。
4. 完成手势：只 pop 一层；多层栈逐层返回。
5. 关闭选项：应用内仍可返回，但无自定义进度变换。
6. 根设置页：返回手势不被设置 Host 吞掉，系统可返回上一 Activity/桌面。
7. 验证手势导航与三键导航；Android 13、14、15+。
8. 抽屉、BottomSheet、Dialog、搜索栏打开时，最上层可关闭组件优先消费返回，不能同时 pop 页面。
9. 横屏、折叠屏展开态、平板双栏下验证手势边缘与内容变换无错位。
10. Perfetto/帧时间检查：手势过程中无主线程 IO、无明显 jank、无不必要全屏重组。

## 6. 官方资料

- 设置预测性返回：https://developer.android.com/develop/ui/compose/system/predictive-back-setup?hl=zh-cn
- 预测性返回简介：https://developer.android.com/develop/ui/compose/system/predictive-back?hl=zh-cn
- 手动访问手势进度：https://developer.android.com/develop/ui/compose/system/predictive-back-progress?hl=zh-cn
- 测试预测性返回：https://developer.android.com/develop/ui/compose/system/predictive-back-test?hl=zh-cn
- `PredictiveBackHandler` API：https://developer.android.com/reference/kotlin/androidx/activity/compose/PredictiveBackHandler.composable
