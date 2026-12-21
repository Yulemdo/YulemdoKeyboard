package com.yulemdokeyboard.ime

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.graphics.RenderEffect
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.yulemdokeyboard.model.Languages
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Globus tugmasi bosib turilganda chiqadigan til tanlash oynasi.
 *  - Klaviatura YO'Q BO'LMAYDI: joyida turadi (faqat yengil xiralashadi).
 *  - Pop-up panel klaviaturaning TEPASIDAN tushib chiqadi: kunduzi oddiy oq, tunda qora, sodda va minimal.
 *  - Panel ostidagi klaviatura blur bo'ladi va yengil xiralashadi (animatsiyasiz).
 *  - Tugmalar qimirlamaydi, faqat panel bilan birga paydo bo'ladi/yo'qoladi.
 *  - Barmoq ko'tarilganda OYNA YOPILMAYDI: tilni bosib tanlanadi, bo'sh joyga bosilsa panel yuqoriga yig'ilib yopiladi.
 *
 * blurTarget, origin, area - eski API bilan moslik uchun qoldirilgan (endi ishlatilmaydi).
 */
class LangOverlay(
    context: Context,
    private val night: Boolean,
    private val langs: List<String>,
    private val current: String,
    private val blurTarget: View,
    private val onPick: (String) -> Unit,
    private val onClosed: () -> Unit,
    /** true bo'lsa tillar oxirida "+" tugmasi chiqadi: bosilsa ilovaning til bo'limi ochiladi. */
    private val showAdd: Boolean = false,
    private val onAdd: () -> Unit = {}
) : FrameLayout(context) {

    companion object {
        /** "+" tugmasining ichki identifikatori (til id'lari bilan to'qnashmaydi). */
        const val ADD = "\u0001ADD"
    }

    private val d = resources.displayMetrics.density
    private val chips = ArrayList<Pair<String, TextView>>()

    var origin = floatArrayOf(0f, 0f)
    var area = Rect()

    private var closing = false
    private var finished = false

    /** Barmoq globusda hali bosib turilganda true: bu paytda oyna hech qachon yopilmaydi va teginishlarni qabul qilmaydi. */
    var holding = false
    private var releasedAt = 0L
    private var downSeen = false

    /** Globusdan barmoq ko'tarilganda chaqiriladi (yoki teginish bekor bo'lganda). */
    fun onFingerUp() {
        holding = false
        cancelledHold = false
        releasedAt = SystemClock.uptimeMillis()
    }

    /**
     * Globusdagi teginish tizim tomonidan bekor qilindi (ACTION_CANCEL), lekin barmoq hali bosilgan bo'lishi mumkin.
     * Bunda "ushlab turish" tugamaydi: oyna faqat barmoq haqiqatan ko'tarilib, YANGI bosish (DOWN + UP) bo'lgandagina yopiladi.
     */
    fun onTouchCancelled() {
        cancelledHold = true
    }

    /** KeyboardView hali globusni ushlab turgan bo'lsa true qaytaradi (IME o'rnatadi). */
    var fingerStillDown: () -> Boolean = { false }
    private var cancelledHold = false
    private val openedAt = SystemClock.uptimeMillis()
    private var hovered: TextView? = null
    private var anim: ValueAnimator? = null
    private var p = 0f          // 0 = panel yashirin (tepada), 1 = to'liq tushgan

    // ===== Panel o'lchamlari =====
    private var panelH = 0f
    private val padTop = 16f * d
    private val padBottom = 18f * d
    private val cornerBottom = 26f * d
    private val shadowH = 16f * d

    // ===== Rang sozlamalari =====
    private val bgBase = if (night) Color.parseColor("#000000") else Color.parseColor("#FFFFFF")
    private val blurMaxPx = 22f * d       // klaviatura blur radiusi (Android 12+)

    // ===== Chegara bo'ylab yuguruvchi qizil-sariq nur (panel ochilganda bir marta o'tadi) =====
    private val borderRed = Color.parseColor("#FF3B30")
    private val borderYellow = Color.parseColor("#FFC93C")
    private var borderT = -1f                       // -1 = ko'rinmaydi, 0..1 = harakat
    private var borderAnim: ValueAnimator? = null
    private val borderPath = Path()
    private val segPath = Path()
    private val pm = PathMeasure()
    private val borderRect = RectF()
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.ROUND
    }

    private fun lerpColor(a: Int, b: Int, x: Float): Int {
        val f = x.coerceIn(0f, 1f)
        fun ch(sh: Int) = (((a shr sh) and 0xFF) + ((((b shr sh) and 0xFF) - ((a shr sh) and 0xFF)) * f)).toInt()
        return Color.rgb(ch(16), ch(8), ch(0))
    }

    private fun startBorder() {
        borderAnim?.cancel()
        borderAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600
            startDelay = 120
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { borderT = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { borderT = -1f; invalidate() }
            })
            start()
        }
    }

    private fun cancelBorder() {
        borderAnim?.removeAllListeners()
        borderAnim?.cancel()
        borderAnim = null
        borderT = -1f
    }

    /** Panel chegarasi (chap -> pastki -> o'ng) bo'ylab o'tuvchi gradient: dum qizil, bosh sariq. */
    private fun drawBorder(canvas: Canvas, w: Float, off: Float, bottom: Float) {
        if (borderT < 0f) return
        val inset = 1.5f * d
        val r = cornerBottom - inset
        borderPath.reset()
        borderPath.moveTo(inset, off)
        borderPath.lineTo(inset, bottom - inset - r)
        borderRect.set(inset, bottom - inset - 2 * r, inset + 2 * r, bottom - inset)
        borderPath.arcTo(borderRect, 180f, -90f)
        borderPath.lineTo(w - inset - r, bottom - inset)
        borderRect.set(w - inset - 2 * r, bottom - inset - 2 * r, w - inset, bottom - inset)
        borderPath.arcTo(borderRect, 90f, -90f)
        borderPath.lineTo(w - inset, off)

        pm.setPath(borderPath, false)
        val len = pm.length
        if (len <= 0f) return
        val segLen = len * 0.62f
        val head = borderT * (len + segLen)
        val tail = head - segLen
        val s0 = tail.coerceAtLeast(0f)
        val s1 = head.coerceAtMost(len)
        if (s1 <= s0) return

        val n = 36
        val step = (s1 - s0) / n
        for (i in 0 until n) {
            val a = s0 + step * i
            val b = a + step * 1.15f
            val u = (((a + b) / 2f) - tail) / segLen          // 0 = dum, 1 = bosh
            val alpha = Math.pow(u.coerceIn(0f, 1f).toDouble(), 1.4).toFloat()
            val col = lerpColor(borderRed, borderYellow, u)
            segPath.rewind()
            pm.getSegment(a, b.coerceAtMost(len), segPath, true)
            // yumshoq nur (keng, xira) + aniq chiziq
            borderPaint.strokeWidth = 8f * d
            borderPaint.color = (col and 0x00FFFFFF) or ((alpha * 0.22f * 255).toInt() shl 24)
            canvas.drawPath(segPath, borderPaint)
            borderPaint.strokeWidth = 2.6f * d
            borderPaint.color = (col and 0x00FFFFFF) or ((alpha * 255).toInt() shl 24)
            canvas.drawPath(segPath, borderPaint)
        }
    }

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = bgBase }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
        color = if (night) Color.parseColor("#33FFFFFF") else Color.parseColor("#22000000")
    }
    // Soya panel konturi bo'ylab (yumaloq burchaklar bilan) chiziladi; to'rtburchak soya burchaklarda xunuk edi
    private val shadowStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val panelPath = Path()
    private val panelRect = RectF()
    private val radii = floatArrayOf(0f, 0f, 0f, 0f, cornerBottom, cornerBottom, cornerBottom, cornerBottom)


    private val fg = if (night) Color.WHITE else Color.BLACK
    private val chipStroke = if (night) Color.parseColor("#55FFFFFF") else Color.parseColor("#44000000")

    private val hGap = (10 * d).toInt()
    private val vGap = (10 * d).toInt()
    private val chipH = (46 * d).toInt()
    private val sideMargin = (16 * d).toInt()

    init {
        isClickable = true
        setWillNotDraw(false)
        (if (showAdd) langs + ADD else langs).forEach { l ->
            val isAdd = l == ADD
            val name = if (isAdd) "+" else Languages.nativeName(l) + Languages.badge(l).let { if (it.isNotEmpty()) "  $it" else "" }
            val tv = TextView(context).apply {
                text = name
                textSize = if (isAdd) 26f else 16f
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
                setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
                // Kenglik qat'iy: uzun nom sig'masa shrift kichrayadi (eski Androidda "..." bilan qisqaradi)
                if (isAdd) {
                    contentDescription = "+"
                } else if (Build.VERSION.SDK_INT >= 26) {
                    setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                } else {
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
                typeface = if (l == current || isAdd) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                alpha = 0f
                applyChipStyle(this, l == current, false)
            }
            chips.add(l to tv)
            addView(tv, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, chipH))
        }
        addOnLayoutChangeListener(object : OnLayoutChangeListener {
            override fun onLayoutChange(v: View?, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, oR: Int, ob: Int) {
                if (r - l > 0 && panelH > 0f && chips.all { it.second.width > 0 }) {
                    removeOnLayoutChangeListener(this)
                    animateIn()
                }
            }
        })
    }

    private fun applyChipStyle(tv: TextView, active: Boolean, hover: Boolean) {
        val fill = when {
            hover -> fg
            night -> Color.parseColor("#1C1C1E")
            else -> Color.parseColor("#F2F2F4")
        }
        tv.background = GradientDrawable().apply {
            cornerRadius = 100 * d
            setColor(fill)
            when {
                hover -> {}
                active -> setStroke((2 * d).toInt(), fg)
                else -> setStroke((1 * d).toInt(), chipStroke)
            }
        }
        tv.elevation = 0f
        tv.setTextColor(if (hover) (if (night) Color.BLACK else Color.WHITE) else fg)
    }

    // ===== Joylashtirish: hamma tugma bir xil o'lchamda, har qatorda 2 tadan (telefon, planshet, katta ekran) =====
    private val maxContentW = (520 * d).toInt()      // katta ekranda tugmalar cho'zilib ketmasin

    private fun chipWidth(totalW: Int): Int {
        val content = minOf(totalW - sideMargin * 2, maxContentW)
        return ((content - hGap) / 2).coerceAtLeast(1)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val cw = chipWidth(w)
        chips.forEach { (_, tv) ->
            tv.measure(
                MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(chipH, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val cw = chipWidth(w)
        val rowCount = (chips.size + 1) / 2
        val totalH = rowCount * chipH + (rowCount - 1).coerceAtLeast(0) * vGap
        panelH = min(padTop + totalH + padBottom, (b - t).toFloat())
        var y = padTop.toInt()
        var i = 0
        while (i < chips.size) {
            val pair = chips.drop(i).take(2)
            val rowW = pair.size * cw + (pair.size - 1) * hGap
            var x = (w - rowW) / 2
            pair.forEach { (_, tv) ->
                tv.layout(x, y, x + cw, y + chipH)
                x += cw + hGap
            }
            y += chipH + vGap
            i += 2
        }
        setP(p)
    }

    // ===== Klaviatura blur (Android 12+; eski versiyada faqat xiralashadi) =====
    private fun applyBlur(v: Float) {
        if (Build.VERSION.SDK_INT < 31) return
        try {
            val r = blurMaxPx * v
            blurTarget.setRenderEffect(
                if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
            )
        } catch (_: Throwable) { }
    }

    private fun clearBlur() {
        if (Build.VERSION.SDK_INT < 31) return
        try { blurTarget.setRenderEffect(null) } catch (_: Throwable) { }
    }

    // ===== Yordamchilar =====
    private fun ph(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)
    private fun ease(x: Float): Float = x * x * (3f - 2f * x)

    /** Panel holati: 0..1. Tugmalar panel bilan birga suriladi va silliq paydo bo'ladi. */
    private fun setP(v: Float) {
        p = v
        val off = -(panelH + shadowH) * (1f - v)
        chips.forEachIndexed { i, (_, tv) ->
            val from = (0.25f + 0.05f * i).coerceAtMost(0.7f)
            tv.translationY = off
            tv.alpha = ease(ph(v, from, (from + 0.35f).coerceAtMost(1f)))
        }
        applyBlur(v)
        invalidate()
    }

    // ===== Chizish: xiralashgan fon, panel, harakatlanuvchi gradient =====
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        if (w <= 0f || panelH <= 0f || p <= 0.001f) return

        // Klaviatura joyida qoladi: blur + yengil xiralashish (eski Androidda blur yo'q - xiralashish biroz kuchliroq)
        val maxScrim = if (Build.VERSION.SDK_INT >= 31) (if (night) 0x40 else 0x28) else (if (night) 0x80 else 0x55)
        canvas.drawColor((p * maxScrim).toInt().coerceIn(0, 255) shl 24)

        // Panel: oddiy tekis oq (kunduzi) / qora (tunda)
        val off = -(panelH + shadowH) * (1f - p)
        val bottom = off + panelH
        panelRect.set(0f, off, w, bottom)
        panelPath.reset()
        panelPath.addRoundRect(panelRect, radii, Path.Direction.CW)

        val layerA = ((if (night) 0x16 else 0x0E) * p).toInt()
        for (i in 6 downTo 1) {
            shadowStroke.strokeWidth = i * 2.6f * d
            shadowStroke.color = layerA shl 24
            canvas.save()
            canvas.translate(0f, 3f * d)
            canvas.drawPath(panelPath, shadowStroke)
            canvas.restore()
        }

        canvas.drawPath(panelPath, panelPaint)
        canvas.drawPath(panelPath, rimPaint)
        drawBorder(canvas, w, off, bottom)
    }

    // ===== Animatsiyalar =====
    private fun animateIn() {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = PathInterpolator(0.16f, 1f, 0.3f, 1f)   // tepadan yumshoq tushadi, oxirida sekinlashadi
            addUpdateListener { setP(it.animatedValue as Float) }
            start()
        }
        startBorder()
    }

    /** Panel yuqoriga silliq yig'ilib yopiladi; klaviatura o'zgarmaydi. */
    fun close(thenRun: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        cancelBorder()
        anim?.cancel()
        anim = ValueAnimator.ofFloat(p, 0f).apply {
            duration = 360
            interpolator = PathInterpolator(0.4f, 0f, 0.8f, 0.4f)
            addUpdateListener { setP(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { finish(); thenRun?.invoke() }
            })
            start()
        }
    }

    /** Animatsiyasiz darhol yo'q qiladi (klaviatura qayta qurilganda, yopilganda). */
    fun dismissNow() {
        closing = true
        anim?.removeAllListeners()
        anim?.cancel()
        finish()
    }

    private fun finish() {
        if (finished) return
        finished = true
        cancelBorder()
        clearBlur()
        (parent as? ViewGroup)?.removeView(this)
        onClosed()
    }

    // ===== Teginish =====
    private fun chipAt(rx: Float, ry: Float): TextView? {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val x = rx - loc[0]; val y = ry - loc[1]
        for ((_, tv) in chips) {
            val top = tv.top + tv.translationY
            val bottom = tv.bottom + tv.translationY
            if (x >= tv.left && x <= tv.right && y >= top && y <= bottom) return tv
        }
        return null
    }

    /** Barmoq globusni bosib turib surilganda (hali ko'tarilmagan) - tugma yorqinlashadi. */
    fun hover(rawX: Float, rawY: Float) {
        val target = if (rawX < 0f) null else chipAt(rawX, rawY)
        if (target === hovered) return
        hovered?.let { h -> chips.firstOrNull { it.second === h }?.let { applyChipStyle(h, it.first == current, false) } }
        hovered = target
        target?.let { t -> chips.firstOrNull { it.second === t }?.let { applyChipStyle(t, it.first == current, true) } }
    }

    fun clearHover() = hover(-1f, -1f)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (closing) return true
        // Barmoq globusda bosilgan turganda (yoki ushlab turish bekor qilingan, lekin yangi bosish hali boshlanmagan) hech qachon yopilmaydi
        if (cancelledHold && event.actionMasked == MotionEvent.ACTION_DOWN && !fingerStillDown()) {
            // Eski barmoq ko'tarilgan, bu - yangi bosish
            cancelledHold = false
            holding = false
            releasedAt = 0L
        }
        if (holding || cancelledHold || fingerStillDown()) { downSeen = false; return true }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> downSeen = true
            MotionEvent.ACTION_CANCEL -> downSeen = false
            MotionEvent.ACTION_UP -> {
                // Globusdan ko'tarilgan barmoqning "UP"i yoki yangi bosishsiz kelgan UP oynani yopmasin
                if (!downSeen || SystemClock.uptimeMillis() - releasedAt < 300L ||
                    SystemClock.uptimeMillis() - openedAt < 400L) { downSeen = false; return true }
                downSeen = false
                val tv = chipAt(event.rawX, event.rawY)
                val lang = chips.firstOrNull { it.second === tv }?.first
                if (lang == ADD) {
                    onAdd()      // ilovaning "Tillar" bo'limi ochiladi
                    close()
                } else if (lang != null) {
                    onPick(lang)
                    close()
                } else {
                    close()      // bo'sh joyga bosildi - yopiladi
                }
            }
        }
        return true
    }
}
