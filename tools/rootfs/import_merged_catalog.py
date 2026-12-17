#!/usr/bin/env python3
"""Build a complete Rootfs URL index from merged_ubuntu_base_all_files.csv.

The generated index retains every valid source URL. Only direct Linux Rootfs
archives are marked installable; qcow2, squashfs, metadata, signatures and
checksum manifests remain discoverable but cannot be passed to the tar installer.
"""
from __future__ import annotations

import argparse
import csv
import json
import re
from pathlib import Path
from urllib.parse import unquote, urlparse


ARCHES = ("arm64", "armhf", "amd64", "i386", "ppc64el", "powerpc", "s390x", "riscv64", "loong64")


def architecture(name: str, url: str) -> str | None:
    text = f"{name} {unquote(url)}".lower()
    for arch in ARCHES:
        if re.search(rf"(?<![a-z0-9]){re.escape(arch)}(?![a-z0-9])", text):
            return arch
    return None


def classify(name: str, url: str) -> dict:
    parsed = urlparse(url)
    path = unquote(parsed.path)
    filename = name.strip() or Path(path).name
    arch = architecture(filename, path)
    result = {
        "installable": False,
        "distribution": None,
        "release": None,
        "profile": None,
        "architecture": arch,
        "format": None,
        "checksumUrl": None,
        "reason": "supporting-file-or-unsupported-image-format",
    }

    if parsed.scheme != "https":
        result["reason"] = "non-https-url"
        return result

    if parsed.netloc == "cdimage.ubuntu.com" and "/ubuntu-base/" in path and filename.endswith(".tar.gz"):
        parts = path.split("/")
        if "releases" in parts:
            index = parts.index("releases")
            release = parts[index + 1] if len(parts) > index + 1 else None
        else:
            index = parts.index("ubuntu-base")
            release = parts[index + 1] if len(parts) > index + 1 else None
        result.update(
            installable=True,
            distribution="ubuntu",
            release=release,
            profile="minimal",
            format="tar.gz",
            checksumUrl=url.rsplit("/", 1)[0] + "/SHA256SUMS",
            reason=None,
        )
        return result

    if parsed.netloc == "cloud-images.ubuntu.com" and "/wsl/" in path and filename.endswith(".rootfs.tar.gz"):
        parts = path.split("/")
        index = parts.index("wsl")
        release = parts[index + 2] if len(parts) > index + 2 and parts[index + 1] == "releases" else parts[index + 1]
        result.update(
            installable=True,
            distribution="ubuntu",
            release=release,
            profile="standard",
            format="tar.gz",
            checksumUrl=url.rsplit("/", 1)[0] + "/SHA256SUMS",
            reason=None,
        )
        return result

    if parsed.netloc == "images.linuxcontainers.org" and "/images/debian/" in path and filename == "rootfs.tar.xz":
        parts = path.split("/")
        index = parts.index("debian")
        release = parts[index + 1] if len(parts) > index + 1 else None
        profile = "default" if "default" in parts else "cloud" if "cloud" in parts else None
        result.update(
            installable=profile is not None,
            distribution="debian",
            release=release,
            profile=profile,
            format="tar.xz",
            checksumUrl=url.rsplit("/", 1)[0] + "/SHA256SUMS",
            reason=None if profile is not None else "unknown-lxc-profile",
        )
        return result

    if filename.endswith(".qcow2"):
        result["reason"] = "disk-image-not-a-tar-rootfs"
    elif filename.endswith(".squashfs"):
        result["reason"] = "squashfs-requires-a-different-installer"
    return result


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", type=Path, default=Path("merged_ubuntu_base_all_files.csv"))
    parser.add_argument("--output", type=Path, default=Path("rootfs-sources.generated.json"))
    args = parser.parse_args()

    entries = []
    with args.input.open("r", encoding="utf-8-sig", newline="") as stream:
        for row in csv.DictReader(stream):
            url = (row.get("url") or "").strip()
            name = (row.get("name") or "").strip()
            if not url.startswith(("https://", "http://")):
                continue
            metadata = classify(name, url)
            entries.append({
                "name": name,
                "url": url,
                "type": (row.get("type") or "file").strip(),
                "lastModified": (row.get("last_modified") or "").strip() or None,
                "size": (row.get("size") or "").strip() or None,
                **metadata,
            })

    rootfs = [entry for entry in entries if entry["installable"]]
    document = {
        "schemaVersion": 1,
        "sourceFile": args.input.name,
        "entryCount": len(entries),
        "rootfsArchiveCount": len(rootfs),
        "entries": entries,
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(
        json.dumps(document, ensure_ascii=False, separators=(",", ":")) + "\n",
        encoding="utf-8",
    )
    print(f"Wrote {len(entries)} URL entries ({len(rootfs)} installable Rootfs archives) to {args.output}")


if __name__ == "__main__":
    main()
