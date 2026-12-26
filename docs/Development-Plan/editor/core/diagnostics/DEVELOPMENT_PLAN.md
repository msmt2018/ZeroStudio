# Diagnostics Platform 分阶段开发计划

> 本计划是路线图，不代表任何阶段已经完成。每阶段必须以代码审计、测试和可复现验收证据关闭。

## P0：现状审计与边界确认

- 盘点 `editor-language`、`editor-lsp`、`editor-api`、`document-engine` 的源码、公开契约、测试和 Gradle 依赖。
- 审计现有诊断模型、LSP Diagnostic/CodeAction 适配、文档坐标转换、文档版本与快照接口。
- 检查现有语言服务、Tree-sitter/ATS、TSH、编译器及分析器集成，识别重复能力。
- 核对 Android/ARM64 上 JVM、原生 ELF 和外部工具运行限制。
- 输出真实源码文件地图、依赖图、缺口清单和模块决策记录。
- 验收：所有规划边界均能映射到现有源码或明确的新增职责；无重复文档模型。

## P1：统一 API 与数据模型

- 定义 Diagnostic、RelatedLocation、Evidence、Source、RuleDescriptor、AnalyzerMetadata。
- 定义 AnalyzerProvider、DiagnosticSource、AnalysisRequest、AnalysisResult。
- 定义 URI、Range、编码、文档版本和项目上下文契约。
- 定义严重级别、类别、规则 ID 和稳定 fingerprint。
- 验收：可接入模拟 Provider，覆盖单文件、多文件、取消、过期结果和错误输出。

## P2：LSP 诊断接入

- 在 `editor-lsp` 内确认或实现诊断通知、Pull Diagnostics、Code Action 的适配。
- 支持服务器能力协商、推送/拉取诊断模型、结果 ID、版本字段及刷新请求。
- 将 LSP 结果映射到统一模型；保留原始来源元数据。
- 处理服务器重启、工作区切换、诊断清除和文档关闭。
- 验收：服务器重启及文档快速编辑时无陈旧诊断覆盖。

## P3：调度、聚合和缓存

- 实现优先级、节流、并发配额、取消和任务去重。
- 支持文档级、保存时、构建时、模块级和全工作区任务。
- 实现规则映射、重复诊断合并、稳定排序和缓存失效。
- 验收：高频编辑不会无限积压任务；旧 revision 结果无法提交。

## P4：本地运行时和分析器管理

- 建立分析器清单、版本、校验和、许可、平台 ABI 和依赖元数据。
- 支持内置安装、用户离线导入、启停、健康检查、更新和回滚。
- 设计 JVM in-process、JVM worker、Android 原生库和外部进程执行模式。
- 评估 proot/chroot 等本地 Linux 用户态环境是否可作为特定工具的可选执行后端，不作为所有分析器的前置条件。
- 验收：断网环境可发现并运行已安装工具；不支持的二进制明确报告不可运行。

## P5：首批语言与工具集成

优先顺序：
1. Kotlin：Kotlin LSP/编译器诊断及经版本核验的 Detekt、ktlint。
2. Java：Eclipse JDT LS、javac；按需评估 Error Prone、Checkstyle、PMD、SpotBugs。
3. Android：Android Lint、Manifest、资源和 Gradle 相关检查。
4. C/C++：clangd、Clang diagnostics、clang-tidy；以 compile_commands.json 或等价编译上下文为基础。

验收：每种语言提供单文件、项目上下文、离线运行、诊断定位和来源追踪测试。

## P6：Web 与脚本语言

- TypeScript/JavaScript：TypeScript Compiler、typescript-eslint、ESLint。
- HTML/CSS/Vue 等：对应语言服务或编译器、Stylelint 和模板分析器。
- Python：Ruff、Mypy/Pyright 等按兼容性选择。
- Shell：ShellCheck、shfmt。
- 验收：工具版本、规则集和项目配置可锁定，分析不依赖运行时联网。

## P7：配置与工程文件

覆盖 JSON/JSONC、YAML、TOML、XML、Properties、INI、ENV、CMake、Gradle、Dockerfile、Markdown、SQL、OpenAPI、GraphQL、Protobuf 和 GitHub Actions 等。
优先采用官方解析器、Schema 和对应生态工具；对无语义上下文的文件明确标记为语法/Schema 级诊断。

## P8：修复事务

- 统一 LSP CodeAction、分析器自动修复和内建 Quick Fix。
- 定义修复等级、前置条件、文档版本检查、工作区编辑事务和回滚。
- 修复后触发受影响文件重新分析并验证。
- 验收：多文件修复具备冲突检测、原子性或可恢复回滚，不丢失用户并发编辑。

## P9：项目级深度分析

- 建立增量项目索引和跨文件依赖关系。
- 增加安全、性能、复杂度、依赖和 API 兼容性专项 Provider。
- 数据流/控制流分析只接受工具实际提供的证据，不由 UI 或聚合器推测。
- 验收：分析范围、工具能力和证据完整性均可追溯。

## P10：基线、历史、报告与 UI

- 实现基线生成/更新、忽略规则、过期抑制和历史趋势。
- 提供 Problems UI、过滤、分组、跳转、详情、修复和报告导出。
- 评估 SARIF 等通用格式的导入导出。
- 验收：UI 不在主线程执行分析；诊断可从列表准确定位到文档范围。

## 全局验收门槛

- 离线：分析期间不要求云端连接，不上传项目源代码。
- 正确性：坐标映射与文档编码一致，版本隔离可靠。
- 稳定性：分析器异常隔离，任务可取消，资源可回收。
- 性能：有单文件/大文件/多模块基准和内存上限。
- 安全：分析器来源、签名/哈希、许可和进程权限经过审核。
- 可维护性：工具版本、规则版本、配置和结果可复现。
