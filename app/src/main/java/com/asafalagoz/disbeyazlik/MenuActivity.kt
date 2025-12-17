package com.asafalagoz.disbeyazlik

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView

class MenuActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_menu)

        // Mevcut Butonlar
        val btnBeyazlik = findViewById<CardView>(R.id.cardBeyazlik)
        val btnCuruk = findViewById<CardView>(R.id.cardCuruk)
        val btnTas = findViewById<CardView>(R.id.cardTas)

        // --- YENİ EKLENEN GEÇMİŞ BUTONU ---
        // <View> yerine <CardView> kullandık, çünkü senin importların buna hazır.
        val btnGecmis = findViewById<CardView>(R.id.btnGecmisAc)

        // Beyazlık Modunu Başlat
        btnBeyazlik.setOnClickListener {
            baslatAnaliz("MOD_BEYAZLIK")
        }

        // Çürük Modunu Başlat
        btnCuruk.setOnClickListener {
            baslatAnaliz("MOD_CURUK")
        }

        // Diş Taşı Modunu Başlat
        btnTas.setOnClickListener {
            baslatAnaliz("MOD_TAS")
        }

        // --- GEÇMİŞ SAYFASINI AÇAN KOD ---
        btnGecmis.setOnClickListener {
            val intent = Intent(this, GecmisActivity::class.java)
            startActivity(intent)
        }
    }

    private fun baslatAnaliz(mod: String) {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("SECILEN_MOD", mod)
        startActivity(intent)
    }
}