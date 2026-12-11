package com.aminsambung.tradinganalyst

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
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

    // 1. Deklarasi Semua Komponen UI
    private lateinit var etApiKey: EditText
    private lateinit var spinnerPair: Spinner
    private lateinit var ivChart1: ImageView
    private lateinit var ivChart2: ImageView
    private lateinit var ivChart3: ImageView
    private lateinit var btnPickImage: Button
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    
    // Ini variabel yang sebelumnya hilang
    private lateinit var tvResult: TextView 

    // 2. Variabel untuk menyimpan gambar
    private var bitmap1: Bitmap? = null
    private var bitmap2: Bitmap? = null
    private var bitmap3: Bitmap? = null
    private var imagesPickedCount = 0

    // 3. Launcher untuk memilih gambar
    private val pickImagesLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            // Reset gambar lama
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
                    
                    // Kecilkan gambar agar ringan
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

        // 4. Inisialisasi Semua Komponen UI (Termasuk tvResult)
        etApiKey = findViewById(R.id.etApiKey)
        spinnerPair = findViewById(R.id.spinnerPair)
        ivChart1 = findViewById(R.id.ivChart1)
        ivChart2 = findViewById(R.id.ivChart2)
        ivChart3 = findViewById(R.id.ivChart3)
        btnPickImage = findViewById(R.id.btnPickImage)
        btnAnalyze = findViewById(R.id.btnAnalyze)
        progressBar = findViewById(R.id.progressBar)
        tvResult = findViewById(R.id.tvResult) // Inisialisasi tvResult

        // Load API Key
        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("GEMINI_API_KEY", ""))

        // Setup Spinner
        val pairs = arrayOf("EUR/USD", "GBP/USD", "XAU/USD", "USD/JPY", "Pair Lain Sesuai Chart")
        spinnerPair.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)

        // Tombol Pilih Gambar
        btnPickImage.setOnClickListener {
            pickImagesLauncher.launch("image/*")
        }

        // Tombol Analisa
        btnAnalyze.setOnClickListener {
            val apiKey = etApiKey.text.toString().trim()
            if (apiKey.isEmpty()) {
                Toast.makeText(this, "Masukkan API Key!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (bitmap1 == null && bitmap2 == null && bitmap3 == null) {
                Toast.makeText(this, "Pilih minimal 1 gambar chart!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Simpan API Key
            prefs.edit().putString("GEMINI_API_KEY", apiKey).apply()
            val selectedPair = spinnerPair.selectedItem.toString()
            
            analyzeMarket(apiKey, selectedPair)
        }
    }

    private fun analyzeMarket(apiKey: String, pair: String) {
        progressBar.visibility = View.VISIBLE
        tvResult.text = "Sedang menganalisa chart $pair..."
        btnAnalyze.isEnabled = false

        lifecycleScope.launch {
            try {
                // MENGGUNAKAN LIBRARY LAMA YANG STABIL
                val generativeModel = GenerativeModel(
                    modelName = "gemini-1.5-flash",
                    apiKey = apiKey
                )

                val promptText = """
                    Bertindaklah sebagai Profesional Trading Analyst.
                    Analisa pasangan mata uang: $pair.
                    Saya melampirkan $imagesPickedCount gambar chart (M5, M15, H1).
                    
                    Berikan sinyal trading dengan format teks biasa seperti ini:
                    Sinyal: [BUY/SELL]
                    Tren: [Uptrend/Downtrend/Sideways]
                    Entry: [Angka]
                    TP: [Angka]
                    SL: [Angka]
                    Alasan: [Penjelasan singkat maksimal 2 kalimat]
                """.trimIndent()

                val response = withContext(Dispatchers.IO) {
                    val inputContent = content {
                        text(promptText)
                        // Masukkan gambar yang ada
                        bitmap1?.let { image(it) }
                        bitmap2?.let { image(it) }
                        bitmap3?.let { image(it) }
                    }
                    generativeModel.generateContent(inputContent)
                }

                // Tampilkan Hasil
                tvResult.text = response.text ?: "ERROR: Tidak ada respons dari AI."

            } catch (e: Exception) {
                Log.e("GeminiError", "Error: ", e)
                tvResult.text = "TERJADI KESALAHAN:\n${e.localizedMessage ?: e.toString()}"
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
