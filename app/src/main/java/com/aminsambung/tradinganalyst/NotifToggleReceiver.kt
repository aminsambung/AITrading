package com.aminsambung.tradinganalyst

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager

class NotifToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("notif_prefs", Context.MODE_PRIVATE)

        if (intent.action == "ACTION_STOP_NOTIF") {
            // Matikan
            prefs.edit().putBoolean("is_active", false).apply()
            WorkManager.getInstance(context).cancelUniqueWork("signal_notif")
        } else if (intent.action == "ACTION_START_NOTIF") {
            // Aktifkan kembali
            prefs.edit().putBoolean("is_active", true).apply()
            NotificationScheduler.schedule(context, prefs.getInt("interval", 10))
        }
    }
}
