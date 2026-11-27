# Dev.Cop MASQUE Engine — handoff seed

> **Status: source seed only — not an Android engine and not safe to integrate/release yet.** This directory is prepared to bootstrap the private `RezaFKH/devcop-masque-engine` repository. It is a trimmed, module-renamed base derived from `Diniboy1123/usque`; it does not contain the Android TUN-fd adapter or the socket-protector integration required by the app.

## Uploading this seed to the private repository

1. Open the private `RezaFKH/devcop-masque-engine` repository on GitHub.
2. If it is empty, choose **Add file → Upload files**.
3. Upload the *contents* of this `engine-handoff/` directory into the repository root (so `go.mod` and `api/` appear at the root; do not create an extra `engine-handoff/` nesting level).
4. Commit the bootstrap as `chore: import MASQUE engine core seed` on the repository's default branch.
5. Keep the repository private. Do not tag a release or connect this seed to the app yet.

If GitHub's browser uploader is inconvenient, download the bundle from the app workspace, extract it locally, then use Git to add and push the extracted contents to the engine repository. Never upload credentials or signing keys.

## What's included

- `api/masque.go`, `api/tunnel.go`: upstream MASQUE CONNECT-IP transport and packet-pump baseline, with CLI hooks removed and fatal logging changed to non-fatal log-and-return behavior.
- `internal/`: only the shared constants and helpers needed by the included API core.
- `go.mod`, `go.sum`: upstream dependency versions, with this project's module path.
- `LICENSE`, `NOTICE.md`, `UPSTREAM.md`: license and provenance.
- `.github/workflows/ci.yml`: source build/test gate for the seed.
- `docs/ANDROID_PORT.md`: concrete tasks to turn the source seed into an Android engine.

## Blocking work before this can connect

1. Add a `tun.CreateTUNFromFile`-based adapter that duplicates and owns the `VpnService` fd safely.
2. Add an outbound socket protector callback and call it on the QUIC UDP socket **before** dialing/handshake (`VpnService.protect(fd)`). The current upstream dialer does not do this.
3. Replace blocking/log-only tunnel supervision with context-cancellable connect, disconnect, reconnect and stats callbacks that the Android service can observe.
4. Add the gomobile Android binding and Kotlin adapter matching `docs/ANDROID_PORT.md`.
5. Implement a bounded real MASQUE endpoint handshake scanner.
6. Run Go tests, Android AAR build, app CI, then test on the owner's POCO X5 Pro. Do not publish an AAR or claim VPN support before these gates pass.

The folder deliberately does **not** claim those items are implemented. Uploading it initializes the private source repository; it does not make the app tunnel functional.
