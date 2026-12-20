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
| 11 | `reference/core-api/src/com/intellij/psi/EmptyResolveResult.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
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
| 41 | `reference/core-api/src/com/intellij/psi/PsiElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 42 | `reference/core-api/src/com/intellij/psi/PsiElementResolveResult.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 43 | `reference/core-api/src/com/intellij/psi/PsiElementVisitor.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 44 | `reference/core-api/src/com/intellij/psi/PsiErrorElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 45 | `reference/core-api/src/com/intellij/psi/PsiFile.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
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
| 88 | `reference/core-api/src/com/intellij/psi/PsiWhiteSpace.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 89 | `reference/core-api/src/com/intellij/psi/ReferenceRange.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 90 | `reference/core-api/src/com/intellij/psi/ResolveResult.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 91 | `reference/core-api/src/com/intellij/psi/ResolveState.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 92 | `reference/core-api/src/com/intellij/psi/ResolvingHint.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 93 | `reference/core-api/src/com/intellij/psi/SmartPointerManager.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 94 | `reference/core-api/src/com/intellij/psi/SmartPsiElementPointer.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 95 | `reference/core-api/src/com/intellij/psi/SmartPsiFileRange.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 96 | `reference/core-api/src/com/intellij/psi/StringEscapesTokenTypes.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 97 | `reference/core-api/src/com/intellij/psi/StubBasedPsiElement.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
| 98 | `reference/core-api/src/com/intellij/psi/StubBuilder.java` | 根目录 PSI API | PsiElement.kt / PsiAdvancedElements.kt / PsiReference.kt / PsiReferenceProviders.kt / PsiDocument.kt / PsiFileSystem.kt / PsiFactories.kt / PsiFileViewProvider.kt / PsiSmartPointers.kt / PsiTreeEvents.kt / PsiResolution.kt | PARTIAL |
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
| 180 | `reference/core-api/src/com/intellij/psi/stubs/IStubElementType.java` | stubs | — | NOT_STARTED |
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
| 196 | `reference/core-api/src/com/intellij/psi/stubs/StubElement.java` | stubs | — | NOT_STARTED |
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
