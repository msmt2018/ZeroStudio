# ZeroStudio Gradle Tooling Platform

This root-level Gradle subproject is the integration facade and composition root for ZeroStudio's next-generation Gradle platform.

- Gradle project path: `:gradle-tooling`
- Project directory: `gradle-tooling/`
- Architecture authority: [ARCHITECTURE.md](ARCHITECTURE.md)

The platform integrates with Gradle through the official Tooling API. It separates build execution, typed events, normalized models, local Workspace synchronization, technology contributors and Compose presentation.

## Physical module layout

- `:tooling-api` — stable contracts and error taxonomy.
- `:tooling-event` — typed event and progress streams.
- `:tooling-runtime` — Tooling API execution and connection lifecycle.
- `:tooling-runtime:workspace` — local Workspace, import, persistence and incremental synchronization.
- `:tooling-runtime:testkit` — fixtures, fake backends, compatibility and architecture tests for the Runtime/Workspace group.
- `:tooling-model` — normalized Gradle models and Groovy/Kotlin DSL script intelligence.
- `:tooling-adapter` — one adapter project containing the SPI, generic Gradle contributor and all technology-specific contributors in separate packages.
- `:tooling-ui` — Compose presentation and build interaction.
- `:gradle-tooling` — platform facade and composition root.

The Runtime, Workspace and TestKit projects form one module group under `tooling-runtime/`. The adapter SPI and all technology integrations live in one `:tooling-adapter` Gradle project; they are package-level components, not independent Gradle projects. Script and normalized model functionality share `:tooling-model`.

These projects are introduced in staged implementation batches. Do not add empty Gradle projects. Each project must be included with its contract, build configuration, tests and dependency constraints. Existing `:tooling:*` modules remain the legacy implementation during migration and are not aliases for the new modules.

## Runtime boundary

The platform facade is not an Android UI module. It must not depend on Activity/Service APIs, Compose, AGP implementation classes, or legacy JSON-RPC/Gson transport contracts. UI is isolated in `:tooling-ui`; Tooling API connection ownership and execution are isolated in `:tooling-runtime`.

The Tooling API client runtime remains subject to the documented Android ART feasibility PoC. The Gradle Daemon JVM and project task toolchains are separate runtime selections.

## Existing Gradle infrastructure

The repository's `gradle/` directory remains reserved for:

- `gradle/libs.versions.toml` — root Version Catalog.
- `gradle/wrapper/` — root Gradle Wrapper configuration.
- Other root Gradle infrastructure and shared build metadata.

The new project implementation lives in `gradle-tooling/`. Do not move or replace the Version Catalog or Wrapper files.
