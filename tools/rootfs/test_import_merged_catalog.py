import unittest

from import_merged_catalog import classify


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

    def test_signature_and_zsync_are_not_installable(self):
        for name, url in (
            ("SHA256SUMS.gpg", "https://example.org/SHA256SUMS.gpg"),
            ("rootfs.tar.gz.zsync", "https://example.org/rootfs.tar.gz.zsync"),
        ):
            with self.subTest(name=name):
                self.assertFalse(classify(name, url)["installable"])


if __name__ == "__main__":
    unittest.main()
