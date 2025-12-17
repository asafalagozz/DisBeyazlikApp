package com.asafalagoz.disbeyazlik

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AnalizDao {
    // Analizi kaydet
    @Insert
    suspend fun kaydet(analiz: AnalizSonucu)

    // Tüm geçmişi getir (Yeniden eskiye doğru)
    @Query("SELECT * FROM analiz_tablosu ORDER BY tarih DESC")
    suspend fun tumGecmisiGetir(): List<AnalizSonucu>

    // Son yapılan analizi getir (Özet göstermek için)
    @Query("SELECT * FROM analiz_tablosu ORDER BY tarih DESC LIMIT 1")
    suspend fun sonAnaliziGetir(): AnalizSonucu?
}