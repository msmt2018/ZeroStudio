#!/usr/bin/env python3
"""Conservative Android resource/XML audit for ZeroStudio.

The scanner reports candidates; it never edits source files. cleanup.patch is a
reviewable unified diff containing only unreferenced <string> entries when no
dynamic resource lookup is detected anywhere in the scanned source tree.
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import os
import re
import sys
import zipfile
from collections import defaultdict
from pathlib import Path
from xml.etree import ElementTree as ET
from difflib import unified_diff

SKIP_DIRS = {".git", ".gradle", ".idea", "build", "out", "node_modules", ".kotlin"}
SOURCE_SUFFIXES = {
    ".kt", ".kts", ".java", ".xml", ".gradle", ".properties", ".json",
    ".yaml", ".yml", ".html", ".js", ".ts", ".pro", ".cfg", ".txt", ".md",
}
REF_RE = re.compile(r"[@?](?:\+)?(?:(?P<pkg>[A-Za-z0-9_.]+):)?(?P<type>[A-Za-z][A-Za-z0-9_]*)/(?P<name>[A-Za-z0-9_.]+)")
R_RE = re.compile(r"\bR\.(?P<type>[A-Za-z][A-Za-z0-9_]*)\.(?P<name>[A-Za-z0-9_]+)")
DYNAMIC_RE = re.compile(
    r"\b(getIdentifier|Resources\.getIdentifier|openRawResource|assets\.open|"
    r"AssetManager|Class\.forName|loadClass)\b"
)
VALUE_TYPES = {
    "string", "plurals", "string-array", "integer-array", "array", "bool",
    "color", "dimen", "integer", "fraction", "style", "attr", "id",
    "drawable", "mipmap", "anim", "animator", "interpolator", "transition",
    "menu", "xml", "layout", "navigation", "font", "raw",
}

def rel(path: Path, root: Path) -> str:
    return path.relative_to(root).as_posix()

def walk_files(root: Path):
    for current, dirs, files in os.walk(root):
        dirs[:] = [name for name in dirs if name not in SKIP_DIRS]
        for name in files:
            yield Path(current) / name

def read_text(path: Path) -> str | None:
    try:
        return path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        return None

def csv_write(path: Path, rows: list[dict], fields: list[str]):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fields, extrasaction="ignore")
        writer.writeheader()
        writer.writerows(rows)

def xml_resource_type(element: ET.Element, folder_type: str) -> str | None:
    tag = element.tag.rsplit("}", 1)[-1]
    if tag == "item":
        return element.attrib.get("type")
    if tag in {"public", "overlayable", "eat-comment", "skip"}:
        return None
    if tag in {"string-array", "integer-array"}:
        return "array"
    if tag in VALUE_TYPES:
        return tag
    return None

def resource_dirs(root: Path):
    for path in walk_files(root):
        if "res" in path.parts:
            idx = len(path.parts) - 1 - list(reversed(path.parts)).index("res")
            if idx + 1 < len(path.parts) - 1 and path.parts[idx + 1].split("-")[0] in VALUE_TYPES | {"values"}:
                yield path.parents[len(path.parts) - idx - 2] if False else path.parents[0]
    # Actual resource files are found below by locating each src/**/res directory.
    seen = set()
    for p in walk_files(root):
        parts = p.parts
        for i, part in enumerate(parts):
            if part == "res" and i + 1 < len(parts):
                d = Path(*parts[:i + 1])
                if d.is_dir() and d not in seen:
                    seen.add(d)
                    yield d
                break

def find_resource_roots(root: Path) -> list[Path]:
    found = set()
    for p in walk_files(root):
        for i, part in enumerate(p.parts):
            if part == "res" and i + 1 < len(p.parts):
                candidate = Path(*p.parts[:i + 1])
                if candidate.is_dir():
                    found.add(candidate)
                break
    return sorted(found)

def scan(root: Path, out: Path, apk: Path | None):
    all_files = list(walk_files(root))
    dynamic_hits = []
    asset_dynamic_hits = []
    references = defaultdict(set)
    asset_references = set()
    all_source_content = []

    for path in all_files:
        if path.suffix.lower() not in SOURCE_SUFFIXES:
            continue
        text = read_text(path)
        if text is None:
            continue
        all_source_content.append(text)
        for match in REF_RE.finditer(text):
            if match.group("pkg") not in {"android"}:
                references[(match.group("type"), match.group("name"))].add(rel(path, root))
        for match in R_RE.finditer(text):
            references[(match.group("type"), match.group("name"))].add(rel(path, root))
        if DYNAMIC_RE.search(text):
            dynamic_hits.append(rel(path, root))
        if re.search(r"\bassets\.(?:open|openFd|list)\s*\(\s*[^\"']+|\bAssetManager\b", text):
            asset_dynamic_hits.append(rel(path, root))
        for match in re.finditer(r"\bassets\.(?:open|openFd|list)\s*\(\s*[\"']([^\"']+)", text):
            asset_references.add(match.group(1))

    definitions = []
    duplicate_names = []
    duplicate_values = []
    file_hashes = defaultdict(list)
    string_spans = defaultdict(list)
    xml_errors = []
    duplicate_xml_nodes = []

    # Parse every repository XML file, not only values XML. This catches malformed
    # layouts, manifests, navigation, menu, drawable and preference XML as well.
    for xml_path in (p for p in all_files if p.suffix.lower() == ".xml"):
        xml_text = read_text(xml_path)
        if xml_text is None:
            continue
        try:
            xml_root = ET.fromstring(xml_text)
        except ET.ParseError as exc:
            xml_errors.append({"path": rel(xml_path, root), "error": str(exc)})
            continue
        for parent in xml_root.iter():
            siblings = defaultdict(list)
            for child in list(parent):
                node_name = child.attrib.get("name")
                if node_name:
                    siblings[(child.tag.rsplit("}", 1)[-1], node_name)].append(child)
            for (tag_name, node_name), nodes in siblings.items():
                if len(nodes) > 1:
                    duplicate_xml_nodes.append({
                        "tag": tag_name, "name": node_name,
                        "path": rel(xml_path, root), "count": len(nodes),
                    })

    for res_root in find_resource_roots(root):
        for path in res_root.rglob("*"):
            if not path.is_file():
                continue
            folder = path.parent.name
            folder_type = folder.split("-", 1)[0]
            qualifier = folder[len(folder_type):].lstrip("-")
            resource_type = folder_type
            if resource_type == "values":
                text = read_text(path)
                if text is None:
                    continue
                try:
                    parsed = ET.fromstring(text)
                except ET.ParseError:
                    continue
                seen_local = defaultdict(list)
                for child in list(parsed):
                    typ = xml_resource_type(child, folder_type)
                    name = child.attrib.get("name")
                    if not typ or not name:
                        continue
                    key = (typ, name, qualifier)
                    seen_local[key].append(child)
                    value = "".join(child.itertext()).strip()
                    definitions.append({
                        "type": typ, "name": name, "qualifier": qualifier,
                        "path": rel(path, root), "value": value,
                        "used": bool(references.get((typ, name))),
                        "dynamic_lookup": bool(dynamic_hits),
                    })
                    if typ == "string":
                        string_spans[(path, name)].append(value)
                for key, elements in seen_local.items():
                    if len(elements) > 1:
                        duplicate_names.append({
                            "type": key[0], "name": key[1], "qualifier": key[2],
                            "path": rel(path, root), "count": len(elements),
                            "severity": "error",
                        })
            else:
                name = path.stem
                key = (resource_type, name)
                definitions.append({
                    "type": resource_type, "name": name, "qualifier": qualifier,
                    "path": rel(path, root), "value": "",
                    "used": bool(references.get(key)),
                    "dynamic_lookup": bool(dynamic_hits),
                })
            try:
                digest = hashlib.sha256(path.read_bytes()).hexdigest()
                file_hashes[digest].append(rel(path, root))
            except OSError:
                pass

    asset_roots = set()
    for p in all_files:
        for i, part in enumerate(p.parts):
            if part == "assets":
                asset_roots.add(Path(*p.parts[:i + 1]))
                break
    asset_candidates = []
    for asset_root in sorted(asset_roots):
        for asset_path in asset_root.rglob("*"):
            if not asset_path.is_file():
                continue
            rel_asset = asset_path.relative_to(asset_root).as_posix()
            try:
                digest = hashlib.sha256(asset_path.read_bytes()).hexdigest()
                file_hashes[digest].append(rel(asset_path, root))
            except OSError:
                pass
            used = any(
                rel_asset in content or asset_path.name in content
                for content in all_source_content
            )
            asset_candidates.append({
                "path": rel(asset_path, root),
                "asset_path": rel_asset,
                "used": used,
                "confidence": "unknown-dynamic-asset-access" if asset_dynamic_hits and not used else ("candidate" if not used else "referenced"),
                "reason": "asset path/name not found in source text" if not used else "literal asset path/name found in source",
            })

    # Duplicate resource keys across files with the same qualifier are likely
    # merge conflicts; different qualifiers are legitimate Android variants.
    grouped = defaultdict(list)
    for item in definitions:
        grouped[(item["type"], item["name"], item["qualifier"])].append(item)
    for (typ, name, qualifier), items in grouped.items():
        unique_paths = sorted({x["path"] for x in items})
        if len(unique_paths) > 1:
            duplicate_names.append({
                "type": typ, "name": name, "qualifier": qualifier,
                "path": ";".join(unique_paths), "count": len(unique_paths),
                "severity": "review",
            })

    value_groups = defaultdict(list)
    for item in definitions:
        if item["type"] == "string" and item["value"]:
            normalized = re.sub(r"\s+", " ", item["value"]).strip()
            value_groups[normalized].append(item)
    for value, items in value_groups.items():
        unique = {(x["path"], x["name"]) for x in items}
        if len(unique) > 1:
            duplicate_values.append({
                "normalized_value": value,
                "definitions": ";".join(f'{p}::{n}' for p, n in sorted(unique)),
                "count": len(unique),
                "severity": "review",
            })

    unused = []
    for item in definitions:
        if not item["used"]:
            item_copy = dict(item)
            if dynamic_hits:
                item_copy["confidence"] = "unknown-dynamic-lookup"
                item_copy["reason"] = "dynamic resource/reflection lookup found; do not delete automatically"
            else:
                item_copy["confidence"] = "candidate"
                item_copy["reason"] = "no static @type/name or R.type.name reference found"
            unused.append(item_copy)

    duplicate_files = [
        {"sha256": digest, "paths": ";".join(sorted(paths)), "count": len(paths)}
        for digest, paths in file_hashes.items() if len(paths) > 1
    ]

    # Generate a review patch only for unreferenced <string> nodes. It is never
    # applied by this tool. Dynamic lookup anywhere suppresses the patch.
    patch = []
    patch_notes = []
    if dynamic_hits:
        patch_notes.append("Patch generation suppressed: dynamic resource/reflection lookup detected.")
    else:
        candidates_by_file = defaultdict(set)
        for item in unused:
            if item["type"] == "string":
                candidates_by_file[item["path"]].add(item["name"])
        for path_rel, names in sorted(candidates_by_file.items()):
            source = (root / path_rel).read_text(encoding="utf-8")
            updated = source
            removed = []
            for name in sorted(names):
                pattern = re.compile(
                    r"(?m)^[ \t]*<string\b(?=[^>]*\bname\s*=\s*['\"]" +
                    re.escape(name) + r"['\"])[^>]*(?:/>|>.*?</string>)[ \t]*(?:\r?\n)?",
                    re.DOTALL,
                )
                updated, count = pattern.subn("", updated, count=1)
                if count:
                    removed.append(name)
            if removed and updated != source:
                patch.extend(unified_diff(
                    source.splitlines(True), updated.splitlines(True),
                    fromfile=f"a/{path_rel}", tofile=f"b/{path_rel}",
                ))
                patch_notes.append(f"{path_rel}: proposed removal of {', '.join(removed)}")
    (out / "cleanup.patch").write_text(
        "".join(patch) if patch else "# No automatic source edits proposed.\n# " + "\n# ".join(patch_notes or ["No high-confidence unused string entries found."]) + "\n",
        encoding="utf-8",
    )

    csv_write(out / "resource-definitions.csv", definitions,
              ["type", "name", "qualifier", "path", "value", "used", "dynamic_lookup"])
    csv_write(out / "duplicate-resource-names.csv", duplicate_names,
              ["type", "name", "qualifier", "path", "count", "severity"])
    csv_write(out / "duplicate-string-values.csv", duplicate_values,
              ["normalized_value", "definitions", "count", "severity"])
    csv_write(out / "unused-resource-candidates.csv", unused,
              ["type", "name", "qualifier", "path", "value", "confidence", "reason"])
    csv_write(out / "duplicate-files.csv", duplicate_files, ["sha256", "paths", "count"])
    csv_write(out / "xml-parse-errors.csv", xml_errors, ["path", "error"])
    csv_write(out / "duplicate-xml-nodes.csv", duplicate_xml_nodes,
              ["tag", "name", "path", "count"])
    csv_write(out / "unused-asset-candidates.csv", asset_candidates,
              ["path", "asset_path", "used", "confidence", "reason"])

    apk_rows = []
    if apk and apk.is_file():
        with zipfile.ZipFile(apk) as zf:
            for info in zf.infolist():
                if info.is_dir():
                    continue
                category = (
                    "dex" if re.fullmatch(r"classes\d*\.dex", Path(info.filename).name) else
                    "native" if info.filename.startswith("lib/") and info.filename.endswith(".so") else
                    "resource-xml" if info.filename.startswith("res/") and info.filename.endswith(".xml") else
                    "asset" if info.filename.startswith("assets/") else
                    "manifest" if info.filename == "AndroidManifest.xml" else
                    "resource-table" if info.filename == "resources.arsc" else
                    "other"
                )
                apk_rows.append({
                    "entry": info.filename, "category": category,
                    "compressed_bytes": info.compress_size, "uncompressed_bytes": info.file_size,
                    "compression_ratio": round(info.compress_size / info.file_size, 4) if info.file_size else 0,
                })
        csv_write(out / "apk-inventory.csv", apk_rows,
                  ["entry", "category", "compressed_bytes", "uncompressed_bytes", "compression_ratio"])

    summary = {
        "root": str(root),
        "resource_roots": [str(x.relative_to(root)) for x in find_resource_roots(root)],
        "resource_definition_count": len(definitions),
        "duplicate_resource_name_groups": len(duplicate_names),
        "duplicate_string_value_groups": len(duplicate_values),
        "unused_resource_candidates": len(unused),
        "duplicate_file_groups": len(duplicate_files),
        "xml_parse_errors": len(xml_errors),
        "duplicate_xml_node_groups": len(duplicate_xml_nodes),
        "asset_files": len(asset_candidates),
        "unused_asset_candidates": sum(1 for x in asset_candidates if not x["used"]),
        "dynamic_lookup_files": dynamic_hits,
        "dynamic_asset_access_files": asset_dynamic_hits,
        "apk_analyzed": str(apk) if apk else None,
        "apk_entry_count": len(apk_rows),
        "notes": [
            "Unused means no static reference was found in the scanned repository; reflection, generated names, remote/plugin resources and external consumers can invalidate the result.",
            "Duplicate string values are review candidates, not automatic deletions.",
            "APK inventory reports ZIP payloads; compiled resources.arsc and binary XML require aapt2/apkanalyzer for semantic decoding.",
            "No source files are modified. Review cleanup.patch before applying.",
        ],
    }
    (out / "audit.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    md = [
        "# Android resource audit",
        "",
        f"- Resource definitions: **{len(definitions)}**",
        f"- Duplicate resource-name groups: **{len(duplicate_names)}**",
        f"- Duplicate string-value groups: **{len(duplicate_values)}**",
        f"- Unused candidates: **{len(unused)}**",
        f"- Duplicate file groups: **{len(duplicate_files)}**",
        f"- XML parse errors: **{len(xml_errors)}**",
        f"- Duplicate named XML node groups: **{len(duplicate_xml_nodes)}**",
        f"- Asset files: **{len(asset_candidates)}**",
        f"- Unreferenced asset candidates: **{sum(1 for x in asset_candidates if not x['used'])}**",
        f"- Dynamic lookup source files: **{len(dynamic_hits)}**",
        f"- APK entries inventoried: **{len(apk_rows)}**",
        "",
        "## Safety",
        "",
        "This is a conservative static scan. Candidates are not proof of dead code. Dynamic lookup, generated identifiers, external modules and runtime-loaded assets can hide usage. Duplicate values are not removed automatically. The generated patch is review-only.",
        "",
        "## Patch notes",
        "",
    ] + [f"- {note}" for note in patch_notes or ["No proposed edits."]]
    (out / "summary.md").write_text("\n".join(md) + "\n", encoding="utf-8")

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path("."))
    parser.add_argument("--out", type=Path, default=Path("build/dependency-audit/resources"))
    parser.add_argument("--apk", type=Path)
    args = parser.parse_args()
    root = args.root.resolve()
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    scan(root, out, args.apk.resolve() if args.apk else None)
    print(f"Resource audit written to {out}")

if __name__ == "__main__":
    main()
