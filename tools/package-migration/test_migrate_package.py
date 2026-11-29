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

OLD = migrate.DEFAULT_OLD
NEW = "com.zerostudio.idea"
OLD_SLASH = "/".join(OLD.split("."))
OLD_UNDERSCORE = "_".join(OLD.split("."))
OLD_HYPHEN = "-".join(OLD.split("."))
OLD_ESCAPED = r"\.".join(OLD.split("."))
OLD_CPP = "::".join(OLD.split("."))
OLD_URL = OLD.replace(".", "%2E")
OLD_UNICODE = r"\u002e".join(OLD.split("."))


class PackageMigrationTests(unittest.TestCase):
    def test_replaces_supported_spellings_with_unicode_prefix(self):
        source = (
            f"中文前缀 package {OLD}\n"
            f"L{OLD_SLASH}/MainActivity;\n"
            f"Java_{OLD_UNDERSCORE}_MainActivity_nativeCall\n"
            f"{OLD_HYPHEN}\n{OLD_ESCAPED}\n{OLD_CPP}\n"
            f"{OLD_URL}\n{OLD_UNICODE}"
        )
        updated, count = migrate.replace_package(source, OLD, NEW)
        self.assertEqual(count, 8)
        self.assertIn(f"中文前缀 package {NEW}", updated)
        self.assertIn("Lcom/zerostudio/idea/MainActivity;", updated)
        self.assertIn("Java_com_zerostudio_idea_MainActivity_nativeCall", updated)
        self.assertIn(r"com\.zerostudio\.idea", updated)

    def test_additional_android_zero_studio_alias_is_rewritten(self):
        alias = "android.zero.studio"
        alias_slash = alias.replace(".", "/")
        source = f"package {alias}\n{alias_slash}/MainActivity;\n{alias.replace('.', '_')}"
        updated, count = migrate.replace_package(source, OLD, NEW, (alias,))
        self.assertEqual(count, 3)
        self.assertEqual(updated, f"package {NEW}\ncom/zerostudio/idea/MainActivity;\ncom_zerostudio_idea")

    def test_android_zero_studio_alias_directory_and_filename_plan(self):
        alias = "android.zero.studio"
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            package_dir = root / "src/main/java" / Path(*alias.split("."))
            package_dir.mkdir(parents=True)
            source = package_dir / f"Main-{alias}.kt"
            source.write_text(f"package {alias}\n", encoding="utf-8")
            plan = migrate.build_plan(root, OLD, NEW, False, (alias,))
            self.assertFalse(plan.blocking)
            self.assertTrue(any(src.endswith(alias.replace(".", "/")) and dst.endswith("com/zerostudio/idea")
                                for src, dst in plan.path_moves))
            self.assertTrue(any(src.endswith(f"Main-{alias}.kt") for src, _ in plan.file_moves))
            backup = root / ".package-migration-backup"
            migrate.apply_plan(plan, backup)
            result = root / "src/main/java/com/zerostudio/idea/Main-com.zerostudio.idea.kt"
            self.assertTrue(result.is_file())
            self.assertIn(f"package {NEW}", result.read_text(encoding="utf-8"))

    def test_directory_and_filename_plan(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            package_dir = root / "src/main/java" / Path(*OLD.split("."))
            package_dir.mkdir(parents=True)
            source = package_dir / f"Main-{OLD}.kt"
            source.write_text(f"// 中文\npackage {OLD}\n", encoding="utf-8")
            plan = migrate.build_plan(root, OLD, NEW, False)
            self.assertFalse(plan.blocking)
            self.assertTrue(any(src.endswith(OLD_SLASH) and dst.endswith("com/zerostudio/idea")
                                for src, dst in plan.path_moves))
            self.assertTrue(any(src.endswith(f"Main-{OLD}.kt") for src, _ in plan.file_moves))

    def test_apply_rewrites_content_and_moves_paths(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            package_dir = root / "src/main/java" / Path(*OLD.split("."))
            package_dir.mkdir(parents=True)
            source = package_dir / f"Main-{OLD}.kt"
            source.write_text(f"package {OLD}\n", encoding="utf-8")
            plan = migrate.build_plan(root, OLD, NEW, False)
            backup = root / ".package-migration-backup"
            migrate.apply_plan(plan, backup)
            result = root / "src/main/java/com/zerostudio/idea/Main-com.zerostudio.idea.kt"
            self.assertTrue(result.is_file())
            self.assertIn(f"package {NEW}", result.read_text(encoding="utf-8"))
            self.assertTrue((backup / "src/main/java" / Path(*OLD.split(".")) / f"Main-{OLD}.kt").is_file())

    def test_existing_package_directory_is_safely_merged(self):
        alias = "android.zero.studio"
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source_dir = root / "src/main/java" / Path(*alias.split("."))
            target_dir = root / "src/main/java/com/zerostudio/idea"
            source_dir.mkdir(parents=True)
            target_dir.mkdir(parents=True)
            source_file = source_dir / "Legacy.kt"
            target_file = target_dir / "Existing.kt"
            source_file.write_text(f"package {alias}\n", encoding="utf-8")
            target_file.write_text(f"package {NEW}.existing\n", encoding="utf-8")
            plan = migrate.build_plan(root, OLD, NEW, False, (alias,))
            self.assertFalse(plan.blocking)
            migrate.apply_plan(plan, root / ".package-migration-backup")
            self.assertFalse(source_dir.exists())
            self.assertTrue((target_dir / "Legacy.kt").is_file())
            self.assertTrue(target_file.is_file())
            self.assertIn(f"package {NEW}", (target_dir / "Legacy.kt").read_text(encoding="utf-8"))

    def test_existing_package_directory_file_collision_blocks_plan(self):
        alias = "android.zero.studio"
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source_dir = root / "src/main/java" / Path(*alias.split("."))
            target_dir = root / "src/main/java/com/zerostudio/idea"
            source_dir.mkdir(parents=True)
            target_dir.mkdir(parents=True)
            (source_dir / "Same.kt").write_text(f"package {alias}\n", encoding="utf-8")
            (target_dir / "Same.kt").write_text("keep\n", encoding="utf-8")
            plan = migrate.build_plan(root, OLD, NEW, False, (alias,))
            self.assertTrue(plan.blocking)
            self.assertTrue((target_dir / "Same.kt").is_file())

    def test_python_cache_directories_are_always_excluded(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            cache = root / "tools/package-migration/__pycache__"
            cache.mkdir(parents=True)
            artifact = cache / "migrate_package.cpython-312.pyc"
            artifact.write_bytes(b"\x00" + b"com.zerostudio.idea")
            plan = migrate.build_plan(root, OLD, NEW, True, ("com.zerostudio.idea",))
            self.assertFalse(plan.blocking)
            self.assertEqual(plan.files, [])
            self.assertEqual(plan.path_moves, [])
            self.assertEqual(plan.file_moves, [])
            self.assertTrue(artifact.exists())

    def test_existing_destination_blocks_plan(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / f"settings-{OLD}.gradle").write_text("old", encoding="utf-8")
            (root / "settings-com.zerostudio.idea.gradle").write_text("keep", encoding="utf-8")
            self.assertTrue(migrate.build_plan(root, OLD, NEW, False).blocking)

    def test_binary_content_is_not_rewritten(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            binary = root / "blob.bin"
            payload = b"\x00" + OLD.encode("ascii") + b"\xff"
            binary.write_bytes(payload)
            plan = migrate.build_plan(root, OLD, NEW, False)
            self.assertEqual(plan.files, [])
            self.assertTrue(plan.blocking)
            self.assertEqual(binary.read_bytes(), payload)

    def test_shared_library_is_completely_excluded(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            binary = root / f"lib_{OLD_UNDERSCORE}.so"
            payload = b"\x7fELF\x00" + OLD.encode("ascii")
            binary.write_bytes(payload)
            plan = migrate.build_plan(root, OLD, NEW, True)
            self.assertFalse(plan.blocking)
            self.assertEqual(plan.files, [])
            self.assertEqual(plan.file_moves, [])
            self.assertEqual(binary.read_bytes(), payload)

    def test_source_package_named_build_is_scanned(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            package_dir = root / "src/main/java/com/itsaky/androidide/actions/build"
            package_dir.mkdir(parents=True)
            source = package_dir / "RunTasksAction.kt"
            source.write_text(
                f"package {OLD}.actions.build\\nimport {OLD}.actions.ActionData\\n",
                encoding="utf-8",
            )
            plan = migrate.build_plan(root, OLD, NEW, False)
            self.assertFalse(plan.blocking)
            self.assertTrue(any(item.path.endswith("RunTasksAction.kt") for item in plan.files))
            migrate.apply_plan(plan, root / ".package-migration-backup")
            migrated = root / "src/main/java/com/zerostudio/idea/actions/build/RunTasksAction.kt"
            self.assertTrue(migrated.is_file())
            self.assertIn(f"package {NEW}.actions.build", migrated.read_text(encoding="utf-8"))

    def test_default_additional_alias_is_android_zero_studio(self):
        self.assertEqual(migrate.DEFAULT_ADDITIONAL_OLD, ("android.zero.studio",))
        updated, count = migrate.replace_package(
            "package android.zero.studio\\n", OLD, NEW, migrate.DEFAULT_ADDITIONAL_OLD
        )
        self.assertEqual(count, 1)
        self.assertEqual(updated, f"package {NEW}\\n")

    def test_build_directories_are_always_excluded(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            build_dir = root / "feature" / "build" / OLD_SLASH
            build_dir.mkdir(parents=True)
            source = build_dir / f"Generated-{OLD}.kt"
            source.write_text(f"package {OLD}", encoding="utf-8")
            plan = migrate.build_plan(root, OLD, NEW, True)
            self.assertEqual(plan.files, [])
            self.assertEqual(plan.path_moves, [])
            self.assertEqual(plan.file_moves, [])
    def test_image_video_and_document_files_are_completely_excluded(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            suffixes = [".PNG", ".mp4", ".webm", ".pdf", ".docx", ".xlsx", ".pptx", ".odt"]
            originals = {}
            for suffix in suffixes:
                path = root / f"asset-{OLD}{suffix}"
                payload = b"\x00BINARY\xff" + OLD.encode("ascii")
                path.write_bytes(payload)
                originals[path] = payload
            plan = migrate.build_plan(root, OLD, NEW, True)
            self.assertFalse(plan.blocking)
            self.assertEqual(plan.files, [])
            self.assertEqual(plan.path_moves, [])
            self.assertEqual(plan.file_moves, [])
            for path, payload in originals.items():
                self.assertTrue(path.exists())
                self.assertEqual(path.read_bytes(), payload)


    def test_zip_and_jar_archives_are_completely_excluded(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            suffixes = [".ZIP", ".jar"]
            originals = {}
            for suffix in suffixes:
                path = root / f"archive-{OLD}{suffix}"
                payload = b"PK\x03\x04\x00" + OLD.encode("ascii")
                path.write_bytes(payload)
                originals[path] = payload
            plan = migrate.build_plan(root, OLD, NEW, True)
            self.assertFalse(plan.blocking)
            self.assertEqual(plan.files, [])
            self.assertEqual(plan.path_moves, [])
            self.assertEqual(plan.file_moves, [])
            for path, payload in originals.items():
                self.assertTrue(path.exists())
                self.assertEqual(path.read_bytes(), payload)

    def test_migration_tool_directory_is_included(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            tool_dir = root / "tools/package-migration"
            tool_dir.mkdir(parents=True)
            (tool_dir / "example.py").write_text(f'LEGACY = "{OLD}"', encoding="utf-8")
            plan = migrate.build_plan(root, OLD, NEW, False)
            self.assertTrue(any(item.path.endswith("example.py") for item in plan.files))


if __name__ == "__main__":
    unittest.main()
