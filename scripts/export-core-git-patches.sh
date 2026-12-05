#!/usr/bin/env bash
# Export the ZeroStudio core/git delta as a complete, author-preserving mail patch series.
# Run from the repository root:
#   BASE_COMMIT=4fbb943510b6bfe979ccbc6d294e7b243a4eec3a \
#   TARGET_REF=refactor/core-git-core-only bash scripts/export-core-git-patches.sh

set -euo pipefail

REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT"

BASE_COMMIT="${BASE_COMMIT:-4fbb943510b6bfe979ccbc6d294e7b243a4eec3a}"
TARGET_REF="${TARGET_REF:-HEAD}"
OUTPUT_DIR="${OUTPUT_DIR:-$REPO_ROOT/core/git/patch/generated}"

git rev-parse --verify "$BASE_COMMIT^{commit}" >/dev/null
git rev-parse --verify "$TARGET_REF^{commit}" >/dev/null
if ! git merge-base --is-ancestor "$BASE_COMMIT" "$TARGET_REF"; then
  echo "BASE_COMMIT must be an ancestor of TARGET_REF." >&2
  exit 2
fi

rm -rf "$OUTPUT_DIR"
mkdir -p "$OUTPUT_DIR"

git format-patch \
  --binary \
  --full-index \
  --no-renames \
  --no-signature \
  --output-directory "$OUTPUT_DIR" \
  "$BASE_COMMIT..$TARGET_REF" \
  -- core/git ':(exclude)core/git/patch/**'

shopt -s nullglob
patches=("$OUTPUT_DIR"/*.patch)
if (("${#patches[@]}" == 0)); then
  echo "No core/git commits found in the selected range." >&2
  exit 3
fi

# Verify that the generated series can be applied to the declared baseline.
tmp_worktree="$(mktemp -d)"
cleanup() {
  git worktree remove --force "$tmp_worktree" >/dev/null 2>&1 || true
  rm -rf "$tmp_worktree"
}
trap cleanup EXIT

git worktree add --detach "$tmp_worktree" "$BASE_COMMIT" >/dev/null
# git am preserves author metadata but needs an explicit committer identity in CI.
git -C "$tmp_worktree" config user.name "ZeroStudio Patch Verification"
git -C "$tmp_worktree" config user.email "patch-verification@zerostudio.invalid"
git -C "$tmp_worktree" am --3way "${patches[@]}" >/dev/null
echo "Exported and verified ${#patches[@]} core/git patches in: $OUTPUT_DIR"
