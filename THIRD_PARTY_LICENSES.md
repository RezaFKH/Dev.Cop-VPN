# Third-Party Licenses

Dev.Cop App itself is licensed under **Apache-2.0** (see `LICENSE`).
It builds on the following projects:

| Component | License | Use |
|---|---|---|
| Kotlin & kotlinx.coroutines | Apache-2.0 | language & coroutines |
| AndroidX (core, lifecycle, security-crypto) | Apache-2.0 | framework |
| Jetpack Compose | Apache-2.0 | UI toolkit |
| usque (planned engine base) | MIT | MASQUE/CONNECT-IP tunnel, WARP registration (fork: `RezaFKH/devcop-masque-engine`) |
| connect-ip-go | MIT | RFC 9484 client (patched for Cloudflare) |
| quic-go | MIT | QUIC & HTTP/3 |
| wireguard-go | MIT | IP TUN handling (`tun.CreateTUNFromFile`) |

Full texts are kept in the upstream projects; the engine fork retains their
copyright notices as required by the MIT license.
