# PSI Reference API 逐文件替代审计

- Repository: `msmt2018/ZeroStudio`
- Branch: `feature/psi-like-language-platform-core`
- Audited revision: `678d8af4655e71ad13b3c9c8b7d93037bea135b1`
- Reference root: `editor-core/editor-language/reference/core-api/src/com/intellij/psi/`
- Replacement root: `editor-core/editor-language/src/main/kotlin/com/zerostudio/idea/editor/language/`

## 1. 统计口径

GitHub reference tree 当前递归盘点得到 **252 个 Java/Kotlin 源文件**。用户交接记录中的 255 是待核对数字；两者差额 3 项尚未确认是否为非 Java/Kotlin 源码、生成文件或统计范围差异。本审计不将 252 伪装成 255，也不把目录数量当作实现数量。

当前生产源码树中有 35 个 Kotlin 文件（包含一个 editor/analysis 下的符号解析文件）；其中属于 language platform 的文件见第 3 节。参考源码是 API/实现行为的研究输入，不是要复制进运行时的 IntelliJ 代码。

## 2. 状态定义

| 状态 | 含义 | 计入完成率 |
|---|---|---:|
| NOT_STARTED | 未发现对应 ZeroStudio 实现 | 否 |
| CONTRACT | 只有接口、数据类型或协议，缺少完整执行实现 | 否 |
| IMPLEMENTED | 有可执行实现，但尚未证明真实语言前端接线 | 部分 |
| WIRED | 已接入真实 LanguageFrontend / workspace / document 生命周期 | 是 |
| TESTED | 有针对性测试覆盖，测试结果已实际通过 | 是 |
| BUILD_VERIFIED | 对应模块构建和测试在 CI 中通过 | 是 |
| EXCLUDED | IntelliJ 专属基础设施或非通用 PSI 能力，已明确排除或延后 | 不纳入分母，必须记录理由 |

注意：存在同名类、相似命名或 API 声明，不足以判定 IMPLEMENTED。必须检查行为、生命周期、错误处理、取消传播、版本一致性和并发边界。

## 3. 已存在的 ZeroStudio 生产源码

以下文件已存在于当前分支。此表只证明文件存在，不代表它们覆盖了所有 IntelliJ 参考行为。

| ZeroStudio 源码 | 覆盖能力 | 当前审计状态 |
|---|---|---|
| `language/api/LanguagePlatformApi.kt` | 语言平台入口契约 | CONTRACT |
| `language/core/IncrementalStructurePrimitives.kt` | 增量结构基础原语 | IMPLEMENTED |
| `language/core/IndexedLanguageStructureSnapshot.kt` | 结构快照与索引 | IMPLEMENTED |
| `language/core/api/PlatformCoreContracts.kt` | 平台核心契约 | CONTRACT |
| `language/core/impl/DefaultPlatformProviderRegistry.kt` | Provider 注册与生命周期 | IMPLEMENTED |
| `language/impl/LanguageFrontendRegistry.kt` | Frontend 注册与租约 | IMPLEMENTED |
| `language/lexing/IncrementalLexing.kt` | 增量词法协议与实现 | IMPLEMENTED |
| `language/psi/api/PsiAdvancedElements.kt` | 高级元素契约 | CONTRACT |
| `language/psi/api/PsiCache.kt` | 有界 PSI 缓存 | IMPLEMENTED |
| `language/psi/api/PsiCompatibilityAdapters.kt` | 中立兼容适配器 | CONTRACT |
| `language/psi/api/PsiDocument.kt` | 文档管理抽象 | CONTRACT |
| `language/psi/api/PsiElement.kt` | PSI 元素与文件基础模型 | IMPLEMENTED |
| `language/psi/api/PsiElementKinds.kt` | 元素种类 | CONTRACT |
| `language/psi/api/PsiFactories.kt` | 元素/文件工厂入口 | CONTRACT |
| `language/psi/api/PsiFileSystem.kt` | 文件系统抽象 | CONTRACT |
| `language/psi/api/PsiFileViewProvider.kt` | 文件视图与多语言快照 | IMPLEMENTED |
| `language/psi/api/PsiLanguageInjection.kt` | 语言注入契约 | CONTRACT |
| `language/psi/api/PsiLanguageSubstitution.kt` | 文件上下文与语言替换 | IMPLEMENTED |
| `language/psi/api/PsiManager.kt` | Workspace PSI 管理 | CONTRACT |
| `language/psi/api/PsiPackagesAndSearch.kt` | 包和搜索基础契约 | CONTRACT |
| `language/psi/api/PsiQualifiedReferenceAdapter.kt` | 限定名引用适配 | IMPLEMENTED |
| `language/psi/api/PsiReference.kt` | 引用与解析结果模型 | CONTRACT |
| `language/psi/api/PsiReferenceProviders.kt` | Provider 抽象 | CONTRACT |
| `language/psi/api/PsiReferenceRanges.kt` | 多范围与 UTF-8 映射 | IMPLEMENTED |
| `language/psi/api/PsiReferenceRegistry.kt` | 引用注册表 | IMPLEMENTED |
| `language/psi/api/PsiResolution.kt` | Resolve、修改计数与编辑意图 | CONTRACT |
| `language/psi/api/PsiScopeProcessing.kt` | Scope Processor 契约 | CONTRACT |
| `language/psi/api/PsiSmartPointers.kt` | 稳定锚点指针 | IMPLEMENTED |
| `language/psi/api/PsiTraversal.kt` | 有界遍历 | IMPLEMENTED |
| `language/psi/api/PsiTreeEvents.kt` | 结构变更事件 | IMPLEMENTED |
| `language/psi/api/PsiTreeUtil.kt` | PSI 树工具 | IMPLEMENTED |
| `language/psi/api/PsiVisitors.kt` | Visitor 模型 | IMPLEMENTED |
| `language/structure/ProgramStructure.kt` | 程序结构模型 | IMPLEMENTED |
| `language/structure/ProgramStructureResolver.kt` | 程序结构解析 | IMPLEMENTED |

## 4. 按参考目录的逐项审计结论

### 4.1 根目录 PSI API

| 参考文件组 | ZeroStudio 对应入口 | 结论 |
|---|---|---|
| `PsiElement`, `PsiFile`, `PsiNamedElement`, `PsiNameIdentifierOwner`, `PsiQualifiedNamedElement` | `PsiElement.kt`, `PsiAdvancedElements.kt` | 基础模型已有；注释、错误节点、空白节点、代码片段、编译文件、镜像元素等细分语义未逐项完成 |
| `PsiElementVisitor`, `PsiRecursiveElementVisitor`, `PsiRecursiveElementWalkingVisitor`, `PsiWalkingState`, `SyntaxTraverser` | `PsiVisitors.kt`, `PsiTraversal.kt`, `PsiTreeUtil.kt` | 通用有界遍历已有；所有 Visitor 兼容行为和遍历状态语义仍需逐项验证 |
| `PsiReference`, `PsiPolyVariantReference`, `PsiReferenceBase`, `ResolveResult`, `ResolveState`, `ResolvingHint` | `PsiReference.kt` | 基础引用模型有；Base、ResolveState/Hints 等完整行为未完成 |
| `PsiReferenceContributor`, `PsiReferenceProvider`, `PsiReferenceRegistrar`, `PsiReferenceService`, `PsiReferencesWrapper`, `PsiReferenceProviderBean` | `PsiReferenceProviders.kt`, `PsiReferenceRegistry.kt` | Provider/Registry 基础能力有；Contributor 生命周期、Service 收集流程、Wrapper 与配置 Bean 尚未证明完整 |
| `MultiRangeReference`, `ReferenceRange`, `PsiQualifiedReference` | `PsiReferenceRanges.kt`, `PsiQualifiedReferenceAdapter.kt` | 范围映射和限定名适配器已有；需接入真实语言前端 |
| `PsiManager`, `PsiDocumentManager`, `PsiDocumentListener` | `PsiManager.kt`, `PsiDocument.kt` | 管理抽象已有；完整文档事件桥接与宿主事务接线待完成 |
| `PsiDirectory`, `PsiFileSystemItem`, `PackagePrefixFileSystemItem` | `PsiFileSystem.kt` | 文件系统抽象已有；目录树、包前缀与实际 VFS provider 集成待完成 |
| `PsiFileFactory`, `PsiParserFacade`, `FileViewProviderFactory`, `LanguageFileViewProviders` | `PsiFactories.kt`, `PsiFileViewProvider.kt` | 工厂和视图入口有；完整 ParserFacade 与多语言 provider factory 生命周期待完成 |
| `SmartPointerManager`, `SmartPsiElementPointer`, `SmartPsiFileRange` | `PsiSmartPointers.kt` | 稳定锚点基础能力有；文件范围指针与编辑重定位边界需补齐 |
| `PsiTreeChangeEvent`, `PsiTreeChangeListener`, `PsiTreeChangeAdapter`, `PsiTreeAnyChangeAbstractAdapter` | `PsiTreeEvents.kt` | 事件模型有；全部事件类型映射和 adapter 便利层待补 |
| `PsiLanguageInjectionHost`, `LiteralTextEscaper`, `ContributedReferenceHost`, `HintedReferenceHost` | `PsiLanguageInjection.kt`, `PsiReferenceProviders.kt` | 注入契约有；Escaper 双向偏移映射、注入解析执行和 Host 提示机制待完成 |
| `ElementManipulator`, `AbstractElementManipulator`, `ElementManipulators`, `PsiCheckedRenameElement` | `PsiResolution.kt` | 编辑意图基础抽象有；Manipulator 注册、范围校验、Rename 检查和事务执行未完成 |
| `PsiLargeFile`, `PsiLargeTextFile`, `PsiLargeBinaryFile`, `PsiBinaryFile`, `PsiPlainTextFile` | 无完整专用替代 | NOT_STARTED/需与 document-engine 大文件分页能力协作 |
| `PsiComment`, `PsiDocCommentBase`, `PsiErrorElement`, `PsiWhiteSpace`, `PsiPlainText`, `PsiLiteralValue`, `PsiListLikeElement` | `PsiAdvancedElements.kt`, `PsiElementKinds.kt` | 只有部分通用契约；逐类语义和工厂未完成 |
| `PsiTarget`, `NavigatablePsiElement`, `DelegatePsiTarget`, `OriginInfoAwareElement` | 无完整替代 | NOT_STARTED |
| `ElementDescriptionProvider`, `ElementDescriptionUtil`, `ElementDescriptionLocation` | 无完整替代 | NOT_STARTED |
| `PsiMetaData` 相关根接口 | 无完整替代 | NOT_STARTED |
| `ParsingDiagnostics`, `FilePropertyKey`, `PsiLock` | 无完整替代 | 需设计中立诊断、文件属性与并发协议；不得复制 IntelliJ 锁模型 |

### 4.2 tree/

参考文件：`CustomLanguageASTComparator`, `CustomParsingType`, `ICompositeElementType`, `ICustomParsingType`, `IElementType`, `IFileElementType`, `ILazyParseableElementType`, `ILazyParseableElementTypeBase`, `ILeafElementType`, `ILightLazyParseableElementType`, `IReparseableElementType`, `IReparseableElementTypeBase`, `IReparseableLeafElementType`, `IStrongWhitespaceHolderElementType`, `ParentAwareTokenSet`, `ParentProviderElementType`, `StubFileElementType`, `TokenSet`。

**结论：CONTRACT/NOT_STARTED。** 当前结构快照不是 ElementType 系统的完整替代。需要独立的节点类型注册、TokenSet、Composite/Leaf/File 类型、lazy parse、reparse、parent-aware token set 和 stub-root 协议。

### 4.3 stubs/

参考文件：`BinaryFileStubBuilder`, `BinaryFileStubBuilders`, `EmptyStub`, `EmptyStubElementType`, `EmptyStubSerializer`, `Hash`, `ILightStubElementType`, `IStubElementType`, `IndexSink`, `LanguageStubDefinition`, `LanguageStubDescriptor`, `LightLanguageStubDefinition`, `LightStubElementFactory`, `MostlyUShortIntList`, `NamedStub`, `ObjectStubBase`, `ObjectStubSerializer`, `PsiFileStub`, `SerializerNotFoundException`, `StrippedIntOpenHashMap`, `Stub`, `StubBase`, `StubBuildCachedValuesManager`, `StubElement`, `StubElementFactory`, `StubElementRegistryService`, `StubElementTypeHolderEP`, `StubFieldAccessor`, `StubIndexKey`, `StubInputStream`, `StubList`, `StubOutputStream`, `StubRegistryExtension`, `StubSerializationUtil`, `StubSerializer`, `StubSerializingElementFactory`。

**结论：CONTRACT。** 目前存在 Stub 基础适配入口，但没有证据证明已具备完整 Stub 树、序列化格式、持久化、索引更新、增量维护、版本迁移和损坏恢复。必须作为独立子系统开发。

### 4.4 search/

参考文件：`AbstractFilesScope`, `CodeInsightContextAwareSearchScopes`, `CodeInsightContextByScope`, `CodeInsightContextInfoIntersection`, `CodeInsightContextInfoUnion`, `DelegatingGlobalSearchScope`, `EverythingGlobalScope`, `FileLanguageGlobalScope`, `FileScope`, `FileTypeRestrictionScope`, `FileWeakScope`, `FilesScopeWithDisplayName`, `GlobalAndLocalUnionScope`, `GlobalSearchScope`, `GlobalSearchScopeUtil`, `IntersectionFileEnumeration`, `IntersectionScope`, `LazyFilesScope`, `LocalSearchScope`, `NonClasspathDirectoriesScope`, `NotScope`, `ProjectAwareFileFilter`, `ProjectScope`, `ProjectScopeBuilder`, `PsiElementProcessor`, `PsiElementProcessorAdapter`, `PsiNonJavaFileReferenceProcessor`, `PsiSearchScopeUtil`, `RootBoundSearchScope`, `SearchScope`, `UnionCapableScope`, `UnionFileEnumeration`, `VirtualFileEnumeration`, `VirtualFileEnumerationAware`, `ExtensibleQueryFactory`。

**结论：CONTRACT。** `PsiPackagesAndSearch.kt` 只覆盖部分入口。完整 Scope 运算、惰性文件枚举、项目上下文、文件类型过滤、查询工厂、分页搜索、取消与索引协作尚未完成。

### 4.5 scope/

参考：`PsiScopeProcessor`。

**结论：CONTRACT。** 已有 `PsiScopeProcessing.kt`，仍需实现声明顺序、处理结果控制、ResolveState 数据传递、作用域链、取消传播以及语言前端集成。

### 4.6 util/

参考：`CachedValue`, `CachedValueProfiler`, `CachedValueProvider`, `CachedValuesManager`, `ParameterizedCachedValue`, `ParameterizedCachedValueProvider`, `PsiAwareObject`, `PsiCacheKey`, `PsiElementFilter`, `PsiFormatUtilBase`, `PsiModificationTracker`, `PsiTreeUtil`, `PsiUtilCore`, `PsiVersioningService`, `QualifiedName`, `ReadActionCache`, `ReadActionCachedValue`, `UnsupportedNodeElementTypeException`, `psiTreeUtil`。

**结论：部分 IMPLEMENTED。** `PsiCache.kt`、`PsiTreeUtil.kt` 已有实现基础；参数化缓存、依赖追踪、统一版本服务、QualifiedName 完整操作、格式化、过滤器及节点类型异常体系仍未逐项完成。ReadAction 不应照搬，应替换为版本化快照与明确的并发协议。

### 4.7 codeStyle/

参考：`ChangedRangesInfo`, `CodeStyleManager`, `CodeStyleSettingsFacade`, `DocCommentSettings`, `FormattingModeAwareIndentAdjuster`, `Indent`, `SuggestedNameInfo`。

**结论：NOT_STARTED。** 需要 ZeroStudio 自有格式化模型、缩进计算、格式化范围、文档事务适配及命名建议契约。

### 4.8 filters/

参考：`ElementFilter`, `ElementFilterBase`, `FilterPattern`, `PatternFilter`。

**结论：NOT_STARTED。** 需要中立元素过滤器组合、位置/父子关系过滤和可取消匹配。

### 4.9 meta/

参考：`MetaDataContributor`, `MetaDataRegistrar`, `PsiMetaData`, `PsiMetaOwner`, `PsiPresentableMetaData`, `PsiWritableMetaData`。

**结论：NOT_STARTED。** 需要 workspace 作用域元数据注册、读取、写入、失效和 provider 生命周期。

### 4.10 targets/

参考：`AliasingPsiTarget`, `AliasingPsiTargetMapper`, `DecapitalizedAliasingPsiTarget`。

**结论：NOT_STARTED。** 需要稳定目标 ID、别名映射、导航位置和目标失效协议。

### 4.11 templateLanguages/

参考：`ITemplateDataElementType`, `OuterLanguageElement`, `TemplateLanguage`, `TemplateLanguageFileViewProvider`, `TemplateLanguageUtil`。

**结论：NOT_STARTED。** 需要模板语言与宿主语言分层、片段映射、多语言 snapshot 和增量更新协议。

### 4.12 impl/

参考：`IndentHelper`, `ReferenceProvidersRegistry` 及 package 元信息。

**结论：需拆分审计。** 其中可迁移的缩进和 Provider 聚合能力应抽取为中立实现；依赖 IntelliJ Service、ExtensionPoint、VirtualFile、ASTNode 或项目容器的部分应明确 EXCLUDED，不得复制平台内部实现。

### 4.13 jsp/

参考：`IJspClassLevelDeclarationStatement`, `IJspCodeBlock`, `IJspJavaComment`, `IJspTemplateStatement` 及 JSP 类型标记。

**结论：EXCLUDED/P2 待评估。** JSP 是特定模板语言生态，不属于通用 PSI 核心必需能力。通用模板语言 API 完成后再评估是否提供独立扩展。

## 5. 主要未完成工作清单

1. Tree Element Type Core：类型注册、TokenSet、节点类型、Lazy Parse、Reparse。
2. Stub Core：树构建、序列化、持久化、索引、增量更新、损坏恢复。
3. Search Core：Scope 运算、文件枚举、搜索执行器、分页、取消、索引协调。
4. Scope Runtime：声明处理、ResolveState、作用域链和前端接线。
5. Reference Runtime：Contributor、Service、Wrapper、Base 类型、真实 provider 接线。
6. Injection Runtime：Escaper、双向偏移映射、注入解析和嵌套语言。
7. PSI File Variants：大文件、二进制、纯文本、编译文件、代码片段及细分节点语义。
8. Utility Runtime：参数化缓存、依赖追踪、版本服务、QualifiedName、格式化和过滤。
9. Meta / Target：元数据注册和导航目标别名。
10. Template Language：宿主/注入语言的多视图结构和增量同步。
11. CodeStyle：格式化、缩进、变更范围与命名建议。
12. Reference 全量核对：把 252 个源文件逐项归入 IMPLEMENTED/CONTRACT/NOT_STARTED/EXCLUDED，并为每项记录 ZeroStudio 目标文件及测试证据。

## 6. 验证状态

- Git 分支 HEAD：`678d8af4655e71ad13b3c9c8b7d93037bea135b1`。
- 本文档为源码树静态盘点，不代表构建或测试已通过。
- 未将 API 存在视为功能完成。
- 未将 IntelliJ 专属运行时基础设施计入 ZeroStudio 必须实现的目标。
- 下一阶段必须先完成 Tree Element Type Core，再推进 Stub 和 Search；每个阶段均需添加针对性单元测试并以 CI 结果更新状态。


## 7. 后续提交进展（HEAD 之后）

审计文档创建后，已开始 Tree Element Type Core 第一批实现：

- `language/tree/LanguageElementTypes.kt`
  - `LanguageElementTypeId` 和语言限定类型标识。
  - File / Composite / Leaf 元素类型描述。
  - 不可变、单语言、恰好一个 File root 的类型注册表。
  - 不可变 TokenSet，支持 union/intersect/subtract。
  - Parent-aware token set。
  - 增量 Reparse 请求、策略和决策类型。
  - Lazy composite node 状态及原子发布契约。
- `language/tree/LanguageElementTypesTest.kt`
  - 注册表根类型约束、重复 ID 和跨语言类型校验。
  - TokenSet 运算。
  - Parent-aware 类型过滤。
  - Reparse range length 判断。
  - Lazy / File / Leaf shape 检查。

这批源码是 Tree 子系统的第一阶段，尚不包括真实 Lazy Parse 执行器、语法树节点存储、父子索引、增量重解析算法或 Stub root 集成，不能标记为 Tree 全量完成。

## 8. 构建问题追踪

对上一轮 Editor Language CI（run `50612075147`）的编译日志复核，确认失败并非单纯 Maven 429；日志同时报告以下源码错误：

- `IndexedLanguageStructureSnapshot.kt:66`：lambda 参数末尾存在非法逗号，触发 Kotlin Unexpected tokens。
- `PsiFactories.kt:75` 和 `:134`：`DocumentSnapshot.id` 不存在，应使用文档模型公开的 `documentId`。

已提交对应修复：

- `eb7dcae63c0c1a50f6c84c1562ba10b302815403`
- `78af87e895ecdf051672918b59bd190e1101f7a7`

CI run `50614429116` 在当时仍处于运行中，且该 run 的 SHA 为修复前的 `9b624fe37f01bc176024a8804fc170eba043e5fa`。因此不能把这次修复描述为已通过 CI；必须等待包含 `78af87e` 的新验证结果。


## 9. Tree Runtime 第二批实现

新增：

- `tree/IndexedSyntaxTree.kt`
  - 不可变语法节点记录及半开字节范围。
  - 节点 ID 索引、父子双向一致性、范围包含和循环校验。
  - 强制单根树结构。
  - 有界直接子节点分页、祖先链查询、最小包含节点查询。
  - close 后拒绝访问。
  - Single-flight Lazy Parse：并发调用共享一次解析、只发布不可变完整结果、递归解析检测、稳定失败状态。
  - Conservative Incremental Reparse Policy：节点类型变化重建子树；类型不变且内容哈希和长度不变时复用；其它情况原位重解析。

- `tree/IndexedSyntaxTreeTest.kt`
  - 树索引、分页、最小包含节点和祖先查询。
  - 非法父子引用及越界节点。
  - 关闭后访问保护。
  - Lazy Parse 单次执行、不可变发布、并发共享及失败不重试。
  - 保守重解析策略。

此实现仍是通用运行时底座，不等同于完整 Parser/AST 前端。当前尚未提供语法解析器执行、token 到节点构建、跨版本节点 ID 复用算法、结构快照桥接、错误恢复策略及真实语言接线。上述项目仍保留在 pending。

## 10. 当前提交验证边界

- 新增 Tree runtime 与测试源码已提交到当前分支。
- 最新分支 HEAD 需要以 GitHub branch 查询结果为准。
- 已启动的 Editor Language CI 运行基于旧提交 `a02d03cee8295b9549f12926407d50ea6510a6f7`，不包含第二批 Tree runtime 文件。
- 因此第二批源码目前状态为 SOURCE，不得标记为 BUILD_VERIFIED 或 TESTED。


## 11. Tree Runtime 第三批：类型绑定、构建器与子树替换

在前两批 Tree 基础上补充：

- `IndexedSyntaxTree` 可接收 `LanguageElementTypeRegistry`，校验语言 ID 和每个节点的 ElementType ID。
- `SyntaxTreeBuilder`：面向 Parser 输出的受校验构建入口；要求父节点先于子节点注册，自动建立父子索引；拒绝未知类型、跨语言类型、重复 ID、错误 File root 类型。
- `replaceSubtree`：以不可变事务方式替换一个非根子树，校验替换根的父节点、替换节点 ID 冲突和最终树结构；旧树不发生修改。
- Builder 节点插入先校验父节点，再写入索引，避免非法父引用导致 builder 内部留下半插入状态。
- 测试补充类型注册、构建器失败原子性、父子链接和子树替换旧树保留行为。

边界说明：`SyntaxTreeBuilder` 是 Parser 输出的结构装配器，不是 Lexer/Parser 本身；它不负责语法分析、错误恢复或 Token 生成。增量替换当前以完整 replacementRecords 为输入，尚未实现 edit-span 到最小重解析区域的自动推导、节点内容哈希计算、跨版本 ID 稳定化和父级范围自动更新。上述能力仍列为后续 Tree 工作。

## 12. 最新 CI 记录

本批源码提交后触发的 Editor Language Platform CI：`50614872855`，当前状态 pending；对应源码提交 `7c9268665d88daebc0d3e8b0191ed377ea5ab1e4`。测试文件随后更新至 `e36c37d427be686cbe740d8d68dc4d69b730611f`，需等待该 HEAD 对应的新一轮 CI。当前不标记 BUILD_VERIFIED。


## 13. Tree Runtime 第四批：Frontend Snapshot 接线与 Delta 重解析规划

新增：

- `tree/LanguageFrontendTreeSnapshot.kt`
  - 通过现有 `LanguageFrontendSessionFactory` 打开真实 `LanguageFrontend` 会话，不引入第二套 Parser 注册机制。
  - 从 `LanguageStructureSnapshot` 根节点开始，按 `children(parentId, offset, limit)` 分页读取结构。
  - 使用调用方提供的 `typeIdFor` 将中立 `ElementKindId` 映射到语言自有 `LanguageElementTypeId`，并由 `SyntaxTreeBuilder` 统一验证类型注册。
  - 保留前端会话与 Tree 的共同生命周期；关闭 Tree Snapshot 时同时释放树和 Frontend Session。
  - 对不完整快照、重复节点、无进展分页、预算超限和取消请求采取失败关闭，不发布半成品 Tree。
  - 当前 `textHash` 使用 0 作为“未提供源码哈希”值；适配层不伪造内容哈希，也不据此宣称跨版本复用。

- `tree/StructureDeltaReparsePlanner.kt`
  - 校验 `StructureDelta` 是否适用于当前快照的精确旧版本身份。
  - 将 edit oldRange 映射到 Tree 中最小包含节点，并合并显式 invalidated element IDs。
  - 折叠被其它候选祖先覆盖的子树区域，输出互不冗余的重解析根节点。
  - 文档身份/版本不匹配、前端 revision 变化、失效节点缺失或编辑超出树范围时回退完整重解析。
  - 规划器只选择重解析区域，不执行 Parser，也不更新节点范围或替换 Tree。

### 当前边界

- 已建立现有 LanguageFrontend -> LanguageStructureSnapshot -> IndexedSyntaxTree 的结构接线入口，但尚未接入具体语言 Parser 实现及真实项目语言。
- 现有 IncrementalLexerProvider / LanguageLexer 输出尚未与 Tree Builder 形成 Token 到 Leaf 节点的标准转换协议。
- Lazy Parse 当前仍是独立执行器，未接入前端 Tree Snapshot 的延迟子节点加载。
- StructureDelta 目前只计算保守重解析区域；跨版本节点复用、自动父级 range 更新、parser recovery 和多语言边界仍未实现。
- TokenSet 仍未提供针对 IndexedSyntaxTree 的直接查询 API。
- 因此本批状态为 SOURCE；不得标记 WIRED（具体语言接线）、TESTED 或 BUILD_VERIFIED，直到补充测试并由 CI 验证。

## 14. 最新分支与 CI

- 当前分支 HEAD：`78e7a00e83804f6dca535e0e22115f5e63539e08`。
- 新增 Frontend Tree Snapshot 适配提交：`39236197e8973bd24478cef811ad7db15adde630`。
- 新增 StructureDelta 重解析规划提交：`78e7a00e83804f6dca535e0e22115f5e63539e08`。
- 前一轮 run `50614899699` 已取消，未进入源码编译步骤。
- 新提交触发的 Editor Language Platform CI run `50615026812` 仍在运行；Document I/O run `50615026818` 仍在运行；Android APK run `50615026841` 处于 pending。
- 本文档记录时，最新提交尚无通过 CI 的证据。


## 15. Tree Runtime 第五批：Lexer Leaf、TokenSet 查询与 Lazy Subtree

新增：

- `tree/LexicalTreeIntegration.kt`
  - 将现有 `IncrementalLexerProvider` 的 `LexingResult` 转换为 Tree Leaf 节点。
  - 要求提供精确的 `LexingRequest`、`LanguageFileIdentity`、Provider ID 和 revision，并调用现有 `validateAgainst` 校验文档版本、Provider 版本、范围和 token 预算。
  - 只接受 COMPLETE 且无 continuation 的词法结果，拒绝把局部 token 页伪装成完整子树。
  - 校验叶节点类型、父节点范围、token 顺序、节点 ID 冲突和目标父节点为空。
  - 提供 `findByTokenSet`，支持类型集合、Parent-aware 类型过滤、范围限制和结果上限。

- `tree/LazySyntaxSubtree.kt`
  - 新增基于真实 `SyntaxNodeRecord` 的 Single-flight Lazy Subtree。
  - 并发请求共享一次解析；递归解析被拒绝；失败状态稳定，不自动重试。
  - 解析结果以不可变列表发布。
  - `materializeInto` 通过现有 `replaceSubtree` 创建新 Tree，并由 Tree 构造过程验证完整父子关系、范围和节点 ID。
  - 原始 Tree 保持不可变。

新增测试：

- `tree/LexicalTreeIntegrationTest.kt`：TokenSet、Parent-aware TokenSet、范围过滤和结果数量上限。
- `tree/LazySyntaxSubtreeTest.kt`：Lazy Subtree 单次执行、替换结果、原树保留和失败不重试。

### 本批限制

- Lexer Leaf 适配要求目标父节点当前没有子节点；现阶段不自动替换已存在的词法区间。
- Lexer token 的 ElementType 和 SyntaxNodeId 由语言适配层提供，平台不推断语言语法类型。
- 内容哈希回调默认返回 0；调用方未提供真实哈希时，不允许据此声称节点内容相同。
- Lazy Subtree 是同步解析回调；异步 Parser 仍需由上层调度后传入完整解析结果。
- TokenSet 查询当前通过有界树遍历完成，尚未建立独立类型倒排索引。
- Parser 错误恢复、多语言边界、跨版本节点复用和自动父范围更新仍待完成。

## 16. 最新 CI 状态

- 当前源码提交序列包含 Lexer Leaf/TokenSet、Lazy Subtree 及其测试。
- 之前 run `50615241213` 的 Checkout 已被后续提交取消，未执行编译步骤。
- 需要以包含本节源码的最新 HEAD 所触发的 Editor Language Platform CI 为准；在编译和单元测试实际通过前，不得标记 BUILD_VERIFIED。
