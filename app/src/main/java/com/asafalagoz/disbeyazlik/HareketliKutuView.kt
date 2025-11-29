package com.asafalagoz.disbeyazlik

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

class HareketliKutuView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    // Kutunun koordinatları ve boyutu
    private var rect = RectF(100f, 100f, 300f, 300f) // Başlangıç konumu
    private val boxSize = 200f // Kutunun boyutu (kare)

    // Çizim kalemi (Yeşil Çerçeve)
    private val borderPaint = Paint().apply {
        color = Color.GREEN
        style = Paint.Style.STROKE
        strokeWidth = 8f
    }

    // Dokunma işlemi için değişkenler
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // Ekrana kutuyu çiz
        canvas.drawRect(rect, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                // Parmağı bastığında: Eğer kutunun içindeyse sürüklemeyi başlat
                if (rect.contains(event.x, event.y)) {
                    isDragging = true
                    lastTouchX = event.x
                    lastTouchY = event.y
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                // Parmağı hareket ettirdiğinde: Kutuyu taşı
                if (isDragging) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY

                    // Yeni pozisyonu hesapla
                    rect.offset(dx, dy)

                    // Koordinatları güncelle
                    lastTouchX = event.x
                    lastTouchY = event.y

                    // Ekranı yeniden çiz (onDraw tekrar çalışır)
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                // Parmağı kaldırdığında: Bırak
                isDragging = false
            }
        }
        return super.onTouchEvent(event)
    }

    // Kutunun şu anki koordinatlarını dışarıya (MainActivity'e) vermek için fonksiyon
    fun getKutuKoordinatlari(): RectF {
        return rect
    }
}

