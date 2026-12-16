package com.aminsambung.tradinganalyst

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class SignalCheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("GEMINI_API_KEY", "") ?: ""
        val pair = prefs.getString("NOTIF_PAIR", "EUR/USD") ?: "EUR/USD"
        val twelveKey = try {
            BuildConfig.TWELVE_DATA_API_KEY
        } catch (e: Throwable) {
            ""
        }

        if (apiKey.isBlank() || twelveKey.isBlank()) {
            Log.w("SignalCheck", "API key kosong, worker berhenti")
            return Result.success()
        }

        return try {
            runBlocking {
                val price = fetchPrice(pair, twelveKey)
                if (price == null) {
                    Log.w("SignalCheck", "Gagal ambil harga")
                    return@runBlocking Result.retry()
                }

                val market = loadCandles(pair, twelveKey)
                if (market == null) {
                    Log.w("SignalCheck", "Gagal ambil candle")
                    return@runBlocking Result.retry()
                }

                val signal = runGemini(apiKey, pair, price, market)
                if (signal != null) {
                    NotificationHelper.showSignalNotification(
                        applicationContext, pair, signal.first, signal.second
                    )
                }
                Result.success()
            }
        } catch (e: Exception) {
            Log.e("SignalCheck", "Error: ${e.message}")
            Result.retry()
        }
    }

    private suspend fun fetchPrice(pair: String, key: String): Double? = withContext(Dispatchers.IO) {
        try {
            val url = URL("https://api.twelvedata.com/price?symbol=$pair&apikey=$key")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (json.has("price")) json.getString("price").toDouble() else null
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun loadCandles(pair: String, key: String): String? = withContext(Dispatchers.IO) {
        try {
            val tfs = listOf("5min", "15min", "1h")
            val sb = StringBuilder()
            for (iv in tfs) {
                val url = URL("https://api.twelvedata.com/time_series?symbol=$pair&interval=$iv&outputsize=60&timezone=UTC&apikey=$key")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                if (!json.has("values")) continue
                val arr = json.getJSONArray("values")
                val list = (0 until minOf(arr.length(), 10)).map {
                    val v = arr.getJSONObject(it)
                    "${v.getString("datetime")} O${v.getString("open")} H${v.getString("high")} L${v.getString("low")} C${v.getString("close")}"
                }
                sb.append("\n[$iv]\n").append(list.joinToString("\n"))
            }
            if (sb.isEmpty()) null else sb.toString()
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun runGemini(apiKey: String, pair: String, price: Double, market: String): Pair<String, Int>? {
        return withContext(Dispatchers.IO) {
            try {
                val model = GenerativeModel("gemini-3.5-flash-lite", apiKey)
                val prompt = """
                    Analis teknikal $pair. Harga live: $price.
                    Data candle: $market
                    Berikan sinyal 10 menit ke depan. Format PERSIS:
                    SINYAL: BUY atau SELL
                    PERSENTASE: angka 1-100
                    Hanya 2 baris itu.
                """.trimIndent()
                val response = model.generateContent(content { text(prompt) })
                val text = response.text
                if (text == null) {
                    return@withContext null
                }
                val signal = Regex("(?i)SINYAL\\s*:\\s*(BUY|SELL)").find(text)?.groupValues?.get(1)?.uppercase()
                if (signal == null) {
                    return@withContext null
                }
                val conf = Regex("PERSENTASE\\s*:\\s*(\\d{1,3})").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 50
                signal to conf.coerceIn(1, 100)
            } catch (e: Exception) {
                Log.e("SignalCheck", "Gemini error: ${e.message}")
                null
            }
        }
    }
}
