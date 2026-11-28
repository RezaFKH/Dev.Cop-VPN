# Android tunnel engine

The Android app now uses the Aether Rust core through `engine/aether-android/` JNI. The Go implementation under `engine/` is retained as reference/legacy source and is not packaged into the app. The Aether source is pinned under `third_party/aether-upstream/` and licensed AGPL-3.0-only.

## Runtime path

1. Aether identity provisioning and persistence run through its native API. Identity TOML is stored under Android's private `noBackupFilesDir`; the upstream writer sets Unix permissions to `0600`. The app never places private keys, access tokens, or registration JSON in logs, intents, or diagnostics.
2. The Aether scanner is the same Rust implementation used by the tunnel core. It selects transport-aware candidates and supports balanced, verified, thorough and ironclad checks, with IPv4, IPv6 or dual-stack scanning.
3. Before a tunnel starts, Kotlin opens the Android `VpnService` TUN and registers the socket-protection callback. The native core duplicates the TUN descriptor and fails closed if `VpnService.protect(fd)` rejects an outbound socket.
4. The foreground VPN service installs the full-route TUN and required `VpnService.protect` socket callback before probing, so probe sockets are exempt while device traffic remains fail-closed. It verifies a cached peer before reuse or scans for one, then passes the selected `ip:port` to the TUN-aware MASQUE entry point. Aether rescans after HTTP/2 and HTTP/3 failures (manual overrides stay sticky). The service retains the original `ParcelFileDescriptor` until native stop has completed.
5. Aether packet counters are polled through the job bridge and shown in the UI. If the engine fails after the full-route TUN is established, the service keeps routes in place without a packet pump; traffic remains blocked instead of falling back to the physical network.

## Android build

The app build includes the native library by default for `arm64-v8a`:

```bash
./gradlew :app:assembleDebug -PincludeAetherNative=true
```

See [`development.md`](development.md) for SDK, NDK and Rust prerequisites. Generated `.so` artifacts are not committed. The retained Go reference engine can still be verified separately with `cd engine && go test ./...`.

## Reference-informed scanner and key flow

The side drawer exposes a MASQUE key screen and an Endpoint Scanner. Key acquisition uses the native Aether provisioning API and stores the resulting identity in the app-private no-backup directory, matching PattNG's `--register masque` registration step without importing PattNG's app code or calling a third-party key broker.

The scanner remains in Aether Rust. It uses Aether's native MASQUE ranges and port list; the HTTP/2 path additionally tests WarpScout/MASQUE-Generator's official Cloudflare edge ranges (`162.159.198.0/24`, `162.159.199.0/24`, `2606:4700:103::/48`, `2606:4700:104::/48`) across MASQUE ports and validates the CONNECT-IP data plane. The UI selects HTTP/2, HTTP/3, or automatic HTTP/3-then-HTTP/2 fallback, IP family, and scan thoroughness. No WireGuard, non-MASQUE service scanning, or other-client config generator was brought in.

## Validation status

The JNI and Kotlin integration has not been compiled in this workspace because Rust, Java and Android SDK/NDK are unavailable here. CI and a device test are required before calling it verified. In particular, retest on the POCO X5 Pro: registration, scan result, H2/H3 service connection, DNS, IPv4/IPv6, network changes, screen-off, stop/revoke, and kill-switch behavior. AGPL obligations must be reviewed before distributing an APK.
