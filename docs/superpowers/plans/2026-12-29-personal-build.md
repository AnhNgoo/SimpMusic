# Personal fork Implementation Plan
> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Track each item with evidence.

**Goal:** installable signed Android and Windows personal builds with LAN updating and reliable playback.
**Architecture:** isolated integration/stable branches, pinned core, WSL release server, native package installers.
**Tech Stack:** KMP, Gradle, JDK 21, Android SDK, Conveyor, Python, WSL systemd.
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

## Current environmental blocker (2026-12-29)
Remote Linux shell has JDK 21 but no Android SDK or Windows machine; direct Git clone failed TLS certificate verification. Do not disable certificate verification. Patches staged through GitHub connector; not compiled or runtime tested. Real WSL deployment and signing require the owner's development host.

Integration commit 5955b9f7e8d39bb8b8d6b7d3bff6b866eebe2df3 contains P0 patches. Release store commit ac9ce938ea7db46ad06e82336b48b61e07afb24a contains locally tested server components. CI workflow added in 7ff94234858b449e9f388746f86bea1f8522f72b; no runner result available at time of writing.
