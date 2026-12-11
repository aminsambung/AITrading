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
import com.google.genai.Client
import com.google.genai.types.Content
import com.google.genai.types.Part
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class MainActivity : AppCompatActivity() {

    // Deklarasi Komponen UI
    private lateinit var etApiKey: EditText
    private lateinit var spinnerPair: Spinner
    private lateinit var spinnerModel: Spinner
    private lateinit var ivChart1: ImageView
    private lateinit var ivChart2: ImageView
    private lateinit var ivChart3: ImageView
    private lateinit var btnPickImage: Button
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    
    private lateinit var layoutHasilAnalisa: LinearLayout
    private lateinit var tvSignalAction: TextView
    private lateinit var tvTren: TextView
    private lateinit var tvEntry: TextView
    private lateinit var tvTp: TextView
    private lateinit var tvSl: TextView
    private lateinit var tvAlasan: TextView

    // Variabel untuk menyimpan 3 gambar
    private var bitmap1: Bitmap? = null
    private var bitmap2: Bitmap? = null
    private var bitmap3: Bitmap? = null
    private var imagesPickedCount = 0

    // Launcher untuk memilih gambar (Multiple Selection)
    private val pickImagesLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            // Reset gambar lama
            bitmap1 = null; bitmap2 = null; bitmap3 = null
            ivChart1.setImageResource(android.R.drawable.ic_menu_gallery)
            ivChart2.setImageResource(android.R.drawable.ic_menu_gallery)
            ivChart3.setImageResource(android.R.drawable.ic_menu_gallery)
            
            // Batasi maksimal 3 gambar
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
                    
                    // Kompres gambar agar ringan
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

        // Inisialisasi View
        etApiKey = findViewById(R.id.etApiKey)
        spinnerPair = findViewById(R.id.spinnerPair)
        spinnerModel = findViewById(R.id.spinnerModel)
        ivChart1 = findViewById(R.id.ivChart1)
        ivChart2 = findViewById(R.id.ivChart2)
        ivChart3 = findViewById(R.id.ivChart3)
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

        // Load API Key tersimpan
        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("GEMINI_API_KEY", ""))

        // Setup Spinner Pair
        val pairs = arrayOf("EUR/USD", "GBP/USD", "XAU/USD", "USD/JPY", "Pair Lain Sesuai Chart")
        spinnerPair.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)

        // Setup Spinner Model AI
        val models = arrayOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-2.5-pro")
        spinnerModel.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, models)

        // Tombol Pilih Gambar (Panggil Multiple Image Picker)
        btnPickImage.setOnClickListener {
            pickImagesLauncher.launch("image/*")
        }

        // Tombol Analisa
        btnAnalyze.setOnClickListener {
            val apiKey = etApiKey.text.toString().trim()
            if (apiKey.isEmpty()) {
                Toast.makeText(this, "Masukkan Gemini API Key terlebih dahulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (bitmap1 == null && bitmap2 == null && bitmap3 == null) {
                Toast.makeText(this, "Pilih minimal 1 gambar chart terlebih dahulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            prefs.edit().putString("GEMINI_API_KEY", apiKey).apply()
            val selectedPair = spinnerPair.selectedItem.toString()
            val selectedModel = spinnerModel.selectedItem.toString()
            
            analyzeMarket(apiKey, selectedPair, selectedModel)
        }
    }

    private fun analyzeMarket(apiKey: String, pair: String, modelName: String) {
        progressBar.visibility = View.VISIBLE
        layoutHasilAnalisa.visibility = View.GONE
        btnAnalyze.isEnabled = false

        lifecycleScope.launch {
            try {
                // Library Java: Gunakan Builder Pattern
                val client = Client.builder().apiKey(apiKey).build()

                // Prompt Multi-Timeframe
                val promptText = """
                    Bertindaklah sebagai Profesional Trading Analyst khusus scalping & intraday.
                    Analisa pasangan mata uang: $pair.
                    Saya melampirkan $imagesPickedCount gambar (kemungkinan kombinasi dari Timeframe M5, M15, dan H1).
                    
                    Tugas Anda: Bandingkan tren di setiap gambar (Multi-Timeframe Analysis).
                    Apakah tren di TF kecil (M5) sejalan dengan TF besar (H1)? 
                    Berikan konfirmasi arah market yang paling kuat.
                    
                    BERIKAN OUTPUT HANYA DENGAN FORMAT SEPERTI INI:
                    BUY/SELL
                    Tren: [Tulis Uptrend/Downtrend/Sideways (Sebutkan TF mana yang paling dominan)]
                    Entry: [Angka]
                    TP: [Angka]
                    SL: [Angka]
                    Alasan: [Maksimal 3 kalimat, jelaskan konfirmasi antar timeframe]
                """.trimIndent()

                val response = withContext(Dispatchers.IO) {
                    val partsList = mutableListOf<Part>()
                    
                    // 1. Tambahkan Teks
                    partsList.add(Part.fromText(promptText))
                    
                    // 2. Tambahkan Gambar 1 (Jika ada)
                    bitmap1?.let {
                        val os = ByteArrayOutputStream()
                        it.compress(Bitmap.CompressFormat.JPEG, 80, os)
                        partsList.add(Part.fromBytes(os.toByteArray(), "image/jpeg"))
                    }
                    // 3. Tambahkan Gambar 2 (Jika ada)
                    bitmap2?.let {
                        val os = ByteArrayOutputStream()
                        it.compress(Bitmap.CompressFormat.JPEG, 80, os)
                        partsList.add(Part.fromBytes(os.toByteArray(), "image/jpeg"))
                    }
                    // 4. Tambahkan Gambar 3 (Jika ada)
                    bitmap3?.let {
                        val os = ByteArrayOutputStream()
                        it.compress(Bitmap.CompressFormat.JPEG, 80, os)
                        partsList.add(Part.fromBytes(os.toByteArray(), "image/jpeg"))
                    }

                    // 5. Buat Content
                    val content = Content.fromParts(*partsList.toTypedArray())

                    // 6. Panggil API (Positional Arguments)
                    client.models.generateContent(
                        modelName, // Parameter 1
                        content,   // Parameter 2
                        null       // Parameter 3
                    )
                }

                // PERBAIKAN: response.text (tanpa kurung)
                val hasilAI = response.text() ?: "ERROR: Tidak ada respons."
                updateTableUI(hasilAI)

            } catch (e: Exception) {
                layoutHasilAnalisa.visibility = View.VISIBLE
                tvSignalAction.text = "SINYAL: ERROR"
                layoutHasilAnalisa.setBackgroundResource(R.drawable.bg_table_sell)
                tvTren.text = "-"; tvEntry.text = "-"; tvTp.text = "-"; tvSl.text = "-"
                tvAlasan.text = "PESAN ERROR: ${e.localizedMessage ?: e.toString()}"
                Toast.makeText(this@MainActivity, "Cek kotak ALASAN untuk detail.", Toast.LENGTH_SHORT).show()
            } finally {
                progressBar.visibility = View.GONE
                btnAnalyze.isEnabled = true
            }
        }
    }

    private fun updateTableUI(hasilAI: String) {
        val isBuy = hasilAI.contains("BUY", ignoreCase = true) && !hasilAI.contains("SELL", ignoreCase = true)
        val isSell = hasilAI.contains("SELL", ignoreCase = true)
        
        if (isBuy) {
            tvSignalAction.text = "SINYAL: BUY"
            layoutHasilAnalisa.setBackgroundResource(R.drawable.bg_table_buy)
        } else if (isSell) {
            tvSignalAction.text = "SINYAL: SELL"
            layoutHasilAnalisa.setBackgroundResource(R.drawable.bg_table_sell)
        } else {
            tvSignalAction.text = "SINYAL: WAIT / NO TRADE"
            layoutHasilAnalisa.setBackgroundResource(R.drawable.bg_table_sell)
        }

        val tren = Regex("(?i)Tren:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"
        val entry = Regex("(?i)Entry:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"
        val tp = Regex("(?i)TP:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"
        val sl = Regex("(?i)SL:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"
        val alasan = Regex("(?i)Alasan:\\s*(.*)").find(hasilAI)?.groupValues?.get(1)?.trim() ?: "-"

        tvTren.text = tren
        tvEntry.text = entry
        tvTp.text = tp
        tvSl.text = sl
        tvAlasan.text = alasan
        layoutHasilAnalisa.visibility = View.VISIBLE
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
