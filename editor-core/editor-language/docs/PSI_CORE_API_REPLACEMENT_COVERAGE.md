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
| PsiReferenceContributor / Provider / Registrar / Service | `PsiReferenceProviders.kt`, `PsiReferenceRegistry.kt` | 优先级排序、注册生命周期、提供者异常隔离 |
| Multi-range reference | `PsiReferenceRanges.kt` | 多段 UTF-8 byte range 与拼接偏移映射 |
| Qualified reference / qualified name segments | `PsiAdvancedElements.kt`, `PsiQualifiedReferenceAdapter.kt` | 委托原始引用解析；限定名分段按源顺序保留并允许语言自定义分隔符 |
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
| Language substitution / file context | `PsiLanguageSubstitution.kt` | 有序注册、首个非空结果获胜；workspace/project 上下文由宿主提供 |
| CachedValue / ResolveCache 基础设施 | `PsiCache.kt` | 带文件身份、文档版本、修改计数的有界 LRU；失效代际阻止过期计算回填 |

## 核心依赖替换原则

1. **AST/Tree**：不将 IntelliJ ASTNode、FlyweightCapableTreeStructure 或 TreeElement 暴露给调用方。由 `LanguageStructureSnapshot` 和分页 `ElementPage` 承载。
2. **Document**：不依赖 PsiLock、ReadAction、WriteAction 或 EDT。解析输入由不可变 `DocumentSnapshot` 提供；修改通过 `PsiEditPlan` 交给 document-engine 事务。
3. **VFS**：不依赖 VirtualFile、VirtualFileSystem。由 `PsiFileSystem`、`PsiFileSystemItem` 和 `PsiDirectoryPage` 替代。
4. **Project/Manager**：不引入 IntelliJ Project、ServiceManager 或全局单例。使用 workspace-scoped `PsiManager`。
5. **Resolve/Scope**：不依赖 ResolveCache、ResolveState、PsiScopeProcessor 的平台实现。语言前端负责声明、作用域和解析语义。
6. **Reference**：注册表只保存中立 pattern/provider。引用结果不得跨文档版本复用，缓存键必须包含 `LanguageFileIdentity`。
7. **Injection**：注入文本与宿主位置必须显式映射，所有范围统一采用 UTF-8 byte offset。
8. **Stub/Search**：Stub 是可重建的紧凑元数据，不保留完整 PSI 树；搜索结果通过稳定元素 ID 延迟恢复。
9. **Language substitution**：语言替换由 workspace 注册表执行，优先级降序、同优先级按注册顺序；provider 异常隔离，但协程取消必须继续传播。
10. **Cache**：缓存计算不得在锁内执行；条目表和 generation 元数据表均有容量上限，文档失效通过全局唯一 generation token 阻止正在执行的旧计算写回。

## 已知需要继续处理

- 对 reference 根目录及 `scope/`, `search/`, `stubs/`, `tree/`, `util/`, `impl/` 子目录逐项分类，区分公共语义、平台实现和 IntelliJ 专属基础设施。
- qualified reference facade 与限定名分段适配已建立；仍需与各语言前端的真实引用 provider 接线。
- 完成 stub 索引的持久化格式、增量更新和损坏恢复。
- 完成有界搜索执行器、续页令牌、取消传播及索引更新协作。
- 为多语言 Provider、文件上下文构建、缓存并发失效及真实语言前端引用接线补齐测试。
- 运行 editor-language 模块编译与单元测试，并处理实际编译错误。
- 审查所有 API 的内存上限、取消传播、快照 close 生命周期和并发访问约束。

## 本轮新增

- `PsiLanguageSubstitution.kt`：文件上下文、project/workspace 元数据 provider、按优先级排序的语言替换注册表。
- `PsiCache.kt`：带容量上限的 LRU 缓存、文件身份/修改计数 key、文档 generation 失效。
- `PsiQualifiedReferenceAdapter.kt`：限定名引用装饰器与可配置分隔符的源范围分段。
- `PsiLanguageSubstitutionAndCacheTest.kt`：替换优先级、provider 异常隔离、缓存复用、失效竞态及 LRU 测试。

## 验证记录

- 源码提交：已提交到 `feature/psi-like-language-platform-core`。
- Gradle 编译：尚未执行。
- 单元测试：已添加本轮测试源码，尚未执行。
- 参考目录覆盖：持续盘点中；本文件不宣称 115 个条目均已实现。


## 本轮实现增量（2026-12-21）

- 目录分页：补齐 completion/token 一致性、跨页 ID 去重、循环 token 检测和 maxPages 预算。
- Reference Provider：拒绝跨 PSI 元素返回引用，并传播协程取消。
- Scope Processor：补齐 immutable ResolveState 顺序传递及 CONTINUE / STOP / CHANGE_LEVEL。
- Lazy Tree：取消/中断回到 UNPARSED，普通解析异常保持 FAILED。
- Frontend Session：校验请求 documentId、DocumentVersion、LanguageId，并在解析完成后再次检查取消。
- Smart Pointer：验证锚点所属文件，避免重复类型检查。
- PsiManager：将语言替换服务接入按路径打开文件的调用链。

测试源码已添加或扩展，但必须等待最新 HEAD 的 Editor Language Platform CI 完成后，才能把这些增量标记为 TESTED / BUILD_VERIFIED。


## Manager resource ownership and disposal

- `AbstractPsiManager` accepts an explicit `ownedServices` list. Only entries in this list transfer close responsibility to the manager; constructor dependencies not listed remain borrowed.
- Owned services are copied and deduplicated by object identity, then closed in reverse registration order after the manager's `onDispose` hook has stopped manager-local producers.
- Disposal is idempotent and failure-resilient: all cleanup actions are attempted, the first thrown failure is retained, and later failures are attached as suppressed exceptions.
- `PsiManagerLifecycleTest` verifies reverse-order disposal, identity deduplication, borrowed-service preservation, repeated close, and cleanup after manager/service failures.
- The lifecycle contract does not imply that all exposed service interfaces are manager-owned. Concrete workspace assembly must explicitly declare ownership at construction time.


## PSI document synchronization and tree event runtime

- `DefaultPsiDocumentManager` owns parsed language-structure snapshots and treats incoming document snapshots as borrowed inputs. It validates document ID, revision and language identity before publishing a PSI file.
- Parsing is serialized per document, while unrelated documents can parse concurrently. Same-revision concurrent requests reuse the committed file rather than launching duplicate parses.
- State transitions are explicit: `PARSING` → `COMMITTED`, `FAILED`, or cancellation rollback to the previous committed state / `DIRTY`. Invalidation and document close release manager-owned structure snapshots and clear cached PSI.
- Snapshot replacement is committed atomically before the previous structure snapshot is released. Snapshot close failures are routed to a cleanup handler and do not corrupt the new committed entry.
- `DefaultPsiTreeChangePublisher` provides document-filtered subscriptions, idempotent handles, ordered single-drainer dispatch and reentrant publication queuing. Listener exceptions are isolated and forwarded to an optional failure handler.
- Runtime tests cover cache reuse, forced replacement, snapshot release, invalidation, close, parse cancellation, revision mismatch, concurrent same-document requests, filtered subscriptions, reentrant event ordering and listener isolation.
- The runtime does not yet subscribe directly to the editor document event stream. Hosts must call `invalidate(documentId, currentVersion)` when a committed document revision changes; automatic editor-event bridge wiring remains a separate integration item.


## Durable PSI stub storage and index coordination

- `FilePsiStubPersistenceStore` stores the versioned `PsiStubCodec` payload under a SHA-256 identity-derived path. It writes to a sibling temporary file and atomically replaces the previous generation when the filesystem supports atomic moves.
- Loads validate the exact document/frontend identity and expected stub schema version through the codec. Missing entries return null; malformed or mismatched payloads fail closed.
- `PsiStubIndexCoordinator` validates a tree before persisting and replacing the live index, supports restoring a persisted tree into the live index, and removes both live and durable state. Per-file coroutine mutexes serialize replacement, restore and removal; persistence operations run on `Dispatchers.IO`.
- Persistence and in-memory index mutation are not a cross-resource transaction. Durable save precedes live replacement; hosts should treat a failed index replacement as a recoverable startup condition and restore from the persisted generation.
- Tests cover exact-revision persistence, schema-version mismatch, durable deletion and preservation of stored bytes after a rejected load.


## Reference, resolve and search runtime

- `DefaultPsiResolveHelper` applies a configurable candidate provider or the reference's native resolve contract, filters invalid results, removes duplicate element identities and enforces the caller's candidate budget.
- `DefaultPsiSearchService` maintains an explicit revision-keyed PSI file registry. Registration is borrowed: the owner must unregister before releasing the structure snapshot.
- Search supports name, kind, source text and byte-range predicates, optional language and file scopes, bounded traversal, coroutine cancellation checks and query-bound continuation tokens. Cursors are checked against the current result-set size and registration generation. File registration changes advance an index generation; in-flight searches fail closed and old cursors are rejected rather than returning mixed-generation results. Text queries require an explicit `PsiTextProvider`; scoped queries require a file-system item resolver.
- `findUsages` traverses registered files, applies the same query predicate, and evaluates references through the configured `PsiReferenceService`. It supports the same query-bound continuation model, including target identity in the cursor fingerprint.
- Tests cover candidate de-duplication, bounded resolution, paginated search and usages, cross-query continuation rejection, index-generation invalidation, service closure, contributor rollback and missing text-provider failure.
- Provider registration and contributor lifecycle remain in `DefaultPsiReferenceRegistrar` and `PsiReferenceContributorRegistration`; the latter now rolls back partial registration and aggregates cleanup failures during close.

## Durable PSI stub storage and index coordination

- `FilePsiStubPersistenceStore` stores the versioned `PsiStubCodec` payload under a SHA-256 identity-derived path. It writes to a sibling temporary file and atomically replaces the previous generation when the filesystem supports atomic moves.
- Loads validate the exact document/frontend identity and expected stub schema version through the codec. Missing entries return null; malformed, oversized or mismatched payloads fail closed.
- `PsiStubIndexCoordinator` validates a tree before persisting and replacing the live index, supports restoring a persisted tree into the live index, and removes both live and durable state.
- Persistence and in-memory index mutation are not a cross-resource transaction. Durable save precedes live replacement; hosts should treat a failed index replacement as a recoverable startup condition and restore from the persisted generation.
- Tests cover exact-revision persistence, schema-version mismatch, durable deletion and preservation of stored bytes after a rejected load.


## Workspace service composition and lifecycle

- `DefaultPsiRuntimeServices` is the workspace composition root for the reference registrar/service, resolve helper, modification tracker, PSI search registry, in-memory stub index and persistence/index coordinator.
- The container owns and closes the registrar, modification tracker and search service in reverse dependency order, aggregating disposal failures. The filesystem-backed persistence store is borrowed and remains owned by the workspace host.
- `DefaultPsiReferenceRegistrar` now rejects registrations after close and clears its registry exactly once. `DefaultPsiModificationTracker` has explicit close semantics, idempotent subscription handles and rejects advances/subscriptions after disposal.
- Search registrations remain borrowed PSI facades; the host must unregister files before releasing their structure snapshots. The service container does not silently assume ownership of parser snapshots.

## Document I/O build corrections

- `PieceTreeDocumentBuilder` and the document-io test factory now reference the nested builder through `PieceTreeDocumentBuffer.Companion.Builder`, matching its actual declaration inside the companion object.
- `RecoveryStartupScanner` removes the invalid trailing comma after the final `when` branch. The previous CI run failed compilation at these two locations; the corrected source is included in the current branch and requires the new workflow result for verification.


## Package manager runtime

- `DefaultPsiPackageManager` provides language-scoped provider registration, stable provider-ID ordering, exact-instance unregister handles, package-ID de-duplication and lazy package enumeration.
- Provider results are validated against the requested language. Manager close clears registrations and prevents later lookups or enumeration.
- The workspace runtime composition root owns the package manager and closes it together with search, modification tracking and reference registration services. It exposes `createDocumentStubLifecycle(treeFactory)` to assemble the document-manager bridge against its owned stub coordinator.
- Tests cover deterministic provider ordering, duplicate package suppression, provider removal, lookup and manager disposal.


## PSI document and stub lifecycle integration

- `PsiDocumentStubLifecycle` is an explicit bridge invoked by `DefaultPsiDocumentManager` on successful parse commit, replacement of an older revision, invalidation, parse failure and document close.
- `DefaultPsiDocumentStubLifecycle` builds a stub tree from the committed PSI file, validates exact `LanguageFileIdentity`, then delegates durable and in-memory replacement to `PsiStubIndexCoordinator`. A null tree removes stale stub state.
- Document invalidation and close remove the exact previous revision from both the live index and persistent store. Successful revision replacement publishes the new stub tree before removing the old revision.
- Lifecycle tests cover commit/invalidation wiring, persistent and in-memory index updates, and rejection of a factory-produced tree for another document identity.
- Workspace shutdown intentionally retains durable stub files for startup restoration; the in-memory index is owned by the runtime service container and is discarded with that container.


## Typed Stub-backed PSI element contract

- Added `PsiStub` as the typed in-memory base contract with parent, child and PSI accessors plus stable ID/type identity; `PsiStubRecord` remains a distinct serialized/index DTO.
- Added `PsiStubElementType<S : PsiStub>`, extending the language-neutral element type descriptor. It owns typed creation, serialization and deserialization contracts and validates schema version, language, element kind, type ID, file/frontend identity and parent identity.
- Added `PsiStubBasedElement<S : PsiStub> : PsiElement` with a non-null typed `getStub()` accessor, deprecated `getElementType()` compatibility entry and default `getIElementType()` delegation to the same descriptor.
- Added `DefaultPsiStubElementTypeRegistry` with unique language/type keys and deterministic enumeration.
- Tests cover typed record round-trip, stale version rejection, file/frontend mismatch, parent/child consistency and duplicate-child rejection, element accessor and deprecated/new type-entry consistency, and registry duplicate rejection.
- The neutral API contract for the curated `StubBasedPsiElement` entry now includes a generic validating facade wrapper. It does not yet prove that a concrete language implementation can serve Stub-backed PSI without materializing its complete syntax tree; lazy materialization and frontend builder integration remain open.


## Bounded PSI Stub tree builder

- `DefaultPsiStubTreeBuilder` implements the document lifecycle's `PsiStubTreeFactory` and builds a versioned `PsiStubTree` from a complete borrowed PSI file facade.
- It traverses iteratively in depth-first order, consumes paged child sequences without materializing sibling lists, and propagates the nearest Stub parent across non-Stub PSI nodes.
- The builder enforces one tree schema version across registered element types, requires a registered FILE-shaped root Stub type, rejects nested FILE descriptors, checks snapshot validity and cancellation during traversal, and applies independent maximum record, visited-element and depth budgets. Any budget breach fails the whole build; partial trees are never published.
- A file without a registered root Stub type returns null, allowing the document lifecycle bridge to remove stale Stub state rather than persist an invalid multi-root tree.
- Tests cover paged parent linkage, borrowed snapshot ownership, record and traversal budgets, missing root type, schema mismatch and cancellation.


## Typed Stub materialization

- `DefaultPsiStubTreeMaterializer` rehydrates typed `PsiStub` instances from validated compact `PsiStubTree` records.
- Materialization follows parent relationships from the unique file root; it does not depend on serialized record ordering.
- Only record-backed PSI elements are resolved. It does not walk non-Stub descendants or force AST/tree materialization; the caller-provided resolver owns the policy for resolving the exact current element facade.
- Every element resolution checks validity, registered language/kind descriptor, schema version, file identity, element identity and parent identity through the typed descriptor codec.
- Cancellation is checked between records and after element resolution. Missing descriptors, unresolved elements, stale versions and incomplete materialization fail the operation without returning a partial map.
- `DefaultPsiRuntimeServices.stubMaterializer` exposes the workspace-scoped materializer using the same registry as the Stub tree builder.
- Tests cover parent-first and reordered persisted records, typed parent linkage, missing type, unresolved element and cancellation.
