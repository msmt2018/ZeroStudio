# ZeroStudio Gradle Platform

This root-level Gradle subproject is the long-term foundation for the next-generation Gradle build and IDE integration platform.

It is deliberately separate from the existing `tooling/` implementation. The existing `tooling/` modules remain the current production path during migration; this module defines the new architecture and will receive the replacement implementation incrementally.

## Goals

- Integrate the official Gradle Tooling API as the primary IDE-facing Gradle integration.
- Provide one execution lifecycle for builds, tasks, tests, cancellation, output, progress, and diagnostics.
- Import generic Gradle builds without requiring Android, Java, or Kotlin project DTOs.
- Build a local, dynamic Workspace model from Gradle models and optional technology contributors.
- Add Android/AGP, Java, Kotlin, Kotlin Multiplatform, Groovy, Scala, Spring Boot, and third-party integrations as isolated capabilities.
- Support Gradle Wrapper/distributions, Gradle User Home, JVM selection, daemon compatibility, dependency/artifact models, and Gradle script intelligence.
- Validate Android ART hosting of the Tooling API client through an explicit device PoC instead of assuming DEX conversion implies runtime compatibility.

## Module boundary

`:gradle` is a Kotlin/JVM library module. It must not depend on Android UI, Activity/Service APIs, Compose, AGP implementation classes, or the legacy `tooling/api` RPC contracts.

The module is intentionally introduced without pinning a Tooling API dependency. The client library version, its runtime dependencies, and the selected ART/JVM backend must be decided by the compatibility PoC and version policy documented in [ARCHITECTURE.md](ARCHITECTURE.md).

## Architecture and delivery plan

See [ARCHITECTURE.md](ARCHITECTURE.md) for subsystem boundaries, contracts, package map, migration stages, compatibility strategy, and acceptance criteria.

## Existing Gradle infrastructure

The `gradle/` directory already contains the repository Version Catalog, Gradle Wrapper files, and local build artifacts. This subproject coexists with those files:

- `gradle/libs.versions.toml` remains the root Version Catalog.
- `gradle/wrapper/` remains the root Wrapper configuration.
- `gradle/build.gradle.kts` defines the `:gradle` subproject.
- `gradle/src/` is reserved for the new platform implementation.

Do not move or replace the existing Version Catalog or Wrapper files as part of this module's implementation.
