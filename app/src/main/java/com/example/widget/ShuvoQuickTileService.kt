package com.example.widget

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.MainActivity

/**
 * Idea #1: Quick Settings Tile allowing one-tap voice invocation of Shuvo AI
 * from the Android notification shade without opening the launcher first.
 */
class ShuvoQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val isAuto = readIsAutoMode()
        qsTile?.let { tile ->
            tile.state = if (isAuto) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.label = "Shuvo Voice"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = if (isAuto) "অটো • হে শুভ" else "ম্যানুয়াল মোড"
            }
            tile.updateTile()
        }
    }

    private fun readIsAutoMode(): Boolean = try {
        val prefs = getSharedPreferences("shuvo_ai_local_store", MODE_PRIVATE)
        val raw = prefs.getString("profile", null) ?: return true
        org.json.JSONObject(raw).optString("assistantMode", "AUTO") != "MANUAL"
    } catch (_: Exception) {
        true
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_SHUVO_VOICE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                401,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
