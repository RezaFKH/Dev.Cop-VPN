# Development guide

## Layout

- `app/` — Android application (Kotlin + Jetpack Compose; application ID `app.devcopvpn.app`)
- `engine/aether-android/` — JNI bridge for the Aether Rust core
- `third_party/aether-upstream/` — pinned Aether source snapshot (AGPL-3.0-only); see `UPSTREAM.md`
- `engine/` — retained Go reference/legacy implementation and its tests; it is no longer packaged as the Android tunnel engine
- `docs/` — design, privacy, licensing and development notes
- `.github/workflows/` — CI, Aether native build and release workflows

## Prerequisites

- JDK 17, Android SDK platform 35 and Gradle via the committed wrapper.
- Rust stable with the `aarch64-linux-android` target, `cargo-ndk`, CMake/Ninja and Android NDK 27.2.12479018 for the native Aether library.
- Go 1.26.3 only when running the legacy/reference engine checks (`cd engine && go test ./...`).

Aether is AGPL-3.0-only. Keep its source and notices with the integration. APK redistribution remains subject to a separate source-availability and combined-work license review; the fact that the build succeeds is not approval to publish it.

## Build

```bash
./gradlew :app:assembleDebug -PincludeAetherNative=true
./gradlew :app:testDebugUnitTest -PincludeAetherNative=true
./gradlew :app:lintDebug -PincludeAetherNative=true
```

The native build defaults on and targets `arm64-v8a`; pass `-PincludeAetherNative=false` only for source/UI work that does not need the VPN core. Such an APK will report the native engine as unavailable and is not a usable VPN build. The JNI library is built from the vendored source; generated `.so` files are not committed.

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
./gradlew :app:assembleRelease -PincludeAetherNative=true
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
