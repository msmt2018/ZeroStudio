# ZeroStudio PSI Reference 255 源码逐文件替代地图与开发审计

- Repository: `msmt2018/ZeroStudio`
- Branch: `feature/psi-like-language-platform-core`
- Reference root: `editor-core/editor-language/reference/core-api/src/com/intellij/psi/`
- Replacement root: `editor-core/editor-language/src/main/kotlin/com/zerostudio/idea/editor/language/`
- Reference tree SHA: `a15020731033665cb44ad1f0b8f2ad574784a4a1`
- 参考目录文件总数：**255**（其中 Java/Kotlin 源码 **252**，非源码元数据/文档文件 **3**）
- ZeroStudio 当前 Kotlin 生产源码文件数：**42**（包含 language/analysis 同级文件；仅作存在性统计）

## 1. 严格完成判定

本地图采用逐文件等价审计，不采用“同一模块存在类似类”作为完成依据。参考文件中的公开类型、方法、参数/返回契约、状态语义、异常行为、生命周期、并发/取消、版本一致性和边界行为必须在 ZeroStudio 自有 API 中有对应实现与测试证据。

- `COMPLETE`：逐项语义对照通过，生产实现完整，测试覆盖通过，并已接入实际调用链。
- `PARTIAL`：存在对应实现，但 API/行为/边界/集成有缺口；**按未完成计**。
- `CONTRACT_ONLY`：只有接口或数据类型；**按未完成计**。
- `NOT_STARTED`：没有可确认的对应实现；**按未完成计**。
- `EXCLUDED_PENDING_REVIEW`：平台专属/专用扩展候选，尚未完成排除评审；不计完成。
- 本轮没有任何文件被标记为 `COMPLETE`，因为尚未完成 255 项逐文件方法级一致性证明。

## 2. 目录级状态

| 参考目录 | ZeroStudio 候选实现 | 状态 | 结论 |
|---|---|---|---|
| 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL_OR_CONTRACT | 同一能力域已有抽象或部分实现；未完成逐文件方法/语义/生命周期对照。 |
| codeStyle | — | NOT_STARTED | 未发现专用 ZeroStudio CodeStyle 实现。 |
| filters | — | NOT_STARTED | 未发现专用 ElementFilter / PatternFilter 实现。 |
| impl | PsiReferenceProviders.kt（仅 Provider 基础） | PARTIAL_OR_CONTRACT | 仅存在部分中立能力；IntelliJ Service/ExtensionPoint/VirtualFile 实现不得照搬。 |
| jsp | — | EXCLUDED_PENDING_REVIEW | JSP 专用能力暂不纳入通用核心，需正式记录扩展边界；不能计为完成。 |
| meta | — | NOT_STARTED | 未发现元数据 Provider/Registrar/Owner/生命周期实现。 |
| scope | PsiScopeProcessing.kt | PARTIAL_OR_CONTRACT | 只有 Scope Processor 契约，执行、状态传递和前端接线未完成。 |
| search | PsiPackagesAndSearch.kt | PARTIAL_OR_CONTRACT | 只有部分搜索入口契约，Scope 运算、枚举、查询执行、取消与索引协作未完成。 |
| stubs | — | NOT_STARTED | 未发现 Stub 树、Serializer、持久化、IndexSink 和增量维护运行时。 |
| targets | — | NOT_STARTED | 未发现目标别名映射及稳定导航目标实现。 |
| templateLanguages | PsiFileViewProvider.kt / PsiLanguageInjection.kt | PARTIAL_OR_CONTRACT | 多语言视图/注入只有部分契约，模板宿主结构、映射及增量同步未完成。 |
| tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | SOURCE_PARTIAL | Tree runtime 已有第一批能力，但仍缺真实 Parser 接线、完整恢复集成、多语言边界、Hash 自动接线和 CI 验证。 |
| util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL_OR_CONTRACT | 仅部分缓存、树工具和指针能力；其余 API 与版本/缓存语义未逐项实现。 |

## 3. 255 个参考文件逐项地图（252 个代码源文件 + 3 个非代码文件）

| # | 参考源码相对路径 | 所属域 | ZeroStudio 候选替代文件/模块 | 当前状态 |
|---:|---|---|---|---|
| 1 | `reference/core-api/src/com/intellij/psi/AbstractElementManipulator.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 2 | `reference/core-api/src/com/intellij/psi/BasicInspectionVisitorBean.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 3 | `reference/core-api/src/com/intellij/psi/CommonClassNames.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 4 | `reference/core-api/src/com/intellij/psi/ContributedReferenceHost.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 5 | `reference/core-api/src/com/intellij/psi/DelegatePsiTarget.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 6 | `reference/core-api/src/com/intellij/psi/ElementDescriptionLocation.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 7 | `reference/core-api/src/com/intellij/psi/ElementDescriptionProvider.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 8 | `reference/core-api/src/com/intellij/psi/ElementDescriptionUtil.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 9 | `reference/core-api/src/com/intellij/psi/ElementManipulator.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 10 | `reference/core-api/src/com/intellij/psi/ElementManipulators.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 11 | `reference/core-api/src/com/intellij/psi/EmptyResolveResult.java` | 根目录 PSI API | `psi/api/PsiReference.kt`（nullable `PsiResolveResult` / `SnapshotPsiResolveResult`） | ✗ 未完成 |
| 12 | `reference/core-api/src/com/intellij/psi/ExternallyAnnotated.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 13 | `reference/core-api/src/com/intellij/psi/ExternallyDefinedPsiElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 14 | `reference/core-api/src/com/intellij/psi/FileContextProvider.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 15 | `reference/core-api/src/com/intellij/psi/FilePropertyKey.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 16 | `reference/core-api/src/com/intellij/psi/FileResolveScopeProvider.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 17 | `reference/core-api/src/com/intellij/psi/FileViewProvider.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 18 | `reference/core-api/src/com/intellij/psi/FileViewProviderFactory.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 19 | `reference/core-api/src/com/intellij/psi/HintedPsiElementVisitor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 20 | `reference/core-api/src/com/intellij/psi/HintedReferenceHost.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 21 | `reference/core-api/src/com/intellij/psi/LanguageFileViewProviders.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 22 | `reference/core-api/src/com/intellij/psi/LanguageSubstitutor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 23 | `reference/core-api/src/com/intellij/psi/LanguageSubstitutors.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 24 | `reference/core-api/src/com/intellij/psi/LiteralTextEscaper.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 25 | `reference/core-api/src/com/intellij/psi/MultiRangeReference.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 26 | `reference/core-api/src/com/intellij/psi/NavigatablePsiElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 27 | `reference/core-api/src/com/intellij/psi/OriginInfoAwareElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 28 | `reference/core-api/src/com/intellij/psi/PackagePrefixFileSystemItem.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 29 | `reference/core-api/src/com/intellij/psi/ParsingDiagnostics.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 30 | `reference/core-api/src/com/intellij/psi/PsiBinaryFile.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 31 | `reference/core-api/src/com/intellij/psi/PsiCheckedRenameElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 32 | `reference/core-api/src/com/intellij/psi/PsiCodeFragment.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 33 | `reference/core-api/src/com/intellij/psi/PsiComment.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 34 | `reference/core-api/src/com/intellij/psi/PsiCompiledElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 35 | `reference/core-api/src/com/intellij/psi/PsiCompiledFile.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 36 | `reference/core-api/src/com/intellij/psi/PsiDirectory.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 37 | `reference/core-api/src/com/intellij/psi/PsiDirectoryContainer.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 38 | `reference/core-api/src/com/intellij/psi/PsiDocCommentBase.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 39 | `reference/core-api/src/com/intellij/psi/PsiDocumentListener.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 40 | `reference/core-api/src/com/intellij/psi/PsiDocumentManager.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 41 | `reference/core-api/src/com/intellij/psi/PsiElement.java` | 根目录 PSI API | `psi/api/PsiElement.kt`（主映射）；`PsiAdvancedElements.kt`、`PsiReference.kt`、`PsiScopeProcessing.kt`（相关扩展） | ✗ 未完成 |
| 42 | `reference/core-api/src/com/intellij/psi/PsiElementResolveResult.java` | 根目录 PSI API | `psi/api/PsiReference.kt`（SnapshotPsiResolveResult）；`psi/api/PsiResolution.kt`（PsiResolveOutcome） | ✗ 未完成 |
| 43 | `reference/core-api/src/com/intellij/psi/PsiElementVisitor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | ✗ 未完成 |
| 44 | `reference/core-api/src/com/intellij/psi/PsiErrorElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 45 | `reference/core-api/src/com/intellij/psi/PsiFile.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | ✗ 未完成 |
| 46 | `reference/core-api/src/com/intellij/psi/PsiFileFactory.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 47 | `reference/core-api/src/com/intellij/psi/PsiFileSystemItem.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 48 | `reference/core-api/src/com/intellij/psi/PsiFileWithOneLanguage.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 49 | `reference/core-api/src/com/intellij/psi/PsiInvalidElementAccessException.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 50 | `reference/core-api/src/com/intellij/psi/PsiLanguageInjectionHost.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 51 | `reference/core-api/src/com/intellij/psi/PsiLanguageInjectionHostVisitor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 52 | `reference/core-api/src/com/intellij/psi/PsiLargeBinaryFile.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 53 | `reference/core-api/src/com/intellij/psi/PsiLargeFile.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 54 | `reference/core-api/src/com/intellij/psi/PsiLargeTextFile.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 55 | `reference/core-api/src/com/intellij/psi/PsiListLikeElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 56 | `reference/core-api/src/com/intellij/psi/PsiLiteralValue.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 57 | `reference/core-api/src/com/intellij/psi/PsiLock.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 58 | `reference/core-api/src/com/intellij/psi/PsiManager.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 59 | `reference/core-api/src/com/intellij/psi/PsiMirrorElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 60 | `reference/core-api/src/com/intellij/psi/PsiNameIdentifierOwner.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 61 | `reference/core-api/src/com/intellij/psi/PsiNamedElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 62 | `reference/core-api/src/com/intellij/psi/PsiNamedElementWithCustomPresentation.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 63 | `reference/core-api/src/com/intellij/psi/PsiParserFacade.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 64 | `reference/core-api/src/com/intellij/psi/PsiPlainText.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 65 | `reference/core-api/src/com/intellij/psi/PsiPlainTextFile.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 66 | `reference/core-api/src/com/intellij/psi/PsiPolyVariantReference.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 67 | `reference/core-api/src/com/intellij/psi/PsiPolyVariantReferenceBase.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 68 | `reference/core-api/src/com/intellij/psi/PsiQualifiedNamedElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 69 | `reference/core-api/src/com/intellij/psi/PsiQualifiedReference.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 70 | `reference/core-api/src/com/intellij/psi/PsiQualifiedReferenceElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 71 | `reference/core-api/src/com/intellij/psi/PsiRecursiveElementVisitor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 72 | `reference/core-api/src/com/intellij/psi/PsiRecursiveElementWalkingVisitor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 73 | `reference/core-api/src/com/intellij/psi/PsiRecursiveVisitor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 74 | `reference/core-api/src/com/intellij/psi/PsiReference.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 75 | `reference/core-api/src/com/intellij/psi/PsiReferenceBase.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 76 | `reference/core-api/src/com/intellij/psi/PsiReferenceContributor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 77 | `reference/core-api/src/com/intellij/psi/PsiReferenceProvider.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 78 | `reference/core-api/src/com/intellij/psi/PsiReferenceProviderBean.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 79 | `reference/core-api/src/com/intellij/psi/PsiReferenceRegistrar.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 80 | `reference/core-api/src/com/intellij/psi/PsiReferenceService.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 81 | `reference/core-api/src/com/intellij/psi/PsiReferencesWrapper.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 82 | `reference/core-api/src/com/intellij/psi/PsiTarget.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 83 | `reference/core-api/src/com/intellij/psi/PsiTreeAnyChangeAbstractAdapter.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 84 | `reference/core-api/src/com/intellij/psi/PsiTreeChangeAdapter.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 85 | `reference/core-api/src/com/intellij/psi/PsiTreeChangeEvent.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 86 | `reference/core-api/src/com/intellij/psi/PsiTreeChangeListener.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 87 | `reference/core-api/src/com/intellij/psi/PsiWalkingState.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 88 | `reference/core-api/src/com/intellij/psi/PsiWhiteSpace.java` | 根目录 PSI API | `psi/api/PsiElement.kt`、`tree/LanguageElementTypes.kt`、`api/LanguagePlatformApi.kt`、`tree/LexicalTreeIntegration.kt` | ✗ 未完成 |
| 89 | `reference/core-api/src/com/intellij/psi/ReferenceRange.java` | 根目录 PSI API | `psi/api/PsiReference.kt`、`psi/api/PsiElement.kt`、`api/LanguagePlatformApi.kt` | ✗ 未完成 |
| 90 | `reference/core-api/src/com/intellij/psi/ResolveResult.java` | 根目录 PSI API | `psi/api/PsiReference.kt`（PsiResolveResult / SnapshotPsiResolveResult）；`psi/api/PsiResolution.kt`（resolver/outcome 消费侧） | ✗ 未完成 |
| 91 | `reference/core-api/src/com/intellij/psi/ResolveState.java` | 根目录 PSI API | `psi/api/PsiResolution.kt`（PsiResolveState；仅概念映射） | ✗ 未完成 |
| 92 | `reference/core-api/src/com/intellij/psi/ResolvingHint.java` | 根目录 PSI API | `psi/api/PsiReference.kt`（PsiReference；缺少目标类型提示契约） | ✗ 未完成 |
| 93 | `reference/core-api/src/com/intellij/psi/SmartPointerManager.java` | 根目录 PSI API | `psi/api/PsiSmartPointers.kt`（anchor/pointer 抽象；缺少 manager 工厂与生命周期） | ✗ 未完成 |
| 94 | `reference/core-api/src/com/intellij/psi/SmartPsiElementPointer.java` | 根目录 PSI API | `psi/api/PsiSmartPointers.kt`（anchor/rebind 基础；缺少文件/项目/VFS/range 访问器及同步解引用契约） | ✗ 未完成 |
| 95 | `reference/core-api/src/com/intellij/psi/SmartPsiFileRange.java` | 根目录 PSI API | `psi/api/PsiSmartPointers.kt`（仅有版本绑定的 `PsiFileRangeAnchor`；缺少可重绑定范围 pointer、动态 range 与失效语义） | ✗ 未完成 |
| 96 | `reference/core-api/src/com/intellij/psi/StringEscapesTokenTypes.java` | 根目录 PSI API | `lexing/IncrementalLexing.kt`（通用词法 token）；`tree/LanguageElementTypes.kt`（语言元素类型与 TokenSet） | ✗ 未完成 |
| 97 | `reference/core-api/src/com/intellij/psi/StubBasedPsiElement.java` | 根目录 PSI API | `psi/api/PsiStubElements.kt`（typed Stub / StubBasedElement / element type / deprecated compatibility bridge / validating facade）；`psi/stubs/DefaultPsiStubTreeMaterializer.kt`（typed record rehydration） | PARTIAL | 元素侧 typed Stub API 和记录反序列化已实现；语言专属 Stub-backed PSI facade 与 lazy AST/tree 边界的集成仍需验证。 |
| 98 | `reference/core-api/src/com/intellij/psi/StubBuilder.java` | 根目录 PSI API | `psi/stubs/DefaultPsiStubTreeBuilder.kt`（bounded paged DFS）；`psi/stubs/DefaultPsiStubTreeMaterializer.kt`（typed lazy rehydration）；`psi/stubs/PsiDocumentStubLifecycle.kt` | PARTIAL |
| 99 | `reference/core-api/src/com/intellij/psi/SyntaxTraverser.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 100 | `reference/core-api/src/com/intellij/psi/SyntheticElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 101 | `reference/core-api/src/com/intellij/psi/TokenType.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 102 | `reference/core-api/src/com/intellij/psi/WhiteSpaceTokenType.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 103 | `reference/core-api/src/com/intellij/psi/codeStyle/ChangedRangesInfo.java` | codeStyle | — | NOT_STARTED |
| 104 | `reference/core-api/src/com/intellij/psi/codeStyle/CodeStyleManager.java` | codeStyle | — | NOT_STARTED |
| 105 | `reference/core-api/src/com/intellij/psi/codeStyle/CodeStyleSettingsFacade.java` | codeStyle | — | NOT_STARTED |
| 106 | `reference/core-api/src/com/intellij/psi/codeStyle/DocCommentSettings.java` | codeStyle | — | NOT_STARTED |
| 107 | `reference/core-api/src/com/intellij/psi/codeStyle/FormattingModeAwareIndentAdjuster.java` | codeStyle | — | NOT_STARTED |
| 108 | `reference/core-api/src/com/intellij/psi/codeStyle/Indent.java` | codeStyle | — | NOT_STARTED |
| 109 | `reference/core-api/src/com/intellij/psi/codeStyle/OWNERSHIP` | codeStyle | — | NOT_STARTED |
| 110 | `reference/core-api/src/com/intellij/psi/codeStyle/SuggestedNameInfo.java` | codeStyle | — | NOT_STARTED |
| 111 | `reference/core-api/src/com/intellij/psi/filters/ElementFilter.java` | filters | — | NOT_STARTED |
| 112 | `reference/core-api/src/com/intellij/psi/filters/ElementFilterBase.java` | filters | — | NOT_STARTED |
| 113 | `reference/core-api/src/com/intellij/psi/filters/position/FilterPattern.java` | filters | — | NOT_STARTED |
| 114 | `reference/core-api/src/com/intellij/psi/filters/position/PatternFilter.java` | filters | — | NOT_STARTED |
| 115 | `reference/core-api/src/com/intellij/psi/impl/source/codeStyle/IndentHelper.java` | impl | PsiReferenceProviders.kt（仅 Provider 基础） | PARTIAL |
| 116 | `reference/core-api/src/com/intellij/psi/impl/source/codeStyle/OWNERSHIP` | impl | PsiReferenceProviders.kt（仅 Provider 基础） | PARTIAL |
| 117 | `reference/core-api/src/com/intellij/psi/impl/source/resolve/reference/ReferenceProvidersRegistry.java` | impl | PsiReferenceProviders.kt（仅 Provider 基础） | PARTIAL |
| 118 | `reference/core-api/src/com/intellij/psi/jsp/IJspClassLevelDeclarationStatement.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 119 | `reference/core-api/src/com/intellij/psi/jsp/IJspCodeBlock.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 120 | `reference/core-api/src/com/intellij/psi/jsp/IJspJavaComment.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 121 | `reference/core-api/src/com/intellij/psi/jsp/IJspTemplateStatement.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 122 | `reference/core-api/src/com/intellij/psi/jsp/JspClassLevelDeclarationStatementType.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 123 | `reference/core-api/src/com/intellij/psi/jsp/JspCodeBlockType.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 124 | `reference/core-api/src/com/intellij/psi/jsp/JspCommentType.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 125 | `reference/core-api/src/com/intellij/psi/jsp/JspJavaCodeType.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 126 | `reference/core-api/src/com/intellij/psi/jsp/JspScriptletType.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 127 | `reference/core-api/src/com/intellij/psi/jsp/JspTemplateExpressionType.java` | jsp | — | EXCLUDED_PENDING_REVIEW |
| 128 | `reference/core-api/src/com/intellij/psi/meta/MetaDataContributor.java` | meta | — | NOT_STARTED |
| 129 | `reference/core-api/src/com/intellij/psi/meta/MetaDataRegistrar.java` | meta | — | NOT_STARTED |
| 130 | `reference/core-api/src/com/intellij/psi/meta/PsiMetaData.java` | meta | — | NOT_STARTED |
| 131 | `reference/core-api/src/com/intellij/psi/meta/PsiMetaOwner.java` | meta | — | NOT_STARTED |
| 132 | `reference/core-api/src/com/intellij/psi/meta/PsiPresentableMetaData.java` | meta | — | NOT_STARTED |
| 133 | `reference/core-api/src/com/intellij/psi/meta/PsiWritableMetaData.java` | meta | — | NOT_STARTED |
| 134 | `reference/core-api/src/com/intellij/psi/scope/PsiScopeProcessor.java` | scope | PsiScopeProcessing.kt | PARTIAL |
| 135 | `reference/core-api/src/com/intellij/psi/search/AbstractFilesScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 136 | `reference/core-api/src/com/intellij/psi/search/CodeInsightContextAwareSearchScopes.kt` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 137 | `reference/core-api/src/com/intellij/psi/search/CodeInsightContextByScope.kt` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 138 | `reference/core-api/src/com/intellij/psi/search/CodeInsightContextInfoIntersection.kt` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 139 | `reference/core-api/src/com/intellij/psi/search/CodeInsightContextInfoUnion.kt` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 140 | `reference/core-api/src/com/intellij/psi/search/DelegatingGlobalSearchScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 141 | `reference/core-api/src/com/intellij/psi/search/EverythingGlobalScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 142 | `reference/core-api/src/com/intellij/psi/search/FileLanguageGlobalScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 143 | `reference/core-api/src/com/intellij/psi/search/FileScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 144 | `reference/core-api/src/com/intellij/psi/search/FileTypeRestrictionScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 145 | `reference/core-api/src/com/intellij/psi/search/FileWeakScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 146 | `reference/core-api/src/com/intellij/psi/search/FilesScopeWithDisplayName.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 147 | `reference/core-api/src/com/intellij/psi/search/GlobalAndLocalUnionScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 148 | `reference/core-api/src/com/intellij/psi/search/GlobalSearchScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 149 | `reference/core-api/src/com/intellij/psi/search/GlobalSearchScopeUtil.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 150 | `reference/core-api/src/com/intellij/psi/search/IntersectionFileEnumeration.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 151 | `reference/core-api/src/com/intellij/psi/search/IntersectionScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 152 | `reference/core-api/src/com/intellij/psi/search/LazyFilesScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 153 | `reference/core-api/src/com/intellij/psi/search/LocalSearchScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 154 | `reference/core-api/src/com/intellij/psi/search/NonClasspathDirectoriesScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 155 | `reference/core-api/src/com/intellij/psi/search/NotScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 156 | `reference/core-api/src/com/intellij/psi/search/ProjectAwareFileFilter.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 157 | `reference/core-api/src/com/intellij/psi/search/ProjectScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 158 | `reference/core-api/src/com/intellij/psi/search/ProjectScopeBuilder.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 159 | `reference/core-api/src/com/intellij/psi/search/PsiElementProcessor.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 160 | `reference/core-api/src/com/intellij/psi/search/PsiElementProcessorAdapter.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 161 | `reference/core-api/src/com/intellij/psi/search/PsiNonJavaFileReferenceProcessor.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 162 | `reference/core-api/src/com/intellij/psi/search/PsiSearchScopeUtil.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 163 | `reference/core-api/src/com/intellij/psi/search/RootBoundSearchScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 164 | `reference/core-api/src/com/intellij/psi/search/SearchScope.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 165 | `reference/core-api/src/com/intellij/psi/search/UnionCapableScope.kt` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 166 | `reference/core-api/src/com/intellij/psi/search/UnionFileEnumeration.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 167 | `reference/core-api/src/com/intellij/psi/search/UnionScope.kt` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 168 | `reference/core-api/src/com/intellij/psi/search/impl/VirtualFileEnumeration.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 169 | `reference/core-api/src/com/intellij/psi/search/impl/VirtualFileEnumerationAware.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 170 | `reference/core-api/src/com/intellij/psi/search/impl/package-info.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 171 | `reference/core-api/src/com/intellij/psi/search/searches/ExtensibleQueryFactory.java` | search | PsiPackagesAndSearch.kt | PARTIAL |
| 172 | `reference/core-api/src/com/intellij/psi/smartPointers.kt` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 173 | `reference/core-api/src/com/intellij/psi/stubs/BinaryFileStubBuilder.java` | stubs | — | NOT_STARTED |
| 174 | `reference/core-api/src/com/intellij/psi/stubs/BinaryFileStubBuilders.java` | stubs | — | NOT_STARTED |
| 175 | `reference/core-api/src/com/intellij/psi/stubs/EmptyStub.java` | stubs | — | NOT_STARTED |
| 176 | `reference/core-api/src/com/intellij/psi/stubs/EmptyStubElementType.java` | stubs | — | NOT_STARTED |
| 177 | `reference/core-api/src/com/intellij/psi/stubs/EmptyStubSerializer.java` | stubs | — | NOT_STARTED |
| 178 | `reference/core-api/src/com/intellij/psi/stubs/Hash.java` | stubs | — | NOT_STARTED |
| 179 | `reference/core-api/src/com/intellij/psi/stubs/ILightStubElementType.java` | stubs | — | NOT_STARTED |
| 180 | `reference/core-api/src/com/intellij/psi/stubs/IStubElementType.java` | stubs | `psi/api/PsiStubElements.kt`（typed PsiStubElementType<S> descriptor / codec / identity validation） | PARTIAL | 已有统一 typed descriptor 与 codec；语言 extension discovery、完整 element type adapter 生命周期仍待实现。 |
| 181 | `reference/core-api/src/com/intellij/psi/stubs/IndexSink.java` | stubs | — | NOT_STARTED |
| 182 | `reference/core-api/src/com/intellij/psi/stubs/LanguageStubDefinition.kt` | stubs | — | NOT_STARTED |
| 183 | `reference/core-api/src/com/intellij/psi/stubs/LanguageStubDescriptor.kt` | stubs | — | NOT_STARTED |
| 184 | `reference/core-api/src/com/intellij/psi/stubs/LightLanguageStubDefinition.kt` | stubs | — | NOT_STARTED |
| 185 | `reference/core-api/src/com/intellij/psi/stubs/LightStubElementFactory.kt` | stubs | — | NOT_STARTED |
| 186 | `reference/core-api/src/com/intellij/psi/stubs/MostlyUShortIntList.java` | stubs | — | NOT_STARTED |
| 187 | `reference/core-api/src/com/intellij/psi/stubs/NamedStub.java` | stubs | — | NOT_STARTED |
| 188 | `reference/core-api/src/com/intellij/psi/stubs/ObjectStubBase.java` | stubs | — | NOT_STARTED |
| 189 | `reference/core-api/src/com/intellij/psi/stubs/ObjectStubSerializer.java` | stubs | — | NOT_STARTED |
| 190 | `reference/core-api/src/com/intellij/psi/stubs/PsiFileStub.java` | stubs | — | NOT_STARTED |
| 191 | `reference/core-api/src/com/intellij/psi/stubs/SerializerNotFoundException.java` | stubs | — | NOT_STARTED |
| 192 | `reference/core-api/src/com/intellij/psi/stubs/StrippedIntOpenHashMap.java` | stubs | — | NOT_STARTED |
| 193 | `reference/core-api/src/com/intellij/psi/stubs/Stub.java` | stubs | — | NOT_STARTED |
| 194 | `reference/core-api/src/com/intellij/psi/stubs/StubBase.java` | stubs | — | NOT_STARTED |
| 195 | `reference/core-api/src/com/intellij/psi/stubs/StubBuildCachedValuesManager.kt` | stubs | — | NOT_STARTED |
| 196 | `reference/core-api/src/com/intellij/psi/stubs/StubElement.java` | stubs | `psi/api/PsiStubElements.kt`（PsiStub parent / children / getPsi / identity contract） | PARTIAL | 基础 parent/children/getPsi 已实现；Stub 自身的 typed element-type accessor 和跨节点 child materialization 仍待补齐。 |
| 197 | `reference/core-api/src/com/intellij/psi/stubs/StubElementFactory.kt` | stubs | — | NOT_STARTED |
| 198 | `reference/core-api/src/com/intellij/psi/stubs/StubElementRegistryService.kt` | stubs | — | NOT_STARTED |
| 199 | `reference/core-api/src/com/intellij/psi/stubs/StubElementTypeHolderEP.java` | stubs | — | NOT_STARTED |
| 200 | `reference/core-api/src/com/intellij/psi/stubs/StubFieldAccessor.java` | stubs | — | NOT_STARTED |
| 201 | `reference/core-api/src/com/intellij/psi/stubs/StubIndexKey.java` | stubs | — | NOT_STARTED |
| 202 | `reference/core-api/src/com/intellij/psi/stubs/StubInputStream.java` | stubs | — | NOT_STARTED |
| 203 | `reference/core-api/src/com/intellij/psi/stubs/StubList.java` | stubs | — | NOT_STARTED |
| 204 | `reference/core-api/src/com/intellij/psi/stubs/StubOutputStream.java` | stubs | — | NOT_STARTED |
| 205 | `reference/core-api/src/com/intellij/psi/stubs/StubRegistryExtension.kt` | stubs | — | NOT_STARTED |
| 206 | `reference/core-api/src/com/intellij/psi/stubs/StubSerializationUtil.java` | stubs | — | NOT_STARTED |
| 207 | `reference/core-api/src/com/intellij/psi/stubs/StubSerializer.java` | stubs | — | NOT_STARTED |
| 208 | `reference/core-api/src/com/intellij/psi/stubs/StubSerializingElementFactory.kt` | stubs | — | NOT_STARTED |
| 209 | `reference/core-api/src/com/intellij/psi/stubs/package-info.java` | stubs | — | NOT_STARTED |
| 210 | `reference/core-api/src/com/intellij/psi/targets/AliasingPsiTarget.java` | targets | — | NOT_STARTED |
| 211 | `reference/core-api/src/com/intellij/psi/targets/AliasingPsiTargetMapper.java` | targets | — | NOT_STARTED |
| 212 | `reference/core-api/src/com/intellij/psi/targets/DecapitalizedAliasingPsiTarget.java` | targets | — | NOT_STARTED |
| 213 | `reference/core-api/src/com/intellij/psi/templateLanguages/ITemplateDataElementType.java` | templateLanguages | PsiFileViewProvider.kt / PsiLanguageInjection.kt | PARTIAL |
| 214 | `reference/core-api/src/com/intellij/psi/templateLanguages/OuterLanguageElement.java` | templateLanguages | PsiFileViewProvider.kt / PsiLanguageInjection.kt | PARTIAL |
| 215 | `reference/core-api/src/com/intellij/psi/templateLanguages/TemplateLanguage.java` | templateLanguages | PsiFileViewProvider.kt / PsiLanguageInjection.kt | PARTIAL |
| 216 | `reference/core-api/src/com/intellij/psi/templateLanguages/TemplateLanguageFileViewProvider.java` | templateLanguages | PsiFileViewProvider.kt / PsiLanguageInjection.kt | PARTIAL |
| 217 | `reference/core-api/src/com/intellij/psi/templateLanguages/TemplateLanguageUtil.java` | templateLanguages | PsiFileViewProvider.kt / PsiLanguageInjection.kt | PARTIAL |
| 218 | `reference/core-api/src/com/intellij/psi/tree/CustomLanguageASTComparator.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 219 | `reference/core-api/src/com/intellij/psi/tree/CustomParsingType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 220 | `reference/core-api/src/com/intellij/psi/tree/ICompositeElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 221 | `reference/core-api/src/com/intellij/psi/tree/ICustomParsingType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 222 | `reference/core-api/src/com/intellij/psi/tree/IElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 223 | `reference/core-api/src/com/intellij/psi/tree/IFileElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 224 | `reference/core-api/src/com/intellij/psi/tree/ILazyParseableElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 225 | `reference/core-api/src/com/intellij/psi/tree/ILazyParseableElementTypeBase.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 226 | `reference/core-api/src/com/intellij/psi/tree/ILeafElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 227 | `reference/core-api/src/com/intellij/psi/tree/ILightLazyParseableElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 228 | `reference/core-api/src/com/intellij/psi/tree/IReparseableElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 229 | `reference/core-api/src/com/intellij/psi/tree/IReparseableElementTypeBase.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 230 | `reference/core-api/src/com/intellij/psi/tree/IReparseableLeafElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 231 | `reference/core-api/src/com/intellij/psi/tree/IStrongWhitespaceHolderElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 232 | `reference/core-api/src/com/intellij/psi/tree/ParentAwareTokenSet.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 233 | `reference/core-api/src/com/intellij/psi/tree/ParentProviderElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 234 | `reference/core-api/src/com/intellij/psi/tree/StubFileElementType.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 235 | `reference/core-api/src/com/intellij/psi/tree/TokenSet.java` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 236 | `reference/core-api/src/com/intellij/psi/tree/package.html` | tree | tree/LanguageElementTypes.kt / tree/IndexedSyntaxTree.kt / tree/LanguageFrontendTreeSnapshot.kt / tree/LexicalTreeIntegration.kt / tree/LazySyntaxSubtree.kt / tree/ParserErrorRecovery.kt / tree/StructureDeltaReparsePlanner.kt | PARTIAL |
| 237 | `reference/core-api/src/com/intellij/psi/util/CachedValue.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 238 | `reference/core-api/src/com/intellij/psi/util/CachedValueProfiler.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 239 | `reference/core-api/src/com/intellij/psi/util/CachedValueProvider.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 240 | `reference/core-api/src/com/intellij/psi/util/CachedValuesManager.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 241 | `reference/core-api/src/com/intellij/psi/util/ParameterizedCachedValue.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 242 | `reference/core-api/src/com/intellij/psi/util/ParameterizedCachedValueProvider.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 243 | `reference/core-api/src/com/intellij/psi/util/PsiAwareObject.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 244 | `reference/core-api/src/com/intellij/psi/util/PsiCacheKey.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 245 | `reference/core-api/src/com/intellij/psi/util/PsiElementFilter.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 246 | `reference/core-api/src/com/intellij/psi/util/PsiFormatUtilBase.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 247 | `reference/core-api/src/com/intellij/psi/util/PsiModificationTracker.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 248 | `reference/core-api/src/com/intellij/psi/util/PsiTreeUtil.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 249 | `reference/core-api/src/com/intellij/psi/util/PsiUtilCore.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 250 | `reference/core-api/src/com/intellij/psi/util/PsiVersioningService.kt` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 251 | `reference/core-api/src/com/intellij/psi/util/QualifiedName.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 252 | `reference/core-api/src/com/intellij/psi/util/ReadActionCache.kt` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 253 | `reference/core-api/src/com/intellij/psi/util/ReadActionCachedValue.kt` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 254 | `reference/core-api/src/com/intellij/psi/util/UnsupportedNodeElementTypeException.java` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |
| 255 | `reference/core-api/src/com/intellij/psi/util/psiTreeUtil.kt` | util | PsiCache.kt / PsiTreeUtil.kt / PsiSmartPointers.kt | PARTIAL |

## 3.1 根级 PsiElement.java 逐 API 审计（当前处理项）

参考文件：`reference/core-api/src/com/intellij/psi/PsiElement.java`

ZeroStudio 主候选：`src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElement.kt`

参考文件定义 51 个抽象/显式方法签名、1 个默认方法和 2 个默认集合方法（textMatches 有两个重载），以及 EMPTY_ARRAY、ARRAY_FACTORY 两个静态常量。✓ 仅表示当前语义已有可确认对应；✗ 表示缺失、仅部分相似或行为未证明。本文件整体状态仍为 ✗ 未完成。

| # | IntelliJ 参考 API | ZeroStudio 当前对应 | 状态 | 缺口/审计说明 |
|---:|---|---|:---:|---|
| 1 | EMPTY_ARRAY | 无 | ✗ | 缺少可复用空元素数组常量；Kotlin List/Sequence 不能视为数组工厂等价物。 |
| 2 | ARRAY_FACTORY | 无 | ✗ | 缺少按数量创建 PsiElement 数组的工厂契约。 |
| 3 | getProject() | 无 | ✗ | 无 Project 中立上下文接口与元素归属校验。 |
| 4 | getLanguage() | SnapshotPsiFile.identity.languageId（仅文件可取） | ✗ | 元素本身无 LanguageDescriptor；无统一语言访问契约。 |
| 5 | getManager() | 无 | ✗ | 缺少 PsiManager 中立运行时服务及元素等价/生命周期入口。 |
| 6 | getChildren() | PsiElement.children(pageSize) | ✗ | 已有分页 Sequence，但不是完整数组 API；复合节点/叶节点暴露策略未定义。 |
| 7 | getParent() | PsiElement.parent | ✓ | 有父节点访问；仍需补测失效父节点、根节点与快照关闭行为。 |
| 8 | getFirstChild() | firstChild() | ✓ | 有首子节点查询；需验证分页后端边界和空子节点行为。 |
| 9 | getLastChild() | lastChild(pageSize) | ✗ | 通过遍历 Sequence 取末项，不具备有界/高效尾页定位语义。 |
| 10 | getNextSibling() | 无 | ✗ | 缺少稳定兄弟定位；需考虑分页和快照一致性。 |
| 11 | getPrevSibling() | 无 | ✗ | 缺少稳定兄弟定位。 |
| 12 | getContainingFile() | 无 | ✗ | 只有根节点包装；没有通用祖先文件定位和非文件节点语义。 |
| 13 | getTextRange() | range | ✗ | 有范围字段，但参考是文档文本坐标；当前范围为 UTF-8 byte 坐标，必须明确并提供无损转换契约。 |
| 14 | getTextRangeInParent() | 无 | ✗ | 缺少父相对范围及父子坐标一致性验证。 |
| 15 | getStartOffsetInParent() | 无 | ✗ | 缺少父相对起始偏移计算。 |
| 16 | getTextLength() | range.length 可间接计算 | ✗ | 当前是 UTF-8 字节长度，不是参考文本字符长度。 |
| 17 | findElementAt(offset) | findElementAt(byteOffset) | ✗ | 有按字节偏移查找；参考参数为文本偏移，边界/叶节点语义与复杂度需统一。 |
| 18 | findReferenceAt(offset) | 无 | ✗ | 缺少引用偏移查询和多引用重叠优先级策略。 |
| 19 | getTextOffset() | 无 | ✗ | 缺少导航文本偏移/name identifier 偏移契约。 |
| 20 | getText() | text(textProvider) | ✗ | 当前要求外部提供文本读取器；缺少绑定文档版本的无参文本读取。 |
| 21 | textToCharArray() | 无 | ✗ | 缺少字符数组快照语义和大文件内存预算策略。 |
| 22 | getNavigationElement() | PsiTarget / PsiNavigatable（独立扩展） | ✗ | 缺少主契约默认 self-target 和替代目标关系。 |
| 23 | getOriginalElement() | 无 | ✗ | 缺少原始元素/派生元素映射。 |
| 24 | textMatches(CharSequence) | 无 | ✗ | 缺少无整段复制的范围比较。 |
| 25 | textMatches(PsiElement) | 无 | ✗ | 缺少跨快照版本校验后的元素文本比较。 |
| 26 | textContains(char) | 无 | ✗ | 缺少字符扫描/编码语义。 |
| 27 | accept(visitor) | accept(visitor) | ✓ | 有基础单节点分派；需要扩展 visitor 类型分派和节点类别覆盖。 |
| 28 | acceptChildren(visitor) | 无 | ✗ | 缺少仅访问直接子节点的 visitor 入口及停止/取消语义。 |
| 29 | copy() | 无 | ✗ | 缺少文件副本/元素映射、独立 Resolve 上下文和快照所有权语义。 |
| 30 | add(element) | 无 | ✗ | 缺少 PSI 修改事务及新插入元素映射。 |
| 31 | addBefore(element, anchor) | 无 | ✗ | 缺少锚点校验、事务和修改结果映射。 |
| 32 | addAfter(element, anchor) | 无 | ✗ | 缺少锚点校验、事务和修改结果映射。 |
| 33 | checkAdd(element) | 无 | ✗ | 缺少只校验不修改的结构规则接口。 |
| 34 | addRange(first, last) | 无 | ✗ | 缺少同父节点连续区间复制/插入语义。 |
| 35 | addRangeBefore(first, last, anchor) | 无 | ✗ | 缺少区间与锚点校验及原子插入。 |
| 36 | addRangeAfter(first, last, anchor) | 无 | ✗ | 缺少区间与锚点校验及原子插入。 |
| 37 | delete() | 无 | ✗ | 缺少写事务、只读文件约束和失效状态传播。 |
| 38 | checkDelete() | 无 | ✗ | 缺少只校验不修改的删除规则接口。 |
| 39 | deleteChildRange(first, last) | 无 | ✗ | 缺少连续子区间删除与原子性。 |
| 40 | replace(newElement) | Tree replaceSubtree（底层能力） | ✗ | 底层树替换不是 PSI 元素级 replace；缺少节点身份映射、文本提交、事务与事件语义。 |
| 41 | isValid() | isValid | ✗ | 有快照可查性检查，但未覆盖永久失效、删除、重解析、关闭快照及文档提交状态的完整规则。 |
| 42 | isWritable() | 无 | ✗ | 缺少文件/元素只读策略。 |
| 43 | getOwnDeclarations() | 无 | ✗ | 缺少元素自有声明集合入口；不能以 Scope Processor 代替。 |
| 44 | getOwnReferences() | PsiReferenceElement.references()（不等价） | ✗ | 缺少独立 own-reference 集合及外部贡献引用区分。 |
| 45 | getReference() | PsiReferenceElement.references() | ✗ | 仅有列表接口；缺少首个关联引用的明确方法。 |
| 46 | getReferences() | PsiReferenceElement.references() | ✗ | 列表与数组容器不同；还需确认 reference service/contributor 汇总语义。 |
| 47 | getCopyableUserData(key) | 无 | ✗ | 缺少类型安全 Key 与复制时数据传播策略。 |
| 48 | putCopyableUserData(key, value) | 无 | ✗ | 缺少线程安全写入、删除空值和 copy 生命周期语义。 |
| 49 | processDeclarations(processor, state, lastParent, place) | PsiScopeProcessing.process(chain, processor, initialState) | ✗ | 当前缺少 lastParent、place、ResolveState 逐级传递及元素自有声明调用链。 |
| 50 | getContext() | parent（不等价） | ✗ | 缺少可覆盖的 Resolve 上下文关系。 |
| 51 | isPhysical() | 无 | ✗ | 缺少物理文件/合成文件/注入片段来源标记及事件语义。 |
| 52 | getResolveScope() | 无 | ✗ | 缺少元素级 Resolve Scope。 |
| 53 | getUseScope() | 无 | ✗ | 缺少元素级 Use Scope。 |
| 54 | getNode() | LanguageElement / Tree records（不等价） | ✗ | 缺少稳定 PSI 节点视图；禁止泄漏 parser-native AST，但需提供中立 Node facade。 |
| 55 | getOwnDeclarations() default | 无 | ✗ | 缺少默认空不可变集合行为及 OverrideOnly 扩展点替代。 |
| 56 | getOwnReferences() default | 无 | ✗ | 缺少默认空不可变集合行为及 OverrideOnly 扩展点替代。 |
| 57 | getTextRangeInParent() default | 无 | ✗ | 缺少按父相对起点与文本长度生成范围的默认实现。 |
| 58 | isEquivalentTo(another) | isSamePsiElement(other)（内部函数） | ✗ | 当前按 ID/range/snapshot identity 比较；没有可由 PsiManager 统一定义的语言语义等价规则。 |
| 59 | toString() | Kotlin 默认实现 | ✗ | 未定义稳定、非用户展示的诊断格式；也未约束不得触发昂贵文本读取。 |

**计数说明：** 参考 Java 文件中方法入口为 54 个（包含两个默认集合方法和一个默认范围方法；textMatches 两个重载计为两个），另有两个常量。上表把默认方法拆开列出，并将 toString 与等价方法独立审计，故审计行数为 59；行数不是方法总数。

### 本文件完成条件

- [ ] 建立 ZeroStudio 自有 Project/Language/Manager/Scope/Node/UserData/Modification/Navigation 中立契约，不引入 com.intellij.*。
- [ ] 补齐元素树访问、父相对范围、文本访问、兄弟定位、引用查询和 Visitor 子树访问。
- [ ] 补齐 copyable user data、own declarations/references、context、resolve/use scope、physical/original/navigation target。
- [ ] 实现 PSI 修改事务：add/addBefore/addAfter/range operations/delete/deleteChildRange/replace，以及 checkAdd/checkDelete。
- [ ] 定义 UTF-8 byte offset 与语言文本 offset 的双向映射；不能把字节长度直接冒充字符长度。
- [ ] 定义快照关闭、删除、增量重解析、文档提交前后元素永久失效语义。
- [ ] 对所有方法入口和常量建立测试；通过最新 HEAD CI 后才可将此文件标记 ✓ 已完成开发。

## 3.2 PsiElementVisitor.java 逐 API 审计（第二个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiElementVisitor.java`

ZeroStudio 候选：
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElement.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiVisitors.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiTraversal.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElementKinds.kt`

参考接口提供 EMPTY_VISITOR，并定义 10 个可覆写分派入口。Visitor 默认入口会执行取消检查；专用入口默认委托到通用入口或文件入口。当前 ZeroStudio visitor 使用中立类型体系，不引入 IntelliJ 的 ProgressIndicator、OuterLanguageElement 或其具体文件类型。

| # | IntelliJ 参考 API | ZeroStudio 当前对应 | 状态 | 缺口/审计说明 |
|---:|---|---|:---:|---|
| 1 | EMPTY_VISITOR | 无 | ✗ | 缺少可复用空 visitor 常量；需要明确其是否执行取消检查。 |
| 2 | visitBinaryFile(PsiBinaryFile) | 无 | ✗ | 有 PsiBinaryFile 中立类型，但 visitor 没有二进制文件分派入口。 |
| 3 | visitComment(PsiComment) | 无 | ✗ | PsiComment 类型存在候选，但 visitor 没有注释分派入口。 |
| 4 | visitDirectory(PsiDirectory) | 无 | ✗ | 文件系统目录类型与 visitor 分派未接通。 |
| 5 | visitElement(PsiElement) | visitElement(PsiElement) | ✗ | 方法存在，但默认实现为空；参考默认执行取消检查。取消机制需用中立 CancellationToken 定义，不能直接依赖 IntelliJ。 |
| 6 | visitErrorElement(PsiErrorElement) | 无 | ✗ | 缺少错误元素 visitor 分派入口。 |
| 7 | visitFile(PsiFile) | visitFile(PsiFile) | ✓ | 具备文件类型分派；需补充委托关系测试，确认默认回退到 visitElement。 |
| 8 | visitOuterLanguageElement(OuterLanguageElement) | 无 | ✗ | 缺少外层语言片段的中立类型与 visitor 分派。 |
| 9 | visitPlainText(PsiPlainText) | 无 | ✗ | 缺少 plain-text element 类型/分派；PsiPlainTextFile 不能代替普通文本节点。 |
| 10 | visitPlainTextFile(PsiPlainTextFile) | 无 | ✗ | 有 PsiPlainTextFile 类型，但 visitor 没有专用入口及默认委托到 visitFile 的行为。 |
| 11 | visitWhiteSpace(PsiWhiteSpace) | 无 | ✗ | 缺少空白元素类型及 visitor 分派入口。 |

### 当前 visitor 实现的额外差异

- `PsiRecursiveElementVisitor` 使用迭代式遍历避免 JVM 递归栈溢出，这是 ZeroStudio 的实现策略，不等价于参考 visitor 本身提供的 API。
- 当前递归 visitor 对 `PsiFile`、`PsiNamedElement`、`PsiReferenceElement` 做类型分派；对注释、错误节点、空白、纯文本、二进制文件和目录没有专用分派。
- 当前 `visitElement` 默认无操作，缺少取消检查的中立抽象。不能在没有取消契约和测试的情况下标记完成。
- `PsiTraversalOptions` 提供最大元素数和深度限制；这是额外保护机制，不替代参考 visitor 的取消响应行为。
- 参考 visitor 的默认委托链需要逐个测试：binary/plain-text-file → file → element；comment/directory/error/outer-language/plain-text/whitespace → element。
- 不应为了 API 名称相似而把平台专属类型直接引入生产 API；应先确定 ZeroStudio 的中立元素类别，再验证默认分派语义。

### 本文件完成条件

- [ ] 定义并实现中立取消检查契约，确保默认 visitElement 在遍历过程中可响应取消。
- [ ] 增加 EMPTY_VISITOR，明确空 visitor 对取消检查的策略。
- [ ] 补齐 BinaryFile、Comment、Directory、Error、OuterLanguage、PlainText、PlainTextFile、WhiteSpace 的中立 visitor 分派。
- [ ] 验证每个专用入口的默认委托链与参考源码一致。
- [ ] 验证递归 visitor 对新增类别的分派，且不破坏迭代遍历、深度/数量限制和停止语义。
- [ ] 增加逐方法单元测试及取消/边界测试；通过最新 HEAD CI 后才可将此文件标记 ✓ 已完成开发。

**当前状态：✗ 未完成。** 本节为 API 审计，不代表生产实现或测试已经补齐。

## 3.3 PsiFile.java 逐 API 审计（第三个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiFile.java`

ZeroStudio 候选映射：
- `psi/api/PsiElement.kt`：`PsiFile`、`SnapshotPsiFile`
- `psi/api/PsiAdvancedElements.kt`：`PsiBinaryFile`、`PsiPlainTextFile`、`PsiLargeFile`
- `psi/api/PsiFileSystem.kt`：文件系统项、目录及来源文件抽象
- `psi/api/PsiFileViewProvider.kt`：文件视图提供者边界
- `psi/api/PsiDocument.kt`：文档快照与 PSI 同步状态
- `psi/api/PsiFactories.kt`：文件构造与解析入口

| # | IntelliJ 参考 API | ZeroStudio 当前对应 | 状态 | 缺口/审计说明 |
|---:|---|---|:---:|---|
| 1 | EMPTY_ARRAY | 无 | ✗ | 缺少可复用空 PsiFile 数组常量；需确认 Kotlin/JVM 对外互操作形式。 |
| 2 | getVirtualFile() | PsiFileSystemItem 候选 | ✗ | 需核对虚拟文件标识、内存文件 null 语义及文件系统生命周期，路径字符串不能直接视为 VirtualFile 等价物。 |
| 3 | getContainingDirectory() | PsiFileSystemItem / PsiDirectory 候选 | ✗ | 未证明文件 PSI 与目录 PSI 的稳定父子关联及内存文件 null 行为。 |
| 4 | getParent() | PsiElement.parent | ✗ | 根文件快照 facade 的 parent 固定为 null；需要核对文件系统父目录语义与 PSI 树 parent 的区别。 |
| 5 | getModificationStamp() | LanguageFileIdentity / DocumentVersion 候选 | ✗ | 文档版本不必然等于单调修改戳；需明确外部文件变更和内容修改的统一语义。 |
| 6 | getOriginalFile() | 无 | ✗ | 缺少非物理副本到原始文件的关系及副本生命周期契约。 |
| 7 | getFileType() | LanguageDescriptor 候选 | ✗ | 语言描述符不是文件类型；缺少文件类型、二进制类型与扩展名/内容判定契约。 |
| 8 | getPsiRoots() | PsiFileViewProvider 候选 | ✗ | 多语言交错文件的多个 PSI 根未实现；单语言 snapshot 不能证明多根语义。 |
| 9 | getViewProvider() | PsiFileViewProvider 候选 | ✗ | 需验证同一底层文件多语言视图、document、虚拟文件及 PSI 根的一致身份。 |
| 10 | getFileDocument() | PsiDocumentManager / LanguageFile 候选 | ✗ | 当前接口返回/管理快照，但未提供等价的同步文档获取、无文档异常和二进制文件行为。 |
| 11 | getNode() | LanguageStructureSnapshot 候选 | ✗ | snapshot 不是 FileASTNode；缺少文件根节点 facade、节点类型及 AST 生命周期边界。 |
| 12 | subtreeChanged() | PsiTreeChangePublisher 候选 | ✗ | 事件发布不等价框架回调；缺少文件级缓存失效顺序和基类调用约束。 |
| 13 | clearCaches() | 无 | ✗ | 缺少文件级缓存清理入口及内容完全重载时的调用保证。 |
| 14 | getFileElementType() | LanguageElementTypeId / registry 候选 | ✗ | 中立 element kind 不等价 IFileElementType；缺少可空文件根类型与惰性节点类型读取契约。 |

### 文件级语义边界

- `PsiFile` 同时是 PSI 树根与文件系统项；ZeroStudio 当前 `PsiFile` 主要表达带版本的语言结构快照，不能据此推定文件系统能力已经实现。
- IntelliJ `getParent()` 在文件接口中收窄为 `PsiDirectory`；普通 PSI 树的 parent 与文件系统目录 parent 必须区分。
- `getPsiRoots()` / `getViewProvider()` 支持一个物理文件承载多个交错语言视图。ZeroStudio 当前一个 `LanguageStructureSnapshot` 对应一个根，不能标记多语言根能力完成。
- `getFileDocument()` 的默认实现会在没有 document 时抛出 `UnsupportedOperationException`；文件快照与文档版本同步状态必须作为独立契约审计。
- `subtreeChanged()` 与 `clearCaches()` 是框架生命周期回调，不应简单映射为普通事件发布。必须定义触发时机、缓存可见性和并发行为。
- `getFileElementType()` 允许返回 null，且可通过高效节点避免实例化完整节点；当前 element kind 注册表不能自动满足该语义。

### 本文件完成条件

- [ ] 明确区分 PSI 树根、文件系统项、目录父级和内存文件。
- [ ] 建立文件类型、修改戳、原始副本及虚拟文件身份的中立契约。
- [ ] 实现多语言文件视图提供者及多个 PSI 根，或明确将其列为有意不兼容并保持 ✗。
- [ ] 定义 document 获取与未关联文档/二进制文件的失败语义。
- [ ] 定义文件根节点 facade、文件元素类型和缓存生命周期回调。
- [ ] 为每个实现项补充测试，覆盖多语言、内存文件、文件复制、外部重载、文档未同步及缓存清理。
- [ ] 只有 API、行为、边界均逐项一致且最新 HEAD CI 通过后，才可将本文件标记 ✓ 已完成开发。

**当前状态：✗ 未完成。** 本节只完成参考 API 审计，不代表生产实现或测试已补齐。

## 4. 当前 ZeroStudio 生产源码清单（候选，不代表逐项等价）

| # | ZeroStudio 生产源码相对路径 |
|---:|---|
| 1 | `src/main/kotlin/zerostudio/idea/editor/analysis/symbol/DocumentSymbolResolverImpl.kt` |
| 2 | `src/main/kotlin/zerostudio/idea/editor/language/api/LanguagePlatformApi.kt` |
| 3 | `src/main/kotlin/zerostudio/idea/editor/language/core/IncrementalStructurePrimitives.kt` |
| 4 | `src/main/kotlin/zerostudio/idea/editor/language/core/IndexedLanguageStructureSnapshot.kt` |
| 5 | `src/main/kotlin/zerostudio/idea/editor/language/core/api/PlatformCoreContracts.kt` |
| 6 | `src/main/kotlin/zerostudio/idea/editor/language/core/impl/DefaultPlatformProviderRegistry.kt` |
| 7 | `src/main/kotlin/zerostudio/idea/editor/language/impl/LanguageFrontendRegistry.kt` |
| 8 | `src/main/kotlin/zerostudio/idea/editor/language/lexing/IncrementalLexing.kt` |
| 9 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiAdvancedElements.kt` |
| 10 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiCache.kt` |
| 11 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiCompatibilityAdapters.kt` |
| 12 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiDocument.kt` |
| 13 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiElement.kt` |
| 14 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiElementKinds.kt` |
| 15 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiFactories.kt` |
| 16 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiFileSystem.kt` |
| 17 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiFileViewProvider.kt` |
| 18 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiLanguageInjection.kt` |
| 19 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiLanguageSubstitution.kt` |
| 20 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiManager.kt` |
| 21 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiPackagesAndSearch.kt` |
| 22 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiQualifiedReferenceAdapter.kt` |
| 23 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiReference.kt` |
| 24 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiReferenceProviders.kt` |
| 25 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiReferenceRanges.kt` |
| 26 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiReferenceRegistry.kt` |
| 27 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiResolution.kt` |
| 28 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiScopeProcessing.kt` |
| 29 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiSmartPointers.kt` |
| 30 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiTraversal.kt` |
| 31 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiTreeEvents.kt` |
| 32 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiTreeUtil.kt` |
| 33 | `src/main/kotlin/zerostudio/idea/editor/language/psi/api/PsiVisitors.kt` |
| 34 | `src/main/kotlin/zerostudio/idea/editor/language/structure/ProgramStructure.kt` |
| 35 | `src/main/kotlin/zerostudio/idea/editor/language/structure/ProgramStructureResolver.kt` |
| 36 | `src/main/kotlin/zerostudio/idea/editor/language/tree/IndexedSyntaxTree.kt` |
| 37 | `src/main/kotlin/zerostudio/idea/editor/language/tree/LanguageElementTypes.kt` |
| 38 | `src/main/kotlin/zerostudio/idea/editor/language/tree/LanguageFrontendTreeSnapshot.kt` |
| 39 | `src/main/kotlin/zerostudio/idea/editor/language/tree/LazySyntaxSubtree.kt` |
| 40 | `src/main/kotlin/zerostudio/idea/editor/language/tree/LexicalTreeIntegration.kt` |
| 41 | `src/main/kotlin/zerostudio/idea/editor/language/tree/ParserErrorRecovery.kt` |
| 42 | `src/main/kotlin/zerostudio/idea/editor/language/tree/StructureDeltaReparsePlanner.kt` |

## 5. 已知 Tree 实现与缺口

当前 Tree 已存在 ElementType Registry、File/Composite/Leaf 类型、Error 类型标记与校验、不可变 IndexedSyntaxTree、SyntaxTreeBuilder、Frontend Snapshot 分页接线、Lexer Leaf 转换、TokenSet 查询、Lazy Subtree、StructureDelta 重解析区域规划、Panic-mode recovery 策略、祖先范围扩展、内容 Hash 工具及节点 ID 复用逻辑。

以上只能证明 Tree 域存在源码实现，不能证明参考 `tree/` 下 18 个文件已逐项等价。尤其 Parser Recovery 尚未接入真实语言 Parser；内容 Hash 尚未自动从真实文档快照生成；多语言/注入语言节点边界、完整 Reparse 类型语义和真实语言集成测试仍未完成。Tree 域本轮全部按 `PARTIAL` 计。

## 6. 255 项审计执行规则

后续每个文件必须建立以下证据链，完成后才能将状态从 PARTIAL/CONTRACT_ONLY 改为 COMPLETE：

1. 解析参考源码的所有 public/protected 类型、构造器、方法、属性、常量、泛型约束和可见性。
2. 在 ZeroStudio 中指定唯一对应文件/类型/方法；若需拆分到多个文件，逐一记录映射，不得仅映射到模块名。
3. 对比参数/返回类型、默认值、异常、空值、顺序、可变性、线程安全、取消、生命周期和版本语义。
4. 对 IntelliJ 专属 API 制定中立替代契约，说明有意不兼容项；不能静默删除能力后标为完成。
5. 为每个行为补充单元测试/集成测试，测试通过后记录 CI run 与 commit SHA。
6. 任一公开方法、行为或边界缺失，整项仍为 PARTIAL；不允许以“主要功能已实现”升级为 COMPLETE。

## 7. 当前总体结论

- 参考文件总数：255（Java/Kotlin 源码 252，非代码文件 3）。
- 当前 ZeroStudio Kotlin 生产源码文件：42（其中 language 目录下 41 个，另有 analysis/symbol 1 个）。
- COMPLETE：0（尚未进行完 255 项方法级等价证明）。
- PARTIAL：Tree、根 PSI、Search、Scope、Reference、Injection、Template、Util 等已有候选源码的能力域。
- NOT_STARTED：Stub、CodeStyle、Filters、Meta、Targets 等独立能力域。
- EXCLUDED_PENDING_REVIEW：JSP 专用接口；需要正式决策后才可从核心范围剔除。
- 因此：**当前 PSI 平替开发整体仍未完成；所有非 COMPLETE 项均按未完成计。**

## 8. 交接快照

```yaml
project_progress:
  repository: "msmt2018/ZeroStudio"
  branch: "feature/psi-like-language-platform-core"
  reference_root: "editor-core/editor-language/reference/core-api/src/com/intellij/psi/"
  reference_files_total: 255
  reference_code_files: 252
  reference_non_code_files: 3
  production_kotlin_files: 42
  strict_completion_rule: "参考源码的 API/行为/边界与 ZeroStudio 不一致即未完成"
  complete_count: 0
  pending_domains:
    - "Root PSI API parity"
    - "Tree per-file parity and real frontend integration"
    - "Stub Core"
    - "Search Core"
    - "Scope Runtime"
    - "Reference Runtime"
    - "Injection Runtime"
    - "CodeStyle"
    - "Filters"
    - "Meta"
    - "Targets"
    - "Template Languages"
    - "Utility Runtime"
  next_action_trigger: "按参考文件顺序逐个提取完整 API 契约、映射实现、补齐源码与测试；未通过逐项一致性审计不得标记完成"
```

## 3.4 PsiFileFactory.java 逐 API 审计（第四个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiFileFactory.java`

ZeroStudio 候选映射：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiFactories.kt`：`PsiFileFactory`、`PsiCreateFileRequest`、`DefaultPsiFileFactory`、`PsiElementFactory`、`PsiParserFacade`。
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiFileSystem.kt`：`PsiSourceFile` 与文件系统身份。
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiFileViewProvider.kt`：多语言 PSI 视图候选。

参考类是项目级抽象服务。它既支持按 FileType 创建，也支持按 Language 创建；创建参数覆盖修改戳、PSI 事件支持、copy 标记、大小限制、原始 VirtualFile、字符范围，以及从已有 PsiFile 继承上下文的创建方式。旧的 name/text 重载通过文件名扩展名推断类型，并明确标记为 deprecated。

| # | IntelliJ 参考 API | ZeroStudio 当前对应 | 状态 | 缺口/审计说明 |
|---:|---|---|:---:|---|
| 1 | `ORIGINAL_FILE` | 无 | ✗ | 缺少带类型的文件元数据 Key，以及创建副本时关联原始 PSI 文件的传播/读取语义。 |
| 2 | `getInstance(Project)` | `PsiFileFactory` 注入接口 | ✗ | 当前通过构造器注入，没有 Project/Workspace 服务定位契约、作用域与单例生命周期语义。 |
| 3 | `createFileFromText(name, text)`（deprecated） | 无 | ✗ | 缺少扩展名解析到 FileType 的注册/冲突规则、二进制类型拒绝及弃用兼容入口。 |
| 4 | `createFileFromText(fileName, fileType, text)` | `createFile(PsiCreateFileRequest)` | ✗ | 当前请求只携带 LanguageFile；没有显式 FileType 与文件名组合，也未证明二进制 FileType 的拒绝语义。 |
| 5 | `createFileFromText(name, fileType, text, modificationStamp, supportsSendingPsiEvents)` | 无 | ✗ | 缺少显式修改戳和事件支持参数；DocumentVersion 校验不能直接替代修改戳。 |
| 6 | 上述 FileType 重载 + `markAsCopy` | 无 | ✗ | 缺少副本标记及 formatter/插入到其他文件时的复制语义。 |
| 7 | `createFileFromText(name, language, text)` | `createFile(PsiCreateFileRequest)` | ✗ | 现有入口要求预先构造 LanguageFile 与 snapshot；没有按语言和原始文本创建的完整工厂入口。 |
| 8 | `createFileFromText(language, text)` | 无 | ✗ | 缺少默认文件名 `foo.bar` 的参考委托行为；不能仅以自定义命名策略替代。 |
| 9 | `createFileFromText(name, language, text, supportsSendingPsiEvents, markAsCopy)` | 无 | ✗ | 缺少事件支持与 copy 标记参数及其生命周期语义。 |
| 10 | 上述 Language 重载 + `noSizeLimit` | 无 | ✗ | 缺少大小限制策略；当前 parse 入口没有可审计的默认大小限制/绕过行为。 |
| 11 | 上述 Language 重载 + `noSizeLimit` + nullable `original` | 无 | ✗ | 缺少原始 VirtualFile 来源绑定；现有 PsiSourceFile 不能证明与外部原始文件身份等价。 |
| 12 | `createFileFromText(fileType, fileName, chars, startOffset, endOffset)` | `PsiParserFacade.parseFragment(file, requestedRange)` | ✗ | 当前使用 TextRange 的 byteOffset，并要求预先存在 LanguageFile；参考 API 的 int 字符偏移、FileType 解析及范围校验/截取语义均未实现。 |
| 13 | `createFileFromText(chars, original)` | 无 | ✗ | 缺少从原始 PsiFile 的语言、文件类型、上下文、事件配置和原始文件关系创建新文件的入口；参考返回值允许 null。 |

### 现有实现边界

- `PsiFactories.kt` 的 `PsiFileFactory` 目前只有一个 suspend 方法：`createFile(PsiCreateFileRequest)`。它接收已构造的 `LanguageFile`，调用 `PsiStructureFactory.parse`，并校验 documentId、documentVersion 与 languageId。
- `DefaultPsiFileFactory` 在校验失败时关闭新 snapshot，并将关闭异常作为 suppressed exception；这是当前已有的资源所有权保护，但不等价参考工厂的各类创建重载。
- `PsiParserFacade.parseFragment` 接收可选 `TextRange`，当前边界校验使用 byteOffset 和文件 byteLength。参考范围重载使用 Java `int` 字符偏移，二者不能直接视为等价。
- `PsiFileViewProvider.kt` 已有单语言/多语言 provider 候选，但 PsiFileFactory 没有创建并配置这些 provider 的公开入口，也没有证明其 original-file、事件开关和 copy 标记行为。
- 参考源码中的 `FileType`、`Language`、`Project`、`VirtualFile`、`Key` 与异常类型均为 IntelliJ 平台类型。ZeroStudio 应建立中立契约，不应把 `com.intellij.*` 类型带入生产 API；但替代契约仍须覆盖对应行为与失败边界。

### 本文件完成条件

- [ ] 定义中立的 Project/Workspace 服务作用域与 PsiFileFactory 获取方式。
- [ ] 定义 FileType、Language、文件名推断、二进制拒绝及错误类型。
- [ ] 补齐 FileType 和 Language 的文本创建入口及全部参数组合。
- [ ] 定义字符偏移到内部 byteOffset 的严格转换，覆盖 UTF-8 多字节字符、非法范围和边界值。
- [ ] 定义修改戳、PSI 事件开关、copy 标记、noSizeLimit 和 original-file 的传播语义。
- [ ] 定义从原始 PsiFile 创建副本时的语言/文件类型/上下文继承及 nullable 结果语义。
- [ ] 定义 `ORIGINAL_FILE` 对应的类型安全元数据机制及生命周期。
- [ ] 为每个重载和失败路径建立测试；验证资源关闭、超大文件、二进制类型、范围边界和多语言视图。
- [ ] 通过最新 HEAD CI 后才可将本文件标记 ✓ 已完成开发。

**当前状态：✗ 未完成。** 本节为参考 API 与现有候选实现的逐项差异审计；没有新增生产实现或测试，不代表该文件已达到 API parity。

## 3.5 PsiFileSystemItem.java 逐 API 审计（第五个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiFileSystemItem.java`

参考接口继承 `PsiCheckedRenameElement` 与 `NavigatablePsiElement`，自身声明目录判断、父项、VirtualFile、名称和可中止的子项处理。因此审计范围不能只看文件系统元数据接口，还必须把继承来的命名检查、导航能力纳入契约。

ZeroStudio 候选映射：

- `psi/api/PsiFileSystem.kt`：`PsiFileSystemItem`、`PsiSourceFile`、`PsiDirectory`、`PsiFileMetadata`。
- `psi/api/PsiAdvancedElements.kt`：`PsiTarget`、`PsiNavigatable`、`PsiBinaryFile`。
- `psi/api/PsiManager.kt`：Workspace 级文件系统与 PSI 服务入口。
- `psi/api/PsiElement.kt`：`PsiNamedElement` 候选（继承契约需核对）。

| # | IntelliJ 参考 API | ZeroStudio 当前对应 | 状态 | 缺口/审计说明 |
|---:|---|---|:---:|---|
| 1 | 继承 `PsiCheckedRenameElement` | `PsiFileSystemItem` 无重命名接口 | ✗ | 缺少 `checkSetName(name)` 的无副作用预检，以及不支持/非法名称时的明确失败契约。 |
| 2 | 继承 `NavigatablePsiElement` | `PsiNavigatable` / `PsiTarget` | ✗ | 当前导航只暴露目标元素、目标范围和可导航标志；缺少参考 NavigationItem 的完整导航入口、默认行为及空数组常量。 |
| 3 | `isDirectory()` | `isDirectory` 默认读取 metadata | ✗ | 属性映射存在，但未证明文件系统对象类型、metadata 一致性及目录/文件互斥边界与方法契约一致。 |
| 4 | `getParent()` | `parent: PsiDirectory?` | ✗ | 类型形态接近；仍需验证根目录 null、父对象身份稳定性、跨 Workspace 拒绝和失效生命周期。 |
| 5 | `getVirtualFile()` | `metadata.id/path` | ✗ | 路径和自有 ID 不是 VirtualFile 等价物；缺少可空虚拟文件绑定、物理/内存文件区分和文件系统对象失效语义。 |
| 6 | `getName()` | `name` 默认读取 metadata.name | ✗ | 需要验证名称安全文本、重命名后实时值、非法/空名称约束与引用更新语义。 |
| 7 | `processChildren(processor)` | `PsiDirectory.listChildren()` 分页 | ✗ | 当前返回分页列表，不是逐项 processor 回调；缺少 processor 返回 false 时立即停止、异常传播、遍历顺序及并发目录变更语义。 |
| 8 | `EMPTY_NAVIGATABLE_ELEMENT_ARRAY`（继承接口常量） | 无 | ✗ | 缺少 JVM 互操作稳定空数组常量；Kotlin emptyList 不能替代数组 ABI。 |

### 现有实现边界

- `PsiFileSystemItem` 当前由 metadata、parent 和派生属性组成，尚无 rename/checkRename 或完整导航操作。
- `PsiDirectory.listChildren` 采用 continuation 分页；扩展函数 `listFiles` 逐页聚合并设置 maxFiles 上限。这种有界分页策略是 ZeroStudio 的额外能力，但不等价于参考的 processor 驱动短路遍历。
- `PsiNavigatable` 只提供 `canNavigate` 与 `navigationLocation()`，没有完整的 `navigate(requestFocus)` / `canNavigateToSource()` 一类导航项契约。不能把目标范围映射直接判定为导航等价。
- 参考的 `getVirtualFile()` 允许 nullable 返回；ZeroStudio metadata 当前要求稳定 ID、name 和 path，未表达没有底层虚拟文件的目录/内存文件情况。
- `PsiCheckedRenameElement.checkSetName` 是纯检查操作，不得提前修改文件名、路径、索引或事件状态。实际 rename 与检查必须分离。

### 本文件完成条件

- [ ] 定义文件系统项的重命名检查和实际重命名事务，检查阶段不得产生副作用。
- [ ] 补齐导航目标、导航执行、是否可导航到源及稳定空数组 ABI。
- [ ] 明确虚拟文件 nullable 绑定、物理/内存文件和 Workspace 生命周期。
- [ ] 验证目录判断、parent/name 与底层 metadata 在重命名、移动、删除和刷新后的同步。
- [ ] 增加 processor 形式的子项遍历，定义 false 短路、顺序、异常和并发修改语义；分页 API 可作为额外接口保留。
- [ ] 补齐跨 Workspace、根目录、已删除项和失效项测试。
- [ ] 只有继承接口与本接口的所有方法/常量均完成语义测试，且最新 HEAD CI 通过后，才可标记 ✓ 已完成开发。

**当前状态：✗ 未完成。** 本节只完成参考契约与现有候选实现差异审计。

## 3.6 PsiFileWithOneLanguage.java 逐 API 审计（第六个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiFileWithOneLanguage.java`

该参考类型是一个无新增方法的标记接口，继承 `PsiFile`。其语义不是“文件当前只有一个解析器”，而是文件 PSI 树中元素属于单一主语言，编辑器根据光标位置进行语言识别时不必为惰性元素重新解析。参考注释明确区分 HTML 这类同一 PSI 树混合多语言节点的文件，与 C/C++ 这类主 PSI 树为单语言的文件；注入语言不必然破坏该标记语义。

ZeroStudio 候选映射：

- `psi/api/PsiElement.kt`：`PsiFile`。
- `psi/api/PsiFileViewProvider.kt`：`SingleLanguagePsiFileViewProvider`、`MultiLanguagePsiFileViewProvider`。
- `psi/api/PsiLanguageInjection.kt`：注入语言边界（需核对实际类型与行为）。

| # | IntelliJ 参考 API / 契约 | ZeroStudio 当前对应 | 状态 | 缺口/审计说明 |
|---:|---|---|:---:|---|
| 1 | `PsiFileWithOneLanguage extends PsiFile` | `PsiFile` + `SingleLanguagePsiFileViewProvider` | ✗ | 当前没有对应的文件标记接口；单语言 ViewProvider 是 provider 层描述，不能替代文件对象可查询的类型契约。 |
| 2 | 主 PSI 树单一语言语义 | `baseLanguageId` / `languages` | ✗ | Provider 的 languages 集合描述已注册视图数量，不足以证明单棵 PSI 树内所有节点语言归属；多视图与单树混合语言必须区分。 |
| 3 | 光标语言识别不需因惰性节点重新解析 | 无 | ✗ | 缺少可由编辑器消费的稳定单语言保证及惰性节点语言判定契约。 |
| 4 | 注入语言不必然使主 PSI 树成为多语言树 | `PsiLanguageInjection` 候选 | ✗ | 尚无测试证明注入片段与宿主主 PSI 树语言标记的关系；不能简单以存在 injection 就否定或确认该标记。 |

### 文件级语义边界

- 这是标记接口，没有独立方法、字段或常量；API parity 的关键在继承关系和标记可见性，而不是增加无意义方法。
- `SingleLanguagePsiFileViewProvider` 只证明 provider 以一个语言视图初始化，不证明 PSI 树节点不会嵌入其他语言节点。
- `MultiLanguagePsiFileViewProvider` 的多语言视图可能对应同一物理文件的不同 PSI 根；参考注释讨论的是单棵 PSI 树内元素的语言属性，两种情况不能混为一谈。
- 单语言标记必须在文件创建、增量重解析、惰性节点展开、语言注入和 ViewProvider 更新后保持正确；错误标记会导致编辑器跳过必要语言解析。

### 本文件完成条件

- [ ] 增加继承 `PsiFile` 的中立单语言文件标记接口。
- [ ] 定义主 PSI 树单语言与同一文件多 PSI roots 的区别。
- [ ] 定义注入语言是否影响宿主单语言标记的规则。
- [ ] 定义惰性节点展开和增量重解析后的标记稳定性。
- [ ] 增加混合语言 HTML、单语言源文件、多 PSI roots、注入语言和惰性节点测试。
- [ ] 通过最新 HEAD CI 后才可将本文件标记 ✓ 已完成开发。

**当前状态：✗ 未完成。** 当前没有 ZeroStudio 对应标记接口，且没有足够测试证明其语义。

## 3.7 PsiInvalidElementAccessException.java 逐 API 审计（第七个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiInvalidElementAccessException.java`

该类不是普通的 IllegalStateException 包装。它同时承担失效 PSI 访问异常、元素弱引用、失效/创建追踪、递归诊断保护、AST/PSI 双路径诊断和可附加诊断文件输出。完整 parity 必须覆盖公开构造器与静态 API、消息和 cause、附件内容、追踪元数据的存取、诊断递归安全以及元素生命周期。

ZeroStudio 当前候选：

- `psi/api/PsiElement.kt`：`PsiElement.isValid` 只提供当前快照元素可查性。
- `psi/api/PsiCache.kt`：`PsiCacheInvalidatedException` 表达缓存计算跨失效代际。
- `psi/api/PsiManager.kt`：Workspace manager 的 disposed 状态。
- `psi/api/PsiCompatibilityAdapters.kt`：适配器注册与关闭生命周期。
- 尚未发现与该参考异常对应的专用 PSI invalid-access exception、诊断附件模型或 creation/invalidation trace holder。

### 公开 API 与行为逐项对照

| # | IntelliJ 参考 API / 行为 | ZeroStudio 当前对应 | 状态 | 缺口/审计说明 |
|---:|---|---|:---:|---|
| 1 | `PsiInvalidElementAccessException(PsiElement?)` | 无 | ✗ | 缺少以失效元素为上下文的专用异常构造器。 |
| 2 | `PsiInvalidElementAccessException(PsiElement?, String?)` | 无 | ✗ | 缺少可选用户消息的构造器及与诊断原因拼接的稳定格式。 |
| 3 | `PsiInvalidElementAccessException(PsiElement?, Throwable?)` | 无 | ✗ | `PsiCacheInvalidatedException` 不接受 cause，也不表达 PSI 元素诊断。 |
| 4 | `PsiInvalidElementAccessException(PsiElement?, String?, Throwable?)` | 无 | ✗ | 缺少 message/cause 同时存在的构造路径；cause 必须保留在异常链。 |
| 5 | `createByNode(ASTNode, String?)` | 无 | ✗ | ZeroStudio 没有 IntelliJ ASTNode；需要中立树节点诊断入口，且不能为生成诊断而强制展开惰性根节点。 |
| 6 | `getMessage()` | 通用异常 message | ✗ | 缺少确定性失效原因文本、语言标识、追踪状态和递归保护下的消息降级格式。 |
| 7 | `getCause()` | 通用 Throwable cause | ✗ | 没有该异常类；需要验证 cause 保留与异常构造过程不覆盖原始原因。 |
| 8 | `getAttachments()` | 无 | ✗ | 缺少不可变诊断附件数组/列表、附件命名、Throwable 与字符串内容的区分及空附件语义。 |
| 9 | `getPsiElement()` | 无 | ✗ | 缺少元素弱引用读取；必须避免日志系统长期保存异常时强引用 PSI 快照/树资源。 |
| 10 | `findInvalidationTrace(ASTNode?)` | 无 | ✗ | 缺少沿树父级向上查找失效追踪、文件根节点 PSI fallback 的能力。 |
| 11 | `findOutInvalidationReason(PsiElement)` | 无 | ✗ | 缺少从元素 parent/context/file/provider/original/manager 状态诊断失效原因的中立机制。 |
| 12 | `setInvalidationTrace(UserDataHolder, Object)` | 无 | ✗ | 缺少类型安全的元素/节点追踪元数据写入能力及 null 清除语义。 |
| 13 | `getInvalidationTrace(UserDataHolder)` | 无 | ✗ | 缺少对应读取 API；必须定义 trace 的线程安全、快照隔离和持有生命周期。 |
| 14 | `getCreationTrace(UserDataHolder)` | 无 | ✗ | 缺少创建追踪读取及向父节点/文件来源回溯规则。 |
| 15 | `setCreationTrace(UserDataHolderBase, Object)` | 无 | ✗ | 缺少创建追踪写入能力；应限制在可写的诊断 holder，而非任意元素强制写入。 |
| 16 | `isTrackingInvalidation()` | 无 | ✗ | 缺少可配置的追踪开关；需要定义默认值、运行时变更与关闭时是否仍保留已有 trace。 |
| 17 | `INVALIDATION_TRACE` / `CREATION_TRACE` / `REPORTING_EXCEPTION` 私有 Key | 无 | ✗ | 缺少私有元数据 key 隔离和递归报告保护；不能把内部诊断 key 暴露为普通业务属性。 |
| 18 | 递归异常构造保护 | 无 | ✗ | 参考实现避免构造异常时再次调用失效元素方法导致递归；ZeroStudio 需要诊断深度/递归保护与安全降级。 |
| 19 | AST 与 PSI 双路径 creation trace 搜索 | 无 | ✗ | 需要沿元素/结构节点祖先链搜索，并在文件根处查询文件来源；不得触发 lazy parse 或 stub materialization。 |
| 20 | 弱引用元素防止 logger 保留对象 | 无 | ✗ | 必须通过 WeakReference 或等价机制避免异常对象长期持有元素；还需测试元素回收后 getter 返回 null。 |

### 参考实现的诊断流程与关键边界

1. **构造器路径**：元素为 null 时保留用户消息并返回空附件；特殊 NULL_PSI_ELEMENT 使用专门消息；普通元素先设置 REPORTING_EXCEPTION 防递归标记，再收集失效追踪、创建追踪和失效原因，最后在 finally 中清除递归标记。
2. **节点构造路径**：`createByNode` 不持有 PSI 元素，消息包含节点实现类型和 element type；附件分别收集节点祖先上的 invalidation/creation trace。
3. **附件转换**：Throwable trace 转为 Throwable 附件；其他对象通过 `toString()` 生成文本附件；无 trace 不生成附件。失效和创建附件使用不同名称。
4. **创建追踪**：普通元素先尝试读取自身节点；递归保护避免 stub 元素的 getNode 导致 StackOverflowError；文件元素避免调用 getNode 触发惰性文件树构建；节点链逐层检查 AST 与 PSI user data，并在 FileASTNode 处检查文件及 VirtualFile。
5. **失效追踪**：先查元素本身；文件元素继续检查 original file；普通元素沿 AST parent 向上查找，文件根节点 parent 为空时再检查文件 PSI。
6. **失效原因**：检查 NULL_PSI_ELEMENT、parent 缺失、stub 祖先链、containing file/context、VirtualFile 有效性、original file、Project disposed、file/provider language 一致性、缓存 ViewProvider 身份以及 non-physical provider；最终才回退为 PSI outdated。
7. **追踪开关**：`psi.track.invalidation` 默认 true。关闭追踪时消息显示 disabled，但不能将其误解为自动清理已有诊断元数据。
8. **对象保留**：异常只弱引用 PsiElement；附件和消息不得意外闭包捕获整个 PSI 树、文档或 Workspace。

### ZeroStudio 现有近似项不能替代的原因

- `PsiElement.isValid` 只是对当前 snapshot.find(id) 的可查性判断；它不记录何时、由谁、因何失效，也没有原始文件、provider、context 或 workspace 失效链。
- `PsiCacheInvalidatedException` 只说明缓存计算期间 document generation 发生变化；它不带 PSI 元素、不生成诊断附件，也没有创建追踪和失效原因解析。
- `PsiManager.isDisposed()` 只能提供 Workspace 生命周期中的一个状态；不能单独解释文件、provider、原始文件、元素父链或结构快照为什么失效。
- 当前 PSI facade 不暴露通用 UserDataHolder；不能在不定义所有权和并发规则的情况下向元素对象任意附加 Throwable/trace。
- 当前结构快照使用版本化不可变记录。应优先基于稳定 ElementId、LanguageFileIdentity 和 revision 构造诊断上下文，避免为诊断而持有 parser-native node 或强制展开 lazy subtree。

### 本文件完成条件

- [ ] 新增中立 `PsiInvalidElementAccessException`，覆盖四种元素构造器形态、message/cause 和元素弱引用。
- [ ] 定义中立诊断附件模型，覆盖 Throwable 附件、文本附件、命名和空附件。
- [ ] 定义受控 UserData/diagnostic trace holder，覆盖 invalidation 与 creation trace 的 set/get/null 清除。
- [ ] 实现元素/结构节点祖先链追踪查找及文件根回退，不触发不必要的 lazy parse。
- [ ] 实现失效原因解析：元素 parent、containing file、context、original file、workspace disposed、provider/file revision 一致性等。
- [ ] 实现可配置追踪开关，默认行为与参考配置一致，并定义并发读取/写入语义。
- [ ] 实现递归诊断保护，确保构造异常不会因读取失效元素属性而无限递归或 StackOverflowError。
- [ ] 验证异常不强引用 PSI 元素；验证弱引用回收、cause、附件、递归和节点根边界。
- [ ] 为 null 元素、特殊空元素、失效快照、缺失 parent、过期 revision、原始文件失效、Workspace disposed、trace disabled、trace Throwable/String、lazy root 等场景补齐测试。
- [ ] 只有所有公开 API 和关键诊断行为均通过逐项测试，且最新 HEAD CI 通过后，才可将本文件标记 ✓ 已完成开发。

**当前状态：✗ 未完成。** 当前只有通用元素有效性、缓存失效异常和 Workspace disposed 状态等局部基础设施，没有该参考类的专用实现、附件模型、追踪 API 或测试。

## 3.8 PsiManager.java 逐 API 审计（第八个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiManager.java`

该类是 Project 级 PSI 服务入口，继承 `UserDataHolderBase`。除文件/目录查找外，还统一负责 ViewProvider 查找、PSI 等价判断、磁盘重载、树变更监听、修改计数器、批处理缓存策略、生命周期、缓存清理和项目源码归属判断。

ZeroStudio 当前候选：

- `psi/api/PsiManager.kt`：Workspace-scoped manager、服务集合、路径/DocumentId 查找、树变更订阅、close/disposed。
- `psi/api/PsiFileViewProvider.kt`：单语言/多语言 provider。
- `psi/api/PsiFileSystem.kt`：Workspace 文件系统和目录。
- `psi/api/PsiElement.kt`：版本化 PSI facade、identity。
- `psi/api/PsiDocument.kt`：文档与 PSI 同步管理（需核对修改计数与 reload 能力）。
- `psi/api/PsiTreeChange*.kt`：树变更事件/订阅候选（需要逐项核对参考 listener 的 before/after 事件面）。

### 公开 API 逐项对照

| # | IntelliJ 参考 API / 行为 | ZeroStudio 当前对应 | 状态 | 缺口/审计说明 |
|---:|---|---|:---:|---|
| 1 | 继承 `UserDataHolderBase` | 无通用 manager user-data | ✗ | 缺少 manager 作用域的类型安全 UserData 存取、并发可见性和 close 后访问策略。 |
| 2 | `getInstance(Project)` | Workspace 注入 `PsiManager` | ✗ | 没有 Project 服务定位入口；Workspace 构造器注入是合理边界，但需定义唯一实例、服务注册和获取契约。 |
| 3 | `getProject()` | `workspaceId` | ✗ | workspaceId 不是 Project/Workspace 对象；缺少可访问的 Workspace owner 与 disposed 生命周期绑定。 |
| 4 | `findFile(VirtualFile)` | `findPsiFile(path)` | ✗ | 当前按路径查找并打开 LanguageFile；没有虚拟文件对象身份、无效文件诊断、目录/默认 Workspace/null 结果规则。 |
| 5 | `findFile(VirtualFile, CodeInsightContext)` | 无 | ✗ | 缺少 context 隔离；同一文件在不同 insight context 下可能需要不同 PSI/provider/cache。 |
| 6 | `findViewProvider(VirtualFile)` | 无 | ✗ | provider 目前由调用方创建/持有，Manager 没有按物理文件查找与缓存 provider 的统一入口。 |
| 7 | `findViewProvider(VirtualFile, CodeInsightContext)` | 无 | ✗ | 缺少按 context 查找 provider 和 context-aware cache key。 |
| 8 | `findDirectory(VirtualFile)` | `fileSystem.findByPath` / `findFile(path)` | ✗ | 现有 API 没有专用目录查找入口，且缺少 VirtualFile 归属校验和 nullable 规则。 |
| 9 | `areElementsEquivalent(element1, element2)` | `PsiElement.isValid` / identity | ✗ | 缺少跨 reparse、source/compiled、库源码/二进制等 resolve 等价判断；对象相同或 ElementId 相同不能覆盖语义等价。 |
| 10 | `reloadFromDisk(PsiFile)` | 无 | ✗ | 缺少从物理源重载内容并协调 Document、LanguageFile、snapshot、provider 和 PSI change event 的事务。 |
| 11 | `addPsiTreeChangeListener(listener)`（deprecated） | `subscribeTreeChanges` | ✗ | 当前返回 subscription，但未证明完整 before/after 事件集、默认 EDT 调度和无 owner 自动清理语义。 |
| 12 | `addPsiTreeChangeListener(listener, parentDisposable)` | `subscribeTreeChanges` | ✗ | 缺少 parent lifecycle/disposable 绑定及 owner dispose 后可靠移除监听器。 |
| 13 | `addPsiTreeChangeListenerBackgroundable(listener, parentDisposable)` | `subscribeTreeChanges` | ✗ | 未表达可任意线程回调的独立契约、线程安全事件快照和 listener 并发取消语义。 |
| 14 | `removePsiTreeChangeListener(listener)`（deprecated） | `PsiTreeChangeSubscription.close` 候选 | ✗ | subscription close 不等价按 listener 实例移除；需定义重复注册、同 listener 多订阅和移除全部/单个的规则。 |
| 15 | `getModificationTracker()` | 无 | ✗ | 缺少项目级修改计数器、语言级 tracker、谓词语言 tracker 和 listener 通知。 |
| 16 | `startBatchFilesProcessingMode()` / `finishBatchFilesProcessingMode()`（deprecated） | 无 | ✗ | 缺少兼容的嵌套/配对语义；参考 API 已弃用，优先实现 runInBatchFilesMode 并明确不提供旧入口的决策。 |
| 17 | `runInBatchFilesMode(Computable<T>)` | 无 | ✗ | 缺少批处理作用域、异常安全退出、嵌套调用计数，以及更积极释放 PSI/resolve 缓存的策略。 |
| 18 | `isDisposed()` | `AtomicBoolean disposed` | ✓/需验证 | 有原子关闭状态；仍需验证并发 close、onDispose 抛异常、关闭后所有服务入口一致拒绝，以及 close 后订阅释放。 |
| 19 | `dropResolveCaches()` | 无 | ✗ | 缺少仅清理 resolve 缓存的管理入口及线程安全/跨线程调用保证。 |
| 20 | `dropPsiCaches()` | 无 | ✗ | 缺少 PSI modification-dependent cached values 与 resolve cache 的联合失效入口；不能等同于清空某个 provider。 |
| 21 | `isInProject(PsiElement)` | 无 | ✗ | 缺少物理/非物理文件、库/源码根、Workspace 文件归属与 context 的项目源码判定。 |
| 22 | `findCachedViewProvider(VirtualFile)`（internal） | 无 | ✗ | 缺少不触发创建/解析的只读缓存查询入口，以及与普通 findViewProvider 的缓存命中语义区分。 |

### 关键行为与边界

1. **Project/Workspace 作用域**：参考 manager 是 Project service；ZeroStudio 以 Workspace 为隔离边界更适合中立架构，但必须保证所有文件、provider、tracker、listener 和 cache 都属于同一 Workspace，跨 Workspace 元素不能误判为等价。
2. **Read/background 约束**：参考 findFile/findViewProvider/findDirectory 要求读锁和后台线程（context overload 对 read lock 有显式要求）。ZeroStudio 当前 suspend API 没有明确 read snapshot / background dispatcher 契约；不能将 suspend 本身视为线程约束。
3. **Context**：context-aware overload 是独立实验性 API。Context 必须参与 provider/cache identity，不能只作为忽略参数的兼容壳。
4. **等价判断**：参考允许比较 invalid elements，并返回 false 表示不同或无法确定。应区分 object identity、snapshot identity、source identity 和 resolve equivalence；不得调用已失效元素上不安全的 getter。
5. **磁盘重载**：必须协调磁盘版本、Document、语言解析、ViewProvider 与 PSI 事件；在解析失败或并发编辑时定义原子提交/回滚，避免 PSI 与 Document 处于不同 revision。
6. **监听器**：参考树监听覆盖 child add/remove/replace/move、children batch change、property change 的 before/after 事件。普通 EDT listener 与 backgroundable listener 的线程契约不同；parent Disposable 负责避免泄漏。
7. **修改计数器**：全局计数应只在定义范围内的 physical PSI 修改时递增；语言 tracker 只对匹配语言的物理文件修改递增；predicate tracker 需要稳定的语言匹配语义。Dumb mode 等额外失效因素需在中立平台明确是否支持。
8. **批处理**：批处理期间应更积极释放缓存，且必须在 runnable 正常返回或抛异常时退出批处理状态；嵌套调用不能提前关闭外层批处理。
9. **缓存清理**：resolve cache 与 PSI modification-dependent cache 是不同范围；两个 drop API 不得简单合并为一次全量 close。
10. **生命周期**：manager close 后，文件查找、provider、订阅、tracker 和缓存 API 的行为必须一致且可测试。现有 `AbstractPsiManager.close()` 在 `onDispose()` 抛异常时仍保留 disposed=true，这一点可避免重复释放，但必须确保所有子服务都已尝试关闭并聚合异常。

### 当前实现的已知限制

- `AbstractPsiManager` 目前只提供路径/DocumentId 查找、树事件订阅和 AtomicBoolean 生命周期；没有 VirtualFile/CodeInsightContext 等价模型。
- `findPsiFile(path)` 通过 `PsiSourceFile.openLanguageFile()` 后调用 `documentManager.getFile(snapshot, languageFile)`，没有 provider 缓存查找、物理文件验证、context 分离或明确的后台读约束。
- `findPsiFile(documentId)` 仅调用 `documentManager.cachedFile(documentId)`，是缓存查找，不等价参考 `findFile(VirtualFile)` 的按文件构建/获取语义。
- `subscribeTreeChanges` 暴露可选 documentId filter，但当前 Manager 接口没有 listener thread mode、Disposable owner 或 listener instance remove API。
- `PsiFileViewProvider` 有单语言/多语言 provider 实现，但没有由 Manager 管理的 provider registry/cache；也没有 internal cached-only 查询。
- `PsiManagerCacheKey` 仅由 workspaceId 与 LanguageFileIdentity 构成，尚未包含 CodeInsightContext 或 provider identity。
- 当前没有 modification tracker、batch processing、resolve cache drop、PSI cache drop、reload-from-disk 和 isInProject 的生产契约。

### 本文件完成条件

- [ ] 定义 Workspace owner/service lookup 和 manager user-data 的生命周期。
- [ ] 定义中立 VirtualFile/FileHandle、CodeInsightContext 与 provider cache key；补齐按文件/context 查找 PSI 和 ViewProvider、目录查找及 cached-only 查询。
- [ ] 定义跨 snapshot、跨 source/compiled 和 invalid element 的 PSI equivalence。
- [ ] 实现 reload-from-source 的一致性事务，覆盖 Document/PSI/provider revision 和失败回滚。
- [ ] 将树变更 listener 的完整 before/after 事件集、线程模式、Disposable owner、重复注册/移除规则纳入契约。
- [ ] 增加全局/按语言/按 predicate 的 modification tracker 及 listener 通知。
- [ ] 实现 runInBatchFilesMode，覆盖嵌套、异常退出和缓存释放；明确是否不实现两个 deprecated 配对 API。
- [ ] 实现独立的 dropResolveCaches 与 dropPsiCaches。
- [ ] 定义并测试 isInProject 的物理文件、库/源码根、Workspace 和失效元素规则。
- [ ] 验证 manager 并发关闭、子服务关闭失败聚合、关闭后访问和订阅释放。
- [ ] 为 context 隔离、provider cache、read/background 调度、reload race、listener 线程、tracker 计数和 batch nesting 建立测试。
- [ ] 所有 API/行为通过逐项一致性审计并通过最新 HEAD CI 后，才可标记 ✓ 已完成开发。

**当前状态：✗ 未完成。** 现有 Workspace manager 只覆盖部分查找、订阅与关闭能力，不能视为 IntelliJ PsiManager 的 API/行为平替。

## 3.9 PsiModificationTracker.java 逐 API 审计（第九个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/util/PsiModificationTracker.java`

该接口继承 `ModificationTracker`，用于跟踪 Project 范围内 physical PSI 的修改。参考源码明确列出三类用途：读取 PSI 状态 stamp、作为 CachedValue 依赖触发缓存过期、订阅修改通知。它还提供按 Language 与 Predicate 过滤的 tracker。

### 参考源码公开契约

| # | 参考 API / 常量 / 行为 | 参考源码明确语义 |
|---:|---|---|
| 1 | `PsiModificationTracker extends ModificationTracker` | 继承通用修改计数接口，提供 `getModificationCount()`。 |
| 2 | `SERVICE.getInstance(Project)` | deprecated、ScheduledForRemoval 的旧服务入口，委托到主接口的 getInstance。 |
| 3 | `getInstance(Project)` | 从 Project service 获取该项目的 tracker。 |
| 4 | `MODIFICATION_COUNT` | Key 名为 `MODIFICATION_COUNT`；可作为 CachedValue dependency。 |
| 5 | MODIFICATION_COUNT invalidation | physical PSI 任意修改时失效；进入/退出 Dumb Mode 也会使依赖它的 CachedValue 过期。 |
| 6 | `JAVA_STRUCTURE_MODIFICATION_COUNT` | deprecated、ScheduledForRemoval；直接等于 MODIFICATION_COUNT，不是独立计数。 |
| 7 | `TOPIC` | ProjectLevel Topic；Listener 广播方向 TO_PARENT，支持向父层广播。 |
| 8 | `getModificationCount()` | 返回当前项目 PSI modification stamp；任意属于项目的 physical PSI 修改时递增。 |
| 9 | `forLanguage(Language)` | 返回只在指定语言文件发生 PSI 修改时递增的 ModificationTracker。 |
| 10 | `forLanguages(Predicate<? super Language>)` | 返回只在语言满足 predicate 的文件发生 PSI 修改时递增的 ModificationTracker。 |
| 11 | `Listener.modificationCountChanged()` | 每次 physical PSI 修改后通知；参考注释明确回调在 EDT。 |
| 12 | `Listener` | FunctionalInterface，单方法监听器。 |

### ZeroStudio 生产实现对照

本轮核对的 ZeroStudio 生产候选文件包括：

- `psi/api/PsiManager.kt`：Manager 暴露服务集合、文件查找、树变更订阅与生命周期；没有 modification tracker 属性或访问方法。
- `psi/api/PsiElement.kt`：PSI facade 暴露 `isValid`、`identity` 等快照属性，但没有 physical PSI 概念，也没有修改计数。
- `psi/api/PsiFileViewProvider.kt`：provider 管理语言视图与 snapshot 所有权；没有 modification tracker 或 CachedValue dependency 接口。
- `psi/api/PsiDocument.kt`：本次按该路径读取未能取得文件内容，不能据此认定存在/不存在具体实现；本审计不将其作为通过证据。
- `psi/api/PsiTreeChangeListener`：Manager 的 `subscribeTreeChanges` 仅能证明存在树变更订阅入口，不能证明 modification count listener 的事件、调度和发布语义。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | 继承通用 ModificationTracker | 未发现对应生产类型 | ✗ | 没有通用 `modificationCount: Long` tracker contract。 |
| 2 | deprecated SERVICE 入口 | 未发现 | ✗ | 若要保持兼容 API，需提供标记与委托；也可明确不移植 deprecated API，但需在兼容性策略中记录。 |
| 3 | Project service lookup | Workspace Manager 注入 | ✗ | 现有 Manager 没有 tracker 服务，也没有 Project service lookup；Workspace service registry 不能仅凭注入属性视为等价。 |
| 4 | MODIFICATION_COUNT dependency Key | 未发现 | ✗ | 缺少稳定 dependency token/key 及 CachedValue 与其绑定、读取和失效机制。 |
| 5 | physical PSI + Dumb Mode invalidation | 未发现 | ✗ | ZeroStudio 当前 PSI facade 未定义 physical/非 physical；也未发现 Dumb Mode 状态或其进入/退出时的失效传播。 |
| 6 | JAVA_STRUCTURE_MODIFICATION_COUNT alias | 未发现 | ✗ | 没有兼容别名；参考源码明确它与 MODIFICATION_COUNT 是同一 Key，不应错误实现为另一计数器。 |
| 7 | ProjectLevel TOPIC | 未发现 | ✗ | 没有 Project message bus topic、父级广播或同等 Workspace event topic 的可验证契约。 |
| 8 | project physical PSI global count | 未发现 | ✗ | 没有全局计数递增规则；也未定义物理 PSI 修改边界和跨文件原子递增。 |
| 9 | forLanguage | 未发现 | ✗ | 没有按文件 LanguageId 过滤的 tracker；需要定义多语言文件、注入语言和语言视图的归属规则。 |
| 10 | forLanguages(predicate) | 未发现 | ✗ | 没有 Predicate tracker；需要明确 predicate 执行线程、异常处理、语言注册变更和缓存策略。 |
| 11 | modificationCountChanged on EDT | 未发现 | ✗ | 树变更 subscription 不是修改计数通知；没有 EDT dispatcher 或可验证的回调顺序/合并规则。 |
| 12 | functional Listener | 未发现 | ✗ | 没有专用 listener contract、注册 token、取消与 owner 生命周期语义。 |

### 关键语义边界

1. **physical PSI 定义**：参考计数只在属于当前 Project 的 physical PSI 修改时递增。ZeroStudio 必须区分磁盘/Workspace 文件对应的物理 PSI、临时解析结果、fragment、copy、未保存文档快照和只读库 PSI；不能将所有 snapshot 新建都视为 physical modification。
2. **计数器单调性与原子性**：同一次成功提交的 PSI 修改应产生明确定义的计数变化；并发文件修改不得丢失递增。应定义计数器宽度、溢出策略和 revision 对应关系。
3. **语言过滤**：参考 tracker 按发生修改的文件语言过滤，而不是按某个节点的局部 language 字段随意过滤。多语言 ViewProvider、language injection 与 base language 的计数归属必须有明确规则。
4. **Predicate tracker**：predicate 可能有副作用或抛异常。实现必须明确是否要求 predicate 纯函数、是否缓存匹配结果，以及 predicate 执行时机；不可在每次读取 count 时任意重新执行。
5. **CachedValue dependency**：Key 的价值不仅是命名常量，而是作为依赖对象参与缓存过期判断。仅增加常量但没有 dependency tracking / cached value invalidation 不能算实现。
6. **Dumb Mode**：参考 MODIFICATION_COUNT 的缓存依赖明确覆盖 Dumb Mode 进入和退出。若 ZeroStudio 不采用索引 Dumb Mode，需提供自身等价的索引可用性状态或在兼容矩阵中标记该差异，不能静默忽略。
7. **TOPIC 与 listener**：TOPIC 是 ProjectLevel message bus topic，Listener 在 EDT 接收每次 physical PSI change。树变更事件订阅不等价于计数变化 topic；二者可能有不同粒度、时序和消费场景。
8. **deprecated API 策略**：SERVICE 与 JAVA_STRUCTURE_MODIFICATION_COUNT 都标记为 ScheduledForRemoval。优先实现现代入口；若 ZeroStudio 不承诺 IntelliJ 源码兼容，可不实现 deprecated API，但必须将其记为有意排除，而不是遗漏后宣称完整平替。

### 本文件完成条件

- [ ] 定义 Workspace/Project 级通用 ModificationTracker 接口及全局修改计数。
- [ ] 定义 physical PSI 的归属与修改提交点，确保临时 snapshot、copy、fragment 等不会错误递增。
- [ ] 实现按语言与 predicate 过滤的 tracker，并覆盖多语言 provider / injection 的计数归属。
- [ ] 定义可作为 CachedValue dependency 的 MODIFICATION_COUNT 等价 token，并实现依赖失效传播。
- [ ] 明确 Dumb Mode 等索引可用性状态是否纳入缓存依赖；若不采用，写入兼容差异。
- [ ] 定义修改计数 topic/listener、Workspace 作用域、EDT 或替代 dispatcher、事件顺序及取消生命周期。
- [ ] 覆盖并发修改、重复/合并事件、计数单调性、语言过滤、predicate 异常和 listener dispose 的测试。
- [ ] 明确两个 deprecated API 的兼容策略；不得把 JAVA_STRUCTURE_MODIFICATION_COUNT 实现为独立计数。
- [ ] 所有 API/行为通过逐项一致性审计并通过最新 HEAD CI 后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** 本轮未发现 ZeroStudio 生产代码中可证明等价的修改计数器、语言过滤 tracker、缓存依赖 Key 或修改计数 Listener。现有树变更订阅与快照 identity 不能替代这些契约。



## 3.10 PsiTreeChangeEvent.java 逐 API 审计（第十个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiTreeChangeEvent.java`

配套监听器参考：`reference/core-api/src/com/intellij/psi/PsiTreeChangeListener.java`

`PsiTreeChangeEvent` 是抽象的 `EventObject`，构造器接收 `PsiManager` 并将其作为事件 source。它本身不定义事件类型枚举；具体事件类型由 `PsiTreeChangeListener` 的回调方法表达。事件对象携带树结构变更、属性变更、文件引用及内部偏移/长度字段。参考类文档特别警告：PSI 事件序列不是稳定的逐节点编辑日志，before/after 回调不保证一一配对，外部文件变化或未加载 PSI 区域也可能没有细粒度事件。

### 参考源码公开契约与数据字段

| # | 参考 API / 字段 / 行为 | 参考源码明确语义 |
|---:|---|---|
| 1 | `PsiTreeChangeEvent extends EventObject` | 事件对象以 `PsiManager` 为 source；基类为 Java `EventObject`。 |
| 2 | protected constructor `PsiTreeChangeEvent(PsiManager)` | 由具体事件实现/子类构造；不是公开任意创建入口。 |
| 3 | `getParent()` | 返回变更涉及的父元素。 |
| 4 | `getOldParent()` / `getNewParent()` | 用于移动事件，分别表示移动前和移动后的父元素。 |
| 5 | `getChild()` | 返回添加、删除或移动操作涉及的 child。 |
| 6 | `getOldChild()` / `getNewChild()` | 替换事件中分别表示被替换元素和新元素。 |
| 7 | `getElement()` | 属性变更所涉及的元素。 |
| 8 | `getPropertyName()` | 属性变更名称。 |
| 9 | `getOldValue()` / `getNewValue()` | 属性变更前后的值，类型为 `Object`。 |
| 10 | `getFile()` | 返回关联 `PsiFile`，允许为 null。 |
| 11 | protected `myOffset` / `myOldLength` | 参考基类保存偏移与旧长度字段；基类没有对应 public getter，不能误记为公开 offset API。 |
| 12 | protected `myPsiFile` | 内部文件字段；`getFile()` 是对外访问入口。 |
| 13 | `PROP_FILE_NAME` | 文件名变化属性常量，值为 `fileName`。 |
| 14 | `PROP_DIRECTORY_NAME` | 目录名变化属性常量，值为 `directoryName`。 |
| 15 | `PROP_WRITABLE` | 文件写权限变化属性常量，值为 `writable`；对应 VFS writable property。 |
| 16 | `PROP_ROOTS` | Project roots 变化属性常量，值为 `roots`；建议清理 PSI caches。 |
| 17 | `PROP_FILE_TYPES` | 文件类型变化属性常量，值为 `propFileTypes`；文件 PSI 可能失效。 |
| 18 | `PROP_UNLOADED_PSI` | 未加载 PSI 区域发生变化时的属性常量，值为 `propUnloadedPsi`；监听方通常应清理整体缓存。 |
| 19 | 事件序列非确定性 | 一个字符修改可能表现为大范围 replace，甚至只收到 unloaded-PSI property change；不能假设最小节点粒度。 |
| 20 | before/after 非配对 | 可能出现多个 `beforeChildDeletion`，之后只出现 `childrenChanged`；不能要求每个 before 都有对应 after。 |
| 21 | listener 访问约束 | 回调中必须谨慎访问失效 PSI 或触发 lazy-parseable element 展开；删除/替换后的旧元素仅允许安全调用有限方法。 |
| 22 | 文件外部修改边界 | 文件被外部添加/移除或在未使用 PSI 的情况下修改时，可能不触发 PSI events。 |
| 23 | 事件生命周期/稳定性 | 文档明确指出事件没有稳定、完整的逐操作规格；事件细节会随基础设施算法、文件大小和 GC 状态变化。消费者不得把事件对象当作持久化变更日志。 |

### 配套 PsiTreeChangeListener 回调面

参考 `PsiTreeChangeListener.java` 声明 12 个回调。事件类别由回调区分，而不是由 `PsiTreeChangeEvent` 自带 enum：

| # | 回调 | 阶段 | 主要字段语义 |
|---:|---|---|---|
| 1 | `beforeChildAddition(event)` | before | `parent` + `child` |
| 2 | `beforeChildRemoval(event)` | before | `parent` + `child` |
| 3 | `beforeChildReplacement(event)` | before | `parent` + `oldChild` |
| 4 | `beforeChildMovement(event)` | before | `child` + `oldParent` + `newParent` |
| 5 | `beforeChildrenChange(event)` | before | 批量变化的 `parent` |
| 6 | `beforePropertyChange(event)` | before | `element` + `propertyName` + `oldValue` |
| 7 | `childAdded(event)` | after | `parent` + `child` |
| 8 | `childRemoved(event)` | after | `parent` + `child`；旧 child 已失效，不应遍历其 PSI 内容 |
| 9 | `childReplaced(event)` | after | `parent` + `oldChild` + `newChild`；旧 child 已失效 |
| 10 | `childrenChanged(event)` | after | 批量变化的 `parent` |
| 11 | `childMoved(event)` | after | `child` + `oldParent` + `newParent` |
| 12 | `propertyChanged(event)` | after | `element` + `propertyName` + `oldValue` + `newValue` |

监听器接口还声明项目扩展点 `EP`（`com.intellij.psi.treeChangeListener`）。这是 IntelliJ 平台扩展机制，不应在 ZeroStudio 中假定已有等价注册机制；若不实现扩展点，应明确记录为平台集成差异。

### ZeroStudio 生产实现对照

本轮直接检查的生产文件：

- `psi/api/PsiTreeEvents.kt`
- `psi/api/PsiManager.kt`
- `psi/api/PsiElement.kt`

现有 `PsiTreeChangeEvent` 是不可变 Kotlin data class，包含 `kind`、`fileIdentity`、`previousVersion`、`currentVersion`、`parentId`、`elementId`、`oldParentId`、`newParentId`、`propertyName`、字符串类型的 `oldValue/newValue`，并从 fileIdentity 派生 documentId。Publisher 只提供 documentId 过滤的订阅、发布；listener 只有单个 `onTreeChanged(event)` 回调。Manager 暴露 `subscribeTreeChanges`，未暴露 before/after 分离的监听面。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | EventObject / PsiManager source | data class 无 source | ✗ | 没有事件来源 manager/Workspace 对象；file identity 不能替代事件 source。 |
| 2 | abstract event + protected constructor | public data class constructor | ✗ | 创建权限与扩展方式不同；需明确 ZeroStudio 是有意采用公开不可变记录，而非声称 API 兼容。 |
| 3 | parent | parentId | ✗ | 仅保存 ElementId，不提供事件时可安全访问的父元素快照或稳定元素引用。 |
| 4 | oldParent / newParent | oldParentId / newParentId | ✗ | 字段概念相近，但没有验证父节点身份在跨 revision/跨文件时的解析和失效规则。 |
| 5 | child | elementId | ✗ | elementId 语义没有区分 child、element；add/remove/move 的字段约束未完整表达。 |
| 6 | oldChild / newChild | 无独立字段 | ✗ | replace 事件不能独立携带旧、新 child identity；单一 elementId 无法表达替换两端。 |
| 7 | element | elementId | ✗ | 没有独立 element 字段/身份语义，当前 ID 复用可能造成属性事件与结构事件含义混淆。 |
| 8 | propertyName | propertyName | ✗ | 有字段和非空校验，但没有参考常量集合及 property namespace/类型约束。 |
| 9 | oldValue / newValue Object | String? | ✗ | 将任意属性值收窄为 String，丢失 Boolean、File、对象等非字符串值语义。 |
| 10 | nullable PsiFile | fileIdentity | ✗ | 当前要求 fileIdentity 非空；不能表达无关联文件事件，也不提供 PsiFile/文件快照。 |
| 11 | offset / oldLength | 无 | ✗ | 没有事件位置与旧长度字段；参考字段为 protected，不属于公开 getter，但内部事件实现可使用。 |
| 12 | PROP_FILE_NAME | 无 | ✗ | 未定义标准 property token。 |
| 13 | PROP_DIRECTORY_NAME | 无 | ✗ | 未定义标准 property token。 |
| 14 | PROP_WRITABLE | 无 | ✗ | 未定义写权限变更 token。 |
| 15 | PROP_ROOTS | 无 | ✗ | 未定义 roots 变更与全局 PSI cache invalidation 语义。 |
| 16 | PROP_FILE_TYPES | 无 | ✗ | 未定义 file type 变化及文件 PSI 失效语义。 |
| 17 | PROP_UNLOADED_PSI | 无 | ✗ | 未定义未加载 PSI 区域变化的全局失效事件。 |
| 18 | 12 个 before/after 回调 | 单个 onTreeChanged | ✗ | 没有回调阶段/具体事件方法，无法表达 before 回调以及批量 children/property 事件独立阶段。 |
| 19 | before/after 可不配对 | 只发布 committed events | ✗ | 当前设计仅提交后发布，缺少 before 通知；不能表达参考事件序列中不配对的情况。 |
| 20 | 旧 child 失效访问限制 | immutable ID event | ✗ | ID 记录避免暴露可变节点，但没有声明旧 ID 的解析/有效性限制，也没有等价安全访问契约。 |
| 21 | unloaded PSI / external file changes | 无专门事件语义 | ✗ | 没有表达无法生成细粒度 PSI 事件时的保守 cache invalidation 事件，也未定义 VFS 外部修改边界。 |
| 22 | event instability / non-log semantics | committed event doc comment | ✗ | 现有注释只说明 committed structure changes；没有明确事件可能粗粒度、不可配对、依赖解析/GC 状态且不能作为持久化日志。 |
| 23 | listener extension point | 无 | ✗ | 没有动态扩展注册入口；可作为 IntelliJ 专属差异排除，但需在扩展架构中另行定义。 |
| 24 | subscription lifecycle | AutoCloseable token | PARTIAL | 有可关闭订阅；尚未证明 manager close 时自动释放、并发 publish/close、重复订阅和异常隔离规则。 |

### 关键语义边界

1. **事件不是编辑操作日志**：参考文档明确反对依赖精确节点事件。ZeroStudio 需要把 revision/结构快照作为正确性依据；事件仅用于提示消费者失效或刷新，消费者必须能在收到粗粒度事件时退回整文件/整缓存失效。
2. **before 与 after 的事务含义**：若 ZeroStudio 选择只发 committed after events，应将其定义为有意偏离 IntelliJ listener API 的安全设计；不能把单个 after event 冒充 12 回调的等价实现。若要支持 before，必须定义事件期间 PSI 可见 revision、失败/取消回滚时是否发取消/补偿事件，以及监听器异常是否影响提交。
3. **元素引用策略**：ZeroStudio 当前采用 ElementId + immutable snapshot，避免 listener 长期持有 parser-native PSI。需要明确事件关联的 old/new element ID 如何绑定到 previous/current revision；过期 revision 不得被当前 snapshot 错误解析。
4. **属性值模型**：参考值为 Object。ZeroStudio 不应无边界传输任意对象；建议设计受限的不可变 typed property value（例如 String/Boolean/number/URI/file identity/null），并明确无法安全序列化的值如何降级为 invalidation marker。
5. **文件与位置**：参考 file 可为空；offset/oldLength 为 protected 内部字段，未提供 public getter。ZeroStudio 可提供 byte offset/old byte length 作为自有扩展，但必须注明 UTF-8 byte coordinate 与 revision 归属，不能称为参考公开 API。
6. **property tokens**：六个参考常量应可被消费者稳定识别。尤其 `PROP_UNLOADED_PSI`、`PROP_ROOTS` 和 `PROP_FILE_TYPES` 代表可能影响广泛缓存的变化，不能只发单文件 element event。
7. **回调安全性**：删除/替换后的旧元素已失效；事件消费者不得遍历旧子树或触发 lazy parse。ZeroStudio 的 immutable IDs 可以降低风险，但必须通过 previous snapshot access 或明确失效结果来提供诊断。
8. **生命周期和线程**：参考事件文档本身不保证统一线程模型；线程/EDT 策略来自 Manager listener 注册 API。ZeroStudio 需要将 publisher 调度、订阅取消与 Workspace close 统一定义，并隔离 listener 异常。
9. **外部变更**：只依赖 PSI publisher 会漏掉绕过 PSI 的外部文件变更；必须由 Document/VFS/Workspace 文件系统层负责 revision invalidation，并在无法产生细粒度结构事件时发布粗粒度失效通知。
10. **生命周期警告**：事件对象不应被消费者长期持有为历史日志。需要定义事件只在回调期间有效，或让事件本身完全不可变且只携带可持久化的稳定标识；如果采用后者，也必须明确 revision 保留策略。

### 本文件完成条件

- [ ] 定义 ZeroStudio 事件与 Workspace/Manager source 的归属；明确公开不可变记录与 IntelliJ protected-constructor 设计的差异。
- [ ] 为 add/remove/replace/move/children batch/property change 建立明确的字段约束；replace 必须区分 old/new child。
- [ ] 定义 parent/child/element ID 与 previous/current revision 的绑定规则，保证旧节点不能被新 snapshot 误解析。
- [ ] 增加受限 typed property value，并定义 null、未知对象和无法序列化值的降级规则。
- [ ] 增加六个标准 property token：fileName、directoryName、writable、roots、propFileTypes、propUnloadedPsi。
- [ ] 定义 file nullable 语义；定义自有 byte offset/old byte length 扩展及坐标版本规则，不能误称参考公开 getter。
- [ ] 明确采用 after-only committed events 还是完整 before/after listener；若 after-only，记录为有意兼容差异。
- [ ] 若实现 before/after，覆盖批量 children 回调、事件不配对、取消/回滚和 listener 异常边界。
- [ ] 定义 unloaded PSI、roots、file types 和外部文件变更的粗粒度 cache invalidation 路径。
- [ ] 定义 listener 线程/dispatcher、并发 publish/close、Workspace dispose、重复订阅和异常隔离规则。
- [ ] 增加测试覆盖 add/remove/replace/move、property change、old child invalidity、before/after sequencing、external invalidation、revision mapping 和 listener lifecycle。
- [ ] 只有逐项行为与所选兼容策略均有生产实现及测试证据，并通过最新 HEAD CI 后，才可标记 ✓ 已完成开发。

**当前状态：✗ 未完成。** ZeroStudio 目前只有单一提交后树事件模型，尚不具备参考事件字段面、12 个 before/after 回调、标准 property tokens、文件 nullable/偏移语义和事件生命周期/失效保证。


## 3.11 PsiTreeChangeListener.java 逐 API 审计（第十一个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiTreeChangeListener.java`

配套管理入口：`reference/core-api/src/com/intellij/psi/PsiManager.java`；配套事件载体：`reference/core-api/src/com/intellij/psi/PsiTreeChangeEvent.java`。

### 参考源码公开契约

`PsiTreeChangeListener` 是继承 Java `EventListener` 的监听器接口，用于接收项目 PSI 树变化通知。接口声明 12 个独立回调，before 与 after 分别表达变更前、变更后观察点；具体事件数据通过 `PsiTreeChangeEvent` 提供。接口文档要求尽量避免在 PSI 事件中执行处理，并明确给出后台可调用监听注册入口的引用。

| # | API / 回调 | 参考源码明确契约 |
|---:|---|---|
| 1 | `extends EventListener` | 标记为 Java 事件监听器接口；不是单一 Kotlin 函数回调。 |
| 2 | `beforeChildAddition(event)` | child 加入树之前调用；event 提供 parent 与 child。 |
| 3 | `beforeChildRemoval(event)` | child 从树移除之前调用；event 提供 parent 与待移除 child。 |
| 4 | `beforeChildReplacement(event)` | child 被另一个元素替换之前调用；通过 oldChild 表示将被替换元素。 |
| 5 | `beforeChildMovement(event)` | child 改变 parent 或在同一 parent 内改变位置之前调用；提供 child、oldParent、newParent。 |
| 6 | `beforeChildrenChange(event)` | 指定节点的多个 children 发生批量变化之前调用；提供 parent。 |
| 7 | `beforePropertyChange(event)` | 元素属性改变之前调用；提供 element、propertyName、oldValue。 |
| 8 | `childAdded(event)` | 新 child 加入树之后调用；提供 parent 与新增 child。 |
| 9 | `childRemoved(event)` | child 移除之后调用；被移除 child 已失效，只能安全调用 equals/hashCode/isValid，不能读取其 PSI 内容。 |
| 10 | `childReplaced(event)` | child 替换之后调用；提供 parent、oldChild、newChild；oldChild 已失效。 |
| 11 | `childrenChanged(event)` | 指定节点的 children 批量变化之后调用；提供 parent。 |
| 12 | `childMoved(event)` | child 改变 parent 或同一 parent 内位置之后调用；提供 child、oldParent、newParent。 |
| 13 | `propertyChanged(event)` | 元素属性变化之后调用；提供 element、propertyName、oldValue、newValue。 |
| 14 | `EP` | 项目扩展点常量，类型 `ProjectExtensionPointName<PsiTreeChangeListener>`，名称为 `com.intellij.psi.treeChangeListener`。 |

### PsiManager 注册、调度与生命周期契约

监听器本身不定义注册、线程或 dispose 机制；这些语义由配套 `PsiManager` API 明确：

| # | 注册/管理 API | 参考源码明确契约 |
|---:|---|---|
| 1 | `addPsiTreeChangeListener(listener)` | deprecated；回调在 EDT；没有 parent Disposable 参数，存在手动移除/泄漏风险。 |
| 2 | `addPsiTreeChangeListener(listener, parentDisposable)` | 回调在 EDT；parent Disposable dispose 后自动移除监听器。文档建议考虑后台可调用版本。 |
| 3 | `addPsiTreeChangeListenerBackgroundable(listener, parentDisposable)` | Experimental；回调可在任意线程；parent Disposable dispose 后自动移除监听器。 |
| 4 | `removePsiTreeChangeListener(listener)` | deprecated；显式移除监听器的旧式入口。 |
| 5 | listener 扩展点 | 通过项目扩展点注册监听器；它与针对某个 manager 实例调用 add 方法是不同的扩展注册机制。 |

参考源码没有为所有监听器回调承诺固定线程：EDT 约束属于普通带 Disposable 的注册重载；后台可调用重载明确允许任意线程。实现消费者不能仅依据接口类型假定 EDT，也不能在后台重载中直接访问 EDT-only UI 状态。参考 API 也没有在本接口中定义回调异常隔离、并发回调顺序、重复注册去重或 listener 自身的 close 方法；这些不能从源码推断为平台保证。

### ZeroStudio 生产实现对照

本轮检查的生产文件：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiTreeEvents.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiManager.kt`

当前 ZeroStudio listener 是单方法 `fun interface PsiTreeChangeListener { fun onTreeChanged(event) }`，事件类型为不可变 `PsiTreeChangeEvent`，发布接口提供 `subscribe(documentId?, listener)` 与 `publish(event)`。订阅句柄 `PsiTreeChangeSubscription` 继承 `AutoCloseable`，以 `close()` 取消订阅。Workspace 级 `PsiManager.subscribeTreeChanges` 先检查 manager 未关闭，再委托 publisher 订阅。

`AbstractPsiManager.close()` 使用 `AtomicBoolean.compareAndSet(false, true)` 保证 `onDispose()` 仅由首次 close 调用；但当前抽象基类本身没有保存订阅句柄集合，也没有显示证明在 manager close 时批量取消由其建立的 tree subscriptions。它将订阅生命周期管理留给 publisher/具体实现或调用者。现有代码也未声明回调 dispatcher、EDT/后台线程语义、回调顺序、并发策略或 listener 异常处理。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | Java EventListener 监听器类型 | Kotlin 单方法 fun interface | ✗ | 可函数式使用，但接口类型及 Java 监听器继承契约不同。 |
| 2 | beforeChildAddition | 无 | ✗ | 不能在结构提交前观察 child addition。 |
| 3 | beforeChildRemoval | 无 | ✗ | 不能在移除前观察 parent/child。 |
| 4 | beforeChildReplacement | 无 | ✗ | 无替换前回调及 oldChild 事件载体。 |
| 5 | beforeChildMovement | 无 | ✗ | 无移动前回调及 old/new parent 事件。 |
| 6 | beforeChildrenChange | 无 | ✗ | 无批量 children 变化前回调。 |
| 7 | beforePropertyChange | 无 | ✗ | 无属性变化前回调。 |
| 8 | childAdded | 只有通用 committed event | ✗ | 没有专门回调；消费者需检查 kind，且事件数据不足以完整表达 child 对象语义。 |
| 9 | childRemoved | 只有通用 committed event | ✗ | 没有专门回调，也未声明移除元素失效后的安全访问契约。 |
| 10 | childReplaced | ELEMENT_REPLACED kind | ✗ | 有类别但没有 oldChild/newChild 双端独立身份字段与回调契约。 |
| 11 | childrenChanged | CHILDREN_CHANGED kind | PARTIAL | 有批量变化 kind，但没有专门回调、parent 对象语义及其阶段约束。 |
| 12 | childMoved | ELEMENT_MOVED kind | PARTIAL | 有移动 kind 与 parent ID 字段，但无专门回调，亦未完整定义 child 与 revision 绑定。 |
| 13 | propertyChanged | PROPERTY_CHANGED kind | PARTIAL | 有通用 kind/propertyName/字符串值，但没有专门回调和 before/after 阶段。 |
| 14 | 项目扩展点 EP | 未发现对应生产扩展点 | ✗ | 没有 Project/Workspace extension point 注册模型；若不移植，应标记为平台差异。 |
| 15 | 默认 listener 回调 EDT | 未声明 dispatcher | ✗ | 无 EDT 保证或替代的 UI dispatcher 契约。 |
| 16 | Disposable 自动移除 | AutoCloseable subscription | PARTIAL | 有显式 close token；尚无证据证明 owner disposal 自动 close 所有订阅。 |
| 17 | Backgroundable 任意线程重载 | 未声明 | ✗ | 没有显式线程模式/任意线程 API；当前 publisher 调用线程语义未在接口中约束。 |
| 18 | deprecated 无 owner 注册与手动移除 | 无对应重载 | ✗ | 未实现旧式入口；可选择不兼容 deprecated API，但需在兼容策略中说明。 |
| 19 | listener 异常/并发行为 | 未声明 | ✗ | 未定义异常是否中断其他 listener、重入、并发 publish、回调顺序与串行化。 |
| 20 | 避免事件回调重负载处理 | 文档强调 committed changes | PARTIAL | 事件不可变且 after-only 有利于隔离，但未提供回调耗时/禁止阻塞等规范。 |

### 关键语义边界

1. **12 个回调不是 12 种可随意归并的枚举标签**：before 回调在修改前观察旧树状态；after 回调观察提交后的状态。若 ZeroStudio 继续采用 after-only 模型，应明确这是有意的安全/架构差异，不能宣称 listener API 等价。
2. **回调阶段与事务失败**：若将来增加 before callbacks，必须先定义变更失败、取消、回滚时 before 是否已经发出、是否有 abort/rollback 通知，以及 listener 异常能否阻断 PSI commit。参考接口本身没有定义这些额外机制，ZeroStudio 不能臆造兼容语义。
3. **线程模式必须是注册契约**：参考普通注册重载明确 EDT，backgroundable 重载明确任意线程。ZeroStudio 当前 `subscribe` 未说明执行线程，调用者无法安全判断是否可访问 UI，也无法选择调度方式。
4. **Disposable 与 AutoCloseable 不自动等价**：AutoCloseable 只证明调用者可主动 close；Disposable overload 还要求 owner 生命周期结束时自动注销。Manager close 是否释放订阅、publisher close 是否存在、close 与 publish 并发如何处理均需实现并测试。
5. **扩展点与实例订阅不同**：EP 是项目级扩展注册机制；不能用普通 publisher subscribe 的存在来证明扩展点等价。若 ZeroStudio 不需要第三方平台扩展，应在兼容范围中明确排除。
6. **失效节点约束**：childRemoved/childReplaced 的旧 child 已失效。ZeroStudio ID 事件应绑定 previous/current revision，并禁止通过当前 snapshot 将旧 ID 当作仍有效节点解析；如果提供历史 snapshot 访问，需定义保留期限与过期结果。
7. **事件处理应轻量**：参考接口文档要求尽量避免处理 PSI events。ZeroStudio 应将监听回调定位为失效标记/调度刷新，不应在发布线程同步执行大规模遍历、索引或 UI 工作。
8. **异常与并发是待定义项**：参考 listener API 未声明 listener 异常隔离和并发排序保证。ZeroStudio 应明确自己的策略（例如逐 listener 隔离异常、订阅快照、串行或并发发布），并以测试验证，不得将任何一种策略写成 IntelliJ 参考契约。

### 本文件完成条件

- [ ] 决定并记录 ZeroStudio 的兼容目标：完整 12 回调，或明确采用 after-only committed listener 并列出差异。
- [ ] 若实现完整回调，分别定义 6 个 before 与 6 个 after 回调的数据字段、阶段可见性与调用顺序；不能仅用 enum 名称替代字段契约。
- [ ] 若采用 after-only，补齐 add/remove/replace/move/batch/property 的 typed event payload，尤其 replace old/new child identity。
- [ ] 为 listener 注册增加明确 dispatcher/thread mode；区分 UI/EDT 与后台任意线程回调。
- [ ] 定义 Workspace/Manager owner 关闭时自动取消订阅；处理 close 与 publish 并发、重复 close、重复注册和 listener 异常隔离。
- [ ] 定义是否支持项目扩展点；若不支持，将其列入平台专属排除项。
- [ ] 为失效 child 的 previous revision 身份、不可解析行为和事件处理轻量原则增加 API 文档。
- [ ] 增加测试覆盖 12 回调或 after-only 兼容策略、线程调度、Disposable/owner 生命周期、异常隔离、并发 publish/close 和 revision 绑定。
- [ ] 所有纳入兼容范围的行为具备生产实现与测试证据，并通过最新 HEAD CI 后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 当前只有通用提交后事件 listener 与可关闭订阅句柄；缺少 12 个独立 before/after 回调、线程模式、owner 自动注销保证及项目扩展点契约。


## 3.12 PsiWalkingState.java 逐 API 审计（第十二个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiWalkingState.java`

### 参考源码公开/受保护契约

`PsiWalkingState` 是抽象类，继承 `WalkingState<PsiElement>`，将通用树遍历状态机绑定到 PSI 元素。该类通过 `PsiTreeGuide` 提供 PSI 的父子/兄弟导航，并在遍历期间委托给 `PsiElementVisitor`。

| # | API / 行为 | 参考源码明确契约 |
|---:|---|---|
| 1 | `abstract class PsiWalkingState extends WalkingState<PsiElement>` | PSI 专用 walking-state 基类；遍历状态机本身继承自通用 `WalkingState`。 |
| 2 | `processAll(PsiElement root, Processor<? super PsiElement> processor)` | 静态入口；创建默认 `PsiTreeGuide` 并委托另一个 overload。 |
| 3 | `PsiTreeGuide` | 私有 TreeGuide 实现；在构造时获取应用级 `PsiVersioningService`（若服务存在），并固定读取一次当前 version。 |
| 4 | `getNextSibling(element)` | 无版本服务时调用 element.getNextSibling；有服务时按构造时固定的 version 调用 service.getNextSibling。 |
| 5 | `getPrevSibling(element)` | 无版本服务时调用 element.getPrevSibling；有服务时按固定 version 调用 service.getPrevSibling。 |
| 6 | `getFirstChild(element)` | 无版本服务时调用 element.getFirstChild；有服务时按固定 version 调用 service.getFirstChild。 |
| 7 | `getParent(element)` | 无版本服务时调用 element.getParent；有服务时按固定 version 调用 service.getParent。 |
| 8 | sibling sanity check | next/previous sibling 若返回 `PsiUtilCore.NULL_PSI_ELEMENT`，立即抛出 `PsiInvalidElementAccessException`，避免把 sentinel 当真实节点继续遍历。 |
| 9 | `protected PsiWalkingState(PsiElementVisitor delegate)` | 使用默认 PSI TreeGuide。 |
| 10 | `protected PsiWalkingState(PsiElementVisitor delegate, TreeGuide<PsiElement> guide)` | 允许子类注入自定义 TreeGuide；委托 visitor 被保存为遍历回调目标。 |
| 11 | `visit(element)` | 覆写 WalkingState.visit，将访问委托到 `element.accept(myVisitor)`，遵守 PSI 元素自己的 visitor dispatch。 |
| 12 | `elementStarted(element)` | 对编译 PSI 的首次遍历发出性能错误日志：walking visitor 在 compiled PSI 内使用可能因 getNextSibling 太慢；随后仍调用 super.elementStarted。 |
| 13 | version consistency | 默认 guide 在创建时捕获一个版本号，后续 parent/child/sibling 查询都使用该版本，避免单次遍历过程中混用不同 PSI 版本。 |
| 14 | service fallback | 应用没有 `PsiVersioningService` 时以 PSI element 自身导航方法回退；当前版本记为 -1 仅用于内部状态，不代表公开版本保证。 |

注意：本文件没有重新定义父类 `WalkingState` 的遍历顺序、循环检测、取消、处理器停止条件或异常传播。上述行为属于外部父类契约；本次仅记录 PsiWalkingState 源码直接声明及覆盖的部分，不将未读取的父类实现推断为本类保证。

### ZeroStudio 生产实现对照

本轮检查：

- `psi/api/PsiElement.kt`
- `psi/api/PsiAdvancedElements.kt`
- `psi/api/PsiScopeProcessing.kt`

当前 `PsiElement` 提供 `children(pageSize)`、`firstChild()`、`lastChild()`、`parent` 与 `accept(visitor)`；`SnapshotPsiElement` 基于固定 `LanguageStructureSnapshot` 构造不可变 facade，children 通过分页 sequence 读取。Visitor 基类目前提供 `visitElement`、`visitFile`、`visitNamedElement`、`visitReferenceElement`；`PsiVisitors.kt` 另有迭代式 `PsiRecursiveElementVisitor` 和有界、不可重入的 `PsiWalkingState.walk`，后者委托 `PsiElement.walk` 并支持 visitor 返回 false 停止。尚未发现可替换的 `TreeGuide`、版本化 parent/child/sibling 导航策略或与 IntelliJ `processAll(root, Processor)` 完全一致的入口。

`PsiScopeProcessing` 是声明作用域链处理器，不是 PSI 树 walking state：它只遍历预先提供的 scope levels/declarations，不执行通用 PSI parent/child/sibling DFS，也不实现 PsiElementVisitor dispatch。不能将其作为 PsiWalkingState 的替代证据。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | PSI 专用 WalkingState 基类 | `PsiWalkingState` | PARTIAL | 已有封装 `PsiElement.walk` 的有界状态对象，但不是可注入 TreeGuide 的继承式 WalkingState。 |
| 2 | processAll(root, processor) | `PsiElement.walk(options, visitor)` / `PsiWalkingState.walk` | PARTIAL | 已支持整树有界遍历和 visitor 停止；尚无 IntelliJ Processor 兼容入口及其精确返回/状态语义。 |
| 3 | TreeGuide 可替换导航策略 | 无 | ✗ | 没有统一导航策略接口；不能注入版本化或自定义父子兄弟关系。 |
| 4 | nextSibling | 无 | ✗ | PsiElement 没有 nextSibling API；需要定义分页结构下的稳定兄弟定位。 |
| 5 | prevSibling | 无 | ✗ | PsiElement 没有 prevSibling API；反向遍历不能依赖 Sequence 重扫而假定具备一致成本。 |
| 6 | firstChild 导航 | firstChild() | PARTIAL | 有首子节点便利方法，但 TreeGuide/版本服务导航路径不存在。 |
| 7 | parent 导航 | parent 属性 | PARTIAL | 有父节点 facade；未提供版本化 guide，也未证明遍历期间父子关系快照一致。 |
| 8 | NULL_PSI_ELEMENT 防御 | nullable navigation | PARTIAL | Kotlin nullable 设计避免部分 sentinel 风险，但没有对应 sentinel 检测及非法导航结果异常契约。 |
| 9 | visitor 构造器 | 无 walking state 构造器 | ✗ | 没有接收 visitor 的状态机基类。 |
| 10 | 自定义 TreeGuide 构造器 | 无 | ✗ | 无自定义导航策略扩展点。 |
| 11 | visit -> element.accept(visitor) | `PsiElement.accept(visitor)`、`PsiRecursiveElementVisitor` | PARTIAL | 根节点通过 accept dispatch；递归 visitor 对后代执行显式类别 dispatch，尚未保证所有后代都经由语言专用 accept dispatch。 |
| 12 | compiled PSI 慢 sibling 诊断 | 无 compiled PSI 分类/诊断 | ✗ | 没有 compiled PSI 遍历性能警告或等价诊断。 |
| 13 | 遍历固定版本 | immutable snapshot facade | PARTIAL | snapshot facade 本身绑定结构快照，但未提供遍历状态机/版本 token 约束，且 visitor 可跨多个外部 facade 混用。 |
| 14 | version service fallback | 无 | ✗ | 没有 PSI versioning service、版本捕获和导航回退策略。 |
| 15 | Processor 停止与遍历状态 | PsiScopeProcessing 有停止结果 | ✗ | scope processor 的停止语义只作用于声明列表，不是树遍历 Processor；不能判为等价。 |

### 关键语义边界

1. **树遍历与作用域遍历不同**：`PsiScopeProcessing` 只处理预先构建的 scope chain；PsiWalkingState 面向完整 PSI 树并由 TreeGuide 控制 parent/child/sibling 导航。两者的输入模型、访问顺序和停止语义不同。
2. **版本固定是遍历正确性要求**：参考默认 TreeGuide 在创建时读取一次 PsiVersioningService version，整个 walk 使用同一 version。ZeroStudio 的 snapshot facade 已有快照绑定基础，但应由 traversal session 持有单一 snapshot/revision，不能让 visitor 回调期间切换到最新 document snapshot。
3. **分页树的兄弟导航成本**：ZeroStudio children 是分页 Sequence。直接通过 parent.children() 查找下一个/上一个兄弟可能触发重复分页或 O(n) 重扫；大文件场景应由 snapshot 提供基于 child index/cursor 的稳定邻接查询，或在遍历器内部维护分页游标。
4. **迭代式遍历与深度安全**：参考实现委托通用 WalkingState；ZeroStudio 设计应避免递归 DFS 导致深树 StackOverflow，并明确遍历栈内存、取消检查、节点访问上限与异常传播。
5. **Visitor dispatch**：遍历器应调用 element.accept(visitor)，不能绕开 accept 直接对所有节点调用 visitElement，否则语言专用 PSI 子类无法实现专门分派。
6. **compiled PSI 诊断**：参考只对 compiled PSI 的 walking visitor 性能风险记录错误日志；ZeroStudio 若没有 compiled PSI 形态，不应伪造该告警，但应在兼容排除项中说明。
7. **NULL sentinel 防御**：Kotlin nullable API 可表达“无兄弟”，但若底层 adapter 引入 sentinel 或错误导航值，必须在边界层拒绝，不能让 sentinel 混入可遍历节点。
8. **父类继承语义边界**：循环检测、遍历顺序、取消及 Processor 返回 false 后的状态回收必须从实际 WalkingState 父类版本另行核对；不能只根据 PsiWalkingState 片段作结论。

### 本文件完成条件

- [ ] 定义 PSI tree traversal session，确保一次遍历固定一个结构 snapshot/revision。
- [ ] 提供可替换 TreeGuide/导航策略，定义 parent、firstChild、nextSibling、prevSibling 的边界行为。
- [ ] 实现迭代式、深度安全的遍历状态机，并定义前序/后序或其他遍历顺序。
- [ ] 提供 processAll(root, processor) 等 processor 入口，明确 false 停止语义、取消与异常传播。
- [ ] 遍历节点必须调用 `PsiElement.accept(visitor)`，保留语言专用 dispatch。
- [ ] 针对分页 children 设计高效兄弟导航，避免每个节点重复扫描整个父节点 children。
- [ ] 增加循环/重复节点防护、节点访问上限、取消检查和深树压力测试。
- [ ] 若支持 compiled/decompiled PSI，定义对应性能诊断；若不支持，记录有意排除。
- [ ] 核对实际引用的通用 WalkingState 父类版本并补齐继承行为审计。
- [ ] 只有生产遍历器、测试和调用链集成均通过，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 有快照绑定的元素 facade 和单节点 visitor dispatch，但没有 PSI 专用 WalkingState、TreeGuide、整树 Processor 遍历或版本固定的 traversal session。


## 3.13 PsiWhiteSpace.java 逐 API 审计（第十三个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiWhiteSpace.java`

### 参考源码公开契约

参考源码是一个无额外方法声明的 PSI marker interface：

```java
public interface PsiWhiteSpace extends PsiElement {
}
```

源码文档只明确说明它表示一个 whitespace token。该接口没有新增 getter、属性、构造器、常量或独立生命周期方法；其余元素行为全部继承自 `PsiElement`。因此本项只审计“空白 token 的专门类型身份”及其作为 PSI 元素参与树结构的契约，不把词法器如何识别空白、空白文本规范或格式化规则扩展成参考源码保证。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElement.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/tree/LanguageElementTypes.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/api/LanguagePlatformApi.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/tree/LexicalTreeIntegration.kt`

当前 ZeroStudio 已有以下相关表达：

1. `LanguageElementType.isWhitespace` 提供元素类型级别的 whitespace 标记；`LeafElementType` 可将其设置为 true，并限制 whitespace/comment/error 三个标志互斥。
2. `ElementCategory.TRIVIA` 与 `TokenChannel.TRIVIA` 提供更宽泛的 trivia/channel 分类；TRIVIA 不等于 whitespace，不能单独识别空白 token。
3. `LexicalTreeIntegration.appendLeafBatch` 将词法 token 转成普通 leaf syntax records，并通过注册表验证元素类型；`PsiElementKinds.kt` 已定义 `PsiWhiteSpace : PsiElement`，但当前 facade 创建路径尚未证明会实例化该 subtype。
4. `PsiElementKinds.kt` 已定义 `PsiWhiteSpace` marker interface，并在 `PsiLanguageElementVisitor` 中定义 `visitWhiteSpace`；但 `SnapshotPsiElement.children` 仍创建通用 `SnapshotPsiElement`，尚未完成 marker subtype 的 facade 映射与 dispatch 接线。
5. 因此，公开 marker 和 visitor callback 已存在，但 element type 标记到 PSI facade subtype 的生产映射仍未完成；不能将 API 声明等同于端到端可用。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | `PsiWhiteSpace extends PsiElement` | `PsiWhiteSpace : PsiElement` | PARTIAL | marker 已定义，但 SnapshotPsiElement 子节点工厂尚未映射为该 subtype。 |
| 2 | 表示 whitespace token | `LanguageElementType.isWhitespace`、`LeafElementType.isWhitespace` | PARTIAL | 注册表可标记类型，但未证明该标记在 PSI facade 上可查询或被稳定保留。 |
| 3 | 继承 PsiElement 的元素树/文本/visitor 契约 | `PsiWhiteSpace`、`PsiLanguageElementVisitor.visitWhiteSpace` | PARTIAL | marker 与 callback 已定义；具体 facade 构造及 accept dispatch 尚未接线。 |
| 4 | whitespace 节点作为语法树元素可被消费者识别 | `LexicalTreeIntegration` 生成普通 leaf records | PARTIAL | 节点可能保留 element type ID，但 PSI facade 只暴露 kind 字符串；没有标准类型到 PSI marker 的映射保证。 |

### 关键语义边界

1. **marker interface 本身没有额外行为**：参考类型的价值是类型身份，不是额外文本转换或编辑操作。ZeroStudio 可继续采用 language-neutral element type 设计，但若要宣称等价，必须提供可被 PSI 消费者稳定识别的 whitespace subtype 或明确记录有意采用 kind/type predicate 替代。
2. **TRIVIA 不等于 whitespace**：注释、空白及其他词法附属 token 都可能被归入 trivia。仅检查 `ElementCategory.TRIVIA` 或 `TokenChannel.TRIVIA` 会误把注释等非空白节点识别为空白。
3. **类型注册标记不等于运行时 PSI 类型**：`LanguageElementType.isWhitespace` 目前停留在 element type registry 层；必须核对 type registry、syntax node、LanguageStructureSnapshot 与 SnapshotPsiElement 的端到端映射，不能仅凭标志字段存在判为完成。
4. **visitor 兼容策略**：若新增 `PsiWhiteSpace`，其 `accept(visitor)` 仍应遵循 PSI visitor 基类默认行为，除非明确增加 whitespace 专用 visitor callback；参考 `PsiWhiteSpace.java` 本身没有声明专用 accept 实现或回调。
5. **文本语义不应被过度规定**：参考源码只称其为 whitespace token，没有限定只包含空格/Tab，也没有声明换行归一化、Unicode whitespace 集合或文本内容必须非空；这些应由语言 lexer/token definition 决定。

### 本文件完成条件

- [ ] 决定 ZeroStudio 对 whitespace 的公开 PSI 契约：新增 `PsiWhiteSpace : PsiElement`，或正式定义稳定的 `isWhitespace`/element-type predicate 替代方案。
- [ ] 建立 `LanguageElementType.isWhitespace` 到 syntax record、structure snapshot、PSI facade 的端到端类型映射，确保不会因 facade 重建丢失。
- [ ] 若采用 marker subtype，提供统一 facade factory，使 whitespace token 创建为 `PsiWhiteSpace`，并保留原始 ElementId、range、snapshot identity 与 text 读取行为。
- [ ] 明确 whitespace 与 comment/其他 trivia 的区分规则；不得将 TRIVIA channel 直接视为 whitespace。
- [ ] 确保 whitespace 节点参与 children、range、text、findElementAt 与 visitor 遍历，不被结构分页或词法整合静默丢弃。
- [ ] 增加测试覆盖空格、Tab、换行、连续空白、空白与注释相邻、跨分页边界及不同 frontend element type 的映射。
- [ ] 只有生产映射、公开 API、实际 parser/lexer 接线及测试均具备证据后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 的 element type registry 已能标记 whitespace，但尚无从词法/语法类型到 PSI whitespace 专门类型或等价稳定查询 API 的完整生产接线；`TRIVIA` 分类不能替代 whitespace 身份。


## 3.14 ReferenceRange.java 逐 API 审计（第十四个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/ReferenceRange.java`

### 参考源码公开契约

`ReferenceRange` 是 final utility class，构造器 private，公开 5 个静态方法：

1. `getRanges(PsiReference)`：普通引用返回单元素列表 `[ref.getRangeInElement()]`；若实现 `MultiRangeReference`，直接返回其 `getRanges()`。
2. `getAbsoluteRanges(PsiReference)`：将每个相对引用范围按引用元素的 `getTextRange().getStartOffset()` 向右平移，得到文件坐标范围；保持原列表顺序。
3. `getRange(PsiReference)`：普通引用返回 `getRangeInElement()`；多范围引用返回首个范围起点到最后一个范围终点的包络范围，并非多个范围的精确并集。
4. `containsOffsetInElement(PsiReference, int)`：普通引用检查单范围；多范围引用逐个检查，任意一个范围包含 offset 即 true。
5. `containsRangeInElement(PsiReference, TextRange)`：普通引用检查单范围包含关系；多范围引用要求传入范围完整落在某一个成员范围内，不会把跨多个成员范围的范围视为包含。

配套 `MultiRangeReference` 仅扩展 `PsiReference` 并提供 `List<TextRange> getRanges()`。本参考实现的 `getRange` 对多范围列表直接访问首尾元素，因此调用方必须保证列表非空；参考源码没有在工具类内校验排序、重叠、范围边界或列表不可变性。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiReference.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElement.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/api/LanguagePlatformApi.kt`

当前实现除 `PsiReference.rangeInElement: TextRange` 外，已定义 `PsiMultiRangeReference`、不可变有序的 `PsiReferenceRangeSet` 和 `PsiReferenceOffsetMap`。这些类型可表达离散 UTF-8 byte ranges，并在拼接偏移与源偏移之间映射；尚未发现覆盖参考 `ReferenceRange` 全部静态工具语义的统一工具类。

`PsiReference.kt` 还提供 resolve、canonicalText、isSoft、variants、poly-variant resolve 等能力，但这些不构成多范围范围运算。现有 `TextRange` 使用 UTF-8 byteOffset 坐标（项目文档/模型约定），与参考 IntelliJ `TextRange` 的整数文本偏移不能直接按数值互换；若实现兼容工具，必须明确坐标单位并通过元素范围起点平移，不能混用 UTF-16 字符偏移和 UTF-8 字节偏移。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | 普通引用 ranges 返回单元素列表 | `PsiReference.rangeInElement` | PARTIAL | 数据字段存在，但没有统一 `getRanges` 工具返回不可变单元素列表。 |
| 2 | MultiRangeReference 支持多个离散范围 | `PsiMultiRangeReference.rangesInElement` | PARTIAL | 多范围接口已存在；仍需验证引用实现接线、范围相对宿主元素的边界及完整调用方覆盖。 |
| 3 | absolute ranges 将相对范围平移到文件坐标 | 有元素 `range` 与相对引用范围 | PARTIAL | 无工具函数；需验证相对范围和元素范围的坐标单位/边界。 |
| 4 | getRange 返回首尾范围的包络范围 | `PsiReferenceRangeSet.startOffset/endOffset` | PARTIAL | 可取得范围集合首尾边界；尚无接受任意 `PsiReference` 并自动选择普通/多范围的统一 facade。 |
| 5 | offset 命中任意成员范围 | `PsiReferenceOffsetMap` | PARTIAL | 已提供拼接偏移到源偏移映射；尚未提供与参考工具同签名的 offset containment helper。 |
| 6 | 输入范围须完整包含于某一个成员范围 | `PsiReferenceRangeSet.ranges` | PARTIAL | 范围集合可供调用方逐成员判断，但尚无统一的 containsRangeInElement helper。 |
| 7 | 空多范围列表行为 | 参考 `getRange` 会访问首尾元素 | N/A | 参考工具不提供空列表容错；ZeroStudio 若新增 API 应显式拒绝空集合或定义安全行为，避免隐式崩溃。 |
| 8 | ranges 顺序及绝对平移保持一致 | `PsiReferenceRangeSet` 保留输入顺序并校验非空、非重叠 | PARTIAL | 集合顺序约束已定义；引用元素起点平移到文件绝对范围的 helper 尚未实现。 |
| 9 | offset/range 坐标单位 | ZeroStudio `TextRange` 采用 UTF-8 byteOffset | ✗ | IntelliJ 参考签名为 int 文本偏移；需提供清晰的字节坐标版本或显式转换层，不能静默等同。 |

### 关键语义边界

1. **包络范围不是精确引用范围集合**：对 `[1, 3), [5, 8)`，`getRange` 返回 `[1, 8)`，其中间隔 `[3, 5)` 并不因此成为引用内容。诊断/高亮等精确用途应使用 `getRanges`。
2. **containsRange 是单成员包含**：输入范围跨越两个离散范围，即使落在包络范围内，也必须返回 false。
3. **绝对范围偏移基于宿主元素起点**：偏移来源是引用元素的 text range 起点，而不是父节点起点、文件版本偏移或引用文本自身长度。
4. **坐标模型不可混用**：ZeroStudio 的 UTF-8 byteOffset 与 IntelliJ 的 TextRange 字符偏移语义不同。兼容层应保留单位类型或执行受校验转换；不能把 Long byte offset 直接 cast 为 Int。
5. **输入验证需有意设计**：参考工具没有验证多范围非空、顺序、重叠及是否位于宿主元素内。ZeroStudio 新 API 可以加强验证，但必须将其记录为 ZeroStudio 额外约束，不应误称参考契约原有要求。

### 本文件完成条件

- [ ] 决定是否提供 `MultiRangeReference`；若提供，定义非空/空集合规则、稳定顺序、重叠范围及不可变性要求。
- [ ] 提供与坐标模型匹配的 ranges 工具：普通引用单范围包装、多范围读取、绝对范围平移、包络范围、offset 命中和单成员范围包含判断。
- [ ] 明确 `TextRange` 的 UTF-8 byteOffset 语义，禁止与 IntelliJ UTF-16/字符偏移静默混用；必要时提供显式 mapper。
- [ ] 对绝对范围计算执行溢出、负值、宿主元素边界和 snapshot identity 校验。
- [ ] 测试普通引用、多离散范围、分隔符间隙、首尾包络、offset 边界、跨成员 containsRange、空列表和乱序/重叠输入。
- [ ] 将工具 API 接入真实 reference provider/consumer 调用链，不能只增加未使用的数据接口。
- [ ] 只有 API、真实调用链和测试均具备证据后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 目前只具备单范围 `PsiReference.rangeInElement`；没有多范围引用与对应范围运算工具。并且坐标单位与 IntelliJ 参考 API 不同，不能将单范围字段直接视为完整兼容。


## 3.15 ResolveResult.java 逐 API 审计（第十五个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/ResolveResult.java`

### 参考源码公开契约

`ResolveResult` 是表示 `PsiPolyVariantReference` 解析结果的接口。源码直接声明：

1. `ResolveResult[] EMPTY_ARRAY`：可复用的空结果数组，用于避免重复分配。
2. `@Nullable PsiElement getElement()`：返回解析目标；允许无目标。
3. `boolean isValidResult()`：表示本次解析是否遇到问题、结果是否有效。

该接口本身没有声明构造器、默认实现、集合语义、缓存/生命周期或线程安全保证。其 Javadoc 将 `PsiElementResolveResult` 列为关联实现。注意：`getElement() == null` 与 `isValidResult() == false` 是接口允许表达的组合；接口没有声明两者必须互相蕴含。

### 关联参考实现边界

本次为理解接口的实际使用语义，同时读取了 `PsiElementResolveResult.java` 与 `EmptyResolveResult.java`，但它们仍是独立参考文件，不计入本节的逐文件完成数量。

- `PsiElementResolveResult` 保存非空 `PsiElement` 和 `validResult`；单参数构造器默认 valid=true，双参数构造器允许显式 false。
- 该实现的 `equals/hashCode` 只基于 element，不将 validResult 纳入相等性。
- `createResults(Collection)` 和 varargs 工厂对 null/empty 输入返回 `ResolveResult.EMPTY_ARRAY`；非空输入逐项包装为 `PsiElementResolveResult`。
- `EmptyResolveResult` 是 final singleton，`INSTANCE` 的 element 为 null、valid 为 false。
- 上述行为属于关联实现的源码事实，不能反向扩大为 `ResolveResult` 接口本身的强制契约。尤其 varargs 工厂的参数注解与内部包装行为应在独立审计 `PsiElementResolveResult.java` 时继续逐项核对。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiReference.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiResolution.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiReferenceProviders.kt`

当前 `PsiReference.kt` 声明：

```kotlin
interface PsiResolveResult {
  val element: PsiElement?
  val isValid: Boolean
}
```

以及 `SnapshotPsiResolveResult(element, isValid)` 数据类。它与参考接口有两个直接对应属性：nullable element 与有效性标志；并且通过 init 约束 `isValid == true` 时 element 必须非 null。该约束比参考接口声明更严格，属于 ZeroStudio 自身约束，不能描述为参考接口要求。

现有差异/未证实项：

1. 名称和访问方式不同：`PsiResolveResult.element/isValid` 对应参考 `ResolveResult.getElement()/isValidResult()`，但没有 Java 风格兼容方法或显式适配层。
2. 没有发现可复用的空结果数组/空结果常量。
3. 没有发现等价的空结果 singleton（null element + invalid）。
4. 没有发现统一的 collection/varargs 批量包装工厂。
5. `immutableResolveResults` 仅将已有结果集合复制并包装为只读 List；它不是 `createResults`，不会把 `PsiElement` 集合逐项转换成结果对象。
6. `PsiPolyVariantReference.multiResolve()` 返回 `List<PsiResolveResult>`，而不是参考接口所处 Java API 的结果数组。集合形态本身可以是 ZeroStudio 的有意设计，但需要明确兼容适配边界。
7. `SnapshotPsiResolveResult` 默认有效性由 `element?.isValid == true` 推导；参考接口没有规定默认值。其 data class 相等性包含 element 和 isValid 两字段，不能等同于关联参考实现 `PsiElementResolveResult` 的 element-only equality。

`PsiResolution.kt` 中的 `PsiResolveOutcome` 和 `PsiResolveHelper` 是 resolver/outcome 层，不会自动补齐 ResolveResult 的空值对象、工厂、数组常量或相等性语义。`PsiReferenceProviders.kt` 负责 reference provider 注册，也不是 resolve-result 实现。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | ResolveResult 结果接口 | `PsiResolveResult` | PARTIAL | 语义接近，但名称/访问器不同且没有显式兼容适配。 |
| 2 | nullable resolve element | `element: PsiElement?` | ✓ API 对应 | 允许无目标，与参考 nullable 契约一致。 |
| 3 | validity flag | `isValid: Boolean` | PARTIAL | 对应概念存在；valid=true 时强制 element 非空，是 ZeroStudio 额外约束。 |
| 4 | 可复用 EMPTY_ARRAY | 未发现 | ✗ | 没有空数组常量；当前多解析 API 使用 List。 |
| 5 | empty invalid singleton | 未发现 | ✗ | 没有 `EmptyResolveResult.INSTANCE` 等价对象。 |
| 6 | 结果对象的构造/默认语义 | `SnapshotPsiResolveResult` | PARTIAL | 默认值由 element validity 推导；参考接口自身没有规定默认构造语义。 |
| 7 | 结果集合批量创建 | `immutableResolveResults` | ✗ | 只复制已有结果，不提供 PsiElement 集合/varargs 到结果对象的包装工厂。 |
| 8 | 多解析结果承载 | `multiResolve(): List<PsiResolveResult>` | PARTIAL | 支持多结果列表，但没有参考 Java 数组形态或适配层。 |
| 9 | 相等性语义 | data class 默认相等性 | ✗ | 包含 validity；参考 `PsiElementResolveResult` 关联实现只按 element 比较。该项是关联实现差异，不是 ResolveResult 接口本身要求。 |

### 关键语义边界

1. **接口契约与实现契约分开计数**：`ResolveResult` 只声明空数组常量、nullable element getter 和 validity getter。element-only equality、工厂和 singleton 来自关联实现类，不能误记成接口强制要求。
2. **空目标与无效结果不是同一概念**：接口允许 nullable element；ZeroStudio 当前又限制 valid=true 必须有 element。应明确 unresolved、invalidated、ambiguous/no-target 等状态是否需要不同表示，不能让 null 单独承载所有失败原因。
3. **有效性与快照一致性**：ZeroStudio 结果绑定 snapshot PSI element 的有效性。后续实现需要定义结果产生后 snapshot 失效时，`isValid` 是创建时快照值还是动态检查；当前 data class 默认值在构造时求值，显式传入的值也不会自动刷新。
4. **空结果复用与集合 API**：参考提供 EMPTY_ARRAY 是分配优化。ZeroStudio 使用 List 是可接受的架构差异候选，但应明确空列表是否共享、是否不可变，以及 Java/插件边界是否需要数组适配。
5. **批量工厂的输入约束**：参考 `PsiElementResolveResult.createResults` 对 null/empty collection 返回 EMPTY_ARRAY；该工厂属于另一个参考文件，后续审计时应独立验证其 nullability、元素有效性和异常行为。

### 本文件完成条件

- [ ] 明确 `PsiResolveResult` 与参考 `ResolveResult` 的映射策略：保留 Kotlin idiomatic API，或增加明确的兼容 adapter。
- [ ] 定义无目标、无效、失效快照及 unresolved 结果的状态模型，说明 valid 与 element nullable 的约束。
- [ ] 定义 resolve result 的时间语义：validity 是创建时状态还是基于 snapshot/document revision 动态验证。
- [ ] 决定是否提供共享空结果常量/empty singleton；若使用 List 替代数组，记录其分配与不可变性契约。
- [ ] 为 PSI element 集合提供受校验的批量结果包装 API（若需要兼容参考工厂），并保持输入顺序。
- [ ] 明确 data class equality/hashCode 是否有意包含 validity；若需要参考实现兼容，增加专用结果类并测试 element-only equality。
- [ ] 增加 null element、invalid element、valid-with-null、empty list、重复目标、快照失效和集合不可变性测试。
- [ ] 将结果有效性与实际 resolver/multiResolve 消费链连接，验证调用方不会把 invalid/null result 当成成功目标。
- [ ] 只有生产 API、调用链与测试均通过后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 已有 nullable element 与 validity 两个核心字段，但缺少空结果常量/对象、批量包装工厂及显式兼容映射；并且快照有效性与参考接口的时间语义尚未完成定义。


## 3.16 PsiElementResolveResult.java 逐 API 审计（第十六个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/PsiElementResolveResult.java`

### 参考源码公开契约

该类是 `ResolveResult` 的普通单目标实现，公开行为如下：

1. **构造器**：
   - `PsiElementResolveResult(@NotNull PsiElement element)`：目标元素非空，默认 `validResult=true`。
   - `PsiElementResolveResult(@NotNull PsiElement element, boolean validResult)`：目标元素非空，有效性由调用方指定。
2. **访问器**：
   - `getElement()` 返回构造时保存的非空元素。
   - `isValidResult()` 返回构造时保存的布尔值；即使元素非空，也允许显式标记为 false。
3. **相等性**：
   - 仅同一运行时类的对象参与结构比较。
   - 两个结果只比较 `myElement.equals(...)`，不比较 `myValidResult`。
   - `hashCode()` 只使用元素 hashCode，必须与上述相等性保持一致。
4. **字符串表示**：
   - 输出结果实现类名提示、元素运行时类；若目标实现 `PsiNamedElement`，追加 name，否则追加 element text。
   - 该方法会调用元素的 name/text 访问器；参考源码没有在此处捕获元素访问异常。
5. **Collection 工厂**：
   - `createResults(Collection<? extends PsiElement>)` 对 null 或空集合返回继承自 `ResolveResult.EMPTY_ARRAY` 的共享空数组。
   - 非空集合按迭代顺序逐个包装为默认有效的 `PsiElementResolveResult`。
   - 数组长度预先取 `elements.size()`，并按迭代结果依次写入；源码没有额外处理遍历期间集合大小变化或迭代异常。
6. **varargs 工厂**：
   - null 或空 varargs 数组返回共享空数组。
   - 非空数组按索引顺序逐项包装为默认有效结果。
   - 源码没有显式过滤 null 元素；构造器参数声明为 `@NotNull`，因此调用方必须提供非 null 元素。若绕过注解传入 null，后续行为不属于受支持契约。
7. **可变性**：
   - 每次非空工厂调用创建新的结果数组和每个元素对应的结果对象；空结果使用共享 `EMPTY_ARRAY`。
   - 类没有声明数组防御性包装；调用方可以修改返回数组槽位，但不会改变已创建结果对象内部的 final 字段。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiReference.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiResolution.kt`

当前实现：

- `SnapshotPsiResolveResult(element: PsiElement?, isValid: Boolean = element?.isValid == true)` 是 data class。
- init 只约束 `isValid == true` 时 `element != null`；允许 `element != null && isValid == false`，但也允许 `element == null && isValid == false`。
- `immutableResolveResults(values)` 复制已有 `PsiResolveResult` 集合并包装为不可修改 List；不会将 `PsiElement` 集合映射成结果对象。
- `PsiPolyVariantReference.multiResolve()` 返回 `List<PsiResolveResult>`，其默认 `resolve()` 选择第一个 valid 结果的 element。
- `PsiResolveOutcome` 在 `PsiResolution.kt` 中承载结果列表和 `isComplete`，但没有提供 element 集合工厂。

逐项差异：

1. **目标非空契约不同**：参考实现始终要求 element 非空；ZeroStudio 的通用 `PsiResolveResult` 允许 null，代表更宽的状态域。若保留该设计，应增加专门的 non-null 单目标结果类型，而不是将 SnapshotPsiResolveResult 直接宣称为完全等价。
2. **默认有效性不同**：参考单参数构造器恒定 valid=true；ZeroStudio 默认从 `element.isValid` 读取一次。无效元素会自动产生 invalid result，且有效性不会因后续快照变化而自动重算。
3. **显式无效结果**：参考双参数构造器允许非空 element + false；ZeroStudio 同样允许此组合。
4. **equals/hashCode 不同**：参考只按 element 比较且限定相同运行时类；Kotlin data class 同时按 element 和 isValid 比较，并自动生成对应 hashCode。
5. **toString 不同**：参考优先使用 PsiNamedElement.name，否则使用 element.text；ZeroStudio data class 默认字符串会打印字段结构，不提供相同的命名元素展示策略。
6. **批量工厂缺失**：没有从 Collection/PsiElement varargs 生成结果对象的工厂；`immutableResolveResults` 不是等价实现。
7. **返回容器不同**：参考返回可变数组，ZeroStudio 解析链返回 List；不可变 List 是更严格的容器策略，但不是 API 形态等价。
8. **空数组共享语义缺失**：未发现与 `ResolveResult.EMPTY_ARRAY` 对应的共享空数组；如决定继续采用 List，应明确共享空列表/无分配策略和 Java 边界 adapter。
9. **null 输入边界**：参考工厂允许 null 的 collection/varargs 容器本身，但不支持 null 元素。Kotlin 工厂若实现，必须区分“容器参数可空”和“容器内元素非空”，不能把 null 元素静默转成 null target result。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | 非空目标构造器 | `SnapshotPsiResolveResult.element?` | PARTIAL | 通用结果允许 null；缺少专门 non-null 单目标结果。 |
| 2 | 单参数默认 valid=true | 默认值为 `element?.isValid == true` | ✗ | 默认规则不同且是构造时取值。 |
| 3 | 双参数显式有效性 | `isValid` 参数 | PARTIAL | 非空元素+false 可表达；但同时允许 null+false。 |
| 4 | 非空 element getter | nullable element | ✗ | 类型契约不同。 |
| 5 | isValidResult getter | `isValid` 属性 | PARTIAL | 概念对应，方法名/Java 兼容入口不同。 |
| 6 | element-only equals | data class equals | ✗ | data class 将 isValid 纳入比较。 |
| 7 | element-only hashCode | data class hashCode | ✗ | 与参考哈希语义不同。 |
| 8 | named element-aware toString | data class toString | ✗ | 没有参考展示规则。 |
| 9 | nullable Collection 工厂 | 未发现 | ✗ | 缺少 null/empty 返回空结果及逐项包装。 |
| 10 | nullable varargs 工厂 | 未发现 | ✗ | 缺少数组输入工厂及顺序保持语义。 |
| 11 | 空数组共享 | 未发现 | ✗ | 没有共享 EMPTY_ARRAY 等价物。 |
| 12 | 非空工厂返回独立可变数组 | 使用 List | ✗ | 容器 API 与可变性不同；是否需要兼容 adapter 尚未决定。 |
| 13 | 工厂元素顺序 | immutable copy 保持已有结果顺序 | PARTIAL | 已有结果复制顺序稳定，但没有 PsiElement 到 result 的工厂。 |

### 关键语义边界

1. **ResolveResult 与 PsiElementResolveResult 分工**：前者允许 nullable element；后者是非空单目标实现。ZeroStudio 可保留通用 nullable 接口，同时新增 non-null implementation，以免把“无目标结果”和“目标元素结果”混为一类。
2. **validity 不应被误当作元素存在性**：参考实现明确允许非空 element + invalid；invalid 表示解析过程/结果存在问题，不等于没有候选元素。
3. **相等性不代表有效性相等**：参考类中同一 element 的 valid/invalid 两个结果相等。该设计可能影响集合去重与缓存 key；若 ZeroStudio 有意采用 data class 的全字段相等，必须记录为有意差异，并确保缓存不会误用。
4. **工厂输入的 null 语义**：null collection/varargs 表示空结果；集合内部 null element 不在受支持契约内。不能把两种 null 语义混用。
5. **容器差异是 API 边界差异**：List 可以更适合 Kotlin 内部 API，但若要提供 Java/插件兼容层，需明确数组复制、共享空数组和可变性规则。
6. **toString 是诊断 API 的可观察行为**：若 ZeroStudio 不承诺相同文本格式，可标记为有意差异；但日志应避免读取失效 PSI 导致诊断路径二次失败。

### 本文件完成条件

- [ ] 决定是否新增非空目标结果类型，保留 nullable `PsiResolveResult` 作为更宽的解析状态接口。
- [ ] 明确默认 validity 是固定值、构造时快照值还是动态检查；禁止把构造时求值描述成动态有效性。
- [ ] 决定是否兼容参考 element-only equals/hashCode；若不兼容，记录为明确架构差异并测试缓存/去重调用方。
- [ ] 实现或正式排除 named-element-aware toString 兼容行为，确保失效 PSI 诊断安全。
- [ ] 提供从 nullable Collection 与 nullable varargs 容器创建结果的工厂；拒绝/约束集合内 null 元素并保持输入顺序。
- [ ] 明确 List 与数组的边界；如需 Java 兼容，提供共享空数组和非空数组创建 adapter。
- [ ] 测试同 element 不同 validity 的 equals/hashCode、null/empty 集合、null varargs、重复元素、顺序、无效 PSI 与不可变性。
- [ ] 将工厂与真实 resolver/multiResolve 生产调用链接通，并验证候选结果的 validity 消费策略。
- [ ] 只有生产实现、测试与真实调用链证据齐备后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 目前只有 nullable data-class 结果对象及已有结果列表的 defensive copy；没有参考类的非空单目标实现、相等性/诊断语义或 element 集合批量工厂。


## 3.17 EmptyResolveResult.java 逐 API 审计（第十七个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/EmptyResolveResult.java`

### 参考源码公开契约

参考类是 `final`，实现 `ResolveResult`，只提供一个全局单例：

- `public static final ResolveResult INSTANCE`：唯一公开实例，外部通过接口类型访问。
- 构造器为 private，调用方不能创建额外实例。
- `getElement()` 恒返回 null。
- `isValidResult()` 恒返回 false。

它表达的是“没有解析目标且结果无效”的固定状态。源码没有额外错误原因、诊断消息、解析上下文或生命周期字段。由于实例不可变且无状态，所有调用共享同一对象。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiReference.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiResolution.kt`

当前 `PsiResolveResult` 允许 nullable element；`SnapshotPsiResolveResult(null, false)` 可以表达与参考 singleton 相同的字段组合，但它是可重复构造的数据类对象，不是共享单例。没有发现专用 `EmptyPsiResolveResult`、`EMPTY` 或同等公开常量。

`SnapshotPsiResolveResult` 的 init 只禁止 valid=true 且 element=null，因此 null/false 组合有效。其 data class 相等性基于两个字段；同样字段的实例相等，但不保证对象身份相同。没有证据表明 resolver 统一返回共享实例，亦没有证据表明空解析结果在真实调用链中被规范化。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | ResolveResult 实现 | `SnapshotPsiResolveResult : PsiResolveResult` | PARTIAL | 可表达字段组合，但并非专用空结果类型。 |
| 2 | element 恒为 null | 可构造 `SnapshotPsiResolveResult(null, false)` | PARTIAL | 可表达但没有固定不变量的专用对象。 |
| 3 | validity 恒为 false | 可传入 false | PARTIAL | 调用方仍可构造其他状态；没有类型级固定保证。 |
| 4 | public static INSTANCE 单例 | 未发现 | ✗ | 没有共享、不可变、全局空结果实例。 |
| 5 | private constructor | data class 公共构造 | ✗ | 可由任意调用方重复构造。 |
| 6 | 无状态、稳定身份 | data class value equality | PARTIAL | 值相等不等于单例身份；调用链没有规范化证据。 |

### 关键语义边界

1. **空结果与无效目标结果**：参考 singleton 明确代表 null target + invalid。它不应被用来表达“存在目标但解析过程无效”；后者由 `PsiElementResolveResult(element, false)` 表达。
2. **单例是对象身份契约**：仅仅提供相同字段的 data class 值不能满足 `INSTANCE` 的稳定引用身份；若调用方可能使用 referential equality 或依赖分配稳定性，需要真正的 object singleton。
3. **Kotlin 设计可以保持 idiomatic**：可采用 `data object EmptyPsiResolveResult`（需核对项目 Kotlin 版本与 Java 互操作要求），或普通 `object` 实现 `PsiResolveResult`，并通过显式 adapter 暴露 Java static INSTANCE；不能仅凭可构造 null/false 组合判为完成。
4. **空结果列表与空结果对象不同**：共享 empty list/array 表示没有候选项；`EmptyResolveResult.INSTANCE` 是一个具体的无目标无效结果对象。二者不能混为同一 API。
5. **动态有效性不适用于空 singleton**：该对象的 element 和 validity 恒定，不依赖 document snapshot；无需通过 PSI validity 查询更新。

### 本文件完成条件

- [ ] 决定是否增加专用 `EmptyPsiResolveResult` singleton，并明确 Kotlin/Java 静态访问方式。
- [ ] 保证 singleton 的 element 恒为 null、valid 恒为 false，且不持有 document/snapshot/PSI 引用。
- [ ] 将 resolver 的“无候选/无目标”结果规范化到 singleton（若采用该语义），同时保留“非空目标但无效”的独立表达。
- [ ] 明确 empty result object 与 empty result collection 的不同用途。
- [ ] 增加单例身份、固定字段、跨解析调用复用及 poly-variant 消费行为测试。
- [ ] 只有公开 API、resolver 接线和测试齐备后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 的 nullable data class 可以表示 null/false，但没有不可构造的专用 singleton，也没有 resolver 统一复用该状态的证据。


## 3.18 ResolveState.java 逐 API 审计（第十八个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/ResolveState.java`

### 参考源码公开契约

参考类提供四个核心入口：

1. `ResolveState.initial()`：返回静态共享的初始状态对象。初始状态没有存储条目。
2. `put(Key<T> key, T value)`：返回一个包含/覆盖指定键值的新状态。调用不会原地修改接收者；key 必须非 null，value 可以为 null。
3. `putAll(ResolveState state)`：返回合并后的状态。参考实现按右侧状态优先的方式合并非 null 值；对缺失键保留左侧状态。具体实现针对初始、单键、双键和多键状态分别优化。
4. `get(Key<T> key)`：按 Key 相等性查找值。未找到或查到的值为 null 时，如果 key 是 `KeyWithDefaultValue`，返回其默认值；否则返回 null。

### 内部状态与边界语义

- 初始状态是单例；第一次 put 创建单键状态。
- 单键状态保存一个 Key/value 字段；put 相同 Key 返回新的单键状态，put 不同 Key 转为双键状态。
- 双键状态以两个字段保存值；put 已有 Key 会替换对应值，put 新 Key 转为多键状态。
- 多键状态使用 `HashMap<Key<?>, Object>` 保存条目；put 和 putAll 创建新的多键状态并复制已有内容。
- 对外 API 没有暴露可变 Map；调用方通过 put/putAll 获取新状态。
- Key 使用其 equals/hashCode 语义进行匹配，不是 String 名称匹配。
- null 值与缺失值在 get 结果上不可区分；KeyWithDefaultValue 的默认值也会在显式存储 null 时生效。
- putAll 的合并分支存在对 null 值的特殊处理：它不能被简单概括为无条件覆盖所有键。审计与后续兼容实现应通过差异测试固定其行为，尤其覆盖显式 null 和默认值 Key。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiResolution.kt`

当前实现为：

```kotlin
class PsiResolveState(values: Map<String, Any?> = emptyMap()) {
  private val data = Collections.unmodifiableMap(LinkedHashMap(values))
  operator fun get(key: String): Any? = data[key]
  fun with(key: String, value: Any?): PsiResolveState =
    PsiResolveState(LinkedHashMap(data).apply { put(key, value) })
  fun asMap(): Map<String, Any?> = data
}
```

它具备不可变映射快照、String key 查询、with 更新和只读 Map 暴露；但当前没有 Key 类型系统、KeyWithDefaultValue、initial 单例、putAll 合并 API，也没有参考实现的专用状态存储路径。该类目前是 ZeroStudio 自有 resolver processor state，不能直接宣称为 ResolveState 的完整替代。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | initial() 共享初始状态 | 默认构造使用 emptyMap | PARTIAL | 内容可为空，但没有明确共享初始状态入口/身份契约。 |
| 2 | Key<T> 类型化键 | String key | ✗ | 缺少类型安全 Key 抽象及 Key equality 语义。 |
| 3 | put(Key<T>, T) 返回新状态 | with(String, Any?) | PARTIAL | 有不可变更新概念，但签名、键类型及 API 名称不同。 |
| 4 | put 覆盖已有 Key | LinkedHashMap.put | PARTIAL | String key 下可覆盖；没有 Key<T> 类型约束及参考内部状态语义。 |
| 5 | putAll(ResolveState) | 未发现 | ✗ | 没有状态合并入口和冲突优先级契约。 |
| 6 | get(Key<T>) 泛型读取 | operator get(String) | ✗ | 返回 Any?，调用方需要自行转换。 |
| 7 | KeyWithDefaultValue 默认值 | 未发现 | ✗ | 缺少类型化默认值 Key 和 null/缺失回退规则。 |
| 8 | null value 读取语义 | Map<String, Any?> | PARTIAL | Map 可存 null，但未实现参考的默认值回退语义。 |
| 9 | 状态更新不修改原状态 | with 创建新对象 | ✓ API 对应 | 已有不可变更新行为；仍需测试深层值对象不被复制的浅不可变边界。 |
| 10 | 初始/单键/双键/多键状态优化 | 单一 LinkedHashMap | ✗ | 没有参考实现的分层存储策略；是否需要复刻需基准测试决定。 |
| 11 | 以 Key equals/hashCode 匹配 | String Map key | PARTIAL | String 自身有值相等语义，但缺少可自定义 Key 对象。 |
| 12 | 只读状态数据暴露 | asMap() 返回 unmodifiableMap | ✓ API 对应 | 外层 Map 不可修改；其中 Any? 值对象不保证深不可变。 |

### 关键语义边界

1. **解析状态不是通用字符串字典**：Key<T> 将键身份与值类型关联，降低不同解析阶段共享状态时的类型误用。若 ZeroStudio 保留 String key，必须将其记录为有意的简化设计，并提供 typed adapter 或明确限制。
2. **putAll 冲突语义必须精确**：不能直接使用普通 Map.putAll 就宣称等价。应覆盖左/右均有值、右侧缺失、右侧显式 null、KeyWithDefaultValue 以及重复 Key 等场景。
3. **null 与缺失值的区分**：参考 get 对两者都可能回退默认值；若业务需要区分显式 null 与未设置，应增加独立 contains/entry 状态，而不能假设参考 API 已提供这种区分。
4. **持久化结构与 API 语义分开**：参考用 1/2/Many 状态减少小规模解析状态的 Map 分配，但 ZeroStudio 不应仅为源码形状复刻而引入复杂度。应以实际 resolver 热路径基准和分配分析决定内部实现。
5. **浅不可变性**：参考状态对象不暴露可变容器，但 value 本身不保证不可变；ZeroStudio 的 unmodifiableMap 也只保证外层映射不可变。

### 本文件完成条件

- [ ] 决定保留 String-key processor state，还是引入通用 `PsiResolveKey<T>` 类型化 Key。
- [ ] 若引入 typed Key，定义 Key equality/hashCode、默认值 Key 和 Java/Kotlin 互操作方式。
- [ ] 定义 initial 状态共享策略以及 put/putAll 是否始终返回新状态。
- [ ] 逐项定义 putAll 的冲突优先级，尤其覆盖 null 值与默认值 Key；不得用未经验证的 Map.putAll 替代。
- [ ] 明确 get 对缺失、显式 null 和默认值的处理规则。
- [ ] 为初始、单键、双键、多键、覆盖、合并、默认值、null 值和不同 Key 类型添加单元测试。
- [ ] 在 resolver processor 执行链中接入并验证状态传递，不只停留在独立数据结构。
- [ ] 对小规模和多键状态执行分配/吞吐基准，再决定是否采用专用 1/2/Many 存储。
- [ ] 只有 API、语义测试、真实调用链和性能证据齐备后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 已有不可变 String-key processor state，但没有 ResolveState 的 typed Key、默认值 Key 或 putAll 合并语义；当前只能认定为概念层部分映射。


## 3.19 ResolvingHint.java 逐 API 审计（第十九个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/ResolvingHint.java`

### 参考源码公开契约

参考文件声明一个独立接口：

```java
public interface ResolvingHint {
  boolean canResolveTo(@NotNull Class<? extends PsiElement> elementClass);
}
```

其语义是：reference 可以实现该接口，针对给定的 PSI 元素运行时类型回答“是否可能解析到该类型”。参数是非 null 的 `Class<? extends PsiElement>`，返回值是布尔值。参考源码注释明确将其定位为 Java method searcher 性能 workaround：在搜索器尚未完全遵循 `PsiReference.isReferenceTo(PsiElement)` 契约时，提前过滤不可能的目标类型；注释同时说明该 workaround 未来可能移除。

该接口本身不执行 resolve，不返回候选，不承诺目标一定可解析，也不替代 `isReferenceTo` 的最终语义判断。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiReference.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiResolution.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiSmartPointers.kt`

当前 `PsiReference` 提供 `resolve()`、`isReferenceTo(target)` 和 completion `variants()`；`PsiPolyVariantReference` 提供 `multiResolve()` 并按 valid result 检查目标。未发现 reference 目标类型预筛选接口，也没有 `canResolveTo(Class)`、KClass 等价入口或类型提示被搜索器消费的调用链。

`PsiResolveState` 是 processor 上下文，不是目标类型提示；`PsiElementAnchorResolver` 和 smart pointer 负责按稳定锚点重绑定元素，也不提供 reference 的候选目标类型约束。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | 独立 ResolvingHint 接口 | 未发现 | ✗ | 没有目标类型提示接口。 |
| 2 | canResolveTo 方法 | 未发现 | ✗ | PsiReference 没有该方法或扩展契约。 |
| 3 | 参数为 PsiElement 子类 Class | 未发现 | ✗ | 没有 Class/KClass 类型参数入口。 |
| 4 | 返回 Boolean | 未发现 | ✗ | 没有类型可解析性判断。 |
| 5 | 可由 PsiReference 实现 | PsiReference 无该父接口 | ✗ | Reference 实现无法声明类型提示能力。 |
| 6 | 仅作候选类型预筛选，不替代 resolve/isReferenceTo | 现有 resolve/isReferenceTo | PARTIAL | 最终解析/引用判断存在，但没有提示与最终判断的分层契约。 |
| 7 | 搜索器消费提示以减少不必要查询 | 未发现消费点 | ✗ | 没有搜索器接线或性能证据。 |

### 关键语义边界

1. **提示不是解析结果**：`canResolveTo` 返回 false 只表示该 reference 不可能指向该类目标；返回 true 也不证明实际存在目标，调用方仍必须执行 resolve 或 isReferenceTo。
2. **优化接口不应成为正确性依赖**：参考注释将它描述为 workaround。ZeroStudio 若新增此能力，搜索器必须在 hint 缺失时回退正常语义路径，且 hint 不能过滤掉真实可解析目标。
3. **类型边界必须清晰**：参数应限定为 PSI element 类型，而不是任意 JVM Class；Kotlin API 可考虑 KClass 与 Java Class adapter，但要避免类型擦除或错误 cast。
4. **性能收益需要证据**：该接口的价值是减少昂贵的候选搜索。只有搜索器真实消费，并通过基准证明减少工作量且不改变结果集合，才能认定完成。
5. **不要把 completion variants 当作 hint**：completion 候选是实际展示数据；ResolvingHint 是目标类型可达性预判，两者语义不同。

### 本文件完成条件

- [ ] 决定是否保留这一历史性能 workaround，或在 ZeroStudio 搜索器设计中正式排除并记录原因。
- [ ] 若实现，定义 `PsiResolvingHint` 或兼容接口，参数限定为 `Class<out PsiElement>` / 明确的 Kotlin 等价类型。
- [ ] 明确 hint 的单向保证：false 必须意味着不可能解析到该类型；true 仅表示可能，不保证解析成功。
- [ ] 将 hint 作为可选能力接入 reference 搜索器，缺失 hint 时必须走完整搜索路径。
- [ ] 增加正/负类型判断、继承类型、接口类型、hint 缺失回退及结果不被错误过滤的测试。
- [ ] 增加搜索基准或计数型测试，证明 hint 真实减少候选检查且不改变最终解析结果。
- [ ] 只有接口、搜索器消费、正确性测试和性能证据齐备后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 已有 reference resolve/isReferenceTo 能力，但没有目标类型提示接口或搜索器消费证据；现阶段不能将其视为 ResolvingHint 的替代实现。


## 3.20 SmartPointerManager.java 逐 API 审计（第二十个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/SmartPointerManager.java`

### 参考源码公开契约

该类是 project-scoped 抽象服务（`@ApiStatus.NonExtendable`），主要公开入口：

1. `getInstance(Project)`：从 Project service 获取 manager。
2. `createSmartPsiFileRangePointer(PsiFile, TextRange)`：创建 PSI 文件范围 smart pointer，返回 `SmartPsiFileRange`。
3. `createPointer(element)`：静态便捷工厂，按 element 所属 Project 查找 manager 并创建元素 pointer；要求 read lock。
4. `createSmartPsiElementPointer(element)`：创建元素 smart pointer；要求 read lock。
5. `createSmartPsiElementPointer(element, containingFile)`：显式传入 containing file 的重载，containingFile 可为 null；要求 read lock。
6. `createLazyPointer(element)`：deprecated 且 scheduled for removal，默认委托到普通元素 pointer 创建。
7. `pointToTheSameElement(pointer1, pointer2)`：比较两个 pointer 是否指向同一 PSI 元素；文档说明该操作比解引用双方再比较更便宜，且可自行获取 read lock。
8. `removePointer(pointer)`：显式释放 pointer 相关资源；不调用也可由不再使用时的自动回收机制释放，显式移除可能改善性能。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiSmartPointers.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElement.kt`

ZeroStudio 已有：

- `PsiElementAnchor`：只保存 file identity、element id、预期 byte range、kind 和 name，不持有旧 PSI/解析器节点。
- `PsiElementAnchorResolver`：通过 suspend resolve(anchor) 在最新 committed snapshot 上重新绑定。
- `PsiSmartElementPointer<E>`：暴露 anchor、element() 和 resolution()。
- `DefaultPsiSmartElementPointer`：委托 resolver，并通过 typeCheck 约束目标类型。
- `PsiFileRangeAnchor`：保存 document id/version 与 byte range。

该设计有明确优势：pointer 不保留旧 PSI snapshot 强引用，并且用 document revision/稳定 ID 处理重解析后的重绑定。但它目前是独立 pointer contract，不是 SmartPointerManager 服务；未发现 manager 工厂、跨 pointer 比较、显式移除/资源生命周期、Project service 或 PSI file range pointer 对象。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | Project-scoped SmartPointerManager 服务 | 未发现 | ✗ | 没有 manager/service 生命周期及 getInstance(Project) 映射。 |
| 2 | createSmartPsiFileRangePointer | PsiFileRangeAnchor | PARTIAL | 只有不可变范围锚点，没有可解析的 SmartPsiFileRange pointer 实例/工厂。 |
| 3 | 静态 createPointer(element) | DefaultPsiSmartElementPointer 构造器 | PARTIAL | 可以构造 pointer，但没有按 element 所属 workspace/project 选择 manager 的便捷入口。 |
| 4 | createSmartPsiElementPointer(element) | DefaultPsiSmartElementPointer | PARTIAL | 核心 anchor rebinding 能力存在；缺少 manager 工厂、读锁/快照一致性契约。 |
| 5 | createSmartPsiElementPointer(element, containingFile) | PsiElementAnchor.from(element, file) | PARTIAL | 可显式提供 file 生成 anchor，但没有 null containingFile 推导和公开 factory overload。 |
| 6 | createLazyPointer deprecated alias | 未发现 | ✗ | 没有兼容入口；该 API 已 deprecated，可作为正式排除候选。 |
| 7 | pointToTheSameElement(pointer1, pointer2) | 未发现 | ✗ | 没有 pointer identity comparison API；调用方只能自行解引用/比较 anchor。 |
| 8 | removePointer(pointer) | 未发现 | ✗ | 没有显式 pointer removal/close 生命周期。 |
| 9 | 自动回收未使用 pointer | pointer 只持有 anchor/resolver/typeCheck | PARTIAL | anchor 不保留 PSI 强引用，但 resolver/closure 生命周期和资源回收语义未定义。 |
| 10 | range pointer 资源释放/版本行为 | PsiFileRangeAnchor | PARTIAL | 仅有 revision-bound range data；没有 rebind、invalidated、close 行为。 |
| 11 | 目标类型安全 | 泛型 pointer + typeCheck | ✓ API 对应 | 重绑定后执行类型检查；类型不匹配映射为 ELEMENT_DELETED，语义命名可能需要进一步区分 TYPE_MISMATCH。 |

### 关键语义边界

1. **Manager 服务与 pointer 数据模型是不同层次**：已有 anchor/pointer 类型不等于 manager。manager 负责工厂、作用域、跨 pointer 操作和资源生命周期。
2. **ZeroStudio 不应照搬 Project/ReadAction**：当前 PSI API 明确排除 IntelliJ Project/VFS/AST 服务，并采用 snapshot/document revision。若引入 manager，应以 workspace/language platform scope 和 snapshot lease 取代 Project service/read lock，而不是增加 IntelliJ 依赖。
3. **pointer 语义需要区分删除与类型不匹配**：当前 typeCheck 失败被转换为 ELEMENT_DELETED；目标仍可能存在但不再符合原泛型类型。应考虑增加 TYPE_MISMATCH 或明确该状态是有意折叠。
4. **相同目标比较可直接使用 anchor**：若 anchor identity 语义足够稳定，可提供无解引用的比较；但需说明 elementId 是否跨 snapshot 稳定，以及 range/name 是否只用于校验而非身份。
5. **文件范围 pointer 不等同于范围锚点**：参考 pointer 能返回当前文档 range 与 committed PSI range，并可在未提交文档中变化/失效。当前 PsiFileRangeAnchor 只记录创建时的 documentVersion 与 byte range，缺少两个 range 视图及重绑定结果。
6. **显式移除需防止误关闭共享 resolver**：如果 pointer 持有共享 resolver，removePointer/close 只能释放 pointer 自身注册资源，不能关闭 workspace 级共享服务。

### 本文件完成条件

- [ ] 决定是否增加 workspace-scoped `PsiSmartPointerManager`，定义其创建/查找/释放边界。
- [ ] 提供元素 pointer 工厂，明确 file identity 推导、显式 file 输入、snapshot consistency 与线程/协程调用要求。
- [ ] 提供 pointer-to-pointer same-target 比较，定义跨 revision 稳定身份与冲突处理。
- [ ] 为 file range pointer 实现创建、重绑定、当前 document range、committed PSI range 和 invalidation 状态。
- [ ] 明确 pointer 生命周期：是否 AutoCloseable、是否需要 remove、是否有 registry/缓存，以及关闭是否只释放 pointer 自身资源。
- [ ] 区分元素删除、文件不可用、版本不可用、类型不匹配、歧义与 manager/pointer closed。
- [ ] 决定 deprecated lazy pointer 是否正式排除；不得为复刻已计划移除的 API 引入不必要维护负担。
- [ ] 增加跨 reparse、element deletion、same-target compare、range shift、uncommitted/committed range、close/remove 和类型变化测试。
- [ ] 只有 manager factory、调用链、生命周期测试与版本一致性证据齐备后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 已有基于稳定 anchor 的元素 pointer 和 file-range anchor，但没有 manager 服务、工厂/比较/释放 API，也没有 SmartPsiFileRange 的双 range 语义；现有实现属于有价值的底层映射，不是完整替代。


## 3.21 SmartPsiElementPointer.java 逐 API 审计（第二十一个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/SmartPsiElementPointer.java`

### 参考源码公开契约

该接口继承 `com.intellij.model.Pointer<E>`，其中 `E extends PsiElement`，并公开以下成员：

1. `getElement()`：返回创建 pointer 时对应的当前 PSI 树元素；如果重解析已使目标完全失效（例如目标被删除），返回 null。
2. `dereference()`：覆盖父接口默认方法，直接委托 `getElement()`。
3. `getContainingFile()`：返回当前 pointer 对应元素的 PSI 文件；允许 null。
4. `getProject()`：返回非 null Project。
5. `getVirtualFile()`：返回关联 VirtualFile；源码没有标注 NotNull，因此必须允许平台实现返回 null。
6. `getRange()`：返回当前 document 中的 range。文档已提交时通常与 getPsiRange 相同；未提交时可能随 document 编辑移动或失效。pointer 无效时返回 null。调用要求 read lock 或 versioned PSI environment。
7. `getPsiRange()`：返回 committed PSI file 中的 range；当 document 自上次 commit 后发生修改时，可以与 getRange 不同；pointer 无效时返回 null。

父接口 Pointer 的解引用契约还明确要求：在 read lock 和 background thread 下调用，不得在 write lock 下调用；返回值只保证在当前 read action 中有效。跨 read action 使用时应重新 dereference。父接口文档同时说明 pointer 本身不定义通用 equality，通常应在合适的 read action 中解引用后比较值。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiSmartPointers.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElement.kt`

ZeroStudio 当前 pointer contract：

- `PsiSmartElementPointer<E>` 公开 `anchor`、suspend `element()`、suspend `resolution()`。
- `DefaultPsiSmartElementPointer` 通过 `PsiElementAnchorResolver.resolve(anchor)` 在最新 committed snapshot 中重新绑定。
- anchor 保存 file identity、element ID、预期 byte range、kind 和 name，不保存原始 PSI 对象。
- `PsiPointerResolutionStatus` 能表达 RESOLVED、FILE_UNAVAILABLE、ELEMENT_DELETED、AMBIGUOUS、VERSION_UNAVAILABLE、CLOSED。
- `PsiFileRangeAnchor` 保存 documentId、documentVersion 和 start/end byte offset。

这提供了跨 snapshot 重绑定的底层能力，但没有同步 `getElement()/dereference()` 入口，也没有 containing file、Project、VirtualFile 访问器；更没有当前 document range 与 committed PSI range 两套可变化范围的模型。ZeroStudio 使用 UTF-8 byte offset 与显式 DocumentVersion，不能把 IntelliJ 的 Segment/TextRange 字符偏移直接照搬。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | 泛型 SmartPsiElementPointer<E : PsiElement> | PsiSmartElementPointer<E : PsiElement> | ✓ API 对应 | 泛型目标类型边界一致；但接口整体仍有多项缺失。 |
| 2 | getElement() 同步返回当前元素或 null | suspend element(): E? | PARTIAL | 结果语义接近，但调用模型是 suspend，调用方必须进入协程；不可直接作为同步 pointer adapter。 |
| 3 | dereference() 委托 getElement() | 未定义 | ✗ | 没有父 Pointer<T> 通用接口或 dereference 方法。 |
| 4 | 目标删除/重解析失效时返回 null | resolution status + nullable element | PARTIAL | 能表达失效原因，比单 null 更丰富；但调用 element() 会丢失状态原因。 |
| 5 | getContainingFile() | anchor.fileIdentity | PARTIAL | 只有文件身份，不返回当前 PsiFile facade，也未定义文件无法取得时的同步/异步语义。 |
| 6 | getProject() 非 null | 未发现 | ✗ | 当前中立 PSI API 刻意不依赖 IntelliJ Project；需要 workspace/service scope 替代，不应引入 Project。 |
| 7 | getVirtualFile() | 未发现 | ✗ | 没有 VFS 句柄；需评估以中立 FileHandle/DocumentId 提供资源定位，而非照搬 VirtualFile。 |
| 8 | getRange() 当前 document range | PsiElementAnchor.expectedRangeStart/End | PARTIAL | anchor 只有创建时的预期 byte range；没有跟随未提交编辑移动/失效的 range marker。 |
| 9 | getPsiRange() committed PSI range | anchor expected range + resolver committed snapshot | PARTIAL | resolver 能返回 committed PSI 元素，但接口没有单独 range accessor，也未证明与当前 document range 可区分。 |
| 10 | pointer 无效时两个 range accessor 返回 null | resolution status | PARTIAL | resolution 可说明失效，但没有 nullable range API 与失效一致性保证。 |
| 11 | getRange 在未提交编辑时可变化或失效 | 未发现 | ✗ | 没有 document edit tracking/range marker 语义。 |
| 12 | read lock/versioned PSI environment 访问约束 | suspend resolver | PARTIAL | suspend 不是线程/快照一致性保证；未声明调用线程、事务版本、并发编辑和返回对象有效期。 |
| 13 | dereference 要求 background + read lock，禁止 write lock | 未发现 | ✗ | 没有对应执行上下文契约；ZeroStudio 应定义 snapshot lease/read transaction 等价机制。 |
| 14 | pointer 不定义通用 equality | data class anchor 具有结构相等 | PARTIAL | pointer 类本身未声明 equality，但 anchor 是 data class；必须区分 anchor value equality 与 pointer/target identity。 |
| 15 | 跨 read action 重新解引用 | 每次 suspend element() 都调用 resolver | PARTIAL | 每次调用会重新 resolve，但没有 read action 生命周期概念及同一调用内有效期约束。 |

### 关键语义边界

1. **解引用的有效期**：参考 Pointer 返回的 PSI 元素只保证在当前 read action 中有效。ZeroStudio 的元素由不可变 snapshot 支撑，可能天然拥有更长的结构数据有效期，但是否允许跨协程/跨版本保留必须由 snapshot 生命周期契约决定，不能仅凭 immutable facade 推断。
2. **同步与异步 API 不应混淆**：参考 `getElement()` 是同步方法，但有 read lock/background thread 限制；ZeroStudio 的 suspend API 可以等待解析/快照重建，语义不等价。若需要兼容层，应提供清晰的异步中立接口和可选同步 snapshot-bound accessor，而不是在 UI 主线程阻塞等待。
3. **Project 与 VirtualFile 的平台边界**：当前 ZeroStudio PSI 声明不依赖 IntelliJ Project/VFS/AST。应使用 workspace identity、document/file handle 和 URI/资源访问抽象表达必要信息，不应为 API 名称相似引入 IntelliJ 平台依赖。
4. **两个 range 的时间域不同**：document range 表示编辑缓冲区当前坐标，committed PSI range 表示最近一次提交解析快照坐标。编辑未提交时两者可不同；UTF-8 byte offset 下还必须确保 range marker 在插入/删除多字节字符时按字节边界正确移动。
5. **范围失效与元素失效不是一回事**：元素可能仍可重绑定，但其 document range marker 已失效；也可能 document range 可定位而 committed PSI 尚未更新。API 需要分别表达，不能用一个 element nullable 结果代替所有 range 状态。
6. **文件范围/文件归属要可重绑定**：anchor 目前保存 LanguageFileIdentity，但没有从 identity 获取当前 PsiFile 的公开能力；文件关闭、移动、重命名、资源 URI 变化等情况需要明确策略。
7. **pointer equality 与目标相等性分离**：参考 Pointer 不提供 equals。ZeroStudio 应避免让 data class anchor equality 被误解为 pointer equality；same-target 应有显式方法，并定义跨 revision 的 element ID 稳定性。

### 本文件完成条件

- [ ] 明确 pointer 解引用 API：异步 resolver 入口、snapshot-bound 同步访问入口，以及返回 PSI facade 的有效期。
- [ ] 增加通用 `PsiPointer<T>`/dereference 语义（若业务确实需要），并定义无效目标返回 null 与详细 resolution status 的关系。
- [ ] 增加从 LanguageFileIdentity 获取当前 PsiFile/文件句柄的 workspace-scoped resolver contract。
- [ ] 定义中立 file handle/resource URI 替代 VirtualFile，并说明本地、虚拟、远程或未挂载文件的可用性。
- [ ] 实现当前 document range marker 与 committed PSI range 两套 byte-range 查询；明确未提交编辑、删除、跨版本移动和无效情况。
- [ ] 定义 byte range marker 对 UTF-8 多字节字符插入/删除的边界策略，禁止产生非法 UTF-8 边界。
- [ ] 明确 resolver 的并发/取消/快照一致性契约，确保不会在主线程同步阻塞，也不会返回无版本约束的陈旧元素。
- [ ] 明确 anchor equality、pointer equality 和 same-target comparison 三者的区别。
- [ ] 增加跨 reparse、跨 document edit、未提交/已提交范围差异、文件关闭/不可用、目标删除、类型变化及取消传播测试。
- [ ] 只有文件归属/范围语义、真实 document tracking 接线与测试通过后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 已有基于稳定 anchor 的异步重绑定能力，但不具备参考接口的 dereference、文件/项目资源访问、当前 document range 和 committed PSI range 双时间域语义；不能将现有接口视为完整替代。


## 3.22 SmartPsiFileRange.java 逐 API 审计（第二十二个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/SmartPsiFileRange.java`

### 参考源码公开契约

`SmartPsiFileRange` 是 `SmartPsiElementPointer<PsiFile>` 的专用子接口，表示“一个 PSI 文件 + 文件内部的一个范围”，不是普通元素 pointer 的别名。

1. **继承文件 pointer 契约**：目标类型固定为 `PsiFile`，因此同时继承 `getElement()/dereference()`、`getContainingFile()`、`getProject()`、`getVirtualFile()`、`getRange()` 与 `getPsiRange()` 等父接口能力。
2. **覆盖 getRange()**：返回 `Segment?`，表示该范围在 `PsiFile` 内部的位置。
3. **失效语义**：当范围本身或所属 `PsiFile` 失效时返回 null。不能仅以文件仍存在推断范围仍有效，也不能仅以范围坐标仍可表示推断文件 pointer 有效。
4. **创建入口**：`SmartPointerManager.createSmartPsiFileRangePointer(PsiFile, TextRange)` 创建该类型；管理器文档将其归类为可跨 PSI reparse 的 smart pointer。
5. **父接口的双坐标语义继续适用**：继承的 `getRange()` 表示当前 document range；继承的 `getPsiRange()` 表示 committed PSI range。文档未提交时二者可能不同，当前 document range 还可能随编辑移动或失效。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiSmartPointers.kt`
- 参考父接口 `SmartPsiElementPointer.java` 与创建入口 `SmartPointerManager.java`

ZeroStudio 当前唯一直接对应的类型是：

```kotlin
data class PsiFileRangeAnchor(
  val documentId: String,
  val documentVersion: DocumentVersion,
  val startByte: Long,
  val endByte: Long,
)
```

该类型验证 document id 非空、起点非负且终点不早于起点，并用 `DocumentVersion` 将 byte range 绑定到一个文档版本。它是不可变坐标锚点，不是可跨编辑/重解析自动更新的 pointer。当前文件没有针对该 anchor 的 resolver、pointer interface/implementation、factory 或 range tracking registration。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | 专用 SmartPsiFileRange 类型 | PsiFileRangeAnchor | PARTIAL | 只有数据锚点；没有继承文件 pointer 契约的对象。 |
| 2 | pointer 目标是 PsiFile | documentId | PARTIAL | document id 可定位文档身份，但没有解析为当前 PsiFile facade 的契约。 |
| 3 | 表示文件内部范围 | startByte/endByte | PARTIAL | 保存创建时 byte range；没有 range marker 或跨版本坐标映射。 |
| 4 | getRange(): Segment? | 无 | ✗ | 没有当前 document range 访问器。 |
| 5 | 范围或 PsiFile 失效时返回 null | 无 | ✗ | 没有独立范围失效与文件失效状态，也没有 nullable 查询入口。 |
| 6 | 跨 PSI reparse 保持 pointer 语义 | version-bound anchor | PARTIAL | anchor 记录一个版本；未实现重解析后的文件/范围重绑定。 |
| 7 | 继承 getElement()/dereference() 文件解引用 | 无 | ✗ | 没有 PsiFile pointer resolver 或通用 dereference 接口。 |
| 8 | 继承 getContainingFile()/getProject()/getVirtualFile() | documentId | PARTIAL | 只有文档身份；没有文件 facade/workspace scope/resource handle 查询。Project/VirtualFile 不应直接引入中立核心。 |
| 9 | 当前 document range 与 committed PSI range 分离 | documentVersion + byte range | ✗ | 单一版本绑定范围无法表达未提交编辑坐标与已提交 PSI 坐标的差异。 |
| 10 | 当前 range 可随编辑移动或失效 | 无 | ✗ | 没有 document edit tracking、range marker 更新规则或边界失效机制。 |
| 11 | SmartPointerManager 创建入口 | 无 | ✗ | 没有 workspace-scoped factory 或从 PsiFile 与 range 创建 pointer 的公开 API。 |
| 12 | byte range 坐标有效性 | Long byte offsets | PARTIAL | 起止顺序已校验，但没有 UTF-8 code-point/byte boundary 约束、编辑映射和 overflow/文档长度校验证据。 |

### 关键语义边界

1. **Anchor 不等于 smart range pointer**：`PsiFileRangeAnchor` 只描述“某文档某版本中的一段 byte range”。Smart pointer 还必须定义后续版本如何映射该范围、何时失效，以及如何重新取得所属文件。
2. **文件有效与范围有效必须分别判断**：参考接口明确指出范围或 PsiFile 任一失效都返回 null。实现不应把 document 可打开、文件 identity 可解析或原始 range 仍在长度范围内，单独当作 pointer 有效的充分条件。
3. **两套范围不可合并**：当前编辑缓冲区范围与最近一次 committed PSI 范围属于不同版本时间域。未提交插入/删除后，当前范围可以移动或失效，而 committed PSI range 仍对应旧解析快照；提交后才按新的 PSI snapshot 更新。
4. **坐标单位必须维持 ZeroStudio 契约**：参考使用 `Segment`，其坐标单位由 IntelliJ 文档/PSI API 定义；ZeroStudio 当前 anchor 明确使用 UTF-8 byte offset。不能直接将字符偏移或 Java/Kotlin String index 写入 byte range。
5. **范围边界更新策略尚未定义**：插入恰好发生在起点、终点或范围内部时，必须定义 marker 的贪婪性/边界亲和性；删除覆盖部分或全部范围时，必须定义收缩、失效或重定位规则。参考文件本身没有给出这些策略的细节，ZeroStudio 需要基于自身 document marker 契约明确决定。
6. **不照搬 IntelliJ 平台类型**：Project 与 VirtualFile 属于父接口平台环境。ZeroStudio 应通过 workspace scope、file/document handle 或资源 URI 表达文件归属与资源定位，避免把 IntelliJ 依赖引入中立 PSI 核心。

### 本文件完成条件

- [ ] 定义 `PsiSmartFileRangePointer`（或等价类型），同时暴露所属文件的解析结果与范围查询结果。
- [ ] 增加 workspace-scoped factory，从当前 PsiFile/file identity 与合法 byte range 创建 pointer。
- [ ] 定义跨 document edit 与 PSI reparse 的范围重绑定算法，明确无法可靠映射时的失效结果。
- [ ] 分离当前 document byte range 与 committed PSI byte range，并绑定各自的 document/snapshot version。
- [ ] 定义范围 marker 的起止边界亲和性，以及插入、部分删除、完全删除、文件关闭/替换时的行为。
- [ ] 校验 byte range 不越过文档长度且端点符合 UTF-8 边界；所有坐标变换避免整数溢出。
- [ ] 分离文件失效、范围失效、版本不可用、映射歧义与 pointer closed 等状态。
- [ ] 明确 pointer 生命周期与 manager/registry 资源释放规则；关闭单个 pointer 不得误关闭共享 document tracking 服务。
- [ ] 增加未提交编辑、提交后重解析、范围前后插入、范围内插入、部分/全部删除、多字节 UTF-8 边界、文件不可用与跨版本映射测试。
- [ ] 只有工厂、真实 document tracking 接线、双范围语义及测试证据齐备后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 目前只有版本绑定的 `PsiFileRangeAnchor`，没有跨版本重绑定、动态 range marker、双坐标查询或失效管理；不能视为 `SmartPsiFileRange` 的完整替代。


## 3.23 StringEscapesTokenTypes.java 逐 API 审计（第二十三个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/StringEscapesTokenTypes.java`

### 参考源码公开契约

该文件定义一个面向字符串字面量词法分析的公共 token 分类接口，包含三个 `IElementType` 常量和一个 `TokenSet`：

1. `VALID_STRING_ESCAPE_TOKEN`：合法字符串转义 token。
2. `INVALID_CHARACTER_ESCAPE_TOKEN`：非法字符转义 token；参考注释示例为 `\\x`。
3. `INVALID_UNICODE_ESCAPE_TOKEN`：非法 Unicode 转义 token；参考注释示例为 `\\u123z`。
4. `STRING_LITERAL_ESCAPES`：由以上三个 token 类型组成的集合，供调用方统一识别字符串字面量中的转义 token。

三个 token 类型均以 `Language.ANY` 创建，表示这些基础分类不绑定某一种具体语言。接口本身只定义 token identity 与分组，不负责扫描、转义解码、错误恢复或诊断文本生成。不同语言的 lexer 仍负责按自身字符串语法判定转义是否合法，并将结果映射到适当 token 类型。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/lexing/IncrementalLexing.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/tree/LanguageElementTypes.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElementKinds.kt`

ZeroStudio 当前相关基础设施：

- `LexicalTokenKind`：以非空字符串标识 lexer token kind。
- `LexicalToken`：携带 kind、UTF-8 byte range、channel、lexer state 前后值及 modifiers。
- `IncrementalLexerProvider`：由语言前端实现具体词法扫描，并返回带文档版本和 provider revision 的有界 token batch。
- `LanguageElementType` / `LeafElementType`：表达语言结构元素类型；leaf 可标记 whitespace、comment、error。
- `LanguageTokenSet`：对 `LanguageElementTypeId` 提供集合运算及成员判断。
- `PsiComment` / `PsiWhiteSpace` / `PsiErrorElement`：表达 PSI 结构层面的注释、空白和错误节点。

这些类型提供通用词法 token、结构元素类型与集合基础，但当前没有标准化的字符串转义 token identity，也没有与参考接口等价的字符串转义 token 集合。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | 合法转义 token 类型 | `LexicalTokenKind` 可表达任意 token kind | PARTIAL | 没有跨语言稳定的 `VALID_STRING_ESCAPE_TOKEN` 标准 identity。 |
| 2 | 非法字符转义 token 类型 | `LexicalToken.channel = ERROR`、`LanguageElementType.isError` | PARTIAL | ERROR channel/element flag 是宽泛错误分类，不能区分非法字符转义。 |
| 3 | 非法 Unicode 转义 token 类型 | 通用 token kind 可由 frontend 自定义 | PARTIAL | 没有独立标准 identity，无法由通用调用方可靠区分 Unicode 转义错误。 |
| 4 | 三种 token 由通用接口提供 | 无标准常量 | ✗ | 语言前端可以自行命名 token，但名称和语义没有公共契约。 |
| 5 | `STRING_LITERAL_ESCAPES` 集合 | `LanguageTokenSet` | PARTIAL | 现有集合接收 `LanguageElementTypeId`，并非三种标准转义 token 的预定义集合；也未证明 lexical kind 与 element type identity 一一对应。 |
| 6 | 基础 token 分类不绑定单一语言 | `LexicalTokenKind` 是字符串 identity；provider 按语言注册 | PARTIAL | 可以实现语言无关命名，但没有公共 token registry/标准常量约束各语言一致映射。 |
| 7 | 词法识别由语言 lexer 执行 | `IncrementalLexerProvider.lex()` | ✓ 能力边界对应 | lexer provider 可按语言语法扫描；但缺少标准转义分类输出契约。 |
| 8 | 错误 token 与合法 token 均保留 source range | `LexicalToken.range: TextRange` | ✓ 坐标能力对应 | 使用 UTF-8 byte range，与 IntelliJ token 的坐标单位不同；这属于 ZeroStudio 坐标契约，不应直接复制字符偏移。 |

### 关键语义边界

1. **token kind 与 token channel 不等价**：`LexicalChannel.ERROR` 只能表达错误通道，不能代替 `INVALID_CHARACTER_ESCAPE_TOKEN` 与 `INVALID_UNICODE_ESCAPE_TOKEN` 的细分 identity。调用方需要知道错误属于哪种转义类别时，必须读取明确 token kind，而不是仅检查 channel。
2. **结构 element type 与 lexical token kind 不应混为一体**：`LanguageTokenSet` 当前基于 `LanguageElementTypeId`，而 `LexicalToken` 使用 `LexicalTokenKind`。除非增加明确且可验证的映射契约，否则不能将前者直接认定为参考 `TokenSet<IElementType>` 的等价实现。
3. **合法性由语言语法决定**：不同语言的字符串转义规则并不相同。公共 API 应统一分类结果，不应在核心模块内硬编码一套适用于所有语言的 escape parser。
4. **非法 token 仍应覆盖原始源码范围**：非法转义应保留准确 byte range，使诊断、选择、修复与语法树错误节点可以定位原始字符；不能在词法阶段静默丢弃或提前解码成无法反向定位的文本。
5. **不要把解码值放入 token identity**：合法/非法分类是词法 token kind；转义后的语义值属于字符串 literal 的解码/语义层。二者应通过明确接口关联，不应将 token kind 与 decoded value 混合。
6. **保持 UTF-8 byte coordinate**：ZeroStudio lexer 使用 UTF-8 byte range。转义 token 的范围必须覆盖原始编码字节并遵守 byte boundary；不得直接复用 Java/Kotlin UTF-16 String index。

### 本文件完成条件

- [ ] 定义语言无关的标准转义 token identity，至少覆盖合法转义、非法字符转义和非法 Unicode 转义。
- [ ] 定义标准字符串转义 token set，并明确它与 `LexicalTokenKind`、`LanguageElementTypeId` 的映射关系；避免未经验证地混用词法 token 与 PSI element type。
- [ ] 定义语言前端如何将具体语言的 escape grammar 分类到标准 token；允许语言扩展额外的错误类别而不破坏基础三类。
- [ ] 明确合法/非法 token 的 byte range、channel、错误诊断关联及增量重扫行为。
- [ ] 明确 token kind 的稳定 identity、注册冲突和跨 provider revision 兼容策略。
- [ ] 增加合法普通转义、非法字符转义、非法 Unicode 转义、多字节字符、字符串边界、增量编辑和不同语言前端映射测试。
- [ ] 只有标准 token identity、集合、真实 lexer 输出接线及测试证据齐备后，才可标记 ✓ 已完成。

**当前状态：✗ 未完成。** ZeroStudio 已有可扩展的 lexer token kind、error channel、语言 element type 与 token set 基础，但没有参考接口规定的三种标准字符串转义 token identity 和预定义集合；现有通用类型不能视为完整替代。


## 3.24 StubBasedPsiElement.java 逐 API 审计（第二十四个根级文件）

参考文件：`reference/core-api/src/com/intellij/psi/StubBasedPsiElement.java`

### 参考源码公开契约

参考接口源码非常精简：

```java
public interface StubBasedPsiElement<Stub extends StubElement> extends PsiElement {
  @Deprecated
  IStubElementType getElementType();

  default IElementType getIElementType() {
    return getElementType();
  }

  Stub getStub();
}
```

1. **PsiElement 继承关系**：Stub-backed PSI 元素仍然是普通 `PsiElement`，必须同时满足 PSI 元素的身份、结构访问及生命周期契约。
2. **泛型 Stub 约束**：类型参数 `Stub` 必须继承 `StubElement`。调用方可在编译期获得具体 Stub 子类型，而不是只拿到无类型的 map 或任意对象。
3. **getStub()**：返回该 PSI 元素关联的 Stub 对象。该方法表达 PSI 元素与 Stub 节点之间的直接关联；接口本身没有规定 Stub 的序列化格式、持久化位置或索引策略。
4. **getElementType()**：返回 `IStubElementType`，并已 deprecated。
5. **getIElementType()**：默认方法返回 `getElementType()`，为调用方提供通用 `IElementType` 视图。兼容实现必须保留二者之间的委托关系，不能让两个入口返回互相矛盾的类型。
6. **AST 加载边界**：本文件没有声明 AST 获取方法、AST 加载触发条件、Stub/AST 切换或懒加载保证。不能把这些额外语义归因于 `StubBasedPsiElement`；AST 遍历剪枝属于后续 `StubBuilder.java` 等契约的审计范围。

### ZeroStudio 生产实现对照

本轮检查：

- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiCompatibilityAdapters.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiElement.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/psi/api/PsiAdvancedElements.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/tree/LanguageFrontendTreeSnapshot.kt`
- `src/main/kotlin/com/zerostudio/idea/editor/language/tree/LanguageElementTypes.kt`

ZeroStudio 已有以下 Stub 相关中立模型：

- `PsiStubId`：以 `LanguageFileIdentity`、`ElementId` 和正数 `stubVersion` 组成稳定 Stub 标识。
- `PsiStubRecord`：保存 Stub ID、父 Stub ID、kind、name、qualifiedName 与字符串属性。
- `PsiStubIndex`：提供按名称/限定名查询、子节点查询、按文件替换及移除能力。
- `PsiStubBuilder`：从 `PsiFile` 异步构建有上限的 `List<PsiStubRecord>`。
- `PsiStubResolver`：将 Stub record 异步解析为当前 `PsiElement?`。
- `PsiImplementationCapabilities.stubs`：声明适配器是否支持 Stub 能力。
- `PsiElement` / `SnapshotPsiElement`：提供基于 `LanguageStructureSnapshot` 的中立 PSI facade；`LanguageFrontendTreeSnapshot` 则将 frontend snapshot 转换为有节点预算的索引语法树视图。

除 record/index/builder/resolver 外，当前批次新增了独立的泛型 `PsiStub`、`PsiStubElementType<S>` 与 `PsiStubBasedElement<S>` 契约。Stub record 仍是序列化边界，类型化 Stub 是元素侧内存对象，两者通过受校验的 encode/decode 连接。

### 逐项一致性结论

| # | 参考契约 | ZeroStudio 当前证据 | 状态 | 缺失/不等价点 |
|---:|---|---|:---:|---|
| 1 | StubBasedPsiElement 继承 PsiElement | `PsiStubBasedElement<S> : PsiElement` | ✓ | 已定义元素侧泛型接口；具体语言元素实现仍由语言 adapter 提供。 |
| 2 | 泛型参数 `Stub extends StubElement` | `PsiStub` 基础契约与 `PsiStubBasedElement<S : PsiStub>` | ✓ | `PsiStub` 已包含 parent、children 与 getPsi 访问契约，并验证 parent/child identity。 |
| 3 | `getStub()` 返回当前元素关联 Stub | `PsiStubBasedElement.getStub(): S` | ✓ | 提供非空、类型化的元素侧 accessor；实现必须绑定当前文件/元素身份。 |
| 4 | `getElementType()` 返回 Stub element type | `PsiStubElementType<S> : LanguageElementType` | ✓ | Descriptor 关联语言、元素类型 ID、Stub schema version、kind 和 typed codec。 |
| 5 | `getElementType()` 的 deprecated 兼容入口 | `@Deprecated PsiStubBasedElement.getElementType()` | ✓ | 标记为兼容入口，并给出 `getIElementType()` 替代建议。 |
| 6 | `getIElementType()` 默认委托 `getElementType()` | `getIElementType() = getElementType()` | ✓ | 默认实现委托同一 descriptor；测试断言二者对象一致。 |
| 7 | Stub-backed 元素仍遵守 PsiElement 行为 | `PsiStubBasedElement<S> : PsiElement` | ✓ | 接口继承全部 PSI 元素行为；`validateStubBinding()` 验证元素和 Stub 关联。 |
| 8 | Stub 与元素身份关联 | `PsiStubElementType.validateElementBinding()` | ✓ | 校验 file/frontend revision、element ID、kind、Stub version 和 element type ID。 |
| 9 | Stub/AST 加载边界 | `PsiStubBuilder.build(file, maxRecords)`；frontend snapshot 分页 | PARTIAL | StubBasedPsiElement 本身不定义 AST 物化策略；StubBuilder 对应项仍需审计 builder 遍历、lazy subtree 和节点预算。 |
| 10 | Stub 类型与元素类型一致性 | `PsiStubElementType<S>` + `DefaultPsiStubElementTypeRegistry` | ✓ | Descriptor 对 Stub ID、schema、kind、language 和 parent identity 做验证；registry 按 language/type ID 唯一注册。 |

### 关键语义边界

1. **Stub record 不等于 StubElement**：`PsiStubRecord` 是可序列化风格的轻量元数据记录，适合索引与跨边界传输；参考泛型参数则要求具体 Stub 对象实现 StubElement 关系。二者可以作为不同层次并存，但不能宣称 record 已经满足泛型接口。
2. **元素到 Stub 与 Stub 到元素是两个方向**：当前 `PsiStubResolver` 解决 record 到 PSI 元素的回查；参考 `getStub()` 是从 PSI 元素取得其关联 Stub。仅实现反向解析并不能覆盖元素侧访问。
3. **类型 descriptor 必须有统一来源**：`getElementType()` 返回 `IStubElementType`，不是任意语言 token 或普通 element kind。ZeroStudio 若实现等价能力，应由中立 StubElementType descriptor 统一描述元素 kind、Stub 类型、构建策略和恢复策略，并保证类型查询入口一致。
4. **不要为了兼容名称引入 IntelliJ AST 依赖**：当前 PSI facade 基于不可变、版本化的 `LanguageStructureSnapshot`，并使用 UTF-8 byte range。可设计中立 Stub/structure provider 与可选 lazy materialization 协议；不应把 `ASTNode` 或 IntelliJ `IElementType` 直接引入 production 核心。
5. **AST 物化语义需要在 StubBuilder 项目单独审计**：本接口只暴露 Stub 与元素类型，不定义 Stub 构建过程。对“构建 Stub 是否会触发完整 AST 加载”“如何剪枝遍历”的判断必须依据 `StubBuilder.java`、具体 builder 和 frontend/lazy tree 实现，不应在本节扩大参考契约。
6. **版本与失效需要明确**：`PsiStubId` 包含 stubVersion，但当前 `PsiStubRecord` 与 `PsiElement` facade 之间没有可验证的同版本约束。旧版本 record 被索引命中时，必须明确拒绝、重建或按稳定 element identity 重绑定，不能返回未验证的陈旧元素。

### 本文件完成条件

- [x] 定义中立 `PsiStub` / `PsiStubElementType<S>` / `PsiStubBasedElement<S>` 契约，使 Stub-backed 元素继承 `PsiElement` 能力。
- [x] 定义完整有类型约束的 Stub 基础接口（parent/children/getPsi）及泛型关联，避免将 `PsiStubRecord` 直接冒充 StubElement。
- [x] 为 Stub-backed PSI 元素提供非空、类型化元素侧 Stub accessor，并定义身份/版本验证；具体失效重建策略仍由 document lifecycle bridge 管理。
- [x] 定义 Stub element type descriptor，并统一元素类型查询入口；deprecated 兼容入口由 `getIElementType()` 默认委托。
- [x] 定义 Stub、PsiElement kind、typed serializer/deserializer 之间的类型一致性校验；具体 builder/resolver adapter wiring 仍待完成。
- [ ] 明确 Stub 构建是否允许触发完整 AST/tree 物化；与 lazy subtree、分页 snapshot、节点预算及取消机制建立可测试的边界契约。
- [ ] 定义 Stub version、file identity、element identity 与 frontend/document revision 的兼容和失效策略。
- [ ] 增加泛型类型约束、Stub accessor、类型入口一致性、过期 Stub、索引回查、lazy subtree 不意外物化、取消与资源释放测试。
- [ ] 只有元素侧 Stub 访问、类型关联、版本语义、构建/加载边界与测试证据齐备后，才可标记 ✓ 已完成。

**当前状态：PARTIAL。** 元素侧泛型接口、非空 Stub accessor、deprecated 类型入口与默认委托、类型 descriptor、identity/version 校验及注册表已经实现并有单元测试。Stub 的 parent/children/getPsi 基础契约现已补齐；剩余部分主要是语言专属 StubElementType/StubBuilder adapter 装配及其 lazy tree/AST 物化隔离，不能将本项标记为完整集成。


## 17. PSI runtime implementation batch (2026-12-21)

### Reference scope clarification

- The exact **255-entry replacement map** is the curated PSI API surface under `reference/core-api/src/com/intellij/psi/`: 252 Java/Kotlin source files plus 3 metadata/documentation files.
- `reference/core-impl/` is additionally used as the implementation-behavior reference for lifecycle, indexing, traversal, and runtime semantics. Its 749 Kotlin/Java source files are not a second 749-file one-to-one port target.
- The full `core-api/` and `core-impl/` trees contain broader platform APIs beyond the curated PSI 255-entry map. Those broader sources must be classified against the 255 PSI contracts and the ZeroStudio architecture rather than copied mechanically.
- The 255-entry map remains a strict semantic checklist. A production file or interface existing in ZeroStudio does not count as complete until contract, edge-case, lifecycle, and integration evidence is recorded.

### Implemented in this batch

- `psi/api/PsiFileSystem.kt`
  - Directory page completion state must agree with continuation-token presence.
  - Reject blank and repeated continuation tokens, duplicate file IDs across pages, and unbounded pagination.
  - Added a separate `maxPages` budget; cancellation continues to propagate through the suspend listing call.
- `psi/api/PsiReferenceRegistry.kt`
  - Provider-returned references must belong to the queried PSI element.
  - Coroutine cancellation is rethrown rather than converted into provider failure isolation.
- `psi/api/PsiResolution.kt` and `psi/api/PsiScopeProcessing.kt`
  - Scope processor can carry immutable state between declarations.
  - Implemented CONTINUE / STOP / CHANGE_LEVEL control flow.
  - Scope chain parent IDs are validated against the actual innermost-to-outermost sequence.
- `tree/IndexedSyntaxTree.kt` and `tree/LazySyntaxSubtree.kt`
  - Cancellation and interruption no longer poison lazy-parse state as permanent parse failures.
  - Cancelled parsing resets to UNPARSED and wakes waiters; ordinary parser failures remain stable FAILED results.
  - Interrupted waiters restore the thread interrupt flag and receive cancellation.
- `impl/LanguageFrontendRegistry.kt`
  - Parser requests must match the opened file's document ID, document version, and language.
  - Cancellation is checked after frontend parsing before a snapshot can be published.
- `psi/api/PsiSmartPointers.kt`
  - Pointer anchors reject elements that cannot be proven to belong to the supplied file.
  - `element()` no longer executes the type predicate twice.
- `psi/api/PsiManager.kt`
  - Workspace file lookup now invokes the optional language-substitution service before requesting the PSI file from the document manager.

### Tests added or extended

- `PsiFileSystemPagingTest.kt`
- `PsiScopeProcessingTest.kt`
- `IndexedSyntaxTreeTest.kt`
- `LazySyntaxSubtreeTest.kt`
- `PsiSmartPointerContractTest.kt`

### Validation

- Commits: `269695c455483b8a75f0022c82db957af6769053`, `88f57125cfce39c7bc30decb5135e2811d4ac714`, `01d4885b94bf0159ead0edb0092cc4ba161bf042`, `ef69e1eed3cdd697bd9abe57ebedfd991364394f`, `25164c0f2287717debaa08779dd743832586dc5b`, `c86989576062e17caa9d908e7419bb5131259c04`.
- These changes are committed to `feature/psi-like-language-platform-core` and PR #663.
- CI is still required for the latest branch HEAD. No BUILD_VERIFIED or TESTED status is assigned until the matching workflow run completes successfully.


## Stub tree materialization audit update

- The Stub builder now creates compact records using paged, iterative traversal with explicit record, visited-node and depth budgets.
- The typed materializer rebuilds the Stub object graph from the unique root and parent links. It tolerates valid persisted record orderings where a child record appears before its parent.
- Materialization resolves only record-backed PSI elements and does not traverse non-Stub descendants. This is the current no-forced-AST-expansion boundary; a language frontend must still supply an exact-revision element resolver.
- Missing type descriptors, invalid elements, identity/version mismatches and cancellation fail closed; no partial materialized map is returned.
- This advances the StubBuilder and StubElement coverage but does not complete their 255-entry replacement rows. Language-specific extension registration and production frontend adapters remain outstanding.
