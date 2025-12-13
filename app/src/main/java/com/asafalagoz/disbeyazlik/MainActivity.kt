package com.asafalagoz.disbeyazlik // <-- Kendi paket adınla aynı olduğundan emin ol!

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
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.asafalagoz.disbeyazlik.databinding.ActivityMainBinding
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity(), IsikSeviyesiListener {

    private lateinit var viewBinding: ActivityMainBinding
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService
    private var kameraYonu = CameraSelector.DEFAULT_FRONT_CAMERA

    // Yardımcı Sınıflar
    private lateinit var segmentasyonHelper: DisSegmentasyonHelper
    private lateinit var curukHelper: CurukTespitHelper

    // Yükleme Diyalogu
    private var loadingDialog: Dialog? = null

    // Mod Kontrolü (Varsayılan Beyazlık)
    private var aktifMod = "MOD_BEYAZLIK"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewBinding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(viewBinding.root)

        // Helperları Başlat
        segmentasyonHelper = DisSegmentasyonHelper(this)

// CurukHelper başlatma (DÜZELTİLMİŞ HALİ)
        curukHelper = CurukTespitHelper(this, object : CurukTespitHelper.DetectorListener {
            override fun onEmptyDetect() {
                runOnUiThread {
                    // Ekranda o an duran resmi al
                    val currentBitmap = (viewBinding.imgSonuc.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                    if (currentBitmap != null) {
                        // Sonuç listesi boş olarak gönder (Temiz diş senaryosu)
                        handleCariesResult(emptyList(), currentBitmap)
                    }
                }
            }

            override fun onDetect(results: List<DetectionResult>, inferenceTime: Long) {
                runOnUiThread {
                    // Ekranda o an duran resmi al
                    val currentBitmap = (viewBinding.imgSonuc.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                    if (currentBitmap != null) {
                        // Sonuçları işle ve çiz (Çürük var senaryosu)
                        handleCariesResult(results, currentBitmap)
                    }
                }
            }

            override fun onError(error: String) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "Hata: $error", Toast.LENGTH_LONG).show()
                }
            }
        })
        cameraExecutor = Executors.newSingleThreadExecutor()

        // --- 1. MODU AL (Menüden gelen veriyi oku) ---
        aktifMod = intent.getStringExtra("SECILEN_MOD") ?: "MOD_BEYAZLIK"

        // --- 2. ARAYÜZÜ AYARLA ---
        arayuzuAyarla()

        // İzin ve Kamera
        if (allPermissionsGranted()) startCamera() else requestPermissions()

        // --- KAMERA ÇEVİRME BUTONU ---
        viewBinding.btnKameraCevir.setOnClickListener {
            kameraYonu = if (kameraYonu == CameraSelector.DEFAULT_FRONT_CAMERA) {
                CameraSelector.DEFAULT_BACK_CAMERA
            } else {
                CameraSelector.DEFAULT_FRONT_CAMERA
            }
            startCamera()
            viewBinding.btnKameraCevir.animate().rotationBy(180f).setDuration(300).start()
        }

        // Sonuç resmine tıklayınca kameraya dön
        viewBinding.imgSonuc.setOnClickListener { resetToCamera() }

        // --- ONAYLA BUTONU (Sadece Beyazlık Modunda Çalışır) ---
        viewBinding.btnOnayla.setOnClickListener {
            val cekilenBitmap = (viewBinding.imgSonuc.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            if (cekilenBitmap != null) {
                // Koordinat Hesaplamaları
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
    }

    // --- ARAYÜZÜ MODA GÖRE DÜZENLEME ---
    private fun arayuzuAyarla() {
        // Eski butonu gizle (Artık tek buton kullanıyoruz)
        viewBinding.btnCurukAnaliz.visibility = View.GONE

        if (aktifMod == "MOD_BEYAZLIK") {
            // BEYAZLIK MODU
            viewBinding.btnFotoCek.text = "BEYAZLIK İÇİN ÇEK"
            viewBinding.btnFotoCek.backgroundTintList = ContextCompat.getColorStateList(this, R.color.teal_200)

            // Tıklama Olayı: Beyazlık
            viewBinding.btnFotoCek.setOnClickListener { takePhotoForWhitening() }

            // Not: Referans kutusu henüz görünmez, fotoğraf çekilince görünecek.
            viewBinding.referansKutu.visibility = View.GONE

        } else {
            // ÇÜRÜK MODU
            viewBinding.btnFotoCek.text = "ÇÜRÜK TARAMASI YAP"
            viewBinding.btnFotoCek.backgroundTintList = ContextCompat.getColorStateList(this, android.R.color.holo_red_light)

            // Tıklama Olayı: Çürük
            viewBinding.btnFotoCek.setOnClickListener {
                Toast.makeText(this, "Çürük taraması yapılıyor...", Toast.LENGTH_SHORT).show()
                takePhotoForCaries()
            }

            // Bu modda referans kutusu hiç kullanılmaz
            viewBinding.referansKutu.visibility = View.GONE
        }
    }

    // --- KAMERAYA SIFIRLAMA ---
    private fun resetToCamera() {
        // Sonuçları gizle
        viewBinding.imgSonuc.visibility = View.GONE
        viewBinding.btnOnayla.visibility = View.GONE
        viewBinding.referansKutu.visibility = View.GONE

        // Kamerayı göster
        viewBinding.viewFinder.visibility = View.VISIBLE
        viewBinding.btnFotoCek.visibility = View.VISIBLE

        // Işık barını göster
        viewBinding.root.findViewById<View>(R.id.panel_isik_uyari).visibility = View.VISIBLE
    }

    // --- BEYAZLIK ANALİZİ ---
    private fun beyazlikAnaliziYap(bitmap: Bitmap, x: Int, y: Int, w: Int, h: Int) {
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

        // Güvenlik Duvarları
        if (kagitAvgL < 72.0) {
            hataGoster("Referans Yetersiz Işık Alıyor.\nLütfen daha aydınlık bir referans kullanın.")
            return
        }
        val doygunluk = Math.sqrt((kagitAvgA * kagitAvgA) + (kagitAvgB * kagitAvgB))
        if (doygunluk > 18.0) { hataGoster("Referans RENKLİ görünüyor.\nLütfen saf BEYAZ bir kağıt kullanın."); return }
        val varyans = (refL_KareToplam / refCount) - (kagitAvgL * kagitAvgL)
        val standartSapma = Math.sqrt(if (varyans < 0) 0.0 else varyans)
        if (standartSapma > 13.0) { hataGoster("Referans KARIŞIK.\nSadece temiz beyaz kağıdı çerçeveleyin."); return }
        if (kagitAvgL > 98.0) { hataGoster("Işık ÇOK PARLAK.\nLütfen ışığı biraz azaltın."); return }

        // Görsel Düzeltme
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

        // Yapay Zeka Segmentasyon
        val maskeBitmap = segmentasyonHelper.analiziBaslat(duzeltilmisBitmap)

        if (maskeBitmap != null) {
            var disL_toplam = 0.0
            var disCount = 0
            val wSmall = 224; val hSmall = 224
            val smallImg = Bitmap.createScaledBitmap(bitmap, wSmall, hSmall, true)
            val smallMask = Bitmap.createScaledBitmap(maskeBitmap, wSmall, hSmall, true)
            val pSmall = IntArray(wSmall * hSmall); val mSmall = IntArray(wSmall * hSmall)
            smallImg.getPixels(pSmall, 0, wSmall, 0, 0, wSmall, hSmall)
            smallMask.getPixels(mSmall, 0, wSmall, 0, 0, wSmall, hSmall)
            val labCheck = DoubleArray(3)

            for (i in pSmall.indices) {
                if (mSmall[i] != android.graphics.Color.TRANSPARENT) {
                    androidx.core.graphics.ColorUtils.colorToLAB(pSmall[i], labCheck)
                    disL_toplam += labCheck[0]
                    disCount++
                }
            }

            if (disCount < 50) {
                hataGoster("DİŞ TESPİT EDİLEMEDİ!\nLütfen dişlerinizi gösterin."); return
            }

            val disAvgL = disL_toplam / disCount
            if (disAvgL > (kagitAvgL * 1.05)) {
                hataGoster("HATALI REFERANS!\nDişler kağıttan parlak olamaz."); return
            }

            showLoadingAnimation {
                val boyaliSonuc = boyamaYap(duzeltilmisBitmap, maskeBitmap)
                viewBinding.imgSonuc.setImageBitmap(boyaliSonuc)
                viewBinding.referansKutu.visibility = View.GONE
                viewBinding.btnOnayla.visibility = View.GONE

                val anaSkor = skorHesaplaAdil(bitmap, maskeBitmap, kagitAvgL, kagitAvgB)
                val minSkor = anaSkor
                val maxSkor = (anaSkor + 3.5).coerceAtMost(99.9)
                val mesaj = getMotivationMessage(anaSkor)

                showResultBottomSheet(anaSkor, minSkor, maxSkor, mesaj, duzeltilmisBitmap, maskeBitmap)
            }
        }
    }

    private fun showResultBottomSheet(anaSkor: Double, min: Double, max: Double, mesaj: String, originalImg: Bitmap, maskeImg: Bitmap) {
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_result_bottom_sheet, null)

        val txtSkor = view.findViewById<TextView>(R.id.txtSkorBuyuk)
        val txtMsg = view.findViewById<TextView>(R.id.txtMesaj)
        val txtRange = view.findViewById<TextView>(R.id.txtAralik)
        val progressBar = view.findViewById<ProgressBar>(R.id.progressSkor)
        val btnOk = view.findViewById<Button>(R.id.btnTamamla)
        val btnSimule = view.findViewById<Button>(R.id.btnSimuleEt)

        // Öneri Kartı
        val cardOneri = view.findViewById<androidx.cardview.widget.CardView>(R.id.cardOneri)
        val txtOneriBaslik = view.findViewById<TextView>(R.id.txtOneriBaslik)
        val txtOneriIcerik = view.findViewById<TextView>(R.id.txtOneriIcerik)
        val txtOneriIkon = view.findViewById<TextView>(R.id.txtOneriIkon)

        txtSkor.text = "%${anaSkor.toInt()}"
        txtMsg.text = mesaj
        txtRange.text = "Referans Aralığı: %${"%.1f".format(min)} - %${"%.1f".format(max)}"
        progressBar.progress = anaSkor.toInt()

        when {
            anaSkor < 60 -> {
                cardOneri.setCardBackgroundColor(Color.parseColor("#FFEBEE"))
                txtOneriIkon.text = "🚨"
                txtOneriBaslik.text = "Yoğun Bakım Önerilir"
                txtOneriIcerik.text = "• Beyazlatıcı etkili diş macunu kullanın.\n• Günde en az 2 kez fırçalama yapın."
            }
            anaSkor < 80 -> {
                cardOneri.setCardBackgroundColor(Color.parseColor("#FFFDE7"))
                txtOneriIkon.text = "📈"
                txtOneriBaslik.text = "Parlaklığı Artırın"
                txtOneriIcerik.text = "• Elektrikli diş fırçası kullanmayı deneyin.\n• Diş ipi kullanımını rutine ekleyin."
            }
            else -> {
                cardOneri.setCardBackgroundColor(Color.parseColor("#E8F5E9"))
                txtOneriIkon.text = "💎"
                txtOneriBaslik.text = "Mükemmeli Koruyun"
                txtOneriIcerik.text = "• Harika görünüyorsunuz! Rutininizi bozmayın.\n• 6 ayda bir doktor kontrolüne gidin."
            }
        }

        btnSimule.setOnClickListener { showSimulationDialog(originalImg, maskeImg) }
        btnOk.setOnClickListener { dialog.dismiss(); resetToCamera() }

        dialog.setCancelable(false)
        dialog.setContentView(view)
        dialog.show()
    }

    private fun skorHesaplaAdil(img: Bitmap, maske: Bitmap, refL: Double, refB: Double): Double {
        var disL = 0.0; var disB = 0.0; var count = 0
        val w = 224; val h = 224
        val scaledImg = Bitmap.createScaledBitmap(img, w, h, true)
        val scaledMask = Bitmap.createScaledBitmap(maske, w, h, true)
        val pixels = IntArray(w * h); val mPixels = IntArray(w * h)
        scaledImg.getPixels(pixels, 0, w, 0, 0, w, h)
        scaledMask.getPixels(mPixels, 0, w, 0, 0, w, h)
        val lab = DoubleArray(3)
        for (i in pixels.indices) {
            if (mPixels[i] != android.graphics.Color.TRANSPARENT) {
                androidx.core.graphics.ColorUtils.colorToLAB(pixels[i], lab)
                disL += lab[0]; disB += lab[2]
                count++
            }
        }
        if (count == 0) return 0.0
        val avgL = disL / count; val avgB = disB / count
        val parlaklikOrani = avgL / refL.coerceAtLeast(1.0)
        val hamPuan = parlaklikOrani * 145.0
        val sarilikCezasi = avgB * 2.2
        var finalSkor = hamPuan - sarilikCezasi
        if (refL > 98.0) { finalSkor -= (refL - 98.0) * 3.0 }
        return finalSkor.coerceIn(5.0, 98.5)
    }

    private fun showLoadingAnimation(onComplete: () -> Unit) {
        loadingDialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        loadingDialog?.setContentView(R.layout.dialog_loading)
        loadingDialog?.setCancelable(false)
        loadingDialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        loadingDialog?.show()

        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed({ loadingDialog?.dismiss(); onComplete() }, 3000)
    }

    private fun boyamaYap(orijinal: Bitmap, maske: Bitmap): Bitmap {
        val w = orijinal.width; val h = orijinal.height
        val sonucBitmap = orijinal.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(sonucBitmap)
        val buyutulmusMaske = Bitmap.createScaledBitmap(maske, w, h, true)
        val maskePaint = Paint().apply {
            colorFilter = PorterDuffColorFilter(Color.CYAN, PorterDuff.Mode.SRC_IN)
            alpha = 80
        }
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

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(viewBinding.viewFinder.surfaceProvider) }
            imageCapture = ImageCapture.Builder().build()
            val imageAnalyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(cameraExecutor, IsikAnalizHelper(this)) }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, kameraYonu, preview, imageCapture, imageAnalyzer)
            } catch (exc: Exception) {
                Log.e("Camera", "Hata", exc)
            }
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
                    Toast.makeText(baseContext, "Kutuyu BEYAZ KAĞIDIN üzerine sürükleyin.", Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    // --- YENİLENEN ÇÜRÜK MODU (FOTOĞRAF ÇEKİNCE ÇALIŞIR) ---
    private fun takePhotoForCaries() {
        val imageCapture = imageCapture ?: return
        // Çürük tespiti için flaş önemlidir
        if (imageCapture.flashMode != ImageCapture.FLASH_MODE_ON) imageCapture.flashMode = ImageCapture.FLASH_MODE_ON

        imageCapture.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
            override fun onError(exc: ImageCaptureException) {
                Toast.makeText(baseContext, "Fotoğraf çekilemedi: ${exc.message}", Toast.LENGTH_SHORT).show()
            }

            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = imageProxyToBitmap(image)
                image.close() // Belleği boşalt

                if (bitmap != null) {
                    // Kamera arayüzünü gizle, sonucu göster
                    viewBinding.viewFinder.visibility = View.GONE
                    viewBinding.imgSonuc.visibility = View.VISIBLE
                    viewBinding.root.findViewById<View>(R.id.panel_isik_uyari).visibility = View.GONE
                    viewBinding.btnFotoCek.visibility = View.GONE

                    // --- ÇÜRÜK ANALİZİ BAŞLATIYORUZ ---
                    // Helper sınıfına resmi veriyoruz, o bize DetectionResult listesi dönüyor
                    // Not: CurukTespitHelper sınıfını buna göre güncellemiştik.
                    // Burada Helper'ın 'detect' metodunu kullanacağız ama Helper şu an Listener yapısında.
                    // O yüzden Helper'a resmi veriyoruz, sonuç Listener'a düşecek.

                    curukHelper.detect(bitmap)

                    // Ekrana geçici olarak orijinal resmi koyalım, sonuç gelince boyalı halini koyacağız
                    viewBinding.imgSonuc.setImageBitmap(bitmap)
                }
            }
        })
    }

    // --- GÜNCELLENMİŞ SONUÇ GÖSTERME FONKSİYONU ---
    private fun handleCariesResult(results: List<DetectionResult>, bitmap: Bitmap) {
        // 1. Önce resmi boyayalım ve ekrana basalım
        // Eğer sonuç listesi boşsa (Temizse) orijinal resmi, doluysa (Çürükse) kutulu resmi gösterir.
        val gosterilecekBitmap = if (results.isEmpty()) bitmap else cizimYap(bitmap, results)

        viewBinding.imgSonuc.setImageBitmap(gosterilecekBitmap)
        viewBinding.imgSonuc.visibility = View.VISIBLE

        // Diğer butonları gizle
        viewBinding.viewFinder.visibility = View.GONE
        viewBinding.root.findViewById<View>(R.id.panel_isik_uyari).visibility = View.GONE
        viewBinding.btnFotoCek.visibility = View.GONE

        // 2. Mesajı Hazırla
        val baslik: String
        val mesaj: String
        val ikon: String

        if (results.isEmpty()) {
            baslik = "✅ Dişler Temiz Görünüyor"
            mesaj = "Yapay zeka belirgin bir çürük izine rastlamadı.\n(Ön taramadır, kesin tanı değildir.)"
            ikon = "🦷"
        } else {
            val sayi = results.size
            val enYuksekSkor = results.maxOf { it.score } * 100
            baslik = "⚠️ $sayi Adet Şüpheli Bölge"
            mesaj = "Yapay zeka %${enYuksekSkor.toInt()} oranında risk tespit etti.\nKırmızı kutucukları inceleyin."
            ikon = "🚨"
        }

        // 3. Diyalog Oluştur (AŞAĞIDA GÖSTERME AYARI İLE)
        val builder = android.app.AlertDialog.Builder(this)
        builder.setTitle(baslik)
        builder.setMessage(mesaj)
        builder.setIcon(android.R.drawable.ic_dialog_info) // Varsayılan bir ikon

        // "Tamam"a basınca sadece diyaloğu kapat, resmi incelemeye devam etsin
        builder.setPositiveButton("İncele") { dialog, _ ->
            dialog.dismiss()
            // Kullanıcı resme bakabilsin. Geri dönmek için resme tıklaması gerekecek.
            Toast.makeText(this, "Kameraya dönmek için resme tıkla", Toast.LENGTH_LONG).show()
        }

        val dialog = builder.create()

        // 🔥 İŞTE ÇÖZÜM BURADA: Diyaloğu EKRANIN ALTINA alıyoruz
        dialog.window?.setGravity(android.view.Gravity.BOTTOM)

        dialog.show()
    }
    // --- KUTU ÇİZME FONKSİYONU ---
    private fun cizimYap(bitmap: Bitmap, results: List<DetectionResult>): Bitmap {
        val kopyaBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(kopyaBitmap)

        val paint = Paint().apply {
            color = Color.RED
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        val textPaint = Paint().apply {
            color = Color.RED
            textSize = 40f
            style = Paint.Style.FILL
            isFakeBoldText = true
        }

        for (res in results) {
            canvas.drawRect(res.boundingBox, paint)
            val skorYuzde = (res.score * 100).toInt()
            canvas.drawText("%$skorYuzde", res.boundingBox.left, res.boundingBox.top - 10, textPaint)
        }
        return kopyaBitmap
    }

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()); buffer.get(bytes)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val matrix = Matrix()
        matrix.postRotate(image.imageInfo.rotationDegrees.toFloat())
        // Ön kameradaysa aynala, arka kameraysa normal bırak
        if (kameraYonu == CameraSelector.DEFAULT_FRONT_CAMERA) {
            matrix.postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private val activityResultLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (allPermissionsGranted()) startCamera() }
    private fun requestPermissions() { activityResultLauncher.launch(REQUIRED_PERMISSIONS) }
    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all { ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED }
    companion object { private val REQUIRED_PERMISSIONS = mutableListOf(Manifest.permission.CAMERA).toTypedArray() }

    private fun showSimulationDialog(img: Bitmap, mask: Bitmap) {
        val builder = android.app.AlertDialog.Builder(this)
        val simuleBitmap = applyWhiteningEffect(img, mask)
        val imageView = android.widget.ImageView(this).apply {
            setImageBitmap(simuleBitmap)
            adjustViewBounds = true
            setPadding(20, 20, 20, 0)
        }
        builder.setTitle("✨ Simülasyon")
        builder.setView(imageView)
        builder.setPositiveButton("HARİKA!") { _, _ -> }
        builder.show()
    }

    private fun applyWhiteningEffect(original: Bitmap, mask: Bitmap): Bitmap {
        val w = original.width; val h = original.height
        val result = original.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(w * h); val mPixels = IntArray(w * h)
        result.getPixels(pixels, 0, w, 0, 0, w, h)
        val scaledMask = Bitmap.createScaledBitmap(mask, w, h, true)
        scaledMask.getPixels(mPixels, 0, w, 0, 0, w, h)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            if (mPixels[i] != Color.TRANSPARENT) {
                Color.colorToHSV(pixels[i], hsv)
                hsv[1] *= 0.70f; hsv[2] *= 1.15f
                if (hsv[2] > 1.0f) hsv[2] = 1.0f
                pixels[i] = Color.HSVToColor(hsv)
            }
        }
        result.setPixels(pixels, 0, w, 0, 0, w, h)
        return result
    }

    private var yumusatilmisLuma = 0.0
    override fun onIsikOlcüldü(hamLuma: Double) {
        if (yumusatilmisLuma == 0.0) yumusatilmisLuma = hamLuma
        yumusatilmisLuma = (yumusatilmisLuma * 0.9) + (hamLuma * 0.1)
        runOnUiThread {
            val isikDurumView = viewBinding.root.findViewById<View>(R.id.view_isik_durum)
            val isikMesajTxt = viewBinding.root.findViewById<TextView>(R.id.txt_isik_mesaj)
            when {
                yumusatilmisLuma < 85 -> {
                    isikDurumView.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.RED)
                    isikMesajTxt.text = "Işık Çok Yetersiz 🌑"
                }
                yumusatilmisLuma < 130 -> {
                    isikDurumView.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.YELLOW)
                    isikMesajTxt.text = "Işık İdare Eder 🌤️"
                }
                else -> {
                    isikDurumView.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.GREEN)
                    isikMesajTxt.text = "Işık Mükemmel ☀️"
                }
            }
        }
    }
    private fun getMotivationMessage(score: Double): String {
        return when {
            score < 50.0 -> "Doğal tonlarda.\nBeyazlatma ürünleri veya diş beyazlatma işlemini düşünebilirsiniz."
            score < 70.0 -> "Gayet sağlıklı ve doğal!\nBiraz bakımla daha da parlayabilir."
            score < 85.0 -> "Gerçekten harika bir beyazlık! \nBu ışıltıyı koruyun."
            else -> "MÜKEMMEL! 🌟\nHollywood gülüşü standartlarında!"
        }
    }
}