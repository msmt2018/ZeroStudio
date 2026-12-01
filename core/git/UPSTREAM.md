# PuppyGit upstream synchronization

- Upstream repository: https://github.com/msmt2018/PuppyGit
- Upstream branch: `main`
- Synced upstream revision: `00657bd0ec6513b15ecc43e24676d0966464d97e`
- Upstream release metadata: `1.1.5.10` / versionCode `136` (application-only metadata is not copied into this library module).

## Synchronized files

- libgit2 1.9.7 headers: `src/main/jni/include/git2/common.h`, `version.h`
- Git24j/JNI leak and error-handling fixes: `j_mappers.c`, `j_odb.c`, `ppgit_libgit_two.c`
- Native build script: `lib_build_scripts/build_native_libs.sh` now builds libgit2 `1.9.7`, matching the checked-in headers.
- TLS trust store: `src/main/res/raw/cert_bundle_pem` and `CertMan.currentVersion = 15`.

## Preserved ZeroStudio integration

This is a selective upstream sync, not a wholesale replacement of PuppyGit's application module. ZeroStudio-specific Compose host/runtime initialization, library manifest/build configuration, native-library availability handling, editor integration, and the deliberate removal of TextMate integration are retained.