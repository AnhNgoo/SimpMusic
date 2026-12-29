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
`latest.json` contains base64 payload and signature; after verification, clients enforce schema, monotonically increasing version, platform identity and hash/size, then delegate installation to platform facilities. The server only exposes `/latest.json` and immutable `/releases/<version>/android.apk` or `windows.msix`. It never validates platform APK or MSIX signatures itself: signing verification and QA are release gates, not replaced by this server. No public Internet exposure, no write HTTP methods.

```sh
python3 https_server.py --root /srv/ag-player/releases-store --bind PRIVATE_LAN_IP \
  --cert /path/to/tls.crt --key /path/to/tls.key --port 8443
```

Next: integrate platform-native updaters, MSIX .appinstaller endpoint, pinned manifest key, boot-time services, trusted LAN client configuration, retention and real device QA. Do not use this module as a production release pipeline until those gates pass.
