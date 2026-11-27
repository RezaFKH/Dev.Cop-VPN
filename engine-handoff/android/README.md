# Android binding package — pending implementation

The gomobile package belongs here. There is intentionally no `.go` binding file yet: an empty or fake implementation would compile while falsely implying that the tunnel works.

Implement and test the Java-visible API described in `../docs/ANDROID_PORT.md` here. Required components:

- Android-only `tun.Device` adapter around a duplicated `VpnService` fd.
- Protector callback invoked on the actual QUIC UDP socket before handshake.
- Cancellable engine lifecycle and callbacks.
- Bounded MASQUE endpoint scanner.

After implementation, add a source build script that creates `devcop-engine.aar` for the app's supported Android ABIs. Do not commit opaque generated `.aar` or `.so` artifacts; build them from source in CI and preserve dependency notices.
