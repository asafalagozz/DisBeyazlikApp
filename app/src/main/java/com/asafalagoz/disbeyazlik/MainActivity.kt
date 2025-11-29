package com.asafalagoz.disbeyazlik // <- PAKET ADINI KONTROL ET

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
    private lateinit var segmentasyonHelper: DisSegmentasyonHelper
    private lateinit var curukHelper: CurukTespitHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewBinding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(viewBinding.root)

        segmentasyonHelper = DisSegmentasyonHelper(this)
        curukHelper = CurukTespitHelper(this)

        if (allPermissionsGranted()) startCamera() else requestPermissions()

        viewBinding.btnFotoCek.setOnClickListener { takePhotoForWhitening() }

        viewBinding.btnCurukAnaliz.setOnClickListener {
            Toast.makeText(this, "Çürük taraması yapılıyor...", Toast.LENGTH_SHORT).show()
            takePhotoForCaries()
        }

        viewBinding.imgSonuc.setOnClickListener { resetToCamera() }

        viewBinding.btnOnayla.setOnClickListener {
            val cekilenBitmap = (viewBinding.imgSonuc.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            if (cekilenBitmap != null) {
                val kutuRect = viewBinding.referansKutu.getKutuKoordinatlari()
                val oranX = cekilenBitmap.width.toFloat() / viewBinding.imgSonuc.width.toFloat()
                val oranY = cekilenBitmap.height.toFloat() / viewBinding.imgSonuc.height.toFloat()
                val gercekX = (kutuRect.left * oranX).toInt().coerceIn(0, cekilenBitmap.width - 1)
                val gercekY = (kutuRect.top * oranY).toInt().coerceIn(0, cekilenBitmap.height - 1)
                val gercekW = (kutuRect.width() * oranX).toInt().coerceIn(1, cekilenBitmap.width - gercekX)
                val gercekH = (kutuRect.height() * oranY).toInt().coerceIn(1, cekilenBitmap.height - gercekY)

                beyazlikAnaliziYap(cekilenBitmap, gercekX, gercekY, gercekW, gercekH)
            }
        }
        cameraExecutor = Executors.newSingleThreadExecutor()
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
            } catch (exc: Exception) { Log.e(TAG, "Hata", exc) }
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
        // Çürük için flaşı aç (Arka Kamera ise çalışır, Ön kamerada ekran parlar)
        if (imageCapture.flashMode != ImageCapture.FLASH_MODE_ON) {
            imageCapture.flashMode = ImageCapture.FLASH_MODE_ON
        }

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

                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Klinik Analiz")
                        .setMessage(mesaj)
                        .setPositiveButton("Tamam") { _, _ -> resetToCamera() }
                        .show()
                }
            }
        })
    }

    private fun beyazlikAnaliziYap(bitmap: Bitmap, x: Int, y: Int, w: Int, h: Int) {
        // --- 1. REFERANS ANALİZİ (GÜVENLİK DUVARI) ---
        var refL_toplam = 0.0; var refL_KareToplam = 0.0; var refA_toplam = 0.0; var refB_toplam = 0.0; var refPikselSayisi = 0
        var sumR = 0L; var sumG = 0L; var sumB = 0L

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, x, y, w, h)
        val lab = DoubleArray(3)

        for (color in pixels) {
            sumR += (color shr 16 and 0xFF); sumG += (color shr 8 and 0xFF); sumB += (color and 0xFF)
            androidx.core.graphics.ColorUtils.colorToLAB(color, lab)
            refL_toplam += lab[0]; refL_KareToplam += (lab[0] * lab[0])
            refA_toplam += lab[1]; refB_toplam += lab[2]
            refPikselSayisi++
        }

        val refCount = refPikselSayisi.toDouble().coerceAtLeast(1.0)
        val kagitAvgL = refL_toplam / refCount
        val kagitAvgA = refA_toplam / refCount
        val kagitAvgB = refB_toplam / refCount

        // HATA KONTROLLERİ
        if (kagitAvgL < 40.0) { hataGoster("Seçilen alan çok KARANLIK."); return }
        if (Math.sqrt((kagitAvgA * kagitAvgA) + (kagitAvgB * kagitAvgB)) > 30.0) { hataGoster("Seçilen alan RENKLİ."); return }
        if (Math.sqrt(((refL_KareToplam / refCount) - (kagitAvgL * kagitAvgL)).coerceAtLeast(0.0)) > 20.0) { hataGoster("Seçilen alan KARIŞIK."); return }

        Toast.makeText(this, "Analiz Başlatılıyor...", Toast.LENGTH_SHORT).show()

        // --- 2. GÖRSEL DÜZELTME (Hem AI hem Hesaplama için) ---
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

        // --- 3. YAPAY ZEKA (DÜZELTİLMİŞ RESİMLE - Dün Geceki Gibi) ---
        val maskeBitmap = segmentasyonHelper.analiziBaslat(duzeltilmisBitmap)

        if (maskeBitmap != null) {
            // DİŞ KONTROLÜ
            var disPikselSayisi = 0
            val mPixels = IntArray(maskeBitmap.width * maskeBitmap.height)
            maskeBitmap.getPixels(mPixels, 0, maskeBitmap.width, 0, 0, maskeBitmap.width, maskeBitmap.height)
            for (p in mPixels) if (p != android.graphics.Color.TRANSPARENT) disPikselSayisi++

            if (disPikselSayisi < 300) { hataGoster("DİŞ BULUNAMADI!"); return }

            // SONUÇ GÖSTER
            viewBinding.imgSonuc.setImageBitmap(duzeltilmisBitmap)
            viewBinding.referansKutu.visibility = View.GONE
            viewBinding.btnOnayla.visibility = View.GONE

            // SKORLAMA (Düzeltilmiş resim üzerinden ama SIKI formülle)
            val skor = skorHesaplaSiki(duzeltilmisBitmap, maskeBitmap)
            val mesaj = getMotivationMessage(skor)

            android.app.AlertDialog.Builder(this)
                .setTitle("🦷 Analiz Raporu")
                .setMessage("BEYAZLIK SKORU: %${"%.1f".format(skor)}\n\n$mesaj")
                .setPositiveButton("HARİKA") { _, _ -> resetToCamera() }
                .setCancelable(false)
                .show()
        }
    }

    // --- SKOR HESAPLAMA (ADİL KALİBRASYON - v4.0) ---
    private fun skorHesaplaSiki(img: Bitmap, maske: Bitmap): Double {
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

        // 1. Parlaklık: Kağıdın %65'i kadar parlaksa tam puan ver (Gölge toleransı)
        // Referans L=100 kabul edildiği için hedef 65.
        var puanL = (avgL / 65.0) * 100.0
        puanL = puanL.coerceAtMost(100.0)

        // 2. Renk Cezası: Cezayı 4.0'dan 3.0'a indirdik.
        // b değeri arttıkça puan düşer.
        val cezaRenk = avgB * 3.0

        // 3. Hesaplama: PuanL'den renk cezasını düş
        var rawSkor = puanL - cezaRenk

        // 4. İnsan Algısı Düzeltmesi (Gamma Correction gibi)
        // %43 çıkan sonucu %65-70 bandına taşımak için +20 ekliyoruz.
        // Amaç: Kullanıcıyı demotive etmemek.
        var finalSkor = rawSkor + 20.0

        return finalSkor.coerceIn(10.0, 99.0)
    }

    private fun getMotivationMessage(score: Double): String {
        return when {
            score < 50 -> "Doğal tonlarda.\nBeyazlatma ile fark yaratabilirsiniz."
            score < 70 -> "Gayet sağlıklı!\nBiraz bakımla daha da parlayabilir."
            score < 85 -> "Harika beyazlık!\nBu ışıltıyı koruyun."
            else -> "MÜKEMMEL!\nHollywood gülüşü!"
        }
    }

    private fun hataGoster(mesaj: String) {
        android.app.AlertDialog.Builder(this).setTitle("Hata").setMessage(mesaj).setPositiveButton("Tamam", null).show()
    }

    private fun resetToCamera() {
        viewBinding.imgSonuc.visibility = View.GONE
        viewBinding.referansKutu.visibility = View.GONE
        viewBinding.btnOnayla.visibility = View.GONE
        viewBinding.viewFinder.visibility = View.VISIBLE
        viewBinding.btnFotoCek.visibility = View.VISIBLE
        viewBinding.btnCurukAnaliz.visibility = View.VISIBLE
    }
    private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()); buffer.get(bytes)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

        val matrix = Matrix()
        matrix.postRotate(image.imageInfo.rotationDegrees.toFloat())

        // --- DÜZELTME BURADA ---
        // 'lensFacing' kontrolünü sildik çünkü hata veriyor.
        // Zaten 'startCamera' fonksiyonunda Ön Kamera (Front) seçtiğimiz için
        // her halükarda ayna etkisi (Mirror) yapmamız lazım.
        matrix.postScale(-1f, 1f)

        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
    private val activityResultLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (allPermissionsGranted()) startCamera() }
    private fun requestPermissions() { activityResultLauncher.launch(REQUIRED_PERMISSIONS) }
    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all { ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED }
    override fun onDestroy() { super.onDestroy(); cameraExecutor.shutdown() }
    companion object {
        private const val TAG = "DisApp"
        private val REQUIRED_PERMISSIONS = mutableListOf(Manifest.permission.CAMERA).toTypedArray()
    }
}