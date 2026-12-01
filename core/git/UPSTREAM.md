# PuppyGit upstream synchronization

- Upstream repository: https://github.com/catpuppyapp/PuppyGit
- Upstream branch: `main`
- Synced upstream revision: `00657bd0ec6513b15ecc43e24676d0966464d97e`
- Upstream release metadata: `1.1.5.10` / versionCode `136` (application-only metadata is not copied into this library module).

## Synchronized files

- libgit2 1.9.7 headers: `src/main/jni/include/git2/common.h`, `version.h`
- Native dependency versions: OpenSSL `4.0.1`, libssh2 `1.11.1`, libgit2 `1.9.7` (matching PuppyGit upstream `00657bd0ec6513b15ecc43e24676d0966464d97e`).
- Android native build scripts use ZeroStudio NDK `29.0.14206865` and CMake `3.31.1`.
- Git24j/JNI leak and error-handling fixes: `j_mappers.c`, `j_odb.c`, `ppgit_libgit_two.c`
- Native build script: `lib_build_scripts/build_native_libs.sh` now builds libgit2 `1.9.7`, matching the checked-in headers.
- TLS trust store: `src/main/res/raw/cert_bundle_pem` and `CertMan.currentVersion = 15`.

## Preserved ZeroStudio integration

This is a selective upstream sync, not a wholesale replacement of PuppyGit's application module. ZeroStudio-specific Compose host/runtime initialization, library manifest/build configuration, native-library availability handling, editor integration, and the deliberate removal of TextMate integration are retained.

## Application source synchronization

The following upstream application changes were reviewed and selectively adapted to the library module:

- Recent-file filtering now refreshes after recent-file queries and removes deleted entries from the filtered list in `EditorInnerPage.kt`.
- The editor recent-file limit documentation is aligned with the actual file-history limit in `settings/Editor.kt`.
- Changelog text and locale string updates were synchronized where they do not depend on the standalone PuppyGit application shell.
- `DiffItemSaver.kt` keeps the ZeroStudio Compose-observable style cache and releases cached styles/highlighters when a syntax scope becomes invalid.

## Compatibility boundaries

- Keep the current three-argument `AnalyzeManager.insert/delete` contract. Style receivers continue to be bound by ZeroStudio's existing style-update dispatcher; do not add unsupported parameters to the editor API.
- Do not restore PuppyGit's TextMate integration (`TextMateUtil`, `TextMateLanguage`, TextMate assets or theme registry). ZeroStudio intentionally removed that integration and uses its own editor/Tree-sitter path.
- Preserve ZeroStudio's `core/git/build.gradle.kts`, CMake/prebuilt-library handling, JNI loader behavior, Compose host initialization, and editor integration instead of copying the standalone app configuration.
