import http.client
import ssl
import subprocess
import tempfile
import threading
import unittest
from pathlib import Path
from https_server import make_server

class HttpsServerTest(unittest.TestCase):
    def test_tls_only_and_allowlisted_files(self):
        with tempfile.TemporaryDirectory() as temp:
            p=Path(temp)
            root=p/"store"
            root.mkdir()
            (root/"latest.json").write_bytes(b"test")
            (root/"secret.pem").write_bytes(b"private")
            key=p/"tls.key"
            cert=p/"tls.crt"
            subprocess.run(["openssl","req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=localhost","-addext","subjectAltName=DNS:localhost","-keyout",str(key),"-out",str(cert)],check=True,capture_output=True)
            with make_server(root,"127.0.0.1",0,cert,key) as server:
                t=threading.Thread(target=server.serve_forever)
                t.start()
                try:
                    context=ssl.create_default_context(cafile=str(cert))
                    for path,status,body in (("/latest.json",200,b"test"),("/secret.pem",404,None),("/../tls.key",404,None),("/",404,None)):
                        c=http.client.HTTPSConnection("localhost",server.server_port,context=context,timeout=3)
                        c.request("GET",path)
                        response=c.getresponse()
                        self.assertEqual(response.status,status)
                        data=response.read()
                        if body is not None:
                            self.assertEqual(data,body)
                        c.close()
                    c=http.client.HTTPSConnection("localhost",server.server_port,context=context,timeout=3)
                    c.request("HEAD","/latest.json")
                    r=c.getresponse()
                    self.assertEqual(r.status,200)
                    self.assertEqual(r.getheader("Content-Length"),"4")
                    self.assertEqual(r.read(),b"")
                    c.close()
                finally:
                    server.shutdown()
                    t.join()
