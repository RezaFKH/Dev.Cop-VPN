# Dev.Cop VPN — Technical Feasibility Study

**TUN → MASQUE data path, performance, privacy & licensing**

- **Status:** Historical planning study; the Go/usque engine recommendation below has been superseded by the PattNG/Aether-based implementation path described in `development.md` and `engine.md`.
- **Date:** 2026-11-27
- **Scope:** v1 of Dev.Cop VPN — Android, Kotlin + Jetpack Compose, full-device VPN via `VpnService`, Cloudflare WARP over MASQUE (CONNECT-IP, RFC 9484), on-device endpoint scanner. UI polish comes later; a minimal connect/status interface is still required.
- **Out of scope (v1, explicit):** PattNG/v2rayNG config output, local SOCKS proxy. These are deferred, not rejected.
- **Persian summary:** see [`feasibility.fa.md`](feasibility.fa.md)

> **Architecture notice (2026-11-27):** The implementation now uses the vendored AGPL-3.0-only Aether core for identity, scanning and the Android TUN tunnel, following PattNG's integration pattern. The Go/usque recommendations and estimates below are historical and are not a description of the packaged app. No performance or device-compatibility claim is verified yet, and APK distribution is not license-cleared.

---

## 1. Executive summary

| Question | Answer |
|---|---|
| Is an Android full-device VPN to WARP-MASQUE feasible today? | **Yes.** All hard parts exist as open-source Go code (`Diniboy1123/usque`, MIT) and the VpnService→Go fd hand-off is a proven pattern (`wireguard-android`). |
| Recommended engine | **Fork & strip `usque`** (MIT) into our own engine module; expose registration, connection and scanning over gomobile to Kotlin. |
| Can we reuse sing-box instead? | Technically possible since 1.15.0 (`masque-client` endpoint), but it has **no WARP specifics** (no ECDSA endpoint pinning flow, no registration), is **GPLv3**, and is huge. Not recommended for v1. |
| Expected throughput | Roughly WARP-class: ~100–400 Mbps on modern arm64, latency overhead of +1–3 ms vs. plain WireGuard. Battery cost is real but manageable with QUIC keepalive tuning. |
| Privacy posture | **Zero first-party data collection** is achievable. All traffic transits Cloudflare; the app must disclose that prominently and stay telemetry-free by design. |
| Licensing | Embedding MIT code keeps our licensing options open (Apache-2.0 or MIT recommended). No copyleft obligations if we follow §9. |
| Biggest risks | Cloudflare's **unofficial** registration/MASQUE backend can change without notice → app breaks. Mitigated by thin adaptation layer, upstream tracking, fast patch releases. |
| Verdict | **Proceed.** Estimated effort to first public release: 4–6 weeks part-time (see §11). Minimal viable UI (connect/disconnect + status) is enough for an early pre-release. |

---

## 2. Protocol background: what "WARP MASQUE" actually is

MASQUE is a family of HTTP/3-based tunneling specs:

- **RFC 9000 / 9001 / 9002** — QUIC & its TLS 1.3 integration
- **RFC 9114** — HTTP/3
- **RFC 9297** — HTTP datagrams & the Capsule Protocol
- **RFC 9298** — CONNECT-UDP (proxying UDP flows)
- **RFC 9484** — CONNECT-IP (proxying IP packets — the WARP mode)

Cloudflare WARP's MASQUE mode is **CONNECT-IP**: the client opens a QUIC/HTTP3 session to a WARP endpoint on UDP/443 and exchanges raw IP packets as HTTP/3 datagrams (context ID 0). Critical implementation facts, verified against `usque` source (2026-11-27):

1. **Cloudflare's MASQUE server is not fully RFC 9484 compliant**, and the one viable open-source CONNECT-IP implementation (`Diniboy1123/connect-ip-go`) required **monkey-patching** to work with it. Depending on the stock RFC library will not work. ([source](https://github.com/Diniboy1123/usque))
2. **TLS is authenticated with an ECDSA P-256 client certificate** enrolled against the WARP device registration; the client **pins the endpoint's public key** (not the usual CA chain) and disables standard hostname verification because SNI (`consumer-masque.cloudflareclient.com`) does not resolve to the IP endpoint. This is intentional, and `InsecureSkipVerify` here is *not* a red flag — the pinning callback is the real verification.
3. **Registration is an undocumented, unauthenticated REST API** (`POST https://api.cloudflareclient.com/v0a4471/reg`) using the official app's `User-Agent: WARP for Android` / `CF-Client-Version: a-6.35-4471` headers, followed by a key-enrollment **PATCH** that switches the device to `secp256r1` / `masque` tunnel type. The response yields: device `id` + `access_token` (the PATCH credential), assigned interface IPv4/IPv6, and the peer endpoint (host/ports).
4. Interface addresses come **from the registration response** (`config.interface.addresses`), not from a fixed pool — they must not be hardcoded.
5. Endpoints seen in the wild: `162.159.198.x:443` (HTTP/3) — also published as HTTP/2 fallback on `.2`; the registration response itself carries the authoritative endpoint, which is why the **on-device scanner should treat the registered endpoint as default** and probe alternates from a configurable list.

### Implication

Any correct implementation must reproduce: ECDSA P-256 key handling, client-cert TLS with **public-key pinning**, HTTP/3 datagrams with the CONNECT-IP capsule handling (ADDRESS_ASSIGN / ROUTE_ADVERTISEMENT / ICMP-packet-too-big), and the registration + enrollment dance. This is far beyond a weekend project — which is why reusing `usque` is strongly favored (§3).

---

## 3. Engine options

### Option A — Embed `usque` (Go), forked and stripped ✅ recommended

**Facts (verified 2026-11-27):** `Diniboy1123/usque` — MIT license (© 2025 Diniboy1123), ~1,560 stars, actively maintained (last push 2026-07-20). Android arm64 binaries are published but officially **untested on Android**. Key dependencies: `Diniboy1123/connect-ip-go` (MIT, the patched RFC 9484 lib), `quic-go` v0.60.0 (MIT), `songgao/water` (MIT, TUN creation), `vishvananda/netlink` (Apache-2.0, Linux link config), `gvisor` (user-space net stack for the SOCKS5/HTTP proxy modes only), `wireguard-go` (MIT, already a dependency — gives us `tun.CreateTUNFromFile`).

Why it fits:
- Its `api.TunnelDevice` interface is exactly the seam we need:

  ```go
  type TunnelDevice interface {
      ReadPacket(buf []byte) (int, error)
      WritePacket(pkt []byte) error
  }
  ```
  Linux's `WaterAdapter` and the user-space-stack `NetstackAdapter` both implement it. For Android we add a **`VpnDeviceAdapter`** that reads/writes the `VpnService` TUN file descriptor directly (via `wireguard-go`'s `tun.CreateTUNFromFile(fd)` + `NewNetstackAdapter`, or a thin custom adapter). **No root, no netlink, no `water`** — `VpnService.Builder` owns addresses/routes/MTU.
- It already knows WARP: registration (`api.Register`), TOS-gated, enrollment (`api.EnrollKey`), CONNECT-IP pump loops with reconnect supervision, buffer pooling, `ReadPacketZeroCopy`, HTTP/2 fallback mode, and a Linux TUN mode we do **not** need.
- MIT ⇒ we can fork, strip (drop `cmd/`, SOCKS5/HTTP-proxy modes, gvisor, water, netlink), and keep the license compatible with any app license we choose.

Required patches of our fork:
1. Remove all `fmt.Print` / `log.Fatalf` paths from library code (`MaintainTunnel` calls `log.Fatalf` on endpoint type mismatch — unacceptable inside an app process). Convert to returned errors / callbacks.
2. Replace CLI prompts (TOS confirmation) with parameters, so Android UI owns the flow.
3. Build tags: drop `nativetun_linux.go`, gvisor-based modes; add `android` fd adapter; keep `dns_android.go` (it correctly seeds the Go resolver with Cloudflare DNS when `PreferGo: false` fails without cgo).
4. Expose a narrow gomobile surface:
   `Register(model, locale) → JSON`, `Enroll(configJSON, deviceName) → JSON`, `Connect(tunFd int, configJSON string, cb TunnelEvents) error`, `ScanEndpoints(candidates []string, perProbeTimeoutMs int, cb ...)`.
   Events via callback: `onConnect / onDisconnect(error) / onPacketStats`.
5. Keep upstream remote as a git remote; cherry-pick security fixes. Estimated fork delta: ~600–900 lines removed, ~250 added.

### Option B — sing-box / libbox (Go, GPLv3) ⚠️ viable but poor fit

- Upstream sing-box (GPL-3.0 + *"no derivative work may use the name"* clause) added a generic `masque-client` endpoint in **1.15.0** (RFC 9484). Search of the tree shows **no Cloudflare-WARP-specific code** (no ECDSA P-256 client-cert provisioning, no endpoint pubkey pinning, no registration API).
- Making WARP work would mean replicating usque's TLS profile inside sing-box's endpoint config (`tls` block) or writing an outbound — custom code either way, plus GPLv3 on the whole app (or at minimum a carefully isolated libbox), plus the no-name clause, plus a much larger attack surface and binary.
- L×Box (a third-party Android client on a sing-box fork) proves the *idea* works on Android, but not that upstream supports our exact flow today.
- Verdict: revisit only if `usque` dies and sing-box grows first-class WARP support.

### Option C — Custom Rust engine (`h3` + `quinn`) ❌ not for v1

Full control, but we'd re-derive: capsule codec, QUIC datagram handling, HTTP/3 extended CONNECT, ECDSA pinning, WARP registration. That is months of expert-time and a permanent maintenance burden for zero v1 benefit. Revisit if the Go path becomes untenable (e.g., quic-go licensing changes).

### Option D — WireGuard protocol instead of MASQUE ❌ out of scope (by owner's decision)

Mentioned only because `wireguard-go` machinery already exists in Option A. Not a substitute for MASQUE.

### Option E — Cronet (Chromium) for HTTP/3 ❌ rejected

Cronet's QUIC is not exposed with the primitives needed (raw HTTP/3 datagrams + capsule protocol + client-cert pinning against an IP endpoint). Fighting the framework costs more than reusing quic-go.

### Rejected for scope, noted for later

Xray-core: no WARP-MASQUE support. AmneziaWG: different protocol. `boringtun` (Rust): WireGuard only.

### 3.1 Fork vs. vendor vs. upstream import

| Strategy | Pros | Cons | Decision |
|---|---|---|---|
| Depend on upstream as Go module | zero maintenance | cannot patch `log.Fatalf`, cannot add fd-based device without upstream PR | ❌ |
| Separate private engine repository | independent history/releases | cross-repo CI credentials; private source blocks F-Droid source builds | ❌ |
| **Separate Go module under `engine/` in this monorepo** | atomic app+engine CI; one source checkout for F-Droid; no cross-repo credentials; keeps module boundary | app and engine releases are coordinated; maintain separate MIT notice/license | ✅ |

**Recommendation:** keep the engine source in `engine/` as its own Go module, track the upstream `usque` commit in `engine/UPSTREAM.md`, and release the app+engine together. The engine stays private while this repository is private; publish the complete source at the v1.0.0 launch for GitHub Releases and F-Droid.

---

## 4. TUN → engine data path (detailed)

### 4.1 Connection sequence (v1)

```
UI tap "Connect"
  → VpnService.prepare() (system consent dialog if needed)
  → Registration check: valid config? else auto-register (with TOS checkbox ticked)
  → Builder:
      setSession("Dev.Cop")
      addAddress(assignedIPv4, 32)           // from registration response
      addAddress(assignedIPv6, 128)          // if provided
      addRoute("0.0.0.0", 0)
      addRoute("::", 0)
      addDnsServer("1.1.1.1")
      addDnsServer("2606:4700:4700::1111")
      setMtu(1280)
      setBlocking(false)
      (later: disallowedApplications for split tunnel)
  → establish() → ParcelFileDescriptor (fd)
  → engine.Connect(fd, config):
      dup/wrap fd → wireguard tun device → NetstackAdapter (or VpnDeviceAdapter)
      cfg.KeepalivePeriod ≈ 15–25 s (tuned, see §6)
      MaintainTunnel with AlwaysReconnect=true, ReconnectDelay=2 s (exp. backoff added by us)
  → QUIC handshake (UDP/443) to endpoint (registered, or scanner-chosen)
  → HTTP/3 CONNECT-IP, capsule exchange (ADDRESS_ASSIGN/ROUTE_ADVERTISEMENT)
  → packets flow both ways; stats → callback → UI
```

### 4.2 Packet flow and copy budget

- **Outbound:** kernel routes app traffic into TUN fd → Go `Read` (no `read(2)` copies beyond the fd itself; buffers from `sync.Pool`) → `WritePacketBuffer` prepends the 1-byte datagram-context-0 varint in place (headroom trick already in usque) → QUIC datagram. Single packet per datagram, no aggregation at layer-3.
- **Inbound:** `ReadPacketZeroCopy(true)` from CONNECT-IP → `write(fd)`.
- Realistic hot-path copies: **1** (kernel↔Go), avoiding the Kotlin/JNI/Go double hop that naive fd-passing creates if you proxy through Java streams. **Never** bridge TUN through a Java `FileInputStream` in the packet path — that alone halves throughput.
- MTU **1280** end-to-end (server-advertised path MTU via capsule; 1280 is IPv6's minimum and what all four engine implementations converge on).

### 4.3 Lifecycle, revocation, and failure semantics

- **User disconnect:** UI → service stop → cancel context → pumps exit → close QUIC → `fd.close()` after engine ack → `onDestroy` clears notification. Order matters to avoid fd-in-use races.
- **System revocation** (`onRevoke()` — another VPN app grabbed the slot, or always-on toggled): treat as fatal for the session: stop engine, release fd, post "disconnected" notification. Never auto-reconnect in a fight loop; standard clients show a one-shot notification with "reconnect" action.
- **Tunnel failure with TUN kept up:** to approximate a **kill switch**, on engine loss we keep the TUN interface established (routes blackholed) until either reconnect succeeds or the user disconnects. This is strictly better than silent plain-text fallback. UX: status shows a blocked/failure state; traffic stalls rather than leaks. This protection lasts only while Android keeps the `VpnService` alive. For OS/process death or revocation, users who need a system-enforced lockdown must enable Android's **Always-on VPN** and **Block connections without VPN** for this app; the app must never claim to enforce that setting itself.
- **Always-on VPN / lockdown mode:** compatible by construction; app must not bypass TUN for its own traffic — the engine dials the **endpoint IP directly**, which Android routes *outside* the VPN by design (VpnService excludes its own UID? No — actually Android routes app traffic through the TUN too; we avoid the loop by binding the engine socket to the underlying network via `Network.bindSocket()` / engine socket binding to `ConnectivityManager.activeNetwork`. **This is the one authentic Android gotcha** — without it, MASQUE-in-VPN deadlocks.) The Go side must support "dial on underlying network": on Android use `Control` on the dialer (SO_MARK not possible without root) → instead pass a pre-bound UDP socket from Kotlin via gomobile (`ProtectedSocket`). wireguard-android solves this with `VpnService.protect(fd)` — same here: `service.protect(conn.getFileDescriptor())` before handing to Go, or build the socket in Kotlin and pass the fd. Decided in §4.4.
- **Process death:** Go runtime dies with process; service gets restarted only if always-on or start-on-boot (optional, permission-gated) — document.

### 4.4 The `protect()` socket details (do not skip)

Correct v1 approach (mirrors wireguard-android):

1. Kotlin builds the QUIC-capable UDP `DatagramSocket` itself? — No: quic-go wants control of its socket. Simpler: Go creates the UDP socket, then Kotlin calls `VpnService.protect(fd)` — but `protect` needs the fd to exist *in this process*, which it does (Go runtime is in-process via gomobile). So: Go callback `onSocketCreated(fd)` → Kotlin `service.protect(fd)` → Go proceeds with handshake. This is exactly how libbox/sing-box does `protect` (it has a `PlatformInterface.protect(fd)`).
2. Fallback: `Network.bindSocket()` from the default `Network` — acceptable, less surgical.

**Acceptance test for M1:** TCP connect to a public echo server via the tunnel while the tunnel itself is up, plus proof we selected the underlying network (e.g., `ip route get <endpoint>` semantics verified in-app by comparing local IP before/after).

---

## 5. Android platform requirements & minimal UI

### 5.1 Manifest / permissions (v1 minimal set)

| Permission | Why |
|---|---|
| `INTERNET` | registration + tunnel transport |
| `BIND_VPN_SERVICE` (on the service) | VpnService binding contract |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | tunnel runs as FGS; declare `android.property.SPECIAL_USE_FGS_SUBTYPE = "vpn"` |
| `POST_NOTIFICATIONS` | Android 13+ persistent VPN notification |
| `RECEIVE_BOOT_COMPLETED` | **optional** auto-connect; ship in v1 only if trivial, else defer |
| ~~`QUERY_ALL_PACKAGES`~~ | not needed |

Plus in the service `<intent-filter>`: `android.net.VpnService`. `minSdk 26`, `targetSdk 35+`.

### 5.2 Minimal connect/status UI (this milestone)

Compose screens, deliberately unpolished:

1. **Home:** big Connect/Disconnect button; status line: `Disconnected / Registering / Connecting / Connected @ 162.159.198.x (RTT 23 ms) / Reconnecting / Error: …`; bytes up/down; a one-line TOS checkbox + link on first run.
2. **Settings (minimal):** device name (defaults to model), locale; "Reset identity" (re-register; deletes old device via `DELETE /reg/{id}` with token — see §8); endpoint override (manual IP); auto-connect toggle (if boot permission granted); scan button (jump to §6 screen) with a simple results list.
3. **Debug/about:** app version, engine version, OSS licenses, disclaimer (unofficial; not affiliated with Cloudflare, Inc.), "no data collected" statement.

No onboarding flow, no theming work, no animations in v1 — per owner's instruction UI polish comes later.

---

## 6. On-device endpoint scanner

**Purpose:** choose a MASQUE gateway from the phone itself and verify it can carry traffic before the app reports success.

**Current design:**
- Android delegates to the Aether Rust core used by the tunnel; Kotlin does not maintain its own stale endpoint list. Aether chooses candidates and ports according to transport, IP-family availability and scan mode.
- The UI exposes `balanced`, `verified`, `thorough`, and `ironclad` modes, and IPv4, IPv6 or dual-stack scans. The result is one selected `IP:port` with its measured RTT.
- A handshake/control-plane reply alone is not treated as proof of usability. Aether's validation checks data through CONNECT-IP; `ironclad` does a real HTTP round-trip. On connect, the app uses the same Aether identity, selected peer and core.
- Manual endpoint override is an explicit single IP (port 443); otherwise the app reuses a last-known-good scanned endpoint or runs the balanced scan before connecting.
- WarpScout is an independent reference for why transport-specific pools, retries and data-plane validation matter. Its pool constants are not copied blindly; Aether owns the candidate strategy for the production transport.
- Scan is user-initiated in the scanner screen or triggered as part of an explicit Connect action. It does not run continuously in the background.

**Validation still required:** run all scan modes on actual IPv4-only/IPv6-only/dual-stack networks, confirm the best endpoint has real HTTP/data response, and measure mobile latency, battery and timeout behavior. No scanner result is considered device-verified until this test passes.

---

## 7. Performance analysis

| Dimension | Assessment |
|---|---|
| Throughput (arm64, Aether MASQUE) | **Not measured in Dev.Cop yet.** Aether's Android TUN path prefers HTTP/2 initially and alternates HTTP/2/HTTP/3 on reconnect. Measure on POCO X5 Pro and multiple networks before making throughput claims. |
| Latency | +1–3 ms vs. raw UDP; vs. WireGuard, MASQUE adds CONNECT-IP encapsulation — negligible for interactive use. |
| CPU | AES-GCM in userspace: ~0.5–1 core saturated at 250 Mbps on mid-range ARM. Battery measurable: mitigation = keepalive 15–25 s (NAT timeouts are ~30 s+), no wakelock abuse, rely on FGS. |
| Memory | Engine footprint ~30–60 MB RSS (buffer pools + QUIC state); watch for leaks across reconnects — usque historically had reconnect-pump edge cases; our fork adds a generation counter test. |
| MTU | 1280 (don't exceed; IPv6 path). Consider `InitialPacketSize` tuning after measurements. |
| Network changes | `ConnectivityManager` callback → engine `Reconnect` with backoff (1→2→4→…→30 s, ±20% jitter). |
| Multipath/IPv6 | v1 prefers IPv6 endpoint when AAAA exists and v6 works (cheaper on some networks); user override honored. |
| Metrics (local only) | handshake ms, reconnect count, bytes in/out, last error; shown in-app, **never uploaded**. |

Benchmark plan (M1/M2): iperf3 to a VPS through the tunnel, 60 s UDP+TCP, arm64 emulator + one physical device; record vs. plain WARP app baseline; publish numbers in release notes (honesty builds trust).

---

## 8. Privacy, security & policy requirements

### 8.1 Data inventory (v1)

| Data | Collected by app? | Leaves device? |
|---|---|---|
| Device identity keys (ECDSA) | generated & stored on-device | only as public key to Cloudflare during enrollment |
| Aether identity (keys, token, addresses) | on-device in Aether's mode-0600 file under private no-backup storage; not yet wrapped by Android Keystore | to Cloudflare's WARP API and MASQUE tunnel only |
| Traffic contents | processed in memory | to Cloudflare (it is the VPN exit) |
| Traffic metadata (dest IPs, DNS) | not logged | visible to Cloudflare |
| App telemetry / analytics | **none** | n/a |
| Scanner results | stored locally | no |
| Crash reports | none in v1 | n/a |

**App ships with:** no analytics SDK, no crash SDK, no ads, no account system. This is a hard product requirement and must survive code review.

### 8.2 Security requirements

- Keys & tokens: Aether currently writes its identity with Unix mode `0600` under Android private `noBackupFilesDir`; this is sandboxed and excluded from backup, but is **not Android Keystore envelope encryption**. Do not claim Keystore protection until that is implemented. Never log credentials or registration JSON.
- Tunnel TCB pinning as in usque (endpoint pubkey pin); `InsecureSkipVerify` of carrier TLS is correct **only** together with the pin callback — our fork must keep both together and document it; add a CI check that fails if pinning is disabled without an explicit `AllowInsecureTunnel` build flag (dev builds only).
- No self-signed CA injection, no custom trust stores.
- Registration headers mimic the official Android app — document in README (need for API interop, not impersonation for deception).
- "Reset identity" currently wipes the local Aether identity and cached endpoint. It does not yet revoke the remote Cloudflare registration; UI must say so clearly until remote revocation is implemented.
- Export: standard E2E TLS ⇒ Android/Play crypto self-classification is "no restricted encryption" territory (same class as browsers); GitHub distribution needs no filing; Play Console asks the standard questionnaire — answer truthfully when we publish there.

### 8.3 Required legal/UX artifacts before public release

1. **Privacy policy** (public URL, linked in-app & store listing): state app collects nothing; all traffic transits Cloudflare WARP; Cloudflare privacy policy governs; no logs; no sale of data; contact for deletion = "Reset identity".
2. **In-app TOS gate**: before first registration, explicit checkbox: *"I accept Cloudflare's Application Terms…"* (link). Registration API is ToS-gated; the app must not silently register.
3. **Disclaimer**: *"Dev.Cop VPN is an unofficial client. Not affiliated with, endorsed by, or connected to Cloudflare, Inc. 'Cloudflare' and 'WARP' are trademarks of Cloudflare, Inc."* — in-app (About), README, and store listings.
4. **Play Store (if/when used):** VPN app declaration form; Data Safety = "No data collected / No data shared" (true only with zero SDKs — verify at release); target latest API; FGS specialUse justification ("personal VPN"); privacy policy URL. **F-Droid + GitHub Releases are the lower-friction v1 channels** (no policy review gate).
5. **Fair use**: WARP free tier is best-effort; app must not claim it unblocks everything, must not automate bulk account creation (we create **one** registration per device, max), and must surface Cloudflare's capacity/TOS reality in FAQ.
6. Content rating/target audience: general; not directed at under-13 (CF ToS 13+? — Cloudflare requires TOS acceptance; market as 16+).

### 8.4 Threat model (brief)

- **Local attacker** with device backup access → secrets Keystore-encrypted, backup-excluded.
- **Network attacker on Wi-Fi** → outer QUIC is TLS 1.3 ECDSA-pinned; endpoint pin defeats MITM even by a rogue AP with a wildcard cert.
- **Cloudflare itself** → sees all metadata; inherent to WARP; disclosed (8.3.1). If user needs anonymity vs. Cloudflare, no client can fix that; say so plainly.
- **Malicious endpoint IPs in scanner list** → scanner only handshakes (no data sent pre-tunnel); poisoned list can't exfiltrate (TLS), worst case = slow client; list is embedded & signed by inclusion in repo.
- **DNS leak** → all routes via TUN incl. DNS servers; `VpnService` blocks underlying-network DNS by construction; DoH-to-1.1.1.1 inside tunnel is Cloudflare's own thing.

---

## 9. Licensing

### 9.1 Dependency license matrix (verified on GitHub, 2026-11-27)

| Component | License | Copyleft? | Our use |
|---|---|---|---|
| `Diniboy1123/usque` | **MIT** (© 2025) | No | engine fork core |
| `Diniboy1123/connect-ip-go` | **MIT** | No | RFC 9484 client (patched) |
| `quic-go/quic-go` v0.60.0 | **MIT** | No | QUIC/H3 |
| `golang.zx2c4.com/wireguard` | **MIT** | No | fd-based TUN (`tun.CreateTUNFromFile`) |
| `songgao/water`, `vishvananda/netlink` | MIT / Apache-2.0 | No | **dropped** on Android build |
| `gvisor` | Apache-2.0 | No | **dropped** (proxy modes only) |
| AndroidX / Compose / Kotlin | Apache-2.0 | No | app |
| sing-box (not chosen) | GPL-3.0 + name clause | **Yes** | avoided |

**Conclusion:** every component on the v1 critical path is permissive. We may license the app under any OSI license.

### 9.2 Recommendation

- **App: Apache-2.0** (patent grant, familiar to Android ecosystem, commercial-friendly — encourages downstream forks in every country, aligned with "همگان بتونن ازش استفاده کنن"). Alternative owner could prefer **GPLv3** to force openness of derivatives — owner's call, listed in §13.
- **Engine fork: keep MIT** + retain copyright notices; add `NOTICE` listing upstream.
- Keep `THIRD_PARTY_LICENSES.md` in repo + in-app OSS dialog (generate via Gradle plugin or manually curated).
- **Trademarks:** no "Cloudflare"/"WARP" in app name, icon, or package id (`app.devcop.…` ✓). Nominative use in text with ™ disclaimer is fine.
- **ToS acceptance** at registration (see 8.3.2) is our only hard behavioral requirement from Cloudflare's side; nothing else in the dependency tree constrains distribution.
- **Public flip of repos:** MIT/Apache require no approval; just ensure no secrets in history (fresh repos — fine).

---

## 10. Release & versioning strategy (per owner's process)

Owner-defined rule, adopted verbatim as policy:

> Production versions are versioned; tags are created in the repository; versions ready for use ship as **pre-release**; versions ready for everyday use are marked **latest**.

Operationalized:

1. **SemVer** `v<major>.<minor>.<patch>` (no leading zeros). Pre-releases: `v1.0.0-rc.1`, `v1.0.0-beta.2`.
2. **GitHub Releases** only from tags on `main`. `v*-rc.*` / `v*-beta.*` → `--prerelease`. `v*` ≥ 1.0.0 stable → marked **latest** ("Latest" badge).
3. **Repo stays private until the app is usable** (v1.0.0-rc milestone at the earliest, decision in §13). Flipping to public is one-way — GitHub forks persist — so flip deliberately at M5, not earlier.
4. **CI (GitHub Actions)** on tag push: assemble `release` with keystore from encrypted secrets → sign → upload APK(s) (`arm64-v8a`, `x86_64`) + `.sha256` + `CHANGELOG.md` section → set prerelease/latest automatically from tag suffix. Add SBOM (CycloneDX) + `go version -m` engine info in release body.
5. **CHANGELOG.md** (Keep a Changelog) maintained per release; **versionCode** = monotonic from tag (`MAJOR*10000+MINOR*100+PATCH`).
6. **F-Droid** submission after v1.0.0 (needs reproducible-ish build notes); Play Store optional later.
7. Support policy: engine security bumps → patch release within days, marked latest; API-breaking Cloudflare changes → emergency `vX.Y.Z+1` even out-of-cycle.

---

## 11. Risks & mitigations

| # | Risk | L | I | Mitigation |
|---|---|---|---|---|
| R1 | Cloudflare changes registration/MASQUE backend; app breaks for everyone | M | H | thin engine fork, upstream watch, `endpoint_pub_key` from config not hardcoded, fast hotfix pipeline, in-app "service status" link (e.g., status.cloudflare.com) |
| R2 | `usque` abandoned | L | M | MIT ⇒ we own the fork; community fork (omarc1492/usque) exists as reference |
| R3 | Battery drain complaints | M | M | keepalive tuning, scanner opt-in, on-demand reconnect mode (`AlwaysReconnect=false` exists upstream), honest FAQ |
| R4 | Kill-switch/leak on tunnel failure | L | H | blackhole-TUN-on-failure design (§4.3); leak self-test screen in debug builds |
| R5 | Trademark complaint / repo naming | L | M | no CF marks in name/icon; nominative use only; rename-ready |
| R6 | Keystore/fd handling bugs → crashes | M | M | M1 device tests incl. rotation, revoke, double-connect, airplane-mode flapping |
| R7 | WARP capacity/QoE in sanctioned or congested regions | H | M | endpoint scanner + manual endpoint entry; document that WARP is best-effort; no SLA claims |
| R8 | ToS/API ToS shifts (Cloudflare objects to unofficial clients) | L | H | minimal UA difference, we accept TOS explicitly, we can swap to official API if one appears (would *help*); worst case app pivots to config-import mode |
| R9 | Legal export/Play policy friction | L | L | GitHub APK + F-Droid primary; Play optional later |
| R10 | Scope creep (SOCKS/PattNG sneaking into v1) | M | L | this document is the cut-line; deferred list in §12 |

L = likelihood, I = impact.

---

## 12. Milestones (v1.0.0)

| Milestone | Content | Exit criteria | Est. |
|---|---|---|---|
| **M0** | Feasibility sign-off (this doc), owner decisions (§13) | signed-off doc, license picked | — |
| **M1** | Engine fork stripped + `VpnDeviceAdapter` + gomobile AAR; raw CLI-style smoke test: register → enroll → handshake → `ping 1.1.1.1` via tunnel on arm64 device | sustained 30 s iperf3 ≥ 100 Mbps on one real phone | 1–2 wk |
| **M2** | `VpnService` integration, minimal Compose UI (connect/status/stats), Keystore secret storage, TOS gate, protect() fix, kill-switch behavior | full flow on device incl. revoke & network switch | 1 wk |
| **M3** | Endpoint scanner (engine-side), settings screen, reset-identity, debug/about + OSS licenses, privacy policy page (GitHub Pages or gist) | scanner finds best endpoint ≤ 15 s; docs live | 1 wk |
| **M4** | Signing, CI release pipeline, beta pre-releases (`v1.0.0-rc.N`), internal testers, crash/leak fixes, CHANGELOG | 2 stable rc cycles | 1 wk |
| **M5** | v1.0.0 → latest; repo public; README polish; announcement (as owner sees fit); F-Droid MR | public release out | ~3 d |

**Effort statement:** 4–6 weeks of part-time effort for a careful solo dev; the long poles are M1 (Go/Android fd plumbing, protect()) and real-device soak testing. Calendar risk, not technical risk.

### Deferred explicitly (not v1, not promised)

- PattNG / v2rayNG config export; local SOCKS5; split tunneling; per-app rules; WARP+ license key input; WireGuard transport option; multi-profile; iOS. All candidates post-v1, gated on user demand.

---

## 13. Owner decisions (2026-11-27)

| # | Decision | Owner's answer |
|---|---|---|
| 1 | App license | **Apache-2.0** (engine fork stays MIT) |
| 2 | Engine source layout | **`engine/` Go module in this repository**; app and engine become public together at v1.0.0 |
| 3 | Registration model | one anonymous registration per install (default; import deferred to v2) |
| 4 | v1 languages | **Persian + English** from day one |
| 5 | Distribution v1 | **GitHub Releases + F-Droid** (no Play Store yet) |
| 6 | Public flip timing | **only at v1.0.0** (not rc pre-releases) |
| 7 | Zero telemetry | confirmed (no analytics/crash SDKs until at least v1.1) |
| 8 | Display name / application ID | **Dev.Cop VPN** / `app.devcopvpn.app` (owner-confirmed) |

Derived actions: app root license = Apache-2.0; `engine/LICENSE` = MIT; in-app language switcher (System/EN/FA); signing via GitHub Secrets; release workflow marks `v*-*` tags as pre-release and plain `v*` as latest; repository (including engine source) stays private until the v1.0.0 tag is cut. This monorepo layout supersedes the earlier separate-engine-repository choice.

---

## Appendix A — Reference implementations & prior art

- `Diniboy1123/usque` (MIT) — the engine; Android binaries published, untested on Android. [repo](https://github.com/Diniboy1123/usque)
- `Diniboy1123/connect-ip-go` (MIT) — patched RFC 9484 client. [repo](https://github.com/Diniboy1123/connect-ip-go)
- `WireGuard/wireguard-android` (Apache-2.0) — the canonical VpnService+Go pattern (`protect()`, fd hand-off, FGS). [repo](https://github.com/WireGuard/wireguard-android)
- `WireGuard/wireguard-go` (MIT) — `tun.CreateTUNFromFile` used by our adapter.
- `amnezia-vpn/amneziawg-android` (Apache-2.0) — modern fork of the above; reference for stripped Android-only Go builds. [repo](https://github.com/amnezia-vpn/amneziawg-android)
- sing-box (GPL-3.0) — generic MASQUE endpoint since 1.15.0; no WARP specifics; avoided for v1. [docs](https://sing-box.app/configuration/endpoint/masque-client/)
- `ViRb3/wgcf` (MIT) — reference for the WARP registration API semantics. [repo](https://github.com/ViRb3/wgcf)
- `Diniboy1123/usque` forks (e.g. omarc1492/usque) — useful review reference for hardening.

## Appendix B — Key constants (from upstream, for reviewers)

| Item | Value |
|---|---|
| Registration endpoint | `https://api.cloudflareclient.com/v0a4471/reg` |
| API version header | `CF-Client-Version: a-6.35-4471`, `User-Agent: WARP for Android` |
| Connect SNI | `consumer-masque.cloudflareclient.com` |
| Connect URI (CONNECT-IP target) | `https://cloudflareaccess.com` |
| Key types | registration: `curve25519`/`wireguard` → enrollment: `secp256r1`/`masque` |
| Default MTU | 1280 |
| DNS (inside tunnel & resolver) | `1.1.1.1`, `1.0.0.1`, `2606:4700:4700::1111` |

## Appendix C — Sources

- usque README, source tree (`api/`, `cmd/`, `config/`, `internal/consts.go`, `go.mod`) — GitHub, fetched 2026-11-27
- sing-box `docs/configuration/endpoint/masque-client.md`, `LICENSE` — GitHub, fetched 2026-11-27
- usque license (MIT © 2025 Diniboy1123) — fetched 2026-11-27
- RFC 9297 / 9298 / 9484 (datatracker.ietf.org)
- Cloudflare WARP registration API behavior as implemented by usque/wgcf (observed, undocumented)
