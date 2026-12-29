# 语言与分析器支持矩阵

> 本表是候选集成目录，不是已支持清单。最终选择必须核对项目当前版本、许可、JVM/Android/ARM64 兼容性、离线依赖和维护状态。

| 语言/文件类型 | LSP/语言服务候选 | 非 LSP 分析候选 | 重点诊断 |
| --- | --- | --- | --- |
| Kotlin | Kotlin LSP；兼容的 Kotlin Language Server | Kotlin compiler diagnostics、Detekt、ktlint | 语法、类型、语义、协程、规范 |
| Java | Eclipse JDT LS | javac、Error Prone、PMD、Checkstyle、SpotBugs | 类型、空安全风险、缺陷、规范 |
| Android | Android 语言服务 | Android Lint、AAPT2/Gradle 诊断 | Manifest、资源、兼容性、API 使用 |
| C/C++ | clangd | Clang、clang-tidy、Clang Static Analyzer | 编译、类型、内存、未定义行为、静态分析 |
| JavaScript | TypeScript Language Service | ESLint、typescript-eslint | 语法、类型（配置允许时）、规范 |
| TypeScript | TypeScript Language Service | TypeScript Compiler、ESLint | 类型、语义、严格模式 |
| HTML/CSS | 对应语言服务 | HTML validator、Stylelint | 结构、属性、样式 |
| Vue/Svelte/Angular | 官方/生态语言服务 | 对应编译器和模板分析器 | 模板、组件、类型、构建错误 |
| Python | Pyright/basedpyright 等 | Ruff、Mypy、compileall | 类型、语法、规范、缺陷 |
| Rust | rust-analyzer | rustc/Cargo Check、Clippy | 借用、类型、编译、Lint |
| Go | gopls | go vet、Staticcheck | 类型、并发、规范、缺陷 |
| PHP | Intelephense 等 | PHPStan、Psalm | 类型、数据流、缺陷 |
| Shell | Shell 语言服务（可选） | ShellCheck、shfmt | POSIX/Bash 语法和常见错误 |
| CMake | CMake 语言服务（可选） | CMake configure、lint 工具 | 配置、命令、生成阶段错误 |
| YAML | YAML 语言服务 | YAML parser、yamllint、JSON Schema | 语法、Schema、配置语义 |
| TOML | TOML 语言服务（可选） | Taplo、TOML parser | 语法、格式、Schema |
| JSON/JSONC | JSON 语言服务 | JSON parser、JSON Schema | 语法、Schema、重复键 |
| XML | XML 语言服务 | XML parser、XSD/DTD | 语法、Schema、命名空间 |
| Properties/INI/ENV | 专用 Provider | 解析器及项目自定义规则 | 编码、重复键、格式、配置引用 |
| Markdown/MDX | Markdown 语言服务（可选） | markdownlint、remark | 格式、链接、文档结构 |
| Gradle/Groovy/Kotlin DSL | Gradle Tooling/语言服务能力 | Gradle configuration/build diagnostics | DSL、插件、依赖、任务配置 |
| SQL | SQL 语言服务（可选） | SQLFluff、数据库方言解析器 | 语法、方言、迁移风险 |
| Dockerfile | Docker 语言服务（可选） | Hadolint、BuildKit diagnostics | 镜像、层、配置和安全 |
| OpenAPI/GraphQL/Protobuf | 对应语言服务 | 官方/生态 Schema 编译器 | Schema、兼容性、生成错误 |
| GitHub Actions | YAML/Workflow 服务 | actionlint | 工作流语法、表达式和配置 |

## 能力分层

- **L0 语法**：词法、解析、格式和结构错误。
- **L1 语义**：名称解析、作用域、符号和 API 解析。
- **L2 类型**：类型推断、类型检查和约束。
- **L3 项目上下文**：模块、依赖、构建参数、SDK、宏和目标平台。
- **L4 静态规则**：缺陷、规范、复杂度和危险模式。
- **L5 深度分析**：跨文件、控制流、数据流、污点、安全和性能。

某个工具只支持部分层级时，不得在产品能力矩阵中宣称其覆盖更高层级。

## 运行环境审查字段

每个工具接入前必须记录：官方来源、版本、许可证、发行包格式、目标 ABI、最低 Android API、运行时依赖、离线依赖闭包、启动方式、内存/CPU 预估、规则包机制、输入上下文、输出格式、取消方式、超时策略和维护状态。
