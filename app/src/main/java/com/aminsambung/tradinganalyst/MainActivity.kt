package com.aminsambung.tradinganalyst

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.lifecycle.lifecycleScope
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var spinnerPair: Spinner
    private lateinit var ivChart1: ImageView
    private lateinit var ivChart2: ImageView
    private lateinit var ivChart3: ImageView
    private lateinit var btnPickImage: Button
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvResult: TextView
    private lateinit var tvConnectionStatus: TextView
    private lateinit var btnLogout: ImageButton
    private lateinit var tvLivePrice: TextView

    private lateinit var spinnerInterval: Spinner
    private lateinit var btnToggleNotif: Button

    private lateinit var btnHistory: Button
    private lateinit var layoutHistory: LinearLayout
    private lateinit var historyListContainer: LinearLayout
    private var historyVisible = false

    private lateinit var tvSignalBox: TextView
    private lateinit var tvMarketTrend: TextView
    private lateinit var layoutTimeframes: LinearLayout
    private lateinit var tvTf10m: TextView
    private lateinit var tvTf30m: TextView
    private lateinit var tvTf60m: TextView

    private var bitmap1: Bitmap? = null
    private var bitmap2: Bitmap? = null
    private var bitmap3: Bitmap? = null
    private var imagesPickedCount = 0

    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var currentPrice = "Memuat..."
    @Volatile private var currentPriceValue: Double? = null
    @Volatile private var currentPair = "EUR/USD"
    @Volatile private var priceRequestId = 0

    private val twelveDataApiKey: String by lazy {
        try {
            BuildConfig.TWELVE_DATA_API_KEY
        } catch (e: Throwable) {
            Log.w("MainActivity", "BuildConfig.TWELVE_DATA_API_KEY tidak tersedia")
            ""
        }
    }

    private val GEMINI_MODEL = "gemini-3.5-flash-lite"

    private val refreshPriceRunnable = object : Runnable {
        override fun run() {
            fetchLivePrice(currentPair)
            handler.postDelayed(this, 30_000L)
        }
    }

    private data class CacheEntry(val data: MarketData, val timestamp: Long)
    private var marketCache: Pair<String, CacheEntry>? = null
    private val CACHE_TTL_MS = 30_000L

    private data class Candle(val time: String, val o: Double, val h: Double, val l: Double, val c: Double)

    private data class MarketData(
        val text: String,
        val ruleSignal: String,
        val ruleScore: Int,
        val staleMinutes: Long?,
        val atrM5: Double
    )

    private data class SignalResult(
        val signal: String,
        val confidence: Int,
        val category: String,
        val entry: Double?,
        val tp: Double?,
        val sl: Double?,
        val timeframe: String
    )

    private val pickImagesLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            bitmap1 = null; bitmap2 = null; bitmap3 = null
            ivChart1.setImageResource(android.R.drawable.ic_menu_gallery)
            ivChart2.setImageResource(android.R.drawable.ic_menu_gallery)
            ivChart3.setImageResource(android.R.drawable.ic_menu_gallery)

            val limit = minOf(uris.size, 3)
            imagesPickedCount = limit

            for (i in 0 until limit) {
                try {
                    val uri = uris[i]
                    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, _, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    } else {
                        contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
                    }
                    val resized = resizeBitmap(bitmap, 1024)
                    when (i) {
                        0 -> { bitmap1 = resized; ivChart1.setImageBitmap(resized) }
                        1 -> { bitmap2 = resized; ivChart2.setImageBitmap(resized) }
                        2 -> { bitmap3 = resized; ivChart3.setImageBitmap(resized) }
                    }
                } catch (e: Exception) {
                    Toast.makeText(this, "Gagal memuat gambar ke-${i + 1}", Toast.LENGTH_SHORT).show()
                }
            }
            Toast.makeText(this, "$limit gambar tambahan dimuat.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        spinnerPair = findViewById(R.id.spinnerPair)
        ivChart1 = findViewById(R.id.ivChart1)
        ivChart2 = findViewById(R.id.ivChart2)
        ivChart3 = findViewById(R.id.ivChart3)
        btnPickImage = findViewById(R.id.btnPickImage)
        btnAnalyze = findViewById(R.id.btnAnalyze)
        progressBar = findViewById(R.id.progressBar)
        tvResult = findViewById(R.id.tvResult)
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus)
        btnLogout = findViewById(R.id.btnLogout)
        tvLivePrice = findViewById(R.id.tvLivePrice)
        spinnerInterval = findViewById(R.id.spinnerInterval)
        btnToggleNotif = findViewById(R.id.btnToggleNotif)

        btnHistory = findViewById(R.id.btnHistory)
        layoutHistory = findViewById(R.id.layoutHistory)
        historyListContainer = findViewById(R.id.historyListContainer)

        tvSignalBox = findViewById(R.id.tvSignalBox)
        tvMarketTrend = findViewById(R.id.tvMarketTrend)
        layoutTimeframes = findViewById(R.id.layoutTimeframes)
        tvTf10m = findViewById(R.id.tvTf10m)
        tvTf30m = findViewById(R.id.tvTf30m)
        tvTf60m = findViewById(R.id.tvTf60m)

        btnPickImage.text = "Tambah Screenshot (Opsional)"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001
                )
            }
        }

        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("GEMINI_API_KEY", "")

        if (!apiKey.isNullOrEmpty()) {
            tvConnectionStatus.text = "Terhubung"
            tvConnectionStatus.setTextColor(Color.parseColor("#00C853"))
        } else {
            tvConnectionStatus.text = "Tidak Terhubung"
            tvConnectionStatus.setTextColor(Color.RED)
        }

        btnLogout.setOnClickListener {
            prefs.edit().remove("GEMINI_API_KEY").apply()
            Toast.makeText(this, "API Key dihapus. Silakan login ulang.", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }

        val pairs = arrayOf(
            "EUR/USD", "GBP/USD", "USD/CHF", "USD/JPY",
            "USD/CNH", "AUD/USD", "NZD/USD", "USD/CAD",
            "USD/SEK", "XAU/USD"
        )
        spinnerPair.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)
        currentPair = pairs[0]

        spinnerPair.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                currentPair = pairs[position]
                currentPrice = "Memuat..."
                currentPriceValue = null
                marketCache = null
                tvLivePrice.text = "Memuat..."
                tvLivePrice.setTextColor(Color.parseColor("#00E5FF"))
                fetchLivePrice(currentPair)
                prefs.edit().putString("NOTIF_PAIR", currentPair).apply()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        btnPickImage.setOnClickListener { pickImagesLauncher.launch("image/*") }

        btnAnalyze.setOnClickListener {
            if (apiKey.isNullOrEmpty()) {
                Toast.makeText(this, "API Key tidak ditemukan. Silakan login ulang.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (currentPriceValue == null) {
                Toast.makeText(this, "Harga live belum termuat. Tunggu sebentar.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (twelveDataApiKey.isBlank()) {
                Toast.makeText(this, "Twelve Data API Key belum diset di build.gradle.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            analyzeMarket(apiKey, currentPair)
        }

        // ============ SETUP NOTIFIKASI ============
        val intervals = listOf(10, 20, 30, 40, 50, 60)
        spinnerInterval.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            intervals.map { "$it menit" }
        )

        val savedInterval = prefs.getInt("NOTIF_INTERVAL", 30)
        val savedIndex = intervals.indexOf(savedInterval).coerceAtLeast(0)
        spinnerInterval.setSelection(savedIndex)

        refreshNotifButtonText()

        btnToggleNotif.setOnClickListener {
            val enabled = prefs.getBoolean("NOTIF_ENABLED", false)
            if (enabled) {
                prefs.edit().putBoolean("NOTIF_ENABLED", false).apply()
                NotificationScheduler.cancel(this)
                Toast.makeText(this, "Notifikasi dimatikan", Toast.LENGTH_SHORT).show()
                refreshNotifButtonText()
            } else {
                val interval = intervals[spinnerInterval.selectedItemPosition]
                prefs.edit()
                    .putBoolean("NOTIF_ENABLED", true)
                    .putInt("NOTIF_INTERVAL", interval)
                    .putString("NOTIF_PAIR", currentPair)
                    .apply()
                NotificationScheduler.schedule(this, interval)
                Toast.makeText(this, "Notifikasi aktif setiap $interval menit", Toast.LENGTH_SHORT).show()
                refreshNotifButtonText()
            }
        }

        spinnerInterval.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val interval = intervals[position]
                prefs.edit().putInt("NOTIF_INTERVAL", interval).apply()
                if (prefs.getBoolean("NOTIF_ENABLED", false)) {
                    NotificationScheduler.schedule(this@MainActivity, interval)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // ============ TOMBOL RIWAYAT ============
        btnHistory.setOnClickListener {
            historyVisible = !historyVisible
            if (historyVisible) {
                renderHistory()
                layoutHistory.visibility = View.VISIBLE
                btnHistory.text = "📋 Sembunyikan Riwayat"
            } else {
                layoutHistory.visibility = View.GONE
                btnHistory.text = "📋 Riwayat Notifikasi"
            }
        }
    }

    private fun refreshNotifButtonText() {
        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("NOTIF_ENABLED", false)
        btnToggleNotif.text = if (enabled) "MATIKAN NOTIF" else "AKTIFKAN NOTIF"
        btnToggleNotif.backgroundTintList = android.content.res.ColorStateList.valueOf(
            if (enabled) Color.parseColor("#FF3D00") else Color.parseColor("#00C853")
        )
    }

    // ---------- Riwayat ----------

    private fun renderHistory() {
        historyListContainer.removeAllViews()
        val list = NotificationHistory.getAll(this)
        if (list.isEmpty()) {
            val tv = TextView(this).apply {
                text = "Belum ada riwayat notifikasi."
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 13f
                setPadding(0, 16, 0, 16)
            }
            historyListContainer.addView(tv)
            return
        }

        for (entry in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 12, 0, 12)
            }

            val tvDate = TextView(this).apply {
                text = "${entry.formattedDate()}  •  ${entry.pair}"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
            }

            val tvSignal = TextView(this).apply {
                text = entry.signal
                setTextColor(
                    when (entry.signal.uppercase()) {
                        "BUY" -> Color.parseColor("#00C853")
                        "SELL" -> Color.parseColor("#FF3D00")
                        else -> Color.WHITE
                    }
                )
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }

            row.addView(tvDate)
            row.addView(tvSignal)

            val divider = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1
                )
                setBackgroundColor(Color.parseColor("#334155"))
            }

            historyListContainer.addView(row)
            historyListContainer.addView(divider)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(refreshPriceRunnable)
    }

    // ---------- Helper per pair ----------

    private fun decimalsFor(pair: String) = when {
        pair.contains("JPY") || pair.contains("CNH") || pair.contains("RUB") || pair.contains("SEK") -> 3
        pair.startsWith("XAU") -> 2
        else -> 5
    }

    private fun pipSizeFor(pair: String) = when {
        pair.contains("JPY") || pair.contains("CNH") || pair.contains("RUB") || pair.contains("SEK") -> 0.01
        pair.startsWith("XAU") -> 0.1
        else -> 0.0001
    }

    // ---------- Harga live ----------

    private fun fetchLivePrice(pair: String) {
        val reqId = ++priceRequestId
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = URL("https://api.twelvedata.com/price?symbol=$pair&apikey=$twelveDataApiKey")
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                }

                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(response)

                if (reqId != priceRequestId) return@launch

                if (json.has("price")) {
                    val price = json.getString("price").toDouble()
                    val formatted = String.format(Locale.US, "%.${decimalsFor(pair)}f", price)
                    currentPrice = formatted
                    currentPriceValue = price
                    runOnUiThread {
                        if (reqId == priceRequestId) {
                            tvLivePrice.text = formatted
                            tvLivePrice.setTextColor(Color.parseColor("#00E5FF"))
                            btnAnalyze.isEnabled = true
                        }
                    }
                } else {
                    currentPriceValue = null
                    currentPrice = "Gagal"
                    runOnUiThread {
                        if (reqId == priceRequestId) {
                            tvLivePrice.text = "Gagal memuat"
                            tvLivePrice.setTextColor(Color.RED)
                            btnAnalyze.isEnabled = true
                        }
                    }
                }
            } catch (e: Exception) {
                if (reqId != priceRequestId) return@launch
                currentPriceValue = null
                currentPrice = "Error"
                runOnUiThread {
                    tvLivePrice.text = "Error koneksi"
                    tvLivePrice.setTextColor(Color.RED)
                    btnAnalyze.isEnabled = true
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (twelveDataApiKey.isNotBlank()) {
            handler.post(refreshPriceRunnable)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshPriceRunnable)
    }

    // ---------- Data candle & indikator ----------

    private fun fetchCandles(pair: String, interval: String, size: Int): List<Candle> {
        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                val url = URL(
                    "https://api.twelvedata.com/time_series?symbol=$pair&interval=$interval" +
                        "&outputsize=$size&timezone=UTC&apikey=$twelveDataApiKey"
                )
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                if (json.has("code") && json.optInt("code") == 429) {
                    throw Exception("Rate limit Twelve Data ($interval). Coba lagi nanti.")
                }
                if (!json.has("values")) {
                    throw Exception(json.optString("message", "Data candle kosong ($interval)"))
                }
                val arr = json.getJSONArray("values")
                val list = (0 until arr.length()).map {
                    val v = arr.getJSONObject(it)
                    Candle(
                        v.getString("datetime"),
                        v.getString("open").toDouble(),
                        v.getString("high").toDouble(),
                        v.getString("low").toDouble(),
                        v.getString("close").toDouble()
                    )
                }.reversed()
                if (list.size < 60) throw Exception("Data candle $interval kurang (${list.size})")
                return list
            } catch (e: Exception) {
                lastError = e
                if (attempt == 0) Thread.sleep(500)
            }
        }
        throw lastError ?: Exception("Gagal fetch candle $interval")
    }

    private fun ema(v: List<Double>, p: Int): Double {
        val k = 2.0 / (p + 1)
        var e = v.take(p).average()
        for (i in p until v.size) e = v[i] * k + e * (1 - k)
        return e
    }

    private fun rsi(c: List<Double>, p: Int = 14): Double {
        if (c.size < p + 1) return 50.0
        var g = 0.0
        var l = 0.0
        for (i in 1..p) {
            val d = c[i] - c[i - 1]
            if (d > 0) g += d else l -= d
        }
        var ag = g / p
        var al = l / p
        for (i in p + 1 until c.size) {
            val d = c[i] - c[i - 1]
            ag = (ag * (p - 1) + maxOf(d, 0.0)) / p
            al = (al * (p - 1) + maxOf(-d, 0.0)) / p
        }
        return if (al <= 1e-12) 100.0 else 100.0 - 100.0 / (1.0 + ag / al)
    }

    private fun atr(cs: List<Candle>, p: Int = 14): Double {
        val tr = (1 until cs.size).map { i ->
            val pc = cs[i - 1].c
            maxOf(cs[i].h - cs[i].l, abs(cs[i].h - pc), abs(cs[i].l - pc))
        }
        var a = tr.take(p).average()
        for (i in p until tr.size) a = (a * (p - 1) + tr[i]) / p
        return a
    }

    private fun ruleScore(cs: List<Candle>): Int {
        val closes = cs.map { it.c }
        var s = if (ema(closes, 20) > ema(closes, 50)) 1 else -1
        val r = rsi(closes)
        if (r > 55) s += 1 else if (r < 45) s -= 1
        return s
    }

    private fun summarize(label: String, cs: List<Candle>, pair: String): String {
        val d = decimalsFor(pair)
        val pip = pipSizeFor(pair)
        fun f(x: Double) = String.format(Locale.US, "%.${d}f", x)
        val closes = cs.map { it.c }
        val last20 = cs.takeLast(20)
        val recent = cs.takeLast(10).joinToString("\n") {
            "${it.time.takeLast(8).take(5)} O${f(it.o)} H${f(it.h)} L${f(it.l)} C${f(it.c)}"
        }
        val rsiText = String.format(Locale.US, "%.1f", rsi(closes))
        val atrText = String.format(Locale.US, "%.1f", atr(cs) / pip)
        return """
            [$label]
            Close terakhir: ${f(closes.last())}
            EMA20: ${f(ema(closes, 20))} | EMA50: ${f(ema(closes, 50))}
            RSI14: $rsiText
            ATR14: $atrText pip
            High 20 candle: ${f(last20.maxOf { it.h })} | Low 20 candle: ${f(last20.minOf { it.l })}
            10 candle terakhir (lama ke baru, jam UTC):
            $recent
        """.trimIndent()
    }

    private fun minutesSince(datetimeUtc: String): Long? {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            val t = sdf.parse(datetimeUtc)?.time ?: return null
            (System.currentTimeMillis() - t) / 60000
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun loadMarketData(pair: String): MarketData = coroutineScope {
        val tfs = listOf("M5" to "5min", "M15" to "15min", "H1" to "1h")
        val results = tfs.map { (label, iv) ->
            async(Dispatchers.IO) {
                try {
                    label to fetchCandles(pair, iv, 100)
                } catch (e: Exception) {
                    Log.e("MarketData", "Gagal fetch $label: ${e.message}")
                    label to null
                }
            }
        }.awaitAll()

        val available = results.filter { it.second != null }
        if (available.isEmpty()) {
            throw Exception("Semua timeframe gagal diambil. Cek koneksi / kuota Twelve Data.")
        }

        val text = available.joinToString("\n\n") { (label, cs) -> summarize(label, cs!!, pair) }
        val score = available.sumOf { (_, cs) -> ruleScore(cs!!) }
        val signal = when {
            score >= 3 -> "BUY"
            score <= -3 -> "SELL"
            else -> "WAIT"
        }
        val m5 = available.firstOrNull { it.first == "M5" }?.second ?: available.first().second!!
        MarketData(text, signal, score, minutesSince(m5.last().time), atr(m5))
    }

    private suspend fun loadMarketDataCached(pair: String): MarketData {
        val cached = marketCache
        if (cached != null && cached.first == pair &&
            System.currentTimeMillis() - cached.second.timestamp < CACHE_TTL_MS) {
            return cached.second.data
        }
        val data = loadMarketData(pair)
        marketCache = pair to CacheEntry(data, System.currentTimeMillis())
        return data
    }

    // ---------- Analisa ----------

    private fun analyzeMarket(apiKey: String, pair: String) {
        progressBar.visibility = View.VISIBLE
        btnAnalyze.isEnabled = false
        tvSignalBox.visibility = View.GONE
        tvMarketTrend.visibility = View.GONE
        layoutTimeframes.visibility = View.GONE
        tvResult.text = "Mengambil data candle $pair..."

        val priceText = currentPrice
        val priceValue = currentPriceValue ?: run {
            progressBar.visibility = View.GONE
            btnAnalyze.isEnabled = true
            tvResult.text = "Harga live belum tersedia."
            return
        }
        val pip = pipSizeFor(pair)

        lifecycleScope.launch {
            try {
                val market = loadMarketDataCached(pair)

                val stale = market.staleMinutes
                if (stale != null && stale > 30) {
                    val dayOfWeek = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
                    val isWeekend = dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY
                    tvResult.text = if (isWeekend) {
                        "Pasar forex tutup (weekend). Candle terakhir $stale menit lalu. " +
                            "Analisa dibatalkan untuk menghemat kuota AI."
                    } else {
                        "Candle terakhir berumur $stale menit. Data mungkin tertunda " +
                            "(pasar tutup atau API delay). Analisa dibatalkan."
                    }
                    return@launch
                }

                tvResult.text = "Data siap. Gemini sedang menganalisa $pair..."

                val generativeModel = GenerativeModel(
                    modelName = GEMINI_MODEL,
                    apiKey = apiKey
                )

                val extraImages = if (imagesPickedCount > 0)
                    "- Screenshot chart tambahan: $imagesPickedCount (opsional; utamakan data angka di bawah jika bertentangan)"
                else
                    "- Tidak ada screenshot; gunakan data angka di bawah sepenuhnya"

                val promptText = """
                    ROLE:
                    Kamu analis teknikal scalping/intraday profesional. Kamu disiplin, berani mengambil peluang terbaik berdasarkan data, dan memahami konsep Smart Money + analisa klasik.

                    DATA:
                    - Pair: $pair
                    - Harga real-time: $priceText
                    - 1 pip = $pip
                    $extraImages

                    DATA CANDLE & INDIKATOR (Twelve Data, jam UTC):
                    ${market.text}

                    KONSEP YANG HARUS DIEVALUASI (jika data memungkinkan):
                    1. Market Structure: BOS (Break of Structure) & CHoCH (Change of Character)
                    2. Order Block & Supply/Demand
                    3. Fair Value Gap (FVG) / Imbalance
                    4. Liquidity Sweep / Stop Hunt
                    5. Support & Resistance
                    6. Fibonacci Retracement (0.382, 0.5, 0.618)
                    7. Moving Average (EMA20, EMA50) & tren
                    8. Momentum: RSI14 & Stochastic
                    9. Volatilitas: ATR14 & Bollinger Bands
                    10. Price Action & Candlestick Pattern (pin bar, engulfing, rejection)
                    11. Chart Pattern (jika terlihat)
                    12. Multi-Timeframe: M5, M15, H1

                    LANGKAH ANALISA:
                    1. Identifikasi struktur tren M15 dan H1 (Uptrend/Downtrend/Sideways).
                    2. Cek BOS/CHoCH terakhir.
                    3. Cek apakah ada Order Block / FVG / Liquidity Sweep terdekat.
                    4. Hitung level Fibonacci dari swing terakhir.
                    5. Cek EMA20 vs EMA50, RSI14, ATR14.
                    6. Tentukan sinyal untuk 10 menit, 30 menit, 60 menit.

                    ATURAN WAJIB:
                    - Untuk setiap horizon, WAJIB pilih BUY atau SELL. TIDAK BOLEH WAIT.
                    - Hanya gunakan angka yang ada di data. Jangan mengarang level.
                    - HARGA ENTRY maksimal 3 pip dari harga real-time.
                    - SL kira-kira 0.8x sampai 1.5x ATR M5, TP kira-kira 1.2x sampai 2.5x ATR M5, reward:risk minimal 1:1.2.
                    - BUY: TP di atas entry dan SL di bawah. SELL: kebalikannya.
                    - Tiga horizon boleh berbeda sinyal sesuai momentum masing-masing.
                    - TIDAK ADA PERSENTASE. TIDAK ADA KEYAKINAN ANGKA.

                    FORMAT OUTPUT (PERSIS, tanpa markdown, tanpa tanda bintang):

                    PREDIKSI 10 MENIT: BUY
                    PREDIKSI 30 MENIT: SELL
                    PREDIKSI 60 MENIT: BUY

                    STRUKTUR TREN: (Uptrend / Downtrend / Sideways)
                    MARKET STRUCTURE: (BOS / CHoCH / None)
                    ORDER BLOCK: (ada di harga X / tidak ada)
                    FVG / IMBALANCE: (ada di harga X / tidak ada)
                    SUPPLY / DEMAND: (zona supply X / zona demand Y)
                    LIQUIDITY SWEEP: (ya / tidak)
                    SUPPORT TERDEKAT: (angka)
                    RESISTANCE TERDEKAT: (angka)
                    FIBONACCI: (level 0.382 / 0.5 / 0.618)
                    EMA: (bullish / bearish)
                    RSI: (angka)
                    STOCHASTIC: (overbought / oversold / netral)
                    ATR: (angka pip)
                    BOLLINGER: (melebar / menyempit)
                    CANDLESTICK: (pin bar / engulfing / rejection / none)
                    HARGA ENTRY: (angka)
                    TAKE PROFIT (TP): (angka)
                    STOP LOSS (SL): (angka)
                    ALASAN TEKNIKAL: (maksimal 3 poin padat)
                """.trimIndent()

                val response = withContext(Dispatchers.IO) {
                    val inputContent = content {
                        text(promptText)
                        bitmap1?.let { image(it) }
                        bitmap2?.let { image(it) }
                        bitmap3?.let { image(it) }
                    }
                    generativeModel.generateContent(inputContent)
                }

                val hasilAI = response.text ?: "Tidak ada respons dari AI."
                val clean = hasilAI.replace("*", "")

                val sig10 = parseSignal(clean, "10 MENIT")
                val sig30 = parseSignal(clean, "30 MENIT")
                val sig60 = parseSignal(clean, "60 MENIT")

                NotificationHistory.add(this@MainActivity, pair, sig10.signal, sig10.confidence)

                val warnings = validateTrade(clean, sig10.signal, priceValue, pip, pair)

                updateSignalBox(tvSignalBox, sig10, sig30, sig60)
                val trend = parseTrend(clean)
                updateMarketTrendBox(tvMarketTrend, trend)
                updateTfBox(tvTf10m, "10M", sig10)
                updateTfBox(tvTf30m, "30M", sig30)
                updateTfBox(tvTf60m, "60M", sig60)

                val agreement = if (sig10.signal == market.ruleSignal) "sejalan dengan Gemini"
                else "berbeda dengan Gemini (${sig10.signal})"

                val ruleHtml = "<br><br><b>PEMBANDING ATURAN (EMA+RSI, M5/M15/H1):</b> " +
                    "${market.ruleSignal}, skor ${market.ruleScore} dari -6 sampai +6, $agreement."

                val warningHtml = if (warnings.isNotEmpty()) {
                    "<br><br><b>⚠ CATATAN VALIDASI:</b><br>" +
                        warnings.joinToString("<br>") { "• $it" }
                } else ""

                val percentHtml = "<br><br><b>RINGKASAN SINYAL:</b><br>" +
                    "• 10M: ${sig10.signal}<br>" +
                    "• 30M: ${sig30.signal}<br>" +
                    "• 60M: ${sig60.signal}"

                tvResult.text = HtmlCompat.fromHtml(
                    formatTextToHtml(clean) + percentHtml + ruleHtml + warningHtml,
                    HtmlCompat.FROM_HTML_MODE_LEGACY
                )

                tvSignalBox.visibility = View.VISIBLE
                tvMarketTrend.visibility = View.VISIBLE
                layoutTimeframes.visibility = View.VISIBLE

            } catch (e: Exception) {
                tvResult.text = "Gagal menganalisa: ${e.localizedMessage}"
            } finally {
                progressBar.visibility = View.GONE
                btnAnalyze.isEnabled = true
            }
        }
    }

    // ---------- Parsing sinyal ----------

    private fun parseSignal(text: String, timeframe: String): SignalResult {
        val tfPattern = timeframe.replace(" ", "\\s+")
        val regex = Regex("(?i)PREDIKSI\\s+$tfPattern\\s*:\\s*([^\\n]+)")
        val line = regex.find(text)?.groupValues?.get(1)?.trim() ?: ""

        val upper = line.uppercase(Locale.US)
        val signal = when {
            upper.contains("SELL") -> "SELL"
            upper.contains("BUY") -> "BUY"
            else -> "WAIT"
        }

        val entry = extractNumber(text, "HARGA ENTRY")
        val tp = extractNumber(text, "TAKE PROFIT")
        val sl = extractNumber(text, "STOP LOSS")

        return SignalResult(signal, 0, "-", entry, tp, sl, timeframe)
    }

    private fun parseTrend(text: String): String {
        val match = Regex("(?i)STRUKTUR TREN:\\s*(\\w+)").find(text)
        val raw = match?.groupValues?.get(1)?.trim() ?: "Sideways"
        return when {
            raw.contains("Up", ignoreCase = true) -> "Uptrend"
            raw.contains("Down", ignoreCase = true) -> "Downtrend"
            else -> "Sideways"
        }
    }

    private fun extractNumber(text: String, label: String): Double? {
        val match = Regex("(?i)$label[^0-9\\n]*([0-9][0-9.,]*)").find(text) ?: return null
        var raw = match.groupValues[1].trim()
        raw = when {
            raw.contains('.') && raw.contains(',') -> {
                val lastDot = raw.lastIndexOf('.')
                val lastComma = raw.lastIndexOf(',')
                if (lastComma > lastDot) {
                    raw.replace(".", "").replace(",", ".")
                } else {
                    raw.replace(",", "")
                }
            }
            raw.contains(',') -> raw.replace(',', '.')
            else -> raw
        }
        return raw.toDoubleOrNull()
    }

    private fun validateTrade(
        text: String,
        signal: String,
        price: Double,
        pip: Double,
        pair: String
    ): List<String> {
        if (signal == "WAIT") return listOf("Sinyal 10M adalah WAIT, tidak ada trade yang divalidasi.")

        val entry = extractNumber(text, "HARGA ENTRY")
        val tp = extractNumber(text, "TAKE PROFIT")
        val sl = extractNumber(text, "STOP LOSS")

        if (entry == null || tp == null || sl == null) {
            return listOf("Entry/TP/SL tidak terbaca dari jawaban AI.")
        }

        val problems = mutableListOf<String>()
        val isGold = pair.startsWith("XAU")
        val isExotic = pair.contains("RUB") || pair.contains("SEK") || pair.contains("CNH")

        val maxTpPips = when {
            isGold -> 60.0
            isExotic -> 100.0
            else -> 30.0
        }
        val maxSlPips = when {
            isGold -> 40.0
            isExotic -> 80.0
            else -> 20.0
        }

        val entryGapPips = abs(entry - price) / pip
        val tpPips = abs(tp - entry) / pip
        val slPips = abs(sl - entry) / pip

        if (entryGapPips > 3.0) {
            problems.add("Entry terlalu jauh dari harga live (${"%.1f".format(Locale.US, entryGapPips)} pip).")
        }
        if (signal == "BUY" && !(tp > entry && sl < entry)) {
            problems.add("Arah TP/SL tidak cocok untuk BUY.")
        }
        if (signal == "SELL" && !(tp < entry && sl > entry)) {
            problems.add("Arah TP/SL tidak cocok untuk SELL.")
        }
        if (tpPips > maxTpPips) {
            problems.add("TP terlalu jauh untuk scalping (${"%.1f".format(Locale.US, tpPips)} pip).")
        }
        if (slPips > maxSlPips) {
            problems.add("SL terlalu lebar (${"%.1f".format(Locale.US, slPips)} pip).")
        }
        if (slPips > 0 && tpPips / slPips < 1.2) {
            problems.add("Rasio reward:risk kurang dari 1:1.2.")
        }
        return problems
    }

    // ---------- UI helper ----------

    private fun updateSignalBox(
        textView: TextView,
        sig10: SignalResult,
        sig30: SignalResult,
        sig60: SignalResult
    ) {
        val buyCount = listOf(sig10, sig30, sig60).count { it.signal == "BUY" }
        val sellCount = listOf(sig10, sig30, sig60).count { it.signal == "SELL" }

        val mainSignal = when {
            buyCount > sellCount -> "BUY"
            sellCount > buyCount -> "SELL"
            else -> "WAIT"
        }

        val bg = when (mainSignal) {
            "BUY" -> Color.parseColor("#00C853")
            "SELL" -> Color.parseColor("#FF3D00")
            else -> Color.parseColor("#6C757D")
        }
        val fg = when (mainSignal) {
            "BUY" -> Color.BLACK
            "SELL" -> Color.WHITE
            else -> Color.WHITE
        }

        textView.text = "SINYAL UTAMA: $mainSignal"
        textView.setTextColor(fg)
        textView.setBackgroundColor(bg)
    }

    private fun updateMarketTrendBox(textView: TextView, trend: String) {
        val bg = when (trend) {
            "Uptrend" -> Color.parseColor("#00C853")
            "Downtrend" -> Color.parseColor("#FF3D00")
            else -> Color.parseColor("#FFB300")
        }
        val fg = if (trend == "Uptrend") Color.BLACK else Color.WHITE
        textView.text = "ARAH PASAR: $trend"
        textView.setTextColor(fg)
        textView.setBackgroundColor(bg)
    }

    private fun updateTfBox(textView: TextView, label: String, sig: SignalResult) {
        val bg = when (sig.signal) {
            "BUY" -> Color.parseColor("#00C853")
            "SELL" -> Color.parseColor("#FF3D00")
            else -> Color.parseColor("#6C757D")
        }
        val fg = if (sig.signal == "BUY") Color.BLACK else Color.WHITE
        textView.text = HtmlCompat.fromHtml(
            "<b>$label</b><br>${sig.signal}",
            HtmlCompat.FROM_HTML_MODE_LEGACY
        )
        textView.setTextColor(fg)
        textView.setBackgroundColor(bg)
    }

    private fun formatTextToHtml(text: String): String {
        return TextUtils.htmlEncode(text).replace("\n", "<br>")
    }

    private fun resizeBitmap(bitmap: Bitmap, maxSize: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= maxSize && height <= maxSize) return bitmap
        val ratio = width.toFloat() / height.toFloat()
        val newWidth = if (ratio > 1) maxSize else (maxSize * ratio).toInt()
        val newHeight = if (ratio > 1) (maxSize / ratio).toInt() else maxSize
        val scaled = Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
        if (scaled != bitmap) bitmap.recycle()
        return scaled
    }
}
