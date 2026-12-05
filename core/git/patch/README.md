# ZeroStudio Git core patch series

This directory stores the reproducible patch series for the standalone `core/git` module.

## Provenance

- Upstream project: https://github.com/catpuppyapp/PuppyGit
- Upstream branch: `main`
- Upstream source revision recorded by the module: `00657bd0ec6513b15ecc43e24676d0966464d97e`
- ZeroStudio import baseline: `4fbb943510b6bfe979ccbc6d294e7b243a4eec3a`
- Refactor branch: `refactor/core-git-core-only`

The baseline is a selective import/integration point in ZeroStudio, not a PuppyGit commit. Patches therefore retain the `core/git/...` paths and must be applied to that baseline (or an equivalent ZeroStudio tree), not directly to an unmodified PuppyGit checkout.

## Generate patches

Run from a full local clone with the relevant Git objects available:

```bash
git fetch origin refactor/core-git-core-only
BASE_COMMIT=4fbb943510b6bfe979ccbc6d294e7b243a4eec3a \
TARGET_REF=origin/refactor/core-git-core-only \
bash scripts/export-core-git-patches.sh
```

The exporter writes the mail-format patch series to `core/git/patch/generated/`. It uses `git format-patch --binary --full-index` and verifies the series by applying it with `git am --3way` to a temporary worktree at the declared baseline.

The exporter deliberately excludes `core/git/patch/**` from its source diff. This prevents the generated patch files and this README from recursively appearing inside the patch series. GitHub's commit API may omit large-file and binary patch bodies, so do not substitute API-generated partial patches for this complete local export.

The `Export Core Git Patch Series` GitHub Actions workflow runs on relevant changes to this README/exporter on `refactor/core-git-core-only`, and can also be started manually from the Actions page. It uploads the verified series as an artifact and commits generated `*.patch` files back to this branch.

## Apply patches

From a clean checkout at the declared baseline:

```bash
git am --3way core/git/patch/generated/*.patch
```

Abort an in-progress application with `git am --abort`.

Do not apply this series directly to PuppyGit's original application tree without first mapping the module paths. No path rewriting is performed.
