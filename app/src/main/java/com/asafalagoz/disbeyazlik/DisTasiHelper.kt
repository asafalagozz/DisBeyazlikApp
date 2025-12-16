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
import java.util.ArrayList
import kotlin.math.max
import kotlin.math.min

class DisTasiHelper(private val context: Context, private val listener: DetectorListener) {

    private var interpreter: Interpreter? = null
    private val modelName = "distasi_model.tflite"
    private val inputSize = 640
    private val confidenceThreshold = 0.30f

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
        } catch (e: Exception) {
            listener.onError("Model Hatası: ${e.message}")
        }
    }

    fun processImage(bitmap: Bitmap) {
        if (interpreter == null) {
            setupInterpreter()
            if (interpreter == null) {
                listener.onError("Model yüklenemedi.")
                return
            }
        }

        try {
            val inferenceTime = System.currentTimeMillis()
            val imageProcessor = ImageProcessor.Builder()
                .add(ResizeOp(inputSize, inputSize, ResizeOp.ResizeMethod.BILINEAR))
                .add(NormalizeOp(0f, 255f))
                .add(CastOp(DataType.FLOAT32))
                .build()

            var tensorImage = TensorImage(DataType.FLOAT32)
            tensorImage.load(bitmap)
            tensorImage = imageProcessor.process(tensorImage)

            val outputBuffer = TensorBuffer.createFixedSize(intArrayOf(1, 5, 8400), DataType.FLOAT32)
            interpreter?.run(tensorImage.buffer, outputBuffer.buffer)

            val rawBoxes = postProcess(outputBuffer.floatArray, bitmap.width, bitmap.height)
            val filteredBoxes = applyNMS(rawBoxes, 0.5f)

            if (filteredBoxes.isEmpty()) {
                listener.onEmptyDetect()
            } else {
                listener.onDetect(filteredBoxes, System.currentTimeMillis() - inferenceTime)
            }
        } catch (e: Exception) {
            listener.onError("Analiz Hatası: ${e.message}")
        }
    }

    private fun postProcess(outputs: FloatArray, imgWidth: Int, imgHeight: Int): MutableList<DetectionResult> {
        val results = ArrayList<DetectionResult>()
        val rows = 8400

        // --- YENİ SINIRLAR ---
        // Sadece resmin dikey olarak orta kısmına (%35 ile %65 arasına) odaklan.
        // Bu aralık genelde ağız bölgesidir.
        val ustSinir = imgHeight * 0.35f
        val altSinir = imgHeight * 0.65f

        for (i in 0 until rows) {
            val score = outputs[4 * rows + i]
            if (score > confidenceThreshold) {
                val cx = outputs[0 * rows + i]
                val cy = outputs[1 * rows + i]
                val w = outputs[2 * rows + i]
                val h = outputs[3 * rows + i]

                val x1: Float; val y1: Float; val x2: Float; val y2: Float

                if (cx < 1.0f && w < 1.0f) {
                    x1 = (cx - w / 2) * imgWidth
                    y1 = (cy - h / 2) * imgHeight
                    x2 = (cx + w / 2) * imgWidth
                    y2 = (cy + h / 2) * imgHeight
                } else {
                    x1 = (cx - w / 2) * imgWidth / inputSize
                    y1 = (cy - h / 2) * imgHeight / inputSize
                    x2 = (cx + w / 2) * imgWidth / inputSize
                    y2 = (cy + h / 2) * imgHeight / inputSize
                }

                // --- GÜNCELLENMİŞ SAKAL KONTROLÜ ---
                // Eğer kutunun merkezi (cy veya y1) bu güvenli bölgenin dışındaysa, atla.
                // y1 (üst kenar) kontrolü daha güvenlidir.
                if (y1 < ustSinir || y1 > altSinir) {
                    continue
                }
                // -----------------------------------

                val rect = RectF(
                    x1.coerceAtLeast(0f), y1.coerceAtLeast(0f),
                    x2.coerceAtMost(imgWidth.toFloat()), y2.coerceAtMost(imgHeight.toFloat())
                )

                results.add(DetectionResult(boundingBox = rect, score = score, label = "Diş Taşı"))
            }
        }
        return results
    }
    private fun applyNMS(boxes: List<DetectionResult>, iouThreshold: Float): List<DetectionResult> {
        val sortedBoxes = boxes.sortedByDescending { it.score }.toMutableList()
        val selectedBoxes = ArrayList<DetectionResult>()
        while (sortedBoxes.isNotEmpty()) {
            val first = sortedBoxes[0]
            selectedBoxes.add(first)
            sortedBoxes.removeAt(0)
            val iterator = sortedBoxes.iterator()
            while (iterator.hasNext()) {
                val next = iterator.next()
                if (calculateIoU(first.boundingBox, next.boundingBox) > iouThreshold) {
                    iterator.remove()
                }
            }
        }
        return selectedBoxes
    }

    private fun calculateIoU(boxA: RectF, boxB: RectF): Float {
        val xA = max(boxA.left, boxB.left)
        val yA = max(boxA.top, boxB.top)
        val xB = min(boxA.right, boxB.right)
        val yB = min(boxA.bottom, boxB.bottom)
        val interArea = max(0f, xB - xA) * max(0f, yB - yA)
        val boxAArea = boxA.width() * boxA.height()
        val boxBArea = boxB.width() * boxB.height()
        return interArea / (boxAArea + boxBArea - interArea)
    }
}