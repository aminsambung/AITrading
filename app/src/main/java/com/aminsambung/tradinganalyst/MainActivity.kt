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

    private lateinit var etApiKey: EditText
    private lateinit var spinnerPair: Spinner
    private lateinit var ivChartPreview: ImageView
    private lateinit var btnPickImage: Button
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvResult: TextView

    private var selectedBitmap: Bitmap? = null

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            try {
                val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, it))
                } else {
                    val inputStream = contentResolver.openInputStream(it)
                    BitmapFactory.decodeStream(inputStream)
                }
                
                // Kecilkan gambar agar aman
                selectedBitmap = resizeBitmap(bitmap, 1024)
                ivChartPreview.setImageBitmap(selectedBitmap)
            } catch (e: Exception) {
                Toast.makeText(this, "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etApiKey = findViewById(R.id.etApiKey)
        spinnerPair = findViewById(R.id.spinnerPair)
        ivChartPreview = findViewById(R.id.ivChartPreview)
        btnPickImage = findViewById(R.id.btnPickImage)
        btnAnalyze = findViewById(R.id.btnAnalyze)
        progressBar = findViewById(R.id.progressBar)
        tvResult = findViewById(R.id.tvResult)

        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("GEMINI_API_KEY", ""))

        val pairs = arrayOf("EUR/USD (Scalping M1/M5)", "GBP/USD (Scalping M1/M5)", "XAU/USD (Gold)", "USD/JPY", "Pair Lain Sesuai Chart")
        spinnerPair.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)

        btnPickImage.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        btnAnalyze.setOnClickListener {
            val apiKey = etApiKey.text.toString().trim()
            if (apiKey.isEmpty()) {
                Toast.makeText(this, "Masukkan Gemini API Key terlebih dahulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            prefs.edit().putString("GEMINI_API_KEY", apiKey).apply()
            val selectedPair = spinnerPair.selectedItem.toString()
            analyzeMarket(apiKey, selectedPair, selectedBitmap)
        }
    }

    private fun analyzeMarket(apiKey: String, pair: String, chartBitmap: Bitmap?) {
        progressBar.visibility = View.VISIBLE
        btnAnalyze.isEnabled = false
        tvResult.text = "Sedang menganalisa struktur pasar & indikator..."

        lifecycleScope.launch {
            try {
                val generativeModel = GenerativeModel(
                    modelName = "gemini-1.5-flash", // Model stabil
                    apiKey = apiKey
                )

                val promptText = """
                    Bertindaklah sebagai Profesional Trading Analyst khusus scalping & intraday.
                    Analisa pasangan mata uang: $pair.
                    ${if (chartBitmap != null) "Gunakan gambar screenshot chart MT5 terlampir sebagai acuan utama harga dan indikator (EMA, RSI, Stochastic, Support/Resistance)." else "Berikan analisa struktur pasar terkini."}
                    
                    Berikan output langsung, tegas, dan terstruktur dengan format:
                    1. STRUKTUR TREN: (Uptrend / Downtrend / Sideways)
                    2. SINYAL AKSI: (BUY / SELL / WAIT)
                    3. HARGA ENTRY: (Angka spesifik)
                    4. TAKE PROFIT (TP): (TP1 & TP2)
                    5. STOP LOSS (SL): (Angka spesifik)
                    6. ALASAN TEKNIKAL SINGKAT: (Maksimal 3 poin padat)
                """.trimIndent()

                val response = withContext(Dispatchers.IO) {
                    val inputContent = content {
                        if (chartBitmap != null) {
                            image(chartBitmap)
                        }
                        text(promptText)
                    }
                    generativeModel.generateContent(inputContent)
                }

                tvResult.text = response.text ?: "Tidak ada respons dari AI."
            } catch (e: Exception) {
                Log.e("GeminiError", "Error: ", e)
                tvResult.text = "Gagal menganalisa: ${e.localizedMessage}\n\nPastikan koneksi internet stabil dan API Key valid."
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
