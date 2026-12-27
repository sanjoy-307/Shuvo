# Changelog

All notable changes to **Shuvo AI** are documented in this file.

## [1.0] — Universal Voice Control Release

### Added
- **Universal Voice Action Engine (`UniversalVoiceActionEngine`)**: App-independent `App → Capability → Action → Target → Method → Verification` architecture with runtime `registerApp(...)` extensibility.
- **Deictic & Conversational Resolution**: Context-aware handling for natural phrases including `"ওটা খুলে দাও"`, `"এটা বন্ধ করো"`, `"আগেরটা আবার চালাও"`, `"ওখানে গিয়ে এটা করো"`, `"না, ওইটা না, আগেরটারটা করো"`, `"এটা একটু কমাও"`, `"ওকে একটা মেসেজ দাও"`, `"আমার জন্য এটা খুঁজে দাও"`, `"এটার পরে ওটা করো"`, and `"আগে এটা করো তারপর ওটা করো"`.
- **21-State Voice Control State Machine (`VoiceControlStateMachine`)**: Strict transition rules enforcing `TTS_RESPONSE → TTS_TO_STT_GUARD → READY/LISTENING`.
- **Intelligent 4-Second Post-Speech Patience (`PostSpeechPatienceEngine`)**: Minimum `4.0s` patience floor with continuation stitching, cancellation, and self-correction replacement.
- **Auto / Manual / Hide Mode Separation**: `hideVoiceUiEnabled` hides UI strictly without disabling Auto Mode; `Manual Mode` strictly prevents auto-relisten.
- **Session Recovery (`VoiceSessionRecoveryStore`)**: Preserves Auto/Hide state, active package, pending patience command, and last command across rotation, Doze, and process restart.
- **Bluetooth Audio Router (`BluetoothAudioRouter`)**: API 31+ `setCommunicationDevice`, legacy API < 31 SCO fallback with `ACTION_SCO_AUDIO_STATE_UPDATED`, live `AudioDeviceCallback`, and automatic phone-mic disconnect fallback.
- **External App Action Chain & YouTube Control Chain**: Honest `Intent → Accessibility → Supported Fallback → Honest Failure` execution with verification statuses.
- **Hardened Accessibility Safety Guard (`ShuvoAccessibilityService`)**: Runtime connect/disconnect/unbind telemetry, node-tree-unavailable package retention, password/banking/vault blocks, and destructive/financial label blocking.
- **Centralized Timing Source of Truth (`VoiceTimingConfig`)**: Single source of truth for listening waits, patience, continuation, command length, compound steps, pitch band, and echo/relisten guards.
- **Two-Stage Hands-Free Wake Standby (`HandsFreeWakeEngine` + `ShuvoHandsFreeWakeService`)**: User-started, Play-compliant foreground microphone service (`foregroundServiceType="microphone"`) with visible ongoing notification (`Speak` + `Stop`), low-power 16 kHz PCM VAD standby independent of the 60s STT cap (10/20/30/60+ min idle), pluggable `KeywordSpotterEngine`, Stage-2 `SpeechRecognizer` `"Hey Shuvo"` / `"হে শুভ"` verification, stale/duplicate handoff token rejection, Android 15+ `onTimeout` handling, and TTS/STT pause-resume echo guards (`220ms + 300ms = 520ms`).
- **GitHub Release Docs**: `README.md`, `CHANGELOG.md`, `SECURITY.md`, `LICENSE`, and hardened `.gitignore`.

### Security
- Enforced strict canonical `Base64.NO_WRAP` roundtrip validation on inner `salt`, `iv`, and `data` fields inside AES-256-GCM encrypted backups (`LocalBackupManager`).
- Strictly refused male, child, deep, and bass voice fallbacks in TTS persona selection (`VoicePersonaSelector` + `VoiceController`).
- Verified zero hardcoded API keys, secrets, private credentials, or machine-specific paths in `app/src/main`.

### Verified
- 22 unit & Robolectric test suites passing (including 12,000 voice-control workflows, 10,400 system failure-injection workflows, 10,400 universal voice workflows, and `HandsFreeWakeFinalVerification10kTest` with 10,500 wake + 10,500 failure-injection + 10,500 recovery workflows).

