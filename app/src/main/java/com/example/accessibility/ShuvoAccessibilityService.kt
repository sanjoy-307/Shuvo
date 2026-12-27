package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger

data class AccessibilityGuardDecision(
    val allowed: Boolean,
    val reasonBn: String = "",
)

data class AccessibilityHealthSnapshot(
    val connected: Boolean,
    val lastActivePackage: String,
    val nodeTreeAvailable: Boolean,
    val reconnectCount: Int,
    val nodeTreeUnavailableCount: Int,
    val unsafeActionsBlockedCount: Int,
    val lastDisconnectReason: String,
)

/**
 * Pure, testable hard safety guard for Accessibility actions.
 * Strictly blocks screen reading, clicking, scrolling, or text input inside:
 * - Password fields
 * - Banking / payment / password-vault / system security apps
 * - Destructive or financial action labels ("Delete", "Uninstall", "Pay", "Send money", "পিন", "OTP", etc.)
 */
object AccessibilitySafetyGuard {
    val SENSITIVE_PACKAGE_HINTS: Set<String> = setOf(
        "bkash", "nagad", "rocket", "upay", "cellfin", "dbbl", "citytouch", "islami", "bank",
        "wallet", "pay", "1password", "onepassword", "bitwarden", "keepass", "lastpass", "dashlane",
        "nordpass", "protonpass", "authenticator", "keychain", "settings", "systemui",
    )

    private val UNSAFE_ACTION_TOKENS: Set<String> = setOf(
        "delete", "remove permanently", "uninstall", "factory reset", "erase",
        "pay", "send money", "transfer", "confirm payment", "checkout", "buy now", "approve",
        "otp", "pin", "password", "passcode", "cvv",
        "মুছে ফেল", "ডিলিট", "আনইনস্টল", "টাকা পাঠাও", "পেমেন্ট", "ট্রান্সফার", "পিন", "পাসওয়ার্ড",
    )

    fun isSensitivePackage(packageName: String): Boolean {
        val pkgLower = packageName.trim().lowercase()
        if (pkgLower.isEmpty()) return false
        return SENSITIVE_PACKAGE_HINTS.any { it in pkgLower }
    }

    fun isUnsafeActionLabel(label: String): Boolean {
        val lower = label.trim().lowercase()
        if (lower.isEmpty()) return false
        return UNSAFE_ACTION_TOKENS.any { it in lower }
    }

    fun canInteract(
        packageName: String,
        isPasswordField: Boolean,
        actionLabel: String,
        targetNodeLabel: String = "",
    ): AccessibilityGuardDecision {
        if (isPasswordField) {
            return AccessibilityGuardDecision(
                allowed = false,
                reasonBn = "স্যার, নিরাপত্তার কারণে পাসওয়ার্ড ফিল্ডে $actionLabel করা বন্ধ আছে।",
            )
        }
        if (isSensitivePackage(packageName)) {
            return AccessibilityGuardDecision(
                allowed = false,
                reasonBn = "স্যার, নিরাপত্তার কারণে ব্যাংকিং/পেমেন্ট বা সিস্টেম অ্যাপে $actionLabel করা বন্ধ আছে।",
            )
        }
        if (isUnsafeActionLabel(targetNodeLabel)) {
            return AccessibilityGuardDecision(
                allowed = false,
                reasonBn = "স্যার, ঝুঁকিপূর্ণ কাজ ($targetNodeLabel) নিজে থেকে ট্যাপ বা সম্পন্ন করা বন্ধ রাখা হয়েছে।",
            )
        }
        return AccessibilityGuardDecision(allowed = true)
    }
}

/**
 * Opt-in Accessibility Service for Screen Read, Cross-App Context Tracking,
 * global navigation actions (Back, Home, Recents, Notifications, Quick Settings, Lock, Screenshot),
 * and strictly guarded scroll / tap / input helpers.
 *
 * Full lifecycle handling:
 * - Runtime connect / disconnect / unbind / reconnect counters
 * - Active package tracking even when node tree is temporarily unavailable (e.g., fullscreen video)
 * - Sensitive package & password field blocking
 * - Unsafe/destructive/financial action label blocking
 */
class ShuvoAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        _isConnected.value = true
        _reconnectCount.incrementAndGet()
        _lastDisconnectReason.value = ""
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventPkg = event?.packageName?.toString().orEmpty()
        if (eventPkg.isNotBlank() && eventPkg != applicationContext.packageName) {
            _lastActivePackage.value = eventPkg
        }

        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        }
        if (root == null) {
            // Node tree can be temporarily unavailable on fullscreen video players or app transitions.
            // Keep active package context from event so Auto Mode does not lose context!
            _nodeTreeAvailable.value = false
            _nodeTreeUnavailableCount.incrementAndGet()
            return
        }
        _nodeTreeAvailable.value = true

        val pkg = root.packageName?.toString().orEmpty().ifBlank { eventPkg }
        if (pkg == applicationContext.packageName) return
        _lastActivePackage.value = pkg

        if (AccessibilitySafetyGuard.isSensitivePackage(pkg)) {
            _lastScreenSummary.value = ""
            return
        }
        val collected = StringBuilder()
        collectText(root, collected, maxChars = 1200, depth = 0, maxDepth = 12)
        val text = com.example.core.PrivacyRedactor.redact(collected.toString().trim())
        if (text.isNotEmpty()) {
            _lastScreenSummary.value = text
        }
    }

    override fun onInterrupt() {
        _lastDisconnectReason.value = "system_interrupted"
    }

    override fun onUnbind(intent: Intent?): Boolean {
        _isConnected.value = false
        _nodeTreeAvailable.value = false
        _lastScreenSummary.value = ""
        _lastDisconnectReason.value = "service_unbound"
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        _nodeTreeAvailable.value = false
        _lastScreenSummary.value = ""
        if (_lastDisconnectReason.value.isBlank()) {
            _lastDisconnectReason.value = "service_destroyed"
        }
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
        super.onDestroy()
    }

    private fun collectText(
        node: AccessibilityNodeInfo?,
        out: StringBuilder,
        maxChars: Int,
        depth: Int,
        maxDepth: Int,
    ) {
        if (node == null || out.length >= maxChars || depth > maxDepth) return
        try {
            if (node.isPassword) return
            val t = node.text?.toString()?.trim()
            if (!t.isNullOrEmpty() && t.length <= 180) {
                out.append(t).append(" • ")
            }
            val count = node.childCount.coerceAtMost(48)
            for (i in 0 until count) {
                if (out.length >= maxChars) break
                collectText(node.getChild(i), out, maxChars, depth + 1, maxDepth)
            }
        } catch (_: Exception) {
            // Node may become stale/recycled mid-traversal
        }
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 10) return null
        return try {
            if (node.isPassword) return null
            if (node.isScrollable) return node
            val count = node.childCount.coerceAtMost(40)
            for (i in 0 until count) {
                findFirstScrollable(node.getChild(i), depth + 1)?.let { return it }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun findClickableByLabel(
        node: AccessibilityNodeInfo?,
        targetLower: String,
        depth: Int = 0,
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 12 || targetLower.isBlank()) return null
        return try {
            if (node.isPassword) return null
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val matches = (text.isNotEmpty() && text.contains(targetLower)) ||
                (desc.isNotEmpty() && desc.contains(targetLower))
            if (matches) {
                var candidate: AccessibilityNodeInfo? = node
                var hops = 0
                while (candidate != null && hops < 4) {
                    if (candidate.isClickable && !candidate.isPassword) return candidate
                    candidate = candidate.parent
                    hops++
                }
            }
            val count = node.childCount.coerceAtMost(40)
            for (i in 0 until count) {
                findClickableByLabel(node.getChild(i), targetLower, depth + 1)?.let { return it }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun findEditableNonPassword(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 12) return null
        return try {
            if (node.isPassword) return null
            if (node.isEditable && node.isFocused) return node
            val count = node.childCount.coerceAtMost(40)
            for (i in 0 until count) {
                findEditableNonPassword(node.getChild(i), depth + 1)?.let { return it }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun performScrollInternal(forward: Boolean): Boolean {
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: run {
            _nodeTreeUnavailableCount.incrementAndGet()
            return false
        }
        val pkg = root.packageName?.toString().orEmpty()
        if (!AccessibilitySafetyGuard.canInteract(pkg, isPasswordField = false, actionLabel = "স্ক্রল").allowed) {
            _unsafeActionsBlockedCount.incrementAndGet()
            return false
        }
        val scrollable = findFirstScrollable(root) ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return try { scrollable.performAction(action) } catch (_: Exception) { false }
    }

    private fun performClickByTextInternal(targetText: String): Boolean {
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: run {
            _nodeTreeUnavailableCount.incrementAndGet()
            return false
        }
        val pkg = root.packageName?.toString().orEmpty()
        if (!AccessibilitySafetyGuard.canInteract(pkg, isPasswordField = false, actionLabel = "ট্যাপ", targetNodeLabel = targetText).allowed) {
            _unsafeActionsBlockedCount.incrementAndGet()
            return false
        }
        val target = findClickableByLabel(root, targetText.trim().lowercase()) ?: return false
        val resolvedLabel = (target.text?.toString() ?: target.contentDescription?.toString() ?: targetText)
        if (!AccessibilitySafetyGuard.canInteract(pkg, target.isPassword, actionLabel = "ট্যাপ", targetNodeLabel = resolvedLabel).allowed) {
            _unsafeActionsBlockedCount.incrementAndGet()
            return false
        }
        return try { target.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: Exception) { false }
    }

    private fun performSetTextSafelyInternal(value: String): Boolean {
        if (value.isBlank()) return false
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: run {
            _nodeTreeUnavailableCount.incrementAndGet()
            return false
        }
        val pkg = root.packageName?.toString().orEmpty()
        if (!AccessibilitySafetyGuard.canInteract(pkg, isPasswordField = false, actionLabel = "লেখা").allowed) {
            _unsafeActionsBlockedCount.incrementAndGet()
            return false
        }
        val editable = findEditableNonPassword(root) ?: return false
        if (!AccessibilitySafetyGuard.canInteract(pkg, editable.isPassword, actionLabel = "লেখা").allowed) {
            _unsafeActionsBlockedCount.incrementAndGet()
            return false
        }
        return try {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
            editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<ShuvoAccessibilityService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastScreenSummary = MutableStateFlow("")
        val lastScreenSummary: StateFlow<String> = _lastScreenSummary.asStateFlow()

        private val _lastActivePackage = MutableStateFlow("")
        val lastActivePackage: StateFlow<String> = _lastActivePackage.asStateFlow()

        private val _nodeTreeAvailable = MutableStateFlow(false)
        val nodeTreeAvailable: StateFlow<Boolean> = _nodeTreeAvailable.asStateFlow()

        private val _lastDisconnectReason = MutableStateFlow("")
        val lastDisconnectReason: StateFlow<String> = _lastDisconnectReason.asStateFlow()

        private val _reconnectCount = AtomicInteger(0)
        private val _nodeTreeUnavailableCount = AtomicInteger(0)
        private val _unsafeActionsBlockedCount = AtomicInteger(0)

        fun getHealthSnapshot(): AccessibilityHealthSnapshot = AccessibilityHealthSnapshot(
            connected = _isConnected.value,
            lastActivePackage = _lastActivePackage.value,
            nodeTreeAvailable = _nodeTreeAvailable.value,
            reconnectCount = _reconnectCount.get(),
            nodeTreeUnavailableCount = _nodeTreeUnavailableCount.get(),
            unsafeActionsBlockedCount = _unsafeActionsBlockedCount.get(),
            lastDisconnectReason = _lastDisconnectReason.value,
        )

        fun performBack(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_BACK) ?: false
        fun performHome(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_HOME) ?: false
        fun performRecents(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_RECENTS) ?: false
        fun performNotifications(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) ?: false
        fun performQuickSettings(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS) ?: false
        fun performScroll(forward: Boolean): Boolean = instanceRef?.get()?.performScrollInternal(forward) ?: false
        fun performClickByText(targetText: String): Boolean = instanceRef?.get()?.performClickByTextInternal(targetText) ?: false
        fun performSetTextSafely(value: String): Boolean = instanceRef?.get()?.performSetTextSafelyInternal(value) ?: false
        fun performScreenshot(): Boolean =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) ?: false
            } else {
                false
            }
        fun performLockScreen(): Boolean =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false
            } else {
                false
            }
    }
}
