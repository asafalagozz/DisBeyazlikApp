package com.asafalagoz.disbeyazlik

import android.graphics.RectF

// Bu sınıf, modelin bulduğu her bir çürüğün bilgisini tutar
data class DetectionResult(
    val boundingBox: RectF, // Kutunun koordinatları
    val score: Float,       // Güven oranı (0.0 - 1.0 arası)
    val label: String       // Etiket (Örn: "Çürük")
)