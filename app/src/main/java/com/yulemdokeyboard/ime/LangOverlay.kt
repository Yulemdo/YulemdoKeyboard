package com.yulemdokeyboard.ime

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.animation.LinearInterpolator
import java.util.Random
import kotlin.math.sin
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.yulemdokeyboard.model.Languages

/**
 * Globus tugmasi bosib turilganda chiqadigan til tanlash oynasi.
 *  - Har bir til alohida dumaloq (capsule) tugma; ular klaviatura maydoni bo'ylab yoyiladi.
 *  - Orqa fon (klaviatura) blur qilinadi (Android 12+); eski versiyada xiralashtiruvchi qatlam.
 *  - Barmoq ko'tarilganda OYNA YOPILMAYDI: tilni bosib tanlanadi, bo'sh joyga bosilsa yopiladi.
 *  - Silliq animatsiya: tugmalar globus tugmasidan kichik doira bo'lib chiqadi va o'z joyiga yoyiladi.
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
    private var shown = 0f                // 0..1 - ko'rinish darajasi (blur va fon uchun)
    private var hovered: TextView? = null
    private var progress: ValueAnimator? = null

    // ===== Koinot: pastga oqadigan mayda yulduzlar =====
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var starX = FloatArray(0); private var starY = FloatArray(0)
    private var starSpeed = FloatArray(0); private var starSize = FloatArray(0); private var starPhase = FloatArray(0)
    private val startMs = SystemClock.uptimeMillis()
    private var loop: ValueAnimator? = null
    private var entered = false          // kirish animatsiyasi tugagach tugmalar sekin "suzib" turadi

    private val fg = if (night) Color.WHITE else Color.BLACK
    private val chipBg = if (night) Color.parseColor("#2EFFFFFF") else Color.parseColor("#1F000000")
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
                applyChipStyle(this, l == current, false)
            }
            chips.add(l to tv)
            addView(tv, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, chipH))
        }
        // Birinchi joylashishdan keyin kirish animatsiyasi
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
            cornerRadius = 100 * d                   // to'liq yumaloq (capsule)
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

    // ===== Animatsiyalar =====
    private fun setShown(p: Float) {
        shown = p
        // Blur ustiga qorong'i/och qatlam: klaviatura tugmalari umuman bilinmaydi
        val baseA = if (Build.VERSION.SDK_INT >= 31) 0x8C else 0xF2
        val base = if (night) Color.parseColor("#05070F") else Color.parseColor("#F4F6FB")
        setBackgroundColor((base and 0x00FFFFFF) or (((baseA * p).toInt().coerceIn(0, 255)) shl 24))
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                val rad = 48f * p
                blurTarget.setRenderEffect(
                    if (rad < 0.5f) null else RenderEffect.createBlurEffect(rad, rad, Shader.TileMode.CLAMP)
                )
            } catch (_: Exception) { }
        }
    }

    private fun startLoop() {
        if (loop != null) return
        loop = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                if (entered && !closing) {
                    val t = (SystemClock.uptimeMillis() - startMs) / 1000f
                    chips.forEachIndexed { i, (_, tv) -> tv.translationY = sin(t * 1.6f + i * 0.9f) * 3f * d }
                }
                invalidate()
            }
            start()
        }
    }

    private fun initStars(w: Int, h: Int) {
        val n = ((w * h) / (9000f * d * d)).toInt().coerceIn(40, 110)
        val r = Random(7)
        starX = FloatArray(n) { r.nextFloat() * w }
        starY = FloatArray(n) { r.nextFloat() * (h + 40 * d) }
        starSpeed = FloatArray(n) { (18f + r.nextFloat() * 80f) * d }     // px/s: pastga
        starSize = FloatArray(n) { (0.6f + r.nextFloat() * 1.3f) * d }
        starPhase = FloatArray(n) { r.nextFloat() * 6.28f }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) initStars(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (starX.isEmpty() || shown <= 0.01f) return
        val t = (SystemClock.uptimeMillis() - startMs) / 1000f
        val span = height + 40 * d
        val base = if (night) Color.WHITE else Color.parseColor("#2A3350")
        for (i in starX.indices) {
            val y = ((starY[i] + starSpeed[i] * t) % span) - 20 * d
            val tw = 0.55f + 0.45f * sin(t * 2.2f + starPhase[i])
            val fast = starSpeed[i] / (98f * d)
            val a = (255 * shown * tw * (0.35f + 0.65f * fast)).toInt().coerceIn(0, 255)
            starPaint.color = (base and 0x00FFFFFF) or (a shl 24)
            starPaint.strokeWidth = starSize[i]
            val len = starSpeed[i] * 0.05f          // tezroq yulduzlar izi cho'ziladi - harakat sezilib turadi
            canvas.drawLine(starX[i], y - len, starX[i], y, starPaint)
            if (starSize[i] > 1.3f * d) {           // yirik yulduzlarda yumshoq nur
                starPaint.color = (base and 0x00FFFFFF) or ((a / 5) shl 24)
                canvas.drawCircle(starX[i], y, starSize[i] * 3f, starPaint.apply { style = Paint.Style.FILL })
            }
        }
    }

    private fun animateIn() {
        startLoop()
        // Tugmalar pastdan, koinot bo'ylab tepaga suzib chiqadi
        val rise = (area.height().takeIf { it > 0 } ?: height) * 0.55f + 60 * d
        chips.forEachIndexed { i, (_, tv) ->
            tv.translationX = 0f
            tv.translationY = rise + (i % 3) * 22 * d
            tv.scaleX = 0.82f; tv.scaleY = 0.82f
            tv.alpha = 0f
            tv.animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay(i * 55L).setDuration(620)
                .setInterpolator(android.view.animation.PathInterpolator(0.16f, 0.84f, 0.3f, 1f))
                .withEndAction { if (i == chips.lastIndex) entered = true }.start()
        }
        progress?.cancel()
        progress = ValueAnimator.ofFloat(shown, 1f).apply {
            duration = 420
            interpolator = DecelerateInterpolator()
            addUpdateListener { setShown(it.animatedValue as Float) }
            start()
        }
    }

    /** Animatsiya bilan yopadi: tugmalar globus tomon yig'iladi, blur yo'qoladi. */
    fun close(thenRun: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        chips.forEachIndexed { i, (_, tv) ->
            tv.animate().cancel()
            tv.animate().translationY(tv.translationY - 90 * d).scaleX(0.9f).scaleY(0.9f).alpha(0f)
                .setStartDelay(i * 20L).setDuration(240)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        progress?.cancel()
        progress = ValueAnimator.ofFloat(shown, 0f).apply {
            duration = 300
            startDelay = 60
            addUpdateListener { setShown(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { finish(); thenRun?.invoke() }
            })
            start()
        }
    }

    /** Animatsiyasiz darhol yo'q qiladi (klaviatura qayta qurilganda, yopilganda). */
    fun dismissNow() {
        closing = true
        progress?.cancel()
        chips.forEach { it.second.animate().cancel() }
        finish()
    }

    private fun finish() {
        loop?.cancel(); loop = null
        if (Build.VERSION.SDK_INT >= 31) { try { blurTarget.setRenderEffect(null) } catch (_: Exception) { } }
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
