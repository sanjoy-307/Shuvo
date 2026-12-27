# Shuvo AI — Universal Voice Control System for Android

Shuvo AI (`"হে শুভ"`) is an app-independent, Bangla / Banglish / English universal voice-control assistant built with **Kotlin**, **Jetpack Compose**, and **Material Design 3**.

It is designed as a **generic, extensible voice-control architecture** rather than a single-app controller. New apps and capabilities can be registered at runtime through `UniversalVoiceActionEngine` without modifying the core voice engine.

---

## Universal Voice Pipeline

```text
User Voice
 → Microphone
 → STT (SpeechRecognizer + system dialog fallback)
 → Partial Speech Stabilization
 → Speech Completion Detection
 → Silence / Post-Speech Patience (min 4.0s)
 → Bangla / Banglish / English Normalization
 → Intent & Deictic Context Detection
 → Target App / Function Resolution (App → Capability → Action → Target)
 → Command Planning (up to 20 compound steps)
 → Security / Risk Check (LOW / MEDIUM / HIGH / BLOCKED)
 → Permission Check
 → Method Selection (Local API / Android Intent / Accessibility / Fallback)
 → Execution & Verification
 → Honest Response Protocol
 → Locked Female TTS (with 220ms echo / 300ms relisten guards)
 → Ready for Next Command
```

---

## Voice Control Modes

- **Auto Mode**: System-wide availability across screens and apps via Android Intents, opt-in Accessibility context (`lastActivePackage`), Quick Settings Tile, and Home-Screen Widget.
- **Hands-Free Wake Standby (`ShuvoHandsFreeWakeService`)**: User-started, Play-compliant foreground microphone service (`foregroundServiceType="microphone"`) with a **visible ongoing notification** (`Speak` + `Stop` actions). Runs a low-power 16 kHz PCM acoustic VAD standby loop independent of the 60s `SpeechRecognizer` command cap (10 / 20 / 30+ minutes idle where OS/OEM permits), then hands off to Stage-2 `SpeechRecognizer` for `"Hey Shuvo"` / `"হে শুভ"` verification.
- **Hide Mode (`hideVoiceUiEnabled`)**: Hides the Voice Orb UI inside Shuvo AI **without disabling Auto Mode or auto-relisten**. State survives app switches, rotation, Doze wakeups, and process restarts via `VoiceSessionRecoveryStore`.
- **Manual Mode**: Strictly user-triggered session only; stops Hands-Free Standby and never auto-relistens.

---

## Centralized Voice Timing (`VoiceTimingConfig`)

| Parameter | Value |
|---|---|
| Initial Listening Wait (Pre-speech) | `15.0s` (max `2` silent re-arms) |
| Maximum Listening Duration | `60.0s` (bounded `pendingMaxCapRunnable`) |
| Speech Continuation Timeout | `1.5s – 5.0s` (default `2.5s`) |
| Post-Speech Patience | `4.0s – 10.0s` (**min `4.0s` hard floor**) |
| Max Command Length | `500` characters |
| Max Compound Steps | `20` steps |
| TTS Speaker Echo Guard | `220 ms` |
| Auto-Relisten Decay Guard | `300 ms` |
| Locked Female Pitch Band | `0.98 – 1.15` (default `1.03`) |

---

## Capability Domains

- **System Functions**: App launch/navigation, volume, brightness, Wi-Fi, Bluetooth, Settings shortcuts, Back/Home/Recents/Notifications/Quick Settings/Lock/Screenshot.
- **Communication**: Generic contact resolution, dialer handoff, 2-step SMS drafting, incoming SMS smart-reply drafting, OTP/PIN/scam protection.
- **Media**: Generic play/pause/resume/stop/next/previous/volume/search/open/close actions.
- **Files & Data**: Safe file/document operations, notes, shopping lists, packing lists, reminders, expenses, AES-256-GCM encrypted backup/restore.
- **Browser, Search, Maps, Camera & Gallery**: Official Android Intent chains with zero-permission Photo Picker and safe fallbacks.
- **Extensible Registry**: Register custom `UniversalAppDescriptor` entries at runtime via `UniversalVoiceActionEngine.registerApp(...)` and drop in a custom neural keyword spotter via `KeywordSpotterEngine`.

---

## Honest Response Protocol

- Single success: `"স্যার, কাজটা সম্পূর্ণ করেছি।"`
- Multi-step success: `"স্যার, সব কাজ সম্পূর্ণ করেছি।"`
- Failure: `"স্যার, কাজটা করতে পারিনি।"`
- Partial multi-step: `"স্যার, প্রথম Xটি কাজ সম্পূর্ণ হয়েছে, Y কাজটি করা যায়নি।"`
- Security block: `"স্যার, নিরাপত্তার কারণে এই কাজটি আমি সম্পন্ন করতে পারি না।"`

---

## Build, Test & Release Instructions

### Requirements
- Android Studio / JDK 17+
- Android SDK (`minSdk = 24`, `targetSdk = 37`, `compileSdk = 37`)
- Firebase AI Logic via App Check (no `GEMINI_API_KEY` is hardcoded or required in source; see `.env.example`)

### Run All Unit & Robolectric Tests
```bash
./gradlew :app:testDebugUnitTest
```

### Build Debug APK
```bash
./gradlew :app:assembleDebug
```

### Build Release APK / AAB
Configure signing via environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) — never commit keystores or credentials:
```bash
./gradlew :app:bundleRelease
```

---

## ANDROID PLATFORM LIMITATION

- **No covert 24/7 hidden background microphone recording**: Android 14+/15+ and Google Play prohibit hidden background mic capture, background `startForeground` microphone launch without prior user foreground start, and bypassing the microphone indicator/notification. Shuvo AI strictly uses a user-started visible foreground service with an ongoing notification and Stop button.
- **Stage-1 VAD vs Neural Keyword Model**: The bundled Stage-1 detector (`AcousticVoiceActivityDetector`) is a low-power PCM RMS/ZCR voice-activity detector — **not** a custom-trained neural `"Hey Shuvo"` `.tflite`/`.ppn` hotword binary. Stage-2 `SpeechRecognizer` verifies the actual spoken wake phrase. A pluggable `KeywordSpotterEngine` interface is provided for future neural model integration.
- **Android 15+ FGS Timeout & OEM Battery Policy**: `ShuvoHandsFreeWakeService` implements `onTimeout(startId, fgsType)` cleanly and cannot bypass Doze or OEM aggressive process killers.
- **Offline STT language-pack inspection**: Android does not provide a cross-OEM public API to verify whether a specific offline STT pack (such as `bn-BD`) is downloaded prior to starting recognition.
- **Third-party media app playback confirmation**: External apps such as YouTube do not expose a public API confirming that a specific video finished starting or completed playback.
- **Sensitive apps & fields**: Password fields, banking/payment apps, and Settings auto-interaction are strictly blocked by `AccessibilitySafetyGuard`.

---

## PHYSICAL DEVICE VALIDATION REQUIRED

- Real-world microphone acoustics, ambient noise false-wake rates, and speaker echo behavior with `220 ms + 300 ms` (`520 ms`) guards.
- 10 / 20 / 30+ minute real idle standby wake across screen-off / Doze / OEM battery optimization modes.
- Physical Bluetooth headset SCO / BLE / A2DP codec switching, latency, and mid-session disconnect recovery across OEM firmware.
- Quick Settings Tile responsiveness, installed Google/Samsung Bangla female TTS voice packs, and live external app intent behavior.

---

## Status & License

- **Version**: `1.0` (`versionCode = 1`, `applicationId = com.aistudio.shuvoai.kqzrmp`)
- **License**: MIT — see [LICENSE](LICENSE). Third-party dependencies remain under their respective licenses.
- **Security**: See [SECURITY.md](SECURITY.md).
- **Changelog**: See [CHANGELOG.md](CHANGELOG.md).
