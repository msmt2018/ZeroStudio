# ZeroStudio 全产品能力差距与开发计划地图

> **文档状态：研究后的候选开发路线图 / 不是已实现功能清单**
>
> 本文用于补齐 ZeroStudio 现有编辑器、ATS/TSH、Gradle/Android IDE 专项路线图之间的横向能力缺口。它是产品级索引和依赖地图，不替代各专项技术设计。每项能力实施前仍需审计当前源码、公开 API、平台限制和可复用组件，并标注 SPEC / SOURCE / WIRED / BUILD / TEST / DEVICE / PERF 状态。

## 1. 目标与范围

ZeroStudio 不应只停留在“代码编辑器 + Gradle 构建按钮”。完整开发工作台还需要覆盖：

1. **Understand**：理解项目、符号、依赖、构建、运行状态和历史变化。
2. **Edit**：编辑文本、代码、资源、配置和工程结构。
3. **Build**：管理工具链、依赖、构建、测试和产物。
4. **Run**：部署、启动、调试、检查和分析运行中的应用。
5. **Verify**：验证正确性、性能、安全性、兼容性和发布质量。
6. **Collaborate**：管理 Git、评审、并行工作区、远程开发和团队流程。
7. **Extend**：通过插件、工具注册、协议和自动化扩展能力。
8. **Automate**：允许受控 Agent 执行多步骤任务，并对每一步提供可审查证据。

本地图优先补充当前专项文档尚未形成完整路线的能力，不重复展开已经规划的 100 MiB 编辑器、ATS/TSH、Class Import Dependency、Gradle Tooling API、Android Project Structure、Variants、Test Workflow 和桌面端基础。

## 2. 现有专项地图与本文件的关系

| 专项 | 当前已有规划 | 本地图处理方式 |
|---|---|---|
| 新编辑器架构 | 新 editor-api、editor-core、Compose/Material 3、模块边界、大文件文档模型 | 补充编辑器外围工作台、扩展和协作能力 |
| Editor Features & ATS | 文本编辑、导航、分析、重构、搜索、版本控制、ATS/TSH、桌面路线 | 只提出缺失的工程级能力，不重复语法引擎 |
| Class Import Dependency | Java/Kotlin 语法事实、符号索引、跨文件解析、依赖图和快照 | 可向调用层级、影响分析和架构治理扩展 |
| Gradle Tooling API | 项目导入、同步、任务、依赖、Android 配置、Variants、测试、运行配置、DSL 和构建诊断 | 补充构建之外的设备、运行时、发布和开发协作 |
| Compose Base Activity | Activity 生命周期与基础 Compose 宿主规范 | 不在此处重新定义基础 Activity |

## 3. 新增能力总览

优先级定义：
- **P0**：形成完整 IDE 闭环所需的基础能力。
- **P1**：显著提升 Android/JVM 开发效率与质量。
- **P2**：面向高级用户、团队和复杂工程的增强能力。
- **Later**：需要较大平台投入、服务端设施或长期维护成本，先保留接口与研究项。

| ID | 能力域 | 优先级 | 当前专项覆盖情况 | 目标 |
|---|---|---:|---|---|
| CAP-01 | Git / SCM 深度工作台 | P0 | 有版本控制规划，尚未形成独立完整工作流 | 分支、提交、评审、冲突、Worktree |
| CAP-02 | Android 设备与应用检查工作台 | P0 | 有运行/部署规划，设备侧检查尚未形成完整地图 | 设备、进程、文件、布局、网络和日志 |
| CAP-03 | Debugger 调试平台 | P0 | 有 Run/Debug 入口，调试器自身能力需独立规划 | 源码/字节码/Native 调试和统一会话 |
| CAP-04 | Profiler 与性能工程 | P1 | 构建性能已有规划，应用运行时性能工具不足 | CPU、内存、线程、帧、网络、启动性能 |
| CAP-05 | APK / AAB / 发布产物分析 | P1 | 有 Artifact 规划，产物分析工作台不足 | 包结构、Manifest、DEX、资源、签名和差异 |
| CAP-06 | 质量门禁与发布就绪检查 | P1 | 有静态分析、安全和测试规划，缺统一质量门禁 | Lint、测试、覆盖率、漏洞、许可证、SBOM |
| CAP-07 | 插件与工具扩展平台 | P1 | 尚未形成统一扩展系统路线 | 插件 API、工具注册、权限、兼容和分发 |
| CAP-08 | AI Agent / MCP 自动化工作台 | P1 | 尚未形成 IDE 级 Agent 执行闭环 | 受控工具、计划、审批、差异审查和验证 |
| CAP-09 | 远程开发与隔离工作区 | P2 | 桌面路线有平台架构，远程工作区未独立规划 | SSH、容器、远端构建和工作区生命周期 |
| CAP-10 | 数据库 / HTTP / API 工具 | P2 | 尚无专项路线 | SQL、HTTP 请求、OpenAPI、响应与环境管理 |
| CAP-11 | 资源与 UI 设计工具 | P1 | Compose 是 UI 技术路线，设计/检查工具不完整 | Compose Preview、布局检查、资源检查 |
| CAP-12 | SDK / NDK / Emulator 工具管理 | P1 | 有 SDK/NDK 配置规划，工具安装与设备管理需补齐 | SDK 组件、模拟器、系统镜像和工具版本 |
| CAP-13 | CI/CD 与发布流水线 | P2 | 有局部构建工作流规划，IDE 内流水线管理未形成地图 | Actions、流水线、产物、签名和发布追踪 |
| CAP-14 | 文档、API 与知识浏览 | P2 | 有代码上下文辅助基础规划 | 本地/在线文档、源码导航、API 使用示例 |
| CAP-15 | 用户工作区、设置档案与迁移 | P1 | 有 Gradle 设置规划，跨项目工作区体验不足 | 项目档案、快捷键、布局、同步和备份 |
| CAP-16 | IDE 自身可观测性与性能 | P0 | 有局部性能门槛，缺统一 IDE 运行健康地图 | 启动、索引、内存、卡顿、任务和崩溃诊断 |

## 4. 能力地图详细规划

### CAP-01 — Git / SCM 深度工作台（P0）

目标：把 Git 从简单提交/推送入口提升为完整源码协作和变更审查系统。

- Repository Explorer：仓库发现、多仓库工作区、子模块、Git LFS 状态。
- Branch & Tag：本地/远端分支、创建、切换、跟踪、合并、Rebase、Cherry-pick、Tag。
- Commit Workbench：暂存区、部分行/块暂存、提交模板、作者信息、签名提交状态。
- Diff & Review：双栏/三栏 Diff、行内 Diff、目录 Diff、重命名识别、二进制文件差异提示。
- Conflict Resolver：三方合并、冲突块导航、逐块接受、冲突标记校验、继续/中止 Merge/Rebase。
- History：提交图、文件历史、Blame、按符号/行范围追溯历史。
- Worktree Manager：创建并行工作树、分配分支、关联独立 IDE 会话、清理前检查未提交修改。
- Remote Review：PR/MR 列表、变更文件、评论、Review 状态、Checks 和 CI 结果，通过 SCM Provider 适配。
- 安全操作：Force Push、Reset、Clean、删除分支等破坏性动作必须二次确认并展示影响范围。

架构约束：定义 Git Provider API 与 Git CLI Adapter；Git CLI 作为基础兼容后端，平台托管服务通过 Provider 扩展。所有操作返回结构化结果、退出码、标准错误和仓库状态快照。多仓库和 Worktree 必须有独立身份，不能混用索引、构建和运行配置。不把 GitHub 专属功能写入 Git 核心抽象。

验收：覆盖未提交变更、部分暂存、冲突、Rebase 中断、Worktree 并行和远端失败。破坏性操作可预览、可取消；可恢复操作提供明确恢复路径。

### CAP-02 — Android 设备与应用检查工作台（P0）

目标：把“运行到设备”扩展为运行中应用的可观察、可检查和可验证工作流。

- Device Catalog：物理设备、模拟器、连接状态、Android/API/ABI、屏幕参数和授权状态。
- Device Session：设备选择、应用进程选择、会话状态、断连恢复和多设备并行会话。
- App Inspection：当前应用、进程、Activity/任务栈、包信息、前台状态和可调试状态。
- Logcat Workbench：按设备/进程/包名/Tag/级别/时间过滤，结构化异常、堆栈跳转、保存查询。
- Device File Explorer：应用沙箱可访问范围、公共存储、导入/导出和权限错误解释，受 Android 版本和授权边界约束。
- Layout / Compose Inspector：组件树、尺寸、约束、层级、重组/跳过等可公开取得的信息，并提供源码定位。
- Network Inspector：请求时间线、连接、请求/响应元数据和性能数据；敏感内容默认脱敏。
- App Actions：安装、启动、停止、清理应用数据、截屏、录屏、深链启动；每个动作显示目标设备和目标包。
- Multi-device Matrix：同一测试/安装流程在多个设备和 API 级别上运行。

边界：该工作台不是恢复已移除的应用层 ADB Connection 设置或旧 debugger/adb-connection 模块。设备能力经由新的 Device Provider / Platform Tools Adapter 设计；复用 Android SDK 官方工具时，隔离进程、参数、权限和版本。需要 root、系统签名或特殊设备权限的能力不得描述为普通设备均可用。

验收：设备断连、授权撤销、进程消失、API 不支持、权限拒绝均有明确结果；多设备会话不串流日志、不串用设备、不误操作目标应用。

### CAP-03 — Debugger 调试平台（P0）

目标：形成独立于 Gradle 任务执行的调试会话、协议适配和调试 UI。

- Debug Session：启动/附加/分离/停止、会话状态、目标进程和运行配置。
- Breakpoints：行断点、条件断点、命中次数、日志断点、异常断点、启用/禁用和持久化。
- Execution Control：Continue、Pause、Step Over、Step Into、Step Out、Run to Cursor。
- Inspection：变量树、对象引用、Watches、Evaluate Expression、调用栈、线程列表、内联值。
- Source Mapping：源码、字节码、混淆映射、生成源码之间的定位关系。
- JVM/Android Debugging：根据公开支持的调试协议与工具链实现 Java/Kotlin 调试适配。
- Native Debugging：LLDB/GDB 等适配器作为独立能力，处理 ABI、符号文件、源码映射和远程目标。
- Debug Console：表达式求值、调试命令、输出流和历史。
- Attach Profiles：按进程/包名/设备选择目标，并验证调试权限。

架构：Debugger API、Debug Session Manager、Protocol Adapter、Breakpoint Store、Stack/Variable Model、Source Mapper、Compose UI 分层。调试协议适配与语言语义分离；UI 不直接依赖 JDWP/LLDB 原始对象。不复活已移除的旧 debugger/adb-connection 实现；先审计剩余源码再确定迁移或重写边界。

验收：断点、线程切换、异常、表达式、进程退出、设备断连、混淆映射和多会话隔离均有测试。

### CAP-04 — Profiler 与性能工程（P1）

目标：提供应用运行时性能分析和可复现性能基线，不与 Gradle 构建性能分析混为一谈。

- CPU Profiler：采样/方法追踪、热点函数、调用树和时间区间。
- Memory Profiler：Java/Kotlin Heap、Native Heap、分配采样、Heap Dump、泄漏线索。
- Thread Profiler：线程状态、阻塞、锁竞争、线程调度时间线。
- Frame / Rendering：帧时间、卡顿区间、Jank、渲染阶段；Compose 重组信息在工具可取得时显示。
- Network Profiler：请求耗时、流量、失败率和数据量。
- Startup Profiler：冷/温/热启动阶段和关键时间指标。
- Benchmark Workbench：Macrobenchmark、Microbenchmark、Baseline Profile 生成/验证与历史对比。
- Trace Viewer：导入、浏览、过滤和关联 Perfetto/系统 Trace。
- Performance Regression：保存基线、比较版本、设置阈值和回归报告。

验收：采样数据标注设备、API、构建类型、应用版本、采集方式和采样开销。不同设备/构建模式下的数据不能无条件直接比较，必须显示环境差异。

### CAP-05 — APK / AAB / 发布产物分析（P1）

目标：将构建产物从“文件列表”升级为可检查、可比较和可追溯的产物工作台。

- APK/AAB Explorer：包结构、模块、文件、大小、压缩前后体积。
- Manifest Inspector：合并后 Manifest、组件、权限、SDK 范围、导出状态和来源。
- DEX Inspector：DEX 数量、方法/字段统计、包/类概览、主 dex 信息。
- Resource Inspector：资源表、资源配置、重复/未使用候选和密度变体。
- Native Library Inspector：ABI、原生库清单、体积和符号/调试信息存在性。
- Signing Inspector：签名方案、证书指纹、证书有效期和签名一致性信息；只做合法产物验证，不提供伪造或绕过校验能力。
- Mapping / Symbol Artifacts：R8/ProGuard mapping、Native symbols、源映射文件的归档和版本关联。
- Artifact Diff：两个 APK/AAB 的文件、DEX、资源、Manifest、权限和体积差异。
- Installability Check：设备 ABI、SDK、签名升级关系和安装失败原因的静态预检。

验收：分析结果绑定产物 SHA-256、Variant、构建 ID 和工具版本。静态推断与设备真实安装结果明确区分。

### CAP-06 — 质量门禁与发布就绪检查（P1）

目标：把测试、静态分析、安全检查和发布条件汇总为可配置 Quality Gate。

检查维度：
- 编译与构建：指定 Variant、任务成功、警告变化和构建可复现性。
- 测试：Unit / Instrumented / UI / Macrobenchmark、失败数、跳过数、覆盖率。
- 静态质量：Lint、编译器警告、复杂度、重复代码、格式与规则集。
- 安全：依赖漏洞、依赖校验、秘密泄漏、危险权限和不安全配置。
- 供应链：SBOM、依赖来源、校验和/签名验证、许可证清单和策略。
- 产物：包体积、Manifest、签名、Mapping、Native symbols、版本号和发布渠道配置。
- 兼容性：API Level、ABI、屏幕/设备矩阵和目标 SDK 行为。
- 性能：启动、帧时间、内存和基准回归阈值。

工作流：Quality Profile 按项目、模块、Variant、分支和发布渠道定义规则；Gate Result 区分通过、失败、警告、未执行、证据缺失；豁免必须有理由、责任人、范围和过期时间；本地与 CI 结果使用统一模型并可导出机器可读报告。

验收：缺少数据不得自动判定通过；“未执行”和“无问题”必须分开。每个门禁结果必须追溯到原始报告、任务或产物。

### CAP-07 — 插件与工具扩展平台（P1）

目标：让语言、调试器、设备、SCM、构建和外部工具能够以稳定契约扩展。

- Extension Manifest：ID、版本、作者、兼容范围、权限声明、入口和依赖。
- Extension API：命令、菜单、工具窗口、编辑器贡献、语言服务、任务提供器、设备 Provider、SCM Provider。
- Tool Registry：统一注册外部 CLI、SDK 工具、协议服务和内部工具，记录路径、版本、能力、参数 schema、健康状态。
- Lifecycle：安装、启用、禁用、升级、卸载、崩溃隔离和版本回滚。
- Compatibility：API/ABI 版本、能力探测、弃用策略和迁移指南。
- Permissions：文件、网络、进程、设备、凭据和项目执行权限分级。
- Extension Marketplace：后续支持索引、签名、来源校验、审核和更新。
- Developer Kit：模板、调试模式、示例插件、测试工具和 API 文档。

约束：插件默认最小权限；网络、外部进程、设备和敏感文件访问必须显式授权。不允许插件直接修改 IDE 内部数据库或绕过服务层。插件崩溃不能导致编辑器文档数据丢失。

### CAP-08 — AI Agent / MCP 自动化工作台（P1）

目标：AI 不只是聊天面板，而是可审查、可暂停、可回滚、可验证的 IDE 工作流执行者。

- Project Context：项目结构、符号、构建模型、诊断、测试和 Git Diff 的受控上下文提供。
- Agent Profiles：代码解释、重构、测试生成、构建诊断、文档、依赖升级等任务配置。
- Tool Registry：文件读写、搜索、符号查询、构建、测试、设备检查、Git 操作和文档查询工具。
- MCP Client：连接本地/远端 MCP Server，展示工具 schema、来源、权限和连接状态。
- Plan & Approval：执行前列计划、涉及文件、工具、网络访问和潜在破坏性操作；按风险设置逐步审批。
- Patch Review：所有代码修改形成 Diff，支持逐块接受、拒绝、编辑和回滚。
- Checkpoint：执行前后保存 Git/文件状态快照；失败后能恢复到已知状态。
- Verification Loop：修改后自动运行指定构建、测试、Lint、设备验证，并把证据附在任务结果上。
- Parallel Agents：隔离工作树/分支，避免多个 Agent 修改同一工作目录。
- Session History：任务目标、计划、工具调用摘要、修改文件、验证结果和用户审批记录。
- Context Privacy：排除文件、秘密扫描、敏感内容脱敏、网络发送提示和本地模型接入点。

安全边界：Agent 不得默认获得任意 Shell、网络、设备或凭据权限。项目构建脚本、插件、测试和外部工具均可能执行不可信代码，必须进入统一信任/审批策略。工具调用必须有参数 schema、超时、取消、输出上限和审计记录。模型生成的结论不能当作测试通过或设备验证证据。

### CAP-09 — 远程开发与隔离工作区（P2）

目标：允许源码、索引和构建运行在远端或容器中，本地作为 UI 客户端。

- SSH Remote Workspace：远程项目发现、连接配置、密钥引用、断连恢复。
- Dev Container：解析项目容器配置、镜像构建、挂载、端口和生命周期。
- Isolated Build Worker：独立构建环境、JDK/SDK 镜像、缓存和资源配额。
- Remote Index / Language Engine：索引与解析在远端执行，客户端接收增量结果。
- Remote Device Bridge：受控转发设备调试与日志会话。
- Workspace Snapshot：环境配置、工具版本、依赖锁定和启动说明。
- Offline / Reconnect：网络断开时保留本地编辑能力，恢复后进行状态协调。

约束：先设计 Workspace Provider 抽象，不在第一阶段自建云端编排平台。明确源码、索引、构建缓存、日志和凭据分别存放在哪里。

### CAP-10 — 数据库 / HTTP / API 工具（P2）

目标：为服务端、数据驱动应用或 API 客户端开发提供可选工具集，不强制塞入 Android 编辑器核心。

- Database Explorer：连接配置、Schema 浏览、表/索引/视图、只读查询和结果表格。
- SQL Console：多连接、多标签、参数绑定、执行计划（数据库支持时）和导出。
- Schema Diff：数据库结构快照、迁移脚本预览和差异比较。
- HTTP Client：请求集合、环境变量、认证引用、请求历史和响应查看。
- API Specification：OpenAPI/JSON Schema 浏览、接口搜索、请求样例和客户端代码生成。
- WebSocket / SSE：连接调试、消息时间线和断连记录。
- gRPC：服务定义浏览、调用测试和反射发现（服务端支持时）。

安全约束：密码和 Token 进入安全存储，不写入项目明文配置和普通日志。SQL 写入/DDL、生产环境请求和批量操作必须有目标环境提示与确认。连接能力由插件/Provider 提供，编辑器核心不直接依赖数据库驱动全集。

### CAP-11 — 资源与 UI 设计工具（P1）

目标：补齐 Android/Compose 资源与界面开发的可视化工作流。

- Compose Preview Explorer：预览发现、参数配置、设备/主题/字体/语言变体。
- Preview Rendering Diagnostics：预览失败、依赖缺失、渲染异常和耗时。
- Layout Inspector：运行时组件树、尺寸、层级、重组信息和源码跳转。
- UI Screenshot Compare：目标截图与当前截图对比、差异区域和尺寸/密度标注。
- Resource Explorer：Drawable、Vector、Color、String、Font、XML 资源索引和引用。
- Asset Pipeline：图片尺寸、密度、格式、压缩、重复资源和未引用资源检查。
- Localization Inspector：缺失翻译、占位符一致性、复数资源和 RTL 检查。
- Accessibility Inspector：语义标签、触控目标、对比度和可访问性问题（以实际检测能力为准）。

约束：设计稿转代码、图像匹配和 AI 生成只能作为辅助建议；最终结果需要真实预览、截图和设备验证。不以静态截图替代运行时布局事实。

### CAP-12 — SDK / NDK / Emulator 工具管理（P1）

目标：将 Gradle 中的 SDK 路径配置提升为可检查、可安装、可升级的工具链管理工作台。

- SDK Package Catalog：Platform、Build Tools、Platform Tools、Command-line Tools、Sources、System Images。
- NDK / CMake：版本发现、安装状态、并存版本和项目需求匹配。
- Emulator Manager：AVD 列表、创建、配置、启动、快照和故障状态。
- Toolchain Matrix：项目要求、当前安装、可兼容版本和缺失组件。
- License Manager：许可证状态、接受操作和失败原因。
- Download Manager：下载队列、校验、断点恢复、磁盘空间和代理。
- Tool Diagnostics：工具路径、版本、执行权限、环境变量和输出诊断。
- Project Toolchain Pinning：项目级工具链建议/约束，避免无提示升级。

约束：版本兼容结论必须来源于官方兼容矩阵或实际构建验证。不在后台静默下载大型 SDK/系统镜像；必须展示大小、来源和磁盘影响。

### CAP-13 — CI/CD 与发布流水线（P2）

目标：在 IDE 内查看和触发外部 CI/CD，而不是重新实现 CI 执行平台。

- Provider Adapter：GitHub Actions 等 CI 服务的工作流、运行、Job、Step 和日志。
- Workflow Dispatch：选择分支、输入参数、环境和目标工作流。
- Status Dashboard：Commit/PR Checks、构建状态、测试结果、产物和失败原因。
- Artifact Browser：下载构建产物、校验哈希、关联 Commit/Variant。
- Release Manager：版本标签、Release Notes 草稿、产物清单和发布状态。
- Signing Pipeline：签名任务状态、密钥引用和签名产物验证；密钥材料不进入普通日志。
- Provenance：构建来源、工具版本、依赖锁定、提交 SHA 和产物哈希。
- Local/CI Parity：对比本地与 CI 的 JDK、Gradle、SDK、环境变量和构建参数。

### CAP-14 — 文档、API 与知识浏览（P2）

目标：减少开发者在源码、官方文档和依赖 API 之间切换。

- Symbol Documentation：类/方法/属性文档、KDoc/Javadoc 和外部 API 文档。
- Dependency Sources：依赖源码、Javadoc、源码与二进制版本关联。
- API Browser：按包、类、方法、版本和模块搜索 API。
- Documentation Search：官方文档索引、版本筛选、离线缓存和来源标注。
- Example Explorer：样例工程、代码片段、官方 Codelab/指南入口。
- Deprecated API Migration：废弃 API 定位、替代 API 文档和迁移提示。
- Project Knowledge：项目架构说明、模块约定、构建说明和 ADR 的索引入口。

约束：在线内容必须显示来源、版本和更新时间；离线缓存必须显示缓存时间。AI 摘要不能替代原始 API 文档和真实编译检查。

### CAP-15 — 用户工作区、设置档案与迁移（P1）

目标：让大型 IDE 工作区配置可保存、可迁移、可恢复。

- Workspace Profile：编辑器布局、工具窗口、字体、主题、快捷键和终端配置。
- Project Profile：Gradle JVM、SDK、构建参数、运行配置和项目忽略规则。
- Keymap Manager：默认/自定义快捷键、冲突检测、导入导出。
- Layout Presets：编辑、调试、构建、资源设计、Git Review 等布局预设。
- Settings Sync：用户主动选择同步的设置项；秘密和机器特定路径默认排除。
- Import / Export：从其他 IDE 导入可映射设置；导出 ZeroStudio 配置包。
- Workspace Recovery：异常退出后恢复标签、拆分、滚动位置和会话。
- Backup / Restore：索引缓存与用户配置分开备份，支持版本迁移。

### CAP-16 — IDE 自身可观测性与性能（P0）

目标：把 IDE 本身作为需要性能预算、诊断和回归测试的长期运行系统。

- Startup：冷启动、热启动、首屏可交互时间。
- Editor：输入延迟、滚动帧时间、布局/绘制耗时、长行和大文件表现。
- Indexing：索引吞吐、队列长度、增量更新延迟、取消响应时间。
- Memory：堆/Native 内存、缓存占用、文档/索引/预览资源分布。
- Background Tasks：任务队列、并发度、阻塞原因、失败率和耗时。
- UI Health：卡顿、ANR、崩溃、主线程阻塞和 Compose 重组热点。
- Build Integration：Tooling API 连接耗时、同步阶段耗时、Daemon 数量和资源使用。
- Device Integration：设备会话建立、日志吞吐、断连恢复和数据丢失率。

配套工具：Internal Diagnostics 诊断包导出、线程转储、堆摘要、任务队列快照；固定项目/数据集/设备的可重复基准；关键路径 P50/P95/P99 回归门槛；经用户授权的脱敏崩溃/ANR 报告；实验功能开关和回退策略。

## 5. 横向平台能力（所有能力域共同依赖）

### 5.1 统一任务与作业系统
- Task Identity：任务 ID、项目/工作区、输入版本、发起者和关联会话。
- Queue：优先级、并发预算、资源限制、排队、暂停、取消。
- Progress：阶段、当前操作、可取消性；无法可靠估计时不显示虚假百分比。
- Result：结构化状态、日志、诊断、产物、证据和可重试动作。
- Lifecycle：项目关闭、设备断连、应用退出和任务残留清理。

### 5.2 统一文件与变更事务
- 统一文件身份、URI、文档版本、编码/EOL、读写能力和文件系统 Provider。
- 多文件修改支持预览、原子提交、冲突检测、回滚和恢复。
- 大文件采用流式/分页处理，不为方便工具而把整个文件无条件读入内存。
- 所有自动化修改必须能生成可审查 Diff。

### 5.3 统一诊断模型
- Problem：类别、严重级别、来源、位置、版本、发生时间和建议动作。
- Evidence：原始日志、报告、模型字段、命令结果或设备采集数据。
- Confidence：事实、推断、候选和未知状态必须区分。
- Suppression：抑制规则有作用域、理由和到期时间。
- Navigation：诊断可定位到文件、任务、设备、产物或设置页面。

### 5.4 统一安全与权限
- Project Trust：项目打开、Gradle Sync、构建脚本、插件和外部工具执行的信任状态。
- Capability Permission：文件、网络、进程、设备、凭据和远端连接权限。
- Secret Store：凭据引用、访问授权、脱敏和轮换提示。
- Audit Trail：高风险操作记录目标、参数、用户审批和结果。
- Supply Chain：依赖来源、校验和、签名、漏洞、许可证和产物来源。

### 5.5 统一可访问性与国际化
- 关键操作支持键盘导航、屏幕阅读器语义和可见焦点。
- 支持动态字体、窗口缩放、RTL 和高对比度检查。
- 字符串资源化、复数规则、日期/数字本地化和伪本地化测试。
- 颜色不能作为唯一状态表达方式。

## 6. 与现有路线图的去重和边界

以下能力已经在现有专项中有明确规划，应继续由原专项维护，不在本文件重复拆成新系统：

- 100 MiB 文本文件、无损分页/窗口缓存、文档事务和大文件性能：新编辑器架构。
- Java/Kotlin ATS 语法事实、项目符号索引、跨文件解析和 Class 上下游依赖：Class Import Dependency 与 Editor Intelligence。
- Gradle Wrapper、Tooling API、项目同步、Task Explorer、依赖树、构建缓存和 Build Analyzer：Gradle Tooling API Roadmap。
- Android Build Types、Flavors、Variants、Source Sets、Manifest/Resource Merge：Gradle Roadmap。
- Gradle TestLauncher、Unit/Instrumented Test、Test Explorer 和测试配置：Gradle Roadmap。
- Run/Debug/Deploy 的 Gradle 启动配置入口：Gradle Roadmap；Debugger 内部协议和调试 UI 由 CAP-03 负责。
- Gradle 构建性能与 Configuration Cache：Gradle Roadmap；应用运行时性能由 CAP-04 负责。
- ATS/TSH、Tree-sitter Grammar、选择器和运行时：Editor Features & ATS Roadmap。
- 桌面编辑器平台基础：Editor Features & ATS Roadmap；远程工作区由 CAP-09 负责。

## 7. 推荐实施顺序与依赖关系

### Phase A — IDE 工作台闭环基础
1. CAP-16 IDE 自身可观测性：先建立性能和稳定性基线。
2. CAP-01 Git / SCM：为后续自动化提供变更审查、分支和回滚基础。
3. CAP-02 设备与应用检查：打通真实设备上的运行反馈。
4. CAP-03 Debugger：形成可暂停、可检查和可定位的调试闭环。

### Phase B — Android 质量与产物能力
5. CAP-12 SDK / NDK / Emulator 管理。
6. CAP-11 Compose / Resource / UI 检查。
7. CAP-04 Profiler / Benchmark。
8. CAP-05 APK / AAB 分析。
9. CAP-06 Quality Gate / Release Readiness。

### Phase C — 可扩展和自动化平台
10. CAP-07 Plugin / Tool Registry。
11. CAP-08 AI Agent / MCP 工作台。
12. 将 Agent 执行绑定到 Git Worktree、Diff 审查、构建测试和设备验证。

### Phase D — 高级工作区与生态
13. CAP-15 Workspace Profiles / Recovery。
14. CAP-14 Documentation / API Browser。
15. CAP-10 Database / HTTP / API Tools。
16. CAP-13 CI/CD / Release Pipeline。
17. CAP-09 Remote Workspace。

依赖关系简图：

    IDE Observability + Git / SCM
                 |
                 v
        Stable IDE Workbench
                 |
        +--------+---------+
        |                  |
        v                  v
 Device Inspection     SDK / Emulator
        |                  |
        v                  |
     Debugger <------------+
        |
        +------> Profiler / Benchmark
        |
        +------> UI / Resource Tools
        |
        v
 Artifact Analysis ---> Quality Gate
        |
        v
 Plugin / Tool Registry
        |
        +------> AI Agent / MCP
        |             |
        |             +--> Worktree + Diff Review
        |             +--> Build/Test/Device Verification
        |
        +------> CI/CD / Remote Providers

## 8. 不建议现在纳入核心范围的项目

- 自建完整云端 CI 集群：优先集成现有 CI Provider，不先建设执行基础设施。
- 自建云端设备农场：先支持本地设备/模拟器和外部测试服务。
- 自建数据库服务器、API 网关或云端密钥服务：先做客户端 Provider。
- 无边界的插件市场：先稳定 API、权限、签名和兼容机制。
- 无审批的全自动 Agent：必须先有权限、Diff、Checkpoint 和验证闭环。
- 将所有语言都实现为完整编译器：ATS 负责语法事实，语言语义按专项逐步建设。
- 直接复制 Android Studio/IntelliJ 私有实现：仅参考公开工作流和公开 API。
- 把高权限设备控制、系统级修改或 root 能力作为普通设备默认能力。
- 仅为“功能数量”增加与主工作流无关的工具窗口或设置页。

## 9. 统一验收与状态追踪规范

每个能力域必须分别记录以下状态，不能用一个“完成”标签替代：

| 状态 | 含义 | 最低证据 |
|---|---|---|
| SPEC | 设计已明确 | 架构、API、边界、验收标准 |
| SOURCE | 有真实实现源码 | 源码路径、关键类和实现范围 |
| WIRED | 已接入应用工作流 | 真实入口、调用链和状态回传 |
| BUILD | 构建通过 | 对应模块/变体构建记录 |
| TEST | 自动化测试通过 | 单元、集成或端到端测试报告 |
| DEVICE | 真实设备验证 | 设备/API/ABI/步骤/结果 |
| PERF | 性能达到目标 | 固定环境、数据集和基准报告 |

所有新增路线图至少应定义：真实用户场景、数据模型与公开 API 来源、模块边界和依赖方向、错误/取消/部分成功/恢复策略、权限与安全边界、自动化正确性测试、性能指标和明确不支持的场景。

## 10. 研究参考资料

以下资料用于能力对照和 API 边界研究，不代表 ZeroStudio 应照搬对应产品的内部实现。

### Android Studio / Android Developers
- AI in Android Studio：Agent、MCP、权限、设备交互、测试生成和 UI 辅助  
  https://developer.android.com/studio/gemini/features
- Android Studio 工具总览：Layout Inspector、Profiler、Heap Dump、运行时检查  
  https://developer.android.com/studio/intro
- Network Inspector  
  https://developer.android.com/studio/debug/network-profiler
- Baseline Profiles  
  https://developer.android.com/topic/performance/baselineprofiles/overview
- Android Dependency Verification  
  https://developer.android.com/build/dependency-verification

### IntelliJ IDEA
- Project Analysis / Indexing  
  https://www.jetbrains.com/help/idea/project-analysis.html
- Remote Development  
  https://www.jetbrains.com/help/idea/remote-development-overview.html
- IntelliJ IDEA 2026.1 新能力（Agent、Worktree 等）  
  https://www.jetbrains.com/idea/whatsnew/2026-1/
- IDE 工具与 Profiler  
  https://www.jetbrains.com/idea/features/
- Database 与结构化搜索工作流  
  https://www.jetbrains.com/help/idea/instance-tutorials.html

### Visual Studio Code
- 核心编辑、运行、调试、测试、Git、终端、扩展和 Agent  
  https://code.visualstudio.com/docs
- 代码编辑与测试  
  https://code.visualstudio.com/features/code-editing
- 扩展体系  
  https://code.visualstudio.com/docs/extension-docs/overview

### Git / Gradle
- Git Worktree  
  https://git-scm.com/docs/git-worktree
- Gradle Configuration Cache  
  https://docs.gradle.org/current/userguide/configuration_cache.html
- Gradle Dependency Verification  
  https://docs.gradle.org/current/userguide/dependency_verification.html
- Gradle Dependency Locking  
  https://docs.gradle.org/current/userguide/dependency_locking.html
- Gradle Features  
  https://gradle.org/features/

---

**维护规则：** 本文是产品级候选能力地图。新增功能进入实施前，先核对现有路线图与源码，避免重复造轮子；确认公开 API 和平台权限边界；将候选能力拆为可验证阶段。任何规划项都不得被表述为已经实现。


## CAP-17 — Architecture Designer（P1）

目标：新增通用架构设计、图形预览与编辑工作台，支持手工设计、导入图表、基于 ATS/Tree-sitter/符号索引/Gradle 模型的代码反向解析，以及经用户授权和差异审查的 AI 架构生成。

能力范围：
- Canonical Diagram IR：稳定节点/边/分组/图层身份、schema version、来源证据、revision、事务、undo/redo、diff/merge。
- Compose Material 3 Workspace：自适应多面板、无限画布、节点/边编辑、分组、端口、对齐/分布、自动布局、小地图、属性检查器和源码定位。
- 图类型：System Context、Container/Component、Module/Package、Class/Type、Call、Sequence、Data Flow、ER、UI Navigation、Deployment、State Machine、Workflow 和自定义图。
- Reverse Engineering：ATS/Tree-sitter 提取语法事实；Symbol/LSP/Compiler/Gradle Provider 补充语义与构建事实；显示 unresolved/ambiguous/partial/stale 状态。
- Interop：Mermaid、PlantUML、Graphviz DOT、GraphML、Canonical JSON、SVG、PNG、PDF 和 Markdown；每个 Adapter 声明支持子集与信息损失。
- AI Assist：最小上下文打包、隐私过滤、结构化 ArchitectureProposal、schema 校验、Graph Diff 审批和可撤销提交；AI 推断不得伪装为代码事实。
- Architecture Governance：分层规则、禁止依赖、循环依赖、模块边界和实际结构与目标架构漂移。

架构边界：复用现有 editor-language/ATS、Tree-sitter、项目符号索引、Gradle Tooling API 和 core/chatai Provider；不重复创建 parser runtime、符号索引或 AI 网络栈。ATS 是语法事实提取层，不是完整类型/跨文件语义解析器。图模型不得依赖 Compose/Android、native parser node 或模型 SDK。

专项文档：
- [Architecture Designer 开发计划](architecture-designer/ARCHITECTURE_DESIGNER_PLAN.md)
- [Architecture Designer 源码文件地图](architecture-designer/ARCHITECTURE_DESIGNER_SOURCE_MAP.md)

状态：SPEC。实际实现前需审计当前 main 的 Editor Core、ATS/Tree-sitter、Symbol Index、Gradle Model、ChatAI 和存储 API。不得将规划路径标记为已实现。
