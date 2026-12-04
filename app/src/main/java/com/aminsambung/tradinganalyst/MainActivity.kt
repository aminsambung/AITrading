package com.aminsambung.tradinganalyst

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import java.io.InputStream

class MainActivity : AppCompatActivity() {

    // Deklarasi Komponen UI
    private lateinit var etApiKey: EditText
    private lateinit var spinnerPair: Spinner
    private lateinit var ivChartPreview: ImageView
    private lateinit var btnPickImage: Button
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    
    // Komponen Tabel Hasil
    private lateinit var layoutHasilAnalisa: LinearLayout
    private lateinit var tvSignalAction: TextView
    private lateinit var tvTren: TextView
    private lateinit var tvEntry: TextView
    private lateinit var tvTp: TextView
    private lateinit var tvSl: TextView
    private lateinit var tvAlasan: TextView

    private var selectedBitmap: Bitmap? = null

    // Launcher untuk memilih gambar dengan fitur Kompresi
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
                
                // Kompres gambar maksimal 1024px untuk menghemat RAM & kuota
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

        // Inisialisasi View
        etApiKey = findViewById(R.id.etApiKey)
        spinnerPair = findViewById(R.id.spinnerPair)
        ivChartPreview = findViewById(R.id.ivChartPreview)
        btnPickImage = findViewById(R.id.btnPickImage)
        btnAnalyze = findViewById(R.id.btnAnalyze)
        progressBar = findViewById(R.id.progressBar)
        
        layoutHasilAnalisa = findViewById(R.id.layoutHasilAnalisa)
        tvSignalAction = findViewById(R.id.tvSignalAction)
        tvTren = findViewById(R.id.tvTren)
        tvEntry = findViewById(R.id.tvEntry)
        tvTp = findViewById(R.id.tvTp)
        tvSl = findViewById(R.id.tvSl)
        tvAlasan = findViewById(R.id.tvAlasan)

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
        // Tampilkan Loading & Sembunyikan Tabel Lama
        progressBar.visibility = View.VISIBLE
        layoutHasilAnalisa.visibility = View.GONE
        btnAnalyze.isEnabled = false

        lifecycleScope.launch {
            try {
                // Inisialisasi Model AI
                val generativeModel = GenerativeModel(
                    modelName = "gemini-pro-vision",
                    apiKey = apiKey
                )

                // Prompt Ketat agar AI memberikan format yang bisa dibaca Regex
                val promptText = """
                    Bertindaklah sebagai Profesional Trading Analyst khusus scalping & intraday.
                    Analisa pasangan mata uang: $pair.
                    ${if (chartBitmap != null) "Gunakan gambar screenshot chart MT5 terlampir." else ""}
                    
                    BERIKAN OUTPUT HANYA DENGAN FORMAT SEPERTI INI (Jangan tambah kata pengantar atau penutup apapun):
                    BUY/SELL
                    Tren: [Tulis Uptrend/Downtrend/Sideways]
                    Entry: [Angka Spesifik]
                    TP: [Angka Spesifik]
                    SL: [Angka Spesifik]
                    Alasan: [Maksimal 2 kalimat singkat padat]
                """.trimIndent()

                // Panggil API di Background Thread
                val response = withContext(Dispatchers.IO) {
                    val inputContent = content {
                        if (chartBitmap != null) {
                            image(chartBitmap)
                        }
                        text(promptText)
                    }
                    generativeModel.generateContent(inputContent)
                }

                val hasilAI = response.text ?: "ERROR: Tidak ada respons dari AI."
                
                // Tampilkan Hasil ke Tabel
                updateTableUI(hasilAI)

            } catch (e: Exception) {
                // --- TANGKAP ERROR ASLI DAN TAMPILKAN DI TABEL ---
                layoutHasilAnalisa.visibility = View.VISIBLE
                tvSignalAction.text = "SINYAL: ERROR"
                layoutHasilAnalisa.setBackgroundResource(R.drawable.bg_table_sell) // Warna merah
                
                tvTren.text = "-"
                tvEntry.text = "-"
                tvTp.text = "-"
                tvSl.text = "-"
                // Tampilkan pesan error asli dari sistem/Google
                tvAlasan.text = "PESAN ERROR: ${e.localizedMessage ?: e.toString()}"
                
                Toast.makeText(this@MainActivity, "Terjadi kesalahan, cek kotak ALASAN.", Toast.LENGTH_SHORT).show()
            } finally {
                progressBar.visibility = View.GONE
                btnAnalyze.isEnabled = true
            }
        }
    }

    // Fungsi untuk Memasukkan Teks AI ke Tabel & Mewarnai Background
    private fun updateTableUI(hasilAI: String) {
        // 1. Tentukan Sinyal (BUY / SELL / WAIT)
        val isBuy = hasilAI.contains("BUY", ignoreCase = true) && !hasilAI.contains("SELL", ignoreCase = true)
        val isSell = hasilAI.contains("SELL", ignoreCase = true)
        
        if (isBuy) {
            tvSignalAction.text = "SINYAL: BUY"
            layoutHasilAnalisa.setBackgroundResource(R.drawable.bg_table_buy) // Latar Hijau
        } else if (isSell) {
            tvSignalAction.text = "SINYAL: SELL"
            layoutHasilAnalisa.setBackgroundResource(R.drawable.bg_table_sell) // Latar Merah
        } else {
            tvSignalAction.text = "SINYAL: WAIT / NO TRADE"
            layoutHasilAnalisa.setBackgroundResource(R.drawable.bg_table_sell) // Default Merah
        }

        // 2. Parsing Teks AI menggunakan Regex
        val tren = Regex("(?i)Tren:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"
        val entry = Regex("(?i)Entry:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"
        val tp = Regex("(?i)TP:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"
        val sl = Regex("(?i)SL:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"
        val alasan = Regex("(?i)Alasan:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"

        // 3. Masukkan data ke TextViews di dalam Tabel
        tvTren.text = tren
        tvEntry.text = entry
        tvTp.text = tp
        tvSl.text = sl
        tvAlasan.text = alasan

        // 4. Tampilkan Tabel
        layoutHasilAnalisa.visibility = View.VISIBLE
    }

    // Fungsi Helper untuk mengecilkan resolusi gambar (Optimasi RAM)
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
