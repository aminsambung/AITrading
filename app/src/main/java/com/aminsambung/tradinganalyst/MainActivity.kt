package com.aminsambung.tradinganalyst

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
            val inputStream = contentResolver.openInputStream(it)
            selectedBitmap = BitmapFactory.decodeStream(inputStream)
            ivChartPreview.setImageBitmap(selectedBitmap)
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

        // Muat API Key yang tersimpan
        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("GEMINI_API_KEY", ""))

        // Setup Pilihan Pair
        val pairs = arrayOf("EUR/USD (Scalping M1/M5)", "GBP/USD (Scalping M1/M5)", "XAU/USD (Gold)", "USD/JPY", "Pair Lain Sesuai Chart")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)
        spinnerPair.adapter = adapter

        btnPickImage.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        btnAnalyze.setOnClickListener {
            val apiKey = etApiKey.text.toString().trim()
            if (apiKey.isEmpty()) {
                Toast.makeText(this, "Masukkan Gemini API Key terlebih dahulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Simpan API Key agar tidak perlu ketik ulang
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
                    modelName = "gemini-3.5-flash-lite",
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
                tvResult.text = "Gagal menganalisa: ${e.localizedMessage}\n\nPastikan koneksi internet stabil dan API Key valid."
            } finally {
                progressBar.visibility = View.GONE
                btnAnalyze.isEnabled = true
            }
        }
    }
}
