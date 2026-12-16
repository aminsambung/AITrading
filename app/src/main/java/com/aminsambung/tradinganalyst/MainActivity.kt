package com.aminsambung.tradinganalyst

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    // UI Components
    private lateinit var btnLogout: ImageButton
    private lateinit var tvConnectionStatus: TextView
    private lateinit var spinnerPair: Spinner
    private lateinit var tvLivePrice: TextView
    private lateinit var ivChart1: ImageView
    private lateinit var ivChart2: ImageView
    private lateinit var ivChart3: ImageView
    private lateinit var btnPickImage: Button
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvSignalBox: TextView
    private lateinit var layoutTimeframes: LinearLayout
    private lateinit var tvTf10m: TextView
    private lateinit var tvTf30m: TextView
    private lateinit var tvTf60m: TextView
    private lateinit var tvResult: TextView

    // Komponen Notifikasi
    private lateinit var spinnerInterval: Spinner
    private lateinit var btnToggleNotif: Button

    // Data
    private val chartUris = arrayOfNulls<Uri>(3)
    private val pairs = listOf("EUR/USD", "GBP/USD", "USD/JPY", "AUD/USD", "XAU/USD")
    private var selectedPair = "EUR/USD"

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            // Simpan ke slot yang kosong
            for (i in 0..2) {
                if (chartUris[i] == null) {
                    chartUris[i] = it
                    loadImageIntoView(it, i)
                    break
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initViews()
        setupListeners()
        setupSpinners()
        setupNotificationUI()
        createNotificationChannel()
        requestNotificationPermissionIfNeeded()
        startPriceUpdater()
    }

    private fun initViews() {
        btnLogout = findViewById(R.id.btnLogout)
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus)
        spinnerPair = findViewById(R.id.spinnerPair)
        tvLivePrice = findViewById(R.id.tvLivePrice)
        ivChart1 = findViewById(R.id.ivChart1)
        ivChart2 = findViewById(R.id.ivChart2)
        ivChart3 = findViewById(R.id.ivChart3)
        btnPickImage = findViewById(R.id.btnPickImage)
        btnAnalyze = findViewById(R.id.btnAnalyze)
        progressBar = findViewById(R.id.progressBar)
        tvSignalBox = findViewById(R.id.tvSignalBox)
        layoutTimeframes = findViewById(R.id.layoutTimeframes)
        tvTf10m = findViewById(R.id.tvTf10m)
        tvTf30m = findViewById(R.id.tvTf30m)
        tvTf60m = findViewById(R.id.tvTf60m)
        tvResult = findViewById(R.id.tvResult)

        spinnerInterval = findViewById(R.id.spinnerInterval)
        btnToggleNotif = findViewById(R.id.btnToggleNotif)
    }

    private fun setupListeners() {
        btnLogout.setOnClickListener {
            Toast.makeText(this, "Logout / Ganti API Key", Toast.LENGTH_SHORT).show()
        }

        btnPickImage.setOnClickListener {
            // Reset slot jika penuh agar bisa pilih ulang
            if (chartUris.all { it != null }) {
                chartUris.fill(null)
                ivChart1.setImageResource(android.R.drawable.ic_menu_gallery)
                ivChart2.setImageResource(android.R.drawable.ic_menu_gallery)
                ivChart3.setImageResource(android.R.drawable.ic_menu_gallery)
            }
            pickImageLauncher.launch("image/*")
        }

        btnAnalyze.setOnClickListener {
            analyzeMarket()
        }
    }

    private fun setupSpinners() {
        val pairAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pairs)
        spinnerPair.adapter = pairAdapter
        spinnerPair.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedPair = pairs[position]
                updatePrice()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupNotificationUI() {
        val prefs = getSharedPreferences("notif_prefs", Context.MODE_PRIVATE)
        val intervals = listOf(10, 20, 30, 40, 50, 60)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, intervals.map { "$it Menit" })
        spinnerInterval.adapter = adapter

        val savedInterval = prefs.getInt("interval", 10)
        val savedIndex = intervals.indexOf(savedInterval).coerceAtLeast(0)
        spinnerInterval.setSelection(savedIndex)

        spinnerInterval.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = intervals[position]
                prefs.edit().putInt("interval", selected).apply()
                if (prefs.getBoolean("is_active", true)) {
                    NotificationScheduler.schedule(this@MainActivity, selected)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        var isActive = prefs.getBoolean("is_active", true)
        updateToggleButton(btnToggleNotif, isActive)

        btnToggleNotif.setOnClickListener {
            isActive = !isActive
            prefs.edit().putBoolean("is_active", isActive).apply()
            updateToggleButton(btnToggleNotif, isActive)

            if (isActive) {
                val interval = prefs.getInt("interval", 10)
                NotificationScheduler.schedule(this, interval)
                Toast.makeText(this, "Notifikasi diaktifkan tiap $interval menit", Toast.LENGTH_SHORT).show()
            } else {
                NotificationScheduler.cancel(this)
                Toast.makeText(this, "Notifikasi dimatikan", Toast.LENGTH_SHORT).show()
            }
        }

        // Jadwalkan awal jika aktif
        if (isActive) {
            NotificationScheduler.schedule(this, savedInterval)
        }
    }

    private fun updateToggleButton(button: Button, isActive: Boolean) {
        if (isActive) {
            button.text = "MATIKAN NOTIF"
            button.backgroundTintList = ContextCompat.getColorStateList(this, android.R.color.holo_red_dark)
            button.setTextColor(Color.WHITE)
        } else {
            button.text = "AKTIFKAN NOTIF"
            button.backgroundTintList = ContextCompat.getColorStateList(this, android.R.color.holo_green_dark)
            button.setTextColor(Color.WHITE)
        }
    }

    private fun createNotificationChannel() {
        NotificationHelper.createChannel(this)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }

    private fun loadImageIntoView(uri: Uri, index: Int) {
        try {
            val inputStream: InputStream = contentResolver.openInputStream(uri) ?: return
            val bitmap = BitmapFactory.decodeStream(inputStream)
            when (index) {
                0 -> ivChart1.setImageBitmap(bitmap)
                1 -> ivChart2.setImageBitmap(bitmap)
                2 -> ivChart3.setImageBitmap(bitmap)
            }
            inputStream.close()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun startPriceUpdater() {
        // Update harga realtime setiap 5 detik (simulasi / TwelveData)
        lifecycleScope.launch {
            while (true) {
                updatePrice()
                kotlinx.coroutines.delay(5000)
            }
        }
    }

    private suspend fun updatePrice() {
        withContext(Dispatchers.IO) {
            try {
                val apiKey = BuildConfig.TWELVE_DATA_API_KEY
                val symbol = selectedPair.replace("/", "")
                val url = URL("https://api.twelvedata.com/price?symbol=$symbol&apikey=$apiKey")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 3000
                conn.readTimeout = 3000
                val response = conn.inputStream.bufferedReader().readText()
                // Parsing sederhana: {"price":"1.06892"}
                val priceRegex = Regex("\"price\":\"([^\"]+)\"")
                val price = priceRegex.find(response)?.groupValues?.get(1) ?: "N/A"

                withContext(Dispatchers.Main) {
                    tvLivePrice.text = price
                    tvConnectionStatus.text = "Terhubung"
                    tvConnectionStatus.setTextColor(Color.GREEN)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvConnectionStatus.text = "Gagal"
                    tvConnectionStatus.setTextColor(Color.RED)
                }
            }
        }
    }

    private fun analyzeMarket() {
        if (chartUris.any { it == null }) {
            Toast.makeText(this, "Pilih 3 screenshot chart terlebih dahulu!", Toast.LENGTH_SHORT).show()
            return
        }

        progressBar.visibility = View.VISIBLE
        tvSignalBox.visibility = View.GONE
        layoutTimeframes.visibility = View.GONE
        btnAnalyze.isEnabled = false

        lifecycleScope.launch {
            try {
                // =========================================================
                // TODO: Panggil fungsi Gemini AI Anda di sini.
                // Sementara kita simulasikan hasilnya agar UI berjalan.
                // =========================================================
                val result = withContext(Dispatchers.IO) {
                    // Contoh: kirim bitmap chart ke Gemini
                    kotlinx.coroutines.delay(3000)
                    // Simulasi hasil
                    AnalysisResult(
                        mainSignal = "SELL",
                        mainPercent = 58,
                        tf10m = "SELL 58%\nSEDANG",
                        tf30m = "SELL 62%\nSEDANG",
                        tf60m = "SELL 65%\nSEDANG",
                        fullText = """
                            PREDIKSI 10 MENIT: SELL - 58%
                            PREDIKSI 30 MENIT: SELL - 62%
                            PREDIKSI 60 MENIT: SELL - 65%
                            
                            KEYAKINAN: 6
                            STRUKTUR TREN: Downtrend
                            HARGA ENTRY: 1.06843
                            TAKE PROFIT (TP): 1.06780
                            STOP LOSS (SL): 1.06925
                            SUPPORT TERDEKAT: 1.06852
                            RESISTANCE TERDEKAT: 1.06970
                            ALASAN TEKNIKAL: 1. Tren mayor H1 dan M15 downtrend kuat...
                        """.trimIndent()
                    )
                }

                updateUIWithResult(result)

                // Simpan sinyal terakhir untuk notifikasi otomatis
                saveLastSignal(result.mainSignal, result.mainPercent)

            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Gagal: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                progressBar.visibility = View.GONE
                btnAnalyze.isEnabled = true
            }
        }
    }

    private fun updateUIWithResult(result: AnalysisResult) {
        val isSell = result.mainSignal.equals("SELL", ignoreCase = true)
        val mainColor = if (isSell) Color.parseColor("#D50000") else Color.parseColor("#00C853")

        tvSignalBox.visibility = View.VISIBLE
        tvSignalBox.text = "SINYAL UTAMA (10M): ${result.mainSignal} ${result.mainPercent}%\n(SEDANG)"
        tvSignalBox.setBackgroundColor(mainColor)

        layoutTimeframes.visibility = View.VISIBLE
        tvTf10m.text = result.tf10m
        tvTf30m.text = result.tf30m
        tvTf60m.text = result.tf60m
        val tfColor = if (isSell) Color.parseColor("#FF6D00") else Color.parseColor("#00C853")
        tvTf10m.setBackgroundColor(tfColor)
        tvTf30m.setBackgroundColor(tfColor)
        tvTf60m.setBackgroundColor(tfColor)

        tvResult.text = result.fullText
    }

    private fun saveLastSignal(signal: String, percent: Int) {
        val prefs = getSharedPreferences("notif_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("last_signal", signal)
            .putInt("last_percent", percent)
            .putString("last_pair", selectedPair)
            .apply()
    }

    data class AnalysisResult(
        val mainSignal: String,
        val mainPercent: Int,
        val tf10m: String,
        val tf30m: String,
        val tf60m: String,
        val fullText: String
    )
}
