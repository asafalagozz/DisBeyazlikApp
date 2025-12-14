package com.asafalagoz.disbeyazlik

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.task.vision.detector.ObjectDetector

class DisTasiHelper(
    val context: Context,
    val listener: DetectorListener
) {
    private var detector: ObjectDetector? = null

    // EŞİK DEĞER: %30 altını görmezden gel (Taş tespiti için ideal başlangıç)
    private val MIN_CONFIDENCE = 0.30f

    init {
        setupDetector()
    }

    private fun setupDetector() {
        try {
            val options = ObjectDetector.ObjectDetectorOptions.builder()
                .setMaxResults(5) // En belirgin 5 taşı bulsa yeter
                .setScoreThreshold(MIN_CONFIDENCE)
                .build()

            // Model dosyanın adı burada önemli!
            detector = ObjectDetector.createFromFileAndOptions(
                context,
                "distasi_model.tflite",
                options
            )
        } catch (e: Exception) {
            listener.onError("Diş taşı modeli yüklenemedi: ${e.localizedMessage}")
        }
    }

    fun detect(bitmap: Bitmap) {
        if (detector == null) {
            setupDetector()
        }

        try {
            val image = TensorImage.fromBitmap(bitmap)
            val results = detector?.detect(image) ?: emptyList()

            // Sonuçları bizim formatımıza çevir
            val maplenmisSonuclar = results.map {
                DetectionResult(
                    boundingBox = it.boundingBox,
                    score = it.categories.firstOrNull()?.score ?: 0f,
                    label = "Diş Taşı" // Ekranda görünecek etiket
                )
            }

            if (maplenmisSonuclar.isNotEmpty()) {
                listener.onDetect(maplenmisSonuclar, 0)
            } else {
                listener.onEmptyDetect()
            }
        } catch (e: Exception) {
            listener.onError("Analiz hatası: ${e.localizedMessage}")
        }
    }

    interface DetectorListener {
        fun onEmptyDetect()
        fun onDetect(results: List<DetectionResult>, inferenceTime: Long)
        fun onError(error: String)
    }
}