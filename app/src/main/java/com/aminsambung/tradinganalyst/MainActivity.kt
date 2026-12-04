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

    private lateinit var etApiKey: EditText
    private lateinit var spinnerPair: Spinner
    private lateinit var spinnerModel: Spinner
    private lateinit var ivChartPreview: ImageView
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

        etApiKey = findViewById(R.id.etApiKey)
        spinnerPair = findViewById(R.id.spinnerPair)
        spinnerModel = findViewById(R.id.spinnerModel)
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

        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("GEMINI_API_KEY", ""))

        // Setup Spinner Pair
        val pairs = arrayOf("EUR/USD", "GBP/USD", "XAU/USD", "USD/JPY", "Pair Lain Sesuai Chart")
        spinnerPair.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)

        // Setup Spinner Model AI
        val models = arrayOf(
            "gemini-2.5-flash",     // Terbaru & Cepat
            "gemini-2.0-flash",     // Alternatif Cepat
            "gemini-2.5-pro"        // Paling Pintar
        )
        spinnerModel.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, models)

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
            val selectedModel = spinnerModel.selectedItem.toString()
            
            analyzeMarket(apiKey, selectedPair, selectedModel, selectedBitmap)
        }
    }

    private fun analyzeMarket(apiKey: String, pair: String, modelName: String, chartBitmap: Bitmap?) {
        progressBar.visibility = View.VISIBLE
        layoutHasilAnalisa.visibility = View.GONE
        btnAnalyze.isEnabled = false

        lifecycleScope.launch {
            try {
                // PERBAIKAN 1: Menggunakan Builder Pattern untuk Java Library
                val client = Client.builder().apiKey(apiKey).build()

                val promptText = """
                    Bertindaklah sebagai Profesional Trading Analyst khusus scalping & intraday.
                    Analisa pasangan mata uang: $pair.
                    ${if (chartBitmap != null) "Gunakan gambar screenshot chart MT5 terlampir." else ""}
                    
                    BERIKAN OUTPUT HANYA DENGAN FORMAT SEPERTI INI:
                    BUY/SELL
                    Tren: [Uptrend/Downtrend/Sideways]
                    Entry: [Angka]
                    TP: [Angka]
                    SL: [Angka]
                    Alasan: [Maksimal 2 kalimat]
                """.trimIndent()

                val response = withContext(Dispatchers.IO) {
                    // 1. Siapkan daftar Part (Teks + Gambar)
                    val partsList = mutableListOf<Part>()
                    partsList.add(Part.fromText(promptText))
                    
                    if (chartBitmap != null) {
                        val outputStream = ByteArrayOutputStream()
                        chartBitmap.compress(Bitmap.CompressFormat.JPEG, 80, outputStream)
                        val imageBytes = outputStream.toByteArray()
                        partsList.add(Part.fromBytes(imageBytes, "image/jpeg"))
                    }

                    // 2. Buat Content menggunakan fromParts
                    val content = Content.fromParts(*partsList.toTypedArray())

                    // 3. Panggil generateContent (Positional Arguments)
                    client.models.generateContent(
                        modelName, // Parameter 1: Nama Model
                        content,   // Parameter 2: Content
                        null       // Parameter 3: Config
                    )
                }

                // PERBAIKAN 2: Ambil teks tanpa tanda kurung ()
                val hasilAI = response.text ?: "ERROR: Tidak ada respons."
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
