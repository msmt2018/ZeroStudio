# ZeroStudio Language Platform — Decoupled Replacement Implementation Map

Status: IMPLEMENTATION BASELINE / P0 AUDIT
Module: `:editor-core:editor-language`
Target branch: `feature/psi-like-language-platform-core`

## 1. Goal and non-goals

This project implements a ZeroStudio-owned, Android-compatible language platform with PSI-like practical capabilities. It does not copy IntelliJ source, preserve IntelliJ binary compatibility, or require the IntelliJ runtime on Android. The reference tree is used only to understand capability domains and expected behavior.

The platform accepts multiple frontends: compiler/PSI adapters where the runtime permits them, parser adapters, incremental syntax adapters, metadata/schema providers, and external analysis adapters. Native frontend objects never cross the adapter boundary or enter durable caches.

Explicit exclusions:
- TSH/Tree-sitter highlighting capture, style mapping, and rendering.
- LSP protocol, LSP4J, JSON-RPC, transport, client/server, and LSP adapters; these belong to `:editor-core:editor-lsp`.
- Document storage, Piece Tree mutation, paging implementation, file I/O, UI, and Android project/build model ownership.
- Any direct dependency on `com.intellij.*`, `KtElement`, `KaSymbol`, `KaType`, LSP4J, ANTLR runtime node types, or Tree-sitter native pointers in public contracts.

## 2. Existing repository baseline

The current `:editor-core:editor-language` Gradle module is an Android library using Kotlin Android and the Grammar-Kit convention plugin. It exposes `:editor-core:editor-api`, implements `:editor-core:document-engine`, and uses Android coroutine dependencies.

The currently visible production implementation on main is `DocumentSymbolResolverImpl`. It performs deterministic single-provider routing, validates provider/document/version/range identity, checks coroutine cancellation, and defers provider close until in-flight requests finish. Its tests cover priority selection, unsupported languages, in-flight close, and stale-version rejection. This is a useful lifecycle baseline, not a complete language platform.

The existing feature branch `feature/psi-like-language-platform-core` additionally contains:
- `language/structure/ProgramStructure.kt`
- `language/structure/ProgramStructureResolver.kt`
- `language/lexing/IncrementalLexing.kt`

These files establish initial neutral structural and lexical contracts, but the feature branch currently has no tests for those contracts, no concrete frontend implementation, no syntax-tree storage implementation, no registry-level capability composition, and no integration wiring. They must be reviewed and hardened before being treated as production-complete.

## 3. Reference inventory and interpretation

The reference directory contains more than the nine requested domains. In addition to the nine primary areas, it also includes completion, code-style, indexing, folding, inspection, refactoring, scopes, syntax, usage-view, Pratt parsing, utility and other folders. The nine primary areas are therefore architectural anchors, not an exhaustive list of all language features that should be ignored outside them.

The nine requested domains are interpreted as follows:

| Reference domain | ZeroStudio-owned replacement responsibility | Boundary |
|---|---|---|
| core-api | Platform-neutral identity, cancellation, lifecycle, provider descriptors, budgets, revisions, outcomes, tracing contracts | No Android or frontend implementation types |
| core-impl | Provider registry/selection, leases, resource scopes, cancellation coordination, bounded execution, metrics | Depends on core-api only |
| lang-api | Language-neutral file/element/tree/lexer/parser/frontend contracts | Reuse editor-api document/language contracts |
| lang-core | Immutable element models, tree indexes, traversal/query algorithms, token cursor and structural deltas | No frontend-specific node types |
| lang-impl | Frontend registry, routing, sessions, incremental structure coordination and adapters | Depends on neutral contracts; concrete adapters isolated |
| managed-cache | Versioned cache API, bounded memory/disk stores, invalidation and recovery | Never cache native PSI/AST/session handles |
| polySymbols | Cross-language symbols, namespaces, contexts, scopes, query/match/merge, schema and web adapters | Shared model separated from optional backend adapters |
| analysis-api | Semantic query, declaration, symbol, reference, scope, type and fact contracts | No K2 or IntelliJ public types |
| analysis-impl | Query execution, symbol/reference resolution, scope/type/data-flow engines and invalidation | Optional backend; no dependency from neutral shared contracts |

## 4. Dependency direction

The target dependency graph is:

```text
core-api
  ↑
core-impl

core-api + editor-api
  ↑
lang-api
  ↑
lang-core
  ↑
lang-impl

core-api + editor-api
  ↑
managed-cache

lang-api + lang-core
  ↑
analysis-api
  ↑
analysis-impl

lang-api + analysis-api
  ↑
polySymbols/shared
  ↑
polySymbols/backend

polySymbols/web -> polySymbols/shared
```

Rules:
1. Public API modules do not depend on implementation modules.
2. `polySymbols/shared` must not depend on `analysis-impl`.
3. `analysis-api` must not depend on a concrete language frontend.
4. `core-impl` must not become a transitive dependency of every public API.
5. Avoid cycles; if an implementation needs a callback, define the smallest callback contract in the lower-level API.
6. Existing `editor-api` remains the source of truth for `LanguageId`, `LanguageDescriptor`, `DocumentId`, `DocumentVersion`, `TextRange`, `DocumentSnapshot`, and existing editor feature result contracts. New APIs must be additive and must not create competing versions of these types.

## 5. Required capability behavior

### 5.1 Structure and syntax

- Stable identity is scoped to document ID, document version, and frontend revision.
- Syntax/structure snapshots are immutable and closeable.
- Child access is paged and bounded; an implementation must not materialize all children to satisfy a page request.
- Every range uses the repository's canonical UTF-8 byte offsets.
- Partial, truncated, and complete results are distinct states.
- Error recovery and incomplete syntax are valid; malformed source must not crash the entire editor.
- Native tree objects remain private to the frontend adapter.

### 5.2 Semantic analysis

- Syntax facts, declarations, binding, and semantic facts are separate layers.
- Resolution may return resolved, unresolved, ambiguous, partial, or unavailable states.
- Each result carries document/project/profile/frontend revisions and provenance.
- Type and data-flow facts are optional capabilities, not fabricated fallbacks.
- Cross-file operations use declaration/reference indexes and explicit workspace context.

### 5.3 Provider composition

Provider selection first filters compatibility (language, dialect, version, document kind/scheme, workspace context, capability and frontend ABI), then applies an explicit capability policy:
- authoritative single;
- fallback chain;
- merge/rank/deduplicate;
- aggregate;
- streaming aggregate;
- partitioned parallel;
- nested routing.

Priority is only a deterministic tie-breaker within a compatible policy. Provider exceptions, timeouts, cancellation and partial results must have explicit semantics.

### 5.4 Cache and invalidation

Cache keys include document identity/version, language/profile revision, frontend/provider revision, project model revision and schema version as applicable. Cache entries are immutable values or stable serialized summaries. Native parser/PSI/AST/session objects are never retained by managed cache.

Invalidation is dependency-driven where possible and conservatively document-scoped where a frontend cannot provide fine-grained dependencies. Cache corruption or schema mismatch triggers discard/rebuild, never editor startup failure.

### 5.5 Large-document behavior

The platform must support bounded work on documents up to 100 MiB and multi-million-line files:
- no default full-document string conversion;
- bounded byte windows and read budgets;
- cancellation checks during traversal/query;
- maximum node/depth/result budgets;
- lazy/paged child access;
- incremental invalidation;
- no unbounded recursive traversal;
- UTF-8 byte offsets remain canonical even when display coordinates are UTF-16.

## 6. Implementation phases and acceptance gates

### P0 — Contract and dependency audit
- Inventory all reference folders and source-license metadata.
- Audit editor-api contracts and call sites before introducing models.
- Audit Gradle module graph and existing branch code.
- Produce API ownership and dependency matrix.
Acceptance: no duplicate foundational contracts; no prohibited runtime types in public API; all target packages and Gradle boundaries identified.

### P1 — Core runtime contracts
- Implement core-api identity/revision, cancellation, disposable/resource scope, provider descriptor, capability descriptor, budget, result status and failure models.
- Implement core-impl registry, deterministic selection, leases and shutdown.
Acceptance: deterministic ordering, concurrent register/unregister/close tests, cancellation and lease-race tests.

### P2 — Language structure foundation
- Harden ProgramStructure and IncrementalLexing contracts.
- Implement immutable tree snapshot, element lookup, bounded child pages, traversal and query.
- Implement lexer provider routing and checkpoint compatibility.
Acceptance: malformed ranges rejected; stale versions rejected; no unbounded traversal; page order and continuation correctness; close/use races tested.

### P3 — Frontend orchestration
- Add frontend descriptor/registry, language session lifecycle, parser/structure coordination, incremental update and frontend health.
- Keep Kotlin PSI/K2, Java compiler, Tree-sitter/TSH, ANTLR and metadata frontends as isolated adapters.
Acceptance: one document can use multiple frontends without leaking native types; provider failure and fallback policy are explicit.

### P4 — Managed cache
- Implement memory and persistence abstractions, schema migration, budgeted eviction, deduplication and dependency invalidation.
Acceptance: concurrent read/write, corruption recovery, version invalidation and bounded memory tests.

### P5 — Semantic API and engine
- Implement declarations, symbols, references, scopes, resolve candidates, semantic facts, query dependencies and incremental invalidation.
Acceptance: shadowing, overloads, imports, ambiguity, stale results, multi-module context and partial semantic support tests.

### P6 — Poly-symbol platform
- Implement cross-language symbol/context/scope/query/matcher/merge and documentation/navigation contracts.
- Add WebTypes/schema/HTML/CSS/JS/custom-element adapters as separate optional providers.
Acceptance: host/guest mapping, scope precedence, deterministic merge and duplicate resolution tests.

### P7 — IDE capabilities and integration
- Completion, hover, signature help, navigation, diagnostics, inspection, quick fix, formatting, folding, references, usage search, refactoring and templates.
- Every mutation is an Edit Plan; document-engine/editor-runtime owns atomic application and undo.
Acceptance: feature integration tests, stale edit rejection, cross-document atomicity and performance gates.

### P8 — Android runtime validation
- Validate class loading, desugaring, R8, dependency size, ART behavior, lifecycle and memory on supported Android versions/ABIs.
- Standalone JVM success is not Android compatibility proof.
Acceptance: Android instrumented tests and device performance reports.

## 7. Mandatory test matrix

Document sizes: 1 MiB, 10 MiB, 50 MiB, 100 MiB; multi-million-line input; one extremely long line; mixed ASCII/CJK/emoji; invalid UTF-8 input policy; repeated edits near page boundaries.

Structure: parent/child consistency, duplicate IDs, out-of-range ranges, missing nodes, deep nesting, truncated continuation, partial parse, error nodes, snapshot close races.

Semantic: shadowing, overloads, imports/aliases, inheritance, generated code, dynamic references, ambiguous candidates, missing classpath, conditional compilation, multi-module and multi-variant context.

Concurrency: concurrent provider registration/removal, cancellation during parse/query, shutdown with active leases, cache eviction during read, failed index commit, frontend crash and recovery.

## 8. Status reporting rules

Each capability is tracked independently as:
`SPEC -> CONTRACT -> SOURCE -> WIRED -> BUILD -> UNIT_TEST -> INTEGRATION_TEST -> DEVICE -> PERF`.

Do not label a feature implemented merely because a contract exists. Do not claim build/test/device validation unless the corresponding command or workflow actually ran and its result was inspected.
