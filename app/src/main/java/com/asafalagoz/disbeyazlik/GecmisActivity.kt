package com.asafalagoz.disbeyazlik

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

class GecmisActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var recyclerView: RecyclerView
    private lateinit var layoutBos: View // Liste boşsa gösterilecek uyarı

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_gecmis)

        // UI Elemanlarını Bağla
        recyclerView = findViewById(R.id.recyclerGecmis)
        layoutBos = findViewById(R.id.layoutBosUyari)
        val btnGeri = findViewById<View>(R.id.btnGeri)

        // Geri butonu
        btnGeri.setOnClickListener { finish() }

        // Veri tabanını başlat
        db = AppDatabase.getDatabase(this)

        // Listeyi Ayarla
        recyclerView.layoutManager = LinearLayoutManager(this)

        // Verileri Getir
        verileriYukle()
    }

    private fun verileriYukle() {
        lifecycleScope.launch {
            // Veri tabanından tüm geçmişi iste
            val liste = db.analizDao().tumGecmisiGetir()

            if (liste.isEmpty()) {
                // Veri yoksa uyarıyı göster, listeyi gizle
                recyclerView.visibility = View.GONE
                layoutBos.visibility = View.VISIBLE
            } else {
                // Veri varsa listeyi göster, uyarıyı gizle
                recyclerView.visibility = View.VISIBLE
                layoutBos.visibility = View.GONE

                // Adapter'ı kur ve listeyi ver
                val adapter = GecmisAdapter(liste)
                recyclerView.adapter = adapter
            }
        }
    }
}