package com.aminsambung.tradinganalyst

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NotificationHistory {

    private const val PREFS_NAME = "NotificationHistoryPrefs"
    private const val KEY_HISTORY = "history_list"
    private const val MAX_ENTRIES = 50

    data class Entry(
        val timestamp: Long,
        val pair: String,
        val signal: String,
        val confidence: Int
    ) {
        fun formattedDate(): String {
            val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
            return sdf.format(Date(timestamp))
        }
    }

    fun add(context: Context, pair: String, signal: String, confidence: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val list = getAll(context).toMutableList()
        list.add(0, Entry(System.currentTimeMillis(), pair, signal, confidence))
        // Batasi maksimal MAX_ENTRIES
        while (list.size > MAX_ENTRIES) list.removeAt(list.size - 1)

        val jsonArray = JSONArray()
        list.forEach { entry ->
            jsonArray.put(JSONObject().apply {
                put("timestamp", entry.timestamp)
                put("pair", entry.pair)
                put("signal", entry.signal)
                put("confidence", entry.confidence)
            })
        }
        prefs.edit().putString(KEY_HISTORY, jsonArray.toString()).apply()
    }

    fun getAll(context: Context): List<Entry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
        val result = mutableListOf<Entry>()
        try {
            val array = JSONArray(jsonStr)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                result.add(
                    Entry(
                        obj.getLong("timestamp"),
                        obj.getString("pair"),
                        obj.getString("signal"),
                        obj.getInt("confidence")
                    )
                )
            }
        } catch (e: Exception) {
            // Abaikan jika data rusak
        }
        return result
    }

    fun clear(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_HISTORY).apply()
    }
}
