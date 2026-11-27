# Dev.Cop App

> **Status: early development (pre-alpha).** No usable release yet. The repository is private until the app reaches a usable state; it will be published afterwards.

Unofficial Android client for **Cloudflare WARP** using **MASQUE** (CONNECT-IP, RFC 9484) — a full-device VPN over `android.net.VpnService`, written in Kotlin with Jetpack Compose.

## What v1 is

- Android app, Kotlin + Jetpack Compose
- Full-device VPN via `VpnService` (no root required)
- Cloudflare WARP over MASQUE (HTTP/3 CONNECT-IP, ECDSA P-256, TLS endpoint public-key pinning)
- WARP device registration performed **on-device** against Cloudflare's registration API (user consents to Cloudflare's Terms of Service in-app)
- **On-device endpoint scanner** (measures real MASQUE handshake latency; no PC needed)
- Minimal connect/status UI (UI polish comes later)

## What v1 is not (deferred)

- PattNG / v2rayNG config export
- Local SOCKS proxy
- Split tunneling, per-app rules, WARP+ support

## Documentation

- [Feasibility study (English)](docs/feasibility.md) — TUN → MASQUE path, engine choice, performance, privacy, licensing, risks, milestones
- [خلاصهٔ فارسی امکان‌سنجی](docs/feasibility.fa.md)

## Legal

Dev.Cop App is an **unofficial** client. It is **not affiliated with, endorsed by, or connected to Cloudflare, Inc.** “Cloudflare” and “WARP” are trademarks of Cloudflare, Inc. This client is provided as-is, without warranty of any kind, including regarding the availability or behavior of Cloudflare's WARP service.

## License

To be decided (see the feasibility study, §9 and §13). Not yet licensed for use.
