package com.asafalagoz.disbeyazlik

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer

// Işık seviyesini dinleyen bir "Listener" arayüzü
interface IsikSeviyesiListener {
    fun onIsikOlcüldü(luma: Double)
}

class IsikAnalizHelper(private val listener: IsikSeviyesiListener) : ImageAnalysis.Analyzer {

    private var sonOlcumZamani = 0L

    override fun analyze(image: ImageProxy) {
        // İşlemciyi yormamak için saniyede sadece 5 kere ölçüm yapalım
        val suan = System.currentTimeMillis()
        if (suan - sonOlcumZamani < 200) { // 200ms bekle
            image.close()
            return
        }
        sonOlcumZamani = suan

        val buffer = image.planes[0].buffer
        val data = toByteArray(buffer)
        val pixels = data.map { it.toInt() and 0xFF }

        // Görüntüdeki tüm piksellerin ortalama parlaklığını al
        // (Luma formülü gerekmez, YUV formatında 'Y' kanalı zaten parlaklıktır)
        val average = pixels.average()

        listener.onIsikOlcüldü(average)

        image.close()
    }

    private fun toByteArray(buffer: ByteBuffer): ByteArray {
        buffer.rewind()
        val data = ByteArray(buffer.remaining())
        buffer.get(data)
        return data
    }
}