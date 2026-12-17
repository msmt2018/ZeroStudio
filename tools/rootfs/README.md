# Rootfs source index

`import_merged_catalog.py` is the reproducible importer for the uploaded
`merged_ubuntu_base_all_files.csv`. It preserves every HTTP/HTTPS file URL
from the CSV in the generated `entries` array and classifies installable
archives separately.

## Generate the full index

Place `merged_ubuntu_base_all_files.csv` in the repository root, then run:

```bash
python3 tools/rootfs/import_merged_catalog.py \
  --input merged_ubuntu_base_all_files.csv \
  --output terminal/rootfs-sources.generated.json
```

The generated document includes:
- every URL entry from the CSV, including checksum files, signatures, manifests and metadata;
- an `installable` flag and reason for every entry;
- Ubuntu Base minimal `.tar.gz` archives;
- Ubuntu WSL standard `.rootfs.tar.gz` archives;
- Debian LXC `default` and `cloud` `rootfs.tar.xz` archives;
- release, profile, architecture, archive format and sibling `SHA256SUMS` URL where applicable.

`disk.qcow2` and `rootfs.squashfs` are retained in the index but are not passed to
the tar Rootfs installer. Their storage/loop-mount lifecycle requires a different
backend.

The current app presets are intentionally small and stable. The generated index
is the complete import source for populating version pickers and mirrors without
hand-maintaining hundreds of dated URLs.
