package com.asafalagoz.disbeyazlik

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.FileUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DisSegmentasyonHelper(context: Context) {

    private var interpreter: Interpreter? = null
    private val inputImageWidth = 256
    private val inputImageHeight = 256

    init {
        try {
            val modelFile = FileUtil.loadMappedFile(context, "dis_modeli.tflite")
            val options = Interpreter.Options()
            interpreter = Interpreter(modelFile, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun analiziBaslat(bitmap: Bitmap): Bitmap? {
        if (interpreter == null) return null

        // 1. KARE KIRPMA
        val dimension = if (bitmap.width < bitmap.height) bitmap.width else bitmap.height
        val x = (bitmap.width - dimension) / 2
        val y = (bitmap.height - dimension) / 2
        val croppedBitmap = Bitmap.createBitmap(bitmap, x, y, dimension, dimension)

        // 2. BOYUTLANDIRMA
        val resizedBitmap = Bitmap.createScaledBitmap(croppedBitmap, inputImageWidth, inputImageHeight, true)

        // 3. MODEL GİRİŞİ HAZIRLAMA
        val inputBuffer = ByteBuffer.allocateDirect(1 * 256 * 256 * 3 * 4)
        inputBuffer.order(ByteOrder.nativeOrder())

        val intValues = IntArray(256 * 256)
        resizedBitmap.getPixels(intValues, 0, 256, 0, 0, 256, 256)

        // RGB -> BGR Dönüşümü
        for (pixelValue in intValues) {
            val r = ((pixelValue shr 16 and 0xFF) / 255.0f)
            val g = ((pixelValue shr 8 and 0xFF) / 255.0f)
            val b = ((pixelValue and 0xFF) / 255.0f)
            inputBuffer.putFloat(b)
            inputBuffer.putFloat(g)
            inputBuffer.putFloat(r)
        }

        // 4. ÇALIŞTIRMA
        val outputBuffer = ByteBuffer.allocateDirect(1 * 256 * 256 * 1 * 4)
        outputBuffer.order(ByteOrder.nativeOrder())
        interpreter?.run(inputBuffer, outputBuffer)

        // 5. SONUCU İŞLEME (Maske Oluşturma)
        outputBuffer.rewind()
        val maskBitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val maskPixels = IntArray(256 * 256)

        for (i in 0 until 256 * 256) {
            val score = outputBuffer.float

            // --- DEĞİŞİKLİK BURADA ---
            // Eşik değerini 0.2'ye (çok hassas) düşürdük.
            // Rengi BEYAZ yaptık (Gerçekçi maske).
            if (score > 0.4f) {
                maskPixels[i] = Color.WHITE
            } else {
                maskPixels[i] = Color.TRANSPARENT
            }
        }

        maskBitmap.setPixels(maskPixels, 0, 256, 0, 0, 256, 256)
        return maskBitmap
    }
}