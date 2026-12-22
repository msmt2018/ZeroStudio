# ZeroStudio PSI Replacement — 39-File Delivery Plan

## Scope and counting

The requested filename list contains **39 entries** (the request describes them as 37). This plan tracks every supplied filename without dropping or merging any entry.

Reference-only root:
`reference/core-api/src/com/intellij/psi/`

Production root:
`src/main/java/`

No production source is created, moved, renamed, or copied under `reference/`. Reference files are read-only contract material.

## Non-negotiable acceptance rules

1. No dependency on IntelliJ Platform, IDEA, IntelliJ service containers, IntelliJ PSI implementation classes, IntelliJ extension-point runtime, Swing, or IntelliJ plugin XML runtime.
2. Public compatibility types may retain `com.intellij.psi` names when required by consumers, but their implementation and dependencies must be ZeroStudio-owned or Java/Android platform APIs.
3. All extension registration, service lookup, persistence, lifecycle, diagnostics, and navigation are implemented by ZeroStudio runtime components. No calls to `ApplicationManager`, `Project.getService`, IntelliJ `ExtensionPointName`, `ClassExtension`, `PsiNavigationSupport`, `FileContentUtilCore`, or equivalent Platform services.
4. The editor Document/Piece Tree is the sole authority for text and document version. PSI and AST retain versioned ranges and structural metadata; they must not maintain a second mutable full-document text copy.
5. Every async parse, reparse, index, or language-substitution result is tagged with document identity and version. Results from older versions are rejected. Cancellation is propagated.
6. SAF-backed resources remain URI/provider-backed. They are never coerced to `java.io.File`.
7. No empty implementations, silent fallbacks, placeholder return values, or compile-only stubs. Unsupported operations must fail explicitly with a documented exception.
8. Build and tests are reported separately. A source commit is not evidence of compilation or behavioral correctness.

## Runtime architecture

```text
ZeroStudio editor-api
  Document identity / Snapshot / Version / Range / Transaction
                |
                v
ZeroStudio PSI Runtime (com.zerostudio.idea.editor.language.psi.runtime)
  ProjectContext + ServiceRegistry + ExtensionRegistry
  DocumentBinding + VersionedFileSnapshot + ParseScheduler
  LanguageCatalog + FileSystemAccess + PersistentPropertyStore
  NavigationDispatcher + DiagnosticSink + PSI event bus
                |
                v
Compatibility API (com.intellij.psi and locally-owned compatibility value types)
  PSI Element / File / Directory / Reference / Resolve / View Provider
                |
                v
Language frontends (grammar/parser providers owned by editor-language)
```

### Dependency direction

- Compatibility API depends on the ZeroStudio runtime SPI and editor-api contracts.
- Runtime implementation does not depend on compatibility API implementations; adapters are at the boundary.
- Language providers depend on PSI API and parser/grammar contracts.
- LSP remains in `:editor-core:editor-lsp`; this module must not depend on it.
- TSH/highlighting execution and drawing remain outside PSI.
- Compose, Android UI, app module, and editor-presentation are forbidden dependencies.

### Version and lifecycle invariants

- A PSI file view is identified by `(documentId, documentVersion, languageId, viewId)`.
- A provider may expose multiple language roots over the same immutable snapshot.
- `rootChanged` invalidates structural products for the changed root only; publication is atomic at a version barrier.
- Element handles carry a file/view identity and range; access validates that the owning PSI generation is still live.
- Document transactions are the only mutation path. Manipulators construct/submit edits through the document-edit adapter; they do not mutate a parallel PSI string.
- Cached persistent file properties are keyed by stable file identity plus property schema/version, not by process-local object identity.

## File-by-file dependency and delivery map

| # | Reference file | Responsibility | Replacement dependencies | Phase |
|---:|---|---|---|---|
| 1 | `AbstractElementManipulator.java` | Default range and content-edit workflow | ElementManipulator, PsiElement, TextRange, document edit adapter | P3 |
| 2 | `BasicInspectionVisitorBean.java` | Inspection visitor base-class metadata and cache | ZeroStudio extension registry, immutable snapshots | P7 |
| 3 | `CommonClassNames.java` | Canonical fully-qualified class-name constants | Java only | P0 |
| 4 | `ContributedReferenceHost.java` | Reference host contract | PsiElement, PsiReference, reference query service | P5 |
| 5 | `DelegatePsiTarget.java` | Navigation target delegation | PsiElement, navigation dispatcher, source range | P7 |
| 6 | `ElementDescriptionLocation.java` | Description context and fallback provider | ElementDescriptionProvider | P7 |
| 7 | `ElementDescriptionProvider.java` | Context-aware description provider | PsiElement, extension registry | P7 |
| 8 | `ElementDescriptionUtil.java` | Ordered provider resolution and fallback | provider registry, element presentation | P7 |
| 9 | `ElementManipulator.java` | Range-aware element edit contract | PsiElement, TextRange, edit result/error | P3 |
| 10 | `ElementManipulators.java` | Type-based manipulator registry and range validation | ZeroStudio class-extension registry, PsiElement | P3 |
| 11 | `EmptyResolveResult.java` | Immutable no-result value | ResolveResult, PsiElement | P5 |
| 12 | `ExternallyAnnotated.java` | External diagnostic range mapping | TextRange | P7 |
| 13 | `ExternallyDefinedPsiElement.java` | Diagnostic redirection target | PsiElement | P7 |
| 14 | `FileContextProvider.java` | Context folders/file resolution | PsiFile, PsiFileSystemItem, project extension registry | P4 |
| 15 | `FilePropertyKey.java` | Durable typed file property | stable file identity, persistent property store | P4 |
| 16 | `FileResolveScopeProvider.java` | File-specific resolution scope | GlobalSearchScope | P6 |
| 17 | `FileViewProvider.java` | Multi-language roots over one snapshot | Language, Document snapshot, PsiManager, VirtualFile abstraction | P4 |
| 18 | `FileViewProviderFactory.java` | Provider construction contract | Language, VirtualFile abstraction, PsiManager | P4 |
| 19 | `HintedPsiElementVisitor.java` | Visitor accepted-type hints | PsiElementVisitor | P7 |
| 20 | `HintedReferenceHost.java` | Query-hinted references and ancestor traversal | PsiElement, PsiReferenceService.Hints | P5 |
| 21 | `LanguageFileViewProviders.java` | Language-keyed factory registry | ZeroStudio language extension registry | P4 |
| 22 | `LanguageSubstitutor.java` | Project/file language override contract | Language, ProjectContext, VirtualFile abstraction | P4 |
| 23 | `LanguageSubstitutors.java` | Ordered substitution, versioned reparse queue | language registry, parse scheduler, file property store | P4 |
| 24 | `LiteralTextEscaper.java` | Decoding and decoded-to-host offset mapping | PsiLanguageInjectionHost, TextRange | P8 |
| 25 | `MultiRangeReference.java` | Multiple disjoint reference ranges | PsiReference, TextRange | P5 |
| 26 | `NavigatablePsiElement.java` | PSI element navigation contract | PsiElement, NavigationItem compatibility | P7 |
| 27 | `OriginInfoAwareElement.java` | Optional origin metadata | Java only | P7 |
| 28 | `PackagePrefixFileSystemItem.java` | Package-prefix directory mapping | PsiFileSystemItem, PsiDirectory | P4 |
| 29 | `ParsingDiagnostics.java` | Parser timing and counters | PsiBuilder contract, Language, DiagnosticSink | P2 |
| 30 | `PsiBinaryFile.java` | Binary PSI file marker | PsiFile, binary content descriptor | P4 |
| 31 | `PsiCheckedRenameElement.java` | Rename validation contract | PsiNamedElement, operation error | P7 |
| 32 | `PsiCodeFragment.java` | Fragment-specific resolve scope | PsiFile, GlobalSearchScope | P6 |
| 33 | `PsiComment.java` | Comment node contract | PsiElement, URL reference host, element type | P3 |
| 34 | `PsiCompiledElement.java` | Compiled element and mirror contract | PsiElement, decompiler provider SPI | P4 |
| 35 | `PsiCompiledFile.java` | Compiled file contract | PsiFile, PsiCompiledElement | P4 |
| 36 | `PsiDirectory.java` | Directory operations and scoped listing | PsiFileSystemItem, VirtualFile abstraction, GlobalSearchScope, document/file transaction | P4 |
| 37 | `PsiDirectoryContainer.java` | Scoped package directory enumeration | PsiNamedElement, GlobalSearchScope | P6 |
| 38 | `PsiDocCommentBase.java` | Documentation comment owner association | PsiComment | P3 |
| 39 | `PsiDocumentListener.java` | Document/file lifecycle notifications | editor-api Document, PsiFile, ProjectContext, event bus | P4 |

## Delivery batches

- B0 — Contract audit and architecture: verify all 39 reference files, their imports, public/protected signatures, inheritance, annotations, defaults, and runtime-only dependencies. Publish the dependency graph and acceptance matrix.
- B1 — ZeroStudio-owned foundation required by this batch: TextRange/value types, operation errors, ProjectContext, language identity, VirtualFile identity/access SPI, PsiElement/File/Directory/NamedElement/Reference/ResolveResult, scopes, and visitor base contracts. These are prerequisite support types even where they are not among the 39 requested files.
- B2 — P3/P5 structural contracts: manipulator, comment, doc-comment, reference host, multi-range reference, resolve result, visitor hints.
- B3 — P4 file/document lifecycle: FileViewProvider, factories, file context, properties, directory and binary/compiled file contracts, document listener, language substitution.
- B4 — P7/P8 metadata, diagnostics, navigation, external origin/annotation and injection escaping.
- B5 — Real registry-backed behavior, persistence, event wiring, parser scheduler, integration tests, API audit and build.

## Acceptance matrix

Each file advances independently through: `AUDIT_VERIFIED`, `CONTRACT_DESIGNED`, `SOURCE_WRITTEN`, `DEPENDENCIES_WIRED`, `BUILD_VERIFIED`, `UNIT_TESTED`, `INTEGRATION_TESTED`. No file is marked complete merely because it exists or compiles.

A dependency audit must reject production imports of IntelliJ runtime namespaces (for example `com.intellij.openapi.application`, `com.intellij.openapi.components`, `com.intellij.openapi.extensions`, `com.intellij.openapi.project.Project#getService`, `com.intellij.ide.util.PsiNavigationSupport`, `com.intellij.util.FileContentUtilCore`, and `com.intellij.testFramework`). Locally-owned compatibility value types are allowed only when their implementations are in this repository and have no Platform runtime dependency.
