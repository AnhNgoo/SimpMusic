# WSL deployment on the actual Lenovo
The remote Linux development session cannot create a scheduled task on the owner's Windows host. This script must be run inside Windows by the WSL distribution's owner.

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

This registers a user-level task; it does not install the APK/MSIX, create signing keys or configure a system-wide AppX volume. No production deployment or Windows execution was possible in the remote Linux environment. If a user-level WSL session cannot access a root-owned store, adjust read-only permissions deliberately rather than running the server as root.
