package com.aminsambung.tradinganalyst

import android.content.Context
import android.content.Intent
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
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.text.HtmlCompat
import androidx.lifecycle.lifecycleScope
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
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

    private lateinit var tvSignalBox: TextView
    private lateinit var layoutTimeframes: LinearLayout
    private lateinit var tvTf10m: TextView
    private lateinit var tvTf30m: TextView
    private lateinit var tvTf60m: TextView

    private var bitmap1: Bitmap? = null
    private var bitmap2: Bitmap? = null
    private var bitmap3: Bitmap? = null
    private var imagesPickedCount = 0

    private val handler = Handler(Looper.getMainLooper())

    // Harga terakhir: teks (untuk tampilan & prompt) dan angka (untuk validasi)
    @Volatile private var currentPrice = "Memuat..."
    @Volatile private var currentPriceValue: Double? = null
    @Volatile private var currentPair = "EUR/USD"

    // Key dibaca dari BuildConfig (diisi dari local.properties), BUKAN ditulis di kode
    private val twelveDataApiKey = BuildConfig.TWELVE_DATA_API_KEY

    private val refreshPriceRunnable = object : Runnable {
        override fun run() {
            fetchLivePrice(currentPair)
            handler.postDelayed(this, 15000)
        }
    }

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
                            // Software bitmap agar aman di-resize dan dikirim ke AI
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
            Toast.makeText(this, "$limit gambar berhasil dimuat.", Toast.LENGTH_SHORT).show()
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

        tvSignalBox = findViewById(R.id.tvSignalBox)
        layoutTimeframes = findViewById(R.id.layoutTimeframes)
        tvTf10m = findViewById(R.id.tvTf10m)
        tvTf30m = findViewById(R.id.tvTf30m)
        tvTf60m = findViewById(R.id.tvTf60m)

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

        val pairs = arrayOf("EUR/USD", "GBP/USD", "XAU/USD", "USD/JPY")
        spinnerPair.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)
        currentPair = pairs[0]

        spinnerPair.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                currentPair = pairs[position]
                // Reset supaya harga pair lama tidak ikut terkirim ke prompt
                currentPrice = "Memuat..."
                currentPriceValue = null
                tvLivePrice.text = "Memuat..."
                tvLivePrice.setTextColor(Color.parseColor("#00E5FF"))
                fetchLivePrice(currentPair)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        btnPickImage.setOnClickListener { pickImagesLauncher.launch("image/*") }

        btnAnalyze.setOnClickListener {
            if (apiKey.isNullOrEmpty()) {
                Toast.makeText(this, "API Key tidak ditemukan. Silakan login ulang.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (bitmap1 == null && bitmap2 == null && bitmap3 == null) {
                Toast.makeText(this, "Pilih minimal 1 gambar chart!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (currentPriceValue == null) {
                Toast.makeText(this, "Harga live belum termuat. Tunggu sebentar.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            analyzeMarket(apiKey, spinnerPair.selectedItem.toString())
        }
    }

    // ---------- Helper per pair ----------

    private fun decimalsFor(pair: String) = when {
        pair.contains("JPY") -> 3
        pair.startsWith("XAU") -> 2
        else -> 5
    }

    private fun pipSizeFor(pair: String) = when {
        pair.contains("JPY") -> 0.01
        pair.startsWith("XAU") -> 0.1
        else -> 0.0001
    }

    // ---------- Harga live ----------

    private fun fetchLivePrice(pair: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = URL("https://api.twelvedata.com/price?symbol=$pair&apikey=$twelveDataApiKey")
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 5000
                connection.readTimeout = 5000

                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(response)

                // Abaikan hasil jika pair sudah diganti saat request berjalan
                if (pair != currentPair) return@launch

                if (json.has("price")) {
                    val price = json.getString("price").toDouble()
                    // Locale.US: titik desimal, bukan koma. Tanpa simbol $.
                    val formatted = String.format(Locale.US, "%.${decimalsFor(pair)}f", price)
                    currentPrice = formatted
                    currentPriceValue = price
                    runOnUiThread {
                        tvLivePrice.text = formatted
                        tvLivePrice.setTextColor(Color.parseColor("#00E5FF"))
                    }
                } else {
                    currentPriceValue = null
                    runOnUiThread {
                        tvLivePrice.text = "Gagal memuat"
                        tvLivePrice.setTextColor(Color.RED)
                    }
                }
            } catch (e: Exception) {
                currentPriceValue = null
                runOnUiThread {
                    tvLivePrice.text = "Error koneksi"
                    tvLivePrice.setTextColor(Color.RED)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(refreshPriceRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshPriceRunnable)
    }

    // ---------- Analisa ----------

    private fun analyzeMarket(apiKey: String, pair: String) {
        progressBar.visibility = View.VISIBLE
        btnAnalyze.isEnabled = false
        tvSignalBox.visibility = View.GONE
        layoutTimeframes.visibility = View.GONE
        tvResult.text = "Sedang menganalisa $imagesPickedCount gambar chart $pair..."

        // Ambil harga sekali di awal agar konsisten antara prompt dan validasi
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
                val generativeModel = GenerativeModel(
                    modelName = "gemini-3.5-flash-lite",
                    apiKey = apiKey
                )

                val promptText = """
                   ROLE:
                   Kamu analis teknikal scalping/intraday yang disiplin. Prioritasmu melindungi modal, bukan memaksa sinyal. WAIT adalah jawaban yang sah dan sering benar.

                   DATA:
                   - Pair: $pair
                   - Harga real-time: $priceText (pakai angka ini persis)
                   - 1 pip = $pip
                   - Jumlah screenshot: $imagesPickedCount (chart MT5; baca timeframe dari pojok chart)

                   LANGKAH ANALISA (kerjakan berurutan):
                   1. Identifikasi timeframe tiap gambar. Jika tidak ada M1/M5, tulis "Chart eksekusi: tidak ada".
                   2. Tren mayor (H1/M30): arah, swing high/low terakhir.
                   3. Tren minor (M5/M1): arah, momentum candle, apakah ada pola reversal (pin bar, engulfing, rejection).
                   4. Level kunci: support/resistance terdekat dari harga live, dan jaraknya dalam pip.
                   5. Cek kelelahan gerak: apakah harga sudah jauh dari level terakhir sehingga rawan pantulan/koreksi?
                   6. Cek konflik: jika tren mayor dan minor berlawanan, jawab WAIT untuk 10 menit.
                   7. Baru tentukan sinyal.

                   ATURAN KETAT:
                   - Entry maksimal 3 pip dari harga real-time.
                   - Scalping: TP 5-15 pip, SL 5-10 pip (XAU/USD boleh lebih lebar). Reward:risk minimal 1:1.5.
                   - SL diletakkan di balik swing/level terdekat, bukan angka acak.
                   - BUY: TP di atas entry, SL di bawah. SELL: kebalikannya.
                   - Tiga horizon boleh berbeda. Jangan menyalin jawaban yang sama kalau alasannya berbeda.
                   - Jangan mengarang level yang tidak terlihat di chart. Jika harga di sumbu chart tidak terbaca, sebutkan.
                   - Jika data kurang (tidak ada chart eksekusi, chart buram, sinyal bertabrakan), jawab WAIT.

                   FORMAT OUTPUT (PERSIS, tanpa markdown, tanpa tanda bintang):

                   PREDIKSI 10 MENIT: (BUY / SELL / WAIT)
                   PREDIKSI 30 MENIT: (BUY / SELL / WAIT)
                   PREDIKSI 60 MENIT: (BUY / SELL / WAIT)

                   KEYAKINAN: (angka 1-10, jujur; 5 ke bawah berarti lemah)
                   STRUKTUR TREN: (Uptrend / Downtrend / Sideways)
                   HARGA ENTRY: (angka)
                   TAKE PROFIT (TP): (angka)
                   STOP LOSS (SL): (angka)
                   
                   RASIO R:R: (contoh 1:1.5)
                   SUPPORT TERDEKAT: (angka)
                   RESISTANCE TERDEKAT: (angka)
                   RISIKO UTAMA: (satu kalimat: apa yang bisa membatalkan skenario ini)
                   INVALIDASI: (kondisi harga yang membuat sinyal gugur)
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
                val clean = hasilAI.replace("*", "") // buang markdown agar regex stabil

                var prediksi10m = extractPrediction(clean, "10 MENIT")
                val prediksi30m = extractPrediction(clean, "30 MENIT")
                val prediksi60m = extractPrediction(clean, "60 MENIT")

                // Validasi entry/TP/SL di sisi aplikasi
                val warnings = validateTrade(clean, prediksi10m, priceValue, pip, pair)
                if (warnings.isNotEmpty() && prediksi10m != "WAIT") {
                    prediksi10m = "WAIT" // sinyal tidak lolos validasi -> jangan dipakai
                }

                updateSignalBox(tvSignalBox, prediksi10m)

                tvTf10m.text = HtmlCompat.fromHtml("<b>10M</b><br>$prediksi10m", HtmlCompat.FROM_HTML_MODE_LEGACY)
                tvTf30m.text = HtmlCompat.fromHtml("<b>30M</b><br>$prediksi30m", HtmlCompat.FROM_HTML_MODE_LEGACY)
                tvTf60m.text = HtmlCompat.fromHtml("<b>60M</b><br>$prediksi60m", HtmlCompat.FROM_HTML_MODE_LEGACY)

                setBoxColor(tvTf10m, prediksi10m)
                setBoxColor(tvTf30m, prediksi30m)
                setBoxColor(tvTf60m, prediksi60m)

                val warningHtml = if (warnings.isNotEmpty()) {
                    "<br><br><b>⚠ VALIDASI GAGAL (sinyal 10M diubah ke WAIT):</b><br>" +
                        warnings.joinToString("<br>") { "• $it" }
                } else ""

                tvResult.text = HtmlCompat.fromHtml(
                    formatTextToHtml(clean) + warningHtml,
                    HtmlCompat.FROM_HTML_MODE_LEGACY
                )

                tvSignalBox.visibility = View.VISIBLE
                layoutTimeframes.visibility = View.VISIBLE

            } catch (e: Exception) {
                tvResult.text = "Gagal menganalisa: ${e.localizedMessage}"
            } finally {
                progressBar.visibility = View.GONE
                btnAnalyze.isEnabled = true
            }
        }
    }

    // ---------- Parsing & validasi ----------

    private fun extractPrediction(text: String, timeframe: String): String {
        val match = Regex("(?i)PREDIKSI\\s+$timeframe\\s*:\\s*(.*)").find(text)
        val result = match?.groupValues?.get(1)?.trim() ?: return "WAIT"
        return when {
            result.contains("BUY", ignoreCase = true) -> "BUY"
            result.contains("SELL", ignoreCase = true) -> "SELL"
            else -> "WAIT"
        }
    }

    private fun extractNumber(text: String, label: String): Double? {
        val match = Regex("(?i)$label[^0-9\\n]*([0-9]+(?:[.,][0-9]+)?)").find(text) ?: return null
        return match.groupValues[1].replace(',', '.').toDoubleOrNull()
    }

    /** Mengembalikan daftar masalah. Kosong = sinyal lolos validasi. */
    private fun validateTrade(
        text: String,
        signal: String,
        price: Double,
        pip: Double,
        pair: String
    ): List<String> {
        if (signal == "WAIT") return emptyList()

        val entry = extractNumber(text, "HARGA ENTRY")
        val tp = extractNumber(text, "TAKE PROFIT")
        val sl = extractNumber(text, "STOP LOSS")

        if (entry == null || tp == null || sl == null) {
            return listOf("Entry/TP/SL tidak terbaca dari jawaban AI.")
        }

        val problems = mutableListOf<String>()
        val isGold = pair.startsWith("XAU")
        val maxTpPips = if (isGold) 60.0 else 30.0
        val maxSlPips = if (isGold) 40.0 else 20.0

        val entryGapPips = abs(entry - price) / pip
        val tpPips = abs(tp - entry) / pip
        val slPips = abs(sl - entry) / pip

        if (entryGapPips > 5) {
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

    private fun updateSignalBox(textView: TextView, signal: String) {
        when (signal) {
            "BUY" -> {
                textView.text = "SINYAL UTAMA (10M): BUY"
                textView.setTextColor(Color.BLACK)
                textView.setBackgroundColor(Color.parseColor("#00C853"))
            }
            "SELL" -> {
                textView.text = "SINYAL UTAMA (10M): SELL"
                textView.setTextColor(Color.WHITE)
                textView.setBackgroundColor(Color.parseColor("#FF3D00"))
            }
            else -> {
                textView.text = "SINYAL UTAMA (10M): WAIT"
                textView.setTextColor(Color.WHITE)
                textView.setBackgroundColor(Color.parseColor("#6C757D"))
            }
        }
    }

    private fun setBoxColor(textView: TextView, signal: String) {
        when (signal) {
            "BUY" -> textView.setBackgroundColor(Color.parseColor("#00C853"))
            "SELL" -> textView.setBackgroundColor(Color.parseColor("#FF3D00"))
            else -> textView.setBackgroundColor(Color.parseColor("#6C757D"))
        }
    }

    private fun formatTextToHtml(text: String): String {
        // Escape dulu agar karakter < > & dari AI tidak merusak HTML
        return TextUtils.htmlEncode(text).replace("\n", "<br>")
    }

    private fun resizeBitmap(bitmap: Bitmap, maxSize: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= maxSize && height <= maxSize) return bitmap
        val ratio = width.toFloat() / height.toFloat()
        val newWidth = if (ratio > 1) maxSize else (maxSize * ratio).toInt()
        val newHeight = if (ratio > 1) (maxSize / ratio).toInt() else maxSize
        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }
}
