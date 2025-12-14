package com.asafalagoz.disbeyazlik

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.ops.CastOp
import org.tensorflow.lite.support.common.ops.NormalizeOp
import org.tensorflow.lite.support.image.ImageProcessor
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.support.image.ops.ResizeOp
import org.tensorflow.lite.support.tensorbuffer.TensorBuffer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class CurukTespitHelper(private val context: Context, private val listener: DetectorListener) {

    private var interpreter: Interpreter? = null
    private val modelName = "DIS_MODELI_FINAL.tflite" // Model isminin doğru olduğundan emin ol
    private val inputSize = 640 // YOLOv8 standart boyutu
    private val confidenceThreshold = 0.15f // %40'ın altındakileri görmezden gel

    interface DetectorListener {
        fun onEmptyDetect()
        fun onDetect(results: List<DetectionResult>, inferenceTime: Long)
        fun onError(error: String)
    }

    init {
        setupInterpreter()
    }

    private fun setupInterpreter() {
        try {
            val file = File(context.filesDir, modelName)
            if (!file.exists()) {
                context.assets.open(modelName).use { inputStream ->
                    FileOutputStream(file).use { outputStream ->
                        val buffer = ByteArray(4 * 1024)
                        var read: Int
                        while (inputStream.read(buffer).also { read = it } != -1) {
                            outputStream.write(buffer, 0, read)
                        }
                        outputStream.flush()
                    }
                }
            }
            val options = Interpreter.Options()
            options.setNumThreads(4)
            interpreter = Interpreter(file, options)
        } catch (e: IOException) {
            listener.onError("Model yüklenemedi: ${e.message}")
            e.printStackTrace()
        }
    }

    fun detect(bitmap: Bitmap) {
        if (interpreter == null) {
            listener.onError("Model henüz başlatılmadı.")
            return
        }

        val inferenceTime = System.currentTimeMillis()

        // 1. Resmi Hazırla (640x640 ve Normalize)
        val imageProcessor = ImageProcessor.Builder()
            .add(ResizeOp(inputSize, inputSize, ResizeOp.ResizeMethod.BILINEAR))
            .add(NormalizeOp(0f, 255f)) // Pixel değerlerini 0-1 arasına çek
            .add(CastOp(DataType.FLOAT32))
            .build()

        var tensorImage = TensorImage(DataType.FLOAT32)
        tensorImage.load(bitmap)
        tensorImage = imageProcessor.process(tensorImage)

        // 2. Çıktı Buffer'larını Hazırla
        // YOLOv8 çıktısı: [1, 5, 8400] -> (1 batch, 4 koordinat + 1 sınıf skoru, 8400 kutu önerisi)
        val outputBuffer = TensorBuffer.createFixedSize(intArrayOf(1, 5, 8400), DataType.FLOAT32)

        // 3. Modeli Çalıştır
        interpreter?.run(tensorImage.buffer, outputBuffer.buffer)

        // 4. Sonuçları İşle
        val bestBoxes = postProcess(outputBuffer.floatArray, bitmap.width, bitmap.height)

        // 5. Sonuçları Gönder
        if (bestBoxes.isEmpty()) {
            listener.onEmptyDetect()
        } else {
            listener.onDetect(bestBoxes, System.currentTimeMillis() - inferenceTime)
        }
    }

    private fun postProcess(outputs: FloatArray, imgWidth: Int, imgHeight: Int): List<DetectionResult> {
        val results = ArrayList<DetectionResult>()
        val rows = 8400
        val dimensions = 5 // cx, cy, w, h, score

        // YOLO çıktısını tara
        for (i in 0 until rows) {
            // outputs dizisi düzleştirilmiştir. İndeks hesaplaması:
            // [0][4][i] erişimi için -> i + (4 * rows)

            val score = outputs[i + (4 * rows)] // 5. satır skordur (Index 4)

            if (score > confidenceThreshold) {
                val cx = outputs[i + (0 * rows)]
                val cy = outputs[i + (1 * rows)]
                val w = outputs[i + (2 * rows)]
                val h = outputs[i + (3 * rows)]

                // Koordinatları resim boyutuna geri çevir
                val x1 = (cx - w / 2) * imgWidth / inputSize
                val y1 = (cy - h / 2) * imgHeight / inputSize
                val x2 = (cx + w / 2) * imgWidth / inputSize
                val y2 = (cy + h / 2) * imgHeight / inputSize

                results.add(
                    DetectionResult(
                        boundingBox = RectF(x1, y1, x2, y2),
                        score = score,
                        label = "Çürük" // Tek sınıfımız var
                    )
                )
            }
        }

        // Basit bir NMS (Üst üste binen kutuları temizleme) - İsteğe bağlı eklenebilir ama şimdilik ham veriyi döndürelim
        // En yüksek skorlu olanları filtrelemek gerekebilir.
        return results
    }
}