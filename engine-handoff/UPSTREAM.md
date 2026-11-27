# Upstream provenance

This seed is based on the following MIT-licensed upstream source snapshot:

- Project: [`Diniboy1123/usque`](https://github.com/Diniboy1123/usque)
- Commit: `6aa03fc97d12848dce34eedbd187fb1077b5d1ea`
- License: MIT (see `LICENSE`)

Included core files originated from upstream `api/tunnel.go`, `api/masque.go`, `internal/consts.go`, and `internal/utils.go`. The module path was changed to `github.com/RezaFKH/devcop-masque-engine`; in `api/tunnel.go`, the subprocess hooks and the `water` CLI TUN adapter were removed, and invalid endpoint type handling was changed from process-fatal logging to a non-fatal log-and-return path (the function still has no error callback).

This repository seed must retain upstream copyright and license notices. Dependency licenses must also be included in the eventual engine repository and release bundle. See `NOTICE.md`.
