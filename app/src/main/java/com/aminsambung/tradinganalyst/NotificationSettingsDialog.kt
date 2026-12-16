package com.aminsambung.tradinganalyst

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.*

object NotificationSettingsDialog {

    private val intervals = listOf(10, 20, 30, 40, 50, 60)

    fun show(context: Context) {
        val view = LayoutInflater.from(context).inflate(android.R.layout.select_dialog_singlechoice, null)
        val prefs = context.getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)

        val isEnabled = prefs.getBoolean("NOTIF_ENABLED", false)
        val savedInterval = prefs.getInt("NOTIF_INTERVAL", 30)

        val switch = Switch(context).apply {
            text = "Aktifkan Notifikasi"
            isChecked = isEnabled
        }

        val spinner = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                intervals.map { "$it menit" }
            )
            setSelection(intervals.indexOf(savedInterval).coerceAtLeast(0))
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(50, 30, 50, 30)
            addView(TextView(context).apply { text = "Interval Notifikasi:"; textSize = 14f })
            addView(spinner)
            addView(switch)
        }

        AlertDialog.Builder(context)
            .setTitle("Pengaturan Notifikasi")
            .setView(container)
            .setPositiveButton("Simpan") { _, _ ->
                val enabled = switch.isChecked
                val interval = intervals[spinner.selectedItemPosition]

                prefs.edit()
                    .putBoolean("NOTIF_ENABLED", enabled)
                    .putInt("NOTIF_INTERVAL", interval)
                    .apply()

                if (enabled) {
                    NotificationScheduler.schedule(context, interval)
                    Toast.makeText(context, "Notifikasi aktif setiap $interval menit", Toast.LENGTH_SHORT).show()
                } else {
                    NotificationScheduler.cancel(context)
                    Toast.makeText(context, "Notifikasi dimatikan", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}
