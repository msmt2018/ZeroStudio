# ZeroStudio package migration tool

A repository-wide, format-agnostic migration utility for moving every known reference to the former AndroidIDE package namespace into the approved ZeroStudio namespace.

- Destination namespace: `com.zerostudio.idea`
- Legacy source namespaces: `com.zerostudio.idea` and `com.zerostudio.idea`. Both migrate to `com.zerostudio.idea` by default.

The migration covers file contents, directory components, filenames, workflow definitions, build logic, scripts, tests, documentation, templates, resources, native sources and generated outputs.

## Coverage

1. **All textual files, regardless of extension.** UTF-8 and BOM-marked UTF-16 are supported. There is no source-extension allowlist.
2. **Multiple legacy namespaces.** Both `com.zerostudio.idea` and `com.zerostudio.idea` are migrated to `com.zerostudio.idea` by default. The `--also-old` option can add further legacy package names.
3. **Known representations.** Dotted package names, slash paths, JNI underscores, hyphenated names, escaped dots, C++/Rust namespace separators, URL-encoded forms and Java Unicode-escaped dots are rewritten.
4. **Safe package-directory merge.** If the destination package directory already exists, source entries are merged recursively without overwriting. Any same-path file or file/directory type collision blocks the migration. Empty Python `__pycache__` directories are always excluded, including generated-file scans.
5. **Directory and filename migration.** Matching package path segments and package-bearing filename components are renamed, including nested paths and the migration tool, tests, README and workflow themselves.
6. **Generated files.** The workflow enables generated-output scanning, but Gradle output directories named `build` are excluded. A source package directory named `build` beneath a `src/` tree remains included (for example, `src/main/java/.../actions/build`). Other generated/cache directories follow the `--include-generated` setting.
7. **Media/document exclusion.** Image, video and document files are completely ignored by extension, including common raster/vector image formats, video containers, PDF, Microsoft Office, OpenDocument, RTF and EPUB. Excluded files are not opened, scanned, rewritten, renamed or treated as blocking binary issues.
8. **Packaged archive exclusion.** `.zip` and `.jar` archives are completely ignored, including archive filenames containing the old namespace. Their binary payloads are not opened, scanned or rewritten, and stale package strings inside prebuilt/vendor archives do not block source migration.
9. **Shared-library exclusion.** Every file whose suffix is `.so` (case-insensitive) is completely ignored: no content read, binary scan, filename rename or migration blocking issue.
10. **Other binary safety.** Other binary/unsupported-encoding files are never patched. A recognizable legacy package byte sequence in such a file blocks migration and requires rebuilding or manual review.
11. **Repository metadata.** Git's internal `.git` directory is excluded because it is not a working-tree source tree. Backups and audit reports are stored outside the checkout by the workflow.
12. **No self-exclusion.** The migration utility, its tests, README and workflow are part of the scan; only the explicit `.git`, backup, `build/`, `.so`, `.zip`, `.jar`, media and document exclusions apply.

## Safety model

- Default execution is analysis-only.
- Existing destination collisions, unreadable files, stale content hashes and binary payload references block application.
- Changed files are backed up before atomic replacement.
- A JSON audit report records changed files, path moves, hashes, replacement counts and issues.
- Post-apply verification reruns the same content/path scan and fails if recognized legacy references remain.

## Usage

Requires Python 3.10 or newer and only the standard library.

From the repository root:

```bash
# Analyze without changing the checkout
python3 tools/package-migration/migrate_package.py

# Apply after reviewing the audit report
python3 tools/package-migration/migrate_package.py --include-generated --apply
```

The default audit report is written outside the checkout so it cannot become a false-positive migration input. The GitHub Actions workflow also writes its report and backups under the runner temporary directory.

## Workflow

`.github/workflows/package-migration-tool.yml` is triggered manually through `workflow_dispatch`. Select the branch containing the workflow when starting the run. The selected branch is checked out and receives the migration commit.

The workflow inputs allow the same migration utility to target either the complete repository or one module:

- `migration_root`: repository-relative scan root; use `.` for the complete repository.
- `old_package`: legacy package namespace to replace.
- `new_package`: destination package namespace.
- `additional_old_package`: optional extra legacy namespace; leave empty when migrating only the primary package.

For the Core Git module package migration, run the workflow with:

- Branch: `refactor/core-git-core-only`
- `migration_root`: `core/git`
- `old_package`: `com.catpuppyapp.puppygit`
- `new_package`: `com.zerostudio.idea.git`
- `additional_old_package`: empty

The workflow validates the migration utility, runs its safety tests, scans and migrates the selected source tree, verifies recognized package/path leftovers, uploads the audit report, and commits the result to the selected branch. Reports and backups are stored under the runner temporary directory. It does not create a pull request.

## Required Android validation

A clean text/path audit is not proof of Android build correctness. After migration, validate:

- Gradle namespaces, application IDs and convention plugins;
- Manifest permissions, actions, provider authorities and resource references;
- reflection strings, service loaders, R8/ProGuard rules and generated project templates;
- JNI exports, `RegisterNatives`, `FindClass`, descriptors, CMake paths and packaged native libraries;
- Gradle builds and native builds for supported ABIs.

Keep the audit artifact and backups until build and runtime validation pass.
