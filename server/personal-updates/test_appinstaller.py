import io
import tempfile
import unittest
import zipfile
from pathlib import Path
import xml.etree.ElementTree as ET
from appinstaller import extract_identity, windows_metadata, render_appinstaller
from release_store import publish, verify_manifest

NS = "http://schemas.microsoft.com/appx/appinstaller/2021"
PUBLISHER = "CN=AG Player & Dev"
BASE = "https://ag-player.local:8443"

def fake_msix(path, name="AgPlayer", publisher=PUBLISHER, version="1.2.3.4", arch="x64", signed=True):
    manifest = ET.Element("{http://schemas.microsoft.com/appx/manifest/foundation/windows10}Package")
    ET.SubElement(manifest, "{http://schemas.microsoft.com/appx/manifest/foundation/windows10}Identity",
                  Name=name, Publisher=publisher, Version=version, ProcessorArchitecture=arch)
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("AppxManifest.xml", ET.tostring(manifest))
        if signed:
            z.writestr("AppxSignature.p7x", b"fixture-only")

class AppInstallerTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = Path(self.tmp.name) / "windows.msix"
        fake_msix(self.path)
    def tearDown(self):
        self.tmp.cleanup()

    def test_exact_identity_from_archive(self):
        self.assertEqual(extract_identity(self.path, PUBLISHER),
                         {"name":"AgPlayer","publisher":PUBLISHER,"version":"1.2.3.4","architecture":"x64"})
    def test_rejects_wrong_identity_and_unsigned(self):
        for kw in ({"name":"Simpmusic"},{"publisher":"CN=Wrong"},{"arch":"arm64"},
                   {"signed":False},{"version":"65536.0.0.0"},{"version":"1.2.3"},{"version":"0.0.0.0"}):
            with self.subTest(kw=kw):
                fake_msix(self.path, **kw)
                with self.assertRaises(ValueError):
                    extract_identity(self.path, PUBLISHER)
    def test_rejects_unsafe_url_and_path(self):
        for base in ("http://foo","https://user@foo","https://foo/path","https://foo?x=1",
                     "https://foo#fragment","https://","https://foo:bad","https://foo\\evil"):
            with self.subTest(base=base), self.assertRaises(ValueError):
                windows_metadata(self.path, base, PUBLISHER)
        meta = windows_metadata(self.path, BASE, PUBLISHER)
        for path in ("https://evil/evil.msix","/releases/7/windows.msix","releases/8/windows.msix","releases/7/../windows.msix"):
            with self.subTest(path=path),self.assertRaises(ValueError):
                render_appinstaller({"version":7,"windows":meta,"artifacts":{"windows":{"path":path}}})

    def test_background_no_forced_shutdown_or_downgrade(self):
        meta = windows_metadata(self.path, BASE, PUBLISHER)
        payload = {"version":7,"windows":meta,"artifacts":{"windows":{"path":"releases/7/windows.msix"}}}
        root = ET.fromstring(render_appinstaller(payload))
        self.assertEqual(root.tag, f"{{{NS}}}AppInstaller")
        self.assertEqual(root.attrib, {"Uri":BASE+"/ag-player.appinstaller","Version":"1.2.3.4"})
        package = root.find(f"{{{NS}}}MainPackage")
        self.assertEqual(package.attrib, {"Name":"AgPlayer","Publisher":PUBLISHER,"Version":"1.2.3.4",
                         "ProcessorArchitecture":"x64","Uri":BASE+"/releases/7/windows.msix"})
        update = root.find(f"{{{NS}}}UpdateSettings")
        self.assertIsNotNone(update.find(f"{{{NS}}}AutomaticBackgroundTask"))
        self.assertEqual(update.find(f"{{{NS}}}OnLaunch").attrib,
            {"HoursBetweenUpdateChecks":"0","ShowPrompt":"false","UpdateBlocksActivation":"false"})
        self.assertIsNone(update.find(f"{{{NS}}}ForceUpdateFromAnyVersion"))

class ReleaseInstallerTest(unittest.TestCase):
    def setUp(self):
        import subprocess
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)/"store"
        self.apk = Path(self.tmp.name)/"android.apk"
        self.msix = Path(self.tmp.name)/"windows.msix"
        self.key = Path(self.tmp.name)/"private.pem"
        self.pub = Path(self.tmp.name)/"public.pem"
        self.apk.write_bytes(b"test")
        subprocess.run(["openssl","genpkey","-algorithm","RSA","-pkeyopt","rsa_keygen_bits:2048","-out",str(self.key)],check=True,capture_output=True)
        subprocess.run(["openssl","pkey","-in",str(self.key),"-pubout","-out",str(self.pub)],check=True,capture_output=True)
        fake_msix(self.msix)
    def tearDown(self):
        self.tmp.cleanup()
    def publish(self,n,base=BASE,publisher=PUBLISHER):
        return publish(self.root,n,self.apk,self.msix,self.key,self.pub,"a"*40,"b"*40,
                       windows_base_url=base,windows_publisher=publisher)
    def test_windows_version_and_publisher_are_pinned(self):
        self.publish(1)
        prior=(self.root/"latest.json").read_bytes()
        for kw in ({"version":"1.2.3.4"},{"version":"1.2.3.3"},{"version":"1.2.3.5","publisher":"CN=Different"}):
            fake_msix(self.msix,**kw)
            with self.assertRaises(ValueError):
                self.publish(2,publisher=kw.get("publisher",PUBLISHER))
            self.assertEqual((self.root/"latest.json").read_bytes(),prior)
        fake_msix(self.msix,version="1.2.3.5")
        for base,publisher in ((None,None),("https://different.local:8443",PUBLISHER)):
            with self.assertRaises(ValueError):
                self.publish(2,base=base,publisher=publisher)
            self.assertEqual((self.root/"latest.json").read_bytes(),prior)
        manifest=self.publish(2)
        self.assertEqual(verify_manifest((self.root/"latest.json").read_bytes(),self.pub),manifest)
        self.assertEqual(manifest["windows"]["version"],"1.2.3.5")
        self.assertIn(b"/releases/2/windows.msix",render_appinstaller(manifest))

    def test_native_endpoint_uses_only_verified_current_release(self):
        import http.client
        import ssl
        import subprocess
        import threading
        from https_server import make_server
        self.publish(1)
        tls_key=Path(self.tmp.name)/"tls.key"
        tls_cert=Path(self.tmp.name)/"tls.crt"
        subprocess.run(["openssl","req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=localhost","-addext","subjectAltName=DNS:localhost","-keyout",str(tls_key),"-out",str(tls_cert)],check=True,capture_output=True)
        ctx=ssl.create_default_context(cafile=str(tls_cert))
        with make_server(self.root,"127.0.0.1",0,tls_cert,tls_key,manifest_public_key=self.pub) as server:
            def request(method):
                c=http.client.HTTPSConnection("localhost",server.server_port,context=ctx,timeout=3)
                try:
                    c.request(method,"/ag-player.appinstaller")
                    r=c.getresponse()
                    return r.status, dict(r.getheaders()), r.read()
                finally:
                    c.close()
            t=threading.Thread(target=server.serve_forever)
            t.start()
            try:
                status,headers,body=request("GET")
                self.assertEqual(status,200)
                self.assertEqual(headers["Content-Type"],"application/appinstaller")
                self.assertEqual(headers["Cache-Control"],"no-store")
                self.assertIn(b"/releases/1/windows.msix",body)
                fake_msix(self.msix,version="1.2.3.5")
                self.publish(2)
                self.assertIn(b"/releases/2/windows.msix",request("GET")[2])
                self.assertEqual(request("HEAD")[2],b"")
                artifact = self.root / "releases/2/windows.msix"
                original = artifact.read_bytes()
                artifact.write_bytes(bytes([original[0] ^ 1]) + original[1:])
                self.assertEqual(request("GET")[0], 503)
                artifact.write_bytes(original)
                (self.root/"latest.json").write_bytes(b"{}")
                self.assertEqual(request("GET")[0],503)
            finally:
                server.shutdown()
                t.join()
