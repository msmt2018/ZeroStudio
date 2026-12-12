## 2.1 main 分支来源路径核对（2026-12-12）

以下是当前 main 的具体源码位置和已知上游状态；它们比“项目已集成”这一笼统表述更准确：

| 来源 | 当前 main 路径 | 核对结果 |
|---|---|---|
| PuppyGit | `core/git/` | 存在独立 Git engine/library；`core/git/UPSTREAM.md` 记录同步 revision `00657bd0ec6513b15ecc43e24676d0966464d97e`，并记录 libgit2/libssh2/OpenSSL/NDK/CMake 版本。应用层 UI、导航和编辑器不应混入此库。 |
| RikkaHub | `core/chatai/{ai,app,common,document,highlight,material3,search,speech,web,workspace}/` | 当前 Gradle settings 注册 10 个 ChatAI 子模块。需继续逐模块核对代码来源、改造补丁、许可证与宿主依赖，不能把上游 App 等同于一个独立 SDK。 |
| zero-Symbol-input-view | 用户登记的上游来源为 `https://github.com/msmt2018/zero-Symbol-input-view/tree/main/zero-Symbol-input-view` | 本次 main Git Tree 未发现 `modules/zero-symbol-input-v2-compose/` 物理目录，但 `settings.gradle.kts` 仍包含 `:modules:zero-symbol-input-v2-compose`。这是 include 与源码目录不一致的待核实项；在目录/映射修复前，不得宣称 Compose 符号工具栏模块已在当前 main 可构建。 |

完整 Editor Core 当前模块与 CI 基线见 [main 分支源码审计](../Development-Plan/editor/MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md)。

# 第三方项目与外部能力集成

## 1. 目的

本文件记录已知外部项目来源及其在 ZeroStudio 中的集成边界。引用外部仓库不代表已完整集成其全部功能，也不代表外部项目由 ZeroStudio 维护。

## 2. 已知来源登记

| 项目 | 上游仓库 | 当前已知用途/关联 | 集成注意事项 |
|---|---|---|---|
| AndroidIDE | https://github.com/AndroidIDEOfficial/AndroidIDE | ZeroStudio 的历史工程基础 | 保留上游许可证与版权声明；区分历史继承代码与 ZeroStudio 改动 |
| PuppyGit | https://github.com/catpuppyapp/PuppyGit | Git 功能来源；工程含 `:core:git` | 记录导入范围、二次修改、Native 依赖和许可证 |
| RikkaHub | https://github.com/rikkahub/rikkahub | Chat AI 能力参考/来源；工程含 `:core:chatai:*` | 核对实际复制/依赖的代码范围、模型/工具协议和许可证 |
| Sora Editor | https://github.com/Rosemoe/sora-editor | 代码编辑器相关能力 | 明确上游版本、补丁和 API 兼容层 |
| Termux | https://github.com/termux/termux-app | 终端与 Shell 相关模块 | 核对各子项目许可证、构建脚本和 Android 平台差异 |
| zero-Symbol-input-view | https://github.com/msmt2018/zero-Symbol-input-view | 编辑器符号输入工具栏相关模块 | 记录本项目维护的 API、版本和迁移状态 |

上述列表来源于仓库 README、Gradle 模块命名及项目提供的来源登记。具体代码是否直接复制、作为依赖或仅参考，必须逐模块核实后补充，不能仅凭来源链接推断。

## 3. 调试器专用上游来源

| 项目 | 上游仓库/规范 | 在 ZeroStudio 的目标用途 | 集成边界 |
|---|---|---|---|
| Android Tools ADBLib/DDMLib/UTP | https://android.googlesource.com/platform/tools/base | ADB host client、旧 DDMLib 兼容、测试设备 provider | ADBLib 优先评估；DDMLib 可选兼容；UTP 仅测试模块 |
| AOSP ADB | https://android.googlesource.com/platform/packages/modules/adb | ADB host/device 协议行为参考 | 不把 adbd 当 app 内嵌 SDK |
| AOSP ART | https://android.googlesource.com/platform/art | ART JDWP endpoint、VM 行为和扩展参考 | 不把 ART 源码整体作为应用依赖 |
| IntelliJ Community | https://github.com/JetBrains/intellij-community/tree/master/java/debugger | JVM debugger 分层、JDI、requests/events/suspend/evaluation 参考 | 核对 IntelliJ Platform 运行时和许可证；不直接复制整套 IDE 平台 |
| LLVM | https://github.com/llvm/llvm-project | LLDB、lldb-server、lldb-dap、Clang | 必须构建/验证 Android host 与 device 目标 ABI |
| Debug Adapter Protocol | https://github.com/microsoft/debug-adapter-protocol | IDE 与 Native debugger adapter 的控制协议 | DAP 不等于 GDB Remote，也不直接连接 Android process |
| Shizuku | https://github.com/RikkaApps/Shizuku | 用户授权的高权限执行、UserService | 不是 JDWP 引擎；权限与 FD 生命周期需单独管理 |
| Shizuku API | https://github.com/RikkaApps/Shizuku-API | Android app 接入 Shizuku 的 API | 仅作为可选 adapter |
| AndroidX Test | https://github.com/android/android-test | instrumentation、Espresso 等测试基础设施 | test-only |
| Oracle JPDA/JDWP | https://docs.oracle.com/en/java/javase/24/docs/specs/jpda/jpda.html | JDI/JDWP/JVM TI 标准语义 | JDK JDI/JVMTI 不可假设能在 Android app runtime 使用 |

具体依赖分级、四个用户候选 Maven artifacts 的用途与风险、版本核验步骤、模块建议和实施顺序统一维护在 [断点调试器 SDK、依赖与上游源码总目录](../../debugger/DEBUGGER_SDK_AND_SOURCE_CATALOG.md)。

## 4. 每项集成必须登记

- 上游仓库 URL。
- 上游 release/tag/commit。
- 实际引入路径：源码复制、Git submodule、Maven/Gradle 依赖或设计参考。
- 修改文件范围及补丁说明。
- SPDX/许可证标识与版权声明。
- 上游更新与安全公告跟踪方式。
- 与 ZeroStudio API 的适配层。
- 删除/替换该依赖的可行性。

## 4. 集成原则

1. 尽可能通过 adapter/facade 隔离外部 API。
2. 避免让外部项目内部类型扩散到核心领域模型。
3. 对外部代码的修改保留可追踪补丁或提交记录。
4. 不删除、覆盖或误改上游许可证和版权声明。
5. 升级前比较 API、行为、许可证和 Native ABI 变化。
6. 外部工具执行、网络请求和模型工具调用应遵循 ZeroStudio 自身的权限、安全和取消机制。

## 5. 许可证审计

README 中的项目许可说明与实际仓库 LICENSE 文件必须一致。对于混合许可证仓库，应按文件/模块确认适用许可证；不得以主仓库许可证覆盖第三方代码许可证。发布前应生成并审查依赖许可证清单。
