package com.asafalagoz.disbeyazlik // <- PAKET ADINI KONTROL ET

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.FileUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CurukTespitHelper(context: Context) {

    private var interpreter: Interpreter? = null

    // MobileNetV2 standart giriş boyutu 224x224'tür (Diğeri 256 idi)
    private val inputSize = 224

    init {
        try {
            // Yeni modeli yüklüyoruz
            val modelFile = FileUtil.loadMappedFile(context, "curuk_modeli.tflite")
            val options = Interpreter.Options()
            interpreter = Interpreter(modelFile, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // Bu fonksiyon bize 0.0 ile 1.0 arasında bir "Çürük Olasılığı" döndürecek
    fun curukAnaliziYap(bitmap: Bitmap): Float {
        if (interpreter == null) return -1f

        // 1. Resmi Hazırla (224x224 Boyutuna Getir)
        // Sündürme olmasın diye önce kare kırpıyoruz
        val dimension = if (bitmap.width < bitmap.height) bitmap.width else bitmap.height
        val x = (bitmap.width - dimension) / 2
        val y = (bitmap.height - dimension) / 2
        val croppedBitmap = Bitmap.createBitmap(bitmap, x, y, dimension, dimension)
        val resizedBitmap = Bitmap.createScaledBitmap(croppedBitmap, inputSize, inputSize, true)

        // 2. Veriyi Hazırla (ByteBuffer)
        val inputBuffer = ByteBuffer.allocateDirect(1 * inputSize * inputSize * 3 * 4)
        inputBuffer.order(ByteOrder.nativeOrder())

        val intValues = IntArray(inputSize * inputSize)
        resizedBitmap.getPixels(intValues, 0, inputSize, 0, 0, inputSize, inputSize)

        // Renkleri Normalize Et (0-255 -> 0.0-1.0)
        for (pixelValue in intValues) {
            val r = (pixelValue shr 16 and 0xFF) / 255.0f
            val g = (pixelValue shr 8 and 0xFF) / 255.0f
            val b = (pixelValue and 0xFF) / 255.0f

            // MobileNet RGB sever, ters çevirmeye gerek yok
            inputBuffer.putFloat(r)
            inputBuffer.putFloat(g)
            inputBuffer.putFloat(b)
        }

        // 3. Çıktı İçin Yer Ayır
        // Çıktı sadece 1 tane sayı olacak (Olasılık Skoru)
        val outputBuffer = ByteBuffer.allocateDirect(1 * 1 * 4)
        outputBuffer.order(ByteOrder.nativeOrder())

        // 4. Modeli Çalıştır
        interpreter?.run(inputBuffer, outputBuffer)

        // 5. Sonucu Oku
        outputBuffer.rewind()
        val olasilik = outputBuffer.float

        return olasilik
    }
}