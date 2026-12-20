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
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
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
 *  - Panel orqasidagi fonda (klaviatura ustida) kuchli, tez harakatlanuvchi olovrang gradient animatsiyasi.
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
    @Suppress("unused") private val blurTarget: View,
    private val onPick: (String) -> Unit,
    private val onClosed: () -> Unit
) : FrameLayout(context) {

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
        releasedAt = SystemClock.uptimeMillis()
    }
    private var hovered: TextView? = null
    private var anim: ValueAnimator? = null
    private var p = 0f          // 0 = panel yashirin (tepada), 1 = to'liq tushgan

    // ===== Panel o'lchamlari =====
    private var panelH = 0f
    private val padTop = 16f * d
    private val padBottom = 18f * d
    private val cornerBottom = 26f * d
    private val shadowH = 16f * d

    // ===== Rang va gradient sozlamalari =====
    /** Olovrang kuchi (1 = standart ~20%). */
    private val fireStrength = 0.85f      // panel orqasidagi fon animatsiyasi kuchi
    private val redColor = Color.parseColor("#FF3B30")
    private val yellowColor = Color.parseColor("#FFC93C")
    private val bgBase = if (night) Color.parseColor("#000000") else Color.parseColor("#FFFFFF")

    // c: 0 = qizil, 1 = sariq
    private class Blob(
        val fx: Float, val fy: Float, val r: Float, val a: Float,
        val ax: Float, val ay: Float, val sp: Float, val ph: Float, val c: Int
    )

    // Panel orqasidagi (klaviatura ustidagi) fon uchun: katta amplituda va tez harakat
    private val blobs = listOf(
        Blob(0.10f, 0.20f, 0.60f, 0.85f, 0.38f, 0.30f, 2.6f, 0.0f, 0),
        Blob(0.90f, 0.25f, 0.55f, 0.80f, 0.36f, 0.32f, 2.2f, 1.7f, 1),
        Blob(0.15f, 0.85f, 0.55f, 0.80f, 0.40f, 0.28f, 2.0f, 3.1f, 1),
        Blob(0.85f, 0.80f, 0.60f, 0.85f, 0.38f, 0.30f, 2.4f, 4.4f, 0),
        Blob(0.45f, 0.50f, 0.40f, 0.70f, 0.45f, 0.38f, 3.0f, 2.3f, 1),
        Blob(0.60f, 0.40f, 0.38f, 0.65f, 0.42f, 0.40f, 2.8f, 5.2f, 0)
    )

    /** Keskin to'lqin: oddiy sinusdan tezroq burilib, "chaqqon" harakat beradi. */
    private fun wave(x: Float): Float = sin(x) + 0.4f * sin(2.3f * x + 1.1f)

    private fun blobShaderFor(color: Int) = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(
            (color and 0x00FFFFFF) or (0xFF shl 24),
            (color and 0x00FFFFFF) or (0xB0 shl 24),
            (color and 0x00FFFFFF)
        ),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
    )
    private val blobPaintRed = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = blobShaderFor(redColor) }
    private val blobPaintYellow = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = blobShaderFor(yellowColor) }
    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = bgBase }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
        color = if (night) Color.parseColor("#33FFFFFF") else Color.parseColor("#22000000")
    }
    private val shadowPaint = Paint().apply {
        shader = LinearGradient(
            0f, 0f, 0f, shadowH,
            if (night) Color.parseColor("#88000000") else Color.parseColor("#44000000"),
            Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
    }
    private val panelPath = Path()
    private val panelRect = RectF()
    private val radii = floatArrayOf(0f, 0f, 0f, 0f, cornerBottom, cornerBottom, cornerBottom, cornerBottom)

    private val startMs = SystemClock.uptimeMillis()
    private var loop: ValueAnimator? = null

    private val fg = if (night) Color.WHITE else Color.BLACK
    private val chipStroke = if (night) Color.parseColor("#55FFFFFF") else Color.parseColor("#44000000")

    private val hGap = (10 * d).toInt()
    private val vGap = (10 * d).toInt()
    private val chipH = (46 * d).toInt()
    private val sideMargin = (16 * d).toInt()

    init {
        isClickable = true
        setWillNotDraw(false)
        langs.forEach { l ->
            val name = Languages.nativeName(l) + Languages.badge(l).let { if (it.isNotEmpty()) "  $it" else "" }
            val tv = TextView(context).apply {
                text = name
                textSize = 16f
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
                setPadding((22 * d).toInt(), 0, (22 * d).toInt(), 0)
                typeface = if (l == current) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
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

    // ===== Joylashtirish: tugmalar panel ichida, tepadan boshlab qatorlarga bo'linadi =====
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val maxChipW = w - sideMargin * 2
        chips.forEach { (_, tv) ->
            tv.measure(
                MeasureSpec.makeMeasureSpec(maxChipW, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(chipH, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val maxRow = w - sideMargin * 2
        val rows = ArrayList<MutableList<TextView>>()
        var cur = ArrayList<TextView>()
        var curW = 0
        chips.forEach { (_, tv) ->
            val cw = tv.measuredWidth
            val need = if (cur.isEmpty()) cw else curW + hGap + cw
            if (need > maxRow && cur.isNotEmpty()) {
                rows.add(cur); cur = ArrayList(); curW = cw
            } else curW = need
            cur.add(tv)
        }
        if (cur.isNotEmpty()) rows.add(cur)

        val totalH = rows.size * chipH + (rows.size - 1).coerceAtLeast(0) * vGap
        panelH = min(padTop + totalH + padBottom, (b - t).toFloat())
        var y = padTop.toInt()
        rows.forEach { row ->
            val rowW = row.sumOf { it.measuredWidth } + (row.size - 1) * hGap
            var x = (w - rowW) / 2
            row.forEach { tv ->
                tv.layout(x, y, x + tv.measuredWidth, y + chipH)
                x += tv.measuredWidth + hGap
            }
            y += chipH + vGap
        }
        setP(p)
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
        invalidate()
    }

    private fun startLoop() {
        if (loop != null) return
        loop = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { invalidate() }
            start()
        }
    }

    // ===== Chizish: xiralashgan fon, panel, harakatlanuvchi gradient =====
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || panelH <= 0f || p <= 0.001f) return

        // Orqa fon: klaviatura ustida qorayadi, ustida kuchli harakatlanuvchi olovrang animatsiya
        val scrimA = (p * (if (night) 0xB0 else 0x80)).toInt().coerceIn(0, 255)
        canvas.drawColor(scrimA shl 24)

        val t = (SystemClock.uptimeMillis() - startMs) / 1000f
        val base = min(w, h * 1.6f)
        for (b in blobs) {
            val cx = w * (b.fx + b.ax * wave(t * b.sp + b.ph))
            val cy = h * (b.fy + b.ay * wave(t * b.sp * 0.85f + b.ph * 1.3f))
            val r = base * b.r * (1f + 0.18f * wave(t * b.sp * 1.9f + b.ph))
            val a = b.a * fireStrength * p
            val bp = if (b.c == 0) blobPaintRed else blobPaintYellow
            bp.alpha = (a * 255f).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(r, r)
            canvas.drawCircle(0f, 0f, 1f, bp)
            canvas.restore()
        }

        // Panel: oddiy tekis oq (kunduzi) / qora (tunda), minimal
        val off = -(panelH + shadowH) * (1f - p)
        val bottom = off + panelH
        panelRect.set(0f, off, w, bottom)
        panelPath.reset()
        panelPath.addRoundRect(panelRect, radii, Path.Direction.CW)

        canvas.save()
        canvas.translate(0f, bottom)
        canvas.drawRect(0f, 0f, w, shadowH, shadowPaint)
        canvas.restore()

        canvas.drawPath(panelPath, panelPaint)
        canvas.drawPath(panelPath, rimPaint)
    }

    // ===== Animatsiyalar =====
    private fun animateIn() {
        startLoop()
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = PathInterpolator(0.16f, 1f, 0.3f, 1f)   // tepadan yumshoq tushadi, oxirida sekinlashadi
            addUpdateListener { setP(it.animatedValue as Float) }
            start()
        }
    }

    /** Panel yuqoriga silliq yig'ilib yopiladi; klaviatura o'zgarmaydi. */
    fun close(thenRun: (() -> Unit)? = null) {
        if (closing) return
        closing = true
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
        loop?.cancel(); loop = null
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
        if (closing || holding) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> downSeen = true
            MotionEvent.ACTION_CANCEL -> downSeen = false
            MotionEvent.ACTION_UP -> {
                // Globusdan ko'tarilgan barmoqning "UP"i yoki yangi bosishsiz kelgan UP oynani yopmasin
                if (!downSeen || SystemClock.uptimeMillis() - releasedAt < 300L) { downSeen = false; return true }
                downSeen = false
                val tv = chipAt(event.rawX, event.rawY)
                val lang = chips.firstOrNull { it.second === tv }?.first
                if (lang != null) {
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
