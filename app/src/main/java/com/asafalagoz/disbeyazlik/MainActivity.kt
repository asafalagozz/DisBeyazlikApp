package com.asafalagoz.disbeyazlik

import android.Manifest
import android.app.Dialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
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
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var viewBinding: ActivityMainBinding
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService

    // Yardımcı Sınıflar
    private lateinit var segmentasyonHelper: DisSegmentasyonHelper
    private lateinit var curukHelper: CurukTespitHelper

    // Yükleme Diyalogu
    private var loadingDialog: Dialog? = null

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

        // --- ONAYLA BUTONU ---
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

    // --- MERKEZİ ANALİZ FONKSİYONU ---
    private fun beyazlikAnaliziYap(bitmap: Bitmap, x: Int, y: Int, w: Int, h: Int) {

        // --- 1. REFERANS ANALİZİ ---
        var refL_toplam = 0.0; var refL_KareToplam = 0.0
        var refA_toplam = 0.0; var refB_toplam = 0.0; var refPikselSayisi = 0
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

        // 🛡️ GÜVENLİK DUVARLARI 🛡️
        if (kagitAvgL < 55.0) { hataGoster("Referans Alanı Çok KARANLIK.\nLütfen aydınlık bir BEYAZ KAĞIT seçin."); return }

        val doygunluk = Math.sqrt((kagitAvgA * kagitAvgA) + (kagitAvgB * kagitAvgB))
        if (doygunluk > 18.0) { hataGoster("Referans RENKLİ görünüyor.\nLütfen saf BEYAZ bir kağıt kullanın."); return }

        val varyans = (refL_KareToplam / refCount) - (kagitAvgL * kagitAvgL)
        val standartSapma = Math.sqrt(if (varyans < 0) 0.0 else varyans)
        if (standartSapma > 13.0) { hataGoster("Referans KARIŞIK (Homojen Değil).\nSadece temiz beyaz kağıdı çerçeveleyin."); return }

        if (kagitAvgL > 98.0) { hataGoster("Işık ÇOK PARLAK (Patlamış).\nLütfen ışığı biraz azaltın."); return }

        // --- GÖRSEL DÜZELTME ---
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
            tumPixels[i] = Color.rgb(r, g, b)
        }
        duzeltilmisBitmap.setPixels(tumPixels, 0, duzeltilmisBitmap.width, 0, 0, duzeltilmisBitmap.width, duzeltilmisBitmap.height)

        // --- YAPAY ZEKA ---
        val maskeBitmap = segmentasyonHelper.analiziBaslat(duzeltilmisBitmap)

        if (maskeBitmap != null) {

            // Diş Kontrolü
            var disPikselSayisi = 0
            val mPixels = IntArray(maskeBitmap.width * maskeBitmap.height)
            maskeBitmap.getPixels(mPixels, 0, maskeBitmap.width, 0, 0, maskeBitmap.width, maskeBitmap.height)
            for (p in mPixels) if (p != Color.TRANSPARENT) disPikselSayisi++

            if (disPikselSayisi < 50) {
                hataGoster("DİŞ TESPİT EDİLEMEDİ!\n\nLütfen dişlerinizi gösterin.");
                return
            }

            // --- PROFESYONEL AKIŞ ---
            // 1. Loading Animasyonunu çağır
            showLoadingAnimation {

                // A. Boyama (Mavi Katman)
                val boyaliSonuc = boyamaYap(duzeltilmisBitmap, maskeBitmap)
                viewBinding.imgSonuc.setImageBitmap(boyaliSonuc)

                viewBinding.referansKutu.visibility = View.GONE
                viewBinding.btnOnayla.visibility = View.GONE

                // B. Skor Hesaplama
                val anaSkor = skorHesaplaAdil(bitmap, maskeBitmap, kagitAvgL, kagitAvgB)
                val minSkor = anaSkor
                val maxSkor = (anaSkor + 3.5).coerceAtMost(99.9)
                val mesaj = getMotivationMessage(anaSkor)

                // C. Bottom Sheet Gösterimi
                showResultBottomSheet(anaSkor, minSkor, maxSkor, mesaj)
            }
        }
    }

    // --- SONUÇ KARTINI GÖSTER (BOTTOM SHEET) ---
    private fun showResultBottomSheet(anaSkor: Double, min: Double, max: Double, mesaj: String) {
        // BottomSheetDialog import edildiğinden emin ol
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)

        // DÜZELTME BURADA: Dosya ismini senin dosyanla aynı yaptık (alt çizgili)
        val view = layoutInflater.inflate(R.layout.dialog_result_bottom_sheet, null)

        // View elemanlarını bul
        val txtSkor = view.findViewById<android.widget.TextView>(R.id.txtSkorBuyuk)
        val txtMsg = view.findViewById<android.widget.TextView>(R.id.txtMesaj)
        val txtRange = view.findViewById<android.widget.TextView>(R.id.txtAralik)
        val progressBar = view.findViewById<android.widget.ProgressBar>(R.id.progressSkor)
        val btnOk = view.findViewById<android.widget.Button>(R.id.btnTamamla)

        // Verileri Yerleştir
        txtSkor.text = "%${anaSkor.toInt()}"
        txtMsg.text = mesaj
        txtRange.text = "Referans Aralığı: %${"%.1f".format(min)} - %${"%.1f".format(max)}"

        // İlerleme çubuğunu ayarla
        progressBar.progress = anaSkor.toInt()

        // Butona basınca ne olsun?
        btnOk.setOnClickListener {
            dialog.dismiss() // Kutuyu kapat
            resetToCamera()  // Kameraya dön
        }

        // Göster
        dialog.setCancelable(false)
        dialog.setContentView(view)
        dialog.show()
    }
    // --- SKOR HESAPLAMA ---
    private fun skorHesaplaAdil(img: Bitmap, maske: Bitmap, refL: Double, refB: Double): Double {
        var disL = 0.0; var disB = 0.0; var count = 0
        val w = 256; val h = 256
        val scaledImg = Bitmap.createScaledBitmap(img, w, h, true)
        val pixels = IntArray(w * h); val mPixels = IntArray(w * h)
        scaledImg.getPixels(pixels, 0, w, 0, 0, w, h); maske.getPixels(mPixels, 0, w, 0, 0, w, h)
        val lab = DoubleArray(3)

        for (i in pixels.indices) {
            if (mPixels[i] != Color.TRANSPARENT) {
                androidx.core.graphics.ColorUtils.colorToLAB(pixels[i], lab)
                disL += lab[0]; disB += lab[2]; count++
            }
        }
        if (count == 0) return 0.0
        val avgL = disL / count
        val avgB = disB / count

        // Dinamik Zorluk Ayarı
        var hedefOran = 0.65 // Varsayılan

        if (refL < 60.0) {
            hedefOran = 0.95 // Çok Zor
        } else if (refL < 80.0) {
            hedefOran = 0.80 // Zor
        }

        val puanL = (avgL / (refL * hedefOran)) * 100.0
        val cezaRenk = (avgB - refB).coerceAtLeast(0.0) * 4.0

        var rawSkor = puanL.coerceAtMost(100.0) - cezaRenk
        var finalSkor = rawSkor + 10.0

        if (refL > 95.0) {
            finalSkor -= (refL - 95.0) * 2.0
        }

        return finalSkor.coerceIn(10.0, 98.5)
    }

    private fun getMotivationMessage(score: Double): String {
        return when {
            score < 50 -> "Doğal tonlarda.\nBeyazlatma ürünleri ile hızlı fark yaratabilirsiniz."
            score < 70 -> "Gayet sağlıklı ve doğal!\nBiraz bakımla daha da parlayabilir."
            score < 85 -> "Harika bir beyazlık!\nBu ışıltıyı koruyun."
            else -> "MÜKEMMEL! 🌟\nHollywood gülüşü standartlarında!"
        }
    }

    // --- 2. YÜKLEME ANİMASYONU ---
    private fun showLoadingAnimation(onComplete: () -> Unit) {
        loadingDialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        loadingDialog?.setContentView(R.layout.dialog_loading)
        loadingDialog?.setCancelable(false)
        loadingDialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        loadingDialog?.show()

        val txtStatus = loadingDialog?.findViewById<TextView>(R.id.txtLoadingStatus)
        val handler = Handler(Looper.getMainLooper())

        txtStatus?.text = "Referans ve Işık Taranıyor..."

        handler.postDelayed({
            txtStatus?.text = "Diş Dokusu Tespit Ediliyor..."
        }, 1000)

        handler.postDelayed({
            txtStatus?.text = "Renk Kalibrasyonu Yapılıyor..."
        }, 2000)

        handler.postDelayed({
            loadingDialog?.dismiss()
            onComplete()
        }, 3000)
    }

    // --- 3. BOYAMA ---
    private fun boyamaYap(orijinal: Bitmap, maske: Bitmap): Bitmap {
        val w = orijinal.width
        val h = orijinal.height
        val sonucBitmap = orijinal.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(sonucBitmap)
        val buyutulmusMaske = Bitmap.createScaledBitmap(maske, w, h, true)
        val maskePaint = Paint()
        maskePaint.colorFilter = PorterDuffColorFilter(
            Color.CYAN,
            PorterDuff.Mode.SRC_IN
        )
        maskePaint.alpha = 80
        canvas.drawBitmap(buyutulmusMaske, 0f, 0f, maskePaint)
        return sonucBitmap
    }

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