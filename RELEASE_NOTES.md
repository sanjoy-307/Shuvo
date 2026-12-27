# Shuvo AI (`হে শুভ`) — Release `v1.0.0` (Debug APK)

## Build Information

| Field | Value |
| --- | --- |
| **Release Tag** | `v1.0.0` |
| **App Name** | Shuvo AI (`হে শুভ`) |
| **Package ID** | `com.aistudio.shuvoai.kqzrmp` |
| **Version** | `1.0` (`versionCode = 1`) |
| **APK File (local build)** | `app/build/outputs/apk/debug/app-debug.apk` |
| **APK Asset (CI Release)** | `ShuvoAI-v1.0.0-debug.apk` |
| **File Size** | `32,003,161 bytes` (`31M`) |
| **SHA-256 Checksum** | `be55b0ef89e9ec2d39609d54405e60d642c9626bfbddb714754b6865b7e11bc1` |
| **Signing Status** | Signed — APK Signature Scheme v2 (`v2: true`, `v1: false`, `v3: false`) |
| **Signing Certificate** | `CN=Android Debug, O=Android, C=US` (RSA 2048-bit) |
| **Cert SHA-256** | `00231034b73282976c5011ba0db00019c6e5e5647197eef2d57e43bfa1e31919` |
| **Cert SHA-1** | `adde3f16bfb6fb5e284e4d1fc91eb6e92c921bf2` |
| **SDK Targets** | `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37` |
| **Toolchain** | Gradle `9.3.1`, AGP `9.1.1`, Kotlin `2.4.21` |

> **Note on Checksums:** The SHA-256 and certificate digest above come from the verified local AI Studio debug build. When GitHub Actions builds the APK on a clean runner, it generates a fresh ephemeral `debug.keystore` (since keystores are excluded from Git), so the CI-generated APK will have a different SHA-256 and signing cert. Always verify against the `.sha256` file attached to the GitHub Release.

## What's Included

- **Universal Voice Action Engine** — generic, extensible voice intent routing for Bangla, Banglish, and English commands across device actions, apps, system controls, information lookup, and supported intents.
- **Two-Stage Hands-Free Wake Architecture** — `ShuvoHandsFreeWakeService` foreground service (`foregroundServiceType="microphone"`) paired with `HandsFreeWakeEngine` for wake-phrase activation (`"Hey Shuvo"` / `"হে শুভ"`).
- **Low-Latency Command Processing** — single-pass local parsing, fast-path dispatch, duplicate-submission guard, TTL caching for read-only AI responses, and live streaming replies.
- **Natural Emotion-Aware Female Bangla TTS** — text normalization, chunk-first fast speech synthesis, prosody adjustment, and duplicate-utterance suppression.
- **Privacy & Security Controls** — login-free core usage, explicit permission handling, security center UI, and zero hardcoded secrets or test/mock leaks in `app/src/main/`.

## Verification Summary (Pre-Release Build)

- `./gradlew :app:assembleDebug`: **BUILD SUCCESSFUL**
- `./gradlew :app:compileReleaseKotlin`: **BUILD SUCCESSFUL**
- `./gradlew :app:testDebugUnitTest`: **23/23 test suites, 175/175 tests PASS** (0 fail, 0 error, 0 skip)
- `compile_applet`: **Build succeeded**
- `apksigner verify --verbose --print-certs`: **Verifies** (APK Signature Scheme v2)
- Main-source audit: **No test/mock leaks**, **no hardcoded secrets**
- Merged manifest verified: `com.aistudio.shuvoai.kqzrmp`, `versionName="1.0"`, `versionCode="1"`, `ShuvoHandsFreeWakeService` with `foregroundServiceType="microphone"`.

### Measured JVM/Robolectric Latencies (Non-Hardware)
- Local command parse (`n=800`): `avg=0.472ms`, `p50=0.404ms`, `p95=0.855ms`, `max=9.084ms`
- Search route (`n=200`): `avg=0.279ms`, `p50=0.261ms`, `p95=0.392ms`, `max=0.952ms`
- AI read-only cache hit: `32.7us`
- ViewModel typed local submit: `7.219ms` (`path=LOCAL`)

## How to Install on Android

1. Download `ShuvoAI-v1.0.0-debug.apk` (and optionally verify its checksum with `sha256sum -c ShuvoAI-v1.0.0-debug.apk.sha256`).
2. Transfer the APK to your Android phone (Android 7.0 / API 24 or newer).
3. Open the APK and allow installation from unknown sources if prompted.
4. Grant Microphone and Notification permissions when prompted for voice and hands-free standby features.

## Reproducible GitHub Release Workflow

Raw `.apk` and `.keystore` files are intentionally excluded from Git history (`.gitignore`). To publish the APK on GitHub:

1. Push this repository to GitHub (via AI Studio's **GitHub** integration or `git push`).
2. Create and push a version tag:
   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```
3. GitHub Actions (`.github/workflows/android-apk-release.yml`) will automatically run tests, build the Debug APK, verify its signature, generate the `.sha256` checksum, upload workflow artifacts, and create the GitHub Release with the APK attached.

*(You can also trigger the workflow manually from the GitHub Actions tab using `workflow_dispatch`.)*

## Known Limitations

- **Debug Signing Only:** This APK is signed with a debug keystore (`CN=Android Debug`), not a production Google Play upload/release keystore.
- **Physical Device Verification Pending:** Real-device testing on physical Android hardware (microphone acoustics, speaker/TTS output, Bluetooth audio, Screen-OFF / Doze behavior, OEM battery killers, Accessibility service runtime, third-party app intents, and live network/Firebase AI calls) has not yet been performed inside this cloud build environment.
- **Stage-1 Wake Detection:** Current Stage-1 standby detection uses PCM RMS/ZCR voice activity detection rather than a dedicated on-device neural hotword model (`.tflite` / `.ppn`).
- **Firebase Config in CI:** `app/google-services.json` is optional during build (`MissingGoogleServicesStrategy.WARN`); live cloud AI features require valid Firebase configuration when installed.
