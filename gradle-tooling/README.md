# ZeroStudio Gradle Tooling Platform

This root-level Gradle subproject is the integration facade and composition root for ZeroStudio's next-generation Gradle platform.

- Gradle project path: `:gradle-tooling`
- Project directory: `gradle-tooling/`
- Architecture authority: [ARCHITECTURE.md](ARCHITECTURE.md)

The platform integrates with Gradle through the official Tooling API. It separates build execution, typed events, normalized models, local Workspace synchronization, optional technology adapters, script intelligence, and Compose presentation.

## Module boundaries

The target module graph includes:

- `:tooling-api`, `:tooling-event`, `:tooling-runtime`
- `:tooling-model`, `:tooling-workspace`
- `:tooling-adapter-api`, `:tooling-adapter-generic`, and optional Java/Kotlin/KMP/Android/Groovy/Scala/Native adapters
- `:tooling-script`
- `:tooling-ui`
- `:tooling-testkit`

These modules are introduced in staged implementation batches. They are not represented by empty Gradle projects: each module is included only with its contract, build configuration, tests and dependency constraints. Existing `:tooling:*` modules remain the legacy implementation during migration and are not aliases for the new modules.

## Runtime boundary

The platform module is not an Android UI module. It must not depend on Activity/Service APIs, Compose, AGP implementation classes, or legacy JSON-RPC/Gson transport contracts. UI is isolated in `:tooling-ui`; Tooling API connection ownership and execution are isolated in `:tooling-runtime`.

The Tooling API client runtime remains subject to the documented Android ART feasibility PoC. The Gradle Daemon JVM and project task toolchains are separate runtime selections.

## Existing Gradle infrastructure

The repository's `gradle/` directory remains reserved for:

- `gradle/libs.versions.toml` — root Version Catalog.
- `gradle/wrapper/` — root Gradle Wrapper configuration.
- Other root Gradle infrastructure and shared build metadata.

The new project implementation lives in `gradle-tooling/`. Do not move or replace the Version Catalog or Wrapper files.
