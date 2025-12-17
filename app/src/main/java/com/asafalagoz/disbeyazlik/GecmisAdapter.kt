package com.asafalagoz.disbeyazlik

import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.cardview.widget.CardView
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GecmisAdapter(private val analizListesi: List<AnalizSonucu>) :
    RecyclerView.Adapter<GecmisAdapter.GecmisViewHolder>() {

    class GecmisViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val imgAnaliz: ImageView = view.findViewById(R.id.imgAnalizKucuk)
        val txtTur: TextView = view.findViewById(R.id.txtTurBaslik)
        val txtTarih: TextView = view.findViewById(R.id.txtTarih)
        val txtSkor: TextView = view.findViewById(R.id.txtSkorPuan)
        val cardSkor: CardView = view.findViewById(R.id.cardSkor)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GecmisViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_gecmis_analiz, parent, false)
        return GecmisViewHolder(view)
    }

    override fun onBindViewHolder(holder: GecmisViewHolder, position: Int) {
        val analiz = analizListesi[position]

// 1. Tür Başlığını Ayarla (GÜVENLİ VERSİYON)
        holder.txtTur.text = when (analiz.tur) {
            "TAS" -> "Hijyen Kontrolü" // Eski: Diş Taşı
            "CURUK" -> "Leke Taraması" // Eski: Çürük
            "BEYAZLIK" -> "Beyazlık Analizi"
            else -> "Genel Analiz"
        }

        // 2. Skoru Ayarla (%85 gibi)
        holder.txtSkor.text = "%${analiz.skor.toInt()}"

        // 3. Rengi Ayarla (Düşük puan kötüyse Kırmızı, iyiyse Yeşil)
        // Not: Beyazlıkta yüksek puan iyidir, Taş'ta yüksek puan kötüdür.
        // Basitlik olsun diye şimdilik 50 üstünü "Yüksek" kabul edip renklendirelim.
        if (analiz.tur == "BEYAZLIK") {
            // Beyazlıkta yüksek puan = Yeşil
            if (analiz.skor > 70) setCardColor(holder, "#4CAF50") // Yeşil
            else setCardColor(holder, "#FF9800") // Turuncu
        } else {
            // Taş ve Çürükte (Riskte) yüksek puan = Kötü (Kırmızı)
            if (analiz.skor > 50) setCardColor(holder, "#F44336") // Kırmızı
            else setCardColor(holder, "#4CAF50") // Yeşil (Temiz)
        }

        // 4. Tarihi Formatla (Long -> String)
        val sdf = SimpleDateFormat("dd MMM yyyy • HH:mm", Locale("tr", "TR"))
        holder.txtTarih.text = sdf.format(Date(analiz.tarih))

        // 5. Resmi Yükle (Dosyadan)
        if (analiz.resimYolu.isNotEmpty()) {
            val imgFile = File(analiz.resimYolu)
            if (imgFile.exists()) {
                val bitmap = BitmapFactory.decodeFile(imgFile.absolutePath)
                holder.imgAnaliz.setImageBitmap(bitmap)
            }
        }
    }

    private fun setCardColor(holder: GecmisViewHolder, colorHex: String) {
        holder.cardSkor.setCardBackgroundColor(Color.parseColor(colorHex))
    }

    override fun getItemCount() = analizListesi.size
}