package com.example.core

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

object FirebaseConfigStatus {
    @Volatile var isInitialized: Boolean = false
        internal set
    @Volatile var appCheckProviderInstalled: Boolean = false
        internal set
    @Volatile var hasDebugTokenExtra: Boolean = false
        internal set
    @Volatile var lastIssue: String = ""
        internal set

    fun isFirebaseConfigured(context: Context? = null): Boolean {
        if (isInitialized) return true
        return try {
            val ctx = context?.applicationContext
            val ok = ctx != null && FirebaseApp.getApps(ctx).isNotEmpty()
            if (ok) isInitialized = true
            ok
        } catch (_: Throwable) {
            false
        }
    }

    fun diagnosticSummary(): String = when {
        !isInitialized -> "firebase=missing(${lastIssue.ifBlank { "no_google_services" }})"
        BuildConfig.DEBUG && !hasDebugTokenExtra -> "firebase=ok appcheck=debug_no_token"
        appCheckProviderInstalled -> "firebase=ok appcheck=ready"
        else -> "firebase=ok appcheck=uninstalled(${lastIssue.ifBlank { "none" }})"
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            val initialized = FirebaseApp.initializeApp(context)
            FirebaseConfigStatus.isInitialized = initialized != null && FirebaseApp.getApps(context).isNotEmpty()
        } else {
            FirebaseConfigStatus.isInitialized = true
        }
        if (!FirebaseConfigStatus.isInitialized) {
            FirebaseConfigStatus.lastIssue = "no_google_services_json"
            Log.w(TAG, "FirebaseApp is not configured (likely missing google-services.json); AI cloud calls will fast-fail cleanly.")
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            FirebaseConfigStatus.hasDebugTokenExtra = !debugToken.isNullOrEmpty()
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() avoids race with DebugAppCheckProviderFactory startup
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                FirebaseConfigStatus.lastIssue = "missing_debug_token_extra"
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            FirebaseConfigStatus.appCheckProviderInstalled = true
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    FirebaseConfigStatus.appCheckProviderInstalled = true
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    FirebaseConfigStatus.lastIssue = "blank_recaptcha_key"
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                FirebaseConfigStatus.lastIssue = "missing_recaptcha_key"
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        FirebaseConfigStatus.lastIssue = e.javaClass.simpleName
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

