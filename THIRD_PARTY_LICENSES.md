# Third-Party Licenses

Dev.Cop VPN itself is licensed under **Apache-2.0** (see `LICENSE`).
It builds on the following projects:

| Component | License | Use |
|---|---|---|
| Kotlin & kotlinx.coroutines | Apache-2.0 | language & coroutines |
| AndroidX (core, lifecycle, security-crypto) | Apache-2.0 | framework |
| Jetpack Compose | Apache-2.0 | UI toolkit |
| Aether (upstream commit `d58f9d568083129ce2c767c85054021eb3ee6a38`) | AGPL-3.0-only | Android MASQUE tunnel and transport-aware endpoint scanner in `third_party/aether-upstream/` |
| WarpScout (reference commit `cd585e71022beccd242e10ee97c1a870fdadafc9`) | MIT | Reference for MASQUE HTTP/2 candidate pools and transport-specific validation; no Go source or non-MASQUE scanner is included |
| MASQUE-Generator (reference commit `8709d863627e13951964a1225517f2cdf560a17c`) | MIT | Reference for official MASQUE endpoint families only; its config generators and integrations for other clients/services are not included |
| Go reference engine dependencies (`connect-ip-go`, `quic-go`, `wireguard-go`) | MIT | Retained under `engine/` for reference/tests; not packaged into the current Android app |
| jni-rs | MIT/Apache-2.0 | Rust↔JVM bridge in `engine/aether-android/` |

Full upstream license texts and notices are kept with the vendored source. The
Aether integration is not cleared for APK distribution yet: review AGPL-3.0-only
source-availability and combined-work obligations before publishing a release.
The engine fork retains upstream copyright notices as required by its licenses.
