# Personal Windows candidate

The root overlay `conveyor.personal-windows.conf` is separate from the
upstream configuration and requires owner-provisioned inputs. Until full app
branding, data/URI isolation and QA are done, do not sign or distribute builds.

Build preparation on the actual development host with Conveyor and the
project's existing Gradle toolchain:
- Finish in-app name/icon/credit changes and ensure AG Player's writable
  database/cache/log/single-instance namespaces do not overlap SimpMusic.
  The candidate packaging override changes the OS-level package identity,
  not all of the app's internal runtime paths.
- Provide an original PNG via AG_PLAYER_WINDOWS_ICON (absolute local path).
- Provide independent personal code signing key/certificate paths outside the
  repository via AG_PLAYER_WINDOWS_SIGNING_KEY and AG_PLAYER_WINDOWS_CERTIFICATE.
  Keep the signing identity stable between updates.
- Configure AG_PLAYER_WINDOWS_VERSION (numeric dotted version) and
  AG_PLAYER_WINDOWS_REVISION (nonnegative number) so the **actual** generated
  four-component MSIX version increases for each published update.
- The overlay registers no URI schemes, to avoid intercepting the original
  app's URIs. Personal deep-link/account callback behavior must be migrated and
  verified later.
- Run the upstream Gradle preparation tasks:
  `./gradlew :desktopApp:writeConveyorConfig :composeApp:mpvSetupAll`.
  Then build the candidate in a separate output folder:
  `conveyor -f=conveyor.personal-windows.conf --output-dir=output-personal-windows make windows-msix`.
  Confirm actual identity, publisher, version, architecture and signing status
  before any release. The container did not have Conveyor/Windows/PowerShell,
  so the overlay and installer have not been executed on a real package.

The native update channel requires Windows App Installer on a supported
Windows 11 deployment. Use the HTTPS server setup in
`server/personal-updates/README.md`. For an explicit validated install via
Windows PowerShell:

    powershell.exe -NoProfile -File scripts/windows/Install-AGPlayer.ps1 -InstallerUri https://YOUR-LAN-HOST:8443/ag-player.appinstaller -ExpectedPublisher "CN=YOUR VERIFIED PUBLISHER"

Keep original SimpMusic installed throughout QA. Verify both C: and D: volumes
using Windows package-volume diagnostics and scoped test installations. Never
change global Appx default volume, delete an existing package or force its
shutdown. The installer path itself does not set install volume, and Windows
chooses the existing/current package location. Do not claim D: support until
real fresh install, upgrade, launch, playback, notification, sleep/restart and
data preservation tests pass.

Official references:
- https://learn.microsoft.com/windows/msix/app-installer/how-to-create-appinstaller-file
- https://learn.microsoft.com/windows/msix/app-installer/app-installer-file-overview
- https://learn.microsoft.com/powershell/module/appx/add-appxpackage
- https://conveyor.hydraulic.dev/22.1/name-changes/
