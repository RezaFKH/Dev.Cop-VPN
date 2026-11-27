# Embedding the MASQUE engine (M1)

The Kotlin layer talks to a single interface: `app.devcop.app.engine.TunnelEngine`. A trimmed upstream core seed and Android port checklist for the separate private engine repository are staged in [`engine-handoff/`](../engine-handoff/README.md); this seed is not yet Android-ready.
(see `app/src/main/kotlin/app/devcop/app/engine/TunnelEngine.kt`). Until the AAR is
linked, `EngineFactory.create()` returns an "unavailable" implementation and the UI
honestly reports `engine_not_embedded`.

## Engine source

`RezaFKH/devcop-masque-engine` (private; flips public with the app) — a fork of
[`Diniboy1123/usque`](https://github.com/Diniboy1123/usque) (MIT) stripped of the
CLI, the SOCKS5/HTTP-proxy modes and Linux-specific TUN creation.

Planned module layout:

```
devcop-masque-engine/
├── api/            # registration + enrollment (cleaned of fmt/log.Fatal)
├── tunnel/         # MaintainTunnel with Terror/callback events instead of log.*
├── android/        # VpnDeviceAdapter (read/write VpnService fd), gomobile export
├── go.mod
└── README.md       # build instructions
```

## Build steps (once the repo exists)

```bash
gomobile bind -target=android -androidapi=26 \
  -ldflags="-s -w" \
  -o devcop-engine.aar ./android
```

## Contract expected by the app

The AAR exposes a Go struct implementing roughly:

```
Start(configJSON, tunFd, endpointOverride string, protector (fn(fd) bool), listener) error
Stop()
ScanEndpoints(candidatesJSON string, perProbeTimeoutMs int64, listener) error
Version() string
```

Mapping to `TunnelEngine` is a thin Kotlin adapter (`GoTunnelEngine.kt`) that:

1. creates the `EngineListener` → forwards to `TunnelController`,
2. passes `pfd.fd` (the VpnService TUN) **by value** — do not `detachFd()`; the
   Kotlin side keeps the `ParcelFileDescriptor` alive for the tunnel lifetime and
   closes it in `stopTunnel()`,
3. guarantees Go dups the fd before reading (wireguard-go `tun.CreateTUNFromFile`
   handles this on Android),
4. wires `protector` to `VpnService.protect(fd)` — the Go side calls it on its
   outbound UDP socket **before** the QUIC handshake, otherwise tunnel traffic
   loops back into the TUN and deadlocks.

## Keeping fd ownership sane

- Kotlin holds `ParcelFileDescriptor` for the tunnel lifetime (field of the
  service), preventing GC-triggered close while Go still reads/writes.
- Engine `Stop()` cancels the context and waits (bounded) for pump goroutines
  before returning; only then does the service close the pfd.
- `onRevoke()` must be treated as fatal for the session; never auto-reconnect
  against the user's system.

## Required engine-side patches vs. upstream usque

1. Remove/replace `fmt.Print` & `log.Fatalf` in library paths; surface errors.
2. Drop `cmd/`, `nativetun_*`, proxy modes, gvisor, water, netlink from the
   Android build (build tags).
3. Add fd-based `TunnelDevice` (or reuse `wireguard-go/tun.CreateTUNFromFile` +
   `NetstackAdapter`).
4. Keep the `dns_android.go` resolver shim (Go resolver without cgo).
5. Exponential backoff with jitter for reconnects; wire events to the listener
   (`onConnect`/`onDisconnect`/`onStats`).
