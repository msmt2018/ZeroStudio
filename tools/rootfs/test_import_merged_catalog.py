import csv
import gzip
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from import_merged_catalog import classify, main


class RootfsCatalogImportTest(unittest.TestCase):
    def test_ubuntu_base_daily_archive_is_minimal_and_installable(self):
        result = classify(
            "noble-base-arm64.tar.gz",
            "https://cdimage.ubuntu.com/ubuntu-base/noble/daily/20261216/noble-base-arm64.tar.gz",
        )
        self.assertTrue(result["installable"])
        self.assertEqual("ubuntu-base-minimal", result["sourceId"])
        self.assertEqual("noble", result["release"])
        self.assertEqual("arm64", result["architecture"])
        self.assertEqual("daily/20261216", result["build"])

    def test_ubuntu_wsl_archive_is_standard(self):
        result = classify(
            "ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz",
            "https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz",
        )
        self.assertTrue(result["installable"])
        self.assertEqual("ubuntu-wsl-standard", result["sourceId"])
        self.assertEqual("standard", result["profile"])
        self.assertEqual("arm64", result["architecture"])

    def test_debian_lxc_rootfs_uses_profile_and_path_architecture(self):
        result = classify(
            "rootfs.tar.xz",
            "https://images.linuxcontainers.org/images/debian/trixie/arm64/default/20261216_05%3A24/rootfs.tar.xz",
        )
        self.assertTrue(result["installable"])
        self.assertEqual("debian-lxc-default", result["sourceId"])
        self.assertEqual("trixie", result["release"])
        self.assertEqual("arm64", result["architecture"])
        self.assertEqual("default", result["profile"])

    def test_squashfs_is_not_passed_to_tar_installer(self):
        result = classify(
            "rootfs.squashfs",
            "https://images.linuxcontainers.org/images/debian/trixie/arm64/default/20261216_05%3A24/rootfs.squashfs",
        )
        self.assertFalse(result["installable"])
        self.assertEqual("squashfs-needs-a-different-installer", result["reason"])

    def test_rejects_unsafe_url_authorities(self):
        for url in (
            "https://user:pass@cdimage.ubuntu.com/ubuntu-base/noble/daily/current/noble-base-arm64.tar.gz",
            "https://cdimage.ubuntu.com:8443/ubuntu-base/noble/daily/current/noble-base-arm64.tar.gz",
            "https://cdimage.ubuntu.com/ubuntu-base/noble/daily/current/noble-base-arm64.tar.gz#fragment",
            "https://cdimage.ubuntu.com:invalid/ubuntu-base/noble/daily/current/noble-base-arm64.tar.gz",
        ):
            with self.subTest(url=url):
                result = classify("noble-base-arm64.tar.gz", url)
                self.assertFalse(result["installable"])
                self.assertEqual("non-https-or-invalid-url", result["reason"])

    def test_signature_and_zsync_are_not_installable(self):
        for name, url in (
            ("SHA256SUMS.gpg", "https://example.org/SHA256SUMS.gpg"),
            ("rootfs.tar.gz.zsync", "https://example.org/rootfs.tar.gz.zsync"),
        ):
            with self.subTest(name=name):
                self.assertFalse(classify(name, url)["installable"])

    def test_generated_android_assets_are_valid_deterministic_gzip(self):
        rows = [
            {
                "name": "ubuntu-noble-wsl-arm64.rootfs.tar.gz",
                "url": "https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-arm64.rootfs.tar.gz",
                "last_modified": "2026-12-16",
                "size": "123456",
            },
            {
                "name": "SHA256SUMS",
                "url": "https://cloud-images.ubuntu.com/wsl/releases/noble/current/SHA256SUMS",
                "last_modified": "2026-12-16",
                "size": "256",
            },
        ]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "sources.csv"
            with source.open("w", encoding="utf-8", newline="") as stream:
                writer = csv.DictWriter(
                    stream,
                    fieldnames=("name", "url", "last_modified", "size"),
                )
                writer.writeheader()
                writer.writerows(rows)

            archives = root / "rootfs-archives.json.gz"
            all_urls = root / "rootfs-source-urls.json.gz"
            generated = root / "generated.json"
            args = [
                "import_merged_catalog.py",
                "--input", str(source),
                "--output", str(generated),
                "--gzip-output", str(archives),
                "--resource-gzip-output", str(all_urls),
            ]
            with patch.object(sys, "argv", args):
                main()

            archive_payload = gzip.decompress(archives.read_bytes())
            urls_payload = gzip.decompress(all_urls.read_bytes())
            archive_index = json.loads(archive_payload)
            urls_index = json.loads(urls_payload)
            self.assertEqual(1, archive_index["entryCount"])
            self.assertEqual(1, len(archive_index["entries"]))
            self.assertEqual(2, urls_index["entryCount"])
            self.assertEqual(2, len(urls_index["urls"]))
            self.assertIn("SHA256SUMS", urls_index["urls"][1])
            generated_document = json.loads(generated.read_text(encoding="utf-8"))
            self.assertEqual(2, generated_document["sourceStats"]["hostCounts"]["cloud-images.ubuntu.com"])
            self.assertEqual(1, generated_document["sourceStats"]["archiveCounts"]["ubuntu-wsl-standard"])

            first_archive = archives.read_bytes()
            first_urls = all_urls.read_bytes()
            with patch.object(sys, "argv", args):
                main()
            self.assertEqual(first_archive, archives.read_bytes())
            self.assertEqual(first_urls, all_urls.read_bytes())


if __name__ == "__main__":
    unittest.main()
