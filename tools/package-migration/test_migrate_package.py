import importlib.util
import tempfile
import unittest
import sys
from pathlib import Path

MODULE = Path(__file__).with_name("migrate_package.py")
SPEC = importlib.util.spec_from_file_location("migrate_package", MODULE)
migrate = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = migrate
SPEC.loader.exec_module(migrate)


class PackageMigrationTests(unittest.TestCase):
    def test_replaces_all_supported_spellings_and_keeps_unicode_offsets_safe(self):
        source = (
            "中文前缀 package com.itsaky.androidide\n"
            "Lcom/itsaky/androidide/MainActivity;\n"
            "Java_com_itsaky_androidide_MainActivity_nativeCall\n"
            "com-itsaky-androidide\n"
            r"com\.itsaky\.androidide\n"
            "com::itsaky::androidide\n"
            "com%2Eitsaky%2Eandroidide\n"
            r"com\u002eitsaky\u002eandroidide"
        )
        updated, count = migrate.replace_package(
            source, "com.itsaky.androidide", "com.zerostudio.idea"
        )
        self.assertEqual(count, 8)
        self.assertIn("中文前缀 package com.zerostudio.idea", updated)
        self.assertIn("Lcom/zerostudio/idea/MainActivity;", updated)
        self.assertIn("Java_com_zerostudio_idea_MainActivity_nativeCall", updated)
        self.assertIn("com-zerostudio-idea", updated)
        self.assertIn(r"com\.zerostudio\.idea", updated)
        self.assertIn("com::zerostudio::idea", updated)
        self.assertIn("com%2Ezerostudio%2Eidea", updated)
        self.assertIn(r"com\u002ezerostudio\u002eidea", updated)

    def test_directory_and_filename_plan(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            package_dir = root / "src/main/java/com/itsaky/androidide"
            package_dir.mkdir(parents=True)
            source = package_dir / "Main-com.itsaky.androidide.kt"
            source.write_text("// 中文\npackage com.itsaky.androidide\n", encoding="utf-8")
            plan = migrate.build_plan(
                root, "com.itsaky.androidide", "com.zerostudio.idea", False
            )
            self.assertFalse(plan.blocking)
            self.assertTrue(any(
                src.endswith("com/itsaky/androidide")
                and dst.endswith("com/zerostudio/idea")
                for src, dst in plan.path_moves
            ))
            self.assertTrue(any(
                src.endswith("Main-com.itsaky.androidide.kt")
                and dst.endswith("Main-com.zerostudio.idea.kt")
                for src, dst in plan.file_moves
            ))

    def test_apply_rewrites_content_and_moves_package_path_and_filename(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            package_dir = root / "src/main/java/com/itsaky/androidide"
            package_dir.mkdir(parents=True)
            source = package_dir / "Main-com.itsaky.androidide.kt"
            source.write_text("// 中文\npackage com.itsaky.androidide\n", encoding="utf-8")
            plan = migrate.build_plan(
                root, "com.itsaky.androidide", "com.zerostudio.idea", False
            )
            backup = root / ".package-migration-backup"
            migrate.apply_plan(plan, backup)
            result = root / "src/main/java/com/zerostudio/idea/Main-com.zerostudio.idea.kt"
            self.assertTrue(result.is_file())
            self.assertIn("package com.zerostudio.idea", result.read_text(encoding="utf-8"))
            self.assertTrue((backup / "src/main/java/com/itsaky/androidide/Main-com.itsaky.androidide.kt").is_file())

    def test_existing_destination_blocks_plan(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "settings-com.itsaky.androidide.gradle").write_text("old", encoding="utf-8")
            (root / "settings-com.zerostudio.idea.gradle").write_text("keep", encoding="utf-8")
            plan = migrate.build_plan(
                root, "com.itsaky.androidide", "com.zerostudio.idea", False
            )
            self.assertTrue(plan.blocking)

    def test_binary_content_is_not_rewritten(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            binary = root / "blob.bin"
            binary.write_bytes(b"\x00com.itsaky.androidide\xff")
            plan = migrate.build_plan(
                root, "com.itsaky.androidide", "com.zerostudio.idea", False
            )
            self.assertEqual(plan.files, [])
            self.assertEqual(binary.read_bytes(), b"\x00com.itsaky.androidide\xff")

    def test_binary_package_filename_requires_manual_review(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "lib_com_itsaky_androidide.so").write_bytes(b"\x7fELF\x00")
            plan = migrate.build_plan(
                root, "com.itsaky.androidide", "com.zerostudio.idea", False
            )
            self.assertTrue(plan.blocking)

    def test_migration_tool_and_generated_reports_are_excluded(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            tool_dir = root / "tools/package-migration"
            tool_dir.mkdir(parents=True)
            (tool_dir / "migrate_package.py").write_text(
                'DEFAULT_OLD = "com.itsaky.androidide"', encoding="utf-8"
            )
            (root / "package-migration-report.json").write_text(
                '{"old_package":"com.itsaky.androidide"}', encoding="utf-8"
            )
            plan = migrate.build_plan(
                root, "com.itsaky.androidide", "com.zerostudio.idea", False
            )
            self.assertEqual(plan.files, [])


if __name__ == "__main__":
    unittest.main()
