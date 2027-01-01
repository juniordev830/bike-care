"""Regression tests for private, deterministic source bundles."""
import importlib.util
import os
from pathlib import Path
import stat
import tempfile
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("package_source", ROOT / "scripts/package_source.py")
package_source = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(package_source)


@unittest.skipUnless(os.name == "posix", "POSIX permissions and links")
class PackageTest(unittest.TestCase):
    def test_new_archive_is_private_and_existing_destinations_are_preserved(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            output = folder / "source.zip"
            previous_umask = os.umask(0o022)
            try:
                package_source.build(output)
            finally:
                os.umask(previous_umask)
            self.assertEqual(stat.S_IMODE(output.stat().st_mode), 0o600)
            before = output.read_bytes()
            alias = folder / "alias.zip"
            alias.symlink_to(output)
            for destination in (output, alias):
                with self.assertRaises(FileExistsError):
                    package_source.build(destination)
            self.assertTrue(alias.is_symlink())
            self.assertEqual(output.read_bytes(), before)

    def test_linked_source_is_refused_without_modifying_synthetic_origin(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            checkout = folder / "checkout"
            checkout.mkdir()
            origin = folder / "fixture.txt"
            origin.write_bytes(b"synthetic private fixture outside the source tree")
            member = checkout / "README.md"
            output = folder / "source.zip"
            for create_link in (lambda: member.symlink_to(origin), lambda: os.link(origin, member)):
                create_link()
                with patch.object(package_source, "ROOT", checkout), patch.object(package_source, "FILES", ("README.md",)):
                    with self.assertRaises(ValueError):
                        package_source.build(output)
                self.assertFalse(output.exists())
                self.assertEqual(origin.read_bytes(), b"synthetic private fixture outside the source tree")
                member.unlink()

    def test_large_source_is_refused_before_output_creation(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            source = folder / "README.md"
            output = folder / "source.zip"
            limit = 2 * 1024 * 1024
            source.write_bytes(b"x" * limit)
            with patch.object(package_source, "ROOT", folder), patch.object(package_source, "FILES", ("README.md",)):
                package_source.build(output)
                self.assertTrue(output.is_file())
                output.unlink()
                source.write_bytes(b"x" * (limit + 1))
                with self.assertRaises(ValueError):
                    package_source.build(output)
            self.assertFalse(output.exists())
            self.assertEqual(source.stat().st_size, limit + 1)

    def test_failed_archive_write_removes_only_new_output(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            output = folder / "source.zip"
            with patch.object(package_source.ZipFile, "writestr", side_effect=OSError("synthetic write failure")):
                with self.assertRaises(OSError):
                    package_source.build(output)
            self.assertFalse(output.exists())

    def test_source_read_is_bounded_when_initial_size_is_stale(self):
        from types import SimpleNamespace
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            source = folder / "README.md"
            output = folder / "source.zip"
            source.write_bytes(b"x" * (2 * 1024 * 1024 + 1))
            fake = SimpleNamespace(st_mode=stat.S_IFREG, st_nlink=1, st_size=1)
            with patch.object(package_source, "ROOT", folder), patch.object(package_source, "FILES", ("README.md",)), patch.object(package_source.os, "fstat", return_value=fake):
                with self.assertRaises(ValueError):
                    package_source.build(output)
            self.assertFalse(output.exists())

    def test_source_changes_are_refused_before_output_creation(self):
        for operation in ("append", "replace"):
            with self.subTest(operation=operation), tempfile.TemporaryDirectory() as directory:
                folder = Path(directory)
                source = folder / "README.md"
                source.write_bytes(b"synthetic source")
                output = folder / "bundle.zip"
                initial = source.stat()
                actual_fstat = os.fstat
                changed = False

                def change_after_stat(fd):
                    nonlocal changed
                    info = actual_fstat(fd)
                    if not changed and os.path.samestat(initial, info):
                        changed = True
                        if operation == "append":
                            with source.open("ab") as stream:
                                stream.write(b" changed")
                        else:
                            replacement = folder / "replacement"
                            replacement.write_bytes(b"synthetic replacement")
                            replacement.replace(source)
                    return info

                with patch.object(package_source, "ROOT", folder), patch.object(package_source, "FILES", ("README.md",)), patch.object(package_source.os, "fstat", side_effect=change_after_stat):
                    with self.assertRaises(ValueError):
                        package_source.build(output)
                self.assertTrue(changed)
                self.assertFalse(output.exists())

    def test_previously_collected_member_change_is_refused(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            first = folder / "README.md"
            second = folder / "VERSION"
            first.write_bytes(b"synthetic source")
            second.write_text("0.1.0\n", encoding="utf-8")
            output = folder / "bundle.zip"
            second_info = second.stat()
            actual_fstat = os.fstat
            changed = False

            def mutate_first(fd):
                nonlocal changed
                info = actual_fstat(fd)
                if not changed and os.path.samestat(second_info, info):
                    changed = True
                    first.write_bytes(b"synthetic replacement")
                return info

            with patch.object(package_source, "ROOT", folder), patch.object(package_source, "FILES", ("README.md", "VERSION")), patch.object(package_source.os, "fstat", side_effect=mutate_first):
                with self.assertRaises(ValueError):
                    package_source.build(output)
            self.assertTrue(changed)
            self.assertFalse(output.exists())

    def test_collected_version_must_match_candidate_version(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            output = folder / "source.zip"
            version = folder / "VERSION"
            version.write_text("9.0.0\n", encoding="utf-8")
            with patch.object(package_source, "ROOT", folder), patch.object(package_source, "FILES", ("VERSION",)):
                with self.assertRaises(ValueError):
                    package_source.build(output)
                self.assertFalse(output.exists())
                version.write_text("0.1.0\n", encoding="utf-8")
                package_source.build(output)
            self.assertTrue(output.exists())

    def test_failed_archive_write_preserves_replacement(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            output = folder / "source.zip"

            def replace_and_fail(*args, **kwargs):
                output.unlink()
                output.write_bytes(b"independent fixture")
                raise OSError("synthetic write failure")

            with patch.object(package_source.ZipFile, "writestr", side_effect=replace_and_fail):
                with self.assertRaises(OSError):
                    package_source.build(output)
            self.assertEqual(output.read_bytes(), b"independent fixture")


if __name__ == "__main__":
    unittest.main()
