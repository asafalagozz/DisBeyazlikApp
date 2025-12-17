package com.asafalagoz.disbeyazlik

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.ImageView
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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers


class MainActivity : AppCompatActivity(), IsikSeviyesiListener {
    private lateinit var db: AppDatabase
    private lateinit var viewBinding: ActivityMainBinding
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService
    private var kameraYonu = CameraSelector.DEFAULT_BACK_CAMERA

    // Helperlar
    private lateinit var segmentasyonHelper: DisSegmentasyonHelper
    private lateinit var curukHelper: CurukTespitHelper
    private lateinit var disTasiHelper: DisTasiHelper // YENİ EKLEME

    private var loadingDialog: Dialog? = null
    private var aktifMod = "MOD_BEYAZLIK"
    private var islemYapilanBitmap: Bitmap? = null

    // --- YENİ EKLENEN DEĞİŞKENLER (3 AŞAMALI SİSTEM ve GALERİ) ---
    private var mevcutAdim = 0 // 0: Beklemede, 1: Ön, 2: Alt, 3: Üst
    private val toplamCurukSonuclari = mutableListOf<DetectionResult>()
    // Çekilen 3 fotoğrafı hafızada tutmak için liste:
    private val cekilenFotograflarListesi = mutableListOf<Bitmap>()
    // --------------------------------------------------------

    private var yumusatilmisLuma = 0.0 // Işık ölçümü için

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewBinding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(viewBinding.root)
        db = AppDatabase.getDatabase(this)

        // Helperları Başlat
        segmentasyonHelper = DisSegmentasyonHelper(this)
        curukHelper = CurukTespitHelper(this, object : CurukTespitHelper.DetectorListener {
            override fun onEmptyDetect() {
                // Çürük bulunamadıysa boş liste gönder
                handleDetectionResult(emptyList())
            }
            override fun onDetect(results: List<DetectionResult>, inferenceTime: Long) {
                // Çürük bulunduysa sonuçları gönder
                handleDetectionResult(results)
            }
            override fun onError(error: String) {
                runOnUiThread { Toast.makeText(this@MainActivity, "Hata: $error", Toast.LENGTH_LONG).show() }
            }
        })
        // YENİ EKLEME: Diş Taşı Helper Başlatılıyor
        disTasiHelper = DisTasiHelper(this, object : DisTasiHelper.DetectorListener {
            override fun onEmptyDetect() { handleDetectionResult(emptyList()) }
            override fun onDetect(results: List<DetectionResult>, inferenceTime: Long) { handleDetectionResult(results) }
            override fun onError(error: String) { runOnUiThread { Toast.makeText(this@MainActivity, "Hata: $error", Toast.LENGTH_LONG).show() } }
        })

        cameraExecutor = Executors.newSingleThreadExecutor()

        // Modu Al
        aktifMod = intent.getStringExtra("SECILEN_MOD") ?: "MOD_BEYAZLIK"
        arayuzuAyarla()

        if (allPermissionsGranted()) startCamera() else requestPermissions()

        // Kamera Çevirme
        viewBinding.btnKameraCevir.setOnClickListener {
            kameraYonu = if (kameraYonu == CameraSelector.DEFAULT_FRONT_CAMERA) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            startCamera()
            viewBinding.btnKameraCevir.animate().rotationBy(180f).setDuration(300).start()
        }

        // Sonuç resmine tıklayınca kameraya dön
        viewBinding.imgSonuc.setOnClickListener { resetToCamera() }

        // Beyazlık Onay Butonu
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
    }

    private fun arayuzuAyarla() {
        viewBinding.btnCurukAnaliz.visibility = View.GONE
        viewBinding.referansKutu.visibility = View.GONE // Bunu en başa aldım, her durumda gizlensin diye.

        if (aktifMod == "MOD_BEYAZLIK") {
            // --- BURASI SENİN MEVCUT BEYAZLIK KODUN (DOKUNMADIM) ---
            viewBinding.btnFotoCek.text = "BEYAZLIK ANALİZİ İÇİN ÇEK"
            viewBinding.btnFotoCek.backgroundTintList = ContextCompat.getColorStateList(this, R.color.teal_200)
            viewBinding.btnFotoCek.setOnClickListener { takePhotoForWhitening() }

        } else if (aktifMod == "MOD_CURUK") {
            // --- BURASI SENİN MEVCUT ÇÜRÜK KODUN (Sadece 'if' ekledik) ---
            viewBinding.btnFotoCek.text = "TARAMAYI BAŞLAT (3 ADIM)"
            viewBinding.btnFotoCek.backgroundTintList = ContextCompat.getColorStateList(this, android.R.color.holo_red_light)
            viewBinding.btnFotoCek.setOnClickListener {
                baslangicUyarisiGoster()
            }

        } else if (aktifMod == "MOD_TAS") {
            // --- YENİ EKLENEN KISIM: DİŞ TAŞI ---
            viewBinding.btnFotoCek.text = "PLAK TARAMASI BAŞLAT"
            // Turuncu renk veriyoruz
            viewBinding.btnFotoCek.backgroundTintList = ContextCompat.getColorStateList(this, android.R.color.holo_orange_light)
            viewBinding.btnFotoCek.setOnClickListener {
                // Kullanıcıya bilgi verip fotoğrafı çekiyoruz
                Toast.makeText(this, "Plak Taraması İçin Çekiliyor...", Toast.LENGTH_SHORT).show()
                takePhotoForTas()// Standart fotoğraf çekimini çağırır
            }
        }
    }

    // ============================================================================================
    //  BÖLÜM 1: ÇÜRÜK TESPİTİ (YENİ 3 AŞAMALI SİSTEM + PROFESYONEL UI)
    // ============================================================================================

    // SADECE BU FONKSİYONU DEĞİŞTİR:
    private fun baslangicUyarisiGoster() {
        // Profesyonel ve Sade Başlangıç Uyarısı
        android.app.AlertDialog.Builder(this)
            .setTitle("📸 Profesyonel Tarama Başlıyor")
            .setMessage("1. En doğru sonuç için ARKA kamerayı kullanın.\n2. Flaş otomatik açılacaktır.\n3. İşlem 3 aşamadan (Ön, Alt ve Üst Çene) oluşmaktadır.\n\nHazırsanız başlayalım!")
            .setIcon(android.R.drawable.ic_dialog_info)
            .setPositiveButton("BAŞLA") { _, _ ->
                // Temizlik ve Hazırlık
                toplamCurukSonuclari.clear()
                cekilenFotograflarListesi.clear()
                mevcutAdim = 1
                adimRehberiniGoster(1)
            }
            .setNegativeButton("İPTAL", null)
            .show()
    }
    private fun adimRehberiniGoster(adim: Int) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_camera_guide)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setCancelable(false)

        val txtTitle = dialog.findViewById<TextView>(R.id.txtGuideTitle)
        val txtDesc = dialog.findViewById<TextView>(R.id.txtGuideDesc)
        val txtBadge = dialog.findViewById<TextView>(R.id.txtStepBadge)
        val imgVisual = dialog.findViewById<ImageView>(R.id.imgGuideVisual)
        val btnReady = dialog.findViewById<Button>(R.id.btnGuideReady)

        txtBadge.text = "$adim/3"

        when (adim) {
            1 -> {
                txtTitle.text = "Ön Bölge Çekimi"
                txtDesc.text = "Dişlerinizi sıkın. Dudaklarınızı kenarlara çekerek (V şeklinde) gülümseyin."
                imgVisual.setImageResource(R.drawable.guide_on) // Senin eklediğin resim
            }
            2 -> {
                txtTitle.text = "Alt Çene Çekimi"
                txtDesc.text = "Ağzınızı kocaman açın. Başınızı hafifçe ÖNE eğin. Telefonu YUKARIDAN tutun."
                imgVisual.setImageResource(R.drawable.guide_alt) // Senin eklediğin resim
            }
            3 -> {
                txtTitle.text = "Üst Çene Çekimi"
                txtDesc.text = "Ağzınızı kocaman açın. Başınızı ARKAYA yaslayın. Telefonu AŞAĞIDAN tutun."
                imgVisual.setImageResource(R.drawable.guide_ust) // Senin eklediğin resim
            }
        }

        btnReady.setOnClickListener {
            dialog.dismiss()
            viewBinding.viewFinder.visibility = View.VISIBLE
            viewBinding.imgSonuc.visibility = View.GONE
            viewBinding.btnFotoCek.visibility = View.VISIBLE
            viewBinding.btnFotoCek.text = "$adim. ADIM İÇİN ÇEK"

            viewBinding.btnFotoCek.setOnClickListener { takePhotoForCaries() }

            // Arka kameraya zorla
            if (kameraYonu == CameraSelector.DEFAULT_FRONT_CAMERA) {
                kameraYonu = CameraSelector.DEFAULT_BACK_CAMERA
                startCamera()
                Toast.makeText(this, "Otomatik olarak arka kameraya geçildi.", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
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

                    // --- ÖNEMLİ: Fotoğrafı Hafızaya Kaydet ---
                    cekilenFotograflarListesi.add(bitmap)

                    // Analizi başlat
                    curukHelper.detect(bitmap)
                }
            }
        })
    }

    private fun handleDetectionResult(results: List<DetectionResult>) {
        runOnUiThread {
            loadingDialog?.dismiss()

            if (aktifMod == "MOD_TAS") {
                // --- PLAK / HİJYEN KISMI (Eski: Diş Taşı) ---

                if (results.isEmpty()) {
                    // Tıbbi: "Taş Yok" -> Estetik: "Temiz Görünüyor"
                    modernBildirimGoster("Harika! Plak birikimi tespit edilmedi. ✨", false)

                    // Kayıt (Opsiyonel)
                    // islemYapilanBitmap?.let { bmp -> analiziKaydet(bmp, "TAS", 100.0) }

                } else {
                    // Tıbbi: "Diş Taşı Var" -> Estetik: "Birikinti Tespit Edildi"
                    modernBildirimGoster("${results.size} Bölgede Plak/Tortu Birikimi Görüldü!", true)

                    sonuclariCiz(results)

                    val ortalamaSkor = results.map { it.score }.average() * 100
                    islemYapilanBitmap?.let { bmp ->
                        analiziKaydet(bmp, "TAS", ortalamaSkor)
                    }
                }

            } else {
                // --- LEKE / RİSK KISMI (Eski: Çürük) ---
                toplamCurukSonuclari.addAll(results)
                val bulunanSayi = results.size

                if (bulunanSayi > 0) {
                    // Tıbbi: "Çürük şüphesi" -> Estetik: "Koyu Alan/Risk"
                    modernBildirimGoster("$mevcutAdim. Adım: $bulunanSayi adet riskli bölge işaretlendi.", true)
                } else {
                    modernBildirimGoster("$mevcutAdim. Adım Tamamlandı. Yüzey temiz görünüyor. 👍", false)
                }

                mevcutAdim++
                if (mevcutAdim <= 3) {
                    Handler(Looper.getMainLooper()).postDelayed({
                        adimRehberiniGoster(mevcutAdim)
                    }, 1500)
                } else {
                    finalRaporuGoster()
                }
            }
        }
    }
    private fun finalRaporuGoster() {
        // En yüksek skoru al. Eğer hiç bulgu yoksa 0 değil, %5 taban puan ver (Analiz edildiğini hissettirmek için)
        // Amaç: Kullanıcı %20 bile olsa sonucu görsün.
        val enYuksekSkor = if (toplamCurukSonuclari.isEmpty()) 5f else toplamCurukSonuclari.maxOf { it.score } * 100
        val tespitSayisi = toplamCurukSonuclari.size

        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this, R.style.OzelBottomSheetTema)
        val view = layoutInflater.inflate(R.layout.dialog_result_bottom_sheet, null)

        // UI Elemanlarını Bağla
        val txtSkor = view.findViewById<TextView>(R.id.txtSkorBuyuk)
        val progressBar = view.findViewById<ProgressBar>(R.id.progressSkor)
        val txtMsg = view.findViewById<TextView>(R.id.txtMesaj)
        val txtAralik = view.findViewById<TextView>(R.id.txtAralik)
        val txtOneriIkon = view.findViewById<TextView>(R.id.txtOneriIkon)
        val txtOneriBaslik = view.findViewById<TextView>(R.id.txtOneriBaslik)
        val txtOneriIcerik = view.findViewById<TextView>(R.id.txtOneriIcerik)
        val cardOneri = view.findViewById<androidx.cardview.widget.CardView>(R.id.cardOneri)
        val btnSimule = view.findViewById<Button>(R.id.btnSimuleEt)
        val btnTamamla = view.findViewById<Button>(R.id.btnTamamla)

        // --- VERİ TABANI KAYDI (ÇÜRÜK) ---
        // Elimizdeki 3 fotoğraftan sonuncusunu 'kapak resmi' olarak kaydedelim.
        if (cekilenFotograflarListesi.isNotEmpty()) {
            val sonFoto = cekilenFotograflarListesi.last()
            // Skoru Double'a çevirip kaydediyoruz
            analiziKaydet(sonFoto, "CURUK", enYuksekSkor.toDouble())
        }
        // ---------------------------------

        // SKORU DİREKT YAZ (Filtresiz)
        txtSkor.text = "%${enYuksekSkor.toInt()}"
        progressBar.progress = enYuksekSkor.toInt()

        // --- PUANA GÖRE 3 FARKLI SENARYO ---
        when {
            // DURUM 1: %0 - %25 ARASI (TEMİZ / ÇOK DÜŞÜK RİSK)
            enYuksekSkor <= 25 -> {
                txtMsg.text = "Durum Gayet İyi"
                txtMsg.setTextColor(Color.parseColor("#388E3C")) // Koyu Yeşil
                txtAralik.text = "Risk Seviyesi: Düşük"

                // ProgressBar Rengi Yeşil
                progressBar.progressDrawable.setColorFilter(Color.parseColor("#4CAF50"), PorterDuff.Mode.SRC_IN)

                cardOneri.setCardBackgroundColor(Color.parseColor("#E8F5E9")) // Açık Yeşil
                txtOneriIkon.text = "🛡️"
                txtOneriBaslik.text = "Korumaya Devam"
                txtOneriIcerik.text = "Belirgin bir çürük riski görülmedi (%${enYuksekSkor.toInt()}).\n\n• Mevcut hijyen rutininizi bozmayın.\n• 6 ayda bir kontrole gitmeyi ihmal etmeyin."

                btnSimule.text = "Süper! Önerileri Gör"
                btnSimule.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#4CAF50"))
                btnSimule.setOnClickListener {
                    dialog.dismiss()
                    showAdviceDialog()
                }
            }

            // DURUM 2: %26 - %55 ARASI (BAŞLANGIÇ RİSKİ - SENİN İSTEDİĞİN BÖLGE)
            enYuksekSkor <= 55 -> {
                txtMsg.text = "Dikkatli Olunmalı"
                txtMsg.setTextColor(Color.parseColor("#FBC02D")) // Sarı/Turuncu
                txtAralik.text = "Risk Seviyesi: Orta (Takip Önerilir)"

                // ProgressBar Rengi Sarı
                progressBar.progressDrawable.setColorFilter(Color.parseColor("#FFC107"), PorterDuff.Mode.SRC_IN)

                cardOneri.setCardBackgroundColor(Color.parseColor("#FFFDE7")) // Açık Sarı
                txtOneriIkon.text = "⚠️"
                txtOneriBaslik.text = "Başlangıç Şüphesi"
                txtOneriIcerik.text = "Yapay zeka %${enYuksekSkor.toInt()} oranında bazı gölgelenmeler tespit etti. Bu bölgeler, derin lekelenmelerin veya yüzey hassasiyetinin başlangıç aşaması olabilir.\".\n\n• Diş ipi kullanımını artırın.\n• Şekerli gıdalardan sonra hemen fırçalayın."

                btnSimule.text = "Nasıl Önlem Alırım?"
                btnSimule.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FFB300"))
                btnSimule.setOnClickListener {
                    dialog.dismiss()
                    showAdviceDialog() // Veya özel bir 'Orta Risk' diyaloğu açabilirsin
                }
            }

            // DURUM 3: %56 VE ÜZERİ (YÜKSEK RİSK - DOKTORA GİT)
            else -> {
                txtMsg.text = "Risk Tespit Edildi"
                txtMsg.setTextColor(Color.parseColor("#D32F2F")) // Kırmızı
                txtAralik.text = "Risk Seviyesi: Yüksek"

                // ProgressBar Rengi Kırmızı
                progressBar.progressDrawable.setColorFilter(Color.parseColor("#F44336"), PorterDuff.Mode.SRC_IN)

                cardOneri.setCardBackgroundColor(Color.parseColor("#FFEBEE")) // Açık Kırmızı
                txtOneriIkon.text = "🚨"
                txtOneriBaslik.text = "$tespitSayisi Bölgede Risk"
                txtOneriIcerik.text = "Yapay zeka %${enYuksekSkor.toInt()} oranında koyu lekelenmeler ve riskli alanlar tespit etti. Bu bölgeler estetik açıdan takip edilmelidir.\n\n• Detaylı kontrol için diş hekiminize danışmanız önerilir."

                btnSimule.text = "📍 En Yakın Diş Hekimini Bul"
                btnSimule.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#D32F2F"))
                btnSimule.setOnClickListener {
                    dialog.dismiss()
                    // Haritaları Aç
                    val gmmIntentUri = Uri.parse("geo:0,0?q=dis+hekimi")
                    val mapIntent = Intent(Intent.ACTION_VIEW, gmmIntentUri)
                    mapIntent.setPackage("com.google.android.apps.maps")
                    try { startActivity(mapIntent) } catch (e: Exception) { }
                }
            }
        }

        btnTamamla.setOnClickListener {
            dialog.dismiss()
            resetToCamera()
        }

        dialog.setContentView(view)
        dialog.show()
    }

    // GÜNCELLENMİŞ VERSİYON (Şık Tasarım İçin)
    private fun showAdviceDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_advice) // Yeni tasarım dosyamızı bağlıyoruz

        // Arka planı şeffaf yap ki yuvarlak köşeler görünsün
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        // Genişliği ekrana yaymak için
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        // Butona tıklanınca kapansın
        dialog.findViewById<Button>(R.id.btnAdviceOk).setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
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

        if (kagitAvgL < 72.0) { hataGoster("Referans Yetersiz Işık Alıyor.\nLütfen daha aydınlık bir referans kullanın."); return }
        val doygunluk = Math.sqrt((kagitAvgA * kagitAvgA) + (kagitAvgB * kagitAvgB))
        if (doygunluk > 18.0) { hataGoster("Referans RENKLİ görünüyor.\nLütfen saf BEYAZ bir kağıt kullanın."); return }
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

        val maskeBitmap = segmentasyonHelper.analiziBaslat(duzeltilmisBitmap)

        if (maskeBitmap != null) {
            showLoadingAnimation {
                val boyaliSonuc = boyamaYap(duzeltilmisBitmap, maskeBitmap)
                viewBinding.imgSonuc.setImageBitmap(boyaliSonuc)
                viewBinding.referansKutu.visibility = View.GONE
                viewBinding.btnOnayla.visibility = View.GONE

                val anaSkor = skorHesaplaAdil(bitmap, maskeBitmap, kagitAvgL, kagitAvgB)
                val minSkor = anaSkor
                val maxSkor = (anaSkor + 3.5).coerceAtMost(99.9)
                val mesaj = getMotivationMessage(anaSkor)
                // --- VERİ TABANI KAYDI (BEYAZLIK) ---
                // Analiz edilen resmi ve hesaplanan skoru kaydediyoruz
                analiziKaydet(duzeltilmisBitmap, "BEYAZLIK", anaSkor)
                showResultBottomSheet(anaSkor, minSkor, maxSkor, mesaj, duzeltilmisBitmap, maskeBitmap)
            }
        } else {
            hataGoster("Diş segmentasyonu başarısız oldu.")
        }
    }

    private fun showResultBottomSheet(anaSkor: Double, min: Double, max: Double, mesaj: String, originalImg: Bitmap, maskeImg: Bitmap) {
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this, R.style.OzelBottomSheetTema)
        val view = layoutInflater.inflate(R.layout.dialog_result_bottom_sheet, null)

        val txtSkor = view.findViewById<TextView>(R.id.txtSkorBuyuk)
        val txtMsg = view.findViewById<TextView>(R.id.txtMesaj)
        val progressBar = view.findViewById<ProgressBar>(R.id.progressSkor)
        val btnOk = view.findViewById<Button>(R.id.btnTamamla)
        val btnSimule = view.findViewById<Button>(R.id.btnSimuleEt)

        // Öneri Kartı
        val cardOneri = view.findViewById<androidx.cardview.widget.CardView>(R.id.cardOneri)
        val txtOneriBaslik = view.findViewById<TextView>(R.id.txtOneriBaslik)
        val txtOneriIcerik = view.findViewById<TextView>(R.id.txtOneriIcerik)
        val txtOneriIkon = view.findViewById<TextView>(R.id.txtOneriIkon)
        val txtAralik = view.findViewById<TextView>(R.id.txtAralik)

        txtSkor.text = "%${anaSkor.toInt()}"
        txtMsg.text = mesaj
        txtAralik.text = "Hedef: %${min.toInt()} - %${max.toInt()}"
        progressBar.progress = anaSkor.toInt()

        when {
            anaSkor < 60 -> {
                cardOneri.setCardBackgroundColor(Color.parseColor("#FFEBEE"))
                txtOneriIkon.text = "🚨"
                txtOneriBaslik.text = "Yoğun Bakım Önerilir"
                txtOneriIcerik.text = "Ton biraz koyu görünüyor.\n• Kahve tüketimini azaltın.\n• Beyazlatıcı macun kullanın."
            }
            anaSkor < 80 -> {
                cardOneri.setCardBackgroundColor(Color.parseColor("#FFFDE7"))
                txtOneriIkon.text = "📈"
                txtOneriBaslik.text = "Parlaklığı Artırın"
                txtOneriIcerik.text = "Gayet doğal bir ton!\n• Günde 2 kez fırçalayın.\n• Diş ipi kullanın."
            }
            else -> {
                cardOneri.setCardBackgroundColor(Color.parseColor("#E8F5E9"))
                txtOneriIkon.text = "💎"
                txtOneriBaslik.text = "Mükemmeli Koruyun"
                txtOneriIcerik.text = "Harika görünüyorsunuz!\n• 6 ayda bir kontrole gidin."
            }
        }

        btnSimule.text = "✨ Beyazlatılmış Halimi Gör"
        btnSimule.setOnClickListener { showSimulationDialog(originalImg, maskeImg) }
        btnOk.setOnClickListener { dialog.dismiss(); resetToCamera() }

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
                disL += lab[0]; disB += lab[2]; count++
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
        Handler(Looper.getMainLooper()).postDelayed({ loadingDialog?.dismiss(); onComplete() }, 3000)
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
                hsv[1] *= 0.70f; hsv[2] *= 1.15f; if (hsv[2] > 1.0f) hsv[2] = 1.0f
                pixels[i] = Color.HSVToColor(hsv)
            }
        }
        result.setPixels(pixels, 0, w, 0, 0, w, h)
        return result
    }

    private fun getMotivationMessage(score: Double): String {
        return when {
            score >= 85 -> "Mükemmel! 🌟\nGülüşünüz harika görünüyor. Düzenli bakıma devam edin."
            score >= 70 -> "Gayet İyi! ✨\nDişleriniz bakımlı görünüyor. Beyazlatıcı ürünlerle destekleyebilirsiniz."
            score >= 50 -> "Ortalama Seviye. 😐\nGünlük bakım rutininizi gözden geçirmenizde fayda var."
            else -> "Dikkat Gerekli! ⚠️\nDiş tonunuzda koyulaşma var. Profesyonel bir temizlik için hekiminize danışabilirsiniz." // "Doktora git" yerine "Danışabilirsiniz"
        }
    }
    private fun hataGoster(mesaj: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle("Hatalı İşlem")
            .setMessage(mesaj)
            .setPositiveButton("Tamam", null)
            .setCancelable(false)
            .show()
    }

    // ============================================================================================
    //  BÖLÜM 3: ORTAK FONKSİYONLAR
    // ============================================================================================

    private fun resetToCamera() {
        viewBinding.imgSonuc.visibility = View.GONE
        viewBinding.btnOnayla.visibility = View.GONE
        viewBinding.referansKutu.visibility = View.GONE
        viewBinding.viewFinder.visibility = View.VISIBLE
        viewBinding.btnFotoCek.visibility = View.VISIBLE
        arayuzuAyarla()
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

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()); buffer.get(bytes)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val matrix = Matrix()
        matrix.postRotate(image.imageInfo.rotationDegrees.toFloat())
        if (kameraYonu == CameraSelector.DEFAULT_FRONT_CAMERA) matrix.postScale(-1f, 1f)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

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
    private fun takePhotoForTas() {
        // 1. Anlık görüntüyü yakala
        val bitmap = viewBinding.viewFinder.bitmap

        if (bitmap != null) {
            // 2. ÖNEMLİ: Bu bitmap'i hafızaya kaydet ki üzerine çizebilelim
            islemYapilanBitmap = bitmap

            // --- POLİTİKA GÜNCELLEMESİ YAPILDI ---
            // Eski: "Diş Taşı Analiz Ediliyor..." (Tıbbi Teşhis Riski)
            // Yeni: "Hijyen ve Plak Taraması Yapılıyor..." (Güvenli/Estetik)
            Toast.makeText(this, "Hijyen ve Plak Taraması Yapılıyor...", Toast.LENGTH_SHORT).show()

            // 3. Analize gönder
            disTasiHelper.processImage(bitmap)
        } else {
            Toast.makeText(this, "Kamera görüntüsü alınamadı!", Toast.LENGTH_SHORT).show()
        }
    }
    private fun sonuclariCiz(results: List<DetectionResult>) {
        val bitmap = islemYapilanBitmap
        if (bitmap == null) return

        try {
            val mutableBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(mutableBitmap)

            val paintKutu = Paint().apply {
                color = Color.RED
                style = Paint.Style.STROKE
                strokeWidth = 8f
            }

            val paintYazi = Paint().apply {
                color = Color.YELLOW
                textSize = 40f
                style = Paint.Style.FILL
                isFakeBoldText = true
            }

            for (result in results) {
                // 1. Kutuyu çiz
                canvas.drawRect(result.boundingBox, paintKutu)

                // 2. GÜVENLİ İSİMLENDİRME (GÜNCELLENDİ)
                // Modelden gelen isim ne olursa olsun (TAS, Diş Taşı, Dis Tasi...)
                // Biz hepsini yakalayıp "PLAK" yapıyoruz.
                val hamEtiket = result.label

                val gorunenIsim = if (hamEtiket.contains("TAS") ||
                    hamEtiket.contains("Taşı") ||
                    hamEtiket.contains("Tasi")) {
                    "PLAK"
                } else {
                    hamEtiket // Başka bir şeyse (örn: Leke) olduğu gibi kalsın
                }

                // Metni hazırla: "PLAK %85"
                val etiket = "$gorunenIsim %${(result.score * 100).toInt()}"

                // 3. Metni çiz (Kutunun üstüne veya altına sığacak şekilde)
                val yaziY = if (result.boundingBox.top < 50) result.boundingBox.bottom + 40f else result.boundingBox.top - 10f
                canvas.drawText(etiket, result.boundingBox.left, yaziY, paintYazi)
            }

            runOnUiThread {
                viewBinding.viewFinder.visibility = View.GONE
                viewBinding.imgSonuc.setImageBitmap(mutableBitmap)
                viewBinding.imgSonuc.visibility = View.VISIBLE
                viewBinding.imgSonuc.bringToFront()
                viewBinding.btnFotoCek.visibility = View.GONE
            }

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // --- YENİ MODERN BİLDİRİM FONKSİYONU ---
    private fun modernBildirimGoster(mesaj: String, riskVarMi: Boolean) {
        runOnUiThread {
            val card = viewBinding.root.findViewById<androidx.cardview.widget.CardView>(R.id.cardDurumBildirimi)
            val layout = viewBinding.root.findViewById<android.widget.LinearLayout>(R.id.layoutDurumZemin)
            val text = viewBinding.root.findViewById<TextView>(R.id.txtDurumMesaj)
            val icon = viewBinding.root.findViewById<ImageView>(R.id.imgDurumIkon)

            // Mesajı ayarla
            text.text = mesaj

            // Görünür yap
            card.visibility = View.VISIBLE
            card.alpha = 0f
            card.animate().alpha(1f).setDuration(300).start()

            if (riskVarMi) {
                // RİSKLİ DURUM (Turuncu/Kırmızı)
                layout.setBackgroundColor(android.graphics.Color.parseColor("#FF5722")) // Turuncu
                // Uyarı ikonu (Android'in hazır ikonlarından)
                icon.setImageResource(android.R.drawable.ic_dialog_alert)
            } else {
                // TEMİZ DURUM (Yeşil)
                layout.setBackgroundColor(android.graphics.Color.parseColor("#4CAF50")) // Yeşil
                // Tik ikonu (Mevcut ikonlardan birini kullanabilirsin veya hazır ikon)
                icon.setImageResource(android.R.drawable.checkbox_on_background)
            }

            // 3 saniye sonra otomatik kaybolsun (İsteğe bağlı)
            // Eğer kalıcı olmasını istiyorsan bu kısmı silebilirsin.
            Handler(Looper.getMainLooper()).postDelayed({
                card.animate().alpha(0f).setDuration(300).withEndAction {
                    card.visibility = View.GONE
                }.start()
            }, 4000)
        }
    }
    // --- VERİ TABANI KAYIT FONKSİYONU (DÜZELTİLDİ) ---
    private fun analiziKaydet(bitmap: Bitmap, tur: String, skor: Double) {
        // HATA ÇÖZÜMÜ: Başındaki "androidx.lifecycle." silindi.
        // Direkt "lifecycleScope" yazman yeterli.

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                // 1. Resmi Dosyaya Kaydet
                val dosyaAdi = "analiz_${System.currentTimeMillis()}.jpg"
                val dosyaYolu = "${filesDir.absolutePath}/$dosyaAdi"
                val outputStream = java.io.FileOutputStream(dosyaYolu)
                bitmap.compress(Bitmap.CompressFormat.JPEG, 50, outputStream)
                outputStream.flush()
                outputStream.close()

                // 2. Veri Tabanına Yaz
                val yeniKayit = AnalizSonucu(
                    tur = tur,
                    skor = skor,
                    tarih = System.currentTimeMillis(),
                    resimYolu = dosyaYolu
                )
                db.analizDao().kaydet(yeniKayit)

                // 3. Kullanıcıya Haber Ver
                runOnUiThread {
                    // Modern bildirim fonksiyonunu kullanalım
                    modernBildirimGoster("Sonuç Arşivlendi 📂", false)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                Log.e("VeriTabani", "Kayit hatasi: ${e.message}")
            }
        }
    }

    private val activityResultLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (allPermissionsGranted()) startCamera() }
    private fun requestPermissions() { activityResultLauncher.launch(REQUIRED_PERMISSIONS) }
    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all { ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED }
    companion object { private val REQUIRED_PERMISSIONS = mutableListOf(Manifest.permission.CAMERA).toTypedArray() }
}