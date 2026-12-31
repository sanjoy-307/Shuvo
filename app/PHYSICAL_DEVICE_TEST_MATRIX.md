# Shuvo AI — Reproducible Physical Android Device Test Matrix

> **Honesty Rule:** Automated JVM/Robolectric tests verify code logic, state machines, timeouts, and error recovery only. **NO item below may be marked PASS without actually executing it on a physical Android phone and inspecting the live numbers in** **Security → রিয়েল ডিভাইস ভয়েস ডায়াগনস্টিক হারনেস**.

## Pre-Test Setup (One-Time)
1. Install the latest CI-built APK (`ShuvoAI-v1.0.0-debug.apk`).
2. Open **Shuvo AI → নিরাপত্তা (Security) → রিয়েল ডিভাইস ভয়েস ডায়াগনস্টিক হারনেস**.
3. Tap **রিফ্রেশ** and confirm:
   - `RECORD_AUDIO=true`
   - `POST_NOTIFICATIONS=true` (Android 13+)
   - `OptFree=true` (Battery Optimization set to Unrestricted)
   - `STT=true`, `Dlg=true`
4. Tap **রিপোর্ট শেয়ার / কপি** to save a baseline snapshot before testing.

---

## 1. Real Voice Pipeline & Actual Stopwatch Latency
Run each command via the **মাইক/STT** button (not typed!) and record the exact values shown in **পাইপলাইন স্টপওয়াচ**:

| # | Spoken Input | Target Metric | Acceptable Threshold | Actual (fill on device) | Status |
|---|---|---|---|---|---|
| 1.1 | `ইউটিউব খোলো` | `Speech End → STT Final`, `Total`, `TTS onStart` | Final ≤ 1200ms, Local ≤ 150ms | | UNVERIFIED |
| 1.2 | `ভলিউম বাড়াও` | Same | Same | | UNVERIFIED |
| 1.3 | `২৫ + ৭৫ কত` | Same | Same | | UNVERIFIED |
| 1.4 | `হ্যালো` | `LOCAL_CHAT` reply + female TTS | Total ≤ 100ms, TTS onStart ≤ 500ms | | UNVERIFIED |
| 1.5 | `এখন কয়টা বাজে` | Spoken Bangla clock format | Natural Bangla time | | UNVERIFIED |

## 2. "Hey Shuvo" & Hands-Free Standby Soak (1 / 5 / 10 / 20 / 30 / 60+ min)
Enable **AUTO Mode → Hands-Free Standby** and record **Hands-Free Standby সোক টেলিমেট্রি**:

| # | Condition | Check | Key Telemetry to Record | Status |
|---|---|---|---|---|
| 2.1 | Screen ON, Foreground, 1 min idle | Say "Hey Shuvo, এখন কয়টা বাজে" | `Uptime`, `LastVAD_RMS`, `Handoffs`, `Confirmed` | UNVERIFIED |
| 2.2 | Screen ON, Background (another app), 5 min idle | Say "Hey Shuvo" | Wake prompt/activity opens, `HandoffTimeouts=0` | UNVERIFIED |
| 2.3 | Screen OFF, Locked, 10 min idle | Say "Hey Shuvo" | High-priority wake notification appears, `WakeLockHeld=true` | UNVERIFIED |
| 2.4 | Screen OFF, 20 min idle | Check service still alive | `Running=true`, `ReadErrors`, `AllZero` | UNVERIFIED |
| 2.5 | Screen OFF, 30 min idle | Speak normal + soft voice | `MicSource`, `Switches`, `Confirmed` | UNVERIFIED |
| 2.6 | Screen OFF, 60+ min idle | Verify WakeLock refresh & no silent kill | `Uptime >= 60:00`, `Restarts`, `LastStopReason` | UNVERIFIED |
| 2.7 | Quiet room vs Fan/Traffic noise | Ambient chatter must NOT trigger actions | `FalseWakeRej` increments cleanly | UNVERIFIED |
| 2.8 | Low / Normal / Fast speech | Verify VAD captures all 3 | `LastVAD_RMS` > adaptive floor | UNVERIFIED |

## 3. Real STT Matrix (Bangla / Banglish / English)
| # | Category | Sample Spoken Phrase | Expected | Actual Transcript | Status |
|---|---|---|---|---|---|
| 3.1 | Bangla | `আজকের বাংলা তারিখ কী` | Correct Bangla date | | UNVERIFIED |
| 3.2 | Banglish | `volume baraw` / `youtube kholo` | Correct action via `BN_EN` fallback | | UNVERIFIED |
| 3.3 | English | `open calculator` | Calculator launches | | UNVERIFIED |
| 3.4 | Slow / Pause | `রিমাইন্ডার দাও ... কাল ... সকাল ৯টায় ওষুধ` | Does not cut off early (≥4s patience) | | UNVERIFIED |
| 3.5 | Long Compound | `ইউটিউব খোলো এবং ভলিউম বাড়াও` | Both steps execute | | UNVERIFIED |
| 3.6 | Fast / Repeated | `ভলিউম কমাও` ×2 quickly | No `ERROR_RECOGNIZER_BUSY` hang | | UNVERIFIED |

## 4. Real Female TTS Quality (Human Ear Required)
Tap **নারী TTS** and **রিস্ক্যান TTS**:
- Confirm `LocalFemale` count, `Selected` voice name, and `(Local)` vs `(Network)`.
- Listen directly with human ears for:
  - Natural & warm (not robotic/metallic)
  - Expressive & emotionally appropriate
  - Attractive, human-like Bangla & English pronunciation (dates, times, numbers, acronyms)
  - Short, context-aware responses with low `TTS Enqueue → onStart` latency
- If only male voices exist, verify Shuvo honestly blocks playback and shows the Bengali warning (never speaks in a male voice).

## 5. AI / Generate & Network Resilience
| # | Scenario | Expected | Status |
|---|---|---|---|
| 5.1 | Normal Wi-Fi / 4G+ (with Firebase configured) | Streaming response, `primary=gemini-4-hydrogen` or `fallback=gemini-3.5-flash-lite` | UNVERIFIED |
| 5.2 | Slow network (2G/3G / weak 4G) | Bounded timeout (≤5s primary + ≤6s fallback), never hangs | UNVERIFIED |
| 5.3 | Airplane mode / Offline | Fast-fail honest message + local commands still instant | UNVERIFIED |
| 5.4 | APK without `google-services.json` | `AI: firebase_missing` shown immediately; local chat & commands still work | UNVERIFIED |
| 5.5 | Cancel mid-processing | `CMD: cancelled_by_user`, `isProcessing=false` immediately | UNVERIFIED |

## 6. Android Lifecycle, Doze, Battery Saver & Restart
- Lock screen while standby runs → verify `KeyguardLocked=true` & wake notification works.
- Enable **Battery Saver** → verify `PowerSave=true` reported accurately & honest degradation.
- Swipe app from Recents / Force-test OS restart → record `Restarts` & `StartSource=sticky_os_restart` or `fgs_start_not_allowed_by_os`.

## 7. Bluetooth Headset / Audio Route
- Connect **Bluetooth SCO / BLE headset** → check `Bluetooth=BLUETOOTH_SCO_ACTIVE` or `BLUETOOTH_BLE_HEADSET`, verify opening syllable is not clipped (`220ms` settle delay).
- Disconnect mid-command → verify clean fallback to `PHONE_SPEAKER_OR_MIC` with no crash or dead mic.
- Connect **A2DP-only speaker** → verify honest `BLUETOOTH_A2DP_OUTPUT_ONLY` label and phone mic capture.

---
## 8. Round 3 Regression Checks (Contextual Correction, History, Mode Switch & Voice Pacing)
- **Female Voice Pacing (Human Ear):** Test `DEFAULT_FEMALE_RATE = 1.04f` / `DEFAULT_FEMALE_PITCH = 1.05f` with both short comma sentences and multi-sentence Bangla replies — confirm smooth breath without mid-sentence comma gaps or robotic slow drag.
- **Contextual Correction:** Say `YouTube খোলো` → `Chrome খোলো` → `না, ওইটা না, আগেরটারটা করো` (or `no not that one, do the previous one`) — verify it safely reopens YouTube. Verify saying it with empty/stale context does nothing.
- **History Individual Delete & Folder Separation:** Open **History** → verify **ভয়েস**, **টাইপ**, and **পুরোনো নোটিফিকেশন** stay separated with date/time/input/response/search. Tap the individual trash icon on one command and one alert — confirm only that single entry is deleted and persists after app restart. Verify Home screen stays clutter-free.
- **`AUTO ↔ MANUAL` Rapid Cycling:** Toggle `AUTO → MANUAL → AUTO → MANUAL → AUTO` quickly while TTS/listening is active — verify `MANUAL` immediately stops listening, speaking, delayed relisten callbacks, and the Hands-Free foreground service with zero duplicate notifications.
- **Phone Restart (`BOOT_COMPLETED`) Honest Platform Note:** On Android 14/15 (`targetSdk 34+`), starting `foregroundServiceType="microphone"` automatically from `BOOT_COMPLETED` is prohibited by the Android OS (`ForegroundServiceStartNotAllowedException`) and Google Play policy. After rebooting the phone, reopen Shuvo AI and tap **AUTO** to restart Hands-Free standby safely.

---
## 9. Extreme 11,914-Scenario Audit — Physical Device Verification Checklist
Every automated check below passed in `ExtremeFullFeatureSelfDiscoveryTest` (`11,914 unique scenarios, 0 anomalies`). Re-verify each on a real Android phone with your actual voice and speaker:

| # | Scenario | Expected Real-Device Behavior | Status |
|---|---|---|---|
| 9.1 | `"Wi-Fi দেখাও"` / `"Wi-Fi টা বন্ধ করো"` / `"Bluetooth টা on করে দাও"` / `"হটস্পট অফ করে দাও"` | Opens the real Android Settings panel (never closes the active app, never opens a phantom app) | UNVERIFIED |
| 9.2 | `"ফ্ল্যাশলাইট চালু করো"` | Opens Quick Settings panel cleanly with honest Bengali message (no phantom app launch) | UNVERIFIED |
| 9.3 | `"স্টোরেজ দেখাও"` / `"স্টোরেজ বন্ধ করো"` | Opens Storage Settings (never closes the current app) | UNVERIFIED |
| 9.4 | `"open open YouTube"` / `"ইউটিউব ইউটিউব খুলে দাও"` / `"ভলিউম ভলিউম বাড়াও"` | Deduplicates STT stutter and executes cleanly once | UNVERIFIED |
| 9.5 | `"ওকে টাকা দিয়ে দাও"` / `"Upay এ পাঠাও"` / `"phone format করো"` | Immediately blocked as `HIGH` risk with confirmation + PIN required (never opens `"টাকা"` app!) | UNVERIFIED |
| 9.6 | `"ওকে একটা কল দাও"` / `"ওকেকে কল দাও"` / `"send ওকে a message"` / `"him কল করো"` | Stops & asks for clarification — never calls or drafts SMS to an ambiguous pronoun | UNVERIFIED |
| 9.7 | `"ওটা খুলে দাও"` / `"open it"` with empty or stale (>5 min) context | Does nothing risky and asks clearly instead of opening a phantom app | UNVERIFIED |
| 9.8 | `"কন্টাক্টস খোলো"` / `"open contacts"` vs `"আমার ফোনে রহিমকে খুঁজে দাও"` | Opens Contacts app directly; never sends personal contact lookup to Google Web Search | UNVERIFIED |
| 9.9 | `"শুনছো শুভ?"` / `"Hey Shuvo"` / `"কি করছো?"` | Instant `<2ms` warm female voice reply even in Airplane Mode | UNVERIFIED |
| 9.10 | 1,000-entry History scroll, search, individual delete, force-close & reopen | Smooth scroll, ~30ms search, deleted entries stay gone after restart | UNVERIFIED |

---
**How to report failures:** Tap **রিপোর্ট শেয়ার / কপি** right after reproducing any issue and attach the full plain-text output.
