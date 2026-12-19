# IntelliJ IDEA Gradle：Build / Test UX、事件协议、错误导航与 Debug

> **源码基线：** [msmt2018/intellij-community@beee6679d2961d92e2946d8fe3be5d035104bb30](https://github.com/msmt2018/intellij-community/commit/beee6679d2961d92e2946d8fe3be5d035104bb30)。
>
> **审计范围：** GradleTaskManager、GradleExecutionHelper、GradleProgressListener、GradleProgressEventConverter、GradleTestsExecutionConsoleManager、GradleTestsExecutionConsole、GradleTestsExecutionConsoleOutputProcessor、GradleDebuggerSupport。
>
> **边界：** 本文核实 Gradle 集成与 IDE Build/Test UX 的主要事件链，不等于已经逐文件审计 IntelliJ Build Tool Window 全部 UI 实现或所有 JVM Debugger 内部模块。

---

## 1. 核心结论

IDEA 的 Build UX 不是直接把 Gradle 控制台输出显示在一个 TextView 中。它把 Gradle Tooling API 的 ProgressEvent、Task、Test、Output、Failure 和 BuildIssue 转换成统一 Build Event，再分发给 Build View、Test Runner、Console、导航器和 Debugger。

主要链路：

~~~mermaid
flowchart TD
  A["Gradle Tooling API BuildLauncher / TestLauncher"] --> B["GradleExecutionHelper"]
  B --> C["Gradle ProgressListener / OperationType"]
  C --> D["GradleProgressEventConverter"]
  D --> E["ExternalSystemBuildEvent / TaskExecutionEvent"]
  E --> F["ExternalSystemTaskNotificationListener"]
  F --> G["BuildViewManager"]
  F --> H["GradleTestsExecutionConsoleManager"]
  H --> I["SMTRunnerConsoleView / GradleTestTree"]
  G --> J["Build Tool Window"]
  I --> K["Test Tree / Test Output / Rerun"]
  E --> L["BuildIssue / FileMessage / Output"]
  L --> J
  A --> M["GradleTaskManager"]
  M --> N["GradleDebuggerSupport"]
  N --> O["Debugger port proxy / Gradle script debugging"]
~~~

关键设计：

- Build Event 是结构化事件协议，不是控制台文本。
- Task Progress 与 Test Progress 是两种不同事件流。
- Build View 负责构建操作/诊断视图；SMTRunner 负责测试树、测试状态、重跑和测试导航。
- FileMessageEvent / BuildIssueEvent 是诊断入口，不能仅从 stderr 文本推断错误。
- Debugger 通过 GradleTaskManager 和 Debugger Support 协调 Gradle daemon、脚本调试和远程端口转发。
- TestLauncher API 不是所有 Gradle test execution 的默认路径，只在满足严格条件时用于 rerun。

## 2. GradleTaskManager 与执行上下文

源码：

- [GradleTaskManager.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java)
- [GradleExecutionHelper.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt)

GradleTaskManager 的职责不是自己实现 Gradle CLI。它：

1. 从 ExternalSystemTaskExecutionSettings / GradleExecutionSettings 获取 task、arguments、environment、JVM 和目标环境。
2. 建立 GradleExecutionContext。
3. 通过 GradleExecutionHelper 统一连接和执行准备。
4. 根据执行类型创建 BuildLauncher 或 TestLauncher。
5. 注册 task progress、file download、test/test output progress listener。
6. 将取消操作关联到 ExternalSystemTaskId / CancellationTokenSource。
7. 在执行前配置 debugger proxy、Gradle script debugging 和测试事件能力。

GradleExecutionHelper 统一：

- GradleConnectorService 连接；
- BuildEnvironment 读取；
- Gradle/JVM compatibility 检查；
- JVM、系统属性、环境变量；
- Gradle command line；
- standard input/output；
- progress listeners；
- cancel/exception handling；
- BuildIssue reporting；
- GradleExecutionHelperExtension 扩展点。

不要在 UI Activity 中直接调用 GradleConnector / ProjectConnection。任务调度、连接生命周期、取消和事件监听必须有独立执行层。

## 3. Gradle Progress Event 到 Build Event

源码：

- [GradleProgressEventConverter.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleProgressEventConverter.kt)
- [GradleProgressListener.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleProgressListener.kt)

GradleExecutionHelper 对 LongRunningOperation 添加 ProgressListener。普通构建至少监听：

- OperationType.TASK；
- OperationType.FILE_DOWNLOAD。

Run as Test 且使用 Built-in Test Events 时，还监听：

- OperationType.TEST；
- OperationType.TEST_OUTPUT；
- OperationType.TASK。

### 3.1 Task 事件

GradleProgressEventConverter 将 TaskProgressEvent 转换为 ExternalSystemBuildEvent：

| Gradle 事件 | IDE 事件 | 用途 |
|---|---|---|
| TaskStartEvent | StartEventImpl | Task 开始 |
| StatusEvent | ProgressBuildEventImpl | Task 进度、total/progress/unit |
| TaskFinishEvent + SuccessResult | FinishEventImpl(Success) | Task 成功 |
| TaskFinishEvent + FailureResult | FinishEventImpl(Failure) | Task 失败 |
| TaskFinishEvent + SkippedResult | FinishEventImpl(Skipped) | Task 跳过 |

Task event ID 根据 operation descriptor 与 operation ID 生成，parent ID 使用当前 ExternalSystemTaskId。

因此当前 Task Event 表达的是 Build 根节点下的 Task 事件集合；不要未经验证就把 Gradle 内部所有 nested operation 的 parent hierarchy 当作 IDE Task Tree 的真实嵌套结构。

### 3.2 Test 事件

TestProgressEvent 转换为 ExternalSystemTaskExecutionEvent：

- TestStartEvent → ExternalSystemStartEvent；
- TestFinishEvent → ExternalSystemFinishEvent；
- TestOutputEvent → ExternalSystemMessageEvent；
- TestOperationDescriptor → TestOperationDescriptor。

Test event parent ID 由 Gradle descriptor.parent 生成，所以 Test Suite / Test Class / Test Method 可以形成层级测试树。

### 3.3 Test Failure

转换器处理：

- TestFailureResult；
- TestFailure；
- TestAssertionFailure；
- expected / actual；
- file comparison expected/actual content；
- failure message；
- exception / stack trace；
- skipped / success result。

这让测试树能够展示失败原因、断言差异和测试输出，而不是只在控制台打印一个 FAILED 字符串。

### 3.4 Legacy Progress Fallback

Gradle 版本或 Tooling API 不提供完整 ProgressEvent 时，代码仍有 legacy string progress converter。

因此 ZeroStudio 也应保留事件协议版本与 fallback parser，但新事件和旧文本解析必须汇聚到同一内部 Event Model，不能各自更新 UI 状态。

## 4. Build View 与 Task Tree

Gradle Build Event 进入 ExternalSystemTaskNotificationListener 后，再分发给 IDE Build View。

常见事件类型：

- StartBuildEvent；
- StartEvent；
- ProgressBuildEvent；
- FinishBuildEvent；
- OutputBuildEvent；
- MessageEvent；
- FileMessageEvent；
- BuildIssueEvent。

Build View 根据 event ID 和 parent ID 建立事件树；事件结果记录 success/failure/skipped，进度事件记录 total/progress/unit，OutputBuildEvent 记录 stdout/stderr。

### 4.1 Task Tree 与 Build Event 的分工

- Build 根事件代表一次 External System task execution。
- Task Start/Progress/Finish 代表 Gradle task 运行状态。
- File Download Progress 可以作为独立操作显示。
- Test Suite/Test Case 使用 TestOperationDescriptor parent graph。
- Message/Issue/FileMessage 是诊断节点，不应当伪装成普通 Task。
- 输出流可以显示在 Build Console，也可以关联到具体 Test 节点。

### 4.2 Build View Settings

Build View settings 控制：

- 工具窗口激活策略；
- 输出折叠和过滤；
- 事件详情展示；
- 错误和 warning 的呈现；
- Build descriptor 标题、working directory、启动时间。

Test runner 的 Build View listener 会重写 StartBuildEvent descriptor，以便使用专门的测试执行 console/toolbar；并避免因为测试断言失败而重复激活 Build Tool Window。

## 5. Test Runner：SMTRunner + GradleTestTree

源码：

- [GradleTestsExecutionConsoleManager.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/java/src/execution/test/runner/GradleTestsExecutionConsoleManager.java)
- [GradleTestsExecutionConsole.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/java/src/execution/test/runner/GradleTestsExecutionConsole.java)
- [GradleTestsExecutionConsoleOutputProcessor.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/java/src/execution/test/runner/events/GradleTestsExecutionConsoleOutputProcessor.java)

GradleTestsExecutionConsole 继承 SMTRunnerConsoleView，持有：

- ExternalSystemTaskId；
- SMTRunnerEventsListener；
- BuildViewManager；
- GradleTestTree；
- test output buffer。

GradleTestsExecutionConsoleManager 接收 ExternalSystemTaskExecutionEvent。如果 descriptor 是 TestOperationDescriptor，则交给 GradleTestEventsProcessor 更新 GradleTestTree。

### 5.1 Console Output XML Protocol

当测试事件通过标准输出传输时，GradleTestsExecutionConsoleOutputProcessor 会解析 Gradle test output protocol，并根据 event type 分发：

- CONFIGURATION_ERROR；
- REPORT_LOCATION；
- BEFORE_TEST；
- ON_OUTPUT；
- AFTER_TEST；
- BEFORE_SUITE；
- AFTER_SUITE。

这为没有完整 Tooling API Test Event 的场景提供兼容路径。

### 5.2 Test Tree 与 Build View 并行

Test Console 与 Build Tool Window 不是同一个视图：

- SMTRunner 展示 Suite/Class/Method、运行状态、测试输出、失败导航和重跑。
- Build View 展示 Task、构建阶段、编译错误、Build Issue 和构建日志。

当收到 ERROR FileMessageEvent 时，GradleTestsExecutionConsoleManager 会打开 Build Tool Window，因为这通常是编译失败，而不是某个测试断言失败。

对 FinishBuildEvent 的 FailureResult 也会检查 Build Failure 信息，必要时打开 Build Tool Window。

## 6. TestLauncher API：仅适用受限的测试重跑

源码：

- [GradleTaskManager.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java)
- [GradleExecutionHelper.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt)

GradleTaskManager.isApplicableTestLauncher 的判断包括：

1. Registry gradle.testLauncherAPI.enabled 必须启用。
2. 不能配置不支持的 remote target execution。
3. 必须是 Test Task Rerun。
4. Gradle 版本必须至少 8.3。
5. Gradle 低于 8.4 且项目有 Included Build 时不适用。
6. 命令必须包含 JVM Test Task。
7. 不能包含不支持的 non-JVM test tasks。
8. 不能有 non-test task options。
9. 不能有无法识别的 options。

满足条件时调用 connection.newTestLauncher()；否则使用 connection.newBuild()。

TestLauncher 参数由 Test Task Path + includePatterns + arguments 组成。它不是“所有测试都用 TestLauncher”的通用替代。

## 7. 错误定位与 Build Diagnostics

源码：

- [GradleProgressListener.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleProgressListener.kt)
- [GradleExecutionHelper.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt)
- [GradleTestsExecutionConsoleManager.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/java/src/execution/test/runner/GradleTestsExecutionConsoleManager.java)

### 7.1 结构化 Build Issue

GradleExecutionHelper 对 Gradle 环境兼容性问题创建 BuildIssueEvent，例如 IDEA 不再支持的 Gradle version。

BuildIssueException 会由统一 reporter 去重，避免已经通过事件报告的 issue 再作为普通异常重复显示。

GradleProgressListener 对 ModelBuilder Message 处理：

- group；
- severity/kind；
- title；
- text；
- exception；
- targetPath；
- internal/suppressed 状态。

targetPath 能将模型构建错误关联到具体 Gradle project/file，而不是只显示“Gradle sync failed”。

### 7.2 FileMessageEvent

FileMessageEvent 表达文件级诊断，通常包括文件、行、列、消息、severity/kind 和相关导航信息。

Build View 负责把 FileMessageEvent 展示为可点击问题，并把用户导航到相应文件位置。

### 7.3 BuildIssue 与 FileMessage 的差别

| 类型 | 用途 |
|---|---|
| BuildIssueEvent | 有结构化解决方案/说明的构建问题 |
| FileMessageEvent | 与文件、行列位置关联的诊断 |
| MessageEvent | 普通消息、warning、error |
| OutputBuildEvent | stdout/stderr 原始输出 |
| TestFailure | 测试断言、异常和堆栈失败 |

ZeroStudio 不应只用一个 BuildError string 保存所有情况。

## 8. Debugger 与 Gradle Script Debugging

源码：

- [GradleDebuggerSupport.kt](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/debugger/GradleDebuggerSupport.kt)
- [GradleTaskManager.java](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java)

GradleTaskManager 在执行准备阶段处理：

- setupDebuggerProxy；
- setupGradleScriptDebugging；
- debugger dispatch port；
- Gradle process debug port；
- ForkedDebuggerHelper。

GradleDebuggerSupport 处理 EEL / remote execution 下的 debugger port proxy：

1. 从 Gradle JVM 参数中解析 JDWP debug port。
2. 检查本地/远程 execution 环境。
3. 远程时建立 IDE 本地与远程 Gradle JVM 之间的端口转发/代理。
4. 将 Gradle JVM debug port 替换为 proxy port。
5. 等待 IDE debugger attach。
6. 将本地 debugger socket 连接到远端 JVM socket。

Gradle script debugging 另外通过 Gradle JVM debug arguments 与 init script/system properties 处理。它与调试由 Gradle task 启动的应用程序不是同一件事。

### 8.1 ZeroStudio Debug 设计边界

建议分开实现：

- Gradle daemon debugger；
- Gradle build script debugger；
- Test JVM debugger；
- JavaExec / Application JVM debugger；
- Android app debugger；
- Remote target debugger；
- Port forwarding / reverse proxy。

所有调试连接必须关联 Build Operation ID、Task ID、Target Environment 和 Process ID。不能让 Gradle daemon 的 JDWP 端口与测试 JVM 的 JDWP 端口共用一个全局字段。

## 9. ZeroStudio Build / Test UX 架构

建议建立独立事件协议：

- BuildSessionStarted / Finished；
- TaskStarted / Progress / Finished；
- TestSuiteStarted / Finished；
- TestCaseStarted / Finished；
- TestOutput；
- Diagnostic；
- BuildIssue；
- ArtifactProduced；
- DebuggerReady / Attached / Detached；
- CancellationRequested / Acknowledged。

每个事件至少包含：

- eventId；
- parentEventId；
- buildSessionId；
- operationId；
- taskId；
- projectPath；
- timestamp；
- origin；
- payloadVersion；
- severity/result；
- optional location。

推荐模块边界：

| ZeroStudio 层 | 职责 |
|---|---|
| Build Execution Engine | Tooling API / Gradle CLI / task launch |
| Build Event Adapter | Gradle ProgressEvent 转换为统一协议 |
| Build Event Store | 按 Build Session 保存事件 |
| Build Tree Model | Build/Task/Operation 层级 |
| Diagnostic Model | FileMessage、BuildIssue、Compiler Diagnostic |
| Test Execution Model | Suite/Class/Method、output、failure |
| Test Runner UI | Test Tree、rerun、navigation |
| Build Tool Window | Task Tree、progress、logs、issues |
| Debug Bridge | JDWP、proxy、port forwarding |
| Run Configuration | Gradle task、Test、JavaExec、Android run |

## 10. 验收测试

- [ ] Task Start / Progress / Finish 的事件 ID 稳定且不冲突。
- [ ] Task 取消后能收到明确取消结果，不能误判 Success。
- [ ] Gradle daemon 输出和 Task output 不重复。
- [ ] Test Suite / Class / Method parent tree 正确。
- [ ] stdout/stderr 能归属到对应 Test 节点。
- [ ] Assertion expected/actual 可展示差异。
- [ ] FileMessageEvent 能定位文件、行和列。
- [ ] BuildIssue 可以显示描述、影响范围和建议操作。
- [ ] Test rerun 只执行失败的 Test Pattern，不错误触发完整 Build。
- [ ] TestLauncher 不支持时自动回退 BuildLauncher。
- [ ] Debugger proxy 支持 remote target 与取消。
- [ ] Gradle script debugging 与 Test JVM debugging 端口互不干扰。
- [ ] 同一 Build Session 的事件顺序和 parent links 稳定。
- [ ] 多个并行 Gradle Build 不串流事件和测试输出。

## 11. 尚未完成的审计

- [ ] BuildViewManager / Build Tool Window 的全部事件消费与 UI lifecycle。
- [ ] Gradle Test Tree / GradleTestEventsProcessor 的全部测试状态转换。
- [ ] Gradle test rerun / failed tests / test discovery 的完整 Run Configuration 链路。
- [ ] Kotlin / Java / Android compiler diagnostics 的完整 FileMessage 产生链。
- [ ] Gradle build scan / configuration cache / build cache 的诊断 UI。
- [ ] Debugger 的 Gradle daemon、Test JVM、JavaExec、Android App 多进程调试联动。
- [ ] Gradle remote target execution 的完整 EEL 端口代理和断连恢复。

## 12. 源码索引

- [GradleTaskManager](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/GradleTaskManager.java)
- [GradleExecutionHelper](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleExecutionHelper.kt)
- [GradleProgressListener](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleProgressListener.kt)
- [GradleProgressEventConverter](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/execution/GradleProgressEventConverter.kt)
- [GradleTestsExecutionConsoleManager](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/java/src/execution/test/runner/GradleTestsExecutionConsoleManager.java)
- [GradleTestsExecutionConsole](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/java/src/execution/test/runner/GradleTestsExecutionConsole.java)
- [GradleTestsExecutionConsoleOutputProcessor](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/java/src/execution/test/runner/events/GradleTestsExecutionConsoleOutputProcessor.java)
- [GradleDebuggerSupport](https://github.com/msmt2018/intellij-community/blob/beee6679d2961d92e2946d8fe3be5d035104bb30/plugins/gradle/src/org/jetbrains/plugins/gradle/service/task/debugger/GradleDebuggerSupport.kt)
