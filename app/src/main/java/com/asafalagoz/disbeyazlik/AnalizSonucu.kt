package com.asafalagoz.disbeyazlik

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "analiz_tablosu")
data class AnalizSonucu(
    @PrimaryKey(autoGenerate = true) val id: Int = 0, // Her kayda otomatik numara ver
    val tur: String,       // "BEYAZLIK", "CURUK", "TAS"
    val skor: Double,      // Puan (Örn: 85.5)
    val tarih: Long,       // Kayıt tarihi (zaman damgası olarak)
    val resimYolu: String  // Fotoğrafın telefondaki adresi
)