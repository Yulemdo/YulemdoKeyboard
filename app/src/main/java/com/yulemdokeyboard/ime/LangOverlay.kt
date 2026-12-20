package com.yulemdokeyboard.ime

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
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

    private val fg = if (night) Color.WHITE else Color.BLACK
    private val chipBg = if (night) Color.parseColor("#2EFFFFFF") else Color.parseColor("#1F000000")
    private val chipStroke = if (night) Color.parseColor("#55FFFFFF") else Color.parseColor("#44000000")

    private val hGap = (10 * d).toInt()
    private val vGap = (10 * d).toInt()
    private val chipH = (46 * d).toInt()
    private val sideMargin = (16 * d).toInt()

    init {
        isClickable = true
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
        val bg = GradientDrawable().apply {
            cornerRadius = 100 * d                   // to'liq yumaloq (capsule)
            when {
                hover -> { setColor(fg); }
                active -> { setColor(chipBg); setStroke((2 * d).toInt(), fg) }
                else -> { setColor(chipBg); setStroke((1 * d).toInt(), chipStroke) }
            }
        }
        tv.background = bg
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
        val baseA = if (Build.VERSION.SDK_INT >= 31) 0x66 else 0xE0
        val base = if (night) Color.BLACK else Color.WHITE
        setBackgroundColor((base and 0x00FFFFFF) or (((baseA * p).toInt().coerceIn(0, 255)) shl 24))
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                val rad = 22f * p
                blurTarget.setRenderEffect(
                    if (rad < 0.5f) null else RenderEffect.createBlurEffect(rad, rad, Shader.TileMode.CLAMP)
                )
            } catch (_: Exception) { }
        }
    }

    private fun animateIn() {
        val ox = origin[0]; val oy = origin[1]
        chips.forEachIndexed { i, (_, tv) ->
            val cx = tv.left + tv.width / 2f
            val cy = tv.top + tv.height / 2f
            tv.translationX = ox - cx
            tv.translationY = oy - cy
            tv.scaleX = 0.15f; tv.scaleY = 0.15f
            tv.alpha = 0f
            tv.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay(i * 38L).setDuration(420)
                .setInterpolator(OvershootInterpolator(1.15f)).start()
        }
        progress?.cancel()
        progress = ValueAnimator.ofFloat(shown, 1f).apply {
            duration = 260
            interpolator = DecelerateInterpolator()
            addUpdateListener { setShown(it.animatedValue as Float) }
            start()
        }
    }

    /** Animatsiya bilan yopadi: tugmalar globus tomon yig'iladi, blur yo'qoladi. */
    fun close(thenRun: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        val ox = origin[0]; val oy = origin[1]
        chips.forEachIndexed { i, (_, tv) ->
            val cx = tv.left + tv.width / 2f
            val cy = tv.top + tv.height / 2f
            tv.animate().cancel()
            tv.animate().translationX(ox - cx).translationY(oy - cy).scaleX(0.15f).scaleY(0.15f).alpha(0f)
                .setStartDelay(i * 14L).setDuration(220)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        progress?.cancel()
        progress = ValueAnimator.ofFloat(shown, 0f).apply {
            duration = 260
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
