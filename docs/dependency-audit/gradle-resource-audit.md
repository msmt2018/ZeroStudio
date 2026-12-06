# Gradle Dependency and Android Resource Audit

This workflow combines three complementary analyses. It is manual-only and does
not edit dependency declarations or automatically remove resources.

## 1. Dependency Analysis Gradle Plugin

The root build applies the plugin ID com.autonomousapps.dependency-analysis
and runs:

    ./gradlew buildHealth

It analyzes module dependency declarations and reports unused dependencies,
used transitive dependencies that should be declared directly, incorrect
configurations (api / implementation / compileOnly), unused annotation
processors and selected redundant plugins. It emits machine-readable advice
as well as console output.

This is the primary source for module-level dependency usage. It is not an
APK byte-size attribution engine and does not replace inspecting the final
variant runtime classpath and packaged APK.

## 2. Android Lint: cross-module UnusedResources

The app module enables:

    android {
      lint {
        checkDependencies = true
      }
    }

The audit invocation runs:

    ./gradlew :core:app:lintDebug -Pzero.audit.unusedResourcesOnly=true

checkDependencies is important for resources declared in Android library
modules but consumed by the app or another dependent module. Lint findings are
still candidates: dynamic resource lookup, reflection, generated resource names
and runtime-loaded features can require explicit keep rules or manual review.

## 3. R8 + resource shrinking

Normal release behavior is preserved by default. Only the audit invocation:

    ./gradlew :core:app:assembleRelease -Pzero.audit.enableResourceShrinking=true

enables both minification and resource shrinking, using
proguard-android-optimize.txt and the app's proguard-rules.pro.

Inspect:

- core/app/build/outputs/mapping/release/resources.txt
- core/app/build/outputs/mapping/release/mapping.txt
- core/app/build/outputs/mapping/release/usage.txt

The resource shrinker diagnostic explains reachability and resources removed
from this particular release build. It is stronger evidence than static text
search alone, but it does not replace runtime smoke testing across app flows,
locales, dynamic features and reflection-based access.

## 4. Version Catalog Update Plugin

The root build applies plugin ID nl.littlerobots.version-catalog-update.

The interactive candidate task is optional:

    ./gradlew versionCatalogUpdate --interactive

It creates a reviewable update candidate file; it does not apply the candidate.
The plugin is useful for formatting/sorting the root catalog and checking
available version updates. It is not the dependency-usage analyzer and does
not by itself prove that a library alias is unused. Alias usage must be
correlated with Gradle build scripts, convention plugins, build logic,
composite builds and generated accessors.

The repository contains independent/composite Gradle builds and additional
catalogs. The root plugin's default task covers the root catalog; each
independent build/catalog must be audited in its own Gradle context or explicitly
registered as an additional catalog. Do not assume the root task covers every
TOML file in the repository.

## Interpretation and cleanup policy

- Dependency-analysis advice is module/configuration-aware. Review published
  library API contracts before removing or changing api dependencies.
- Lint UnusedResources findings should be reviewed with cross-module
  dependencies enabled.
- R8 resources.txt is variant-specific and should be retained with the APK
  hash and build variant.
- Do not remove a dependency or resource if the corresponding analysis stage
  failed to resolve the project or compile the relevant variant.
- Keep unresolved dependencies, build errors and analysis exclusions in the
  report; never translate them into unused.
- Generated reports are uploaded as a 30-day Actions artifact. No cleanup patch
  is applied automatically.

## Current repository caveats

The checked-in app currently has release.isMinifyEnabled = false. The audit
uses a Gradle property to enable minification/resource shrinking only for the
audit invocation, so the ordinary release build remains unchanged.

The workflow is based on the project's current CI toolchain (JDK 21, Gradle
9.6.0, Android API 37.1, NDK r29, CMake 3.31.1 and the web UI toolchain).
If Gradle dependency resolution fails, fix that first and rerun the audit.
