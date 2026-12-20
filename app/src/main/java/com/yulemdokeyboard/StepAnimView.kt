package com.yulemdokeyboard

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.sin

/**
 * Har bir Intro qadamida "nima qilish kerakligini" kichik tsiklik animatsiya bilan ko'rsatadi:
 *  - ENABLE: sozlamalardagi svitch barmoq bosganda silliq yoqiladi
 *  - SWITCH: klaviatura tanlagichi pastdan chiqadi, barmoq "Yulemdo" qatorini tanlaydi
 *  - LONGPRESS: harfni uzoq bosganda ustida raqam chiqadi
 *  - DELETE: o'chirish tugmasi bosib turilganda matn ketma-ket o'chadi
 *  - TIPS: LONGPRESS va DELETE navbatma-navbat
 *
 * Barcha chizish funksiyalari vaqtni parametr sifatida oladi (umumiy holatni o'zgartirmaydi),
 * shuning uchun TIPS rejimida ham animatsiya sakramaydi.
 */
class StepAnimView @JvmOverloads constructor(
    context: Context,
    val mode: Mode
) : View(context, null) {

    enum class Mode { ENABLE, SWITCH, LONGPRESS, DELETE, TIPS }

    private val dp = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private var t = 0f // 0..1, davriy

    private val glassOff get() = if (Ui.night) Color.parseColor("#1FFFFFFF") else Color.parseColor("#14000000")
    private val glassOn get() = if (Ui.night) Color.parseColor("#33FFFFFF") else Color.parseColor("#26000000")

    private val glass = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * dp
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fingerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * dp
    }

    private val otherKb: String = AppStrings.otherKeyboard(AppStrings.getLang(context))

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = if (mode == Mode.TIPS) 5200 else 2800
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start() else animator.resume()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    // Ekran yashirin bo'lganda animatsiya batareya sarflamasin
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) { if (animator.isRunning) animator.pause() }
        else if (animator.isPaused) animator.resume()
    }

    // ===== Yordamchilar =====
    private fun ph(tt: Float, from: Float, to: Float): Float = ((tt - from) / (to - from)).coerceIn(0f, 1f)
    private fun ease(x: Float): Float = x * x * (3f - 2f * x)
    private fun lerp(a: Float, b: Float, x: Float) = a + (b - a) * x
    private fun mix(c1: Int, c2: Int, x: Float): Int {
        val f = x.coerceIn(0f, 1f)
        fun ch(s: Int) = (((c1 shr s) and 0xFF) + ((((c2 shr s) and 0xFF) - ((c1 shr s) and 0xFF)) * f)).toInt()
        return Color.argb(ch(24), ch(16), ch(8), ch(0))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        border.color = Ui.RIM
        when (mode) {
            Mode.ENABLE -> drawEnable(canvas, t)
            Mode.SWITCH -> drawSwitch(canvas, t)
            Mode.LONGPRESS -> drawLongPress(canvas, t)
            Mode.DELETE -> drawDelete(canvas, t)
            Mode.TIPS -> if (t < 0.5f) drawLongPress(canvas, t * 2f) else drawDelete(canvas, (t - 0.5f) * 2f)
        }
    }

    private fun rr(c: Canvas, l: Float, tp: Float, r: Float, b: Float, rad: Float, p: Paint) =
        c.drawRoundRect(RectF(l, tp, r, b), rad, rad, p)

    /** Barmoq: alpha - ko'rinishi; pressed - bosilgan paytda kengayuvchi to'lqin; aks holda nafas oluvchi halqa. */
    private fun drawFinger(c: Canvas, cx: Float, cy: Float, alpha: Float, pressed: Boolean, pressT: Float = 0f) {
        if (alpha <= 0.01f) return
        val a = (alpha * 255).toInt()
        fingerPaint.color = (if (Ui.night) Color.parseColor("#F2FFFFFF") else Color.parseColor("#E61A1C20"))
            .let { Ui.withAlpha(it, (Color.alpha(it) * alpha).toInt()) }
        val body = (if (pressed) 8f else 9.5f) * dp
        if (pressed) {
            ring.color = Ui.withAlpha(Ui.ACCENT, ((1f - pressT) * 0xA0 * alpha).toInt())
            c.drawCircle(cx, cy, (10f + 16f * ease(pressT)) * dp, ring)
        } else {
            val pulse = 10f + 5f * abs(sin(t * 6.2832f * 2f))
            ring.color = Ui.withAlpha(Ui.ACCENT, (0x70 * alpha).toInt().coerceIn(0, a))
            c.drawCircle(cx, cy, pulse * dp, ring)
        }
        c.drawCircle(cx, cy, body, fingerPaint)
    }

    // ===== 1) Sozlamada svitchni yoqish =====
    private fun drawEnable(c: Canvas, tt: Float) {
        val pad = 16f * dp
        val rowH = 48f * dp
        val rowY = height / 2f - rowH / 2f
        glass.color = glassOff
        rr(c, pad, rowY, width - pad, rowY + rowH, 14f * dp, glass)
        rr(c, pad, rowY, width - pad, rowY + rowH, 14f * dp, border)

        text.textAlign = Paint.Align.LEFT
        text.textSize = 13f * sp
        text.color = Ui.TEXT_PRIMARY
        c.drawText("Yulemdo Keyboard", pad + 16f * dp, rowY + rowH / 2f + 5f * dp, text)
        text.textAlign = Paint.Align.CENTER

        val sw = 44f * dp
        val sh = 24f * dp
        val sx = width - pad - 16f * dp - sw
        val sy = rowY + rowH / 2f - sh / 2f

        // Yoqilish: 0.30..0.42, o'chish (tsikl qayta boshlanishi): 0.90..1.0
        val on = ease(ph(tt, 0.30f, 0.42f)) - ease(ph(tt, 0.90f, 1.0f))
        fill.color = mix(Ui.RIM, Ui.ACCENT, on)
        rr(c, sx, sy, sx + sw, sy + sh, sh / 2f, fill)
        val knobX = sx + sh / 2f + (sw - sh) * on
        fill.color = mix(Ui.TEXT_SECONDARY, Ui.BG, on)
        c.drawCircle(knobX, sy + sh / 2f, sh / 2f - 2.5f * dp, fill)

        // Barmoq: 0.05..0.28 yaqinlashadi, 0.28..0.42 bosadi, 0.5..0.62 ketadi
        val approach = ease(ph(tt, 0.05f, 0.28f))
        val fadeIn = ph(tt, 0.05f, 0.15f)
        val fadeOut = 1f - ph(tt, 0.50f, 0.62f)
        val tx = sx + sw * 0.5f
        val ty = sy + sh / 2f
        val fx = lerp(tx + 46f * dp, tx, approach)
        val fy = lerp(ty + 40f * dp, ty, approach)
        val pressing = tt in 0.28f..0.45f
        drawFinger(c, fx, fy, minOf(fadeIn, fadeOut), pressing, ph(tt, 0.28f, 0.45f))
    }

    // ===== 2) Klaviatura tanlagichidan tanlash =====
    private fun drawSwitch(c: Canvas, tt: Float) {
        val pad = 14f * dp
        val rowH = 40f * dp
        val gap = 6f * dp
        val baseTop = height - 2 * rowH - gap - pad
        val items = listOf("Yulemdo Keyboard", otherKb)

        // Panel pastdan yumshoq chiqadi (0..0.15) va oxirida yo'qoladi (0.92..1)
        val appear = ease(ph(tt, 0f, 0.15f)) * (1f - ease(ph(tt, 0.92f, 1f)))
        val slide = (1f - appear) * 24f * dp
        val sel = ease(ph(tt, 0.52f, 0.62f))

        items.forEachIndexed { i, label ->
            val ry = baseTop + i * (rowH + gap) + slide
            val isSel = i == 0
            val bg = if (isSel) mix(glassOff, Ui.withAlpha(Ui.ACCENT, 0x40), sel) else glassOff
            glass.color = Ui.withAlpha(bg, (Color.alpha(bg) * appear).toInt())
            rr(c, pad, ry, width - pad, ry + rowH, 12f * dp, glass)
            border.alpha = (255 * appear).toInt()
            rr(c, pad, ry, width - pad, ry + rowH, 12f * dp, border)
            border.alpha = 255

            text.textAlign = Paint.Align.LEFT
            text.textSize = 13f * sp
            text.color = Ui.withAlpha(Ui.TEXT_PRIMARY, (255 * appear).toInt())
            c.drawText(label, pad + 14f * dp, ry + rowH / 2f + 5f * dp, text)
            text.textAlign = Paint.Align.CENTER

            // Radio belgi
            val rx = width - pad - 20f * dp
            val rc = ry + rowH / 2f
            ring.color = Ui.withAlpha(if (isSel) mix(Ui.RIM, Ui.ACCENT, sel) else Ui.RIM, (255 * appear).toInt())
            ring.strokeWidth = 1.6f * dp
            c.drawCircle(rx, rc, 7f * dp, ring)
            ring.strokeWidth = 2f * dp
            if (isSel && sel > 0f) {
                fill.color = Ui.withAlpha(Ui.ACCENT, (255 * sel * appear).toInt())
                c.drawCircle(rx, rc, 3.6f * dp * sel, fill)
            }
        }

        // Barmoq pastdan "Yulemdo" qatoriga keladi va bosadi
        val target = baseTop + rowH / 2f
        val approach = ease(ph(tt, 0.20f, 0.46f))
        val fx = lerp(width * 0.72f, width * 0.5f, approach)
        val fy = lerp(height + 10f * dp, target, approach)
        val fadeIn = ph(tt, 0.20f, 0.30f)
        val fadeOut = 1f - ph(tt, 0.68f, 0.80f)
        drawFinger(c, fx, fy, minOf(fadeIn, fadeOut), tt in 0.46f..0.64f, ph(tt, 0.46f, 0.64f))
    }

    // ===== 3) Harfni uzoq bosib raqam chiqarish =====
    private fun drawLongPress(c: Canvas, tt: Float) {
        val keySize = 56f * dp
        val kx = width / 2f - keySize / 2f
        val ky = height / 2f - keySize / 2f + 8f * dp
        val down = ph(tt, 0.22f, 0.27f) - ph(tt, 0.72f, 0.77f)   // bosilgan holat (0..1)

        glass.color = mix(glassOff, glassOn, down)
        rr(c, kx, ky, kx + keySize, ky + keySize, 12f * dp, glass)
        rr(c, kx, ky, kx + keySize, ky + keySize, 12f * dp, border)

        text.textAlign = Paint.Align.CENTER
        text.textSize = 22f * sp
        text.color = Ui.TEXT_PRIMARY
        c.drawText("q", kx + keySize / 2f, ky + keySize / 2f + 8f * dp, text)

        // Raqam belgisi: uzoq bosilganda kattalashib yorqinlashadi, qo'yib yuborilganda so'nadi
        val grow = ease(ph(tt, 0.30f, 0.50f)) * (1f - ease(ph(tt, 0.74f, 0.82f)))
        text.textSize = (10f + 8f * grow) * sp
        text.color = Ui.withAlpha(Ui.ACCENT, (grow * 255).toInt())
        c.drawText("1", kx + keySize / 2f, ky - 10f * dp - 4f * dp * grow, text)

        val approach = ease(ph(tt, 0.05f, 0.22f))
        val fadeOut = 1f - ph(tt, 0.76f, 0.88f)
        drawFinger(
            c, width / 2f + lerp(40f * dp, 0f, approach), ky + keySize / 2f + lerp(36f * dp, 0f, approach),
            minOf(ph(tt, 0.05f, 0.14f), fadeOut), tt in 0.22f..0.72f, ph(tt, 0.22f, 0.45f)
        )
    }

    // ===== 4) O'chirish tugmasini bosib turish =====
    private fun drawDelete(c: Canvas, tt: Float) {
        val sample = "salom dunyo"
        text.textAlign = Paint.Align.LEFT
        text.textSize = 16f * sp
        text.color = Ui.TEXT_PRIMARY
        val held = ph(tt, 0.22f, 0.76f)
        val shown = (sample.length * (1f - held)).toInt().coerceIn(0, sample.length)
        // Matn tugagach (0.9 dan keyin) yana paydo bo'ladi - yumshoq
        val back = ease(ph(tt, 0.90f, 1f))
        val shownText = if (back > 0f) sample else sample.substring(0, shown)
        val tx = 20f * dp
        val ty = height / 2f - 20f * dp
        text.alpha = if (back > 0f) (255 * back).toInt() else 255
        val blink = if ((tt * 8f).toInt() % 2 == 0) "|" else ""
        c.drawText(shownText + blink, tx, ty, text)
        text.alpha = 255

        val bw = 60f * dp; val bh = 40f * dp
        val bx = width - 20f * dp - bw; val by = height - 20f * dp - bh
        val down = ph(tt, 0.18f, 0.24f) - ph(tt, 0.78f, 0.84f)
        glass.color = mix(glassOff, glassOn, down)
        rr(c, bx, by, bx + bw, by + bh, 10f * dp, glass)
        rr(c, bx, by, bx + bw, by + bh, 10f * dp, border)
        text.textAlign = Paint.Align.CENTER
        text.textSize = 15f * sp
        text.color = Ui.TEXT_PRIMARY
        c.drawText("⌫", bx + bw / 2f, by + bh / 2f + 5f * dp, text)

        val approach = ease(ph(tt, 0.04f, 0.18f))
        val fadeOut = 1f - ph(tt, 0.80f, 0.90f)
        drawFinger(
            c, bx + bw / 2f + lerp(36f * dp, 0f, approach), by + bh / 2f + lerp(30f * dp, 0f, approach),
            minOf(ph(tt, 0.04f, 0.12f), fadeOut), tt in 0.18f..0.80f, ph(tt, 0.18f, 0.40f)
        )
    }
}
