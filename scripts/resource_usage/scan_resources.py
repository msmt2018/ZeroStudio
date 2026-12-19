
#!/usr/bin/env python3
from __future__ import annotations

import argparse
import re
import sys
import xml.etree.ElementTree as ET

from collections import deque
from dataclasses import dataclass, field
from pathlib import Path


SKIP_DIRS = {
    ".git", ".gradle", ".idea", ".kotlin",
    "build", "out", "target", "node_modules",
    ".cxx", ".externalNativeBuild",
    ".venv", "__pycache__", "dist"
}

RESOURCE_TYPES = {
    "anim", "animator", "color", "drawable", "font",
    "interpolator", "layout", "menu", "mipmap",
    "navigation", "raw", "transition", "xml"
}

TEXT_EXTENSIONS = {
    ".kt", ".kts", ".java", ".xml", ".gradle",
    ".properties", ".pro", ".html", ".htm",
    ".css", ".js", ".mjs", ".c", ".cc", ".cpp",
    ".h", ".hpp", ".json", ".txt", ".yaml",
    ".yml", ".toml"
}

ANDROID_REFERENCE = re.compile(
    r"(?<![\w$])@(?P<create>\+)?"
    r"(?:(?P<package>[\w.]+):)?"
    r"(?P<type>[\w]+)/(?P<name>[\w.]+)"
)

THEME_REFERENCE = re.compile(
    r"(?<![\w$])\?"
    r"(?:(?P<package>[\w.]+):)?"
    r"(?:(?:attr)/)?"
    r"(?P<name>[A-Za-z_]\w*)"
)

R_REFERENCE = re.compile(
    r"(?<![\w$])"
    r"(?:(?P<package>[\w.]+)\.)?"
    r"R\.(?P<type>[\w]+)\.(?P<name>[\w]+)"
)

ASSET_URL = re.compile(
    r"(?:src|href)\s*=\s*[\"'](?P<path>[^\"'?#]+)"
    r"|url\(\s*[\"']?(?P<css>[^)\"']+)",
    re.IGNORECASE
)

ASSET_LITERAL = re.compile(
    r"[\"']([^\"'\\\s]+\.[A-Za-z0-9]{1,8})[\"']"
)


@dataclass(frozen=True, order=True)
class ResourceKey:
    resource_type: str
    name: str


@dataclass
class ResourceVariant:
    path: Path
    qualifier: str
    content: str | None


@dataclass
class ResourceNode:
    key: ResourceKey
    variants: list[ResourceVariant] = field(default_factory=list)
    dependencies: set[ResourceKey] = field(default_factory=set)
    direct: bool = False
    evidence: list[str] = field(default_factory=list)


@dataclass
class AssetNode:
    path: Path
    root: Path
    relative_path: str
    content: str | None
    dependencies: set[str] = field(default_factory=set)
    direct: bool = False
    evidence: list[str] = field(default_factory=list)


def should_skip(path: Path) -> bool:
    return any(part in SKIP_DIRS for part in path.parts)


def iter_files(root: Path):
    if root.is_file():
        yield root
        return

    if not root.exists():
        return

    for path in root.rglob("*"):
        if path.is_file() and not should_skip(path):
            yield path


def read_text(path: Path) -> str | None:
    try:
        return path.read_text(encoding="utf-8")
    except (OSError, UnicodeError):
        return None


def language(path: Path) -> str:
    return {
        ".kt": "kotlin",
        ".kts": "kotlin",
        ".java": "java",
        ".xml": "xml",
        ".html": "html",
        ".htm": "html",
    }.get(path.suffix.lower(), "other")


def strip_comments(text: str, lang: str) -> str:
    """
    删除注释，但保留字符串内容。
    避免将 URL 中的 // 当作代码注释。
    """

    output = list(text)
    index = 0
    length = len(text)

    quote = None
    triple = False

    while index < length:
        if quote is not None:
            if triple and text.startswith(quote * 3, index):
                index += 3
                quote = None
                triple = False
                continue

            if not triple and text[index] == "\\":
                index += 2
                continue

            if not triple and text[index] == quote:
                quote = None

            index += 1
            continue

        if lang == "xml" and text.startswith("<!--", index):
            end = text.find("-->", index + 4)
            end = length if end < 0 else end + 3

            for pos in range(index, end):
                if output[pos] != "\n":
                    output[pos] = " "

            index = end
            continue

        if lang == "kotlin" and text.startswith('"""', index):
            quote = '"'
            triple = True
            index += 3
            continue

        if text[index] in ("'", '"', "`"):
            quote = text[index]
            index += 1
            continue

        if text.startswith("//", index) and lang not in ("xml", "html"):
            end = text.find("\n", index)
            end = length if end < 0 else end

            for pos in range(index, end):
                output[pos] = " "

            index = end
            continue

        if text.startswith("/*", index) and lang not in ("xml", "html"):
            end = text.find("*/", index + 2)
            end = length if end < 0 else end + 2

            for pos in range(index, end):
                if output[pos] != "\n":
                    output[pos] = " "

            index = end
            continue

        index += 1

    return "".join(output)


def get_resource_directory(path: Path, root: Path):
    try:
        relative = path.relative_to(root)
    except ValueError:
        return None

    if len(relative.parts) < 2:
        return None

    parts = relative.parts[0].split("-")
    resource_type = parts[0]
    qualifier = "-".join(parts[1:])

    if resource_type == "values":
        return resource_type, qualifier

    if resource_type in RESOURCE_TYPES:
        return resource_type, qualifier

    return None


class ResourceScanner:

    def __init__(
        self,
        project: Path,
        resource_roots: list[Path],
        asset_roots: list[Path],
        include_tools: bool = False,
        public_is_root: bool = False
    ):
        self.project = project.resolve()
        self.resource_roots = [p.resolve() for p in resource_roots]
        self.asset_roots = [p.resolve() for p in asset_roots]

        self.include_tools = include_tools
        self.public_is_root = public_is_root

        self.resources: dict[ResourceKey, ResourceNode] = {}
        self.assets: dict[str, AssetNode] = {}

        self.dynamic_risks: list[str] = []
        self.parse_errors: list[tuple[Path, str]] = []

        self.source_count = 0

    def get_node(self, key: ResourceKey):
        return self.resources.setdefault(key, ResourceNode(key))

    def add_resource(self, key: ResourceKey, variant: ResourceVariant):
        self.get_node(key).variants.append(variant)

    def discover_resources(self):
        for root in self.resource_roots:
            for path in iter_files(root):
                info = get_resource_directory(path, root)

                if info is None:
                    continue

                resource_type, qualifier = info
                content = read_text(path)

                if resource_type == "values":
                    self.parse_values(path, qualifier, content)
                    continue

                name = (
                    path.name[:-6]
                    if path.name.endswith(".9.png")
                    else path.stem
                )

                if not re.fullmatch(r"[a-z][a-z0-9_]*", name):
                    self.parse_errors.append(
                        (path, "资源文件名不符合 Android 命名规范")
                    )
                    continue

                self.add_resource(
                    ResourceKey(resource_type, name),
                    ResourceVariant(path, qualifier, content)
                )

    def parse_values(self, path, qualifier, content):
        if content is None:
            self.parse_errors.append((path, "无法读取 Values XML"))
            return

        try:
            root = ET.fromstring(content)
        except ET.ParseError as error:
            self.parse_errors.append((path, str(error)))
            return

        for element in list(root):
            tag = element.tag.split("}")[-1]
            name = element.attrib.get("name")

            if tag == "public":
                if name and element.attrib.get("type"):
                    key = ResourceKey(element.attrib["type"], name)
                    self.add_resource(
                        key,
                        ResourceVariant(path, qualifier, None)
                    )

                    if self.public_is_root:
                        node = self.get_node(key)
                        node.direct = True
                        node.evidence.append("public resource export")

                continue

            if tag == "declare-styleable":
                if name:
                    self.add_resource(
                        ResourceKey("styleable", name),
                        ResourceVariant(path, qualifier, content)
                    )

                for child in list(element):
                    if child.tag.split("}")[-1] != "attr":
                        continue

                    attr_name = child.attrib.get("name")

                    if attr_name:
                        attr_name = attr_name.split(":")[-1]
                        self.add_resource(
                            ResourceKey("attr", attr_name),
                            ResourceVariant(path, qualifier, content)
                        )

                continue

            if tag == "item":
                kind = element.attrib.get("type")
            elif tag in ("string-array", "integer-array"):
                kind = "array"
            else:
                kind = tag

            if name and kind:
                self.add_resource(
                    ResourceKey(kind, name),
                    ResourceVariant(path, qualifier, content)
                )

    def extract_references(self, text, is_xml=False):
        cleaned = strip_comments(text, "xml" if is_xml else "other")
        references = set()

        for match in ANDROID_REFERENCE.finditer(cleaned):
            if match.group("create"):
                continue

            if match.group("package") == "android":
                continue

            references.add(
                ResourceKey(
                    match.group("type"),
                    match.group("name")
                )
            )

        for match in THEME_REFERENCE.finditer(cleaned):
            if match.group("package") == "android":
                continue

            references.add(
                ResourceKey("attr", match.group("name"))
            )

        if is_xml and not self.include_tools:
            try:
                root = ET.fromstring(text)

                for element in root.iter():
                    for attribute, value in element.attrib.items():
                        if attribute.startswith(
                            "{http://schemas.android.com/tools}"
                        ):
                            references -= self.extract_references(value)

            except ET.ParseError:
                pass

        return references

    def build_resource_dependencies(self):
        for node in self.resources.values():
            for variant in node.variants:
                if not variant.content:
                    continue

                is_xml = variant.path.suffix.lower() == ".xml"

                references = self.extract_references(
                    variant.content,
                    is_xml
                )

                for target in references:
                    if target == node.key:
                        continue

                    if target in self.resources:
                        node.dependencies.add(target)

                if node.key.resource_type == "style":
                    self.add_style_parent(node, variant)

    def add_style_parent(self, node, variant):
        try:
            root = ET.fromstring(variant.content)
        except ET.ParseError:
            return

        for element in root.iter("style"):
            if element.attrib.get("name") != node.key.name:
                continue

            parent = element.attrib.get("parent", "")
            parent = parent.removeprefix("@style/")

            target = ResourceKey("style", parent)

            if target in self.resources:
                node.dependencies.add(target)

    def scan_source_code(self):
        for path in iter_files(self.project):
            if path.suffix.lower() not in TEXT_EXTENSIONS:
                continue

            if any(
                path == root or root in path.parents
                for root in self.resource_roots + self.asset_roots
            ):
                continue

            text = read_text(path)

            if text is None:
                continue

            self.source_count += 1
            cleaned = strip_comments(text, language(path))

            self.scan_r_references(path, cleaned)

            if path.suffix.lower() == ".xml":
                self.scan_xml_references(path, cleaned)

            self.scan_asset_literals(path, cleaned)
            self.scan_dynamic_access(path, cleaned)

    def scan_r_references(self, path, text):
        for match in R_REFERENCE.finditer(text):
            if match.group("package") == "android":
                continue

            key = ResourceKey(
                match.group("type"),
                match.group("name")
            )

            if key not in self.resources:
                continue

            node = self.get_node(key)
            node.direct = True
            node.evidence.append(f"R 引用: {path}")

    def scan_xml_references(self, path, text):
        for key in self.extract_references(text, True):
            if key not in self.resources:
                continue

            node = self.get_node(key)
            node.direct = True
            node.evidence.append(f"XML 引用: {path}")

    def scan_asset_literals(self, path, text):
        literals = set(ASSET_LITERAL.findall(text))

        for literal in literals:
            normalized = literal.replace("\\", "/").lstrip("/")

            for asset in self.assets.values():
                if (
                    asset.relative_path == normalized
                    or asset.relative_path.endswith("/" + normalized)
                ):
                    asset.direct = True
                    asset.evidence.append(f"路径引用: {path}")

    def scan_dynamic_access(self, path, text):
        if "getIdentifier" in text:
            calls = re.findall(
                r'getIdentifier\s*\(\s*["\']([^"\']+)["\']'
                r'\s*,\s*["\']([^"\']+)["\']',
                text
            )

            if calls:
                for name, kind in calls:
                    key = ResourceKey(kind, name)

                    if key in self.resources:
                        node = self.get_node(key)
                        node.direct = True
                        node.evidence.append(
                            f"getIdentifier 字面量: {path}"
                        )
            else:
                self.dynamic_risks.append(
                    f"{path}: getIdentifier 参数动态化"
                )

        if re.search(
            r"\b(?:AAssetManager_open|assets\.open|openFd)\s*\(",
            text
        ):
            if not re.search(
                r'''(?:open|openFd)\s*\(\s*["'][^"']+["']''',
                text
            ):
                self.dynamic_risks.append(
                    f"{path}: AssetManager 路径动态化"
                )

    def discover_assets(self):
        for root in self.asset_roots:
            for path in iter_files(root):
                relative = path.relative_to(root).as_posix()

                content = (
                    read_text(path)
                    if path.suffix.lower() in TEXT_EXTENSIONS
                    else None
                )

                identity = root.as_posix() + "::" + relative

                self.assets[identity] = AssetNode(
                    path,
                    root,
                    relative,
                    content
                )

    def build_asset_dependencies(self):
        for identity, asset in self.assets.items():
            if not asset.content:
                continue

            for match in ASSET_URL.finditer(asset.content):
                value = match.group("path") or match.group("css") or ""
                value = value.strip().strip("'\"")

                if not value:
                    continue

                if value.startswith(
                    ("http:", "https:", "data:", "file:", "#")
                ):
                    continue

                relative = (
                    Path(asset.relative_path).parent / value.split("?")[0]
                ).as_posix()

                for target_id, target in self.assets.items():
                    if (
                        target.root == asset.root
                        and target.relative_path == relative
                    ):
                        asset.dependencies.add(target_id)

    def calculate_reachability(self):
        self.build_resource_dependencies()
        self.build_asset_dependencies()

        queue = deque(
            key
            for key, node in self.resources.items()
            if node.direct
        )

        used_resources = set(queue)

        while queue:
            current = queue.popleft()

            for target in self.resources[current].dependencies:
                if target not in used_resources:
                    used_resources.add(target)
                    queue.append(target)

        asset_queue = deque(
            identity
            for identity, asset in self.assets.items()
            if asset.direct
        )

        used_assets = set(asset_queue)

        while asset_queue:
            current = asset_queue.popleft()

            for target in self.assets[current].dependencies:
                if target not in used_assets:
                    used_assets.add(target)
                    asset_queue.append(target)

        return used_resources, used_assets

    def generate_report(self, output):
        used_resources, used_assets = self.calculate_reachability()

        lines = [
            "# Android Resource / Assets 使用情况报告",
            "",
            f"- 项目目录：`{self.project}`",
            f"- 资源逻辑项：{len(self.resources)}",
            f"- 资源文件变体：{sum(len(n.variants) for n in self.resources.values())}",
            f"- Assets 文件：{len(self.assets)}",
            f"- 扫描源码文件：{self.source_count}",
            f"- 可达资源：{len(used_resources)}",
            f"- 可达 Assets：{len(used_assets)}",
            "",
            "> 未发现引用不代表可以安全删除。反射、JNI、运行时拼接、服务端下发资源名称及构建变体可能造成静态扫描漏报。",
            ""
        ]

        def section(title, values):
            lines.extend([f"## {title}", ""])
            lines.extend(values or ["- 无"])
            lines.append("")

        used_lines = []
        unused_lines = []

        for key, node in sorted(self.resources.items()):
            for variant in sorted(
                node.variants,
                key=lambda value: str(value.path)
            ):
                item = (
                    f"- `{key.resource_type}/{key.name}` — "
                    f"`{variant.path}` "
                    f"（{variant.qualifier or 'default'}）"
                )

                if key in used_resources:
                    reason = "直接引用" if node.direct else "依赖链可达"
                    used_lines.append(item + f"；{reason}")
                else:
                    unused_lines.append(item)

        section("已使用资源（包含间接依赖）", used_lines)
        section("未发现引用的资源候选", unused_lines)

        asset_used = []
        asset_unused = []

        for identity, asset in sorted(self.assets.items()):
            item = f"- `{asset.relative_path}` — `{asset.path}`"

            if identity in used_assets:
                asset_used.append(item)
            else:
                asset_unused.append(item)

        section("已使用 Assets", asset_used)
        section("未发现引用的 Assets 候选", asset_unused)

        section(
            "动态引用风险",
            [f"- {item}" for item in self.dynamic_risks]
        )

        section(
            "解析错误 / 无法分析",
            [f"- `{path}`：{error}" for path, error in self.parse_errors]
        )

        evidence = []

        for key, node in sorted(self.resources.items()):
            if node.evidence:
                evidence.append(
                    f"- `{key.resource_type}/{key.name}`："
                    + "；".join(dict.fromkeys(node.evidence))
                )

        section("直接引用证据", evidence)

        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text("\n".join(lines), encoding="utf-8")

        return len(used_resources), len(used_assets)


def discover_roots(project, explicit, folder_name):
    if explicit:
        result = []

        for value in explicit:
            path = Path(value)

            if not path.is_absolute():
                path = project / path

            result.append(path.resolve())

        return result

    return sorted(
        path.resolve()
        for path in project.rglob(folder_name)
        if path.is_dir() and not should_skip(path)
    )


def main():
    parser = argparse.ArgumentParser(
        description="Android Resource / Assets 全局静态引用分析"
    )

    parser.add_argument("--project", default=".")
    parser.add_argument(
        "--res",
        action="append",
        default=[],
        help="指定 res 目录，可重复指定"
    )
    parser.add_argument(
        "--assets",
        action="append",
        default=[],
        help="指定 assets 目录，可重复指定"
    )
    parser.add_argument(
        "--output",
        default="resource_usage.md"
    )
    parser.add_argument(
        "--include-tools-refs",
        action="store_true"
    )
    parser.add_argument(
        "--public-is-root",
        action="store_true"
    )

    args = parser.parse_args()

    project = Path(args.project).resolve()

    if not project.is_dir():
        print(f"项目目录不存在：{project}", file=sys.stderr)
        return 2

    resource_roots = discover_roots(
        project, args.res, "res"
    )

    asset_roots = discover_roots(
        project, args.assets, "assets"
    )

    scanner = ResourceScanner(
        project,
        resource_roots,
        asset_roots,
        args.include_tools_refs,
        args.public_is_root
    )

    scanner.discover_resources()
    scanner.discover_assets()
    scanner.scan_source_code()

    output = Path(args.output)

    if not output.is_absolute():
        output = project / output

    resource_count, asset_count = scanner.generate_report(output)

    print(f"扫描完成：资源可达 {resource_count} 项")
    print(f"Assets 可达 {asset_count} 项")
    print(f"报告位置：{output}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
