import base64
import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from release_store import publish, verify_manifest, resolve_asset

class ReleaseStoreTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.keys = tempfile.TemporaryDirectory()
        cls.key = Path(cls.keys.name) / "private.pem"
        cls.pub = Path(cls.keys.name) / "public.pem"
        subprocess.run(["openssl","genpkey","-algorithm","RSA","-pkeyopt","rsa_keygen_bits:2048","-out",str(cls.key)],check=True,capture_output=True)
        subprocess.run(["openssl","pkey","-in",str(cls.key),"-pubout","-out",str(cls.pub)],check=True,capture_output=True)

    @classmethod
    def tearDownClass(cls):
        cls.keys.cleanup()

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = Path(self.tmp.name)
        self.root = self.path / "store"
        self.apk = self.path / "test.apk"
        self.msix = self.path / "test.msix"
        self.apk.write_bytes(b"APK test bytes")
        self.msix.write_bytes(b"MSIX test bytes")

    def tearDown(self):
        self.tmp.cleanup()

    def publish(self, version=1, key=None):
        return publish(self.root, version, self.apk, self.msix, key or self.key, self.pub, "a"*40, "b"*40)

    def test_roundtrip_and_assets(self):
        result = self.publish()
        self.assertEqual(result["version"], 1)
        latest = self.root / "latest.json"
        self.assertEqual(verify_manifest(latest.read_bytes(), self.pub), result)
        for artifact, source in [(result["artifacts"]["android"], self.apk),(result["artifacts"]["windows"],self.msix)]:
            target = resolve_asset(self.root, "/" + artifact["path"])
            self.assertEqual(target.read_bytes(), source.read_bytes())
            self.assertEqual(artifact["size"], source.stat().st_size)

    def test_reject_rollback_and_duplicate(self):
        self.publish(2)
        old = (self.root / "latest.json").read_bytes()
        for version in (1,2):
            with self.assertRaises(ValueError):
                self.publish(version)
        self.assertEqual((self.root / "latest.json").read_bytes(),old)

    def test_failed_signing_never_changes_latest(self):
        self.publish(1)
        old = (self.root / "latest.json").read_bytes()
        with self.assertRaises((ValueError, subprocess.CalledProcessError, OSError)):
            self.publish(2,self.path / "missing.pem")
        self.assertEqual((self.root / "latest.json").read_bytes(),old)
        self.assertFalse((self.root / "releases" / "2").exists())

    def test_wrong_key_rejected(self):
        self.publish(1)
        other = self.path / "other.pem"
        subprocess.run(["openssl","genpkey","-algorithm","RSA","-pkeyopt","rsa_keygen_bits:2048","-out",str(other)],check=True,capture_output=True)
        with self.assertRaises(ValueError):
            self.publish(2, other)
        self.assertEqual(verify_manifest((self.root/"latest.json").read_bytes(),self.pub)["version"],1)

    def test_tampered_manifest_rejected(self):
        self.publish()
        envelope = json.loads((self.root/"latest.json").read_bytes())
        payload = json.loads(base64.b64decode(envelope["payload"]))
        payload["version"]=9
        envelope["payload"]=base64.b64encode(json.dumps(payload).encode()).decode()
        with self.assertRaises(ValueError):
            verify_manifest(json.dumps(envelope).encode(), self.pub)

    def test_bad_routes(self):
        self.publish()
        for route in ("/../private.pem","/releases/1/../../latest.json","/releases/01/android.apk","/releases/1/android.apk?x=1","/releases/1/%2e%2e","/releases/999/android.apk","/"):
            with self.subTest(route=route), self.assertRaises((ValueError,FileNotFoundError)):
                resolve_asset(self.root,route)

    def test_missing_artifact_does_not_move_latest(self):
        self.publish()
        self.apk.unlink()
        with self.assertRaises(ValueError):
            self.publish(2)
        self.assertEqual(verify_manifest((self.root/"latest.json").read_bytes(),self.pub)["version"],1)

    def test_retention_keeps_five_latest_releases_after_success(self):
        for version in (1, 3, 4, 5, 9):
            self.publish(version)
        releases = self.root / "releases"
        (releases / "99").mkdir()
        self.publish(11)

        self.assertEqual({p.name for p in releases.iterdir()}, {"3", "4", "5", "9", "11", "99"})
        with self.assertRaises(FileNotFoundError):
            resolve_asset(self.root, "/releases/1/android.apk")
        self.assertEqual(verify_manifest((self.root / "latest.json").read_bytes(), self.pub)["version"], 11)

if __name__ == "__main__":
    unittest.main()
