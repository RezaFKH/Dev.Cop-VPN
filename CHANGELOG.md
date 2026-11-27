# Changelog

All notable changes to this project are documented here. Pre-release tags
(`v1.0.0-rc.N`) ship as GitHub pre-releases; stable tags ship as latest.
Format loosely follows [Keep a Changelog](https://keepachangelog.com/).

## [Unreleased] — v0.1.0 development

### Added
- Feasibility study (`docs/feasibility.md`, Persian summary `docs/feasibility.fa.md`) covering the TUN → MASQUE path, engine choice, performance, privacy and licensing (Apache-2.0 app, MIT engine fork).
- Android app skeleton: Kotlin + Jetpack Compose, bilingual UI (FA/EN) with a minimal connect/status interface.
- `VpnService` implementation (`DevCopVpnService`) with foreground notification, kill-switch semantics and `onRevoke` handling.
- Anonymous WARP registration/enrollment client (`CloudflareApi`, HttpURLConnection + Keystore-encrypted storage), TOS gate, WG-style wire-format compatibility (SEC1/PKIX).
- Endpoint scanner screen (implementation lands with the engine).
- Apache-2.0 `LICENSE`, `NOTICE`, this changelog, CI (debug build) and tag-driven release workflow (APK + checksums → GitHub Release; pre-release vs latest from tag suffix).

### Known limitations
- The VPN tunnel engine is **not embedded yet**; this build can register but cannot connect (`docs/engine.md` describes the integration contract).
- No WARP+, split tunneling, SOCKS proxy or PattNG/v2rayNG export (explicitly deferred).
