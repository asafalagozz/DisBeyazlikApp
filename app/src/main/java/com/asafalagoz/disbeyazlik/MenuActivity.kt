package com.asafalagoz.disbeyazlik

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView

class MenuActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_menu)

        val btnBeyazlik = findViewById<CardView>(R.id.cardBeyazlik)
        val btnCuruk = findViewById<CardView>(R.id.cardCuruk)
        val btnTas = findViewById<CardView>(R.id.cardTas)

        // Beyazlık Modunu Başlat
        btnBeyazlik.setOnClickListener {
            baslatAnaliz("MOD_BEYAZLIK")
        }

        // Çürük Modunu Başlat
        btnCuruk.setOnClickListener {
            baslatAnaliz("MOD_CURUK")
        }
        btnTas.setOnClickListener {
            baslatAnaliz("MOD_TAS") // MainActivity'ye bu şifreyi yolluyoruz
        }
    }

    private fun baslatAnaliz(mod: String) {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("SECILEN_MOD", mod)
        startActivity(intent)
    }
}