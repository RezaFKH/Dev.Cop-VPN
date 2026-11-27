# Development guide

## Layout

- `app/` — Android application (Kotlin + Jetpack Compose; application ID `app.devcopvpn.app`)
- `engine/` — Go MASQUE core, its own `go.mod` and MIT license; Android port is still pending
- `docs/` — feasibility study (EN/FA), engine integration contract, privacy policy
- `fastlane/` — store metadata used by F-Droid later
- `.github/workflows/` — `ci.yml` (debug build, unit tests and lint on every push) and `release.yml` (tag → signed release)

## Prerequisites

- Android Studio (latest stable) **or** command line: JDK 17, Android SDK (platform 35, build-tools 35), Gradle via the committed wrapper (`./gradlew`).
- The app alone needs JDK 17 and Android SDK. To work on `engine/`, install the Go version pinned by `engine/go.mod` (currently Go 1.26.3); the Android gomobile/NDK build steps will be documented once the binding exists. See `docs/engine.md`.

## Build

```bash
./gradlew :app:assembleDebug   # debug APK → app/build/outputs/apk/debug/
./gradlew :app:assembleRelease # release APK (unsigned unless signing env vars are set)
```

## Local signing (release builds)

Create a keystore **outside** the repo (it is git-ignored):

```bash
keytool -genkeypair -v -keystore ~/devcop-release.jks -alias devcop \
  -keyalg RSA -keysize 2048 -validity 10000
```

Then:

```bash
export SIGNING_KEYSTORE_PATH=~/devcop-release.jks
export SIGNING_KEYSTORE_PASSWORD=…
export SIGNING_KEY_ALIAS=devcop
export SIGNING_KEY_PASSWORD=…
./gradlew :app:assembleRelease
```

## CI secrets for `release.yml`

| Secret | Content |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 devcop-release.jks` |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | `devcop` |
| `KEY_PASSWORD` | key password |

Releases are produced **only from tags** pushed to `main` (`vX.Y.Z` → latest,
`vX.Y.Z-rc.N` → pre-release). Version name/code are injected from the tag in CI;
local builds stay at `0.1.0 (1)`.

## Versioning & releases (owner policy)

SemVer tags; pre-releases marked on GitHub as **pre-release**; plain `vX.Y.Z`
marked **latest**. The repository flips public at the v1.0.0 tag.
