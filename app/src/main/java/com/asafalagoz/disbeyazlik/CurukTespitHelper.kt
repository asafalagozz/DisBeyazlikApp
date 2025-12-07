package com.asafalagoz.disbeyazlik

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.FileUtil
import org.tensorflow.lite.support.common.ops.NormalizeOp
import org.tensorflow.lite.support.image.ImageProcessor
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.support.image.ops.ResizeOp
import java.nio.ByteBuffer

class CurukTespitHelper(private val context: Context) {

    private var interpreter: Interpreter? = null
    // Dosya isimleri Colab'dan indirdiklerinle AYNI olmalı
    private val modelName = "hastalik_modeli.tflite"
    private val labelFileName = "labels.txt"

    // Etiket listesi (Dosyadan okunacak)
    private var labels: List<String> = emptyList()

    init {
        loadLabels()
        setupModel()
    }

    // 1. Etiketleri 'assets/labels.txt' dosyasından oku
    private fun loadLabels() {
        try {
            labels = context.assets.open(labelFileName).bufferedReader().readLines()
        } catch (e: Exception) {
            e.printStackTrace()
            // Eğer dosya okunamazsa varsayılan listeyi kullan (Güvenlik önlemi)
            labels = listOf("Calculus", "Caries", "Gingivitis", "Ulcers")
        }
    }

    // 2. Modeli Yükle
    private fun setupModel() {
        try {
            val tfliteModel = FileUtil.loadMappedFile(context, modelName)
            val options = Interpreter.Options()
            interpreter = Interpreter(tfliteModel, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // 3. Analizi Başlat
    fun analiziBaslat(bitmap: Bitmap): String {
        if (interpreter == null) return "Model Yüklenemedi! Lütfen uygulamayı yeniden başlatın."

        // A. Görsel İşleme (Preprocessing)
        // Colab'da 224x224 yaptık ve 1/255 ile normalize ettik.
        // Burada da aynısını yapıyoruz:
        val imageProcessor = ImageProcessor.Builder()
            .add(ResizeOp(224, 224, ResizeOp.ResizeMethod.BILINEAR))
            // NormalizeOp SATIRINI SİLDİK.
            // Çünkü modelin içinde zaten Rescaling katmanı var.
            .build()
        var tImage = TensorImage(DataType.FLOAT32)
        tImage.load(bitmap)
        tImage = imageProcessor.process(tImage)

        // B. Çıktı İçin Yer Ayır
        // Model kaç tane sınıf biliyorsa (labels.size) o kadar çıktı verir.
        // [1, 4] boyutunda bir çıktı (1 resim, 4 sınıf ihtimali)
        val outputBuffer = Array(1) { FloatArray(labels.size) }

        // C. Tahmin Et (Inference)
        try {
            interpreter?.run(tImage.buffer, outputBuffer)
        } catch (e: Exception) {
            return "Analiz Hatası: ${e.message}"
        }

        // D. Sonuçları Yorumla
        val sonuclar = outputBuffer[0] // Örn: [0.10, 0.85, 0.02, 0.03]

        // En yüksek ihtimali bul
        var maxIndex = 0
        var maxScore = 0.0f

        for (i in sonuclar.indices) {
            if (sonuclar[i] > maxScore) {
                maxScore = sonuclar[i]
                maxIndex = i
            }
        }

        // Eğer modelin en yüksek tahmini bile %50'nin altındaysa, emin değildir.
        if (maxScore < 0.50f) {
            return "✅ TEMİZ GÖRÜNÜYOR\n\nHerhangi bir belirgin sorun tespit edilemedi.\n(Güven Skoru: %${(maxScore * 100).toInt()})"
        }

        // E. Sonucu Türkçeleştir ve Döndür
        val tespitEdilen = if (maxIndex < labels.size) labels[maxIndex] else "Bilinmiyor"
        val yuzde = (maxScore * 100).toInt()

        val trMesaj = when(tespitEdilen) {
            "Calculus" -> "Diş Taşı (Tartar)"
            "Caries" -> "Diş Çürüğü"
            "Data caries" -> "Diş Çürüğü" // Bazı veri setlerinde adı böyle geçer
            "Gingivitis" -> "Diş Eti İltihabı"
            "Mouth Ulcer" -> "Aft / Yara"
            "Ulcers" -> "Aft / Yara"
            else -> tespitEdilen
        }

        return "⚠️ TESPİT EDİLDİ\n\nBulgu: $trMesaj\nİhtimal: %$yuzde\n\nLütfen kesin tanı için hekiminize danışınız."
    }
}