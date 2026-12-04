package com.aminsambung.tradinganalyst

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
import java.io.InputStream

class MainActivity : AppCompatActivity() {

    private lateinit var etApiKey: EditText
    private lateinit var spinnerPair: Spinner
    private lateinit var ivChartPreview: ImageView
    private lateinit var btnPickImage: Button
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvSignalAction: TextView // Kotak Sinyal Baru
    private lateinit var tvResult: TextView

    private var selectedBitmap: Bitmap? = null

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            try {
                val inputStream: InputStream? = contentResolver.openInputStream(it)
                selectedBitmap = BitmapFactory.decodeStream(inputStream)
                ivChartPreview.setImageBitmap(selectedBitmap)
                inputStream?.close()
            } catch (e: Exception) {
                Toast.makeText(this, "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Inisialisasi semua View
        etApiKey = findViewById(R.id.etApiKey)
        spinnerPair = findViewById(R.id.spinnerPair)
        ivChartPreview = findViewById(R.id.ivChartPreview)
        btnPickImage = findViewById(R.id.btnPickImage)
        btnAnalyze = findViewById(R.id.btnAnalyze)
        progressBar = findViewById(R.id.progressBar)
        tvSignalAction = findViewById(R.id.tvSignalAction) // Inisialisasi kotak sinyal
        tvResult = findViewById(R.id.tvResult)

        // Muat API Key yang tersimpan
        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("GEMINI_API_KEY", ""))

        // Setup Pilihan Pair
        val pairs = arrayOf(
            "EUR/USD (Scalping M1/M5)", 
            "GBP/USD (Scalping M1/M5)", 
            "XAU/USD (Gold)", 
            "USD/JPY", 
            "Pair Lain Sesuai Chart"
        )
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)
        spinnerPair.adapter = adapter

        // Tombol Pilih Gambar
        btnPickImage.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        // Tombol Analisa
        btnAnalyze.setOnClickListener {
            val apiKey = etApiKey.text.toString().trim()
            if (apiKey.isEmpty()) {
                Toast.makeText(this, "Masukkan Gemini API Key terlebih dahulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Simpan API Key
            prefs.edit().putString("GEMINI_API_KEY", apiKey).apply()

            val selectedPair = spinnerPair.selectedItem.toString()
            analyzeMarket(apiKey, selectedPair, selectedBitmap)
        }
    }

    private fun analyzeMarket(apiKey: String, pair: String, chartBitmap: Bitmap?) {
        // Tampilkan Loading & Sembunyikan Hasil Lama
        progressBar.visibility = View.VISIBLE
        tvSignalAction.visibility = View.GONE 
        btnAnalyze.isEnabled = false
        tvResult.text = "Sedang menganalisa struktur pasar & indikator..."

        lifecycleScope.launch {
            try {
                // PERBAIKAN: Gunakan model yang valid (gemini-1.5-flash)
                val generativeModel = GenerativeModel(
                    modelName = "gemini-1.5-flash",
                    apiKey = apiKey
                )

                val promptText = """
                    Bertindaklah sebagai Profesional Trading Analyst khusus scalping & intraday.
                    Analisa pasangan mata uang: $pair.
                    ${if (chartBitmap != null) "Gunakan gambar screenshot chart MT5 terlampir sebagai acuan utama harga dan indikator (EMA, RSI, Stochastic, Support/Resistance)." else "Berikan analisa struktur pasar terkini."}
                    
                    Berikan output langsung, tegas, dan terstruktur dengan format PERSIS seperti ini:
                    1. STRUKTUR TREN: (Uptrend / Downtrend / Sideways)
                    2. SINYAL AKSI: (HANYA TULIS "BUY" ATAU "SELL" ATAU "WAIT" TANPA KATA LAIN)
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

                val hasilAI = response.text ?: "Tidak ada respons dari AI."
                
                // Tampilkan Teks Hasil Analisa
                tvResult.text = hasilAI
                
                // Tampilkan Kotak Sinyal Warna-warni
                tampilkanSinyal(hasilAI)

            } catch (e: Exception) {
                tvResult.text = "Gagal menganalisa: ${e.localizedMessage}\n\nPastikan koneksi internet stabil dan API Key valid."
            } finally {
                progressBar.visibility = View.GONE
                btnAnalyze.isEnabled = true
            }
        }
    }

    // FUNGSI BARU: Untuk mengatur warna kotak sinyal
    private fun tampilkanSinyal(hasilAI: String) {
        val hasilUpper = hasilAI.uppercase()

        if (hasilUpper.contains("SINYAL AKSI: BUY") || hasilUpper.contains("BUY")) {
            // Kotak Hijau untuk BUY
            tvSignalAction.setBackgroundResource(R.drawable.bg_signal_buy)
            tvSignalAction.text = "SINYAL: BUY"
            tvSignalAction.setTextColor(Color.BLACK)
            
        } else if (hasilUpper.contains("SINYAL AKSI: SELL") || hasilUpper.contains("SELL")) {
            // Kotak Merah untuk SELL
            tvSignalAction.setBackgroundResource(R.drawable.bg_signal_sell)
            tvSignalAction.text = "SINYAL: SELL"
            tvSignalAction.setTextColor(Color.WHITE)
            
        } else {
            // Kotak Abu-abu / Merah Tua untuk WAIT / NO TRADE
            tvSignalAction.setBackgroundResource(R.drawable.bg_signal_sell)
            tvSignalAction.text = "SINYAL: WAIT / NO TRADE"
            tvSignalAction.setTextColor(Color.WHITE)
        }

        // Tampilkan Kotak Sinyal
        tvSignalAction.visibility = View.VISIBLE
    }
}
