# Dev.Cop VPN

> **Status: early development (v0.1.0).** No usable release yet. The repository stays private until the **v1.0.0** tag.

Unofficial Android client for **Cloudflare WARP** using **MASQUE** (CONNECT-IP, RFC 9484) — a full-device VPN over `android.net.VpnService`, written in Kotlin with Jetpack Compose.

## What v1 is

- Android app, Kotlin + Jetpack Compose, bilingual UI (فارسی / English)
- Full-device VPN via `VpnService` (no root required)
- Cloudflare WARP over MASQUE CONNECT-IP (HTTP/2 and HTTP/3 transports, ECDSA P-256, TLS endpoint public-key pinning)
- WARP device registration performed **on-device** against Cloudflare's registration API (user consents to Cloudflare's Terms of Service in-app)
- **On-device endpoint scanner** (real MASQUE handshake measurements; no PC needed)
- Minimal connect/status UI (UI polish lands after v1.0.0)
- Zero telemetry, zero ads, zero analytics

## What v1 is not (deferred)

- PattNG / v2rayNG config export
- Local SOCKS proxy
- Split tunneling, per-app rules, WARP+ support

## Current state

- ✅ Feasibility study (see below)
- ✅ App skeleton: bilingual UI, VpnService, registration client, CI + release workflow
- 🚧 **Tunnel engine not embedded yet** — the app can create a WARP identity but cannot open the tunnel. Integration contract: [docs/engine.md](docs/engine.md)
- ⏳ Endpoint scanner (lands with the engine)

## Documentation

- [Feasibility study (English)](docs/feasibility.md) — TUN → MASQUE path, engine choice, performance, privacy, licensing, risks, milestones
- [خلاصهٔ فارسی امکان‌سنجی](docs/feasibility.fa.md)
- [Development](docs/development.md) · [Engine contract](docs/engine.md) · [Privacy policy](docs/privacy-policy.md) · [Security](SECURITY.md) · [Changelog](CHANGELOG.md)
- [MASQUE engine source](engine/README.md) — separate Go module in this repository, MIT-licensed; core seed only, not Android-ready

## Build

```bash
./gradlew :app:assembleDebug
```

See [docs/development.md](docs/development.md) for SDK requirements, signing and the release process.

## Legal

Dev.Cop VPN is an **unofficial** client. It is **not affiliated with, endorsed by, or connected to Cloudflare, Inc.** “Cloudflare” and “WARP” are trademarks of Cloudflare, Inc. Provided as-is, without warranty of any kind, including regarding the availability or behavior of Cloudflare's WARP service.

## License

**Apache-2.0** — see [LICENSE](LICENSE) and [NOTICE](NOTICE). Third-party components are listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
