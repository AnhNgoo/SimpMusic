# Personal release store (WSL)
This is a read-only HTTPS release store and an atomic publisher. It is not the Android/Windows updater yet. Do not distribute a build until it has a distinct application identity, real platform signatures and passed QA.

Run the independent suite:
```sh
cd server/personal-updates
python3 -m unittest -v
```

Deploy on the owner's Ubuntu WSL only. Use a private root on the Linux filesystem, e.g. /srv/ag-player/releases-store; preserve its contents across restarts. Provision a separate read-only service account with access to the release store and TLS key but NOT the manifest signing private key. Use a trusted TLS certificate matching the stable LAN DNS hostname; install/trust the required CA on clients through normal platform mechanisms. Never disable TLS validation. Restrict the firewall to the trusted private subnet. Test on loopback before LAN deployment. The default listener is loopback.

Publisher (after external apksigner/Windows signature verification, QA and approval):
```sh
python3 release_store.py --root /srv/ag-player/releases-store --version 1001 \
  --apk /path/to/signed.apk --msix /path/to/signed.msix \
  --private-key /path/outside/store/manifest-private.pem \
  --public-key /path/outside/store/manifest-public.pem \
  --app-sha FULL_APP_SHA --core-sha FULL_CORE_SHA --qa-approved
```

The publisher uses OpenSSL RSA SHA-256 signatures over the exact UTF-8 payload bytes. Keep private keys outside Git, backup encrypted, never serve them. The public verification key must be pinned in clients independently (do not trust a key downloaded with the manifest).

The Android APK's `versionCode` must equal `--version`. Set `agPlayerUpdateOrigin` to the same trusted HTTPS origin and `agPlayerUpdatePublicKey` to the base64 X.509 DER RSA public key in the release build's Gradle properties. For example, export the existing manifest key with `openssl pkey -pubin -in manifest-public.pem -outform DER | openssl base64 -A`. The Android updater checks that the APK's signer and package name match the installed app and delegates consent to Package Installer. Keep the Windows publisher and endpoint stable. Publish a rollback from known-good sources at a higher Android and Windows package version, after verifying database compatibility. The publisher retains the five newest release directories after activating a new version.

Set `agPlayerSigningCertSha256` to the SHA-256 fingerprint of the Android **APK signing certificate**, without separators. This pin is distinct from the LAN manifest key and any TLS CA certificate. Updating the app requires the same signing key.

For a private TLS CA, set `agPlayerUpdateCa` to the base64 DER **public CA certificate**. That CA applies only to requests to the configured Android update origin. Hostname verification still applies. On Windows, install the CA in the appropriate trust store through normal Windows certificate management before using App Installer.
`latest.json` contains base64 payload and signature; after verification, clients enforce schema, monotonically increasing version, platform identity and hash/size, then delegate installation to platform facilities. The server only exposes `/latest.json` and immutable `/releases/<version>/android.apk` or `windows.msix`. It never validates platform APK or MSIX signatures itself: signing verification and QA are release gates, not replaced by this server. No public Internet exposure, no write HTTP methods.

```sh
python3 https_server.py --root /srv/ag-player/releases-store --bind PRIVATE_LAN_IP \
  --cert /path/to/tls.crt --key /path/to/tls.key --port 8443
```

Next: integrate platform-native updaters, MSIX .appinstaller endpoint, pinned manifest key, boot-time services, trusted LAN client configuration, retention and real device QA. Do not use this module as a production release pipeline until those gates pass.

## Native Windows App Installer channel (candidate)

Windows 11 can use the platform's App Installer service instead of a custom process
that downloads and runs arbitrary executables. The descriptor requests an update
check on launch and periodic background checks, without blocking activation or
permitting downgrade. Windows decides actual check timing; this is not a promise
of immediate background update when the laptop starts.

Before enabling this channel, complete AG Player application branding and runtime
data isolation, build/verify a distinct signed x64 MSIX, and perform C:/D: install,
upgrade, preservation and coexistence tests. The metadata extractor checks
AppxManifest.xml and the presence of a nonempty AppxSignature.p7x, **not** the
cryptographic MSIX signature. The test MSIX fixtures have fake signature bytes;
real Windows signature verification remains a release gate.

On the owner workstation, after independent verification using Windows signing
tools, add these arguments to the same release-store publish command:

    --windows-base-url https://ag-player.local:8443 --windows-publisher "CN=YOUR EXACT VERIFIED PUBLISHER"

Use the actual stable LAN DNS origin and certificate subject, not the example.
The publisher pins the exact package identity AgPlayer, publisher, x64 architecture
and URL on subsequent publishes. The MSIX's real four-part version must increase
independently of the manifest's integer release id.

Start the HTTPS server with the additional argument:

    --manifest-public-key /path/outside/store/manifest-public.pem

With the public key configured and valid signed metadata published, the new
stable endpoint is `/ag-player.appinstaller`. It is generated per request from
the same atomically published signed manifest as the APK release; an invalid
signature or missing/mismatched package fails closed. The immutable `.msix`
URL supports single-byte ranges and the Windows MIME type.

Before the first install, validate the release signer's certificate/identity
and deploy trust through the normal, explicit Windows trust mechanism. Download
and open the `.appinstaller` file over trusted HTTPS, or use
`scripts/windows/Install-AGPlayer.ps1` with its explicit expected Publisher.
No automatic installation of certificates, policy bypass, uninstallation or
downgrade is performed. The old `scripts/windows/install.bat` now refuses to
remove previous applications and is not the AG Player channel installer.
