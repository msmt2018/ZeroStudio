# PSI Core API 平替覆盖与依赖边界

## 目标

对照 `reference/core-api/src/com/intellij/psi/` 的公开 PSI 契约建立 ZeroStudio 自有语言结构 API。实现不复制 IntelliJ 平台运行时，不暴露 `com.intellij.*`、K2 Analysis API、Tree-sitter native 指针、ANTLR runtime 或 LSP4J 类型。

源码根目录当前盘点为 115 个条目（包含子目录）；该目录是参考输入，不是运行时依赖。

## 已建立的 ZeroStudio 契约

| IntelliJ 参考能力 | ZeroStudio 替代入口 | 当前边界 |
|---|---|---|
| PsiElement / PsiFile / PsiNamedElement | `psi/api/PsiElement.kt` | 以版本化 LanguageStructureSnapshot 为数据源 |
| PsiElementVisitor / PsiRecursiveElementVisitor / PsiWalkingState | `PsiElement.kt`, `PsiVisitors.kt`, `PsiTraversal.kt` | 迭代式遍历；子节点缓冲与待处理前沿受节点预算约束 |
| PsiReference / PsiPolyVariantReference / ResolveResult | `PsiReference.kt` | 单目标、多目标解析结果 |
| PsiReferenceContributor / Provider / Registrar / Service | `PsiReferenceProviders.kt`, `PsiReferenceRegistry.kt` | 优先级排序、注册生命周期、提供者异常隔离 |\n| Multi-range reference | `PsiReferenceRanges.kt` | 多段 UTF-8 byte range 与拼接偏移映射 |
| PsiManager / PsiDocumentManager | `PsiManager.kt`, `PsiDocument.kt` | workspace 作用域，不使用 EDT/read-action 假设 |
| PsiDirectory / PsiFileSystemItem | `PsiFileSystem.kt` | 路径与文件系统由宿主提供，目录分页 |
| SmartPsiElementPointer | `PsiSmartPointers.kt` | 基于稳定锚点的重新解析，不持有 parser-native 节点 |
| PsiTreeChangeEvent / Listener / Adapter | `PsiTreeEvents.kt`, `PsiCompatibilityAdapters.kt` | 只发布已提交的结构变更 |
| PsiElementFactory / PsiFileFactory / PsiParserFacade | `PsiFactories.kt` | 解析委托给 LanguageFrontend adapter |
| FileViewProvider | `PsiFileViewProvider.kt` | 单语言与多语言视图；校验同一文档版本并集中关闭快照 |
| PsiLanguageInjectionHost / LiteralTextEscaper | `PsiLanguageInjection.kt` | 以 UTF-8 byte range 表达宿主映射 |
| PsiScopeProcessor / ResolveState / ResolveHelper | `PsiResolution.kt`, `PsiScopeProcessing.kt` | 语言适配器提供声明顺序与语义解析 |
| PsiModificationTracker | `PsiResolution.kt` | 文档级单调版本计数 |
| ElementManipulator / SmartPsiFileRange | `PsiResolution.kt` | 产生编辑意图，不直接修改文档 |
| PsiPackage / PsiDirectoryContainer | `PsiPackagesAndSearch.kt` | 包层级由语言适配器构建 |
| StubBuilder / StubBasedPsiElement / Search | `PsiCompatibilityAdapters.kt`, `PsiPackagesAndSearch.kt` | 轻量 stub 与索引存储接口 |
| QualifiedName / Literal / DocComment / LargeFile | `PsiAdvancedElements.kt` | 中立标记与数据契约 |

## 核心依赖替换原则

1. **AST/Tree**：不将 IntelliJ ASTNode、FlyweightCapableTreeStructure 或 TreeElement 暴露给调用方。由 `LanguageStructureSnapshot` 和分页 `ElementPage` 承载。
2. **Document**：不依赖 PsiLock、ReadAction、WriteAction 或 EDT。解析输入由不可变 `DocumentSnapshot` 提供；修改通过 `PsiEditPlan` 交给 document-engine 事务。
3. **VFS**：不依赖 VirtualFile、VirtualFileSystem。由 `PsiFileSystem`、`PsiFileSystemItem` 和 `PsiDirectoryPage` 替代。
4. **Project/Manager**：不引入 IntelliJ Project、ServiceManager 或全局单例。使用 workspace-scoped `PsiManager`。
5. **Resolve/Scope**：不依赖 ResolveCache、ResolveState、PsiScopeProcessor 的平台实现。语言前端负责声明、作用域和解析语义。
6. **Reference**：注册表只保存中立 pattern/provider。引用结果不得跨文档版本复用，缓存键必须包含 `LanguageFileIdentity`。
7. **Injection**：注入文本与宿主位置必须显式映射，所有范围统一采用 UTF-8 byte offset。
8. **Stub/Search**：Stub 是可重建的紧凑元数据，不保留完整 PSI 树；搜索结果通过稳定元素 ID 延迟恢复。

## 已知需要继续处理

- 对 reference 根目录及 `scope/`, `search/`, `stubs/`, `tree/`, `util/`, `impl/` 子目录逐项分类，区分公共语义、平台实现和 IntelliJ 专属基础设施。
- 完成语言替换/文件上下文与 qualified reference 的完整适配器和生命周期。\n- multi-range reference 已建立契约，仍需补充实现适配与行为测试。
- 完成 PSI cache / cached value 的中立版本失效机制。
- 完成 stub 索引的持久化格式、增量更新和损坏恢复。
- 为所有新增契约补充行为测试，并运行 editor-language 模块编译与单元测试。
- 审查所有 API 的内存上限、取消传播、快照 close 生命周期和并发访问约束。

## 验证记录

- 源码提交：已提交到 `feature/psi-like-language-platform-core`。
- Gradle 编译：尚未执行。
- 单元测试：尚未执行。
- 参考目录覆盖：持续盘点中；本文件不宣称 115 个条目均已实现。
