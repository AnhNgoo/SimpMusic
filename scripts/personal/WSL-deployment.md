# WSL update server deployment

Run the scheduled-task script on Windows as the owner of the WSL distribution.

1. In WSL, copy/clone the reviewed project to a stable location. Create a private release-store root on the Linux filesystem. Obtain a TLS server certificate matching a stable private LAN DNS name and keep the key outside the store; provision the CA/client configuration normally. Keep the manifest signing private key separate, preferably inaccessible to the serving account.
2. Run the Python HTTPS server manually on WSL loopback and verify its TLS certificate and exact signed manifest payload. Use the repository's unit tests before deployment.
3. From Windows PowerShell, preview the scheduled task using explicit paths:
```powershell
.\scripts\personal\Register-WslUpdateServer.ps1 -Distro Ubuntu `
  -ServerScript '/home/USER/personal-app/server/personal-updates/https_server.py' `
  -StoreRoot '/srv/ag-player/releases-store' `
  -TlsCert '/home/USER/.config/ag-player/tls.crt' `
  -TlsKey '/home/USER/.config/ag-player/tls.key' `
  -WhatIf
```
4. When loopback checks pass, remove `-WhatIf` and optionally use `-StartNow`. Supply the actual private LAN IP only after configuring a narrowly scoped firewall rule and confirming phone reachability; this script does NOT change firewall policy. WSL mirrored networking and trusted LAN connectivity are prerequisites. After the Windows appinstaller endpoint is integrated, supply its trusted manifest verification public key using `-ManifestPublicKey`.
5. Verify task status, HTTPS reachability and update installation from Windows and Android. Test full restart and laptop sleep/wake. If replacing a task, use -Replace explicitly.

This registers a user-level task for the WSL server at Windows sign-in. If the server account cannot access a root-owned store, grant it read-only access.

## Local QA

- Bind the QA server to `127.0.0.1:8443` and publish into a separate QA release store. Configure both candidates with `https://localhost:8443` and a TLS certificate valid for that host. Use `adb -s <emulator-serial> reverse tcp:8443 tcp:8443` for an Android emulator on the same host.
- Use the existing Android signing key, Windows signing key and package identities for both candidates. The second Android version code and Windows package version must increase. Set the manifest release number to the APK version code.
- Place `ag-player-update.json` alongside the Windows companion JAR in `companion/lib`. Set `origin`, `publicKey` (manifest RSA public key in base64 DER), `tlsCa` (QA CA in base64 DER), `publisher`, `signerSha256` (lowercase hex of the Windows code-signing certificate), and `currentVersion` (the four-part MSIX version). The companion uses its own pinned CA and hands the verified local MSIX to App Installer. Windows validates the package signer.
- Keep the TLS server key and manifest signing key outside Git and the served store. If testing a remote `.appinstaller` descriptor directly, scope temporary TLS trust to the Windows QA profile and remove it after the test.
- Start with the first signed candidate. Update to the second from Settings in each app and confirm the operating-system prompt. Verify the installed versions, settings, playlists, library, history and login in each QA profile.

## Wi-Fi discovery

On a Windows laptop hosting the WSL store, keep the WSL HTTPS listener on `127.0.0.1:8443`. The laptop app still uses `https://localhost:8443`. Issue the server TLS certificate with DNS SANs for `localhost` and `agplayer-update.local` under the existing update CA. Start the Windows relay once per sign-in:

```powershell
.\scripts\personal\Register-WindowsLanRelay.ps1 -StartNow
```

In an administrator PowerShell window, scope the inbound relay rules to the physical Wi-Fi adapter and the local subnet:

```powershell
.\scripts\personal\Allow-WindowsLanRelay.ps1 -WifiInterface 'Wi-Fi'
```

Use `-AllowPublicWifi` on both setup commands only when the owner wants updates to be discoverable on networks Windows classifies as Public. Those rules keep Windows' network classification, apply to the relay executable on the named Wi-Fi adapter, and block edge traversal. Use the same `-Port` on both commands if the default TCP 8444 is occupied. UDP 5353 carries discovery. Disable the relay task and its two named firewall rules to stop Wi-Fi sharing.

Enable Android discovery with `-PagPlayerUpdateDiscovery=true` and set the existing manifest public key, TLS CA and signing-certificate Gradle properties. A fixed `agPlayerUpdateOrigin` is optional when discovery is enabled. DNS-SD announces `_agplayer-update._tcp.local.` on the current physical Wi-Fi IPv4 subnet. The phone resolves the advertised address and port, then verifies HTTPS for `agplayer-update.local`, the signed manifest and the APK. The relay forwards encrypted traffic to WSL. It keeps no update keys.

Once set up, connect both devices to the same reachable Wi-Fi. The relay reannounces the current address when the laptop changes networks. A guest network with client isolation, a network that filters multicast or a sleeping laptop can make the update temporarily unavailable. Windows uses App Installer for final consent. Android requests self-update when supported and shows the system installer when confirmation is required.
