# Rootfs source catalogue audit

Generated from the supplied `merged_ubuntu_base_all_files.csv`.

## Input integrity

| Metric | Value |
|---|---:|
| CSV records | 5,447 |
| File records with URL | 5,445 |
| Directory records | 2 |
| Unique HTTPS/HTTP source URLs retained | 5,445 |
| Installable direct Rootfs archives | 1,626 |

## Source hosts

| Host | URLs |
|---|---:|
| `cdimage.ubuntu.com` | 3,811 |
| `images.linuxcontainers.org` | 1,336 |
| `cloud-images.ubuntu.com` | 298 |

## Installable archive inventory

| Provider source ID | Archive count | Format |
|---|---:|---|
| `ubuntu-base-minimal` | 1,482 | tar.gz |
| `ubuntu-wsl-standard` | 72 | rootfs.tar.gz |
| `debian-lxc-default` | 39 | tar.xz |
| `debian-lxc-cloud` | 33 | tar.xz |
| **Total** | **1,626** | |

## Architecture coverage

| Architecture | Archive count |
|---|---:|
| arm64 | 299 |
| armhf | 262 |
| amd64 | 301 |
| i386 | 79 |
| ppc64el | 246 |
| powerpc | 64 |
| s390x | 190 |
| riscv64 | 173 |
| loong64 | 12 |

## Import semantics

- The full source URL index retains all 5,445 unique HTTP(S) URLs, including checksum, signature, manifest, zsync and other supporting files.
- The installable archive index contains only the 1,626 direct archives understood by the current tar installer.
- SquashFS images are deliberately excluded from the tar installer and require a separate image-mount/extraction backend.
- URL authority validation rejects non-HTTPS archive URLs, embedded credentials, non-standard ports and fragments.
- Both Android runtime indexes must be deterministic GZIP streams (`mtime=0`) and must be decompressed and structurally validated before release.

## Outstanding repository repair

The repository's `rootfs-source-urls.json.gz` was found to have a non-GZIP header, while `rootfs-archives.json.gz` was a valid GZIP stream. The generated source URL index from this input is expected to contain exactly 5,445 unique URLs. The committed binary resource still needs to be replaced with that generated stream and verified by the Rootfs Catalog CI job.
## Rebuilt asset checksums

The assets were regenerated locally from the supplied CSV with deterministic GZIP headers (mtime=0) and decompressed successfully before packaging.

| Asset | Size | SHA-256 |
|---|---:|---|
| `rootfs-archives.json.gz` | 9,618 bytes | `b3eefe27ac7089133a19524b30eab2c3e824fad87ba61d09bcc831597fef852e` |
| `rootfs-source-urls.json.gz` | 18,714 bytes | `f9083a88c603f4e86866afa35d2d57932bd3cec974e00dbe149fcc3b89f2f4ab` |

The downloadable replacement bundle contains both assets and the machine-readable audit summary. These checksums identify the exact locally generated payloads; the repository's broken binary source-index asset has not yet been replaced.