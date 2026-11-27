# Contributing

Thanks for your interest in Dev.Cop VPN.

- **Discussions first.** For anything beyond small fixes, open an issue and describe the change before writing code.
- **Scope cuts.** v1 is intentionally minimal (connect/status + scanner). PattNG/v2rayNG export, local SOCKS, split tunneling and WARP+ are deferred; PRs adding them will likely be declined until after v1.0.0.
- **No secrets.** Never commit keystores, tokens, or registration configs.
- **Engine changes.** Go tunnel logic lives in the `engine/` module (MIT); Android app/integration code lives under `app/` (Apache-2.0). Preserve both licenses and update `engine/UPSTREAM.md` when syncing upstream.
- **Style.** Kotlin official style; Compose for UI; keep dependencies minimal — every new SDK must justify itself (zero telemetry is a hard rule).
- **License.** By contributing you agree your contributions are licensed under Apache-2.0.
