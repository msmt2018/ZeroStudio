# ZeroStudio Gradle Tooling Platform

The Gradle IDE platform is managed as one directory group under `gradle-tooling/`. The root Android build remains the only Gradle settings/build root; this directory is not an included build and does not introduce a second wrapper or Version Catalog.

## Gradle project layout

- Parent facade project: `:gradle-tooling`
- Child projects: `:gradle-tooling:<module>`
- Physical project directory: `gradle-tooling/<module>/`
- Shared architecture and module documentation: `gradle-tooling/docs/`

### Platform projects

| Gradle project path | Directory | Responsibility |
|---|---|---|
| `:gradle-tooling` | `gradle-tooling/` | Facade and composition root |
| `:gradle-tooling:tooling-api` | `gradle-tooling/tooling-api/` | Stable ZeroStudio contracts |
| `:gradle-tooling:tooling-event` | `gradle-tooling/tooling-event/` | Typed events and progress streams |
| `:gradle-tooling:tooling-runtime` | `gradle-tooling/tooling-runtime/` | Tooling API lifecycle, execution, Workspace and TestKit |
| `:gradle-tooling:tooling-model` | `gradle-tooling/tooling-model/` | Normalized IDE models |
| `:gradle-tooling:tooling-adapter` | `gradle-tooling/tooling-adapter/` | Adapter SPI and technology contributors |
| `:gradle-tooling:tooling-ui` | `gradle-tooling/tooling-ui/` | Compose presentation |

### Gradle specialist projects

| Gradle project path | Directory | Responsibility |
|---|---|---|
| `:gradle-tooling:gradle-core` | `gradle-tooling/gradle-core/` | Gradle API boundary |
| `:gradle-tooling:gradle-tooling-api` | `gradle-tooling/gradle-tooling-api/` | Official Tooling API SDK wrapper |
| `:gradle-tooling:gradle-build` | `gradle-tooling/gradle-build/` | Build and settings models |
| `:gradle-tooling:gradle-model` | `gradle-tooling/gradle-model/` | Gradle model mapping |
| `:gradle-tooling:gradle-task` | `gradle-tooling/gradle-task/` | Task metadata and execution views |
| `:gradle-tooling:gradle-dsl` | `gradle-tooling/gradle-dsl/` | DSL-neutral contracts |
| `:gradle-tooling:gradle-kotlin` | `gradle-tooling/gradle-kotlin/` | Kotlin DSL integration |
| `:gradle-tooling:gradle-groovy` | `gradle-tooling/gradle-groovy/` | Groovy DSL integration |
| `:gradle-tooling:gradle-declarative` | `gradle-tooling/gradle-declarative/` | Declarative DSL integration |
| `:gradle-tooling:gradle-script` | `gradle-tooling/gradle-script/` | Script classpath, indexing and symbols |
| `:gradle-tooling:gradle-dependency` | `gradle-tooling/gradle-dependency/` | Dependency models and analysis |
| `:gradle-tooling:gradle-plugin` | `gradle-tooling/gradle-plugin/` | Plugin metadata and development |
| `:gradle-tooling:gradle-diagnostics` | `gradle-tooling/gradle-diagnostics/` | Problems and build diagnostics |
| `:gradle-tooling:gradle-cache` | `gradle-tooling/gradle-cache/` | Build Cache integration |
| `:gradle-tooling:gradle-extension` | `gradle-tooling/gradle-extension/` | Extension discovery and registration |
| `:gradle-tooling:gradle-compatibility` | `gradle-tooling/gradle-compatibility/` | Gradle/plugin/JDK compatibility |

Every child project has its own `build.gradle.kts`. Project dependencies use the nested Gradle paths shown above. The root `settings.gradle.kts` includes the parent and all children.

## Runtime and dependency boundaries

Workspace and TestKit business logic remain package-level areas under `tooling-runtime/src/main/kotlin/`; they are not separate Gradle projects. `gradleTestKit()` is test scope only. All technology contributors remain inside the single `:gradle-tooling:tooling-adapter` project, partitioned by packages.

The platform facade is not an Android UI module. It must not depend on Activity/Service APIs, Compose, AGP implementation classes, or legacy JSON-RPC/Gson transport contracts. UI is isolated in `:gradle-tooling:tooling-ui`; Tooling API connection ownership and execution are isolated in `:gradle-tooling:tooling-runtime`.

The Gradle SDK baseline and root wrapper are 9.9.4. AGP and KGP retain independent version keys. The root `gradle/` directory continues to own the shared Version Catalog and Wrapper configuration; neither is duplicated under `gradle-tooling/`.

Module inclusion and dependency wiring do not claim that all IDE capabilities are implemented or build-verified. The Tooling API client runtime remains subject to the documented Android ART feasibility PoC.

## Documentation

See [docs/README.md](docs/README.md) for product goals, architecture, SDK inventory, development roadmap, dependency policy and per-module responsibilities.
