# ZeroStudio Gradle Tooling Platform

This root-level Gradle subproject is the integration facade and composition root for ZeroStudio's next-generation Gradle platform.

- Gradle project path: `:gradle-tooling`
- Project directory: `gradle-tooling/`
- Architecture authority: [ARCHITECTURE.md](ARCHITECTURE.md)

The platform integrates with Gradle through the official Tooling API. It separates build execution, typed events, normalized models, local Workspace synchronization, technology contributors and Compose presentation.

## Physical module layout

- `:tooling-api` — stable contracts and error taxonomy.
- `:tooling-event` — typed event and progress streams.
- `:tooling-runtime` — Tooling API execution and connection lifecycle, plus all Workspace and TestKit business logic under `tooling-runtime/src/main/kotlin/`.
- `:tooling-model` — normalized Gradle models and Groovy/Kotlin DSL script intelligence.
- `:tooling-adapter` — one adapter project containing the SPI, generic Gradle contributor and all technology-specific contributors in separate packages.
- `:tooling-ui` — Compose presentation and build interaction.
- `:gradle-tooling` — platform facade and composition root.

Runtime, Workspace and TestKit are package-level business areas inside the single `:tooling-runtime` Gradle project. They are not separate Gradle modules or subprojects. All three areas' business implementation resides under `tooling-runtime/src/main/kotlin/`, separated by packages. The adapter SPI and all technology integrations likewise live in one `:tooling-adapter` Gradle project; they are package-level components, not independent Gradle projects. Script and normalized model functionality share `:tooling-model`.

The platform and Gradle-specialist projects are now included in the root multi-project build. Their `build.gradle.kts` files centralize plugins, project dependencies and SDK scopes. Implementation is staged by capability; module inclusion and dependency wiring do not claim that the corresponding IDE features are already implemented. Existing `:tooling:*` modules remain the legacy implementation during migration and are not aliases for the new modules.

## Gradle specialist projects

The following Gradle-specific projects are separate Gradle subprojects, each with its own `build.gradle.kts`:

- `:gradle-core`
- `:gradle-tooling-api`
- `:gradle-build`
- `:gradle-model`
- `:gradle-task`
- `:gradle-dsl`
- `:gradle-kotlin`
- `:gradle-groovy`
- `:gradle-declarative`
- `:gradle-script`
- `:gradle-dependency`
- `:gradle-plugin`
- `:gradle-diagnostics`
- `:gradle-cache`
- `:gradle-extension`
- `:gradle-compatibility`

All Gradle SDK artifacts use the shared `gradle-tooling = 9.9.4` Version Catalog key. The root Gradle Wrapper is also aligned to 9.9.4. AGP and KGP keep their independent version keys.

## Runtime boundary

The platform facade is not an Android UI module. It must not depend on Activity/Service APIs, Compose, AGP implementation classes, or legacy JSON-RPC/Gson transport contracts. UI is isolated in `:tooling-ui`; Tooling API connection ownership and execution are isolated in `:tooling-runtime`.

The Tooling API client runtime remains subject to the documented Android ART feasibility PoC. The Gradle Daemon JVM and project task toolchains are separate runtime selections.

## Existing Gradle infrastructure

The repository's `gradle/` directory remains reserved for:

- `gradle/libs.versions.toml` — root Version Catalog.
- `gradle/wrapper/` — root Gradle Wrapper configuration.
- Other root Gradle infrastructure and shared build metadata.

The new project implementation lives in `gradle-tooling/`. Do not move or replace the Version Catalog or Wrapper files.

## Documentation

The complete Gradle IDE product, architecture, SDK inventory, development roadmap, dependency policy and per-module responsibility documents are maintained in [`docs/README.md`](docs/README.md).
