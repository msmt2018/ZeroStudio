#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
PREBUILT_DIR="$PROJECT_DIR/prebuilt"
HEADER_FILE="$PROJECT_DIR/include/sweetline/c_sweetline.h"
PLATFORMS="windows,linux,macos,ios,android,wasm"
REQUIRE_STATIC_SDK=0

usage() {
  cat <<'EOF'
Usage:
  scripts/verify-native-abi.sh [options]

Options:
  --prebuilt-dir <dir>   Path to prebuilt directory (default: <repo>/prebuilt)
  --header <file>        Path to c_sweetline.h (default: <repo>/include/sweetline/c_sweetline.h)
  --platforms <csv>      Comma-separated platforms or "all"
                         Supported: windows,linux,macos,ios,android,wasm,ohos
                         Default: windows,linux,macos,ios,android,wasm
  --require-static-sdk   Also require desktop static libraries & Windows import library
  -h, --help             Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --prebuilt-dir)
      PREBUILT_DIR="$2"
      shift 2
      ;;
    --header)
      HEADER_FILE="$2"
      shift 2
      ;;
    --platforms)
      PLATFORMS="$2"
      shift 2
      ;;
    --require-static-sdk)
      REQUIRE_STATIC_SDK=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown argument: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

if [[ "$PLATFORMS" == "all" ]]; then
  PLATFORMS="windows,linux,macos,ios,android,wasm,ohos"
fi

if [[ ! -f "$HEADER_FILE" ]]; then
  echo "Header not found: $HEADER_FILE" >&2
  exit 1
fi

resolve_tool() {
  local base="$1"
  local candidate=""
  if candidate="$(command -v "$base" 2>/dev/null || true)" && [[ -n "$candidate" ]]; then
    echo "$candidate"
    return 0
  fi
  if command -v xcrun >/dev/null 2>&1; then
    if candidate="$(xcrun --find "$base" 2>/dev/null || true)" && [[ -n "$candidate" ]]; then
      echo "$candidate"
      return 0
    fi
  fi
  for ver in 20 19 18 17 16 15 14; do
    if candidate="$(command -v "${base}-${ver}" 2>/dev/null || true)" && [[ -n "$candidate" ]]; then
      echo "$candidate"
      return 0
    fi
  done
  return 1
}

TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/sweetline-abi.XXXXXX")"
trap 'rm -rf "$TMP_DIR"' EXIT

EXPECTED_FILE="$TMP_DIR/expected.txt"
EXPORTS_FILE="$TMP_DIR/exports.txt"
MISSING_FILE="$TMP_DIR/missing.txt"

grep -Eo '\bsl_[a-z0-9_]+[[:space:]]*\(' "$HEADER_FILE" \
  | sed -E 's/[[:space:]]*\($//' \
  | sort -u > "$EXPECTED_FILE"

EXPECTED_COUNT="$(wc -l < "$EXPECTED_FILE" | tr -d ' ')"
if [[ "$EXPECTED_COUNT" -eq 0 ]]; then
  echo "No sl_* API symbols found in $HEADER_FILE" >&2
  exit 1
fi
echo "Expected C ABI symbols ($EXPECTED_COUNT) from $HEADER_FILE"

LLVM_NM=""
LLVM_READOBJ=""
FAILURES=0

check_exists() {
  local rel="$1"
  local full="$PREBUILT_DIR/$rel"
  if [[ ! -f "$full" ]]; then
    echo "[FAIL] Missing required artifact: $rel" >&2
    FAILURES=$((FAILURES + 1))
    return 1
  fi
  return 0
}

check_xcframework_zip() {
  local rel="$1"
  local expected_entry="$2"
  local full="$PREBUILT_DIR/$rel"
  check_exists "$rel" || return 0
  if command -v unzip >/dev/null 2>&1; then
    unzip -Z1 "$full" > "$TMP_DIR/zip-entries.txt"
    if ! grep -Fxq "$expected_entry" "$TMP_DIR/zip-entries.txt"; then
      echo "[FAIL] Archive $rel does not contain $expected_entry" >&2
      FAILURES=$((FAILURES + 1))
      return 0
    fi
  fi
  echo "[OK]   $rel"
}

check_binary_exports() {
  local rel="$1"
  local full="$PREBUILT_DIR/$rel"
  check_exists "$rel" || return 0

  if [[ "$full" == *.dll ]]; then
    if [[ -z "$LLVM_READOBJ" ]]; then
      LLVM_READOBJ="$(resolve_tool llvm-readobj)" || {
        echo "Required tool not found: llvm-readobj" >&2
        exit 1
      }
    fi
    "$LLVM_READOBJ" --coff-exports "$full" 2>/dev/null \
      | sed -nE 's/.*Name:[[:space:]]+(sl_[a-z0-9_]+).*/\1/p' \
      | sort -u > "$EXPORTS_FILE"
  elif [[ "$full" == *.so ]]; then
    if [[ -z "$LLVM_NM" ]]; then
      LLVM_NM="$(resolve_tool llvm-nm)" || {
        echo "Required tool not found: llvm-nm" >&2
        exit 1
      }
    fi
    "$LLVM_NM" -D --defined-only "$full" 2>/dev/null \
      | awk '{ name=$NF; sub(/^_/, "", name); if (name ~ /^sl_[a-z0-9_]+$/) print name }' \
      | sort -u > "$EXPORTS_FILE"
  elif [[ "$full" == *.dylib ]]; then
    if [[ -z "$LLVM_NM" ]]; then
      LLVM_NM="$(resolve_tool llvm-nm)" || {
        echo "Required tool not found: llvm-nm" >&2
        exit 1
      }
    fi
    "$LLVM_NM" -g --defined-only "$full" 2>/dev/null \
      | awk '{ name=$NF; sub(/^_/, "", name); if (name ~ /^sl_[a-z0-9_]+$/) print name }' \
      | sort -u > "$EXPORTS_FILE"
  else
    echo "[OK]   $rel"
    return 0
  fi

  comm -23 "$EXPECTED_FILE" "$EXPORTS_FILE" > "$MISSING_FILE"
  if [[ -s "$MISSING_FILE" ]]; then
    echo "[FAIL] $rel missing symbols: $(paste -sd ', ' "$MISSING_FILE")" >&2
    FAILURES=$((FAILURES + 1))
  else
    echo "[OK]   $rel ($EXPECTED_COUNT/$EXPECTED_COUNT symbols)"
  fi

  if [[ "$full" == *.dll ]]; then
    local bad_imports=""
    bad_imports="$("$LLVM_READOBJ" --coff-imports "$full" 2>/dev/null \
      | sed -nE 's/.*Name:[[:space:]]+([^[:space:]]+\.dll).*/\1/Ip' \
      | grep -iE '^(msvcp|vcruntime|concrt)[0-9_]*d?\.dll$' || true)"
    if [[ -n "$bad_imports" ]]; then
      echo "[FAIL] $rel depends on dynamic MSVC runtime DLL(s): $(echo "$bad_imports" | paste -sd ', ' -)" >&2
      FAILURES=$((FAILURES + 1))
    else
      echo "[OK]   $rel (static CRT: no MSVCP/VCRUNTIME DLL dependencies)"
    fi
  fi
}

check_static_exists() {
  local rel="$1"
  if check_exists "$rel"; then
    echo "[OK]   $rel"
  fi
}

IFS=',' read -r -a PLATFORM_LIST <<< "$PLATFORMS"
for raw_platform in "${PLATFORM_LIST[@]}"; do
  platform="$(echo "$raw_platform" | tr -d '[:space:]')"
  [[ -z "$platform" ]] && continue
  case "$platform" in
    windows)
      check_binary_exports "windows/x64/sweetline.dll"
      if [[ "$REQUIRE_STATIC_SDK" -eq 1 ]]; then
        check_static_exists "windows/x64/sweetline.lib"
        check_static_exists "windows/x64/static/md/Release/sweetline_static.lib"
        check_static_exists "windows/x64/static/md/Debug/sweetline_static.lib"
        check_static_exists "windows/x64/static/mt/Release/sweetline_static.lib"
        check_static_exists "windows/x64/static/mt/Debug/sweetline_static.lib"
      fi
      ;;
    linux)
      check_binary_exports "linux/x86_64/libsweetline.so"
      check_binary_exports "linux/aarch64/libsweetline.so"
      if [[ "$REQUIRE_STATIC_SDK" -eq 1 ]]; then
        check_static_exists "linux/x86_64/libsweetline_static.a"
        check_static_exists "linux/aarch64/libsweetline_static.a"
      fi
      ;;
    macos)
      check_binary_exports "macos/arm64/libsweetline.dylib"
      check_binary_exports "macos/x86_64/libsweetline.dylib"
      check_xcframework_zip "macos/SweetLineCoreMacOS.xcframework.zip" "SweetLineCoreMacOS.xcframework/Info.plist"
      if [[ "$REQUIRE_STATIC_SDK" -eq 1 ]]; then
        check_static_exists "macos/arm64/libsweetline_static.a"
        check_static_exists "macos/x86_64/libsweetline_static.a"
      fi
      ;;
    ios)
      check_binary_exports "ios/arm64/libsweetline.dylib"
      check_binary_exports "ios/simulator-arm64/libsweetline.dylib"
      check_xcframework_zip "ios/SweetLineCoreIOS.xcframework.zip" "SweetLineCoreIOS.xcframework/Info.plist"
      ;;
    android)
      check_binary_exports "android/arm64-v8a/libsweetline.so"
      check_binary_exports "android/x86_64/libsweetline.so"
      ;;
    ohos)
      check_binary_exports "ohos/arm64-v8a/libsweetline.so"
      check_binary_exports "ohos/x86_64/libsweetline.so"
      ;;
    wasm)
      check_exists "wasm/sweetline.js" && echo "[OK]   wasm/sweetline.js"
      check_exists "wasm/sweetline.wasm" && echo "[OK]   wasm/sweetline.wasm"
      check_exists "wasm/sweetline.d.ts" && echo "[OK]   wasm/sweetline.d.ts"
      ;;
    *)
      echo "Unsupported platform: $platform" >&2
      exit 1
      ;;
  esac
done

if [[ "$FAILURES" -ne 0 ]]; then
  echo "Native ABI validation failed with $FAILURES error(s)." >&2
  exit 1
fi

echo "Native ABI validation passed."
