package com.example.core

/**
 * Policy-compliant foreground-only wake-word controller.
 *
 * Strictly forbids covert always-on background microphone recording (Android 14+ foreground
 * service restrictions and Google Play privacy policies). Wake-word detection runs only on
 * already-recognized in-session speech while Shuvo AI is visibly active in the foreground.
 */
object ForegroundWakeWordPolicy {
    const val DEFAULT_WAKE_WORD = "হে শুভ"
    const val BACKGROUND_POLICY_NOTE_BN =
        "গোপনীয়তা ও Android/Play নীতির কারণে Shuvo AI ব্যাকগ্রাউন্ডে বা স্ক্রিন বন্ধ অবস্থায় গোপনে মাইক্রোফোন চালু রাখে না। শুধুমাত্র অ্যাপ খোলা অবস্থায় 'হে শুভ' ওয়েক-ওয়ার্ড কাজ করে।"

    fun canListenInCurrentState(
        enabledByUser: Boolean,
        isAppInForeground: Boolean,
        hasMicPermission: Boolean,
        isScreenInteractive: Boolean = true,
    ): Boolean = enabledByUser && isAppInForeground && hasMicPermission && isScreenInteractive

    fun extractCommandAfterWakeWord(
        transcript: String,
        customWakeWord: String = DEFAULT_WAKE_WORD,
    ): Pair<Boolean, String> {
        val normalized = OfflineCommandParser.normalizeInput(transcript)
        if (normalized.isBlank()) return false to ""
        val detected = OfflineCommandParser.containsWakeWord(normalized, customWakeWord)
        if (!detected) return false to normalized
        val customLower = customWakeWord.trim().lowercase()
        val lower = normalized.lowercase()
        val afterCustom = if (customLower.isNotBlank() && lower.contains(customLower)) {
            val idx = lower.indexOf(customLower)
            normalized.substring((idx + customLower.length).coerceAtMost(normalized.length))
                .trim(' ', ',', ':', '-', '।', '…', '.')
        } else {
            OfflineCommandParser.stripWakeWord(normalized)
        }
        return true to afterCustom
    }
}

data class OfflineSttDiagnosticReport(
    val recognitionServiceAvailable: Boolean,
    val offlineModePreferred: Boolean,
    val onDeviceBanglaTtsAvailable: Boolean,
    val canVerifyOfflineSttPackViaPublicApi: Boolean = false,
    val summaryBn: String,
)

/**
 * Honest offline STT capability checker.
 * Android does not expose a guaranteed cross-OEM public API to verify whether a specific
 * offline Speech-to-Text language pack (e.g., bn-BD) is fully downloaded before recognition starts.
 */
object OfflineSttDiagnostics {
    fun buildReport(
        recognitionServiceAvailable: Boolean,
        offlineModePreferred: Boolean,
        onDeviceBanglaTtsAvailable: Boolean,
    ): OfflineSttDiagnosticReport {
        val summary = buildString {
            if (!recognitionServiceAvailable) {
                append("এই ডিভাইসে ভয়েস রিকগনিশন সার্ভিস অনুপলব্ধ — টাইপ কমান্ড কাজ করবে। ")
            } else if (offlineModePreferred) {
                append("অফলাইন STT পছন্দ চালু আছে (EXTRA_PREFER_OFFLINE)। ")
            } else {
                append("অনলাইন/হাইব্রিড STT চালু আছে। ")
            }
            append(
                if (onDeviceBanglaTtsAvailable) "অন-ডিভাইস বাংলা TTS পাওয়া গেছে। "
                else "অন-ডিভাইস বাংলা TTS প্যাক নিশ্চিত করা যায়নি। "
            )
            append("দ্রষ্টব্য: Android সব OEM-এ অফলাইন STT প্যাক আগে থেকে যাচাই করার কোনো সার্বজনীন API দেয় না।")
        }.trim()

        return OfflineSttDiagnosticReport(
            recognitionServiceAvailable = recognitionServiceAvailable,
            offlineModePreferred = offlineModePreferred,
            onDeviceBanglaTtsAvailable = onDeviceBanglaTtsAvailable,
            canVerifyOfflineSttPackViaPublicApi = false,
            summaryBn = summary,
        )
    }
}
