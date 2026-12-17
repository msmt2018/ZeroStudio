#!/usr/bin/env python3
"""Import the merged Ubuntu/Debian source listing into a deterministic Rootfs index.

Every valid HTTP(S) URL is retained. Only verified direct tar Rootfs archives
are installable; signatures, checksums, manifests, zsync and disk images remain
associated catalogue resources and are never offered to the tar installer.
"""
from __future__ import annotations

import argparse
import csv
import gzip
import json
import re
from pathlib import Path
from urllib.parse import unquote, urlparse

ARCHES = ("arm64", "armhf", "amd64", "i386", "ppc64el", "powerpc",
          "s390x", "riscv64", "loong64")
CODENAMES = {
    "bionic": "18.04", "focal": "20.04", "jammy": "22.04",
    "noble": "24.04", "resolute": "26.04", "kinetic": "22.10",
    "lunar": "23.04", "mantic": "23.10", "bookworm": "12",
    "trixie": "13", "forky": "14",
}


def detect_architecture(name: str, path: str) -> str | None:
    text = f"{name} {unquote(path)}".lower()
    for arch in ARCHES:
        if re.search(rf"(?<![a-z0-9]){re.escape(arch)}(?![a-z0-9])", text):
            return arch
    return None


def classify(name: str, url: str) -> dict:
    parsed = urlparse(url)
    path = unquote(parsed.path)
    filename = name.strip() or Path(path).name
    lower = filename.lower()
    arch = detect_architecture(filename, path)
    out = {
        "kind": "other", "installable": False, "sourceId": None,
        "distribution": None, "release": None, "releaseLabel": None,
        "profile": None, "architecture": arch, "build": None,
        "format": None, "checksumUrl": None,
        "reason": "supporting-file-or-unsupported-format",
    }
    try:
        invalid_authority = (
            parsed.username is not None or parsed.password is not None
            or (parsed.port is not None and parsed.port != 443)
            or parsed.fragment != ""
        )
    except ValueError:
        invalid_authority = True
    if parsed.scheme.lower() != "https" or not parsed.hostname or invalid_authority:
        out["reason"] = "non-https-or-invalid-url"
        return out

    if lower.endswith(".zsync"):
        out["kind"] = "zsync"
    elif lower.endswith((".asc", ".gpg")):
        out["kind"] = "signature"
    elif lower in ("sha256sums", "md5sums") or lower.endswith((".sha256", ".sha512", ".md5")):
        out["kind"] = "checksum"
    elif lower.endswith(".manifest") or lower.endswith((".json", ".yaml", ".yml")):
        out["kind"] = "manifest"

    parts = [part for part in path.split("/") if part]
    if (parsed.hostname == "cdimage.ubuntu.com"
            and "ubuntu-base" in parts and lower.endswith(".tar.gz")):
        base = parts.index("ubuntu-base")
        if base + 1 < len(parts):
            release = parts[base + 2] if parts[base + 1] == "releases" and base + 2 < len(parts) else parts[base + 1]
            build_parts = parts[base + 3:] if parts[base + 1] == "releases" else parts[base + 2:]
            build = "/".join(build_parts[:-1]) or None
            out.update(kind="rootfs_archive", installable=True,
                       sourceId="ubuntu-base-minimal", distribution="ubuntu",
                       release=release, releaseLabel=CODENAMES.get(release, release),
                       profile="minimal", build=build, format="tar.gz", reason=None)

    elif (parsed.hostname == "cloud-images.ubuntu.com"
          and "wsl" in parts and lower.endswith(".rootfs.tar.gz")):
        i = parts.index("wsl")
        if i + 1 < len(parts):
            if parts[i + 1] == "releases" and i + 2 < len(parts):
                release = parts[i + 2]
                build = "/".join(parts[i + 3:-1]) or None
            else:
                release = parts[i + 1]
                build = "/".join(parts[i + 2:-1]) or None
            out.update(kind="rootfs_archive", installable=True,
                       sourceId="ubuntu-wsl-standard", distribution="ubuntu",
                       release=release, releaseLabel=CODENAMES.get(release, release),
                       profile="standard", build=build, format="tar.gz", reason=None)

    elif (parsed.hostname == "images.linuxcontainers.org"
          and "debian" in parts and lower == "rootfs.tar.xz"):
        i = parts.index("debian")
        if len(parts) > i + 3:
            release, arch, profile = parts[i + 1:i + 4]
            build = parts[i + 4] if len(parts) > i + 4 else None
            if profile in ("default", "cloud"):
                out.update(kind="rootfs_archive", installable=True,
                           sourceId=f"debian-lxc-{profile}", distribution="debian",
                           release=release, releaseLabel=CODENAMES.get(release, release),
                           profile=profile, architecture=arch, build=build,
                           format="tar.xz", reason=None)
    elif lower.endswith(".squashfs"):
        out.update(kind="squashfs_image", reason="squashfs-needs-a-different-installer")

    if out["installable"]:
        out["checksumUrl"] = url.rsplit("/", 1)[0] + "/SHA256SUMS"
    return out


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", type=Path, default=Path("merged_ubuntu_base_all_files.csv"))
    parser.add_argument("--output", type=Path, default=Path("rootfs-sources.generated.json"))
    parser.add_argument("--gzip-output", type=Path, default=None)
    parser.add_argument("--resource-gzip-output", type=Path, default=None)
    args = parser.parse_args()

    entries: list[dict] = []
    seen: set[str] = set()
    with args.input.open("r", encoding="utf-8-sig", newline="") as stream:
        for row in csv.DictReader(stream):
            url = (row.get("url") or "").strip()
            if not url.startswith(("https://", "http://")) or url in seen:
                continue
            seen.add(url)
            name = (row.get("name") or "").strip() or Path(urlparse(url).path).name
            metadata = classify(name, url)
            entries.append({
                "name": name, "url": url,
                "lastModified": (row.get("last_modified") or "").strip() or None,
                "size": (row.get("size") or "").strip() or None,
                **metadata,
            })

    rootfs = [entry for entry in entries if entry["installable"]]
    host_counts: dict[str, int] = {}
    for entry in entries:
        host = urlparse(entry["url"]).hostname or "unknown"
        host_counts[host] = host_counts.get(host, 0) + 1
    archive_counts: dict[str, int] = {}
    for entry in rootfs:
        source_id = entry["sourceId"]
        archive_counts[source_id] = archive_counts.get(source_id, 0) + 1
    document = {
        "schemaVersion": 2, "sourceFile": args.input.name,
        "entryCount": len(entries), "rootfsArchiveCount": len(rootfs),
        "sourceStats": {
            "hostCounts": dict(sorted(host_counts.items())),
            "archiveCounts": dict(sorted(archive_counts.items())),
        },
        "sources": [
            {"id": "ubuntu-wsl-standard", "title": "Ubuntu WSL · 标准版"},
            {"id": "ubuntu-base-minimal", "title": "Ubuntu Base · 最小版"},
            {"id": "debian-lxc-default", "title": "Debian LXC · Default"},
            {"id": "debian-lxc-cloud", "title": "Debian LXC · Cloud"},
        ],
        "entries": entries,
    }
    payload = json.dumps(document, ensure_ascii=False, separators=(",", ":")).encode()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_bytes(payload + b"\n")
    if args.gzip_output:
        # Runtime asset format: compact tuples [url, lastModified, size].
        # Keep supporting URLs in the full JSON index, but only installable
        # tar Rootfs archives belong in the APK's selectable archive index.
        runtime_index = {
            "schemaVersion": 1,
            "entryCount": len(rootfs),
            "entries": [[entry["url"], entry["lastModified"], entry["size"]] for entry in rootfs],
        }
        runtime_payload = json.dumps(
            runtime_index, ensure_ascii=False, separators=(",", ":")
        ).encode() + b"\n"
        args.gzip_output.parent.mkdir(parents=True, exist_ok=True)
        with args.gzip_output.open("wb") as target:
            target.write(gzip.compress(runtime_payload, compresslevel=9, mtime=0))
    if args.resource_gzip_output:
        # Preserve every valid source URL, including supporting checksum,
        # signature, manifest, zsync and metadata resources.
        resource_index = {
            "schemaVersion": 1,
            "entryCount": len(entries),
            "urls": [entry["url"] for entry in entries],
        }
        resource_payload = json.dumps(
            resource_index, ensure_ascii=False, separators=(",", ":")
        ).encode() + b"\n"
        args.resource_gzip_output.parent.mkdir(parents=True, exist_ok=True)
        with args.resource_gzip_output.open("wb") as target:
            target.write(gzip.compress(resource_payload, compresslevel=9, mtime=0))

    print(f"URLs: {len(entries)}; installable Rootfs archives: {len(rootfs)}")
    print("Installable by source:", {
        source: sum(entry["sourceId"] == source for entry in rootfs)
        for source in ("ubuntu-base-minimal", "ubuntu-wsl-standard",
                       "debian-lxc-default", "debian-lxc-cloud")
    })


if __name__ == "__main__":
    main()
