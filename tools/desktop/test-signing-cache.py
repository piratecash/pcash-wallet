"""Offline tests of the signing cache on macOS. No Keychain identity or notary service."""
from contextlib import redirect_stdout
import io
import os
from pathlib import Path
import runpy
import shutil
import stat
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile


signer = runpy.run_path(str(Path(__file__).with_name("sign-macos.py")))
sign_files = signer["sign_native_files"]
KEY = "A" * 40
TEAM = "TESTTEAM01"


def adhoc(paths, *options):
    subprocess.run(["/usr/bin/codesign", "--force", "--sign", "-", "--timestamp=none",
                    "--options", "runtime", *options, *paths], check=True, stderr=subprocess.PIPE)


class SigningCacheTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.cache = self.root / "cache"
        self.cache.mkdir(mode=0o700)
        self.raw = self.root / "fixture.dylib"
        subprocess.run(["xcrun", "clang", "-dynamiclib", "-x", "c", "-", "-o", self.raw],
                       input=b"int fixture(void) { return 7; }\n", check=True)
        self.calls = []
        # Replace only identity selection in this test process. codesign still checks
        # actual Mach-O signatures and the signed identifier on every cache read.
        replacements = patch.dict(sign_files.__globals__, {
            "sign": self.sign,
            "requirement": lambda key, team, identifier: f'identifier "{identifier}"',
        })
        replacements.start()
        self.addCleanup(replacements.stop)

    def sign(self, paths, *options):
        self.calls.append(paths[0].name)
        adhoc(paths, *options)

    def build(self, *names):
        files = [self.root / name for name in names]
        for path in files:
            shutil.copyfile(self.raw, path)
            path.chmod(0o755)
        with redirect_stdout(io.StringIO()):
            return sign_files(files, self.cache, KEY, TEAM)

    def test_hot_cache_and_executable_mode(self):
        self.assertEqual(self.build("a.dylib", "jspawnhelper"), 0)
        self.assertEqual(self.build("a.dylib", "jspawnhelper"), 2)
        self.assertEqual(len(self.calls), 2)
        self.assertEqual(stat.S_IMODE((self.root / "jspawnhelper").stat().st_mode), 0o755)
        self.assertTrue(all(stat.S_IMODE(p.stat().st_mode) == 0o600 for p in self.cache.iterdir()))

    def test_resume_after_cancel(self):
        def interrupt(paths, *options):
            if paths[0].name == "second.dylib":
                raise SystemExit("cancelled")
            self.sign(paths, *options)

        with patch.dict(sign_files.__globals__, {"sign": interrupt}), self.assertRaises(SystemExit):
            self.build("first.dylib", "second.dylib")
        self.assertEqual(self.build("first.dylib", "second.dylib"), 1)
        self.assertEqual(self.calls, ["first.dylib", "second.dylib"])

    def test_corruption_and_valid_wrong_library(self):
        self.build("a.dylib", "b.dylib")
        one, two = self.cache.iterdir()
        shutil.copyfile(one, two)
        self.assertEqual(self.build("a.dylib", "b.dylib"), 1)
        two.write_bytes(b"bad")
        self.assertEqual(self.build("a.dylib", "b.dylib"), 1)
        self.assertEqual(self.build("a.dylib", "b.dylib"), 2)

    def test_changed_input_requires_new_signature(self):
        self.build("a.dylib")
        adhoc([self.raw], "--identifier", "different.input")
        self.assertEqual(self.build("a.dylib"), 0)
        self.assertEqual(self.build("a.dylib"), 1)

    def test_cache_scoped_by_team_and_certificate_and_can_be_disabled(self):
        (self.root / "Library/Caches").mkdir(parents=True)
        directory = signer["cache_directory"]
        with patch.object(Path, "home", return_value=self.root), patch.dict(os.environ, {"PCASH_MACOS_SIGN_CACHE": "1"}):
            first = directory(KEY, TEAM)
            self.assertNotEqual(first, directory("B" * 40, TEAM))
            self.assertNotEqual(first, directory(KEY, "TESTTEAM02"))
            first.chmod(0o755)
            with self.assertRaises(SystemExit):
                directory(KEY, TEAM)
            os.environ["PCASH_MACOS_SIGN_CACHE"] = "0"
            self.assertIsNone(directory(KEY, TEAM))

    def test_production_requirement_refuses_adhoc(self):
        identifier = signer["native_identifier"](self.raw)
        adhoc([self.raw], "--identifier", identifier)
        req = signer["requirement"](KEY, TEAM, identifier)
        self.assertFalse(signer["valid_native"](self.raw, req))

    def test_runtime_entry_point_signed_with_bundle_only(self):
        contents = self.root / "Contents"
        launcher = contents / "runtime/Contents/MacOS/libjli.dylib"
        library = contents / "runtime/Contents/Home/lib/libjli.dylib"
        for path in (launcher, library):
            path.parent.mkdir(parents=True)
            shutil.copyfile(self.raw, path)
        with patch.dict(sign_files.__globals__, {"cache_directory": lambda *_: self.cache}), redirect_stdout(io.StringIO()):
            signer["sign_libraries"](contents, self.root, KEY, TEAM)
        self.assertEqual(self.calls, ["libjli.dylib"])
        self.assertEqual(launcher.read_bytes(), self.raw.read_bytes())
        self.assertNotEqual(library.read_bytes(), self.raw.read_bytes())

    def test_jar_mweb_sidecar_and_java_resources(self):
        jar = self.root / "transport-jvm-test.jar"
        name = signer["MWEB_SIDECAR"]
        probe = bytes.fromhex("cafebabe0000003400210a00")
        for attempt in range(2):
            with zipfile.ZipFile(jar, "w") as archive:
                archive.writestr(name, self.raw.read_bytes())
                archive.writestr("DebugProbesKt.bin", probe)
                archive.writestr("mwebd/linux-x64/sidecar", b"\\x7fELF" + bytes(32))
            natives = signer["stage_jar"](jar, self.root / str(attempt))
            self.assertEqual(list(natives), [name])
            with redirect_stdout(io.StringIO()):
                self.assertEqual(sign_files(list(natives.values()), self.cache, KEY, TEAM), attempt)
            signer["repack_jar"](jar, natives, self.root)
            with zipfile.ZipFile(jar) as archive:
                self.assertEqual(archive.read("DebugProbesKt.bin"), probe)
                self.assertNotEqual(archive.read(name), self.raw.read_bytes())
        self.assertEqual(self.calls, [Path(name).name])

    def test_unknown_jar_executable_requires_review(self):
        jar = self.root / "demo.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("other/tool", self.raw.read_bytes())
        with self.assertRaisesRegex(SystemExit, "Unexpected Mach-O"):
            signer["stage_jar"](jar, self.root / "staging")

    def test_jar_checksum_and_unrelated_resources(self):
        jar = self.root / "demo.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("a/lib.dylib", self.raw.read_bytes())
            archive.writestr("a/lib.dylib.sha256", b"old")
            archive.writestr("other", b"keep")
        natives = signer["stage_jar"](jar, self.root / "staging")
        with redirect_stdout(io.StringIO()):
            sign_files(list(natives.values()), self.cache, KEY, TEAM)
        signer["repack_jar"](jar, natives, self.root)
        with zipfile.ZipFile(jar) as archive:
            self.assertEqual(archive.read("a/lib.dylib.sha256"), signer["digest"](archive.read("a/lib.dylib")))
            self.assertEqual(archive.read("other"), b"keep")


if __name__ == "__main__":
    unittest.main()
