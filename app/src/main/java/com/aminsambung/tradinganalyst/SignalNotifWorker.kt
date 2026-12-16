package com.aminsambung.tradinganalyst

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.app.NotificationManager
import android.graphics.Color

class SignalNotifWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        // Cek apakah notifikasi aktif
        val prefs = applicationContext.getSharedPreferences("notif_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("is_active", true)) return Result.success()

        // TODO: Ambil hasil analisis AI Anda di sini (fungsi existing Anda)
        // Contoh simulasi:
        val sinyal = "SELL" // atau "BUY"
        val persentase = 58
        val pair = "EUR/USD"

        showNotification(sinyal, persentase, pair)
        return Result.success()
    }

    private fun showNotification(signal: String, percent: Int, pair: String) {
        val isSell = signal.equals("SELL", ignoreCase = true)
        val color = if (isSell) Color.RED else Color.GREEN
        val title = "Sinyal $signal $percent% - $pair"
        val message = if (isSell) "Tekanan jual terdeteksi. Cek aplikasi." else "Tekanan beli terdeteksi. Cek aplikasi."

        // Tombol Matikan Notif
        val stopIntent = android.content.Intent(applicationContext, NotifToggleReceiver::class.java).apply {
            action = "ACTION_STOP_NOTIF"
        }
        val stopPending = android.app.PendingIntent.getBroadcast(
            applicationContext, 0, stopIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(applicationContext, "trading_signal_channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setColor(color)
            .setColorized(true) // latar belakang berwarna
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_media_pause, "Matikan Notif", stopPending)

        val manager = NotificationManagerCompat.from(applicationContext)
        if (manager.areNotificationsEnabled()) {
            manager.notify(System.currentTimeMillis().toInt(), builder.build())
        }
    }
}
