# Embedded MASQUE engine (M1)

The Kotlin layer talks to `app.devcop.app.engine.TunnelEngine` (see `app/src/main/kotlin/app/devcop/app/engine/TunnelEngine.kt`). The Go source lives in [`engine/`](../engine/README.md), as its own Go module within this repository. The gomobile AAR is generated from that source and is not committed.

## Repository structure decision

The app and engine use a monorepo so CI can build them together without cross-repository credentials and F-Droid can build from the full source when the repository becomes public. The engine remains modular under `engine/`, with its own `go.mod` and MIT `LICENSE`; app code stays under `app/` and remains Apache-2.0. Do not mirror the same engine source into a second repository; that would create two sources of truth.

## Android build

Install the Go version declared by `engine/go.mod`, Android SDK platform 35, and NDK `27.2.12479018`. Register the pinned gomobile tool, install it, and initialize its Android support:

```bash
cd engine
go get -tool golang.org/x/mobile/cmd/gomobile@v0.0.0-20261117202452-47699113848a
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261117202452-47699113848a
gomobile init
cd ..
./engine/scripts/build-android.sh
./gradlew :app:assembleDebug
```

The generated `app/build/generated/engine/devcop-engine.aar` is ignored by Git. App Kotlin compile tasks build it automatically if it is absent; therefore gomobile and Android SDK/NDK must be installed for a clean local app build. CI builds and tests the AAR before Kotlin compilation.

## App-facing API and socket lifecycle

The binding exposes `Start(configJSON, tunFD, endpointOverride, protector, listener)`, `Stop()`, and `ScanEndpoints(configJSON, candidatesJSON, timeoutMillis, protector, listener)`. Kotlin adapts those gomobile interfaces to app-level interfaces. Android currently tries protected HTTP/2 CONNECT-IP first, based on the owner's successful cross-network test, and automatically alternates to protected HTTP/3 after a failed connection attempt. The endpoint scanner tests HTTP/2 first and HTTP/3 with the remaining timeout.

1. Android's `VpnService` owns its `ParcelFileDescriptor` for the whole session.
2. Go duplicates the fd before wrapping it; it must not close Kotlin's original.
3. Go protects the outbound QUIC UDP socket through `VpnService.protect(fd)` **before** any handshake traffic is sent.
4. Engine `Stop()` cancels and joins packet pumps with bounded waits; only after it returns may the service close the original PFD.
5. If socket protection fails, fail closed. Never continue with an unprotected socket because it may route into its own TUN.
6. Endpoint scans use IP literals only and the same protected MASQUE handshake. When no VPN service is active, Android has no VPN route to exempt; when active, scan sockets are explicitly protected.

## Validation status

CI builds the Go core and gomobile AAR, then links the AAR into the Android debug build and runs unit tests and lint. This verifies source/build integration, not end-to-end VPN behavior. The app has **not** yet been exercised on a physical POCO X5 Pro; do not treat the VPN as device-validated or release-ready until registration, CONNECT-IP traffic, DNS/IPv6 behavior, reconnect, stop, and kill-switch behavior are tested there.
