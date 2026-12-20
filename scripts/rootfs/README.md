# Rootfs source index

The app bundles a compact installable-archive index at
`core/rootfs-catalog/src/main/assets/rootfs-archives.json.gz`. The shared
`:core:rootfs-catalog` Android library reads it and derives distribution,
release, profile, architecture and build metadata from canonical URLs.
Terminal and ChatAI Workspace both consume this shared catalogue.

## Regenerate from the merged source CSV

Place `merged_ubuntu_base_all_files.csv` in the repository root, then run:

```bash
python3 tools/rootfs/import_merged_catalog.py \
  --input merged_ubuntu_base_all_files.csv \
  --output tools/rootfs/rootfs-sources.generated.json \
  --gzip-output core/rootfs-catalog/src/main/assets/rootfs-archives.json.gz \
  --resource-gzip-output core/rootfs-catalog/src/main/assets/rootfs-source-urls.json.gz

python3 -m unittest discover -s tools/rootfs -p 'test_*.py'
```

The full JSON output preserves every valid HTTP(S) URL and classifies supporting
checksums, signatures, manifests, zsync and other resources. The additional
`rootfs-source-urls.json.gz` asset retains all source URLs in a compact list;
`rootfs-archives.json.gz` contains only directly installable tar Rootfs archives.
The runtime archive schema stores compact tuples `[url, lastModified, size]`; the app
derives all other metadata from the URL.

SquashFS and disk images remain non-installable until a dedicated mount/loop
installer backend exists.

## Source and recommendation policy

- Ubuntu WSL Standard
- Ubuntu Base Minimal
- Debian LXC Default
- Debian LXC Cloud

All dated builds are grouped by release, profile and architecture. The newest
build is selected by default; earlier builds remain selectable. Ubuntu 24.04
Noble is the first recommendation for both Ubuntu profiles. Debian 13 Trixie
is the first recommendation for Debian Default and Cloud. Android ABIs map to
Linux `arm64`, `armhf` or `amd64`; other architectures remain visible but
cannot be installed unless the device supports them.
