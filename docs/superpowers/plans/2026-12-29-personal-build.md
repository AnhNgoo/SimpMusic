# Personal fork Implementation Plan
> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Track each item with evidence.

**Goal:** installable signed Android and Windows personal builds with LAN updating and reliable playback.
**Architecture:** isolated integration/stable branches, pinned core, WSL release server, native package installers.
**Tech Stack:** KMP, Gradle, JDK 21, Android SDK, Rust/GPUI, Kotlin desktopServer, Windows SDK, Python, WSL systemd.
**Spec:** docs/superpowers/specs/2026-12-29-personal-build-design.md

## Global Constraints
No modification of upstream, dev or existing PR changes; distinct identity, attribution, key custody outside Git, no auto-promotion on failure, no destructive uninstall.

## Review Focus
Wrong signer/older release; interrupted transfer; process killed during publish; fresh/upgrade C and D; ambiguous or stale voice query.

## Task 1: Bootstrap
- [x] Create personal/integration in both forks from upstream 2026-12-28 SHAs.
- [ ] Clone with recursive submodules on real development host; verify git status, pinned core, Gradle JDK/SDK.
- [ ] Run baseline Android unit/compile and desktop JVM test/build before changes; record logs.

## Task 2: Integrate P0
- [x] Stage PR 3008 phone voice forwarding against latest upstream; preserve newer core voice implementation rather than overwrite with conflicting PR 78.
- [x] Adapt PR 2918 desktop fix to current dependency versions, without the destructive legacy install.bat fallback.
- [ ] Run androidApp:testDebugUnitTest and androidApp:compileDebugKotlin (adjust according to current Gradle tasks), media3 unit tests and composeApp:jvmTest. Verify actual phone/cars and C/D MSIX.
- [ ] Test malformed intents, query ambiguity, interruption, back-to-back commands and explicit-content policy.

## Task 3: Personal identity and packaging
- [ ] Set Android application ID/label and icon distinct from upstream; audit deep links, provider authorities, hard-coded IDs and data directories. Desktop distinct package/publisher, name, paths; retain credits. Verify coexistence with upstream.
- [ ] Create and back up private signing credentials locally; build signed release APK and x64 MSIX. Verify with apksigner and Windows certificate tools. Test fresh install, upgrade and retained user data.

## Task 4: Distribution
- [x] Implement WSL-compatible signed manifest, TLS, atomic publication and read-only serving. Eight independent local tests pass.
- [ ] Implement bounded retention, tampered artifact client handling and real WSL deployment.
- [ ] Use Windows scheduled task and WSL service to start on logon. Restrict firewall to trusted LAN. Confirm Android reachability and persistence through sleep/restart.
- [ ] Enable MSIX App Installer update URL and Android PackageInstaller update flow with signature/hash checks, no downgrade. Test offline, canceled install, interrupted transfer and no action vs confirmation.

## Task 5: Synchronization
- [x] Implement conflict-safe sync helper for both upstreams; three local Git tests pass.
- [ ] Schedule sync on actual WSL; verify CI, review PR candidates individually, preserve attribution. Run checks before promotion to personal/stable.
- [ ] Review #2283, #3030, #3059, #3076 (core + relay), #3164, #3050, #3081, #2927, #2922 and newly opened PRs. Reject duplicates or untested risks.

## Task 6: Release gate
- [ ] Regression suite, Windows C/D native load, Android real phone, DHU and real parked car. Supply logs and release notes.
- [ ] Publish only signed artifacts whose exact SHA passed tests. No stable branch before gates pass.

## Original checkpoint (2026-12-29)
Remote Linux shell has JDK 21 but no Android SDK or Windows machine; direct Git clone failed TLS certificate verification. Do not disable certificate verification. Patches staged through GitHub connector; not compiled or runtime tested. Real WSL deployment and signing require the owner's development host.

Integration commit 5955b9f7e8d39bb8b8d6b7d3bff6b866eebe2df3 contains P0 patches. Release store commit ac9ce938ea7db46ad06e82336b48b61e07afb24a contains locally tested server components. CI workflow added in 7ff94234858b449e9f388746f86bea1f8522f72b; no runner result available at time of writing.

## Windows-host candidate checkpoint

- Isolated workspace: `E:\Github_Repo\AG-Player`, branch `personal/release-candidate`. The app starts from fork `personal/integration` `3bfab1dbe979cc60318197c9e51917be64bec40f`, with upstream `dev` at `98e410ac438646f87223c3a3d69f5a12c5a0fc27`. Core starts at `f8187363213ddb0a5382546fbfcb84a2f656feb0`. The upstream `main` for core is an ancestor of this pin.
- App `personal/android-updater` at `56a494d` is already an ancestor of integration. The App Installer server and install command were taken from `personal/windows-updater` `7cf191c`, then adapted to the Rust/GPUI launcher with a Kotlin companion on Windows x64. The old Compose/Conveyor packaging overlay is superseded by [the Windows native instructions](../../../scripts/windows/PERSONAL-WINDOWS.md).
- Windows identity: `AgPlayer`, `CN=AG Player`, `.ag-player` for private JVM and Rust data, `agplayer://` for packaged links. Android: `io.github.anhngoo.agplayer`, signer fingerprint pinned at build time. The release edition is FOSS. Keep signing keys outside this checkout.
- LAN server tests cover signed manifests, retention, atomic publication, changed bytes, range transfers and version/publisher transitions. Device and service startup verification needs a stable LAN HTTPS origin and the owner’s firewall/certificate setup. The release APK can be built with LAN update configuration empty for direct installation.
- Keep the P0 MediaSession path and phone intent translation. Record callback, Android Auto after selecting the app, and cold app routing by name in Gemini as three separate tests. ADB intent injection covers only the first path. A car test remains pending until a real head unit is available.
- Candidate PRs #2283, #3030, #3059, #3076, #3164, #3050, #3081, #2927 and #2922 are open and held out of the first candidate. Resume review against the current shared and Rust Desktop pipelines before integrating any of them.
- Build and QA evidence is in `build/ag-player-logs` and `release/RELEASE_REPORT.md`. Windows AppX installation requires the independently verified public certificate in the machine Trusted People store. Keep both promotion and LAN publication on hold until the relevant gates pass.

## Signed candidate handoff

The source used to build the two local installers is app `711e700081a7dd17e1caf10bc1a27ca25897728e` and core `f212ca4f9bb9a51ddda815dba7ac699b9a1a8f44`. The core commit is also available in the separate local `AG-Player-core` checkout on `personal/release-candidate`. The remote integration and contribution refs are preserved.

Android `2.9.0` (`66`) and Windows `2.9.0.1` x64 are signed in `E:\Github_Repo\AG-Player\release`. The directory contains `SHA256SUMS`, the public Windows signing certificate and the candidate QA report. Both the release Gradle invocation and the subsequent five-module test invocation succeeded. For Windows, MakeAppx unpack and the signed package's native dependency smoke passed. AppX deployment needs the local administrator to trust the named signer. Android installed alongside SimpMusic on an AVD, started its main activity, and accepted an in-place replacement at the same version. A higher-version upgrade, real LAN service and host-specific voice routing remain open.
