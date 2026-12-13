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
import java.text.DecimalFormat
import java.util.Locale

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

    // Variabel untuk Auto-Refresh dan menyimpan harga terakhir
    private val handler = Handler(Looper.getMainLooper())
    private var currentPrice = "Memuat..."
    private var currentPair = "EUR/USD"
    
    // GANTI DENGAN API KEY TWELVE DATA ANDA
    private val TWELVE_DATA_API_KEY = "b5da550c9eca49dbb9dfc4049055d92d"

    // Runnable untuk Auto-Refresh setiap 15 detik
    private val refreshPriceRunnable = object : Runnable {
        override fun run() {
            fetchLivePrice(currentPair)
            handler.postDelayed(this, 15000) // 15.000 ms = 15 detik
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
            
            val limit = if (uris.size > 3) 3 else uris.size
            imagesPickedCount = limit

            for (i in 0 until limit) {
                try {
                    val uri = uris[i]
                    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri))
                    } else {
                        val inputStream = contentResolver.openInputStream(uri)
                        BitmapFactory.decodeStream(inputStream)
                    }
                    val resized = resizeBitmap(bitmap, 1024)
                    when (i) {
                        0 -> { bitmap1 = resized; ivChart1.setImageBitmap(resized) }
                        1 -> { bitmap2 = resized; ivChart2.setImageBitmap(resized) }
                        2 -> { bitmap3 = resized; ivChart3.setImageBitmap(resized) }
                    }
                } catch (e: Exception) {
                    Toast.makeText(this, "Gagal memuat gambar ke-${i+1}", Toast.LENGTH_SHORT).show()
                }
            }
            Toast.makeText(this, "$limit Gambar berhasil dimuat.", Toast.LENGTH_SHORT).show()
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
            val intent = Intent(this, LoginActivity::class.java)
            startActivity(intent)
            finish()
        }

        val pairs = arrayOf("EUR/USD", "GBP/USD", "XAU/USD", "USD/JPY")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)
        spinnerPair.adapter = adapter

        currentPair = pairs[0]
        fetchLivePrice(currentPair)

        spinnerPair.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                currentPair = pairs[position]
                fetchLivePrice(currentPair)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        btnPickImage.setOnClickListener {
            pickImagesLauncher.launch("image/*")
        }

        btnAnalyze.setOnClickListener {
            if (apiKey.isNullOrEmpty()) {
                Toast.makeText(this, "API Key tidak ditemukan. Silakan login ulang.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (bitmap1 == null && bitmap2 == null && bitmap3 == null) {
                Toast.makeText(this, "Pilih minimal 1 gambar chart!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val selectedPair = spinnerPair.selectedItem.toString()
            analyzeMarket(apiKey, selectedPair)
        }
    }

    // --- FUNGSI AUTO-REFRESH HARGA ---
    private fun fetchLivePrice(pair: String) {
        // Jangan ubah teks jadi "Memuat..." jika sedang auto-refresh agar tidak berkedip
        if (currentPrice == "Memuat...") {
            tvLivePrice.text = "Memuat..."
        }
        
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = URL("https://api.twelvedata.com/price?symbol=$pair&apikey=$TWELVE_DATA_API_KEY")
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val jsonObject = JSONObject(response)
                
                if (jsonObject.has("price")) {
                    val rawPrice = jsonObject.getString("price")
                    // Format harga agar rapi (2 angka di belakang koma)
                    val formattedPrice = try {
                        val df = DecimalFormat("#,##0.00")
                        df.format(rawPrice.toDouble())
                    } catch (e: Exception) {
                        rawPrice
                    }
                    
                    currentPrice = "$$formattedPrice"
                    runOnUiThread {
                        tvLivePrice.text = currentPrice
                        tvLivePrice.setTextColor(Color.parseColor("#00E5FF"))
                    }
                } else {
                    currentPrice = "Gagal"
                    runOnUiThread {
                        tvLivePrice.text = "Gagal memuat"
                        tvLivePrice.setTextColor(Color.RED)
                    }
                }
            } catch (e: Exception) {
                currentPrice = "Error"
                runOnUiThread {
                    tvLivePrice.text = "Error koneksi"
                    tvLivePrice.setTextColor(Color.RED)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Mulai Auto-Refresh saat aplikasi dibuka
        handler.post(refreshPriceRunnable)
    }

    override fun onPause() {
        super.onPause()
        // Hentikan Auto-Refresh saat aplikasi ditinggalkan agar hemat kuota & baterai
        handler.removeCallbacks(refreshPriceRunnable)
    }

    private fun analyzeMarket(apiKey: String, pair: String) {
        progressBar.visibility = View.VISIBLE
        btnAnalyze.isEnabled = false
        tvSignalBox.visibility = View.GONE 
        layoutTimeframes.visibility = View.GONE 
        tvResult.text = "Sedang menganalisa $imagesPickedCount gambar chart $pair..."

        lifecycleScope.launch {
            try {
                val generativeModel = GenerativeModel(
                    modelName = "gemini-3.5-flash-lite",
                    apiKey = apiKey
                )

                // PROMPT DIPERBARUI: Memasukkan Harga Real-time ke dalam analisa AI
                val promptText = """
                    Bertindaklah sebagai Profesional Trading Analyst khusus scalping & intraday.
                    Analisa pasangan mata uang: $pair.
                    
                    PENTING: Harga real-time saat ini adalah $currentPrice.
                    Saya melampirkan $imagesPickedCount gambar screenshot chart MT5.
                    
                    Tugas Anda: Lakukan analisa prediksi multi-waktu (10 menit, 30 menit, dan 60 menit ke depan) berdasarkan gambar chart dan harga real-time di atas.
                    Berikan output dengan format PERSIS seperti ini:
                    
                    PREDIKSI 10 MENIT: (BUY / SELL / WAIT)
                    PREDIKSI 30 MENIT: (BUY / SELL / WAIT)
                    PREDIKSI 60 MENIT: (BUY / SELL / WAIT)
                    
                    STRUKTUR TREN: (Uptrend / Downtrend / Sideways)
                    HARGA ENTRY: (Angka)
                    TAKE PROFIT (TP): (Angka)
                    STOP LOSS (SL): (Angka)
                    ALASAN TEKNIKAL: (Maksimal 3 poin padat)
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
                
                val prediksi10m = extractPrediction(hasilAI, "10 MENIT")
                val prediksi30m = extractPrediction(hasilAI, "30 MENIT")
                val prediksi60m = extractPrediction(hasilAI, "60 MENIT")

                updateSignalBox(tvSignalBox, prediksi10m)
                
                tvTf10m.text = HtmlCompat.fromHtml("<b>10M</b><br>$prediksi10m", HtmlCompat.FROM_HTML_MODE_LEGACY)
                tvTf30m.text = HtmlCompat.fromHtml("<b>30M</b><br>$prediksi30m", HtmlCompat.FROM_HTML_MODE_LEGACY)
                tvTf60m.text = HtmlCompat.fromHtml("<b>60M</b><br>$prediksi60m", HtmlCompat.FROM_HTML_MODE_LEGACY)
                
                setBoxColor(tvTf10m, prediksi10m)
                setBoxColor(tvTf30m, prediksi30m)
                setBoxColor(tvTf60m, prediksi60m)

                tvResult.text = formatTextForDisplay(hasilAI)
                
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

    private fun extractPrediction(hasilAI: String, timeframe: String): String {
        val regex = Regex("(?i)PREDIKSI $timeframe:\\s*(.*)").find(hasilAI)
        val result = regex?.groupValues?.get(1)?.trim() ?: "WAIT"
        return if (result.contains("BUY", ignoreCase = true)) "BUY"
               else if (result.contains("SELL", ignoreCase = true)) "SELL"
               else "WAIT"
    }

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

    private fun formatTextForDisplay(text: String): android.text.Spanned {
        var htmlText = text.replace("**", "<b>", false).replace("**", "</b>", false)
        htmlText = htmlText.replace(Regex("\\*([^*]+)\\*"), "<i>$1</i>")
        htmlText = htmlText.replace("\n", "<br>")
        return HtmlCompat.fromHtml(htmlText, HtmlCompat.FROM_HTML_MODE_LEGACY)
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
