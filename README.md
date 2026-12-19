# Onyx Moon Apple TV Remote (Android)

Native Android (Kotlin + Jetpack Compose) Apple TV remote control over Wi-Fi for Apple TV HD / 4K (tvOS 15–18+ / 26+).

## Features
- **Wi-Fi Discovery & Device Dropdown:** Automatic mDNS/NSD discovery (`_companion-link._tcp.`) with stable device ID tracking (`rpHA`), paired/unpaired badges, manual IP entry, and instant switching between multiple Apple TVs.
- **4-Digit PIN Authentication & Keystore Persistence:** Full HAP Pair-Setup (SRP-6a 3072-bit) + Pair-Verify (X25519 + Ed25519 + ChaCha20-Poly1305) with credentials encrypted via Android Keystore (AES-256-GCM).
- **Full iOS Remote Parity:**
  - Switchable Touch Surface (`_hidT` swipe/tap/hold) and Clickpad D-Pad (`_hidC` Up/Down/Left/Right/Select)
  - Back / Menu (tap = Back, hold = Home Screen)
  - TV / Control Center (tap = TV/Home, double-tap = App Switcher, hold = Control Center)
  - Play / Pause, Skip -10s / +10s, Mute, Volume +/-, plus Android hardware volume rocker mapping
  - Power toggle (Wake / Sleep + `FetchAttentionState`)
  - Captions (CC) toggle, Launchable Apps picker, and expandable Live TV controls (Guide, Channel +/-, Page +/-)
  - **Android Keyboard (Companion RTI):** Sends text and clears fields via Apple `RTIKeyedArchiver` binary plists (`_tiStart` / `_tiC`)
  - **Siri Push-to-Talk Audio Streaming (`_siA`):** Captures 16 kHz mono mic PCM via `AudioRecord`, encodes 20 ms Opus frames via Android `MediaCodec` (`audio/opus`), and streams `_siA` OPACK packets with live RMS level feedback while held. *(Note: tvOS Siri voice transcription may also require Apple ID/iCloud Siri authorization on the Apple TV; see `docs/PROTOCOL_SPEC.md`.)*

## Build & Test
```bash
JAVA_HOME=~/.local/jdk-17 ANDROID_HOME=~/.local/android-sdk ./gradlew :protocol:test :app:testDebugUnitTest :app:assembleDebug
```

## Install on Pixel 9 Pro / Emulator
```bash
/mnt/c/Users/acolo/AppData/Local/Android/Sdk/platform-tools/adb.exe -s <SERIAL> install -r app/build/outputs/apk/debug/app-debug.apk
```
