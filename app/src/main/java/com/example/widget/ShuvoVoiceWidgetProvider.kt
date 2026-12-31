package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.LocalShuvoStore
import com.example.service.ShuvoHandsFreeWakeService

/**
 * Idea #1: Interactive home-screen voice & Auto/Manual mode widget for Shuvo AI.
 */
class ShuvoVoiceWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val mode = readCurrentMode(context)
        appWidgetIds.forEach { id -> updateWidget(context, appWidgetManager, id, mode) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_MODE) {
            val store = LocalShuvoStore(context)
            val current = readCurrentMode(context)
            val next = if (current == "AUTO") "MANUAL" else "AUTO"
            store.updateProfileFields(mapOf("assistantMode" to next))
            if (next == "MANUAL") {
                try {
                    ShuvoHandsFreeWakeService.stop(context)
                } catch (_: Exception) {}
            }
            refreshAll(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_MODE = "com.aistudio.shuvoai.action.TOGGLE_MODE"

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ShuvoVoiceWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val mode = readCurrentMode(context)
            ids.forEach { id -> updateWidget(context, manager, id, mode) }
        }

        private fun readCurrentMode(context: Context): String {
            return try {
                val prefs = context.getSharedPreferences("shuvo_ai_local_store", Context.MODE_PRIVATE)
                val raw = prefs.getString("profile", null) ?: return "AUTO"
                org.json.JSONObject(raw).optString("assistantMode", "AUTO")
            } catch (_: Exception) {
                "AUTO"
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
            mode: String,
        ) {
            val isAuto = mode != "MANUAL"
            val views = RemoteViews(context.packageName, R.layout.widget_shuvo_voice).apply {
                setTextViewText(R.id.widget_mode_label, if (isAuto) "অটো মোড সক্রিয়" else "ম্যানুয়াল মোড সক্রিয়")
                setTextColor(R.id.widget_mode_label, if (isAuto) Color.parseColor("#34D399") else Color.parseColor("#FBBF24"))
                setTextViewText(R.id.widget_mode_button, if (isAuto) "ম্যানুয়াল" else "অটো")

                val voiceIntent = Intent(context, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_SHUVO_VOICE
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val voicePi = PendingIntent.getActivity(
                    context,
                    101,
                    voiceIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                setOnClickPendingIntent(R.id.widget_voice_button, voicePi)
                setOnClickPendingIntent(R.id.widget_title, voicePi)

                val toggleIntent = Intent(context, ShuvoVoiceWidgetProvider::class.java).apply {
                    action = ACTION_TOGGLE_MODE
                }
                val togglePi = PendingIntent.getBroadcast(
                    context,
                    102,
                    toggleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                setOnClickPendingIntent(R.id.widget_mode_button, togglePi)
            }
            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
