package com.asafalagoz.disbeyazlik

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        // Üstteki bildirim çubuğunu gizle (Tam ekran deneyimi)
        supportActionBar?.hide()

        // 2.5 Saniye (2500ms) bekle ve geçiş yap
        Handler(Looper.getMainLooper()).postDelayed({
            val intent = Intent(this, MainActivity::class.java)
            startActivity(intent)
            finish() // Splash ekranını öldür (Geri dönülemezesin)
        }, 2500)
    }
}