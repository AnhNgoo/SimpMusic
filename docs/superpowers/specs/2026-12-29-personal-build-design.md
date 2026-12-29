# Personal fork design
User goal: daily Android and Windows builds with automatic LAN distribution, upstream sync, selected PRs, Android Auto voice control and real C:/D: MSIX verification. Preserve official app and data; keep upstream contribution branches untouched.

Approaches considered: manually install each GitHub release (rejected, repeats problem); independent rewrite (rejected, loses upstream features); isolated fork and WSL release service (selected).

- Integration starts at SimpMusic 98e410ac438646f87223c3a3d69f5a12c5a0fc27 and core f8187363213ddb0a5382546fbfcb84a2f656feb0.
- Separate package identity, UI name and original icon per source notices; working title AG Player, retain attribution. No use of upstream release signing keys. Never uninstall the original package or expose the LAN server publicly.
- Fetch all upstream commits; merge into integration, not stable; stop on conflict. Keep core gitlink pinned to reviewed core commit. Review third-party PRs before execution; never expose release credentials to unreviewed builds.
- WSL hosts only approved artifacts and metadata; stable URL over TLS, authenticated signed metadata, SHA-256, monotonic versions, atomic publish. Keep 5 versions, rollback by republishing known good code at a higher signed version if platform disallows downgrade.
- Windows: Conveyor/MSIX App Installer with own certificate; test C and D; never change global default AppX volume without owner approval.
- Android: own key, install/update with PackageInstaller, handle pending user action; periodic checks plus app foreground. No promise of silent install. Keep app functional when laptop is off.
- Google voice: verify current upstream logic before applying old core PR; test on phone, desktop head unit, and parked real car. Do not impersonate Google packages or bypass host restrictions.
- No stable releases until actual builds, platform upgrade tests and QA evidence pass. Preserve GPL attribution and source.
