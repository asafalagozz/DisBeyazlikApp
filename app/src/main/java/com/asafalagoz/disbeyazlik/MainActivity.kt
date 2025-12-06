package com.asafalagoz.disbeyazlik

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.asafalagoz.disbeyazlik.databinding.ActivityMainBinding
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var viewBinding: ActivityMainBinding
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService

    // Yardımcı Sınıflar
    private lateinit var segmentasyonHelper: DisSegmentasyonHelper
    private lateinit var curukHelper: CurukTespitHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewBinding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(viewBinding.root)

        // Helperları Başlat
        segmentasyonHelper = DisSegmentasyonHelper(this)
        curukHelper = CurukTespitHelper(this)

        // İzin ve Kamera
        if (allPermissionsGranted()) startCamera() else requestPermissions()

        // Butonlar
        viewBinding.btnFotoCek.setOnClickListener { takePhotoForWhitening() }

        viewBinding.btnCurukAnaliz.setOnClickListener {
            Toast.makeText(this, "Çürük taraması yapılıyor...", Toast.LENGTH_SHORT).show()
            takePhotoForCaries()
        }

        viewBinding.imgSonuc.setOnClickListener { resetToCamera() }

        // --- ONAYLA BUTONU (KRİTİK ANALİZ BURADA) ---
        viewBinding.btnOnayla.setOnClickListener {
            val cekilenBitmap = (viewBinding.imgSonuc.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            if (cekilenBitmap != null) {
                // Koordinat Dönüşümleri
                val kutuRect = viewBinding.referansKutu.getKutuKoordinatlari()
                val oranX = cekilenBitmap.width.toFloat() / viewBinding.imgSonuc.width.toFloat()
                val oranY = cekilenBitmap.height.toFloat() / viewBinding.imgSonuc.height.toFloat()

                val gercekX = (kutuRect.left * oranX).toInt().coerceIn(0, cekilenBitmap.width - 1)
                val gercekY = (kutuRect.top * oranY).toInt().coerceIn(0, cekilenBitmap.height - 1)
                val gercekW = (kutuRect.width() * oranX).toInt().coerceIn(1, cekilenBitmap.width - gercekX)
                val gercekH = (kutuRect.height() * oranY).toInt().coerceIn(1, cekilenBitmap.height - gercekY)

                // BÜYÜK ANALİZİ BAŞLAT
                beyazlikAnaliziYap(cekilenBitmap, gercekX, gercekY, gercekW, gercekH)
            }
        }
        cameraExecutor = Executors.newSingleThreadExecutor()
    }

    // --- MERKEZİ ANALİZ FONKSİYONU ---
    private fun beyazlikAnaliziYap(bitmap: Bitmap, x: Int, y: Int, w: Int, h: Int) {

        // -----------------------------------------------------------
        // AŞAMA 1: REFERANS ANALİZİ (ORİJİNAL RESİM ÜZERİNDEN)
        // -----------------------------------------------------------
        var refL_toplam = 0.0
        var refL_KareToplam = 0.0
        var refA_toplam = 0.0
        var refB_toplam = 0.0
        var refPikselSayisi = 0

        // Renk Düzeltme Katsayıları için RGB
        var sumR = 0L; var sumG = 0L; var sumB = 0L

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, x, y, w, h)
        val lab = DoubleArray(3)

        for (color in pixels) {
            sumR += (color shr 16 and 0xFF); sumG += (color shr 8 and 0xFF); sumB += (color and 0xFF)

            // Bilimsel LAB Dönüşümü
            androidx.core.graphics.ColorUtils.colorToLAB(color, lab)

            val L = lab[0]
            refL_toplam += L
            refL_KareToplam += (L * L) // Standart sapma için kare toplamı
            refA_toplam += lab[1]
            refB_toplam += lab[2]
            refPikselSayisi++
        }

        val refCount = refPikselSayisi.toDouble().coerceAtLeast(1.0)
        val kagitAvgL = refL_toplam / refCount
        val kagitAvgA = refA_toplam / refCount
        val kagitAvgB = refB_toplam / refCount

        // -----------------------------------------------------------
        // AŞAMA 2: GÜVENLİK DUVARI (REFERANS KONTROLLERİ)
        // -----------------------------------------------------------

        // GÜVENLİK 1: Karanlık / Siyah / Gri Referans Tespiti
        // L değeri 0-100 arasındadır. 40 altı çok karanlıktır.
        if (kagitAvgL < 40.0) {
            hataGoster("Seçilen alan çok KARANLIK.\n\nLütfen ışık alan BEYAZ bir nesne seçin.")
            return // DİĞER AŞAMALARA GEÇMEZ!
        }

        // GÜVENLİK 2: Renkli Referans (Ten, Turuncu, Mavi vb.) Tespiti
        // Renk doygunluğu (Vektör uzunluğu) hesaplanır. Beyazda 0'a yakındır.
        val doygunluk = Math.sqrt((kagitAvgA * kagitAvgA) + (kagitAvgB * kagitAvgB))
        if (doygunluk > 30.0) {
            hataGoster("Seçilen alan RENKLİ görünüyor.\n(Ten rengi veya kıyafet seçmeyin.)\n\nLütfen saf BEYAZ bir kağıt kullanın.")
            return // DİĞER AŞAMALARA GEÇMEZ!
        }

        // GÜVENLİK 3: Homojen Olmayan (Karışık) Bölge Tespiti
        // Standart Sapma hesaplanır. Gözlük+Duvar karışımı sapmayı fırlatır.
        val varyans = (refL_KareToplam / refCount) - (kagitAvgL * kagitAvgL)
        val varyansSafe = if (varyans < 0) 0.0 else varyans
        val standartSapma = Math.sqrt(varyansSafe)

        if (standartSapma > 20.0) {
            hataGoster("Seçilen alan HOMOJEN DEĞİL (Karışık).\n\nKutunun içinde gözlük, parmak veya desen olmamalı.\nLütfen SADECE kağıdı seçin.")
            return // DİĞER AŞAMALARA GEÇMEZ!
        }

        Toast.makeText(this, "Referans Doğrulandı. Dişler Aranıyor...", Toast.LENGTH_SHORT).show()

        // -----------------------------------------------------------
        // AŞAMA 3: GÖRSEL DÜZELTME (SADECE AI GÖRSÜN DİYE)
        // -----------------------------------------------------------
        val avgR = (sumR / refCount).toFloat(); val avgG = (sumG / refCount).toFloat(); val avgB = (sumB / refCount).toFloat()
        val gainR = 255.0f / avgR.coerceAtLeast(1f); val gainG = 255.0f / avgG.coerceAtLeast(1f); val gainB = 255.0f / avgB.coerceAtLeast(1f)

        val duzeltilmisBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val tumPixels = IntArray(duzeltilmisBitmap.width * duzeltilmisBitmap.height)
        duzeltilmisBitmap.getPixels(tumPixels, 0, duzeltilmisBitmap.width, 0, 0, duzeltilmisBitmap.width, duzeltilmisBitmap.height)

        for (i in tumPixels.indices) {
            val p = tumPixels[i]
            val r = ((p shr 16 and 0xFF) * gainR).toInt().coerceIn(0, 255)
            val g = ((p shr 8 and 0xFF) * gainG).toInt().coerceIn(0, 255)
            val b = ((p and 0xFF) * gainB).toInt().coerceIn(0, 255)
            tumPixels[i] = android.graphics.Color.rgb(r, g, b)
        }
        duzeltilmisBitmap.setPixels(tumPixels, 0, duzeltilmisBitmap.width, 0, 0, duzeltilmisBitmap.width, duzeltilmisBitmap.height)

        // -----------------------------------------------------------
        // AŞAMA 4: YAPAY ZEKA VE DİŞ KONTROLÜ
        // -----------------------------------------------------------
        // Yapay zekaya AYDINLIK (Düzeltilmiş) resmi veriyoruz ki görsün.
        val maskeBitmap = segmentasyonHelper.analiziBaslat(duzeltilmisBitmap)

        if (maskeBitmap != null) {

            // DİŞ PİKSEL SAYIMI (Maske Doluluk Oranı)
            var disPikselSayisi = 0
            val mPixels = IntArray(maskeBitmap.width * maskeBitmap.height)
            maskeBitmap.getPixels(mPixels, 0, maskeBitmap.width, 0, 0, maskeBitmap.width, maskeBitmap.height)

            for (p in mPixels) {
                if (p != android.graphics.Color.TRANSPARENT) {
                    disPikselSayisi++
                }
            }

            // GÜVENLİK 4: Diş Yok / Ağız Kapalı / Yanlış Yeri Tanıma
            // 500 pikselin altı gürültüdür (Noise).
            if (disPikselSayisi < 500) {
                hataGoster("DİŞ TESPİT EDİLEMEDİ!\n\nSebepler:\n1. Ağzınız kapalı olabilir.\n2. Dişlerinizi göstermiyor olabilirsiniz.\n3. Yanlış bir yeri çekmiş olabilirsiniz.")
                return // DİĞER AŞAMALARA GEÇMEZ!
            }

            // -----------------------------------------------------------
            // AŞAMA 5: BİLİMSEL SKORLAMA VE SONUÇ
            // -----------------------------------------------------------

            // Ekrana güzel görünen (düzeltilmiş) resmi bas
            viewBinding.imgSonuc.setImageBitmap(duzeltilmisBitmap)
            viewBinding.referansKutu.visibility = View.GONE
            viewBinding.btnOnayla.visibility = View.GONE

            // DİKKAT: Matematiği ORİJİNAL (bitmap) resim üzerinden yapıyoruz.
            // Böylece şişirilmiş puan değil, bilimsel gerçek puan çıkar.
            val skor = skorHesaplaAdil(bitmap, maskeBitmap, kagitAvgL, kagitAvgB)

            val mesaj = getMotivationMessage(skor)

            android.app.AlertDialog.Builder(this)
                .setTitle("🦷 Analiz Raporu")
                .setMessage("BEYAZLIK SKORU: %${"%.1f".format(skor)}\n\n$mesaj")
                .setPositiveButton("HARİKA") { _, _ -> resetToCamera() }
                .setCancelable(false)
                .show()
        }
    }

    // --- BİLİMSEL VE ADİL HESAPLAMA (ORANLAR DÜZELTİLDİ) ---
    private fun skorHesaplaAdil(img: Bitmap, maske: Bitmap, refL: Double, refB: Double): Double {
        var disL = 0.0; var disB = 0.0; var count = 0
        val w = 256; val h = 256
        val scaledImg = Bitmap.createScaledBitmap(img, w, h, true)
        val pixels = IntArray(w * h); val mPixels = IntArray(w * h)
        scaledImg.getPixels(pixels, 0, w, 0, 0, w, h); maske.getPixels(mPixels, 0, w, 0, 0, w, h)
        val lab = DoubleArray(3)

        for (i in pixels.indices) {
            if (mPixels[i] != android.graphics.Color.TRANSPARENT) {
                androidx.core.graphics.ColorUtils.colorToLAB(pixels[i], lab)
                disL += lab[0]; disB += lab[2]; count++
            }
        }
        if (count == 0) return 0.0
        val avgL = disL / count
        val avgB = disB / count

        // 1. Parlaklık Kriteri (Gölge Toleransı %65)
        // Dişler kağıdın %65'i kadar parlaksa tam puan alır.
        val puanL = (avgL / (refL * 0.65)) * 100.0

        // 2. Renk Cezası (Sarılık)
        // Kağıtla diş arasındaki sarılık farkı x 3.0 ceza puanı.
        val sarilikFarki = (avgB - refB).coerceAtLeast(0.0)
        val cezaRenk = sarilikFarki * 3.0

        // 3. Ham Skor
        var rawSkor = puanL.coerceAtMost(100.0) - cezaRenk

        // 4. Algısal Düzeltme (+15 Puan)
        // İnsan gözü logaritmik görür, kamera lineer. Bu farkı kapatmak için taban puan.
        var finalSkor = rawSkor + 15.0

        return finalSkor.coerceIn(10.0, 99.0)
    }

    private fun getMotivationMessage(score: Double): String {
        return when {
            score < 50 -> "Doğal tonlarda.\nBeyazlatma ürünleri ile hızlı fark yaratabilirsiniz."
            score < 70 -> "Gayet sağlıklı ve doğal!\nBiraz bakımla daha da parlayabilir."
            score < 85 -> "Harika bir beyazlık!\nBu ışıltıyı korumak için kahve/çay tüketimine dikkat edin."
            else -> "MÜKEMMEL! 🌟\nHollywood gülüşü standartlarında!"
        }
    }

    // --- YARDIMCI FONKSİYONLAR ---
    private fun hataGoster(mesaj: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle("Hatalı İşlem")
            .setMessage(mesaj)
            .setPositiveButton("Tamam", null)
            .setCancelable(false)
            .show()
    }

    private fun resetToCamera() {
        viewBinding.imgSonuc.visibility = View.GONE
        viewBinding.referansKutu.visibility = View.GONE
        viewBinding.btnOnayla.visibility = View.GONE
        viewBinding.viewFinder.visibility = View.VISIBLE
        viewBinding.btnFotoCek.visibility = View.VISIBLE
        viewBinding.btnCurukAnaliz.visibility = View.VISIBLE
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(viewBinding.viewFinder.surfaceProvider) }
            imageCapture = ImageCapture.Builder().build()
            val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageCapture)
            } catch (exc: Exception) { Log.e("Camera", "Hata", exc) }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhotoForWhitening() {
        val imageCapture = imageCapture ?: return
        imageCapture.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
            override fun onError(exc: ImageCaptureException) {}
            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = imageProxyToBitmap(image)
                image.close()
                if (bitmap != null) {
                    viewBinding.viewFinder.visibility = View.GONE
                    viewBinding.imgSonuc.setImageBitmap(bitmap)
                    viewBinding.imgSonuc.visibility = View.VISIBLE
                    viewBinding.referansKutu.visibility = View.VISIBLE
                    viewBinding.btnOnayla.visibility = View.VISIBLE
                    viewBinding.btnFotoCek.visibility = View.GONE
                    viewBinding.btnCurukAnaliz.visibility = View.GONE
                    Toast.makeText(baseContext, "Kutuyu BEYAZ KAĞIDIN üzerine sürükleyin.", Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    private fun takePhotoForCaries() {
        val imageCapture = imageCapture ?: return
        if (imageCapture.flashMode != ImageCapture.FLASH_MODE_ON) imageCapture.flashMode = ImageCapture.FLASH_MODE_ON
        imageCapture.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
            override fun onError(exc: ImageCaptureException) {}
            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = imageProxyToBitmap(image)
                image.close()
                if (bitmap != null) {
                    viewBinding.viewFinder.visibility = View.GONE
                    viewBinding.imgSonuc.setImageBitmap(bitmap)
                    viewBinding.imgSonuc.visibility = View.VISIBLE
                    viewBinding.btnFotoCek.visibility = View.GONE
                    viewBinding.btnCurukAnaliz.visibility = View.GONE

                    val riskPuani = curukHelper.curukAnaliziYap(bitmap)
                    val mesaj = if (riskPuani > 0.5) "⚠️ DİKKAT!\nModel Puanı: $riskPuani\nÇürük riski tespit edildi." else "✅ TEMİZ\nModel Puanı: $riskPuani"
                    android.app.AlertDialog.Builder(this@MainActivity).setTitle("Klinik Analiz").setMessage(mesaj).setPositiveButton("Tamam") { _, _ -> resetToCamera() }.show()
                }
            }
        })
    }

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()); buffer.get(bytes)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val matrix = Matrix()
        matrix.postRotate(image.imageInfo.rotationDegrees.toFloat())
        matrix.postScale(-1f, 1f) // Ayna Etkisi (Mirror)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private val activityResultLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (allPermissionsGranted()) startCamera() }
    private fun requestPermissions() { activityResultLauncher.launch(REQUIRED_PERMISSIONS) }
    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all { ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED }
    companion object {
        private val REQUIRED_PERMISSIONS = mutableListOf(Manifest.permission.CAMERA).toTypedArray()
    }
}