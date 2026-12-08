# PuppyGit native Git core synchronization

- Upstream repository: https://github.com/msmt2018/PuppyGit
- Upstream branch: `main`
- Synced upstream revision: `01005ebcaa377818ee89e378cac88134e280b9d9`
- Upstream release metadata: `1.1.5.10` / versionCode `136` (application-only metadata is not copied into this library module).

## Native dependency versions

| Component | Version |
|---|---:|
| libgit2 | 1.9.7 |
| libssh2 | 1.11.1 |
| OpenSSL | 4.1.1 |
| openssl-cmake | 4.1.0 |
| Android NDK | 29.0.14206865 |
| CMake | 3.31.1 |

The native dependency source versions, checked-in libgit2 headers, and native build scripts must remain synchronized. Do not silently downgrade a dependency to an older PuppyGit snapshot. Run `python3 scripts/update-core-git-dependencies.py` to query the latest stable GitHub releases and update the native source pins in both build scripts and this table. Use `--check` for a read-only check. Android NDK and CMake toolchain versions are intentionally managed separately and are not changed by this updater.

## Preserved core assets and interfaces

- Git24j Java bindings and JNI bridge.
- libgit2, libssh2 and OpenSSL native build integration.
- TLS CA bundle: `src/main/res/raw/cert_bundle_pem`.
- SSH host-key database: `src/main/res/raw/known_hosts`.
- `CertMan`: bundled and user CA certificate loading.
- `Lg2HomeUtils`: libgit2 home directory and known-hosts management.
- `SshKnownHostRequestQueue`: UI-independent pending host-verification requests.
- Git domain DTOs, including commit, branch, remote, submodule and diff metadata.
- Signed-commit metadata (`CommitDto.isSigned`) and the Git24j JNI implementation for `git_commit_create_with_signature`.

## Application-layer exclusion

This module is a Git engine/library, not the PuppyGit application. Its source must not reintroduce:

- Activity, Fragment, screen, navigation, or application lifecycle owners.
- Compose UI widgets, themes, dialogs, notifications, or Toast presentation.
- PuppyGit file manager, text editor, code editor, syntax-highlighting UI, or editor state.
- PuppyGit-specific embedded HTTP server, automation service, receivers, or providers.
- UI graph layout or editor-specific Diff rendering state.

The host application owns repository screens, Git operation workflows, confirmation dialogs, file/text editing, diff presentation, and all localized UI. The Git library exposes data and operation results rather than rendering them.

## Diff and commit model boundary

- `GitDiffModels.kt` contains raw Git diff metadata, hunks and lines only.
- Diff calculation remains a Git operation; syntax highlighting, inline comparison styling, image previews, and rendering belong to the ZeroStudio editor.
- `CommitDto` contains commit metadata, parent OIDs, and the presence of a `gpgsig` header. Commit graph layout is derived by the host app.
- OpenPGP provider binding, key selection, signing prompts, commit signing orchestration, verification presentation, and re-signing workflows remain application-layer responsibilities. The native Git24j bridge exposes the signed-commit creation primitive.
- SSH unknown-host verification is surfaced as queued data; the library never displays a dialog.

## Upstream synchronization rules

- Review upstream native dependency updates and security fixes before syncing.
- Do not copy PuppyGit application resources, Activities, Compose UI, editor implementations, or app-specific manifest declarations.
- Keep ZeroStudio's native library loading, ABI configuration, CMake integration, and build workflow.
- Keep `cert_bundle_pem` and `known_hosts` synchronized with the reviewed upstream files. Increment the CA bundle version only when the bundled CA content changes.
