# Android port contract (M1)

This seed does not yet implement this contract. The app-side interface it must satisfy is `app.devcop.app.engine.TunnelEngine` in the `devcop-app` repository.

## Required exported Android API

Expose a gomobile-friendly `Engine` object with methods equivalent to:

```text
Start(configJSON string, tunFD int, endpointOverride string,
      protector Protector, listener Listener) error
Stop()
ScanEndpoints(candidatesJSON string, timeoutMillis int64, listener ScanListener) error
Version() string
```

Callbacks:

```text
Protector.Protect(fd int) bool
Listener.OnConnected(endpoint string)
Listener.OnDisconnected(errorCode string)
Listener.OnStats(bytesUp int64, bytesDown int64)
ScanListener.OnResult(endpoint string, reachable bool, rttMillis float64, errorCode string)
ScanListener.OnDone()
```

Adapt names/signatures to gomobile's supported Go types, then update the Kotlin adapter to the generated Java API. Do not assume callback interfaces are supported until an actual `gomobile bind -target=android` compile proves it.

## TUN fd lifetime

- The Android `VpnService` owns the original `ParcelFileDescriptor` for the entire engine lifetime.
- The Go adapter must duplicate the incoming fd before wrapping it; Go must not close the Java-owned original.
- `Stop()` must cancel the context, unblock/close the duplicate, and wait for packet pumps with a bounded shutdown.
- The Kotlin service closes its original PFD only after `Stop()` returns.

## Protect ordering (security-critical)

- Create the outbound UDP socket used by QUIC.
- Obtain its raw file descriptor without leaking or accidentally closing it.
- Call `Protector.Protect(fd)` before any packet or QUIC handshake is sent.
- If protection returns false, close the socket and fail closed. Never continue with an unprotected socket: it can route into its own TUN and deadlock or leak traffic.

## Failure behavior

- Do not call `log.Fatal`, `os.Exit`, or panic on user/network input.
- Surface stable short error codes to Kotlin; do not expose tokens/private keys in logs.
- Keep the TUN established when the supervisor enters a fail-closed state; only explicit user disconnect or VPN revocation may close it.
- Reconnect with bounded exponential backoff and jitter, cancellation-aware waits, and listener state transitions.

## Scanner requirements

- Only probe candidate IP literals supplied by the app; never resolve arbitrary hostnames.
- Enforce at most 24 unique candidates and a per-probe timeout no greater than the app's requested limit.
- Measure an actual MASQUE/CONNECT-IP handshake, not ICMP ping or TCP reachability.
- Cap concurrency, close every socket/transport, and call `OnDone()` exactly once even on cancellation.

## Build gate before app integration

1. `go test ./...` and `go vet ./...` pass.
2. `gomobile bind -target=android -androidapi=26` builds an AAR from source.
3. A small Android instrumentation sample proves fd duplication, `protect()` ordering, Start/Stop and callback delivery.
4. The app consumes the AAR from source/build tooling (not a manually committed opaque binary), with license notices preserved.
