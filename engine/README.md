# Dev.Cop VPN — MASQUE engine source

> **Status: core source seed only — not an Android engine and not ready to connect or release.** This Go module lives in the `engine/` directory of the `RezaFKH/devcop-app` monorepo. The app module is under `app/`; the engine keeps its own `go.mod` and MIT license.

## Why this is in the app repository

The Android app and its native engine must be built and tested together. A single repository lets CI build the AAR from source without cross-repository credentials, and makes the complete source available to F-Droid when the repository becomes public. The source layout is still modular; the engine remains a separate Go module and keeps its MIT license.

## Source provenance

The included core is a trimmed, module-renamed base derived from `Diniboy1123/usque`; see `UPSTREAM.md` and `LICENSE`. No CLI or local proxy mode is included in this seed.

## Current gaps — do not wire into the app yet

1. Add a `tun.CreateTUNFromFile`-based adapter that duplicates and owns the `VpnService` fd safely.
2. Add an outbound socket protector callback and call it on the QUIC UDP socket **before** dialing/handshake (`VpnService.protect(fd)`). The current upstream dialer does not do this.
3. Replace blocking/log-only supervision with cancellable connect, disconnect, reconnect and stats callbacks that the Android service can observe.
4. Add the gomobile Android binding matching `docs/ANDROID_PORT.md`.
5. Implement the bounded real MASQUE endpoint handshake scanner.
6. Pass Go tests/vet/build, build the AAR from source, and test the real app on a device before claiming VPN support.

`android/README.md` and `docs/ANDROID_PORT.md` define the required lifecycle and API. They are specifications, not completed implementations.
