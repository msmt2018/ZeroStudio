#!/usr/bin/env bash
# Migrate the extracted Git module's source/JNI identity to ZeroStudioGit.
# This is intentionally scoped to source/package identifiers and build identity;
# user data keys, repository directory names, and upstream attribution are preserved.
set -euo pipefail

ROOT="$(git rev-parse --show-toplevel)"
cd "$ROOT"

python3 - <<'PY'
import subprocess
from pathlib import Path

pathspecs = ["*.kt", "*.java", "*.kts", "*.xml", "*.pro", "*.c", "*.h", "*.json", "*.sh"]
patterns = [
    b"com.catpuppyapp.puppygit",
    b"com/catpuppyapp/puppygit",
    b"Java_com_catpuppyapp_puppygit_",
]
files = set()
for pattern in patterns:
    result = subprocess.run(
        ["git", "grep", "-I", "-l", "-z", "-e", pattern.decode(), "--", *pathspecs],
        check=False,
        stdout=subprocess.PIPE,
    )
    if result.returncode not in (0, 1):
        raise SystemExit(result.returncode)
    files.update(item.decode() for item in result.stdout.split(b"\0") if item)

replacements = (
    (b"com.catpuppyapp.puppygit", b"com.zerostudio.idea.git"),
    (b"com/catpuppyapp/puppygit", b"com/zerostudio/idea/git"),
    (b"Java_com_catpuppyapp_puppygit_", b"Java_com_zerostudio_idea_git_"),
)
for name in sorted(files):
    path = Path(name)
    data = path.read_bytes()
    updated = data
    for old, new in replacements:
        updated = updated.replace(old, new)
    updated = updated.replace(b"com.zerostudio.idea.git.play.pro", b"com.zerostudio.idea.git")
    if updated != data:
        path.write_bytes(updated)

# The Android library namespace is the stable package root, not the old app namespace suffix.
gradle = Path("core/git/build.gradle.kts")
text = gradle.read_text()
text = text.replace(
    'val packageName = "com.zerostudio.idea.git.play.pro"',
    'val packageName = "com.zerostudio.idea.git"',
)
gradle.write_text(text)

# Keep the JNI shared-object identity ZeroStudio-owned.
cmake = Path("core/git/CMakeLists.txt")
text = cmake.read_text().replace("project(puppygit C)", "project(zerostudiogit C)")
cmake.write_text(text)

loader = Path("core/git/src/main/java/com/catpuppyapp/puppygit/jni/LibLoader.java")
if not loader.exists():
    loader = Path("core/git/src/main/java/com/zerostudio/idea/git/jni/LibLoader.java")
text = loader.read_text().replace('System.loadLibrary("puppygit")', 'System.loadLibrary("zerostudiogit")')
loader.write_text(text)

# Rename only build-workspace labels, not user-visible or persisted PuppyGit data.
for path in Path("core/git/lib_build_scripts").glob("*.sh"):
    text = path.read_text()
    text = text.replace("puppylibsbuild", "zerostudiogitbuild")
    text = text.replace("puppygit", "zerostudiogit")
    path.write_text(text)
PY

move_package_tree() {
  local source="$1"
  local destination="$2"
  if [[ -d "$source" ]]; then
    mkdir -p "$(dirname "$destination")"
    if [[ -e "$destination" ]]; then
      echo "Refusing to merge into existing package tree: $destination" >&2
      exit 4
    fi
    git mv "$source" "$destination"
  fi
}

move_package_tree \
  core/git/src/main/java/com/catpuppyapp/puppygit \
  core/git/src/main/java/com/zerostudio/idea/git
move_package_tree \
  core/git/src/test/java/com/catpuppyapp/puppygit \
  core/git/src/test/java/com/zerostudio/idea/git
move_package_tree \
  core/git/schemas/com.catpuppyapp.puppygit.data.AppDatabase \
  core/git/schemas/com.zerostudio.idea.git.data.AppDatabase

if git grep -n -I -e 'com.catpuppyapp.puppygit' -e 'com.zerostudio.idea.git.play.pro' -- '*.kt' '*.java' '*.kts' '*.xml' '*.pro' '*.c' '*.h' '*.json'; then
  echo "Old Java/Kotlin package identifier remains in tracked source/configuration." >&2
  exit 5
fi

if ! grep -Fq 'project(zerostudiogit C)' core/git/CMakeLists.txt; then
  echo "JNI CMake target was not renamed." >&2
  exit 6
fi
if ! grep -Fq 'System.loadLibrary("zerostudiogit")' core/git/src/main/java/com/zerostudio/idea/git/jni/LibLoader.java; then
  echo "Java loader does not load libzerostudiogit.so." >&2
  exit 7
fi

echo "ZeroStudioGit package and JNI source migration completed."
