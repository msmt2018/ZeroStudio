#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""Update core/git native source dependency pins to the latest stable releases.

The updater reads GitHub's official latest-release API for libgit2, libssh2,
OpenSSL and openssl-cmake. It keeps both native build scripts and UPSTREAM.md
synchronized. Android NDK and CMake toolchain pins are deliberately excluded:
those versions are coupled to the host project's Android build configuration.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import stat
import sys
import tempfile
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

REPOSITORIES = {
    "libgit2": ("libgit2/libgit2", r"v(\d+\.\d+\.\d+)"),
    "libssh2": ("libssh2/libssh2", r"libssh2-(\d+\.\d+\.\d+)"),
    "openssl": ("openssl/openssl", r"openssl-(\d+\.\d+\.\d+)"),
    "openssl-cmake": ("jimmy-park/openssl-cmake", r"(\d+\.\d+\.\d+)"),
}

BUILD_SCRIPTS = (
    Path("core/git/lib_build_scripts/2_downloadsrc.sh"),
    Path("core/git/lib_build_scripts/build_native_libs.sh"),
)
UPSTREAM_DOC = Path("core/git/UPSTREAM.md")


def latest_release_version(repository: str, tag_pattern: str) -> str:
    url = f"https://api.github.com/repos/{repository}/releases/latest"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "ZeroStudio-core-git-dependency-updater",
        "X-GitHub-Api-Version": "2022-11-28",
    }
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if token:
        headers["Authorization"] = f"Bearer {token}"

    request = Request(url, headers=headers)
    try:
        with urlopen(request, timeout=30) as response:
            release = json.load(response)
    except (HTTPError, URLError, TimeoutError) as exc:
        raise RuntimeError(f"无法查询 {repository} 最新 Release：{exc}") from exc

    if release.get("draft") or release.get("prerelease"):
        raise RuntimeError(f"{repository} 的 latest API 返回了非稳定 Release。")

    tag = str(release.get("tag_name", ""))
    match = re.fullmatch(tag_pattern, tag)
    if not match:
        raise RuntimeError(f"{repository} 返回了无法识别的稳定版本标签：{tag!r}")
    return match.group(1)


def replace_assignment(source: str, name: str, version: str, *, required: bool = True) -> str:
    pattern = re.compile(
        rf"^(?P<prefix>[ \t]*{re.escape(name)}=)(?P<quote>['\"])(?P<value>[^'\"]+)(?P=quote)[ \t]*$",
        re.MULTILINE,
    )
    updated, count = pattern.subn(lambda match: f"{match.group('prefix')}{match.group('quote')}{version}{match.group('quote')}", source)
    if count == 1:
        return updated
    if count > 1:
        raise RuntimeError(f"{name} 在构建脚本中出现多次，拒绝自动修改。")
    if not required:
        return source

    # Older script revisions may not yet define the helper's version separately.
    anchor = re.compile(r"^(?P<line>[ \t]*OPENSSL_VERSION=['\"][^'\"]+['\"])[ \t]*$", re.MULTILINE)
    updated, count = anchor.subn(
        lambda match: f"{match.group('line')}\nOPENSSL_CMAKE_VERSION=\"{version}\"",
        source,
    )
    if count != 1:
        raise RuntimeError(f"无法在脚本中安全插入 {name}。")
    return updated


def update_build_script(source: str, versions: dict[str, str], path: Path) -> str:
    updated = source
    updated = replace_assignment(updated, "LIBSSH2_VERSION", versions["libssh2"])
    updated = replace_assignment(updated, "OPENSSL_VERSION", versions["openssl"])
    updated = replace_assignment(updated, "LIBGIT2_VERSION", versions["libgit2"])
    updated = replace_assignment(updated, "OPENSSL_CMAKE_VERSION", versions["openssl-cmake"])

    # The helper project has an independent release cadence from OpenSSL itself.
    updated = updated.replace(
        "https://github.com/jimmy-park/openssl-cmake/archive/refs/tags/${OPENSSL_VERSION}.tar.gz",
        "https://github.com/jimmy-park/openssl-cmake/archive/refs/tags/${OPENSSL_CMAKE_VERSION}.tar.gz",
    )
    updated = updated.replace(
        "openssl-cmake-${OPENSSL_VERSION}.tar.gz",
        "openssl-cmake-${OPENSSL_CMAKE_VERSION}.tar.gz",
    )
    updated = updated.replace(
        "openssl-cmake-${OPENSSL_VERSION}",
        "openssl-cmake-${OPENSSL_CMAKE_VERSION}",
    )

    if "OPENSSL_CMAKE_URL=" not in updated or "openssl-cmake-${OPENSSL_CMAKE_VERSION}" not in updated:
        raise RuntimeError(f"{path} 中 openssl-cmake 下载/解压路径未全部切换到独立版本变量。")
    return updated


def update_upstream_document(source: str, versions: dict[str, str]) -> str:
    replacements = {
        "libgit2": versions["libgit2"],
        "libssh2": versions["libssh2"],
        "OpenSSL": versions["openssl"],
        "openssl-cmake": versions["openssl-cmake"],
    }
    updated = source
    for component, version in replacements.items():
        pattern = re.compile(rf"^(\| {re.escape(component)} \| )[^\n|]+( \|)$", re.MULTILINE)
        updated, count = pattern.subn(lambda match: f"{match.group(1)}{version}{match.group(2)}", updated)
        if count != 1:
            raise RuntimeError(f"UPSTREAM.md 中 {component} 版本行应恰好出现一次，实际为 {count}。")
    return updated


def atomic_write(path: Path, content: str) -> None:
    original_mode = stat.S_IMODE(path.stat().st_mode)
    fd, temporary_name = tempfile.mkstemp(prefix=f".{path.name}.", dir=path.parent)
    temporary = Path(temporary_name)
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="") as stream:
            stream.write(content)
        os.chmod(temporary, original_mode)
        os.replace(temporary, path)
    except Exception:
        temporary.unlink(missing_ok=True)
        raise


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        type=Path,
        default=Path(__file__).resolve().parents[1],
        help="ZeroStudio repository root (defaults to the parent of scripts/).",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="Only report whether updates are available; do not modify files.",
    )
    args = parser.parse_args()

    root = args.root.resolve()
    if not (root / "core/git").is_dir():
        parser.error(f"找不到 core/git：{root}")

    try:
        versions = {
            name: latest_release_version(repository, pattern)
            for name, (repository, pattern) in REPOSITORIES.items()
        }

        # openssl-cmake tracks OpenSSL's major.minor line. Refuse a mismatched
        # pair instead of generating a URL/configuration that may not be compatible.
        openssl_line = ".".join(versions["openssl"].split(".")[:2])
        helper_line = ".".join(versions["openssl-cmake"].split(".")[:2])
        if openssl_line != helper_line:
            raise RuntimeError(
                "OpenSSL 与 openssl-cmake 最新稳定版本的主次版本线不一致："
                f"{versions['openssl']} / {versions['openssl-cmake']}。拒绝自动更新。"
            )

        changes: dict[Path, tuple[str, str]] = {}
        for relative in (*BUILD_SCRIPTS, UPSTREAM_DOC):
            path = root / relative
            if not path.is_file():
                raise RuntimeError(f"缺少需要同步的文件：{relative}")
            before = path.read_text(encoding="utf-8")
            if relative == UPSTREAM_DOC:
                after = update_upstream_document(before, versions)
            else:
                after = update_build_script(before, versions, relative)
            if before != after:
                changes[path] = (before, after)

        print("Latest stable native dependency versions:")
        for name, version in versions.items():
            print(f"  {name}: {version}")

        if not changes:
            print("core/git native dependency pins are already up to date.")
            return 0

        print("\nFiles requiring updates:")
        for path in changes:
            print(f"  {path.relative_to(root)}")

        if args.check:
            print("\nCheck mode: no files were modified.")
            return 1

        for path, (_, after) in changes.items():
            atomic_write(path, after)
        print("\nUpdated native dependency versions in all build scripts and UPSTREAM.md.")
        print("Next: review the diff, rebuild all configured ABIs, and run core:git tests.")
        return 0
    except (OSError, RuntimeError, json.JSONDecodeError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
