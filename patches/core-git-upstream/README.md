# ZeroStudio core/git upstream patch series

This directory contains the reproducible exporter for the custom changes made after the PuppyGit source snapshot was imported into ZeroStudio.

## Provenance

- Upstream repository: https://github.com/catpuppyapp/PuppyGit
- Upstream branch: `main`
- Upstream source revision recorded by the module: `00657bd0ec6513b15ecc43e24676d0966464d97e`
- ZeroStudio import/snapshot baseline: `4fbb943510b6bfe979ccbc6d294e7b243a4eec3a`
- Source branch: `refactor/core-git-core-only`

The ZeroStudio baseline is a selective module import and integration point, not the original PuppyGit repository commit itself. Therefore the exported patches retain ZeroStudio's repository-relative `core/git/...` paths. They are intended to be applied to that imported ZeroStudio baseline (or an equivalent tree with the same paths), not directly to an unmodified PuppyGit checkout whose source paths are under `app/src/main/...`.

## Generate the complete patch files

The GitHub REST commit API omits patch bodies for large files and binary assets. For that reason, partial API-generated patches are deliberately not checked in. Generate the authoritative series from a full local Git object database instead:

```bash
git fetch origin refactor/core-git-core-only
BASE_COMMIT=4fbb943510b6bfe979ccbc6d294e7b243a4eec3a \
TARGET_REF=origin/refactor/core-git-core-only \
bash scripts/export-core-git-patches.sh
```

The exporter uses `git format-patch --binary --full-index`, preserving each commit's author, date, subject/body, file paths, executable modes, and binary changes. It then creates a temporary worktree at the baseline and runs `git am --3way` to verify that the generated series applies cleanly.

## Apply the generated series

From a clean checkout at the declared baseline:

```bash
git am --3way patches/core-git-upstream/generated/*.patch
```

To undo an in-progress application:

```bash
git am --abort
```

To inspect provenance before applying:

```bash
git am --show-current-patch=diff
git log --format=fuller -- patches/core-git
```

Do not apply this series directly to PuppyGit's original application tree without first mapping the `core/git/` paths to the intended module layout. No path rewriting is performed by the exporter.
