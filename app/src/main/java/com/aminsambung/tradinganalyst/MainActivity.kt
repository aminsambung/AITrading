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
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private lateinit var btnLogout: ImageButton // Tambahan untuk Logout

    private var bitmap1: Bitmap? = null
    private var bitmap2: Bitmap? = null
    private var bitmap3: Bitmap? = null
    private var imagesPickedCount = 0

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
        btnLogout = findViewById(R.id.btnLogout) // Inisialisasi tombol Logout

        // Cek Status Koneksi
        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("GEMINI_API_KEY", "")
        
        if (!apiKey.isNullOrEmpty()) {
            tvConnectionStatus.text = "Terhubung"
            tvConnectionStatus.setTextColor(Color.parseColor("#00C853")) // Hijau
        } else {
            tvConnectionStatus.text = "Tidak Terhubung"
            tvConnectionStatus.setTextColor(Color.RED)
        }

        // Logika Tombol Ganti API Key (Logout)
        btnLogout.setOnClickListener {
            // Hapus API Key dari penyimpanan
            prefs.edit().remove("GEMINI_API_KEY").apply()
            
            Toast.makeText(this, "API Key dihapus. Silakan login ulang.", Toast.LENGTH_SHORT).show()
            
            // Pindah kembali ke halaman Login
            val intent = Intent(this, LoginActivity::class.java)
            startActivity(intent)
            finish() // Tutup Dashboard agar tidak bisa di-back
        }

        val pairs = arrayOf("EUR/USD (Scalping M1/M5)", "GBP/USD (Scalping M1/M5)", "XAU/USD (Gold)", "USD/JPY")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)
        spinnerPair.adapter = adapter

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

    private fun analyzeMarket(apiKey: String, pair: String) {
        progressBar.visibility = View.VISIBLE
        btnAnalyze.isEnabled = false
        tvResult.text = "Sedang menganalisa $imagesPickedCount gambar chart $pair..."

        lifecycleScope.launch {
            try {
                val generativeModel = GenerativeModel(
                    modelName = "gemini-3.5-flash-lite",
                    apiKey = apiKey
                )

                val promptText = """
                    Bertindaklah sebagai Profesional Trading Analyst khusus scalping & intraday.
                    Analisa pasangan mata uang: $pair.
                    Saya melampirkan $imagesPickedCount gambar screenshot chart MT5.
                    
                    Tugas Anda: Lakukan Multi-Timeframe Analysis.
                    Berikan output dengan format:
                    1. STRUKTUR TREN: (Uptrend / Downtrend / Sideways)
                    2. SINYAL AKSI: (BUY / SELL / WAIT)
                    3. HARGA ENTRY: (Angka)
                    4. TAKE PROFIT (TP): (Angka)
                    5. STOP LOSS (SL): (Angka)
                    6. ALASAN TEKNIKAL: (Maksimal 3 poin padat)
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

                tvResult.text = response.text ?: "Tidak ada respons dari AI."
            } catch (e: Exception) {
                tvResult.text = "Gagal menganalisa: ${e.localizedMessage}"
            } finally {
                progressBar.visibility = View.GONE
                btnAnalyze.isEnabled = true
            }
        }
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
