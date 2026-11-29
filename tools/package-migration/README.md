# ZeroStudio package migration tool

This utility is a project-wide, format-agnostic **literal package-reference migrator** for the ZeroStudio repository. It is deliberately separate from the app's build and source code. Its defaults match the approved migration:

- Old package: `com.itsaky.androidide`
- New package: `com.zerostudio.idea`

It also renames matching package-directory sequences and package-bearing filenames. It does not execute a migration merely by being launched.

## Safety model

1. **Analyze first.** Default mode is read-only and writes a JSON audit report.
2. **Exact representation matching.** It rewrites these package spellings in textual file contents and path components:
   - `com.itsaky.androidide`
   - `com/itsaky/androidide`
   - `com_itsaky_androidide` (including common JNI exported-name prefixes)
   - `com-itsaky-androidide`
   - `com\.itsaky\.androidide` (escaped-dot properties/config forms)
   - `com::itsaky::androidide` (C++/Rust namespace-style paths)
   - URL-encoded dot/slash forms such as `com%2Eitsaky%2Eandroidide`
   - Java-style Unicode-escaped dots such as `com\u002eitsaky\u002eandroidide`
3. **No extension allowlist.** All files are examined, regardless of extension: Kotlin/Java, C/C++, headers, CMake, Gradle, XML, JSON, properties, YAML, Markdown, shell scripts, resource files and other text formats are included.
4. **Encoding safety.** UTF-8 and BOM-marked UTF-16 text is supported. Binary files are never text-rewritten. Unsupported/binary files are reported for review.
5. **Fail closed on collisions.** Existing destination files/directories, duplicate destinations, unreadable inputs and stale analysis results block application.
6. **Backups and atomic writes.** Changed files are backed up before replacement; text writes use temporary files and atomic rename. If application fails, the tool attempts to restore moved paths and backed-up content.
7. **Generated output is excluded by default.** Build/cache directories are excluded because they should be regenerated from source. Use `--include-generated` only when you intentionally need to inspect those outputs too. The migration tool's own `tools/package-migration/` directory and its generated JSON audit reports are excluded so the tool does not rewrite its own configured source package or mistake its report metadata for an application reference.
8. **No semantic guessing.** The tool does not invent class names, change unrelated package names, alter application identifiers other than the literal package references, or regenerate JNI declarations. It only replaces exact known spellings. Any additional custom encoding must be added explicitly and covered by tests.

## Usage

Requires Python 3.10 or newer; the utility uses only the Python standard library.

From the repository root:

```bash
# 1. Read-only analysis (default)
python3 tools/package-migration/migrate_package.py

# 2. Inspect package-migration-report.json.
# Resolve all BLOCK issues and review WARN entries.

# 3. Apply only after reviewing the plan
python3 tools/package-migration/migrate_package.py --apply

# Explicit invocation
python3 tools/package-migration/migrate_package.py \
  --root . \
  --old com.itsaky.androidide \
  --new com.zerostudio.idea \
  --report package-migration-report.json \
  --backup-dir .package-migration-backup \
  --apply
```

The tool never runs Gradle or edits project files unless `--apply` is supplied. The report contains every changed file, destination, replacement count, SHA-256 before/after hashes, path moves and issues.

## Validation required after migration

This utility is a deterministic text/path transformer, not a substitute for Android semantic validation. After applying a reviewed plan:

- Search the repository (including generated outputs if relevant) for every old spelling.
- Verify `namespace`, `applicationId`, Gradle convention/build logic, Manifest permissions/actions/provider authorities, resource references and reflection strings.
- Verify JNI exported names, `RegisterNatives`, `FindClass`, native descriptors, CMake source/include paths and packaged native libraries.
- Verify R8/ProGuard rules, service-loader files, templates, tests, sample projects and runtime-generated project templates.
- Run the repository's Gradle validation/build and targeted native builds on the supported ABIs.

A clean migration report means the planned literal replacements and path operations were applied; it does **not** prove the Android app is buildable or runtime-correct. Keep the backup until all validation passes.
