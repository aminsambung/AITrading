package com.aminsambung.tradinganalyst

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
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
    private lateinit var ivChart1: ImageView
    private lateinit var ivChart2: ImageView
    private lateinit var ivChart3: ImageView
    private lateinit var btnPickImage: Button
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvConnectionStatus: TextView // Indikator Koneksi
    
    private lateinit var layoutHasilAnalisa: LinearLayout
    private lateinit var tvSignalAction: TextView
    private lateinit var tvTren: TextView
    private lateinit var tvEntry: TextView
    private lateinit var tvTp: TextView
    private lateinit var tvSl: TextView
    private lateinit var tvAlasan: TextView

    private var bitmap1: Bitmap? = null
    private var bitmap2: Bitmap? = null
    private var bitmap3: Bitmap? = null
    private var imagesPickedCount = 0

    // Broadcast Receiver untuk memantau perubahan jaringan
    private val networkReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            updateNetworkStatus()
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

        etApiKey = findViewById(R.id.etApiKey)
        spinnerPair = findViewById(R.id.spinnerPair)
        spinnerModel = findViewById(R.id.spinnerModel)
        ivChart1 = findViewById(R.id.ivChart1)
        ivChart2 = findViewById(R.id.ivChart2)
        ivChart3 = findViewById(R.id.ivChart3)
        btnPickImage = findViewById(R.id.btnPickImage)
        btnAnalyze = findViewById(R.id.btnAnalyze)
        progressBar = findViewById(R.id.progressBar)
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus) // Inisialisasi Indikator Koneksi
        
        layoutHasilAnalisa = findViewById(R.id.layoutHasilAnalisa)
        tvSignalAction = findViewById(R.id.tvSignalAction)
        tvTren = findViewById(R.id.tvTren)
        tvEntry = findViewById(R.id.tvEntry)
        tvTp = findViewById(R.id.tvTp)
        tvSl = findViewById(R.id.tvSl)
        tvAlasan = findViewById(R.id.tvAlasan)

        val prefs = getSharedPreferences("TradingPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("GEMINI_API_KEY", ""))

        val pairs = arrayOf("EUR/USD", "GBP/USD", "XAU/USD", "USD/JPY", "Pair Lain Sesuai Chart")
        spinnerPair.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)

        val models = arrayOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-2.5-pro")
        spinnerModel.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, models)

        btnPickImage.setOnClickListener {
            pickImagesLauncher.launch("image/*")
        }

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
            
            // Cek koneksi sebelum analisa
            if (!isNetworkAvailable()) {
                Toast.makeText(this, "Tidak ada koneksi internet!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            prefs.edit().putString("GEMINI_API_KEY", apiKey).apply()
            val selectedPair = spinnerPair.selectedItem.toString()
            val selectedModel = spinnerModel.selectedItem.toString()
            
            analyzeMarket(apiKey, selectedPair, selectedModel)
        }
        
        // Panggil pemeriksaan status koneksi saat aplikasi pertama kali dibuka
        updateNetworkStatus()
    }

    // Fungsi untuk mengecek status koneksi di awal
    private fun updateNetworkStatus() {
        if (isNetworkAvailable()) {
            tvConnectionStatus.text = "Terhubung"
            tvConnectionStatus.setTextColor(Color.parseColor("#00C853")) // Warna Hijau
        } else {
            tvConnectionStatus.text = "Terputus"
            tvConnectionStatus.setTextColor(Color.RED) // Warna Merah
        }
    }

    // Fungsi untuk memeriksa ketersediaan jaringan
    private fun isNetworkAvailable(): Boolean {
        val connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val network = connectivityManager.activeNetwork ?: return false
            val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            val networkInfo = connectivityManager.activeNetworkInfo ?: return false
            return networkInfo.isConnected
        }
    }

    // Daftarkan receiver saat aplikasi dibuka
    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION)
        registerReceiver(networkReceiver, filter)
    }

    // Hapus receiver saat aplikasi ditinggalkan agar tidak boros baterai
    override fun onPause() {
        super.onPause()
        unregisterReceiver(networkReceiver)
    }

    private fun analyzeMarket(apiKey: String, pair: String, modelName: String) {
        progressBar.visibility = View.VISIBLE
        layoutHasilAnalisa.visibility = View.GONE
        btnAnalyze.isEnabled = false

        lifecycleScope.launch {
            try {
                val client = Client.builder().apiKey(apiKey).build()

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
                    partsList.add(Part.fromText(promptText))
                    
                    bitmap1?.let {
                        val os = ByteArrayOutputStream()
                        it.compress(Bitmap.CompressFormat.JPEG, 80, os)
                        partsList.add(Part.fromBytes(os.toByteArray(), "image/jpeg"))
                    }
                    bitmap2?.let {
                        val os = ByteArrayOutputStream()
                        it.compress(Bitmap.CompressFormat.JPEG, 80, os)
                        partsList.add(Part.fromBytes(os.toByteArray(), "image/jpeg"))
                    }
                    bitmap3?.let {
                        val os = ByteArrayOutputStream()
                        it.compress(Bitmap.CompressFormat.JPEG, 80, os)
                        partsList.add(Part.fromBytes(os.toByteArray(), "image/jpeg"))
                    }

                    val content = Content.fromParts(*partsList.toTypedArray())

                    client.models.generateContent(
                        modelName,
                        content,
                        null
                    )
                }

                val hasilAI = response.text() ?: "ERROR: Tidak ada respons."
                updateTableUI(hasilAI)

            } catch (e: Exception) {
                Log.e("GeminiError", "Error saat analisa: ", e)
                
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
