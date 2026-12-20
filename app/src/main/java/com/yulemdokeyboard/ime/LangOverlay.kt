package com.yulemdokeyboard.ime

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.yulemdokeyboard.model.Languages
import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Globus tugmasi bosib turilganda chiqadigan til tanlash oynasi.
 *  - OCHILISH: klaviatura (blurSiz) globus tugmasi tomon siqilib, kichik qora nuqtaga aylanib yo'qoladi.
 *    So'ng qora fonda juda ko'p, juda tez yulduzlar oqadi, tillar tugmalari ularning oldida suzib chiqadi.
 *  - YOPILISH: tugmalar va yulduzlar so'nadi, qora nuqta kattalashib, suyuqlik kabi pastga tortilib
 *    (avval vertikal cho'ziladi, keyin kengayadi, yengil "to'lqin" bilan) klaviatura bo'lib paydo bo'ladi.
 *  - Barmoq ko'tarilganda OYNA YOPILMAYDI: tilni bosib tanlanadi, bo'sh joyga bosilsa yopiladi.
 *
 * blurTarget - endi blur emas, siqiladigan/cho'ziladigan klaviatura ildizi (root).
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
    private var hovered: TextView? = null
    private var openAnim: ValueAnimator? = null
    private var closeAnim: ValueAnimator? = null

    // Holatlar (0..1)
    private var bgA = 0f        // qora fon zichligi
    private var starsA = 0f     // yulduzlar ko'rinishi
    private var dotA = 0f       // qora nuqta ko'rinishi
    private var dotR = 7f * d   // nuqta radiusi

    // ===== Yulduzlar: juda ko'p va juda tez (yashin tezligi) =====
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.BLACK }
    private val dotRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * d
        color = if (night) Color.parseColor("#88FFFFFF") else Color.parseColor("#55000000")
    }
    private var starX = FloatArray(0); private var starY = FloatArray(0)
    private var starSpeed = FloatArray(0); private var starSize = FloatArray(0); private var starPhase = FloatArray(0)
    private val maxSpeed = 2900f * d
    private val startMs = SystemClock.uptimeMillis()
    private var loop: ValueAnimator? = null
    private var entered = false          // kirish tugagach tugmalar sekin "suzib" turadi

    private val fg = if (night) Color.WHITE else Color.BLACK
    private val chipStroke = if (night) Color.parseColor("#55FFFFFF") else Color.parseColor("#44000000")
    private val bgBase = if (night) Color.parseColor("#05070F") else Color.parseColor("#F4F6FB")

    private val hGap = (10 * d).toInt()
    private val vGap = (10 * d).toInt()
    private val chipH = (46 * d).toInt()
    private val sideMargin = (16 * d).toInt()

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
    private fun backOut(x: Float, c1: Float): Float {
        val c3 = c1 + 1f
        val y = x - 1f
        return 1f + c3 * y * y * y + c1 * y * y
    }

    private fun setBg() {
        val a = (bgA * 255f).toInt().coerceIn(0, 255)
        setBackgroundColor((bgBase and 0x00FFFFFF) or (a shl 24))
    }

    /** Klaviatura ildizini globus tugmasiga qarab siqadi/cho'zadi. sx/sy - masshtab, ty - pastga siljish. */
    private fun applyRoot(sx: Float, sy: Float, ty: Float, alpha: Float) {
        val v = blurTarget
        v.pivotX = origin[0]
        v.pivotY = origin[1]
        val minX = if (v.width > 0) (2f * dotR / v.width) else 0.001f
        val minY = if (v.height > 0) (2f * dotR / v.height) else 0.001f
        v.scaleX = max(sx, minX)
        v.scaleY = max(sy, minY)
        v.translationY = ty
        v.alpha = alpha.coerceIn(0f, 1f)
    }

    private fun resetRoot() {
        val v = blurTarget
        v.scaleX = 1f; v.scaleY = 1f; v.translationY = 0f; v.alpha = 1f
    }

    // ===== Animatsiyalar =====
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
        val n = ((w * h) / (2600f * d * d)).toInt().coerceIn(260, 620)
        val r = Random(7)
        starX = FloatArray(n) { r.nextFloat() * w }
        starY = FloatArray(n) { r.nextFloat() * (h + 120 * d) }
        // 80% juda tez (yashin), 20% sekinroq - chuqurlik hissi
        starSpeed = FloatArray(n) {
            if (r.nextFloat() < 0.8f) (900f + r.nextFloat() * 2000f) * d else (160f + r.nextFloat() * 600f) * d
        }
        starSize = FloatArray(n) { (0.6f + r.nextFloat() * 1.4f) * d }
        starPhase = FloatArray(n) { r.nextFloat() * 6.28f }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) initStars(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)   // fon; bolalar (tugmalar) shundan keyin chiziladi - yulduzlar tugmalar ORQASIDA

        if (starX.isNotEmpty() && starsA > 0.01f) {
            val t = (SystemClock.uptimeMillis() - startMs) / 1000f
            val span = height + 120 * d
            val base = if (night) Color.WHITE else Color.parseColor("#2A3350")
            val rgb = base and 0x00FFFFFF
            for (i in starX.indices) {
                val y = ((starY[i] + starSpeed[i] * t) % span) - 60 * d
                val tw = 0.7f + 0.3f * sin(t * 6f + starPhase[i])
                val fast = starSpeed[i] / maxSpeed
                val a = (255 * starsA * tw * (0.3f + 0.7f * fast)).toInt().coerceIn(0, 255)
                starPaint.color = rgb or (a shl 24)
                starPaint.strokeWidth = starSize[i]
                val len = starSpeed[i] * 0.045f      // tez yulduzlar uzun iz qoldiradi
                canvas.drawLine(starX[i], y - len, starX[i], y, starPaint)
                if (starSize[i] > 1.7f * d) {
                    glowPaint.color = rgb or ((a / 5) shl 24)
                    canvas.drawCircle(starX[i], y, starSize[i] * 2.6f, glowPaint)
                }
            }
        }

        if (dotA > 0.01f) {
            val a = (dotA * 255).toInt().coerceIn(0, 255)
            dotPaint.alpha = a
            dotRim.alpha = (a * 0.6f).toInt()
            canvas.drawCircle(origin[0], origin[1], dotR, dotPaint)
            canvas.drawCircle(origin[0], origin[1], dotR, dotRim)
        }
    }

    private fun onOpenFrame(t: Float) {
        // Klaviatura nuqtaga siqiladi: avval yon tomondan ingichkalashadi, keyin nuqta
        val c = ph(t, 0f, 0.42f)
        val p = 1f - c * c
        applyRoot(p * p, p.pow(0.8f), 0f, p * 5f)
        bgA = ph(t, 0f, 0.4f)
        dotR = 7f * d
        dotA = ease(ph(t, 0.28f, 0.45f))
        starsA = ease(ph(t, 0.35f, 0.85f))
        setBg()
        invalidate()
    }

    private fun animateIn() {
        startLoop()
        // Tugmalar nuqta yo'qolgach, pastdan yulduzlar orasida suzib chiqadi
        val rise = (area.height().takeIf { it > 0 } ?: height) * 0.55f + 60 * d
        chips.forEachIndexed { i, (_, tv) ->
            tv.translationX = 0f
            tv.translationY = rise + (i % 3) * 22 * d
            tv.scaleX = 0.82f; tv.scaleY = 0.82f
            tv.alpha = 0f
            tv.animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay(340L + i * 55L).setDuration(620)
                .setInterpolator(android.view.animation.PathInterpolator(0.16f, 0.84f, 0.3f, 1f))
                .withEndAction { if (i == chips.lastIndex) entered = true }.start()
        }
        openAnim?.cancel()
        openAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 950
            interpolator = LinearInterpolator()
            addUpdateListener { onOpenFrame(it.animatedValue as Float) }
            start()
        }
    }

    private fun onCloseFrame(t: Float) {
        starsA = 1f - ease(ph(t, 0f, 0.25f))
        dotR = (7f + 7f * ease(ph(t, 0.18f, 0.42f))) * d      // nuqta biroz shishadi
        dotA = 1f - ease(ph(t, 0.5f, 0.62f))

        // Suyuqlik: avval vertikal cho'ziladi (pastga tortiladi), keyin kengayadi; yengil to'lqin bilan
        val q = ph(t, 0.3f, 1f)
        val sy = backOut(ph(q, 0f, 0.75f), 1.3f)
        val sx = backOut(ph(q, 0.15f, 1f), 0.7f)
        val pull = 1f - min(sy, 1f)
        applyRoot(sx, sy, pull * pull * 42f * d, q * 8f)

        bgA = 1f - ease(ph(t, 0.6f, 1f))
        setBg()
        invalidate()
    }

    /** Animatsiya bilan yopadi: tugmalar so'nadi, qora nuqta suyuqlikdek cho'zilib klaviaturaga aylanadi. */
    fun close(thenRun: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        openAnim?.let { if (it.isRunning) it.end() }
        openAnim = null
        chips.forEachIndexed { i, (_, tv) ->
            tv.animate().cancel()
            tv.animate().translationY(tv.translationY - 90 * d).scaleX(0.9f).scaleY(0.9f).alpha(0f)
                .setStartDelay(i * 20L).setDuration(240)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        closeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1150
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

    private var finished = false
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
