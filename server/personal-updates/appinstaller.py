"""Native Windows App Installer descriptors for QA-approved personal packages."""
import re
from pathlib import Path
from urllib.parse import urlsplit
import xml.etree.ElementTree as ET
import zipfile

APPINSTALLER_NS = "http://schemas.microsoft.com/appx/appinstaller/2021"
WINDOWS_NAME = "AgPlayer"
WINDOWS_ARCH = "x64"
APPINSTALLER_ROUTE = "/ag-player.appinstaller"
MANIFEST_MAX = 1024 * 1024

def version_tuple(raw: str) -> tuple[int, int, int, int]:
    if not isinstance(raw, str) or not re.fullmatch(r"(?:0|[1-9]\d{0,4})(?:\.(?:0|[1-9]\d{0,4})){3}", raw, re.ASCII):
        raise ValueError("MSIX version must contain four canonical decimal components")
    parts = tuple(map(int, raw.split(".")))
    if not any(parts) or any(v > 65535 for v in parts):
        raise ValueError("Invalid MSIX version")
    return parts

def base_url(value: str) -> str:
    if not isinstance(value, str) or not value.isascii() or any(ch.isspace() for ch in value) or "\\" in value:
        raise ValueError("Invalid Windows HTTPS base URL")
    parsed = urlsplit(value)
    if (parsed.scheme != "https" or not parsed.hostname or parsed.username is not None or
        parsed.password is not None or parsed.path not in ("", "/") or
        parsed.query or parsed.fragment or value.endswith(("?", "#")) or "%" in parsed.netloc):
        raise ValueError("Windows update URL must be a stable HTTPS origin")
    if parsed.port == 0 or not re.fullmatch(r"[A-Za-z0-9.:-]+", parsed.hostname):
        raise ValueError("Invalid Windows update host or port")
    return value.rstrip("/")

def extract_identity(msix: Path, expected_publisher: str) -> dict:
    """Read metadata only. The owner must verify the actual package signature using Windows tools separately."""
    if not isinstance(expected_publisher, str) or not expected_publisher.strip() or len(expected_publisher) > 8192:
        raise ValueError("An exact, independently expected MSIX Publisher is required")
    try:
        with zipfile.ZipFile(msix) as z:
            if z.namelist().count("AppxManifest.xml") != 1 or z.namelist().count("AppxSignature.p7x") != 1:
                raise ValueError("MSIX must contain unique manifest and signature entries")
            if not 0 < z.getinfo("AppxManifest.xml").file_size <= MANIFEST_MAX or z.getinfo("AppxSignature.p7x").file_size == 0:
                raise ValueError("Invalid MSIX manifest or empty signature")
            manifest = z.read("AppxManifest.xml").decode("utf-8-sig")
            if "<!doctype" in manifest.lower() or "<!entity" in manifest.lower():
                raise ValueError("DTD/entity declarations are not allowed")
            root = ET.fromstring(manifest)
    except (zipfile.BadZipFile, RuntimeError, ET.ParseError, UnicodeError) as exc:
        raise ValueError("Malformed MSIX") from exc
    if root.tag != "{http://schemas.microsoft.com/appx/manifest/foundation/windows10}Package":
        raise ValueError("Expected Windows 10 package manifest")
    identities = root.findall("{http://schemas.microsoft.com/appx/manifest/foundation/windows10}Identity")
    if len(identities) != 1:
        raise ValueError("Expected one MSIX Identity")
    attr = identities[0].attrib
    if attr.get("Name") != WINDOWS_NAME or attr.get("Publisher") != expected_publisher or attr.get("ProcessorArchitecture") != WINDOWS_ARCH:
        raise ValueError("MSIX must match personal package identity, publisher and x64 architecture")
    version = attr.get("Version")
    version_tuple(version)
    return {"name":WINDOWS_NAME,"publisher":expected_publisher,"version":version,"architecture":WINDOWS_ARCH}

def windows_metadata(msix: Path, origin: str, expected_publisher: str) -> dict:
    return {**extract_identity(msix, expected_publisher), "base_url":base_url(origin)}

def validate_transition(previous: dict | None, current: dict | None) -> None:
    if previous is None:
        return
    if current is None:
        raise ValueError("Cannot withdraw Windows App Installer metadata from an existing update channel")
    for key in ("name","publisher","architecture","base_url"):
        if previous[key] != current[key]:
            raise ValueError(f"Cannot change Windows update channel {key}")
    if version_tuple(current["version"]) <= version_tuple(previous["version"]):
        raise ValueError("MSIX package version must increase")

def render_appinstaller(manifest: dict) -> bytes:
    """Build the descriptor only from an already verified signed release manifest."""
    meta = manifest.get("windows")
    if not isinstance(meta, dict):
        raise ValueError("Windows App Installer channel is not configured")
    if meta.get("name") != WINDOWS_NAME or meta.get("architecture") != WINDOWS_ARCH or not isinstance(meta.get("publisher"), str) or not meta["publisher"].strip():
        raise ValueError("Invalid Windows package identity")
    origin = base_url(meta["base_url"])
    version = meta["version"]
    version_tuple(version)
    release = manifest["version"]
    if type(release) is not int or not 1 <= release <= 2_100_000_000:
        raise ValueError("Invalid release version")
    artifact = manifest["artifacts"]["windows"]
    path = f"releases/{release}/windows.msix"
    if artifact["path"] != path:
        raise ValueError("Windows artifact path is not the expected immutable release path")
    ET.register_namespace("", APPINSTALLER_NS)
    tag = lambda local: "{" + APPINSTALLER_NS + "}" + local
    root = ET.Element(tag("AppInstaller"), Version=version, Uri=origin+APPINSTALLER_ROUTE)
    ET.SubElement(root, tag("MainPackage"), Name=WINDOWS_NAME, Publisher=meta["publisher"], Version=version,
                  ProcessorArchitecture=WINDOWS_ARCH, Uri=origin+"/"+path)
    update = ET.SubElement(root, tag("UpdateSettings"))
    ET.SubElement(update, tag("OnLaunch"), HoursBetweenUpdateChecks="0", ShowPrompt="false", UpdateBlocksActivation="false")
    ET.SubElement(update, tag("AutomaticBackgroundTask"))
    return ET.tostring(root, encoding="utf-8", xml_declaration=True)
