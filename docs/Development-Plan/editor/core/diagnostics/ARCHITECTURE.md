# Diagnostics Platform 总体架构

## 1. 与现有 Editor Core 的关系

当前 Editor Core 的模块职责以 `editor-core/README.md` 为准：

- `editor-api`：稳定编辑器公共契约。
- `document-engine`：唯一权威 Piece Tree、文档事务、快照与修订版本。
- `editor-language`：语言契约、ATS/TSH、Tree-sitter 适配和分析路由。
- `editor-lsp`：LSP4J 模型、传输、客户端和会话编排。
- `editor-presentation` / `editor-core`：编辑器渲染与 Compose 宿主。

Diagnostics Platform 必须复用现有文档版本、快照、坐标映射和语言上下文，不得另建第二套文档真相或坐标体系。规划中的逻辑组件不等于最终 Gradle 模块；P0 审计后再决定合并或拆分。

## 2. 逻辑组件

1. **Diagnostics API**：诊断模型、来源契约、Provider、规则、修复和报告接口。
2. **Source Adapters**：LSP、编译器、构建工具和独立分析器适配器。
3. **Orchestrator**：分析请求编排、任务依赖、优先级、去重和生命周期。
4. **Scheduler**：增量触发、节流、并发限制、取消和资源配额。
5. **Runtime Manager**：JVM/原生/外部进程运行时发现、启动、健康检查和回收。
6. **Normalizer**：路径、坐标、严重级别、规则标识和消息归一化。
7. **Aggregator**：多来源合并、重复检测、排序、过滤和冲突处理。
8. **Index & Cache**：项目上下文索引、输入指纹、结果缓存和失效。
9. **Baseline & Suppression**：历史基线、忽略规则、作用域和过期检测。
10. **Fix Engine**：Code Action 转换、修复候选验证、事务应用、回滚和复查。
11. **History & Reporting**：诊断快照、质量趋势、SARIF/JSON 等报告出口。
12. **UI**：问题工具窗口、编辑器标记、过滤、详情、定位和修复交互。

## 3. 数据流

```text
Document / Workspace Change
          |
          v
Diagnostics Request + Revision Fence
          |
          v
Orchestrator / Scheduler
          |
          +---- LSP Adapter --------> editor-lsp session
          |
          +---- Compiler Provider --> local compiler/build tool
          |
          +---- Analyzer Provider --> local analyzer runtime
          |
          +---- Built-in Provider --> ZeroStudio rules
          |
          v
Normalizer
          |
          v
Aggregator / Deduplicator
          |
          +---- Cache / Baseline / History
          |
          v
Diagnostics State
          |
          +---- Editor decorations
          +---- Problems UI
          +---- Reports
          |
          v
Quick Fix Engine --> Version check --> Workspace transaction
                                      --> Re-analysis / verification
```

## 4. 模块边界

- `editor-lsp` 保持 LSP 协议、JSON-RPC、传输和会话生命周期的唯一归属。Diagnostics 不复制 LSP DTO 或实现第二套协议栈。
- `editor-language` 提供语言与项目上下文；不把具体 LSP 服务器进程管理或第三方分析器实现塞入该模块。
- 诊断核心不依赖 Compose、Activity 或 Android View。
- UI 不直接启动分析器进程，也不直接解析第三方工具原始输出。
- 分析器 Provider 不直接修改文档；修复必须经过 Fix Engine 和文档事务接口。
- 不引入第二套 Piece Tree、Rope、文档版本或位置编码模型。
- 不把 TSH 高亮引擎当作静态分析器。

## 5. 结果一致性

每个分析请求携带 workspace identity、document URI、document revision、项目配置版本及分析器配置指纹。结果提交前必须校验请求仍然有效。对已变化文档的旧结果应丢弃或明确标记为过期，不能覆盖较新诊断。

## 6. 失败隔离

单个分析器超时、崩溃、输出损坏或版本不兼容，不得使编辑器主进程崩溃。进程型分析器应支持超时终止、输出上限、并发限制、临时目录隔离和退出码分类。
