
#!/usr/bin/env python3
# -*- coding: utf-8 -*-

"""
Android Resource / Assets Usage Scanner

分析范围：
- Android res 资源文件
- values XML 中的资源声明
- Kotlin / Java / XML / Gradle / C / C++ / Rust / JS / TS / HTML / CSS
- Assets 文件及其文本内容
- Android R.xxx.xxx 引用
- @type/name、?attr/name、@+id/name 引用
- XML 资源间接引用
- style parent / item / attr / array / plurals
- AssetManager / WebView / 动态资源访问风险

输出：
- Markdown 资源使用报告
- 明确引用资源
- 疑似引用资源
- 疑似未使用资源
- 动态访问风险
- 资源依赖关系
- 扫描异常

仅使用 Python 标准库。
"""

from __future__ import annotations

import argparse
import hashlib
import re
import sys
import xml.etree.ElementTree as ET

from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable


VERSION = "2.0.0"

IGNORED_DIRS = {
    ".git",
    ".gradle",
    ".idea",
    ".kotlin",
    ".vscode",
    ".settings",
    "build",
    "out",
    "target",
    "node_modules",
    "__pycache__",
    ".venv",
    "venv",
    ".pytest_cache",
    ".mypy_cache",
    ".ruff_cache",
}

IGNORED_FILES = {
    "scan_resources.py",
}

TEXT_EXTENSIONS = {
    ".kt",
    ".kts",
    ".java",
    ".xml",
    ".gradle",
    ".properties",
    ".pro",
    ".cfg",
    ".conf",
    ".ini",
    ".json",
    ".json5",
    ".jsonc",
    ".yaml",
    ".yml",
    ".toml",
    ".txt",
    ".md",
    ".markdown",
    ".html",
    ".htm",
    ".css",
    ".scss",
    ".sass",
    ".less",
    ".js",
    ".mjs",
    ".cjs",
    ".ts",
    ".tsx",
    ".jsx",
    ".vue",
    ".svelte",
    ".cpp",
    ".cc",
    ".cxx",
    ".c",
    ".h",
    ".hpp",
    ".hxx",
    ".rs",
    ".py",
    ".sh",
    ".bash",
    ".bat",
    ".ps1",
    ".sql",
    ".graphql",
    ".gql",
    ".webmanifest",
    ".svg",
    ".xhtml",
}

ANDROID_RESOURCE_TYPES = {
    "anim",
    "animator",
    "array",
    "attr",
    "bool",
    "color",
    "dimen",
    "drawable",
    "font",
    "fraction",
    "id",
    "integer",
    "interpolator",
    "layout",
    "menu",
    "mipmap",
    "navigation",
    "plurals",
    "raw",
    "string",
    "style",
    "transition",
    "xml",
}

FILE_RESOURCE_TYPES = {
    "anim",
    "animator",
    "drawable",
    "font",
    "interpolator",
    "layout",
    "menu",
    "mipmap",
    "navigation",
    "raw",
    "transition",
    "xml",
}

VALUES_RESOURCE_TYPES = {
    "array",
    "attr",
    "bool",
    "color",
    "dimen",
    "drawable",
    "font",
    "fraction",
    "id",
    "integer",
    "interpolator",
    "plurals",
    "string",
    "style",
    "transition",
    "anim",
    "animator",
    "mipmap",
}

XML_SUFFIXES = {
    ".xml",
}

ANDROID_REF_RE = re.compile(
    r"""
    (?<![A-Za-z0-9_])
    @
    (?P<create>\+)?
    (?P<package>[A-Za-z0-9_.]+:)?
    (?P<type>[A-Za-z_][A-Za-z0-9_]*)/
    (?P<name>[A-Za-z0-9_.]+)
    """,
    re.VERBOSE,
)

THEME_ATTR_RE = re.compile(
    r"""
    (?<![A-Za-z0-9_])
    \?
    (?:(?P<package>[A-Za-z0-9_.]+):)?
    (?:attr/)?
    (?P<name>[A-Za-z0-9_.]+)
    """,
    re.VERBOSE,
)

JAVA_R_RE = re.compile(
    r"""
    \bR
    \s*\.\s*
    (?P<type>[A-Za-z_][A-Za-z0-9_]*)
    \s*\.\s*
    (?P<name>[A-Za-z_][A-Za-z0-9_]*)
    """,
    re.VERBOSE,
)

STYLE_PARENT_RE = re.compile(
    r"""
    \bparent\s*=\s*
    ["']
    (?:@style/)?
    (?P<name>[A-Za-z0-9_.]+)
    ["']
    """,
    re.VERBOSE,
)

ASSET_PREFIX_RE = re.compile(
    r"""
    (?:
        file:///android_asset/
        |
        file://android_asset/
        |
        android_asset/
        |
        assets/
    )
    (?P<path>[A-Za-z0-9_./@%+\-]+)
    """,
    re.VERBOSE | re.IGNORECASE,
)

ASSET_LITERAL_RE = re.compile(
    r"""
    (?:
        open
        |
        openFd
        |
        openNonAsset
        |
        openNonAssetFd
        |
        loadUrl
        |
        loadDataWithBaseURL
        |
        loadData
        |
        fetch
        |
        importScripts
        |
        readFile
        |
        readText
        |
        readBytes
    )
    \s*
    \(
    \s*
    ["'`]
    (?P<path>[^"'`]+)
    ["'`]
    """,
    re.VERBOSE | re.IGNORECASE,
)

ASSET_EXTENSION_RE = re.compile(
    r"\.(?:png|jpg|jpeg|webp|gif|svg|json|html|htm|css|js|"
    r"ttf|otf|woff|woff2|db|sqlite|bin|dat|txt|xml|wasm|"
    r"mp3|ogg|wav|mp4|webm|pdf|zip|gz|proto)(?:$|[?#])",
    re.IGNORECASE,
)

DYNAMIC_RESOURCE_PATTERNS = {
    "getIdentifier": re.compile(r"\bgetIdentifier\s*\(", re.I),
    "Resources.getResourceEntryName": re.compile(
        r"\bgetResourceEntryName\s*\(", re.I
    ),
    "Resources.getResourceName": re.compile(
        r"\bgetResourceName\s*\(", re.I
    ),
    "AssetManager.open": re.compile(
        r"\b(?:assets|assetManager)\s*\.\s*open\s*\(", re.I
    ),
    "AssetManager.openFd": re.compile(
        r"\b(?:assets|assetManager)\s*\.\s*openFd\s*\(", re.I
    ),
    "AssetManager.list": re.compile(
        r"\b(?:assets|assetManager)\s*\.\s*list\s*\(", re.I
    ),
    "WebView": re.compile(
        r"\b(?:loadUrl|loadDataWithBaseURL|loadData)\s*\(", re.I
    ),
    "Native resource access": re.compile(
        r"\b(?:AAssetManager_open|AAssetManager_openDir|"
        r"AAssetManager_openFileDescriptor)\s*\("
    ),
    "Reflection": re.compile(
        r"\b(?:Class\.forName|getDeclaredField|getField)\s*\("
    ),
}


@dataclass
class Resource:
    name: str
    resource_type: str
    path: Path
    relative_path: str
    category: str

    qualifier: str = ""
    declaration: str = ""

    references: set[str] = field(default_factory=set)
    uncertain_references: set[str] = field(default_factory=set)

    dependencies: set[str] = field(default_factory=set)
    referenced_by: set[str] = field(default_factory=set)

    dynamic_reasons: set[str] = field(default_factory=set)

    @property
    def key(self) -> str:
        return f"{self.resource_type}/{self.name}"

    @property
    def used(self) -> bool:
        return bool(self.references)

    @property
    def uncertain(self) -> bool:
        return bool(self.uncertain_references or self.dynamic_reasons)


@dataclass
class ScanResult:
    resources: list[Resource]

    scanned_files: int = 0
    skipped_files: int = 0

    errors: list[str] = field(default_factory=list)
    dynamic_files: dict[str, set[str]] = field(
        default_factory=lambda: defaultdict(set)
    )

    duplicate_keys: dict[str, list[str]] = field(
        default_factory=lambda: defaultdict(list)
    )


def relative_path(path: Path, root: Path) -> str:
    try:
        return path.resolve().relative_to(root.resolve()).as_posix()
    except ValueError:
        return path.as_posix()


def is_ignored(path: Path) -> bool:
    return any(part in IGNORED_DIRS for part in path.parts)


def read_text(path: Path) -> str | None:
    try:
        data = path.read_bytes()
    except OSError:
        return None

    # NUL 通常表示二进制文件。
    if b"\x00" in data:
        return None

    for encoding in ("utf-8-sig", "utf-8", "gb18030"):
        try:
            return data.decode(encoding)
        except UnicodeDecodeError:
            continue

    return data.decode("utf-8", errors="replace")


def strip_comments(text: str, suffix: str) -> str:
    """
    去除常见源码注释，避免注释中的资源名称被算作引用。

    XML / HTML：
      <!-- ... -->

    Kotlin / Java / C / C++ / JS：
      // ...
      /* ... */

    Python / Shell：
      # ...
    """

    if suffix in {".xml", ".html", ".htm", ".xhtml", ".svg"}:
        return re.sub(r"<!--.*?-->", "", text, flags=re.S)

    if suffix in {
        ".kt", ".kts", ".java", ".cpp", ".cc", ".cxx",
        ".c", ".h", ".hpp", ".hxx", ".js", ".mjs",
        ".cjs", ".ts", ".tsx", ".jsx", ".css", ".scss",
        ".sass", ".less", ".rs",
    }:
        text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
        text = re.sub(r"(?m)^\s*//.*$", "", text)
        return text

    if suffix in {".py", ".sh", ".bash", ".yaml", ".yml"}:
        return re.sub(r"(?m)^\s*#.*$", "", text)

    return text


def discover_resource_dirs(root: Path) -> tuple[list[Path], list[Path]]:
    res_dirs: list[Path] = []
    asset_dirs: list[Path] = []

    for path in root.rglob("*"):
        if not path.is_dir() or is_ignored(path):
            continue

        if path.name == "res":
            res_dirs.append(path)
        elif path.name == "assets":
            asset_dirs.append(path)

    return sorted(set(res_dirs)), sorted(set(asset_dirs))


def resolve_dirs(
    root: Path,
    specified: list[str],
    automatic: list[Path],
) -> list[Path]:
    if not specified:
        return automatic

    result: list[Path] = []

    for value in specified:
        path = Path(value)

        if not path.is_absolute():
            path = root / path

        path = path.resolve()

        if not path.exists():
            print(f"[WARN] Directory not found: {path}", file=sys.stderr)
            continue

        if not path.is_dir():
            print(f"[WARN] Not a directory: {path}", file=sys.stderr)
            continue

        result.append(path)

    return sorted(set(result))


def resource_folder_info(folder: str) -> tuple[str | None, str]:
    """
    drawable-night-v24 -> ("drawable", "night-v24")
    mipmap-anydpi-v26 -> ("mipmap", "anydpi-v26")
    values-zh-rCN -> ("values", "zh-rCN")
    """

    parts = folder.split("-", 1)
    resource_type = parts[0]

    if resource_type not in ANDROID_RESOURCE_TYPES:
        return None, ""

    qualifier = parts[1] if len(parts) > 1 else ""

    return resource_type, qualifier


def parse_values_file(
    path: Path,
    root: Path,
) -> list[Resource]:
    text = read_text(path)

    if text is None:
        return []

    try:
        document = ET.fromstring(text)
    except ET.ParseError:
        return []

    result: list[Resource] = []
    relative = relative_path(path, root)

    for element in document.iter():
        tag = element.tag.split("}")[-1]

        if tag in {"resources", "eat-comment"}:
            continue

        if tag == "item":
            resource_type = element.attrib.get("type", "")
        elif tag == "public":
            resource_type = element.attrib.get("type", "")
        elif tag == "declare-styleable":
            resource_type = "styleable"
        elif tag == "string-array" or tag == "integer-array":
            resource_type = "array"
        elif tag in VALUES_RESOURCE_TYPES:
            resource_type = tag
        else:
            continue

        name = element.attrib.get("name")

        if not name:
            continue

        declaration = ET.tostring(
            element,
            encoding="unicode",
        )

        result.append(
            Resource(
                name=name,
                resource_type=resource_type,
                path=path,
                relative_path=relative,
                category="values",
                declaration=declaration,
            )
        )

        # declare-styleable 内的 attr 是独立资源声明。
        if tag == "declare-styleable":
            for child in element:
                child_tag = child.tag.split("}")[-1]

                if child_tag != "attr":
                    continue

                attr_name = child.attrib.get("name", "")

                if not attr_name:
                    continue

                # enum / flag 子项不作为独立 attr 资源。
                result.append(
                    Resource(
                        name=attr_name,
                        resource_type="attr",
                        path=path,
                        relative_path=relative,
                        category="values-attr",
                        declaration=ET.tostring(
                            child,
                            encoding="unicode",
                        ),
                    )
                )

    return result


def parse_file_resources(
    res_dirs: list[Path],
    root: Path,
) -> list[Resource]:
    result: list[Resource] = []

    for res_dir in res_dirs:
        for path in res_dir.rglob("*"):
            if not path.is_file() or is_ignored(path):
                continue

            resource_type, qualifier = resource_folder_info(
                path.parent.name
            )

            if resource_type is None:
                continue

            if resource_type == "values":
                if path.suffix.lower() == ".xml":
                    result.extend(parse_values_file(path, root))
                continue

            if resource_type not in FILE_RESOURCE_TYPES:
                continue

            # Android 资源文件名不包含扩展名。
            # icon.9.png 的资源名为 icon。
            name = path.name

            if name.endswith(".9.png"):
                name = name[:-6]
            else:
                name = path.stem

            if not re.fullmatch(r"[A-Za-z0-9_]+", name):
                continue

            result.append(
                Resource(
                    name=name,
                    resource_type=resource_type,
                    path=path,
                    relative_path=relative_path(path, root),
                    category="file-resource",
                    qualifier=qualifier,
                )
            )

    return result


def parse_assets(
    asset_dirs: list[Path],
    root: Path,
) -> list[Resource]:
    result: list[Resource] = []

    for asset_dir in asset_dirs:
        for path in asset_dir.rglob("*"):
            if not path.is_file() or is_ignored(path):
                continue

            relative = path.relative_to(asset_dir).as_posix()

            result.append(
                Resource(
                    name=path.name,
                    resource_type="asset",
                    path=path,
                    relative_path=relative_path(path, root),
                    category="asset",
                    declaration=relative,
                )
            )

    return result


def build_index(
    resources: list[Resource],
) -> dict[str, list[Resource]]:
    index: dict[str, list[Resource]] = defaultdict(list)

    for resource in resources:
        if resource.resource_type == "asset":
            continue

        index[resource.key].append(resource)

    return index


def add_reference(
    resource: Resource,
    source: Path,
    root: Path,
    uncertain: bool = False,
) -> None:
    location = relative_path(source, root)

    if uncertain:
        resource.uncertain_references.add(location)
    else:
        resource.references.add(location)


def scan_android_references(
    text: str,
    source: Path,
    root: Path,
    index: dict[str, list[Resource]],
) -> None:
    for match in ANDROID_REF_RE.finditer(text):
        resource_type = match.group("type")
        name = match.group("name")

        # @+id/foo 只声明 ID，不算作使用证据。
        if match.group("create"):
            continue

        key = f"{resource_type}/{name}"

        for resource in index.get(key, []):
            add_reference(resource, source, root)

    for match in THEME_ATTR_RE.finditer(text):
        name = match.group("name")

        for resource in index.get(f"attr/{name}", []):
            add_reference(resource, source, root)

    for match in JAVA_R_RE.finditer(text):
        resource_type = match.group("type")
        name = match.group("name")

        key = f"{resource_type}/{name}"

        for resource in index.get(key, []):
            add_reference(resource, source, root)

    for match in STYLE_PARENT_RE.finditer(text):
        name = match.group("name")

        for resource in index.get(f"style/{name}", []):
            add_reference(resource, source, root)


def normalize_asset_path(value: str) -> str:
    value = value.strip().replace("\\", "/")
    value = value.split("?", 1)[0].split("#", 1)[0]

    value = value.replace("%20", " ")

    while value.startswith("./"):
        value = value[2:]

    return value.lstrip("/")


def scan_asset_references(
    text: str,
    source: Path,
    root: Path,
    assets: list[Resource],
    asset_by_path: dict[str, list[Resource]],
    asset_by_name: dict[str, list[Resource]],
) -> None:
    normalized = text.replace("\\", "/")

    # 1. 明确的 assets/ 和 android_asset 路径。
    for match in ASSET_PREFIX_RE.finditer(normalized):
        value = normalize_asset_path(match.group("path"))

        for resource in asset_by_path.get(value, []):
            add_reference(resource, source, root)

    # 2. 常见 API 的字符串常量参数。
    for match in ASSET_LITERAL_RE.finditer(normalized):
        value = normalize_asset_path(match.group("path"))

        for resource in asset_by_path.get(value, []):
            add_reference(resource, source, root)

    # 3. 文件名弱匹配。
    # 仅作为疑似引用，不直接标记明确使用。
    for name, resources in asset_by_name.items():
        if len(name) < 5:
            continue

        if name not in normalized:
            continue

        for resource in resources:
            add_reference(
                resource,
                source,
                root,
                uncertain=True,
            )


def detect_dynamic_access(
    text: str,
    source: Path,
    root: Path,
    result: ScanResult,
) -> None:
    location = relative_path(source, root)

    for name, pattern in DYNAMIC_RESOURCE_PATTERNS.items():
        if pattern.search(text):
            result.dynamic_files[name].add(location)


def collect_source_files(root: Path) -> Iterable[Path]:
    for path in root.rglob("*"):
        if not path.is_file():
            continue

        if is_ignored(path):
            continue

        if path.name in IGNORED_FILES:
            continue

        if path.suffix.lower() not in TEXT_EXTENSIONS:
            continue

        yield path


def build_asset_indexes(
    assets: list[Resource],
) -> tuple[
    dict[str, list[Resource]],
    dict[str, list[Resource]],
]:
    by_path: dict[str, list[Resource]] = defaultdict(list)
    by_name: dict[str, list[Resource]] = defaultdict(list)

    for resource in assets:
        by_path[resource.declaration].append(resource)
        by_name[resource.name].append(resource)

    return by_path, by_name


def build_resource_dependencies(
    resources: list[Resource],
    root: Path,
) -> None:
    """
    分析资源文件之间的引用关系。

    示例：
      layout/main.xml -> drawable/logo
      drawable/shape.xml -> color/primary
      values/styles.xml -> color/background

    这里的 dependencies 仅记录已识别的静态引用。
    """

    index = build_index(resources)

    for resource in resources:
        if resource.category == "asset":
            continue

        text = read_text(resource.path)

        if text is None:
            continue

        text = strip_comments(
            text,
            resource.path.suffix.lower(),
        )

        current_key = resource.key

        for match in ANDROID_REF_RE.finditer(text):
            if match.group("create"):
                continue

            key = (
                f"{match.group('type')}/"
                f"{match.group('name')}"
            )

            if key == current_key:
                continue

            if index.get(key):
                resource.dependencies.add(key)

                for target in index[key]:
                    target.referenced_by.add(
                        f"{resource.key} ({resource.relative_path})"
                    )

        for match in THEME_ATTR_RE.finditer(text):
            key = f"attr/{match.group('name')}"

            if key == current_key:
                continue

            if index.get(key):
                resource.dependencies.add(key)

                for target in index[key]:
                    target.referenced_by.add(
                        f"{resource.key} ({resource.relative_path})"
                    )

        for match in JAVA_R_RE.finditer(text):
            key = (
                f"{match.group('type')}/"
                f"{match.group('name')}"
            )

            if key == current_key:
                continue

            if index.get(key):
                resource.dependencies.add(key)

                for target in index[key]:
                    target.referenced_by.add(
                        f"{resource.key} ({resource.relative_path})"
                    )


def apply_dynamic_risk(
    resources: list[Resource],
    dynamic_files: dict[str, set[str]],
) -> None:
    """
    动态访问无法精确定位具体资源时，保守标记相关资源。

    getIdentifier：
      可能访问任意 Android R 资源。

    AssetManager / WebView / Native：
      可能访问任意 assets 文件。

    不将动态访问风险直接算作明确使用。
    """

    android_dynamic = {
        "getIdentifier",
        "Resources.getResourceEntryName",
        "Resources.getResourceName",
    }

    asset_dynamic = {
        "AssetManager.open",
        "AssetManager.openFd",
        "AssetManager.list",
        "WebView",
        "Native resource access",
    }

    for resource in resources:
        if resource.resource_type == "asset":
            for dynamic_name in asset_dynamic:
                if dynamic_files.get(dynamic_name):
                    resource.dynamic_reasons.add(dynamic_name)
        else:
            for dynamic_name in android_dynamic:
                if dynamic_files.get(dynamic_name):
                    resource.dynamic_reasons.add(dynamic_name)


def classify(resource: Resource) -> str:
    if resource.references:
        return "used"

    if resource.uncertain:
        return "uncertain"

    if resource.dynamic_reasons:
        return "dynamic-risk"

    return "unused"


def escape_markdown(value: str) -> str:
    return (
        value.replace("|", "\\|")
        .replace("\r", " ")
        .replace("\n", " ")
    )


def format_locations(values: Iterable[str]) -> str:
    ordered = sorted(values)

    if not ordered:
        return "—"

    return "<br>".join(
        f"`{escape_markdown(value)}`"
        for value in ordered
    )


def generate_report(
    result: ScanResult,
    root: Path,
    res_dirs: list[Path],
    asset_dirs: list[Path],
    module: str,
) -> str:
    resources = result.resources

    groups = {
        "used": [r for r in resources if classify(r) == "used"],
        "uncertain": [
            r for r in resources if classify(r) == "uncertain"
        ],
        "dynamic": [
            r for r in resources if classify(r) == "dynamic-risk"
        ],
        "unused": [
            r for r in resources if classify(r) == "unused"
        ],
    }

    lines: list[str] = []

    def add(value: str = "") -> None:
        lines.append(value)

    title = "Android Resource / Assets 使用情况报告"

    if module:
        title = f"{module} - {title}"

    add(f"# {title}")
    add()
    add(f"- Scanner version: `{VERSION}`")
    add(f"- Repository: `{root}`")
    add("- Scan mode: 全仓库文本引用搜索")
    add()

    add("## 1. 扫描统计")
    add()
    add("| 项目 | 数量 |")
    add("|---|---:|")
    add(f"| 资源总数 | {len(resources)} |")
    add(f"| 明确引用 | {len(groups['used'])} |")
    add(f"| 疑似引用 | {len(groups['uncertain'])} |")
    add(f"| 动态访问风险 | {len(groups['dynamic'])} |")
    add(f"| 疑似未使用 | {len(groups['unused'])} |")
    add(f"| 扫描文本文件 | {result.scanned_files} |")
    add(f"| 跳过文件 | {result.skipped_files} |")
    add()

    add("## 2. 扫描目录")
    add()
    add("### Android res")
    add()

    for path in res_dirs:
        add(f"- `{relative_path(path, root)}`")

    if not res_dirs:
        add("- 无")

    add()
    add("### Assets")
    add()

    for path in asset_dirs:
        add(f"- `{relative_path(path, root)}`")

    if not asset_dirs:
        add("- 无")

    add()

    add("## 3. 分类说明")
    add()
    add("- **明确引用**：找到资源 ID 或完整 Assets 路径引用。")
    add("- **疑似引用**：只匹配到 Assets 文件名，无法证明实际访问。")
    add("- **动态访问风险**：扫描到动态资源 API，无法静态确定具体资源。")
    add("- **疑似未使用**：未找到明确引用、文件名引用或相关动态访问风险。")
    add()
    add(
        "> 疑似未使用不等于可安全删除。反射、JNI、远程配置、"
        "运行时拼接和第三方 SDK 仍可能访问资源。"
    )
    add()

    def write_table(
        heading: str,
        items: list[Resource],
        show_references: bool = True,
    ) -> None:
        add(f"## {heading}")
        add()

        if not items:
            add("无。")
            add()
            return

        add(
            "| 类型 | 名称 | Qualifier | 路径 | "
            "引用位置 | 动态风险 |"
        )
        add("|---|---|---|---|---|---|")

        ordered = sorted(
            items,
            key=lambda r: (
                r.resource_type,
                r.name,
                r.relative_path,
            ),
        )

        for resource in ordered:
            references = (
                resource.references | resource.uncertain_references
            )

            if not show_references:
                reference_text = "未发现"
            else:
                reference_text = format_locations(references)

            dynamic_text = ", ".join(
                sorted(resource.dynamic_reasons)
            ) or "—"

            add(
                f"| `{escape_markdown(resource.resource_type)}` "
                f"| `{escape_markdown(resource.name)}` "
                f"| `{escape_markdown(resource.qualifier or '-')}` "
                f"| `{escape_markdown(resource.relative_path)}` "
                f"| {reference_text} "
                f"| {escape_markdown(dynamic_text)} |"
            )

        add()

    write_table("4. 明确引用资源", groups["used"])
    write_table("5. 疑似引用资源", groups["uncertain"])
    write_table("6. 动态访问风险资源", groups["dynamic"])
    write_table(
        "7. 疑似未使用资源",
        groups["unused"],
        show_references=False,
    )

    add("## 8. 资源依赖关系")
    add()
    dependency_resources = [
        r for r in resources if r.dependencies
    ]

    if not dependency_resources:
        add("未发现可识别的资源依赖关系。")
    else:
        add("| 资源 | 文件 | 依赖 |")
        add("|---|---|---|")

        for resource in sorted(
            dependency_resources,
            key=lambda r: (r.key, r.relative_path),
        ):
            dependencies = "<br>".join(
                f"`{escape_markdown(dep)}`"
                for dep in sorted(resource.dependencies)
            )

            add(
                f"| `{escape_markdown(resource.key)}` "
                f"| `{escape_markdown(resource.relative_path)}` "
                f"| {dependencies} |"
            )

    add()

    add("## 9. 被其他资源引用的资源")
    add()

    referenced_by_resources = [
        r for r in resources if r.referenced_by
    ]

    if not referenced_by_resources:
        add("无。")
    else:
        add("| 目标资源 | 引用来源 |")
        add("|---|---|")

        for resource in sorted(
            referenced_by_resources,
            key=lambda r: r.key,
        ):
            add(
                f"| `{escape_markdown(resource.key)}` "
                f"| {format_locations(resource.referenced_by)} |"
            )

    add()

    add("## 10. 动态访问 API")
    add()

    if result.dynamic_files:
        add("| API | 文件位置 |")
        add("|---|---|")

        for api, locations in sorted(result.dynamic_files.items()):
            add(
                f"| `{escape_markdown(api)}` "
                f"| {format_locations(locations)} |"
            )
    else:
        add("未检测到已配置的动态访问 API。")

    add()

    add("## 11. 同名资源与变体")
    add()

    by_key: dict[str, list[Resource]] = defaultdict(list)

    for resource in resources:
        if resource.resource_type != "asset":
            by_key[resource.key].append(resource)

    duplicate_groups = {
        key: values
        for key, values in by_key.items()
        if len(values) > 1
    }

    if not duplicate_groups:
        add("未发现同名资源变体。")
    else:
        add("| 资源 | 变体文件 |")
        add("|---|---|")

        for key, values in sorted(duplicate_groups.items()):
            paths = "<br>".join(
                f"`{escape_markdown(v.relative_path)}`"
                for v in values
            )

            add(f"| `{escape_markdown(key)}` | {paths} |")

    add()

    add("## 12. 扫描异常")
    add()

    if result.errors:
        for error in result.errors:
            add(f"- {escape_markdown(error)}")
    else:
        add("无。")

    add()

    add("## 13. 重要限制")
    add()
    add("1. 不执行 Gradle 构建，不读取 AAPT 最终资源表。")
    add("2. 不模拟运行时反射或动态资源名称拼接。")
    add("3. 不保证识别 JNI、Native、第三方 SDK 的全部资源访问。")
    add("4. 不分析远程服务器返回的资源名称。")
    add("5. 资源别名和间接引用只在静态可识别范围内分析。")
    add("6. `tools:` 命名空间中的设计时引用不代表运行时使用。")
    add("7. 多模块同名资源按资源类型和名称聚合，保留各自文件路径。")
    add()
    add("## 14. 删除前建议")
    add()
    add("- 检查动态访问风险资源。")
    add("- 检查疑似未使用资源是否被其他模块引用。")
    add("- 检查 Manifest、Navigation、主题和 XML 间接引用。")
    add("- 检查 BuildType、ProductFlavor 和 sourceSets。")
    add("- 检查 JNI、反射、WebView 和远程配置。")
    add("- 删除前执行目标构建变体的构建与测试。")
    add()

    return "\n".join(lines)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Android 全仓库 Resource / Assets 使用情况扫描器"
    )

    parser.add_argument(
        "--root",
        default=".",
        help="仓库根目录",
    )

    parser.add_argument(
        "--res",
        action="append",
        default=[],
        help="目标 res 目录，可重复指定",
    )

    parser.add_argument(
        "--assets",
        action="append",
        default=[],
        help="目标 assets 目录，可重复指定",
    )

    parser.add_argument(
        "--output",
        default="tools/resource_usage/resource_usage.md",
        help="Markdown 报告输出路径",
    )

    parser.add_argument(
        "--module",
        default="",
        help="报告中的模块名称",
    )

    parser.add_argument(
        "--include-hidden",
        action="store_true",
        help="允许扫描隐藏目录（仍跳过配置的忽略目录）",
    )

    return parser.parse_args()


def scan_repository(
    root: Path,
    res_dirs: list[Path],
    asset_dirs: list[Path],
) -> ScanResult:
    resources = parse_file_resources(res_dirs, root)
    assets = parse_assets(asset_dirs, root)

    resources.extend(assets)

    result = ScanResult(resources=resources)

    asset_by_path, asset_by_name = build_asset_indexes(assets)
    resource_index = build_index(resources)

    for source in collect_source_files(root):
        text = read_text(source)

        if text is None:
            result.skipped_files += 1
            continue

        result.scanned_files += 1

        text = strip_comments(
            text,
            source.suffix.lower(),
        )

        try:
            scan_android_references(
                text,
                source,
                root,
                resource_index,
            )

            scan_asset_references(
                text,
                source,
                root,
                assets,
                asset_by_path,
                asset_by_name,
            )

            detect_dynamic_access(
                text,
                source,
                root,
                result,
            )

        except Exception as exc:
            result.errors.append(
                f"{relative_path(source, root)}: {exc}"
            )

    build_resource_dependencies(resources, root)

    apply_dynamic_risk(
        resources,
        result.dynamic_files,
    )

    return result


def main() -> int:
    args = parse_args()

    root = Path(args.root).resolve()

    if not root.exists() or not root.is_dir():
        print(f"[ERROR] Invalid repository root: {root}")
        return 1

    automatic_res, automatic_assets = discover_resource_dirs(root)

    res_dirs = resolve_dirs(
        root,
        args.res,
        automatic_res,
    )

    asset_dirs = resolve_dirs(
        root,
        args.assets,
        automatic_assets,
    )

    print(f"[INFO] Scanner version: {VERSION}")
    print(f"[INFO] Repository: {root}")
    print(f"[INFO] Resource directories: {len(res_dirs)}")
    print(f"[INFO] Assets directories: {len(asset_dirs)}")

    result = scan_repository(
        root,
        res_dirs,
        asset_dirs,
    )

    report = generate_report(
        result,
        root,
        res_dirs,
        asset_dirs,
        args.module,
    )

    output = Path(args.output)

    if not output.is_absolute():
        output = root / output

    output.parent.mkdir(
        parents=True,
        exist_ok=True,
    )

    output.write_text(
        report,
        encoding="utf-8",
    )

    counts = defaultdict(int)

    for resource in result.resources:
        counts[classify(resource)] += 1

    print()
    print("[DONE] Scan completed")
    print(f"[RESULT] Total: {len(result.resources)}")
    print(f"[RESULT] Used: {counts['used']}")
    print(f"[RESULT] Uncertain: {counts['uncertain']}")
    print(f"[RESULT] Dynamic risk: {counts['dynamic-risk']}")
    print(f"[RESULT] Unused candidates: {counts['unused']}")
    print(f"[RESULT] Scanned files: {result.scanned_files}")
    print(f"[RESULT] Skipped files: {result.skipped_files}")
    print(f"[REPORT] {output}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
