# ZeroStudio Next-Generation Gradle Platform Architecture

> Status: architecture baseline and module scaffold.
>
> Scope: root Gradle subproject `:gradle-tooling` at `gradle-tooling/`.
>
> This document defines the target architecture. It does not claim that the new implementation or the Android ART Tooling API PoC is complete.

## 1. Product definition

ZeroStudio Gradle Platform is a general-purpose Gradle integration platform for an Android IDE. It is not an Android-only build runner and it must not become a second implementation of Gradle itself.

Gradle remains responsible for settings evaluation, build configuration, plugin application, dependency resolution, task graph construction, task execution, and build caching. ZeroStudio integrates with those capabilities through the official Gradle Tooling API and presents a stable IDE-facing model.

The platform has three cooperating but independently evolvable planes:

1. **Execution Plane** — connection, environment selection, build/test/task execution, cancellation, output, progress, diagnostics, and lifecycle.
2. **Workspace Plane** — local snapshots of builds, projects, included builds, tasks, configurations, source sets, dependencies, artifacts, repositories, and toolchains.
3. **Technology Plane** — optional contributors for Android/AGP, Java, Kotlin/KGP, KMP, Groovy, Scala, Spring Boot, native builds, and third-party Gradle plugins.

The Execution Plane must not depend on the Workspace Plane or any Technology Integration. A project-model import failure must not make generic task execution unavailable.

## 2. Runtime and process boundaries

The following are distinct runtime roles and must remain distinct in the architecture:

- **IDE host**: Android application process and its lifecycle-owned services.
- **Tooling API client**: Java library client that creates connectors and project connections. Its host runtime is an explicit architecture decision, not an assumption.
- **Gradle client/launcher**: process/runtime that starts or communicates with a Gradle build.
- **Gradle Daemon**: long-lived JVM process that evaluates and executes the target build.
- **Build workers/toolchains**: processes and runtimes that individual tasks may use.

The first implementation target is direct Tooling API integration from the IDE host if Android ART proves compatible. A successful DEX build is not sufficient evidence. The PoC must validate class loading, dependency behavior, connector creation, Wrapper distribution selection, daemon startup/reuse, local process/socket behavior, model queries, task execution, output/progress delivery, cancellation, and cleanup on supported Android devices.

If ART hosting is not viable, use a minimal JVM Tooling API client backend. That backend may own the Tooling API client and the unavoidable runtime boundary only. It must not reintroduce the old business RPC architecture, remote project proxies, Gson-polymorphic DTO graph, or a duplicate Workspace model. The Gradle Daemon remains managed by Gradle in either design.

## 3. Core architecture

```text
Android IDE / Terminal / Test Runner
                 |
                 v
        Gradle Integration Facade
                 |
       +---------+----------+
       |                    |
       v                    v
 Execution Coordinator   Workspace Import Coordinator
       |                    |
       v                    v
 Tooling API Backend     Generic Model Readers
       |                    |
       v                    v
 Gradle Connector        Workspace Entity Store
       |                    ^
       v                    |
 Gradle Daemon        Technology Contributors
                            |
              +-------------+-------------+
              |             |             |
             AGP          Kotlin         Java/KMP
```

### 3.1 Execution Plane

Responsibilities:

- Resolve a connection request into an immutable execution environment.
- Select the target project directory, Gradle distribution, Gradle User Home, client runtime, daemon JVM, JVM arguments, environment variables, init scripts, and network/proxy settings.
- Open and close `ProjectConnection` instances with explicit ownership.
- Execute tasks through `BuildLauncher`, tests through `TestLauncher` when supported, and custom build actions through `BuildActionExecuter`.
- Fetch standard and custom models through `ModelBuilder` and build actions.
- Stream standard output, error output, progress, task/test events, and diagnostics.
- Cancel operations using Tooling API cancellation facilities and enforce deterministic cleanup.
- Serialize operations that are not safe to run concurrently; never share mutable launcher/builder instances across operations.

Public API must describe ZeroStudio concepts rather than expose mutable Tooling API implementation objects. A connection handle is an opaque, lifecycle-bound identity. Requests are immutable snapshots. Results distinguish connection failure, configuration failure, task failure, cancellation, model-query failure, and adapter failure.

### 3.2 Workspace Plane

Workspace is local IDE state, not a remote proxy to Gradle objects.

Core entities:

- Build and IncludedBuild
- GradleProject and ProjectPath
- Task and TaskDependency
- Configuration and Resolvable/Consumable state
- Dependency, Component, Variant, Artifact
- Repository and Plugin
- SourceSet and SourceDirectory
- Language, Platform, Toolchain
- BuildScript and BuildLogic
- Diagnostic and Capability

Entities must have stable identities, build ownership, source provenance, model version, and invalidation semantics. Large dependency/artifact graphs must be lazy and pageable. Do not eagerly materialize every configuration or artifact when opening a project.

Unknown Gradle plugins must not prevent a generic build snapshot or task execution. Missing optional model capabilities must be represented explicitly rather than filled with fabricated values.

### 3.3 Technology Plane

Technology integrations are optional contributors discovered from actual build capabilities and plugin evidence.

Initial integration families:

| Integration | Responsibilities |
|---|---|
| Generic Gradle | Build hierarchy, tasks, configurations, repositories, dependencies |
| Java | SourceSets, Java toolchains, compilation and test tasks |
| Kotlin | Kotlin plugin capabilities, compile tasks, KAPT/KSP metadata |
| Kotlin Multiplatform | Targets, source sets, hierarchy, platform artifacts |
| Android / AGP | Android modules, variants, build types, flavors, manifest, artifacts, Android tests |
| Groovy | Groovy sources, compilation and DSL metadata |
| Scala | Scala sources, toolchains and tasks |
| Spring Boot | Boot tasks, run configuration, executable artifacts |
| Native / CMake | Native targets, toolchain and native build tasks |
| Third-party | Versioned capability contributions without changing the execution core |

Contributors may enrich Workspace entities or expose feature-specific queries. They cannot own or replace the generic execution service. A failed Android contributor must not block a Java build; a failed script-classpath query must not be reported as a Gradle task failure.

## 4. Logical subsystem map

Start as one Gradle subproject and enforce package/API boundaries. Split into additional Gradle subprojects only when dependency direction, release cadence, runtime isolation, or test isolation justifies it.

```text
gradle-tooling/src/main/kotlin/com/zerostudio/idea/gradle/
  api/                 Stable facade, request/result contracts, opaque handles
  connection/          Connector factory and ProjectConnection lifecycle
  execution/            Build/test/task coordinator and operation sessions
  events/               Output, progress, task, test and lifecycle events
  diagnostics/          Structured failures, causes, severity and recovery hints
  settings/
    global/             IDE defaults
    linked/             Per-linked-build settings
    local/              Device-local overrides
    resolver/           Immutable effective settings
  jvm/
    client/             Tooling API client runtime
    daemon/             Daemon JVM compatibility and selection
    toolchain/          Project/task toolchains
    provisioning/       Runtime discovery and provisioning
  distribution/
    wrapper/            Wrapper properties and distribution selection
    download/           Download, resume, integrity verification
    install/            Atomic installation and recovery
    cache/              Distribution cache and locking
  userhome/              Gradle User Home, init scripts and properties
  model/
    build/               Build and included-build models
    project/             Project hierarchy and project paths
    task/                Task metadata and task graph
    dependency/          Components, variants, artifacts and repositories
    source/              Source sets and source directories
    toolchain/           Language and toolchain models
  workspace/
    entity/              Local entity identities and records
    relation/             Typed relationships
    sync/                 Import, refresh and incremental synchronization
    storage/              Persistence and cache boundaries
  adapters/
    generic/
    java/
    kotlin/
    kotlinMultiplatform/
    android/
    groovy/
    scala/
    spring/
    native/
  scripts/
    groovy/               Groovy DSL discovery and classpath
    kotlin/               Kotlin DSL discovery and classpath
    symbols/              Gradle/plugin symbols and accessors
    diagnostics/          Script diagnostics and resolution failures
  testing/
    fixtures/
    compatibility/
    architecture/
```

This is a logical package map, not a mandate to create empty packages or dozens of Gradle subprojects immediately.

## 4.1 Physical Gradle module map

The root project paths below are the target physical module boundaries. They are intentionally distinct from the existing legacy `:tooling:*` modules, which remain the migration source until each capability has been audited and replaced.

| New module | Primary responsibility | Allowed dependency direction |
|---|---|---|
| `:gradle-tooling` | Public integration facade, configuration/composition root, service orchestration and backend selection | Depends on the API and runtime composition modules; must not own Compose UI |
| `:tooling-api` | Stable Kotlin/JVM contracts: requests, results, handles, capabilities, error taxonomy and lifecycle interfaces | No dependency on Tooling API implementation, Android or Compose |
| `:tooling-event` | Typed build/output/progress/task/test/diagnostic/lifecycle events and stream contracts | Depends only on `:tooling-api` |
| `:tooling-runtime` | Official Gradle Tooling API connector, ProjectConnection ownership, model/build/test launchers, cancellation and client runtime | Depends on API and event contracts; no Workspace or UI dependency |
| `:tooling-model` | Immutable normalized Build/Project/Task/Configuration/Dependency/Artifact/Toolchain snapshots | Depends on API only |
| `:tooling-workspace` | Local Workspace identity, relations, generations, persistence ports, import/sync and invalidation | Depends on API, model and event contracts |
| `:tooling-adapter-api` | Technology contributor SPI, capability descriptors and version negotiation | Depends on API and model |
| `:tooling-adapter-generic` | Generic Gradle project/task/configuration contribution | Depends on adapter API, model and runtime query ports |
| `:tooling-adapter-java` | Java source sets, toolchains, compilation and test metadata | Depends on adapter API and model |
| `:tooling-adapter-kotlin` | Kotlin/KGP compile, KAPT and KSP metadata | Depends on adapter API and model |
| `:tooling-adapter-kmp` | Kotlin Multiplatform targets, source sets and hierarchy | Depends on adapter API and model |
| `:tooling-adapter-android` | AGP variants, build types, flavors, Android artifacts and Android test metadata | Depends on adapter API and model; AGP-specific dependencies stay isolated here |
| `:tooling-adapter-groovy` / `:tooling-adapter-scala` / `:tooling-adapter-native` | Optional language/native build contributions | Depends on adapter API and model |
| `:tooling-script` | Groovy/Kotlin DSL discovery, classpath resolution, symbols, accessors and diagnostics | Depends on API, model and editor language contracts; never on Compose |
| `:tooling-ui` | Compose build window, task tree, progress, output, diagnostics, project sync and execution controls | Depends on API/event/model/workspace presentation contracts; must not depend on runtime implementation or AGP internals |
| `:tooling-testkit` | Fake backend, fixtures, compatibility matrix tests, architecture tests and integration-test helpers | Test-only dependencies on the modules under test |

### Dependency graph

```mermaid
flowchart TD
  API[tooling-api]
  EVT[tooling-event]
  MODEL[tooling-model]
  RUNTIME[tooling-runtime]
  ADAPTER_API[tooling-adapter-api]
  WORKSPACE[tooling-workspace]
  GENERIC[tooling-adapter-generic]
  TECH[Java / Kotlin / KMP / Android / Groovy / Scala / Native adapters]
  SCRIPT[tooling-script]
  UI[tooling-ui]
  FACADE[gradle-tooling]
  TEST[tooling-testkit]

  EVT --> API
  MODEL --> API
  RUNTIME --> API
  RUNTIME --> EVT
  ADAPTER_API --> API
  ADAPTER_API --> MODEL
  WORKSPACE --> API
  WORKSPACE --> EVT
  WORKSPACE --> MODEL
  GENERIC --> ADAPTER_API
  GENERIC --> MODEL
  TECH --> ADAPTER_API
  TECH --> MODEL
  SCRIPT --> API
  SCRIPT --> MODEL
  UI --> API
  UI --> EVT
  UI --> MODEL
  UI --> WORKSPACE
  FACADE --> API
  FACADE --> RUNTIME
  FACADE --> WORKSPACE
  FACADE --> ADAPTER_API
  FACADE --> SCRIPT
  TEST -. tests .-> FACADE
  TEST -. tests .-> RUNTIME
  TEST -. tests .-> WORKSPACE
```

The graph is a dependency policy, not permission to create cyclic convenience dependencies. In particular:

1. `:tooling-ui` consumes immutable state and event contracts; it never creates `ProjectConnection` or invokes Tooling API builders directly.
2. `:tooling-runtime` does not know about Workspace storage, Compose, Android UI, or technology-specific UI.
3. `:tooling-workspace` consumes normalized model snapshots and contributor outputs; it does not retain live Tooling API objects.
4. Technology adapters are optional. AGP implementation dependencies must not leak into `:tooling-api`, `:tooling-model`, `:tooling-runtime`, or `:tooling-ui`.
5. `:gradle-tooling` wires implementations together and exposes the stable entry point; it must not become a dumping ground for model, persistence or UI implementation.
6. Existing `:tooling:api`, `:tooling:events`, `:tooling:model` and `:tooling:impl` are legacy modules, not aliases for the new modules.

### Physical module rollout

- **Stage A:** create `:tooling-api`, `:tooling-event`, `:tooling-runtime` and the `:gradle-tooling` facade after Phase 0 call-site audit. Establish execution contracts and a backend that preserves current behavior.
- **Stage B:** create `:tooling-model` and `:tooling-workspace`; migrate generic Build/Project/Task snapshots and incremental synchronization.
- **Stage C:** create `:tooling-adapter-api`, generic and technology adapters, each independently testable and optional.
- **Stage D:** create `:tooling-script` for DSL classpath/symbol integration.
- **Stage E:** create `:tooling-ui` after state/event contracts stabilize; migrate Compose presentation without importing runtime implementation.
- **Stage F:** consolidate `:tooling-testkit` and compatibility/architecture tests across the new module graph.

Each stage must add its module directory, complete `build.gradle.kts`, tests and dependency constraints together. Do not add empty Gradle projects or include paths before the corresponding source/API is ready. The root Version Catalog and Wrapper remain under `gradle-tooling/`; that directory is build infrastructure only and is not a project module.

---

## 5. Settings and resolution model

Settings are separated by scope:

| Scope | Examples | Persistence |
|---|---|---|
| IDE global | Default JVM, download/cache root, proxy defaults | IDE settings |
| Linked build | Distribution policy, selected JVM, Gradle User Home | Project/IDE metadata |
| Device local | Absolute paths, environment overrides, local credentials references | Local-only storage |
| Build-defined | Wrapper, gradle.properties, toolchain declarations, repositories | User build |
| Execution session | Resolved JVM, arguments, environment, tasks, cancellation token | Session lifetime |

Resolution must produce an immutable `ResolvedGradleEnvironment`. The UI must not mutate an active execution session. Keep Tooling API client JVM, Gradle Daemon JVM, and task toolchains as separate concepts.

Credentials must be referenced through secure providers; never persist secrets in project files or log them. Environment variables and JVM arguments must be redacted before diagnostics are published.

## 6. Distribution, Wrapper and Gradle User Home

Distribution management must:

- Prefer the target build's Wrapper configuration unless the user explicitly selects another supported policy.
- Parse and validate Wrapper URLs and distribution type.
- Support download progress, resumable downloads, checksum verification when a checksum is supplied, atomic installation, concurrent request coalescing, and recovery from partial archives.
- Prevent path traversal and archive extraction outside the selected installation directory.
- Keep caches isolated by distribution identity and avoid deleting files used by active connections.
- Preserve Gradle User Home semantics, including caches, init scripts, properties, repository configuration, and daemon state.

The platform must not silently change a project's Wrapper version or rewrite build files.

## 7. Tooling API integration rules

The official Tooling API is the primary integration surface. The initial API inventory includes:

- `GradleConnector` and `ProjectConnection`
- `BuildEnvironment`, `GradleBuild`, `GradleProject`, and other standard models
- `ModelBuilder`
- `BuildLauncher`
- `TestLauncher`
- `BuildAction` / `BuildActionExecuter`
- `ProgressListener` and operation event interfaces
- `CancellationTokenSource`

Use custom Tooling Models or Build Actions only where standard models do not expose required data. Query optional models defensively and record capability/version availability. Never assume every Gradle or plugin version exposes the same model types.

The Tooling API client version, client runtime, target Gradle version, daemon JVM, and custom Build Action bytecode target must be tracked independently. Version compatibility is a runtime capability matrix, not a single hard-coded Gradle version.

## 8. Gradle script integration

Groovy DSL and Kotlin DSL are first-class but independent from Android DTOs.

- Discover scripts, settings, included build logic, convention plugins, version catalogs, and plugin classpaths.
- Resolve symbols against the target build's actual Gradle and plugin classpaths.
- Model Kotlin DSL type-safe accessors as generated build-specific symbols.
- Keep script analysis failure separate from build execution failure.
- Support diagnostics, completion, navigation, references, documentation, and formatting through the editor's language platform.
- Do not duplicate Gradle's evaluator or execute arbitrary build scripts in the Android UI process.

## 9. Existing repository migration boundary

The current production implementation remains under `tooling/` and `core/app`. The new `:gradle-tooling` module must not depend on those modules as its core contract.

| Existing implementation | New platform destination |
|---|---|
| `tooling/api` RPC and messages | Stable local Gradle facade contracts; retire RPC-only contracts after migration |
| `tooling/model` remote project interfaces | Local Workspace entities and query-specific model snapshots |
| `tooling/events` transport-oriented events | Local typed Flow/event contracts |
| `tooling/impl` Tooling API server | Tooling API backend and execution coordinator |
| `tooling/builder-model-impl` | Optional versioned technology adapter only where required |
| `tooling/plugin` | Separately deployed target-build plugin where custom models/injection are required |
| `ToolingServerRunner` | Remove after migration; only a minimal JVM client host may remain if ART PoC requires it |
| `GradleBuildService.executeTasks` direct Wrapper process | Route through the unified execution facade |
| `GradleBuildService.execute` Tooling API/RPC path | Route through the same facade |

Migration is incremental. Do not delete the current execution path until the replacement passes build, sync, progress, cancellation, and lifecycle regression tests.

## 10. Android and JVM runtime feasibility PoC

The PoC is a blocking architecture decision before selecting the production Tooling API host.

Required test cases:

1. Resolve and load the complete Tooling API dependency graph on target Android API levels.
2. Create `GradleConnector` and connect to a minimal Wrapper build.
3. Read `BuildEnvironment` and `GradleProject`.
4. Execute a simple task and a failing task.
5. Receive standard output, standard error, and progress events.
6. Cancel a long-running operation and verify deterministic completion.
7. Test Wrapper distribution download and daemon startup/reuse.
8. Test multiple Gradle versions and supported daemon JVM combinations.
9. Verify file permissions, process launch, local socket behavior, network/proxy behavior, class loading and cleanup.
10. Measure startup time, memory, process count, cancellation latency and repeated-connection behavior.

The PoC report must include device/API level, Tooling API version, target Gradle versions, client runtime, daemon JVM, dependency list, logs, known limitations, and a decision record. Until this evidence exists, ART support remains **unverified**.

## 11. Concurrency, lifecycle and failure semantics

- A `ProjectConnection` has an explicit owner and is closed exactly once.
- A build/test/model operation has a unique ID and terminal state.
- Mutable `BuildLauncher` / `ModelBuilder` instances are operation-scoped; do not share them concurrently.
- Cancellation is idempotent and distinguishable from failure.
- Closing a linked build cancels or detaches outstanding work according to explicit policy, then releases connection resources.
- Stale model responses must not overwrite newer Workspace generations.
- Progress delivery must be bounded and backpressure-aware; terminal state events must never be dropped.
- Build output streams must be closed and readers joined during cleanup.
- A model/adapter failure must not be converted into a task failure.
- Preserve original causes and sanitized diagnostics.

## 12. Security and reliability

- Do not log passwords, tokens, signing secrets, or authenticated repository URLs.
- Do not silently modify project build scripts or Wrapper files.
- Make injected init scripts and target-build plugins visible, scoped, disableable, and auditable.
- Validate distribution checksums when provided and use atomic installation.
- Guard archive extraction against traversal, symlink escape and zip bombs.
- Use per-distribution and per-connection locks with bounded wait policies.
- Keep local-only paths and credentials out of version control.
- Treat arbitrary Gradle build logic as untrusted code executing with the user's granted process permissions.

## 13. Testing and acceptance

### Architecture tests

- Execution API has no dependency on Workspace or technology adapters.
- Generic adapter has no AGP dependency.
- Android adapter is optional and cannot gate generic execution.
- UI modules do not reference Tooling API implementation types.
- New platform code does not depend on legacy RPC interfaces, LSP4J JSON-RPC or Gson transport adapters.
- Model-query failures and build failures are distinct result categories.

### Functional matrix

- Single-project, multi-project, included-build and composite builds.
- Groovy and Kotlin DSL.
- Generic, Java, Kotlin, KMP and Android projects.
- Unknown third-party plugin project.
- Task listing, arbitrary task execution, tests, output, progress and cancellation.
- Dependency and artifact queries on demand.
- Offline mode, proxy, repository authentication, Wrapper download and invalid distribution.
- Connection close, app lifecycle interruption, stale model response and retry.

### Completion criteria

The core platform is complete only when an unknown Gradle project can be discovered, imported generically, queried for core models, and built without requiring Android/Java/Kotlin DTO types; technology integrations add capabilities without controlling generic execution; and the selected Tooling API runtime backend has reproducible device/host compatibility evidence.

## 14. Phased implementation

| Phase | Deliverable | Exit condition |
|---|---|---|
| 0. Inventory | Existing call graph, dependency graph, behavioral baseline | Current build/sync/execute/cancel semantics documented |
| 1. Core contracts | Stable facade, request/result/event contracts, architecture tests | Execution API independent of Workspace |
| 2. Runtime PoC | ART client vs minimal JVM client comparison | Evidence-based runtime decision |
| 3. Tooling backend | Connector, connections, models, launcher, cancellation | End-to-end Tooling API tests pass |
| 4. Unified execution | Route all IDE/terminal/test build entry points through facade | No parallel task execution path |
| 5. Generic Workspace | Build/project/task/configuration/dependency entities | Non-Android Gradle project imports |
| 6. Technology adapters | Java/Kotlin/KMP/Android and others | Adapter failures isolated |
| 7. Script integration | Kotlin/Groovy classpaths, symbols and diagnostics | Script features use target build classpath |
| 8. Migration cleanup | Remove old RPC/proxy/packaging path | Regression suite passes; no old core dependency |

## 15. Official references

Implementation must verify API availability against the actual Tooling API and target Gradle versions. Reference documents:

- [Gradle Tooling API User Manual](https://docs.gradle.org/current/userguide/tooling_api.html)
- [Gradle Compatibility Matrix](https://docs.gradle.org/current/userguide/compatibility.html)
- [Gradle Daemon](https://docs.gradle.org/current/userguide/gradle_daemon.html)
- [GradleConnector Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/GradleConnector.html)
- [ProjectConnection Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/ProjectConnection.html)
- [ModelBuilder Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/ModelBuilder.html)
- [BuildLauncher Javadoc](https://docs.gradle.org/current/javadoc/org/gradle/tooling/BuildLauncher.html)
- [Android Gradle Plugin API](https://developer.android.com/reference/tools/gradle-api)
- [Android Gradle Plugin extension guide](https://developer.android.com/build/extend-agp)

