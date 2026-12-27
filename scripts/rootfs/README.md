# Rootfs source index

The app bundles two compact catalogue assets in
`core/rootfs-catalog/src/main/assets/`:

- `rootfs-archives.bin` contains only directly installable Rootfs archives.
- `rootfs-source-urls.bin` preserves every valid source URL, including checksums,
  signatures, manifests, zsync metadata and other supporting resources.

The shared `:core:rootfs-catalog` Android library reads these assets. Distribution,
release, profile, architecture and build metadata are derived from canonical URLs,
so Terminal and ChatAI Workspace use the same catalogue.

## Regenerate from the merged source CSV

Place `merged_ubuntu_base_all_files.csv` in the repository root, then run the
checked-in importer from its actual repository location:

```bash
python3 scripts/rootfs/import_merged_catalog.py \
  --input merged_ubuntu_base_all_files.csv \
  --output scripts/rootfs/rootfs-sources.generated.json \
  --gzip-output core/rootfs-catalog/src/main/assets/rootfs-archives.bin \
  --resource-gzip-output core/rootfs-catalog/src/main/assets/rootfs-source-urls.bin

python3 -m unittest discover -s scripts/rootfs -p 'test_*.py'
```

Both binary assets are deterministic GZIP streams. Their `.bin` suffix is
intentional: Android's asset merger must package the compressed bytes unchanged.
Do not replace either asset with a differently compressed format without also
updating the Android decoder and its tests.

The full JSON output preserves every valid HTTP(S) URL and classifies supporting
resources. The archive asset stores compact tuples `[url, lastModified, size]`;
the app derives the remaining archive metadata from each canonical URL.

SquashFS and disk images remain non-installable until a dedicated mount/loop
installer backend exists.

## Source and recommendation policy

- Ubuntu WSL Standard
- Ubuntu Base Minimal
- Debian LXC Default
- Debian LXC Cloud

All dated builds are grouped by release, profile and architecture. The newest
build is selected by default; earlier builds remain selectable. Ubuntu 24.04
Noble is the first recommendation for both Ubuntu profiles. Debian 12 Bookworm
is the current recommendation for Debian Default and Cloud. Android ABIs map
to Linux `arm64`, `armhf` or `amd64`; other architectures remain visible but
cannot be installed unless the device supports them.
