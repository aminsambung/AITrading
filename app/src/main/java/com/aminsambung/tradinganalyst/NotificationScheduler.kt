package com.aminsambung.tradinganalyst

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

object NotificationScheduler {

    fun schedule(context: Context, intervalMinutes: Int) {
        val prefs = context.getSharedPreferences("notif_prefs", Context.MODE_PRIVATE)
        prefs.edit().putInt("interval", intervalMinutes).apply()

        val work = PeriodicWorkRequestBuilder<SignalNotifWorker>(
            intervalMinutes.toLong(), TimeUnit.MINUTES
        ).setInitialDelay(1, TimeUnit.MINUTES).build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "signal_notif",
            ExistingPeriodicWorkPolicy.REPLACE,
            work
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("signal_notif")
    }
}
