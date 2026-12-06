#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""Transactional Android/JVM package migration utility.

Default operation is analysis-only. Use --apply to modify files.
Only literal representations of the configured package are rewritten; this tool
never guesses arbitrary class names or rewrites unrelated package prefixes.
"""
from __future__ import annotations

import argparse
import codecs
import hashlib
import json
import os
import re
import shutil
import stat
import sys
import tempfile
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Iterable

NEVER_SCAN_DIRS = {".git", ".package-migration-backup"}
GENERATED_DIRS = {
    ".gradle", ".kotlin", ".venv", "__pycache__",
    "node_modules", "out", "target", "dist", ".cxx", ".externalNativeBuild",
}
# Media, document and packaged binary artifacts are intentionally outside package migration.
# Excluded files are not opened, inspected, content-rewritten, or renamed.
EXCLUDED_FILE_SUFFIXES = {
    ".so", ".zip", ".jar",
    ".jks",".ogg",
    # Images
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp", ".dib",
    ".tif", ".tiff", ".ico", ".icns", ".heic", ".heif", ".avif", ".svg",
    # Videos
    ".mp4", ".m4v", ".mkv", ".mov", ".avi", ".webm", ".flv",
    ".wmv", ".mpeg", ".mpg", ".mpe", ".3gp", ".3g2", ".ts", ".mts", ".m2ts",
    # Documents and e-books
    ".pdf", ".doc", ".docx", ".docm", ".dot", ".dotx", ".odt", ".ott",
    ".rtf", ".pages", ".xls", ".xlsx", ".xlsm", ".xlt", ".xltx", ".ods",
    ".ots", ".ppt", ".pptx", ".pptm", ".pps", ".ppsx", ".odp", ".otp",
    ".epub",
}
# Exact package spellings used by JVM, native, build, resource, URL and documentation formats.
KOTLIN_KEYWORDS = {
    "as", "break", "class", "continue", "do", "else", "false", "for", "fun",
    "if", "in", "interface", "is", "null", "object", "package", "return",
    "super", "this", "throw", "true", "try", "typealias", "typeof", "val",
    "var", "when", "while",
}


def kotlin_escaped_package(package: str) -> str:
    """Return Kotlin source spelling, escaping keyword package segments."""
    return ".".join(f"`{part}`" if part in KOTLIN_KEYWORDS else part
                    for part in package.split("."))


def package_spellings(old: str, new: str) -> tuple[tuple[str, str], ...]:
    old_parts = old.split(".")
    new_parts = new.split(".")
    old_slash, new_slash = "/".join(old_parts), "/".join(new_parts)
    old_dot_escaped, new_dot_escaped = r"\\.".join(old_parts), r"\\.".join(new_parts)
    old_unicode_dot, new_unicode_dot = r"\\u002e".join(old_parts), r"\\u002e".join(new_parts)
    pairs = [
        # Kotlin keyword segments are escaped with backticks in source code.
        (kotlin_escaped_package(old), kotlin_escaped_package(new)),
        (old, new),
        (old_slash, new_slash),
        ("_".join(old_parts), "_".join(new_parts)),
        ("-".join(old_parts), "-".join(new_parts)),
        (old_dot_escaped, new_dot_escaped),
        ("::".join(old_parts), "::".join(new_parts)),
        (old.replace(".", "%2E"), new.replace(".", "%2E")),
        (old.replace(".", "%2e"), new.replace(".", "%2e")),
        (old_slash.replace("/", "%2F"), new_slash.replace("/", "%2F")),
        (old_slash.replace("/", "%2f"), new_slash.replace("/", "%2f")),
        (old_unicode_dot, new_unicode_dot),
    ]
    return tuple(dict.fromkeys(pairs))


@dataclass
class FileChange:
    path: str
    destination: str
    encoding: str
    replacements: int
    before_sha256: str
    after_sha256: str


@dataclass
class Issue:
    path: str
    reason: str
    blocking: bool = False


@dataclass
class Plan:
    root: str
    old_package: str
    new_package: str
    files: list[FileChange]
    path_moves: list[tuple[str, str]]
    file_moves: list[tuple[str, str]]
    issues: list[Issue]
    additional_old_packages: tuple[str, ...] = ()

    @property
    def blocking(self) -> bool:
        return any(item.blocking for item in self.issues)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def decode_text(data: bytes) -> tuple[str, str] | None:
    if data.startswith(codecs.BOM_UTF8):
        try:
            return data.decode("utf-8-sig"), "utf-8-sig"
        except UnicodeDecodeError:
            return None
    if data.startswith(codecs.BOM_UTF16_LE) or data.startswith(codecs.BOM_UTF16_BE):
        try:
            return data.decode("utf-16"), "utf-16"
        except UnicodeDecodeError:
            return None
    if b"\x00" in data:
        return None
    try:
        return data.decode("utf-8"), "utf-8"
    except UnicodeDecodeError:
        return None


def replace_package(text: str, old: str, new: str, additional_old: Iterable[str] = ()) -> tuple[str, int]:
    # Longest-first prevents a shorter spelling from consuming a longer one.
    count = 0
    aliases = tuple(dict.fromkeys((old, *additional_old)))
    replacements = [pair for alias in aliases for pair in package_spellings(alias, new)]
    for source, target in sorted(replacements, key=lambda item: len(item[0]), reverse=True):
        text, n = re.subn(re.escape(source), lambda _m, value=target: value, text)
        count += n
    return text, count


def transform_relative_path(relative: Path, old: str, new: str,
                            additional_old: Iterable[str] = ()) -> Path:
    parts = list(relative.parts)
    aliases = tuple(dict.fromkeys((old, *additional_old)))
    for alias in aliases:
        old_parts = alias.split(".")
        new_parts = new.split(".")
        i = 0
        while i < len(parts):
            if parts[i:i + len(old_parts)] == old_parts:
                parts[i:i + len(old_parts)] = new_parts
                i += len(new_parts)
            else:
                component = parts[i]
                for source, target in package_spellings(alias, new):
                    component = component.replace(source, target)
                parts[i] = component
                i += 1
    return Path(*parts)


def _is_excluded_directory(current: Path, name: str, include_generated: bool) -> bool:
    if name in NEVER_SCAN_DIRS or name == "__pycache__":
        return True
    if name == "build":
        # Gradle output directories are excluded, but a real source package may
        # itself be named "build" (for example src/main/java/.../actions/build).
        return "src" not in current.parts
    return not include_generated and name in GENERATED_DIRS


def iter_files(root: Path, include_generated: bool) -> Iterable[Path]:
    for current, dirs, files in os.walk(root, topdown=True, followlinks=False):
        dirs[:] = sorted(
            d for d in dirs
            if not _is_excluded_directory(Path(current), d, include_generated)
            and not (Path(current) / d).is_symlink()
        )
        for name in sorted(files):
            path = Path(current) / name
            if path.is_symlink() or not path.is_file():
                continue
            if path.suffix.lower() in EXCLUDED_FILE_SUFFIXES:
                continue
            yield path


def build_plan(root: Path, old: str, new: str, include_generated: bool,
               additional_old: Iterable[str] = ()) -> Plan:
    additional_old = tuple(dict.fromkeys(alias for alias in additional_old if alias != old))
    root = root.resolve()
    files: list[FileChange] = []
    issues: list[Issue] = []
    path_candidates: list[tuple[Path, Path]] = []

    for path in iter_files(root, include_generated):
        relative = path.relative_to(root)
        destination_rel = transform_relative_path(relative, old, new, additional_old)
        if destination_rel != relative:
            path_candidates.append((relative, destination_rel))
        try:
            raw = path.read_bytes()
        except OSError as exc:
            issues.append(Issue(str(relative), f"读取失败：{exc}", True))
            continue
        decoded = decode_text(raw)
        if decoded is None:
            # Never patch compiled/binary payloads in-place. Detect package byte strings
            # and block until the owning artifact can be rebuilt from migrated sources.
            spellings = (pair for alias in (old, *additional_old) for pair in package_spellings(alias, new))
            found_binary_reference = any(source.encode("ascii") in raw for source, _ in spellings)
            reason = "二进制或非 UTF-8/UTF-16 编码；未修改文件内容"
            if found_binary_reference:
                reason += "；二进制内容含旧包名，必须从新包名源码重新构建"
            if found_binary_reference:
                issues.append(Issue(str(relative), reason, True))
            else:
                issues.append(Issue(str(relative), reason, False))
            continue
        text, encoding = decoded
        updated, count = replace_package(text, old, new, additional_old)
        if count:
            new_bytes = updated.encode(encoding)
            files.append(FileChange(
                str(relative), str(destination_rel), encoding, count,
                sha256(raw), sha256(new_bytes),
            ))

    # Include matching directory paths, but move only outermost matching roots.
    matching_dirs: list[Path] = []
    for current, dirs, _ in os.walk(root, topdown=True, followlinks=False):
        dirs[:] = [
            d for d in dirs
            if not _is_excluded_directory(Path(current), d, include_generated)
            and not (Path(current) / d).is_symlink()
        ]
        for name in dirs:
            rel = (Path(current) / name).relative_to(root)
            if transform_relative_path(rel, old, new, additional_old) != rel:
                matching_dirs.append(rel)

    matching_set = set(matching_dirs)
    top_dirs = []
    for rel in sorted(matching_dirs, key=lambda p: (len(p.parts), str(p))):
        if not any(Path(*rel.parts[:i]) in matching_set for i in range(1, len(rel.parts))):
            top_dirs.append(rel)
    path_moves = [(str(rel), str(transform_relative_path(rel, old, new, additional_old))) for rel in top_dirs]
    file_moves = [
        (str(source), str(destination))
        for source, destination in path_candidates
        if source.name != destination.name
    ]

    # Check file and directory destination collisions before any mutation.
    planned_sources = {item.path for item in files}
    planned_destinations: dict[str, str] = {}
    for item in files:
        if item.destination != item.path:
            if item.destination in planned_destinations:
                issues.append(Issue(item.path, f"目标路径冲突：{item.destination}", True))
            planned_destinations[item.destination] = item.path
            target = root / item.destination
            if target.exists() and item.destination not in planned_sources:
                issues.append(Issue(item.path, f"目标文件已存在：{item.destination}", True))
    for source, destination in path_moves:
        source_path, target = root / source, root / destination
        if not target.exists() or destination == source:
            continue
        if source_path.is_dir() and target.is_dir():
            # Existing package roots may be merged, but never overwrite a colliding entry.
            for entry in source_path.rglob("*"):
                relative_entry = entry.relative_to(source_path)
                target_entry = target / relative_entry
                if target_entry.exists() and not (entry.is_dir() and not entry.is_symlink() and target_entry.is_dir() and not target_entry.is_symlink()):
                    issues.append(Issue(
                        str(entry.relative_to(root)),
                        f"目录合并存在文件/类型冲突：{target_entry.relative_to(root)}", True,
                    ))
        else:
            issues.append(Issue(source, f"目标路径已存在且不能合并：{destination}", True))
    for source, destination in file_moves:
        target = root / destination
        if target.exists() and destination != source:
            issues.append(Issue(source, f"目标文件路径已存在：{destination}", True))

    return Plan(str(root), old, new, files, path_moves, file_moves, issues, additional_old)


def write_report(plan: Plan, report: Path) -> None:
    report.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "root": plan.root,
        "old_package": plan.old_package,
        "new_package": plan.new_package,
        "additional_old_packages": list(plan.additional_old_packages),
        "file_changes": [asdict(item) for item in plan.files],
        "path_moves": [{"source": a, "destination": b} for a, b in plan.path_moves],
        "file_moves": [{"source": a, "destination": b} for a, b in plan.file_moves],
        "issues": [asdict(item) for item in plan.issues],
        "blocking": plan.blocking,
        "replacement_count": sum(item.replacements for item in plan.files),
    }
    report.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def _merge_or_move_directory(source: Path, destination: Path,
                              moved: list[tuple[Path, Path]]) -> None:
    if not destination.exists():
        destination.parent.mkdir(parents=True, exist_ok=True)
        os.rename(source, destination)
        moved.append((source, destination))
        return
    if not source.is_dir() or not destination.is_dir():
        raise RuntimeError(f"目录合并目标类型冲突：{destination}")
    for child in sorted(source.iterdir(), key=lambda item: item.name):
        target = destination / child.name
        if child.is_dir() and not child.is_symlink():
            _merge_or_move_directory(child, target, moved)
        else:
            if target.exists():
                raise RuntimeError(f"目录合并文件冲突：{target}")
            os.rename(child, target)
            moved.append((child, target))
    source.rmdir()


def apply_plan(plan: Plan, backup_dir: Path) -> None:
    if plan.blocking:
        raise RuntimeError("计划包含阻断冲突；拒绝修改。请先解决报告中的 blocking issues。")
    root = Path(plan.root)
    backup_root = backup_dir.resolve()
    backup_root.mkdir(parents=True, exist_ok=True)
    backups: list[tuple[Path, Path]] = []
    moved: list[tuple[Path, Path]] = []
    staged: list[tuple[Path, Path]] = []

    try:
        # Re-read and verify every file so stale plans cannot overwrite concurrent edits.
        for item in plan.files:
            source = root / item.path
            raw = source.read_bytes()
            if sha256(raw) != item.before_sha256:
                raise RuntimeError(f"文件在分析后发生变化：{item.path}")
            decoded = decode_text(raw)
            if decoded is None:
                raise RuntimeError(f"文件编码发生变化：{item.path}")
            text, encoding = decoded
            updated, count = replace_package(text, plan.old_package, plan.new_package, plan.additional_old_packages)
            new_bytes = updated.encode(encoding)
            if count != item.replacements or sha256(new_bytes) != item.after_sha256:
                raise RuntimeError(f"重算结果与迁移计划不一致：{item.path}")
            backup = backup_root / item.path
            backup.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, backup)
            backups.append((source, backup))
            fd, temp_name = tempfile.mkstemp(prefix=".pkg-migrate-", dir=str(source.parent))
            os.close(fd)
            temp = Path(temp_name)
            temp.write_bytes(new_bytes)
            os.chmod(temp, stat.S_IMODE(source.stat().st_mode))
            staged.append((temp, source))

        # Commit content writes atomically, then move package directories.
        for temp, source in staged:
            os.replace(temp, source)

        for source_rel, destination_rel in sorted(plan.path_moves, key=lambda pair: len(Path(pair[0]).parts)):
            source, destination = root / source_rel, root / destination_rel
            if not source.exists():
                continue
            destination.parent.mkdir(parents=True, exist_ok=True)
            _merge_or_move_directory(source, destination, moved)

        # Rename package-bearing filenames after their containing directories moved.
        for source_rel, destination_rel in plan.file_moves:
            source_path = Path(source_rel)
            destination_path = Path(destination_rel)
            mapped_parent = transform_relative_path(source_path.parent, plan.old_package, plan.new_package, plan.additional_old_packages)
            current = root / mapped_parent / source_path.name
            desired = root / destination_path
            if current.exists() and current != desired:
                if desired.exists():
                    raise RuntimeError(f"文件目标在执行期间出现冲突：{destination_rel}")
                os.rename(current, desired)
                moved.append((current, desired))
    except Exception:
        for source, destination in reversed(moved):
            if destination.exists() and not source.exists():
                source.parent.mkdir(parents=True, exist_ok=True)
                os.rename(destination, source)
        for original, backup in reversed(backups):
            if backup.exists():
                original.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(backup, original)
        for temp, _ in staged:
            temp.unlink(missing_ok=True)
        raise


PACKAGE_SEGMENT_RE = re.compile(r"[A-Za-z_$][A-Za-z0-9_$]*")


def is_valid_package_name(package: str) -> bool:
    """Validate dotted package names, including Kotlin keyword segments."""
    parts = package.split(".")
    return len(parts) >= 2 and all(PACKAGE_SEGMENT_RE.fullmatch(part) for part in parts)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path.cwd(), help="项目根目录")
    parser.add_argument("--old", required=True, help="旧基础包名（由工作流或命令行传入）")
    parser.add_argument("--new", required=True, help="新基础包名（由工作流或命令行传入）")
    parser.add_argument("--also-old", action="append", default=None,
                        help="额外需要迁移的旧包名；可重复指定")
    parser.add_argument("--apply", action="store_true", help="执行修改；默认仅分析")
    parser.add_argument("--include-generated", action="store_true",
                        help="同时扫描 build/.gradle/.cxx 等生成目录（默认排除）")
    parser.add_argument("--report", type=Path, default=Path("../package-migration-report.json"),
                        help="JSON 审计报告路径")
    parser.add_argument("--backup-dir", type=Path, default=Path(".package-migration-backup"),
                        help="修改前备份目录")
    args = parser.parse_args()

    if not is_valid_package_name(args.old):
        parser.error("--old 必须是合法的点分包名（允许 Kotlin 关键字段，例如 in.hridayan）")
    if not is_valid_package_name(args.new):
        parser.error("--new 必须是合法的点分包名（允许 Kotlin 关键字段，例如 in.hridayan）")
    if args.old == args.new:
        parser.error("--old 与 --new 不能相同")
    additional_old = list(args.also_old or [])
    for alias in additional_old:
        if not is_valid_package_name(alias):
            parser.error(f"--also-old 不是合法的点分包名（允许 Kotlin 关键字段）：{alias}")
        if alias == args.new:
            parser.error("--also-old 不能与 --new 相同")

    root = args.root.resolve()
    if not root.is_dir():
        parser.error(f"项目根目录不存在：{root}")
    plan = build_plan(root, args.old, args.new, args.include_generated, additional_old)
    report = args.report if args.report.is_absolute() else root / args.report
    write_report(plan, report)

    print(f"项目：{root}")
    source_packages = (args.old, *additional_old)
    print(f"包名：{'、'.join(source_packages)} -> {args.new}")
    print(f"待修改文本文件：{len(plan.files)}")
    print(f"文本替换总数：{sum(item.replacements for item in plan.files)}")
    print(f"待迁移目录：{len(plan.path_moves)}")
    print(f"问题数：{len(plan.issues)}（阻断：{sum(x.blocking for x in plan.issues)}）")
    print(f"审计报告：{report}")
    for issue in plan.issues:
        print(f"[{'BLOCK' if issue.blocking else 'WARN'}] {issue.path}: {issue.reason}")
    if not args.apply:
        print("分析模式：未修改任何项目文件。检查报告后使用 --apply 执行。")
        return 2 if plan.blocking else 0
    if plan.blocking:
        print("存在阻断冲突，拒绝执行。", file=sys.stderr)
        return 2
    backup = args.backup_dir if args.backup_dir.is_absolute() else root / args.backup_dir
    try:
        apply_plan(plan, backup)
    except Exception as exc:
        print(f"迁移失败并已尝试回滚：{exc}", file=sys.stderr)
        return 1
    print(f"迁移完成。原始文件备份位于：{backup}")
    verification = build_plan(root, args.old, args.new, args.include_generated, additional_old)
    verification_report = report.with_name(report.stem + "-verification.json")
    write_report(verification, verification_report)
    residuals = bool(verification.files or verification.path_moves or verification.file_moves)
    print(f"迁移后残留检查报告：{verification_report}")
    if residuals:
        print("发现仍可识别的旧包名引用或路径；迁移不完整，请检查验证报告。", file=sys.stderr)
        return 3
    print("已知文本形式与路径残留检查通过。")
    print("注意：仍需执行 Gradle 构建、单元测试、JNI/资源/反射专项检查。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
