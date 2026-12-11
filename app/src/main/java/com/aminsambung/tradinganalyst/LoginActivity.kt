package com.aminsambung.tradinganalyst

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LoginActivity : AppCompatActivity() {

    private lateinit var etApiKeyLogin: EditText
    private lateinit var btnConnect: Button
    private lateinit var progressBarLogin: ProgressBar
    private lateinit var tvLoginStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        etApiKeyLogin = findViewById(R.id.etApiKeyLogin)
        btnConnect = findViewById(R.id.btnConnect)
        progressBarLogin = findViewById(R.id.progressBarLogin)
        tvLoginStatus = findViewById(R.id.tvLoginStatus)

        // Cek apakah sudah ada API Key tersimpan
        val prefs = getSharedPreferences("TradingPrefs", MODE_PRIVATE)
        val savedKey = prefs.getString("GEMINI_API_KEY", "")
        if (!savedKey.isNullOrEmpty()) {
            etApiKeyLogin.setText(savedKey)
            // Langsung ke Dashboard jika key sudah ada
            goToDashboard()
        }

        btnConnect.setOnClickListener {
            val apiKey = etApiKeyLogin.text.toString().trim()
            if (apiKey.isEmpty()) {
                Toast.makeText(this, "Masukkan API Key!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            testConnection(apiKey)
        }
    }

    private fun testConnection(apiKey: String) {
        progressBarLogin.visibility = View.VISIBLE
        btnConnect.isEnabled = false
        tvLoginStatus.text = "Menghubungkan..."
        tvLoginStatus.setTextColor(Color.YELLOW)

        lifecycleScope.launch {
            try {
                // Tes koneksi menggunakan model yang stabil
                val model = GenerativeModel(
                    modelName = "gemini-3.5-flash-lite",
                    apiKey = apiKey
                )
                
                // Kirim pesan super singkat untuk tes
                val response = withContext(Dispatchers.IO) {
                    model.generateContent(content { text("Hi") })
                }

                if (response.text != null) {
                    // KONEKSI BERHASIL
                    tvLoginStatus.text = "Terhubung!"
                    tvLoginStatus.setTextColor(Color.GREEN)
                    
                    // Simpan API Key
                    val prefs = getSharedPreferences("TradingPrefs", MODE_PRIVATE)
                    prefs.edit().putString("GEMINI_API_KEY", apiKey).apply()
                    
                    Toast.makeText(this@LoginActivity, "API Key Valid!", Toast.LENGTH_SHORT).show()
                    
                    // Pindah ke Dashboard
                    goToDashboard()
                } else {
                    throw Exception("Respons kosong")
                }

            } catch (e: Exception) {
                // KONEKSI GAGAL
                tvLoginStatus.text = "Tidak Terhubung: ${e.localizedMessage}"
                tvLoginStatus.setTextColor(Color.RED)
                Toast.makeText(this@LoginActivity, "API Key Salah atau Koneksi Bermasalah", Toast.LENGTH_LONG).show()
            } finally {
                progressBarLogin.visibility = View.GONE
                btnConnect.isEnabled = true
            }
        }
    }

    private fun goToDashboard() {
        val intent = Intent(this, MainActivity::class.java)
        startActivity(intent)
        finish() // Tutup halaman login agar tidak bisa kembali dengan tombol back
    }
}
