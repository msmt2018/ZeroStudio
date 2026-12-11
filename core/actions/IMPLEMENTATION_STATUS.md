# Unified Action System — 实施状态

> 本文记录源码实现状态，不以规划文档或文件存在代替构建、测试和设备验证。
> 更新分支：`refactor/core-actions-production-core`
> 基线：`main` at `22532e26132bd22c4a773cb73b3926057f674291`

## 当前交付

### Core contracts

已新增生产实现：

- `core/identity/ActionIds.kt`
  - 强类型 Action、Provider、Group、Context、Invocation ID。
  - 输入校验；业务身份不使用整数 hash。
- `core/context/ActionContext.kt`
  - UI 无关、不可变上下文快照。
  - 受控参数值类型；上下文属性防御性复制。
  - Project/Document/Selection/Presentation revision。
- `core/definition/ActionDefinition.kt`
  - 不可变定义、能力声明、文本键、上下文状态键。
  - 类型化参数、执行请求、成功/失败/取消/导航/确认/输入/部分成功/延迟结果。
  - Handler 的 evaluate/execute 契约。
- `core/state/ActionStateStore.kt`
  - 以 ActionId + ContextId 隔离状态。
  - StateFlow 不可变快照。
  - 拒绝过期 revision 覆盖较新状态。

### Registry

已新增：

- `core/registry/ActionRegistry.kt`
  - 并发安全的注册/查找/替换/注销。
  - 默认拒绝重复 ID，替换必须显式调用。
  - Provider 维度批量注销。
  - Registration token 防止旧句柄删除新替换项。
  - 版本化、不可变 RegistrySnapshot。
  - 版本计数采用溢出检查。

### Execution runtime

已新增：

- `core/execution/ActionExecution.kt`
  - 注入 Main/CPU/IO/继承调度器。
  - Application/Project/Editor/Host 可建立独立 Task Owner。
  - SupervisorJob 隔离同一 Owner 下的子任务失败。
  - Owner 关闭传播带原因的协程取消。
  - ActionTask 暴露 StateFlow 状态和单次完成结果。
  - Serial(key) 使用固定数量 Mutex 条带，避免按任意 key 无限创建锁。
  - 执行前重新 evaluate；隐藏或禁用动作不会进入 execute。
  - Handler 异常转换为类型化 Failure；CancellationException 保持取消语义。
  - 处理协程尚未开始就被取消时的任务完成竞态。

## 自动化测试源码

新增：

- `ActionCoreContractTest`
  - ID 校验、上下文防御性复制、重复注册、不可变快照、旧 Registration 替换保护、并发注册。
  - 并发注册测试使用 8 个线程、每线程 100 个唯一 Action。
- `ActionStateStoreTest`
  - 多 Editor Context 状态隔离、过期状态拒绝、按 Context 清理。
- `ActionExecutionTest`
  - 成功、异常、禁用动作拦截、Owner 取消。

Gradle 增加了 Coroutines Core API 依赖和 JUnit 单元测试依赖。

## 验证状态

**尚未验证通过。** 本分支当前没有可确认的 Gradle 构建或测试运行结果。必须在仓库 CI 中执行：

1. `:core:actions:testDebugUnitTest`（以项目实际任务名为准）。
2. `:core:actions:assembleDebug`。
3. 依赖 `:core:actions` 的 `:core:app` 编译。
4. Release 构建与 R8 检查。

在这些任务通过前，不标记为完成。

## 尚未交付的工作

1. Phase 3 完整化：TaskRegistry、并发去重策略（DROP/JOIN/REPLACE/QUEUE/PARALLEL）、超时、执行事件流、任务查询和明确的 Provider 卸载取消策略。
2. Phase 4：Action Tree、稳定排序、Resolver、缓存失效和动态分组。
3. Phase 5：Destination/Navigation/Host 与页面 Entry 生命周期。
4. Phase 6–7：完整 Presentation Tokens 和 Compose Material 3 Renderer。
5. Phase 8：迁移 Editor、File Tree、Sidebar、LSP、Git、Build、Terminal、Debugger、Designer、Markdown/AI 等现有 Provider。
6. Phase 9：迁移完成后删除旧 ActionItem/ActionData/ActionsRegistry/Menu/Fragment 绑定和旧依赖。
7. Phase 10：并发压力、内存、生命周期、性能和恢复验证。

## 旧 API 迁移约束

当前旧 API 文件仍在原路径，原因是 `core/app` 及其他调用方仍有直接依赖。新 Core 已在独立 package 中实现，不会让现有应用在迁移中间态因删除旧符号而失去构建能力。

旧 API 不作为新功能的扩展点；后续按 Provider/调用方逐个迁移到新契约。完成全仓搜索、调用方回归和 CI 验证后，统一删除旧实现及仅为旧实现服务的依赖。这是迁移顺序控制，不代表旧实现保留为最终架构。
