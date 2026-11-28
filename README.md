# Dev.Cop VPN

> **Status: early development (v0.1.0).** No usable release yet. The repository stays private until the **v1.0.0** tag.

Unofficial Android client for **Cloudflare WARP** using **MASQUE** (CONNECT-IP, RFC 9484) — a full-device VPN over `android.net.VpnService`, written in Kotlin with Jetpack Compose.

## What v1 is

- Android app, Kotlin + Jetpack Compose, bilingual UI (فارسی / English)
- Full-device VPN via `VpnService` (no root required)
- Cloudflare WARP over Aether MASQUE CONNECT-IP through Android `VpnService` (HTTP/2, arm64)
- WARP identity provisioning performed on-device by Aether after the user accepts Cloudflare's Terms of Service
- **On-device Aether endpoint scanner** with transport-specific candidate pools, selectable scan quality, IPv4/IPv6 support, and data-plane validation
- Minimal connect/status UI (UI polish lands after v1.0.0)
- Zero telemetry, zero ads, zero analytics

## What v1 is not (deferred)

- PattNG / v2rayNG config export
- Local SOCKS proxy
- Split tunneling, per-app rules, WARP+ support

## Current state

- ✅ Feasibility study (see below)
- ✅ App shell: bilingual UI, VpnService, on-device Aether identity provisioning, CI + release workflow
- ✅ Android service, native Aether identity/scanner bridge, and TUN tunnel lifecycle are wired together in source
- 🚧 **Not device-verified in this environment** — Rust/Android toolchains are absent here. The app now builds the arm64 Aether library by default; run CI and retest on POCO X5 Pro before treating it as release-ready.
- ⚠️ Aether is AGPL-3.0-only. APK redistribution is not cleared; see the license and integration notes before publishing.

## Documentation

- [Feasibility study (English)](docs/feasibility.md) — TUN → MASQUE path, engine choice, performance, privacy, licensing, risks, milestones
- [خلاصهٔ فارسی امکان‌سنجی](docs/feasibility.fa.md)
- [Android engine & scanner](docs/engine.md) · [Development](docs/development.md) · [Privacy policy](docs/privacy-policy.md) · [Security](SECURITY.md) · [Changelog](CHANGELOG.md)
- [Aether integration notes (فارسی)](docs/aether-android-integration.fa.md)
- [Aether source](third_party/aether-upstream/UPSTREAM.md) — AGPL-3.0-only vendored native MASQUE core · [Go reference engine](engine/README.md) — retained source, not packaged in the app

## Build

```bash
./gradlew :app:assembleDebug -PincludeAetherNative=true
```

See [docs/development.md](docs/development.md) for SDK requirements, signing and the release process.

## Legal

Dev.Cop VPN is an **unofficial** client. It is **not affiliated with, endorsed by, or connected to Cloudflare, Inc.** “Cloudflare” and “WARP” are trademarks of Cloudflare, Inc. Provided as-is, without warranty of any kind, including regarding the availability or behavior of Cloudflare's WARP service.

## License

**Apache-2.0** — see [LICENSE](LICENSE) and [NOTICE](NOTICE). Third-party components are listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
