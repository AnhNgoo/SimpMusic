"""Read-only TLS server for a personal LAN release store. Bind only to trusted interfaces."""
import argparse
import hashlib
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import ssl
from appinstaller import APPINSTALLER_ROUTE, render_appinstaller
from release_store import resolve_asset, verify_manifest

def make_server(root: Path, bind: str, port: int, cert: Path, key: Path, *, manifest_public_key: Path | None = None) -> ThreadingHTTPServer:
    root = root.resolve()
    if key.resolve().is_relative_to(root):
        raise ValueError("TLS private key must be outside the store")
    context=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version=ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(str(cert),str(key))

    if manifest_public_key is not None:
        manifest_public_key = manifest_public_key.resolve(strict=True)

    class Handler(BaseHTTPRequestHandler):
        def setup(self):
            super().setup()
            self.connection.settimeout(30)

        def do_GET(self):
            self._serve(True)

        def do_HEAD(self):
            self._serve(False)

        def _serve(self, send_body):
            if self.path == APPINSTALLER_ROUTE:
                self._serve_appinstaller(send_body)
                return
            try:
                target=resolve_asset(root,self.path)
                stream=target.open("rb")
            except (ValueError,OSError):
                self.send_error(404)
                return
            with stream:
                length = os.fstat(stream.fileno()).st_size
                is_manifest = self.path == "/latest.json"
                media_type = "application/json" if is_manifest else (
                    "application/msix" if self.path.endswith(".msix") else "application/vnd.android.package-archive")
                req_range = self.headers.get("Range") if not is_manifest and not self.headers.get("If-Range") else None
                selected = None
                if req_range is not None:
                    # Single byte ranges are sufficient for native MSIX block downloads.
                    match = re.fullmatch(r"bytes=(\d{1,20})?-(\d{1,20})?", req_range)
                    if match and length > 0:
                        first,last = match.groups()
                        if first is not None:
                            a,b = int(first), min(int(last), length-1) if last is not None else length-1
                        elif last is not None and int(last)>0:
                            a,b = max(0,length-int(last)), length-1
                        else:
                            a,b = length,-1
                        if 0 <= a <= b < length:
                            selected=(a,b)
                    if selected is None:
                        self.send_response(416)
                        self.send_header("Content-Range",f"bytes */{length}")
                        self.send_header("Content-Length","0")
                        self.end_headers()
                        return
                self.send_response(206 if selected else 200)
                self.send_header("Content-Type",media_type)
                if not is_manifest:
                    self.send_header("Accept-Ranges","bytes")
                count=length
                if selected:
                    a,b=selected
                    self.send_header("Content-Range",f"bytes {a}-{b}/{length}")
                    stream.seek(a)
                    count=b-a+1
                self.send_header("Content-Length",str(count))
                self.send_header("Cache-Control","no-store" if is_manifest else "private, max-age=31536000, immutable")
                self.send_header("X-Content-Type-Options","nosniff")
                self.end_headers()
                if send_body:
                    try:
                        while count:
                            chunk=stream.read(min(count,1024*1024))
                            if not chunk:
                                break
                            self.wfile.write(chunk)
                            count-=len(chunk)
                    except (BrokenPipeError,ConnectionResetError,TimeoutError):
                        pass

        def _serve_appinstaller(self, send_body):
            if manifest_public_key is None:
                self.send_error(404)
                return
            try:
                latest=resolve_asset(root,"/latest.json")
                payload=verify_manifest(latest.read_bytes(),manifest_public_key)
                if "windows" not in payload:
                    self.send_error(404)
                    return
                descriptor=render_appinstaller(payload)
                artifact=resolve_asset(root,"/"+payload["artifacts"]["windows"]["path"])
                expected = payload["artifacts"]["windows"]
                with artifact.open("rb") as packaged:
                    if os.fstat(packaged.fileno()).st_size != expected["size"]:
                        raise ValueError("Published Windows package size mismatch")
                    if hashlib.file_digest(packaged, "sha256").hexdigest() != expected["sha256"]:
                        raise ValueError("Published Windows package SHA-256 mismatch")
            except (ValueError,KeyError,TypeError,OSError):
                self.send_error(503)
                return
            self.send_response(200)
            self.send_header("Content-Type","application/appinstaller")
            self.send_header("Content-Length",str(len(descriptor)))
            self.send_header("Cache-Control","no-store")
            self.send_header("X-Content-Type-Options","nosniff")
            self.end_headers()
            if send_body:
                try:
                    self.wfile.write(descriptor)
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
    p.add_argument("--manifest-public-key",type=Path,help="Enable verified native Windows App Installer descriptors")
    a=p.parse_args()
    with make_server(a.root,a.bind,a.port,a.cert,a.key,manifest_public_key=a.manifest_public_key) as server:
        server.serve_forever()

if __name__=="__main__":
    main()
