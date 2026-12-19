# Onyx Moon Apple TV Remote — Agent & Engineering Guide

## Project Identity
- **App Name:** Onyx Moon Apple TV Remote
- **Package ID:** `com.onyxmoon.appletvremote`
- **Owner:** Onyx Moon LLC (`denialpxenu/apple-tv-remote`, private)
- **Target Appliances:** Apple TV HD / Apple TV 4K (tvOS 15–18+ / 26+). Legacy Apple TV 2/3 (DMAP) is intentionally out of scope.
- **Target Client:** Android (`minSdk = 29`, `targetSdk = 35`), pure Kotlin + Jetpack Compose.

## Toolchain (WSL2 Native)
- JDK 17: `~/.local/jdk-17`
- Android SDK: `~/.local/android-sdk`
- Local build & tests:
  ```bash
  JAVA_HOME=~/.local/jdk-17 ANDROID_HOME=~/.local/android-sdk ./gradlew :protocol:test :app:testDebugUnitTest :app:assembleDebug
  ```
- Install on emulator / Pixel 9 Pro via Windows `adb.exe`:
  ```bash
  /mnt/c/Users/acolo/AppData/Local/Android/Sdk/platform-tools/adb.exe -s <SERIAL> install -r app/build/outputs/apk/debug/app-debug.apk
  ```

## Architecture
- `:protocol` (pure JVM Kotlin module): OPACK codec, HAP TLV8, SRP-6a 3072-bit Pair-Setup, X25519+Ed25519 Pair-Verify, ChaCha20-Poly1305 framing, Companion API (`_hidC`, `_hidT`, `_mcc`, `_tiStart`/`_tiC`, `_siA` Opus audio, `TVRCSessionStart`, `FetchAttentionState`, app launching), and `FakeAppleTvServer` for deterministic TCP integration tests.
- `:app` (Android Compose module): `NsdDiscoveryManager` (`_companion-link._tcp.`), Android Keystore encrypted credential persistence, `AudioRecord` + `MediaCodec` (`audio/opus`) Siri audio streamer, physical volume key binding, and full iPhone-parity Compose UI.

## Strict TDD Rule
- Write failing tests FIRST (observe RED), implement minimal code to pass (GREEN), refactor cleanly, and mutation-check critical protocol/auth guards.
- Never commit secrets, pairing credentials, or real LAN device IPs/identifiers.
