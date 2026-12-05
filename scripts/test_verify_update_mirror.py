import copy
import hashlib
import pathlib
import tempfile
import unittest

from scripts.verify_update_mirror import verify


class MirrorVerificationTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.signed = pathlib.Path(self.tmp.name) / "signed.apk"
        self.downloaded = pathlib.Path(self.tmp.name) / "downloaded.apk"
        self.signed.write_bytes(b"signed APK fixture")
        self.downloaded.write_bytes(self.signed.read_bytes())
        self.version = "2.1.2"
        self.digest = hashlib.sha256(self.signed.read_bytes()).hexdigest()
        self.entry = {
            "version": self.version, "tag": "v2.1.2", "prerelease": False,
            "apkUrl": "https://8.133.167.195/updates/Rikkahub-M-2.1.2.apk",
            "apkSize": self.signed.stat().st_size, "sha256": self.digest,
        }
        self.manifest = {"releases": [self.entry]}

    def check(self):
        return verify(self.version, self.manifest, self.signed, self.downloaded)

    def test_matches_signed_artifact(self):
        self.assertEqual(self.check(), (self.signed.stat().st_size, self.digest))

    def test_rejects_wrong_manifest_fields(self):
        for key, value in [("tag", "v2.1.1"), ("prerelease", True),
                           ("apkUrl", "https://8.133.167.195/updates/Rikkahub-M-2.1.1.apk"),
                           ("apkSize", 0), ("sha256", "0" * 64)]:
            with self.subTest(key=key):
                self.manifest = {"releases": [dict(self.entry, **{key: value})]}
                with self.assertRaises(ValueError):
                    self.check()

    def test_rejects_missing_duplicate_or_newer_version(self):
        newer = dict(self.entry, version="2.1.3")
        for entries in [[], [self.entry, copy.deepcopy(self.entry)], [self.entry, newer]]:
            with self.subTest(entries=len(entries)):
                self.manifest = {"releases": entries}
                with self.assertRaises(ValueError):
                    self.check()

    def test_rejects_modified_download_even_when_size_matches(self):
        self.downloaded.write_bytes(b"x" * self.signed.stat().st_size)
        with self.assertRaises(ValueError):
            self.check()


if __name__ == "__main__":
    unittest.main()
