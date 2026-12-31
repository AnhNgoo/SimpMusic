# AG Player 3.0.0 handoff

The current personal release line is AG Player 2.9.0. On 2026-12-31 the official app remote had `v2.9.0` at `c2162d548c1afacad266286e2a371a95be83f149` and no 3.0.0 tag. Its `dev` was `ca3d92069395e2ee842809b3a34cc4dc0630d811`. The version catalog still reported `2.9.0` with Android version code `66`.

## Upstream integration

- Start from the official 3.0.0 tag once it is published, in a separate personal integration worktree. Keep the verified 2.9.0 app and core refs available for an upgrade and recovery comparison.
- Integrate the upstream core gitlink first. The current upstream candidate uses core `bec6cd2` with database schema 36. Exercise migration from an existing AG Player 2.9.0 database, then open its library, downloads, queue and settings.
- The merge preview against upstream `dev` identified conflicts in Android build configuration, MainActivity, EN/VI resources, playback indicators and the core gitlink. Reapply the few personal hooks on top of the new activity lifecycle and keep upstream UI behavior where it is shared. Regenerate the Kotlin–Rust wire fixture and run both suites.
- Compare the upstream selection fix at `ca3d9206` with the backport already on 2.9.0. Test selection on radio, search, artist and device audio before dropping duplicate patches. Review Wear OS and the new in-app AI separately for the personal build.
- Carry forward app identities, signing keys, update CA and manifest verification key. Choose an Android version code higher than the last published personal APK and a Windows version higher than the last personal MSIX. Preserve the Wi-Fi DNS-SD service, update resume behavior, and Windows per-user install policy.
- Build Rust/GPUI with the headless Kotlin companion for Windows and a signed release APK for Android. Test migration and in-app updates on a candidate feed before promotion. Confirm the Windows package path and physical Android and Android Auto results separately.
