package com.yulemdokeyboard.ime

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.yulemdokeyboard.model.Languages
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Globus tugmasi bosib turilganda chiqadigan til tanlash oynasi.
 *  - OCHILISH: klaviatura yumaloqlanib, yon tomondan ingichkalashib, tepa-markazdagi qora nuqtaga
 *    "sorilgandek" yig'iladi (cho'ziluvchan, silliq).
 *  - Orqa fon: 80% rejimga qarab oq/qora, 20% olovrang - burchaklarda va ba'zi joylarda sekin
 *    harakatlanuvchi yumshoq (blur) gradient. Yulduzlar yo'q.
 *  - Til tugmalari qimirlamaydi: faqat silliq paydo bo'ladi va yo'qoladi.
 *  - YOPILISH: qora nuqta kattalashib, suyuqlik kabi pastga tortilib (avval cho'ziladi, keyin kengayadi),
 *    yumaloq burchaklari asta-sekin to'g'rilanib, klaviatura sifatida sekin qaytadi.
 *  - Barmoq ko'tarilganda OYNA YOPILMAYDI: tilni bosib tanlanadi, bo'sh joyga bosilsa yopiladi.
 *
 * blurTarget - siqiladigan/cho'ziladigan klaviatura ildizi (root).
 */
class LangOverlay(
    context: Context,
    private val night: Boolean,
    private val langs: List<String>,
    private val current: String,
    private val blurTarget: View,
    private val onPick: (String) -> Unit,
    private val onClosed: () -> Unit
) : FrameLayout(context) {

    private val d = resources.displayMetrics.density
    private val chips = ArrayList<Pair<String, TextView>>()

    /** Globus tugmasi markazi va klaviatura maydoni - shu overlay koordinatalarida. */
    var origin = floatArrayOf(0f, 0f)
    var area = Rect()

    private var closing = false
    private var finished = false
    private var hovered: TextView? = null
    private var openAnim: ValueAnimator? = null
    private var closeAnim: ValueAnimator? = null

    // Holatlar (0..1)
    private var bgA = 0f        // orqa fon zichligi
    private var dotA = 0f       // qora nuqta ko'rinishi
    private val dotR = 7f * d   // nuqta radiusi
    private var cornerR = 0f    // klaviatura ildizining burchak radiusi (animatsiya vaqtida)

    // ===== Orqa fon sozlamalari =====
    /** Olovrang kuchi (1 = standart ~20%). Ko'paytirsangiz - olovrang ko'proq. */
    private val fireStrength = 1f
    private val fireColor = Color.parseColor("#FF5A1F")
    private val bgBase = if (night) Color.parseColor("#050505") else Color.parseColor("#F7F7F9")

    private class Blob(
        val fx: Float, val fy: Float, val r: Float, val a: Float,
        val ax: Float, val ay: Float, val sp: Float, val ph: Float
    )

    // fx, fy - joylashuv (kenglik/balandlik ulushi), r - radius (kenglik ulushi), a - zichlik,
    // ax, ay - siljish amplitudasi, sp - tezlik (rad/s), ph - boshlang'ich faza
    private val blobs = listOf(
        Blob(0.02f, 0.06f, 0.55f, 0.62f, 0.07f, 0.10f, 0.50f, 0.0f),   // chap-tepa burchak
        Blob(0.98f, 0.10f, 0.50f, 0.52f, 0.06f, 0.12f, 0.43f, 1.7f),   // o'ng-tepa burchak
        Blob(0.03f, 0.96f, 0.50f, 0.52f, 0.08f, 0.09f, 0.38f, 3.1f),   // chap-past burchak
        Blob(0.97f, 0.94f, 0.55f, 0.62f, 0.07f, 0.11f, 0.47f, 4.4f),   // o'ng-past burchak
        Blob(0.36f, 0.55f, 0.26f, 0.26f, 0.14f, 0.16f, 0.33f, 2.3f),   // o'rtadagi yumshoq dog'
        Blob(0.70f, 0.38f, 0.24f, 0.22f, 0.13f, 0.18f, 0.29f, 5.2f)    // o'rtadagi yumshoq dog'
    )

    private val blobShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(
            (fireColor and 0x00FFFFFF) or (0xFF shl 24),
            (fireColor and 0x00FFFFFF) or (0x7A shl 24),
            (fireColor and 0x00FFFFFF)
        ),
        floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
    )
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = blobShader }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.BLACK }
    private val dotRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * d
        color = if (night) Color.parseColor("#88FFFFFF") else Color.parseColor("#55000000")
    }

    private val startMs = SystemClock.uptimeMillis()
    private var loop: ValueAnimator? = null

    private val fg = if (night) Color.WHITE else Color.BLACK
    private val chipStroke = if (night) Color.parseColor("#55FFFFFF") else Color.parseColor("#44000000")

    private val hGap = (10 * d).toInt()
    private val vGap = (10 * d).toInt()
    private val chipH = (46 * d).toInt()
    private val sideMargin = (16 * d).toInt()

    // Klaviatura ildizi animatsiya vaqtida yumaloq burchakli bo'lishi uchun
    private val roundOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, cornerR)
        }
    }

    init {
        isClickable = true
        setWillNotDraw(false)
        setBackgroundColor(bgBase and 0x00FFFFFF)   // boshida shaffof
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
                if (r - l > 0 && chips.all { it.second.width > 0 }) {
                    removeOnLayoutChangeListener(this)
                    animateIn()
                }
            }
        })
    }

    private fun applyChipStyle(tv: TextView, active: Boolean, hover: Boolean) {
        val top = if (night) Color.parseColor(if (active) "#52FFFFFF" else "#36FFFFFF") else Color.parseColor(if (active) "#40000000" else "#26000000")
        val bot = if (night) Color.parseColor("#12FFFFFF") else Color.parseColor("#0F000000")
        val bg = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bot)).apply {
            cornerRadius = 100 * d
            when {
                hover -> { setColors(intArrayOf(fg, fg)) }
                active -> setStroke((2 * d).toInt(), fg)
                else -> setStroke((1 * d).toInt(), chipStroke)
            }
        }
        tv.background = bg
        tv.elevation = 0f
        tv.setTextColor(if (hover) (if (night) Color.BLACK else Color.WHITE) else fg)
    }

    // ===== Joylashtirish: tugmalar qatorlarga bo'linib, maydon markazida yoyiladi =====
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
        val areaTop = if (area.height() > 0) area.top else 0
        val areaH = if (area.height() > 0) area.height() else (b - t)
        var y = areaTop + ((areaH - totalH) / 2).coerceAtLeast(0)
        rows.forEach { row ->
            val rowW = row.sumOf { it.measuredWidth } + (row.size - 1) * hGap
            var x = (w - rowW) / 2
            row.forEach { tv ->
                tv.layout(x, y, x + tv.measuredWidth, y + chipH)
                x += tv.measuredWidth + hGap
            }
            y += chipH + vGap
        }
    }

    // ===== Yordamchilar =====
    private fun ph(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)
    private fun ease(x: Float): Float = x * x * (3f - 2f * x)
    private fun easeInOut(x: Float): Float =
        if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
    private fun backOut(x: Float, c1: Float): Float {
        val c3 = c1 + 1f
        val y = x - 1f
        return 1f + c3 * y * y * y + c1 * y * y
    }

    /** Nuqta joyi: klaviatura maydonining tepa-markazi. */
    private fun dotX() = width / 2f
    private fun dotY() = (if (area.height() > 0) area.top else 0) + 30f * d

    private fun setBg() {
        val a = (bgA * 255f).toInt().coerceIn(0, 255)
        setBackgroundColor((bgBase and 0x00FFFFFF) or (a shl 24))
    }

    /** Klaviatura ildizini tepa-markazdagi nuqtaga qarab siqadi/cho'zadi. */
    private fun applyRoot(sx: Float, sy: Float, alpha: Float) {
        val v = blurTarget
        if (v.outlineProvider !== roundOutline) {
            v.outlineProvider = roundOutline
            v.clipToOutline = true
        }
        v.pivotX = dotX()
        v.pivotY = dotY()
        val minX = if (v.width > 0) (2f * dotR / v.width) else 0.001f
        val minY = if (v.height > 0) (2f * dotR / v.height) else 0.001f
        v.scaleX = max(sx, minX)
        v.scaleY = max(sy, minY)
        v.translationY = 0f
        v.alpha = alpha.coerceIn(0f, 1f)
        v.invalidateOutline()
    }

    private fun resetRoot() {
        val v = blurTarget
        v.scaleX = 1f; v.scaleY = 1f; v.translationY = 0f; v.alpha = 1f
        v.clipToOutline = false
        v.outlineProvider = ViewOutlineProvider.BACKGROUND
        v.invalidateOutline()
    }

    // ===== Chizish: harakatlanuvchi yumshoq gradient + nuqta =====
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)   // asosiy fon (oq/qora); tugmalar bundan keyin chiziladi
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (bgA > 0.01f) {
            val t = (SystemClock.uptimeMillis() - startMs) / 1000f
            val k = if (night) 1f else 0.9f
            for (b in blobs) {
                val cx = w * (b.fx + b.ax * sin(t * b.sp + b.ph))
                val cy = h * (b.fy + b.ay * cos(t * b.sp * 0.8f + b.ph * 1.3f))
                val r = w * b.r * (1f + 0.06f * sin(t * b.sp * 1.7f + b.ph))
                val a = b.a * fireStrength * k * bgA * (0.88f + 0.12f * sin(t * b.sp * 1.3f + b.ph * 2f))
                blobPaint.alpha = (a * 255f).toInt().coerceIn(0, 255)
                canvas.save()
                canvas.translate(cx, cy)
                canvas.scale(r, r)
                canvas.drawCircle(0f, 0f, 1f, blobPaint)
                canvas.restore()
            }
        }

        if (dotA > 0.01f) {
            val a = (dotA * 255).toInt().coerceIn(0, 255)
            dotPaint.alpha = a
            dotRim.alpha = (a * 0.6f).toInt()
            canvas.drawCircle(dotX(), dotY(), dotR, dotPaint)
            canvas.drawCircle(dotX(), dotY(), dotR, dotRim)
        }
    }

    // ===== OCHILISH: klaviatura nuqtaga sorilib yig'iladi =====
    private fun onOpenFrame(t: Float) {
        val c = easeInOut(ph(t, 0f, 0.7f))
        val p = 1f - c
        // Yon tomondan tezroq ingichkalashadi, vertikal sekinroq - tepaga "sorilgandek"
        val sx = p * p
        val sy = p
        val maxR = min(blurTarget.width, blurTarget.height) / 2f
        cornerR = ease(ph(t, 0f, 0.5f)) * maxR
        applyRoot(sx, sy, p * 25f)
        bgA = ease(ph(t, 0f, 0.3f))
        dotA = ease(ph(t, 0.5f, 0.68f)) * (1f - ease(ph(t, 0.8f, 0.97f)))
        setBg()
        invalidate()
    }

    private fun animateIn() {
        startLoop()
        // Tugmalar qimirlamaydi: nuqta so'ngach faqat silliq paydo bo'ladi
        chips.forEachIndexed { i, (_, tv) ->
            tv.translationX = 0f
            tv.translationY = 0f
            tv.scaleX = 0.92f; tv.scaleY = 0.92f
            tv.alpha = 0f
            tv.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setStartDelay(660L + i * 45L).setDuration(450)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
        openAnim?.cancel()
        openAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1050
            interpolator = LinearInterpolator()
            addUpdateListener { onOpenFrame(it.animatedValue as Float) }
            start()
        }
    }

    // ===== YOPILISH: nuqta suyuqlikdek cho'zilib klaviaturaga aylanadi (sekin, silliq) =====
    private fun onCloseFrame(t: Float) {
        dotA = ease(ph(t, 0f, 0.12f)) * (1f - ease(ph(t, 0.42f, 0.62f)))

        val q = ph(t, 0.2f, 1f)
        // Avval pastga cho'ziladi (sekin boshlanadi), keyin kengayadi; oxirida yengil suyuq to'lqin
        val sy = backOut(easeInOut(ph(q, 0f, 0.8f)), 0.6f)
        val sx = backOut(easeInOut(ph(q, 0.18f, 1f)), 0.45f)
        val maxR = min(blurTarget.width, blurTarget.height) / 2f
        cornerR = (1f - ease(ph(q, 0.3f, 1f))) * maxR   // burchaklar asta-sekin to'g'rilanadi
        applyRoot(sx, sy, q * 12f)

        bgA = 1f - ease(ph(t, 0.78f, 1f))
        setBg()
        invalidate()
    }

    /** Animatsiya bilan yopadi: tugmalar so'nadi, qora nuqta klaviaturaga aylanadi. */
    fun close(thenRun: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        openAnim?.let { if (it.isRunning) it.end() }
        openAnim = null
        chips.forEach { (_, tv) ->
            tv.animate().cancel()
            tv.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f)
                .setStartDelay(0).setDuration(220)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        closeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1700
            interpolator = LinearInterpolator()
            addUpdateListener { onCloseFrame(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { finish(); thenRun?.invoke() }
            })
            start()
        }
    }

    /** Animatsiyasiz darhol yo'q qiladi (klaviatura qayta qurilganda, yopilganda). */
    fun dismissNow() {
        closing = true
        openAnim?.cancel()
        closeAnim?.removeAllListeners()
        closeAnim?.cancel()
        chips.forEach { it.second.animate().cancel() }
        finish()
    }

    private fun finish() {
        if (finished) return
        finished = true
        loop?.cancel(); loop = null
        resetRoot()
        (parent as? ViewGroup)?.removeView(this)
        onClosed()
    }

    // ===== Teginish =====
    private fun chipAt(rx: Float, ry: Float): TextView? {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val x = rx - loc[0]; val y = ry - loc[1]
        for ((_, tv) in chips) {
            if (x >= tv.left && x <= tv.right && y >= tv.top && y <= tv.bottom) return tv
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
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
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
