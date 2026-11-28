# Aether upstream snapshot

Repository: https://github.com/patterniha/Aether
Commit: d58f9d568083129ce2c767c85054021eb3ee6a38
Upstream license: AGPL-3.0-only (see LICENSE).
The upstream source is vendored for the Android TUN integration. Dev.Cop changes in this snapshot add `aether/src/tun.rs`, a packet-level TUN pump; add `run_masque_tun` in `aether/src/lib.rs`; add a fail-closed socket-protector callback in `aether/src/egress.rs`; and add TUN startup/progress FFI in `aether/src/ffi.rs`. The JNI wrapper is maintained separately under `engine/aether-android/`. Retain all upstream notices.
