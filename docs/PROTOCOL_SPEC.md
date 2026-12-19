# Apple TV Companion Link Protocol Specification (tvOS 15–18+ / 26+)

Reverse-engineered wire specification for controlling modern Apple TV appliances over Wi-Fi from Android, matching every iOS Control Center Apple TV Remote capability.

## 1. Discovery (mDNS / Bonjour)
- Service type: `_companion-link._tcp.`
- Stable device identity: prefer TXT `rpHA` / `rpMac` / `rpBA` + service instance name rather than transient MAC addresses (tvOS 18+ may rotate MACs).
- Multicast on Android requires `CHANGE_WIFI_MULTICAST_STATE` and an active `WifiManager.MulticastLock` during scanning.

## 2. Wire Framing & Encryption
Every TCP frame has a 4-byte header:
- Byte 0: `frameType` (`0x03=PS_Start`, `0x04=PS_Next`, `0x05=PV_Start`, `0x06=PV_Next`, `0x07=U_OPACK`, `0x08=E_OPACK`, `0x09=P_OPACK`).
- Bytes 1..3: 24-bit big-endian payload length (including the 16-byte Poly1305 auth tag when encrypted).
- Post-Pair-Verify encryption: ChaCha20-Poly1305 with 12-byte little-endian counter nonces (`0, 1, 2, ...`, independent send/receive counters), 4-byte frame header passed as AAD, and HKDF-SHA512 keys derived from X25519 shared secret (`salt=""`, `outInfo="ClientEncrypt-main"`, `inInfo="ServerEncrypt-main"`).

## 3. Authentication (HAP Pair-Setup & Pair-Verify)
### Pair-Setup (4-digit PIN on Apple TV screen)
1. **M1 (`PS_Start`):** OPACK `{"_pd": TLV8(Method=0x00, SeqNo=0x01), "_pwTy": 1}` -> Apple TV displays 4-digit PIN and returns **M2 (`PS_Next`)** with TLV8 `Salt` + `PublicKey` (`B`).
2. **M3 (`PS_Next`):** Client computes SRP-6a (RFC 5054 3072-bit prime `N`, `g=5`, SHA-512, username `"Pair-Setup"`, password `"<4-digit PIN>"`) -> sends TLV8 `SeqNo=0x03`, `PublicKey` (`A`), `Proof` (`M1`). Apple TV verifies and replies **M4 (`PS_Next`)** with `Proof` (`M2`), which client verifies.
3. **M5 (`PS_Next`):** Client derives `iOSDeviceX = HKDF-SHA512("Pair-Setup-Controller-Sign-Salt", "Pair-Setup-Controller-Sign-Info", K)` and `sessionKey = HKDF-SHA512("Pair-Setup-Encrypt-Salt", "Pair-Setup-Encrypt-Info", K)`, signs `iOSDeviceX || clientId || clientEd25519Pub` with `clientEd25519Priv`, encrypts TLV8 `{Identifier, PublicKey, Signature, Name(OPACK {"name": displayName})}` with ChaCha20-Poly1305 (nonce `0x00000000 || "PS-Msg05"`), and sends `SeqNo=0x05, EncryptedData`.
4. **M6 (`PS_Next`):** Client decrypts `EncryptedData` (nonce `0x00000000 || "PS-Msg06"`), verifies Apple TV's Ed25519 signature over `accessoryX || atvId || atvLtpk`, and persists `{atvLtpk, clientLtsk, atvId, clientId}` in Android Keystore-backed storage.

### Pair-Verify (Fast Encrypted Reconnect)
1. **M1 (`PV_Start`):** Ephemeral X25519 `clientEphPub`, OPACK `{"_pd": TLV8(SeqNo=0x01, PublicKey=clientEphPub), "_auTy": 4}` -> Apple TV replies **M2 (`PV_Next`)** with `atvEphPub` + `EncryptedData`.
2. **M2 verify & M3 (`PV_Next`):** Compute X25519 shared secret -> `sessionKey = HKDF-SHA512("Pair-Verify-Encrypt-Salt", "Pair-Verify-Encrypt-Info", shared)` -> decrypt M2 (nonce `0x00000000 || "PV-Msg02"`) -> verify `atvId` and Ed25519 signature over `atvEphPub || atvId || clientEphPub` -> sign `clientEphPub || clientId || atvEphPub` -> encrypt (nonce `0x00000000 || "PV-Msg03"`) -> send M3 -> receive M4 -> enable transport encryption.

## 4. Session Bring-Up Sequence (`E_OPACK`)
1. `_systemInfo` (Request `_t=2`): device metadata + stable `_i` / `_idsID` / `_pubID`.
2. `_touchStart` (Request `_t=2`): `{"_height": 1000.0, "_width": 1000.0, "_tFl": 0}`.
3. `_sessionStart` (Request `_t=2`): `{"_srvT": "com.apple.tvremoteservices", "_sid": localSid}` -> combines `(remoteSid << 32) | localSid`.
4. `TVRCSessionStart` (Request `_t=2`): `{"ProtocolVersionKey": "1.2"}` (required on tvOS 18.4+ / 26+ for `FetchAttentionState`).
5. `_tiStart` (Request `_t=2`): `{}` (subscribes to Remote Text Input keyboard focus/state).
6. `_interest` (Event `_t=1`): `{"_regEvents": ["_iMC"]}` (media control events).

## 5. Complete Button, Touch, Media, Keyboard & Siri Opcode Map
- **HID Buttons (`_hidC`, `_t=2`, `_c={"_hBtS": 1|2, "_hidC": code}`):**
  - `1` Up, `2` Down, `3` Left, `4` Right
  - `5` Menu/Back (tap = Back, hold = Home Screen)
  - `6` Select (tap = Click, hold = Context Menu)
  - `7` Home / TV (tap = TV/Home, double-tap = App Switcher, hold = Control Center)
  - `8` Volume Up, `9` Volume Down
  - `10` Siri (hold to stream voice)
  - `11` Screensaver, `12` Sleep, `13` Wake
  - `14` Play/Pause
  - `15` Channel Up, `16` Channel Down, `17` Guide, `18` Page Up, `19` Page Down
- **Touch Surface (`_hidT`, `_t=1`, `_c={"_ns": nanos, "_tFg": 1, "_cx": 0..1000, "_cy": 0..1000, "_tPh": phase}`):**
  - `phase`: `1=Press`, `3=Hold/Move`, `4=Release`, `5=Click`.
- **Media Control (`_mcc`, `_t=2`, `_c={"_mcc": code, ...}`):**
  - `1` Play, `2` Pause, `3` NextTrack, `4` PreviousTrack
  - `5` GetVolume, `6` SetVolume (`_vol`), `7` SkipBy (`_skpS`: `-10.0` / `+10.0`)
  - `8` FastForwardBegin, `9` FastForwardEnd, `10` RewindBegin, `11` RewindEnd
  - `12` GetCaptionSettings, `13` SetCaptionSettings
- **Android Keyboard / RTI (`_tiStart`, `_tiStarted`, `_tiStopped`, `_tiC`, `_tiStop`):**
  - `_tiD` carries an Apple binary plist (`RTIKeyedArchiver`) with `sessionUUID` and `documentState.docSt.contextBeforeInput`.
  - `_tiC` (`_t=1`, `_c={"_tiV": 1, "_tiD": bplist}`) sends `RTITextOperations` (`TIKeyboardOutput.insertionText` for typing or `textToAssert=""` for clear).
- **Siri Voice Audio Streaming (`_siA`, `_t=1`):**
  - Hold Siri -> `_hidC(10, down=1)` -> stream `_siA` OPACK events (`_c={3: opusBytes, 4: rmsFloat, 5: [{1: frameLen, 2: byteOffset}, ...]}` with 20ms mono Opus frames from Android `AudioRecord` + `MediaCodec audio/opus`) -> release -> `_hidC(10, down=2)`.
  - Note: Real-world tvOS Siri voice transcription may also enforce Apple ID/iCloud Siri authorization on the Apple TV side (tracked in `pyatv#2875`); UI opens and receives live audio packets, and Android Keyboard remains available for instant text search.
- **Power & Apps:**
  - `FetchAttentionState` (`1=Asleep`, `2=Screensaver`, `3=Awake`, `4=Idle`)
  - `FetchLaunchableApplicationsEvent` & `_launchApp` (`_bundleID`).
