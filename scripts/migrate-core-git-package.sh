#!/usr/bin/env bash
# Migrate the extracted Git module's source/JNI identity to ZeroStudioGit.
# Preserve user data keys, repository directory names, and upstream attribution.
set -euo pipefail

ROOT="$(git rev-parse --show-toplevel)"
cd "$ROOT"

# Rewrite package declarations, resource references, and JNI symbol names in
# tracked core:git source/configuration files. NUL delimiters preserve spaces.
mapfile -d '' -t package_files < <(
  git grep -Ilz \
    -e 'com.catpuppyapp.puppygit' \
    -e 'Java_com_catpuppyapp_puppygit_' \
    -- core/git || true
)
for file in "${package_files[@]}"; do
  perl -pi -e '
    s/\Qcom.catpuppyapp.puppygit\E/com.zerostudio.idea.git/g;
    s/\Qcom\/catpuppyapp\/puppygit\E/com\/zerostudio\/idea\/git/g;
    s/\QJava_com_catpuppyapp_puppygit_\E/Java_com_zerostudio_idea_git_/g;
    s/\Qcom.zerostudio.idea.git.play.pro\E/com.zerostudio.idea.git/g;
  ' "$file"
done

# Keep the native build identity consistent with System.loadLibrary().
sed -i 's/project(puppygit C)/project(zerostudiogit C)/' core/git/CMakeLists.txt
for file in core/git/lib_build_scripts/*.sh; do
  [[ -f "$file" ]] || continue
  sed -i \
    -e 's/puppylibsbuild/zerostudiogitbuild/g' \
    -e 's/puppygit/zerostudiogit/g' \
    "$file"
done

# Move the Java/Kotlin package roots without merging unrelated trees.
move_package_tree() {
  local source="$1"
  local destination="$2"
  if [[ -d "$source" ]]; then
    if [[ -e "$destination" ]]; then
      echo "Refusing to merge into existing package tree: $destination" >&2
      return 4
    fi
    mkdir -p "$(dirname "$destination")"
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

loader=core/git/src/main/java/com/zerostudio/idea/git/jni/LibLoader.java
if [[ ! -f "$loader" ]]; then
  echo "Migrated LibLoader.java was not found at $loader" >&2
  exit 6
fi
sed -i 's/System.loadLibrary("puppygit")/System.loadLibrary("zerostudiogit")/' "$loader"

# Fail if any stale Java/Kotlin package or JNI identity remains in source.
if git grep -n -I \
  -e 'com.catpuppyapp.puppygit' \
  -e 'com/catpuppyapp/puppygit' \
  -e 'Java_com_catpuppyapp_puppygit_' \
  -e 'com.zerostudio.idea.git.play.pro' \
  -- 'core/git/**/*.kt' 'core/git/**/*.java' 'core/git/**/*.kts' \
     'core/git/**/*.xml' 'core/git/**/*.pro' 'core/git/**/*.c' 'core/git/**/*.h'; then
  echo "Old Java/Kotlin package or JNI identifier remains in core/git." >&2
  exit 5
fi

grep -Fq 'project(zerostudiogit C)' core/git/CMakeLists.txt
grep -Fq 'System.loadLibrary("zerostudiogit")' "$loader"

echo "ZeroStudioGit package and JNI source migration completed."
