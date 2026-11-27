# Embedding the MASQUE engine (M1)

The Kotlin layer talks to `app.devcop.app.engine.TunnelEngine` (see `app/src/main/kotlin/app/devcop/app/engine/TunnelEngine.kt`). The Go source seed is in [`engine/`](../engine/README.md), as its own Go module within this repository. It is **not yet Android-ready**; `EngineFactory.create()` still returns an unavailable implementation and the UI reports `engine_not_embedded`.

## Repository structure decision

The app and engine use a monorepo so CI can build them together without cross-repository credentials and F-Droid can build from the full source when the repository becomes public. The engine remains modular under `engine/`, with its own `go.mod` and MIT `LICENSE`; app code stays under `app/` and remains Apache-2.0. Do not mirror the same engine source into a second repository; that would create two sources of truth.

## Required app-facing engine API

The eventual gomobile binding should expose methods equivalent to:

```text
Start(configJSON string, tunFD int, endpointOverride string,
      protector Protector, listener Listener) error
Stop()
ScanEndpoints(candidatesJSON string, timeoutMillis int64, listener ScanListener) error
Version() string
```

Use only types supported by `gomobile bind`, verify the generated Java API, and then implement the Kotlin adapter. The exact design and acceptance checklist are in [`engine/docs/ANDROID_PORT.md`](../engine/docs/ANDROID_PORT.md).

## TUN fd and protector lifecycle

1. Android's `VpnService` owns its `ParcelFileDescriptor` for the whole session.
2. Go duplicates the fd before wrapping it; it must not close Kotlin's original.
3. Go protects the outbound QUIC UDP socket through `VpnService.protect(fd)` **before** any handshake traffic is sent.
4. Engine `Stop()` cancels and joins packet pumps with bounded waits; only after it returns may the service close the original PFD.
5. If socket protection fails, fail closed. Never continue with an unprotected socket because it may route into its own TUN.

## Build status

The root CI currently verifies the trimmed Go core source in `engine/` (`go test`, `go vet`, `go build`) separately from the Android app checks. There is no AAR build yet. Before app integration, implement the TUN adapter, `protect()` hook, lifecycle callbacks/stats, Android binding, and scanner; then build and test the AAR from source and run physical-device tests on the POCO X5 Pro.
