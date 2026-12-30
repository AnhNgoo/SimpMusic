"""Personal fork release storage. This does not sign APK/MSIX packages or approve builds."""
import argparse
import base64
import binascii
import fcntl
import hashlib
import json
import logging
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from appinstaller import windows_metadata, validate_transition

ROUTE = re.compile(r"/releases/[1-9][0-9]*/(?:android\.apk|windows\.msix)")
SHA = re.compile(r"[0-9a-f]{40}")
MAX_MANIFEST = 65536
KEEP_RELEASES = 5
ARTIFACT_NAMES = {"android.apk", "windows.msix"}

def verify_manifest(data: bytes, public_key: Path) -> dict:
    """Verify exact payload bytes against an independently trusted RSA public key."""
    if len(data) > MAX_MANIFEST:
        raise ValueError("Manifest too large")
    try:
        envelope = json.loads(data)
        payload = base64.b64decode(envelope["payload"], validate=True)
        signature = base64.b64decode(envelope["signature"], validate=True)
    except (ValueError, KeyError, TypeError, binascii.Error) as exc:
        raise ValueError("Invalid envelope") from exc
    with tempfile.TemporaryDirectory() as tmp:
        sigfile = Path(tmp) / "signature"
        sigfile.write_bytes(signature)
        result = subprocess.run(["openssl","dgst","-sha256","-verify",str(public_key),"-signature",str(sigfile)],input=payload,capture_output=True)
    if result.returncode:
        raise ValueError("Invalid manifest signature")
    manifest = json.loads(payload)
    if not isinstance(manifest,dict) or manifest.get("schema") != 1 or type(manifest.get("version")) is not int or manifest["version"] < 1:
        raise ValueError("Invalid manifest schema/version")
    return manifest

def _copy_artifact(src: Path, dest: Path) -> dict:
    digest = hashlib.sha256()
    count = 0
    with src.open("rb") as source, dest.open("xb") as target:
        while chunk := source.read(1024 * 1024):
            target.write(chunk)
            digest.update(chunk)
            count += len(chunk)
        target.flush()
        os.fsync(target.fileno())
    if count == 0:
        raise ValueError("Empty artifact")
    return {"size":count,"sha256":digest.hexdigest()}

def _sync_dir(path: Path) -> None:
    fd = os.open(path, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


def _prune_releases(releases: Path, current: int) -> None:
    versions = []
    for directory in releases.iterdir():
        if not re.fullmatch(r"[1-9][0-9]{0,9}", directory.name) or directory.is_symlink() or not directory.is_dir():
            continue
        version = int(directory.name)
        if version <= current and {entry.name for entry in directory.iterdir()} == ARTIFACT_NAMES:
            if all((directory / name).is_file() and not (directory / name).is_symlink() for name in ARTIFACT_NAMES):
                versions.append(version)
    for version in sorted(versions, reverse=True)[KEEP_RELEASES:]:
        directory = releases / str(version)
        retired = releases / f".retired-{version}"
        directory.rename(retired)
        for name in ARTIFACT_NAMES:
            (retired / name).unlink()
        retired.rmdir()
    _sync_dir(releases)

def publish(root: Path, version: int, apk: Path, msix: Path, private_key: Path, public_key: Path, app_sha: str, core_sha: str, *, windows_base_url: str | None = None, windows_publisher: str | None = None) -> dict:
    """Publish a pair of externally signed, QA-approved artifacts; latest is replaced atomically."""
    root = root.resolve()
    if type(version) is not int or version < 1 or version > 2_100_000_000:
        raise ValueError("Invalid release version")
    if not SHA.fullmatch(app_sha) or not SHA.fullmatch(core_sha):
        raise ValueError("Expected full commit SHAs")
    if private_key.resolve().is_relative_to(root):
        raise ValueError("Private key cannot be in release store")
    for src, suffix in ((apk,".apk"),(msix,".msix")):
        if src.suffix.lower() != suffix or not src.is_file():
            raise ValueError(f"Missing {suffix} artifact")
    if (windows_base_url is None) != (windows_publisher is None):
        raise ValueError("Windows update origin and expected Publisher must be supplied together")
    root.mkdir(parents=True,exist_ok=True)
    releases = root / "releases"
    releases.mkdir(exist_ok=True)
    latest = root / "latest.json"
    with (root / ".publish.lock").open("a") as lock:
        fcntl.flock(lock,fcntl.LOCK_EX)
        previous = verify_manifest(latest.read_bytes(),public_key) if latest.exists() else None
        if previous is not None and version <= previous["version"]:
            raise ValueError("Release version must increase")
        final = releases / str(version)
        if final.exists():
            raise ValueError("Release directory already exists; inspect before retrying")
        staging = Path(tempfile.mkdtemp(prefix=".stage-",dir=releases))
        pending = None
        try:
            staging.chmod(0o755)
            artifacts = {}
            for platform,src,name in (("android",apk,"android.apk"),("windows",msix,"windows.msix")):
                artifacts[platform] = _copy_artifact(src,staging/name)
                artifacts[platform]["path"] = f"releases/{version}/{name}"
            manifest = {"schema":1,"version":version,"app_commit":app_sha,"core_commit":core_sha,"artifacts":artifacts}
            if windows_base_url is not None:
                manifest["windows"] = windows_metadata(staging/"windows.msix", windows_base_url, windows_publisher)
            validate_transition(previous.get("windows") if previous else None, manifest.get("windows"))
            payload = json.dumps(manifest,sort_keys=True,separators=(",",":")).encode()
            signature = subprocess.run(["openssl","dgst","-sha256","-sign",str(private_key)],input=payload,check=True,capture_output=True).stdout
            envelope = json.dumps({"payload":base64.b64encode(payload).decode(),"signature":base64.b64encode(signature).decode()},separators=(",",":")).encode()
            verify_manifest(envelope,public_key)
            _sync_dir(staging)
            os.rename(staging,final)
            _sync_dir(releases)
            with tempfile.NamedTemporaryFile(dir=root,prefix=".latest-",delete=False) as out:
                pending = Path(out.name)
                os.fchmod(out.fileno(), 0o644)
                out.write(envelope)
                out.flush()
                os.fsync(out.fileno())
            os.replace(pending,latest)
            _sync_dir(root)
            try:
                _prune_releases(releases, version)
            except OSError:
                logging.exception("Release %s is live, but retention cleanup was incomplete", version)
            return manifest
        finally:
            if staging.exists():
                shutil.rmtree(staging)
            if pending is not None and pending.exists():
                pending.unlink()

def resolve_asset(root: Path, route: str) -> Path:
    """Allowlist URL paths; no directory listings or access to staging/signing files."""
    if route != "/latest.json" and not ROUTE.fullmatch(route):
        raise ValueError("Unknown route")
    root = root.resolve()
    candidate = root / route[1:]
    actual = candidate.resolve()
    if not actual.is_relative_to(root) or actual != candidate:
        raise ValueError("Symlink or out-of-store path")
    if not actual.is_file():
        raise FileNotFoundError(route)
    return actual

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ("root","apk","msix","private-key","public-key"):
        parser.add_argument("--"+name,type=Path,required=True)
    parser.add_argument("--version",type=int,required=True)
    parser.add_argument("--app-sha",required=True)
    parser.add_argument("--core-sha",required=True)
    parser.add_argument("--windows-base-url",help="Stable HTTPS origin for native Windows updates")
    parser.add_argument("--windows-publisher",help="Exact, independently expected MSIX Publisher")
    parser.add_argument("--qa-approved",action="store_true",required=True,help="Confirm real platform signing and QA gates have passed.")
    args=parser.parse_args()
    print(json.dumps(publish(args.root,args.version,args.apk,args.msix,args.private_key,args.public_key,args.app_sha,args.core_sha,windows_base_url=args.windows_base_url,windows_publisher=args.windows_publisher),indent=2))

if __name__ == "__main__":
    main()
