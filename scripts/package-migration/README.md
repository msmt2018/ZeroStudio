# Package migration utility

A reusable, format-agnostic package migration utility for Android/JVM repositories.

The utility contains **no built-in old or new package namespace**. Both values must be supplied by the caller, so the same script can migrate an entire repository or an individual module without editing the Python source.

## Command-line interface

Requires Python 3.10 or newer and only the standard library.

Run from the repository root:

```bash
# Analyze only; no files are changed
python3 scripts/package-migration/migrate_package.py \
  --root core/git \
  --old com.catpuppyapp.puppygit \
  --new com.zerostudio.idea.git

# Apply after reviewing the JSON report
python3 scripts/package-migration/migrate_package.py \
  --root core/git \
  --old com.catpuppyapp.puppygit \
  --new com.zerostudio.idea.git \
  --include-generated --apply
```

- `--old`: required source package namespace.
- `--new`: required destination package namespace.
- `--also-old`: optional additional source namespace; repeat the flag for multiple aliases.
- `--root`: scan root; defaults to the current directory.
- `--apply`: execute the migration. Without it, the tool only creates an analysis report.
- `--include-generated`: include eligible generated/cache directories. Gradle `build/` output directories remain excluded.

## GitHub Actions workflow

`.github/workflows/package-migration-tool.yml` passes its workflow inputs directly to the required `--old` and `--new` arguments. Package namespaces are not duplicated as Python defaults.

Workflow inputs:

- `migration_root`: repository-relative scan root; use `.` for the whole repository or a module path such as `core/git`.
- `old_package`: required old package namespace.
- `new_package`: required destination package namespace.
- `additional_old_package`: optional extra old namespace; leave empty when not needed.

For the Core Git migration, select branch `refactor/core-git-core-only` and provide:

- `migration_root`: `core/git`
- `old_package`: `com.catpuppyapp.puppygit`
- `new_package`: `com.zerostudio.idea.git`
- `additional_old_package`: empty

The workflow validates Python syntax and unit tests, runs the migration and residual scan, uploads JSON audit reports, and commits changes to the branch selected when dispatching the workflow.

## Coverage and safety

- Scans textual files independent of extension; supports UTF-8 and BOM-marked UTF-16.
- Rewrites dotted names, slash paths, JNI underscore forms, hyphenated forms, escaped dots, C++/Rust separators, URL-encoded forms and Java Unicode-escaped dots.
- Renames matching package path segments and package-bearing filenames.
- Safely merges package directories only when no file/type collision exists.
- Excludes `.git`, migration backups, Python caches, Gradle build outputs, shared libraries (`.so`), archives (`.zip`, `.jar`), media and document formats.
- Does not patch binary or unsupported-encoding content. Recognized old-package byte strings in non-excluded binary files block migration.
- Creates backups before applying content changes and writes a JSON report with hashes, replacement counts, path moves and issues.
- Re-runs the same scan after applying and fails if recognized old-package references or paths remain.

A clean text/path audit does not prove Android build correctness. After migration, validate Gradle namespaces, manifests, resources, reflection/service-loader strings, R8/ProGuard rules, JNI exports and descriptors, CMake paths, native libraries, supported ABIs, builds and tests.
