"""Read-only TLS server for a personal LAN release store. Bind only to trusted interfaces."""
import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import shutil
import ssl
from release_store import resolve_asset

def make_server(root: Path, bind: str, port: int, cert: Path, key: Path) -> ThreadingHTTPServer:
    root = root.resolve()
    if key.resolve().is_relative_to(root):
        raise ValueError("TLS private key must be outside the store")
    context=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version=ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(str(cert),str(key))

    class Handler(BaseHTTPRequestHandler):
        def setup(self):
            super().setup()
            self.connection.settimeout(30)

        def do_GET(self):
            self._serve(True)

        def do_HEAD(self):
            self._serve(False)

        def _serve(self, send_body):
            try:
                target=resolve_asset(root,self.path)
                stream=target.open("rb")
            except (ValueError,OSError):
                self.send_error(404)
                return
            with stream:
                self.send_response(200)
                self.send_header("Content-Type","application/json" if self.path=="/latest.json" else "application/octet-stream")
                self.send_header("Content-Length",str(os.fstat(stream.fileno()).st_size))
                self.send_header("Cache-Control","no-store" if self.path=="/latest.json" else "private, max-age=31536000, immutable")
                self.send_header("X-Content-Type-Options","nosniff")
                self.end_headers()
                if send_body:
                    try:
                        shutil.copyfileobj(stream,self.wfile,1024*1024)
                    except (BrokenPipeError,ConnectionResetError,TimeoutError):
                        pass

    server=ThreadingHTTPServer((bind,port),Handler,bind_and_activate=False)
    try:
        # TLS wraps accepted sockets, so a stalled TLS handshake cannot block accepts.
        original_get_request=server.get_request
        def get_request():
            sock,addr=original_get_request()
            sock.settimeout(10)
            try:
                return context.wrap_socket(sock,server_side=True,do_handshake_on_connect=False),addr
            except Exception:
                sock.close()
                raise
        server.get_request=get_request
        server.server_bind()
        server.server_activate()
        return server
    except BaseException:
        server.server_close()
        raise

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--root",type=Path,required=True)
    p.add_argument("--bind",default="127.0.0.1")
    p.add_argument("--port",type=int,default=8443)
    p.add_argument("--cert",type=Path,required=True)
    p.add_argument("--key",type=Path,required=True)
    a=p.parse_args()
    with make_server(a.root,a.bind,a.port,a.cert,a.key) as server:
        server.serve_forever()

if __name__=="__main__":
    main()
