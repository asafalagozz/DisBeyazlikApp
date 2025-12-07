package com.asafalagoz.disbeyazlik

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

class DisSegmentasyonHelper(context: Context) {

    private var interpreter: Interpreter? = null
    // DÜZELTME: Colab'da 224 yaptık, burada da 224 olmalı!
    private val imgSize = 224

    init {
        try {
            val fileDescriptor = context.assets.openFd("dis_modeli.tflite")
            val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
            val fileChannel = inputStream.channel
            val startOffset = fileDescriptor.startOffset
            val declaredLength = fileDescriptor.declaredLength
            val modelBuffer = fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength)
            interpreter = Interpreter(modelBuffer)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun analiziBaslat(bitmap: Bitmap): Bitmap? {
        if (interpreter == null) return null

        // 1. Resmi 224x224'e küçült
        val scaledBitmap = Bitmap.createScaledBitmap(bitmap, imgSize, imgSize, true)

        // 2. Girdiyi Hazırla (ByteBuffer)
        val inputBuffer = ByteBuffer.allocateDirect(4 * imgSize * imgSize * 3)
        inputBuffer.order(ByteOrder.nativeOrder())

        val intValues = IntArray(imgSize * imgSize)
        scaledBitmap.getPixels(intValues, 0, imgSize, 0, 0, imgSize, imgSize)

        for (pixelValue in intValues) {
            // DİKKAT: Model OpenCV (BGR) ile eğitildiği için Android'in (RGB) verisini ters çeviriyoruz.
            // Eski kod: R, G, B sırasındaydı.
            // Yeni kod: B, G, R sırası (OpenCV Standardı)

            // 1. Kanal: MAVİ (Blue) - Android'deki en son byte
            inputBuffer.putFloat(((pixelValue and 0xFF) / 255.0f))

            // 2. Kanal: YEŞİL (Green)
            inputBuffer.putFloat(((pixelValue shr 8 and 0xFF) / 255.0f))

            // 3. Kanal: KIRMIZI (Red) - Android'deki ilk byte
            inputBuffer.putFloat(((pixelValue shr 16 and 0xFF) / 255.0f))
        }

        // 3. Çıktı Alanı Hazırla (224x224x1)
        val outputBuffer = ByteBuffer.allocateDirect(4 * imgSize * imgSize * 1)
        outputBuffer.order(ByteOrder.nativeOrder())

        // 4. Çalıştır
        interpreter?.run(inputBuffer, outputBuffer)

        // 5. Çıktıyı İşle (Maske Bitmap'ine çevir)
        outputBuffer.rewind()
        val maskBitmap = Bitmap.createBitmap(imgSize, imgSize, Bitmap.Config.ARGB_8888)

        for (y in 0 until imgSize) {
            for (x in 0 until imgSize) {
                val value = outputBuffer.float
                // Eşik değeri 0.5 (Yapay zeka %50'den fazla eminse diş kabul et)
                if (value > 0.3f) {
                    maskBitmap.setPixel(x, y, Color.WHITE) // Diş olan yer Beyaz
                } else {
                    maskBitmap.setPixel(x, y, Color.TRANSPARENT)
                }
            }
        }
        return maskBitmap
    }
}