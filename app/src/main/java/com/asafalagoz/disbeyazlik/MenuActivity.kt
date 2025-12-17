package com.asafalagoz.disbeyazlik

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import android.content.Context

class MenuActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_menu)

        // Mevcut Butonlar
        val btnBeyazlik = findViewById<CardView>(R.id.cardBeyazlik)
        val btnCuruk = findViewById<CardView>(R.id.cardCuruk)
        val btnTas = findViewById<CardView>(R.id.cardTas)
        val btnGecmis = findViewById<CardView>(R.id.btnGecmisAc)

        // --- 1. DEĞİŞİKLİK BURADA ---
        // Beyazlık Modu: Direkt başlatmak yerine UYARI KUTUSUNU açıyoruz
        btnBeyazlik.setOnClickListener {
            showReferansUyariDialog()
        }

        // Çürük Modunu Başlat (Aynen kalıyor)
        btnCuruk.setOnClickListener {
            baslatAnaliz("MOD_CURUK")
        }

        // Diş Taşı Modunu Başlat (Aynen kalıyor)
        btnTas.setOnClickListener {
            baslatAnaliz("MOD_TAS")
        }

        // Geçmiş Sayfası (Aynen kalıyor)
        btnGecmis.setOnClickListener {
            val intent = Intent(this, GecmisActivity::class.java)
            startActivity(intent)
        }

        // KVKK Kontrolünü Başlat
        kvkkKontrol()
    }
    private fun baslatAnaliz(mod: String) {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("SECILEN_MOD", mod)
        startActivity(intent)
    }
    // KVKK Durumunu Kontrol Eden Fonksiyon
    private fun kvkkKontrol() {
        // Hafızadan 'kvkk_onay' bilgisini oku. Varsayılan değer: false
        val sharedPref = getSharedPreferences("InciAsistanPref", Context.MODE_PRIVATE)
        val onayliMi = sharedPref.getBoolean("kvkk_onay", false)

        // Eğer onaylanmamışsa kutuyu göster
        if (!onayliMi) {
            showKVKKDialog()
        }
    }

    // KVKK Penceresini Gösteren Fonksiyon
    private fun showKVKKDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_kvkk_onay, null)
        val dialogBuilder = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false) // Onaylamadan kapatamaz!

        val dialog = dialogBuilder.create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val cbOnay = dialogView.findViewById<android.widget.CheckBox>(R.id.cbOnay)
        val btnOnayla = dialogView.findViewById<android.widget.Button>(R.id.btnOnayla)
        val txtLink = dialogView.findViewById<android.widget.TextView>(R.id.txtLink)

        // Checkbox işaretlenince butonu aktif et
        cbOnay.setOnCheckedChangeListener { _, isChecked ->
            btnOnayla.isEnabled = isChecked
            if (isChecked) {
                btnOnayla.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#1565C0")) // Mavi yap
            } else {
                btnOnayla.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#BDBDBD")) // Gri yap
            }
        }

        // Onay butonuna basınca
        btnOnayla.setOnClickListener {
            // Hafızaya "Onayladı" diye kaydet
            val sharedPref = getSharedPreferences("InciAsistanPref", Context.MODE_PRIVATE)
            with(sharedPref.edit()) {
                putBoolean("kvkk_onay", true)
                apply()
            }
            dialog.dismiss() // Kutuyu kapat
        }

        // (OPSİYONEL) Metne tıklayınca gizlilik politikası sitesine gitmesi için ilerde buraya kod ekleyebiliriz.
        // Şimdilik sadece bilgilendirme metni olarak duruyor.

        dialog.show()
    }
    // --- BU KODU EN ALTA YAPIŞTIR ---

    private fun showReferansUyariDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_referans_uyari, null)
        val dialogBuilder = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false) // Kullanıcı dışarı basıp kapatamasın

        val dialog = dialogBuilder.create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // Dialog içindeki butonu bul
        val btnBaslat = dialogView.findViewById<android.widget.Button>(R.id.btnAnladimBaslat)

        btnBaslat.setOnClickListener {
            dialog.dismiss() // Kutuyu kapat

            // Kamerayı BEYAZLIK modunda aç
            val intent = Intent(this, MainActivity::class.java)
            intent.putExtra("mod", "MOD_BEYAZLIK")
            startActivity(intent)
        }

        dialog.show()
    }
}