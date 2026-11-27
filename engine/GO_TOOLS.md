# Engine build tools

- Go: version in `go.mod` (currently 1.26.3).
- Android SDK platform 35 and NDK `27.2.12479018` for gomobile.
- `gomobile`: pinned upstream `golang.org/x/mobile` snapshot `47699113848a04683c3cfbb7d60fec5e30bff5f1` (pseudo-version `v0.0.0-20261117202452-47699113848a`).

Install the pinned tool and initialize its Android support:

```bash
go get -tool golang.org/x/mobile/cmd/gomobile@v0.0.0-20261117202452-47699113848a
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261117202452-47699113848a
gomobile init
./engine/scripts/build-android.sh
```

The generated AAR is written under `app/build/generated/engine/` and is ignored by Git. It is a build output, not a source-of-truth binary. The Android binding must pass the CI AAR build before Kotlin links it.
