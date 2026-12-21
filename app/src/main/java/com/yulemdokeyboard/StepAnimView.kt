package com.yulemdokeyboard

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.sin

/**
 * Har bir Intro qadamida "nima qilish kerakligini" kichik tsiklik animatsiya bilan ko'rsatadi:
 *  - ENABLE: sozlamalardagi svitch barmoq bosganda silliq yoqiladi
 *  - SWITCH: klaviatura tanlagichi pastdan chiqadi, barmoq "Yulemdo" qatorini tanlaydi
 *  - TUTUQ: ʻ tugmasini bosib turganda ʼ (tutuq belgisi) chiqadi
 *  - CAPS: Shift tez ikki marta bosilsa CAPS LOCK yoqiladi
 *  - GLOBE: globusni bosib turganda til menyusi (2 tadan tugma, chegarada yuguruvchi nur) ochiladi
 *  - TIPS: TUTUQ, CAPS va GLOBE navbatma-navbat
 *
 * Barcha chizish funksiyalari vaqtni parametr sifatida oladi (umumiy holatni o'zgartirmaydi),
 * shuning uchun TIPS rejimida ham animatsiya sakramaydi.
 */
class StepAnimView @JvmOverloads constructor(
    context: Context,
    val mode: Mode
) : View(context, null) {

    enum class Mode { ENABLE, SWITCH, TUTUQ, CAPS, GLOBE, TIPS }

    private val dp = resources.displayMetrics.density
    private val sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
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
        duration = if (mode == Mode.TIPS) 9600 else if (mode == Mode.GLOBE) 4200 else 2800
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
            Mode.TUTUQ -> drawTutuq(canvas, t)
            Mode.CAPS -> drawCaps(canvas, t)
            Mode.GLOBE -> drawGlobe(canvas, t)
            Mode.TIPS -> when {
                t < 1f / 3f -> drawTutuq(canvas, t * 3f)
                t < 2f / 3f -> drawCaps(canvas, (t - 1f / 3f) * 3f)
                else -> drawGlobe(canvas, (t - 2f / 3f) * 3f)
            }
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
        val baseTop = height / 2f - rowH / 2f
        val items = listOf("Yulemdo Keyboard")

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

    // ===== 3) ʻ tugmasini bosib turib ʼ chiqarish =====
    private fun drawTutuq(c: Canvas, tt: Float) {
        val keySize = 56f * dp
        val kx = width / 2f - keySize / 2f
        val ky = height / 2f - keySize / 2f + 22f * dp
        val down = ph(tt, 0.22f, 0.27f) - ph(tt, 0.74f, 0.79f)

        glass.color = mix(glassOff, glassOn, down)
        rr(c, kx, ky, kx + keySize, ky + keySize, 12f * dp, glass)
        rr(c, kx, ky, kx + keySize, ky + keySize, 12f * dp, border)

        text.textAlign = Paint.Align.CENTER
        text.textSize = 24f * sp
        text.color = Ui.TEXT_PRIMARY
        c.drawText("\u02BB", kx + keySize / 2f, ky + keySize / 2f + 8f * dp, text)

        // Uzoq bosilganda tepada [ʻ | ʼ] oynasi chiqadi, ʼ urg'u rangida
        val grow = ease(ph(tt, 0.34f, 0.46f)) * (1f - ease(ph(tt, 0.76f, 0.84f)))
        if (grow > 0.01f) {
            val cell = 44f * dp
            val ph2 = 52f * dp
            val px = width / 2f - cell
            val py = ky - ph2 - 8f * dp - 6f * dp * (1f - grow)
            glass.color = Ui.withAlpha(Ui.BG, (230 * grow).toInt())
            rr(c, px, py, px + cell * 2, py + ph2, 14f * dp, glass)
            border.alpha = (255 * grow).toInt()
            rr(c, px, py, px + cell * 2, py + ph2, 14f * dp, border)
            border.alpha = 255
            fill.color = Ui.withAlpha(Ui.ACCENT, (255 * grow).toInt())
            rr(c, px + cell + 3f * dp, py + 3f * dp, px + cell * 2 - 3f * dp, py + ph2 - 3f * dp, 11f * dp, fill)
            text.textSize = 24f * sp
            text.color = Ui.withAlpha(Ui.TEXT_PRIMARY, (255 * grow).toInt())
            c.drawText("\u02BB", px + cell / 2f, py + ph2 / 2f + 8f * dp, text)
            text.color = Ui.withAlpha(Ui.BG, (255 * grow).toInt())
            c.drawText("\u02BC", px + cell * 1.5f, py + ph2 / 2f + 8f * dp, text)
        }

        val approach = ease(ph(tt, 0.05f, 0.22f))
        val fadeOut = 1f - ph(tt, 0.78f, 0.90f)
        drawFinger(
            c, width / 2f + lerp(40f * dp, 0f, approach), ky + keySize / 2f + lerp(36f * dp, 0f, approach),
            minOf(ph(tt, 0.05f, 0.14f), fadeOut), tt in 0.22f..0.78f, ph(tt, 0.22f, 0.45f)
        )
    }

    // ===== 4) Shift tez ikki marta bosilsa CAPS LOCK =====
    private fun drawCaps(c: Canvas, tt: Float) {
        val kw = 72f * dp
        val kh = 52f * dp
        val kx = width / 2f - kw / 2f
        val ky = height / 2f - kh / 2f + 6f * dp

        // Ikki marta bosiladi: 0.20..0.27 va 0.32..0.39; keyin CAPS yoqiladi, oxirida o'chadi
        val tap1 = ph(tt, 0.20f, 0.24f) - ph(tt, 0.25f, 0.29f)
        val tap2 = ph(tt, 0.32f, 0.36f) - ph(tt, 0.37f, 0.41f)
        val on = ease(ph(tt, 0.40f, 0.48f)) - ease(ph(tt, 0.90f, 0.98f))
        val down = maxOf(tap1, tap2).coerceIn(0f, 1f)

        glass.color = mix(mix(glassOff, glassOn, down), Ui.ACCENT, on)
        rr(c, kx, ky, kx + kw, ky + kh, 12f * dp, glass)
        rr(c, kx, ky, kx + kw, ky + kh, 12f * dp, border)

        // Shift strelkasi
        val cx = kx + kw / 2f
        val cy = ky + kh / 2f
        val arrow = Path().apply {
            moveTo(cx, cy - 11f * dp)
            lineTo(cx - 11f * dp, cy)
            lineTo(cx - 5f * dp, cy)
            lineTo(cx - 5f * dp, cy + 10f * dp)
            lineTo(cx + 5f * dp, cy + 10f * dp)
            lineTo(cx + 5f * dp, cy)
            lineTo(cx + 11f * dp, cy)
            close()
        }
        val iconCol = mix(Ui.TEXT_PRIMARY, Ui.BG, on)
        ring.color = iconCol
        ring.strokeWidth = 2f * dp
        c.drawPath(arrow, ring)
        if (on > 0.5f) {
            fill.color = Ui.withAlpha(iconCol, 255)
            c.drawPath(arrow, fill)
        }

        // "CAPS LOCK" yozuvi
        text.textAlign = Paint.Align.CENTER
        text.textSize = 12f * sp
        text.color = Ui.withAlpha(Ui.ACCENT, (255 * on.coerceIn(0f, 1f)).toInt())
        c.drawText("CAPS LOCK", width / 2f, ky + kh + 24f * dp, text)

        val approach = ease(ph(tt, 0.04f, 0.20f))
        val fadeOut = 1f - ph(tt, 0.60f, 0.72f)
        val pressing = tt in 0.20f..0.29f || tt in 0.32f..0.41f
        val pressT = if (tt < 0.30f) ph(tt, 0.20f, 0.29f) else ph(tt, 0.32f, 0.41f)
        drawFinger(
            c, cx + lerp(40f * dp, 0f, approach), cy + lerp(36f * dp, 0f, approach),
            minOf(ph(tt, 0.04f, 0.12f), fadeOut), pressing, pressT
        )
    }

    // ===== 5) Globusni bosib turish -> til menyusi (2 tadan tugma, chegarada yuguruvchi nur) =====
    private fun drawGlobe(c: Canvas, tt: Float) {
        // Globus tugmasi (pastda, chapda)
        val gs = 44f * dp
        val gx = 22f * dp
        val gy = height - gs - 14f * dp
        val gDown = ph(tt, 0.12f, 0.17f) - ph(tt, 0.32f, 0.37f)
        glass.color = mix(glassOff, glassOn, gDown)
        rr(c, gx, gy, gx + gs, gy + gs, 11f * dp, glass)
        rr(c, gx, gy, gx + gs, gy + gs, 11f * dp, border)
        ring.color = Ui.TEXT_PRIMARY
        ring.strokeWidth = 1.6f * dp
        val gcx = gx + gs / 2f
        val gcy = gy + gs / 2f
        c.drawCircle(gcx, gcy, 9f * dp, ring)
        c.drawLine(gcx - 9f * dp, gcy, gcx + 9f * dp, gcy, ring)
        c.drawOval(RectF(gcx - 4f * dp, gcy - 9f * dp, gcx + 4f * dp, gcy + 9f * dp), ring)
        ring.strokeWidth = 2f * dp

        // Panel tepadan tushadi, oxirida yig'iladi
        val appear = ease(ph(tt, 0.24f, 0.40f)) * (1f - ease(ph(tt, 0.90f, 1f)))
        val panelH = 100f * dp
        val sideM = 24f * dp
        val off = -(panelH + 6f * dp) * (1f - appear)
        val pl = sideM
        val pr = width - sideM
        if (appear > 0.01f) {
            val panel = RectF(pl, off, pr, off + panelH)
            fill.color = Ui.BG
            val radii = floatArrayOf(0f, 0f, 0f, 0f, 20f * dp, 20f * dp, 20f * dp, 20f * dp)
            val pp = Path().apply { addRoundRect(panel, radii, Path.Direction.CW) }
            c.drawPath(pp, fill)
            c.drawPath(pp, border)

            // 2x2 bir xil tugmalar
            val padIn = 12f * dp
            val gap = 8f * dp
            val chipW = (pr - pl - padIn * 2 - gap) / 2f
            val chipH = 34f * dp
            val names = listOf("\u00D6zbek\u00E7a  V3", "English", "\u0420\u0443\u0441\u0441\u043A\u0438\u0439", "Qaraqalpaqsha")
            val sel = ease(ph(tt, 0.74f, 0.80f)) * (1f - ease(ph(tt, 0.88f, 0.92f)))
            text.textAlign = Paint.Align.CENTER
            text.textSize = 11f * sp
            for (i in 0 until 4) {
                val col = i % 2
                val row = i / 2
                val x0 = pl + padIn + col * (chipW + gap)
                val y0 = off + padIn + row * (chipH + gap)
                val hi = i == 1
                glass.color = if (hi) mix(glassOff, Ui.ACCENT, sel) else glassOff
                rr(c, x0, y0, x0 + chipW, y0 + chipH, chipH / 2f, glass)
                border.strokeWidth = (if (i == 0) 2f else 1f) * dp
                rr(c, x0, y0, x0 + chipW, y0 + chipH, chipH / 2f, border)
                border.strokeWidth = 1f * dp
                text.color = if (hi) mix(Ui.TEXT_PRIMARY, Ui.BG, sel) else Ui.TEXT_PRIMARY
                c.drawText(names[i], x0 + chipW / 2f, y0 + chipH / 2f + 4f * dp, text)
            }

            // Chegarada yuguruvchi qizil-sariq nur (bir marta, sekin)
            val bt = ease(ph(tt, 0.30f, 0.78f))
            if (bt > 0f && bt < 1f) drawBorderSweep(c, pl, pr, off, off + panelH, bt)
        }

        // Barmoq 1: globusni bosib turadi
        val a1 = ease(ph(tt, 0.02f, 0.12f))
        val f1 = minOf(ph(tt, 0.02f, 0.10f), 1f - ph(tt, 0.34f, 0.40f))
        drawFinger(c, gcx + lerp(40f * dp, 0f, a1), gcy + lerp(34f * dp, 0f, a1), f1, tt in 0.12f..0.36f, ph(tt, 0.12f, 0.30f))

        // Barmoq 2: tilni tanlaydi
        val chipW = (pr - pl - 12f * dp * 2 - 8f * dp) / 2f
        val tx = pl + 12f * dp + (chipW + 8f * dp) + chipW / 2f
        val ty = 12f * dp + 17f * dp
        val a2 = ease(ph(tt, 0.60f, 0.74f))
        val f2 = minOf(ph(tt, 0.60f, 0.68f), 1f - ph(tt, 0.84f, 0.92f))
        drawFinger(c, lerp(tx + 50f * dp, tx, a2), lerp(ty + 50f * dp, ty, a2), f2, tt in 0.74f..0.86f, ph(tt, 0.74f, 0.86f))
    }

    private val sweepPath = Path()
    private val sweepSeg = Path()
    private val sweepPm = PathMeasure()
    private val sweepRect = RectF()
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }

    /** Panel chegarasi bo'ylab (chap -> pastki -> o'ng) o'tuvchi nur: dum qizil, bosh sariq. */
    private fun drawBorderSweep(c: Canvas, l: Float, r: Float, top: Float, bottom: Float, bt: Float) {
        val inset = 1.5f * dp
        val rad = 20f * dp - inset
        sweepPath.reset()
        sweepPath.moveTo(l + inset, top)
        sweepPath.lineTo(l + inset, bottom - inset - rad)
        sweepRect.set(l + inset, bottom - inset - 2 * rad, l + inset + 2 * rad, bottom - inset)
        sweepPath.arcTo(sweepRect, 180f, -90f)
        sweepPath.lineTo(r - inset - rad, bottom - inset)
        sweepRect.set(r - inset - 2 * rad, bottom - inset - 2 * rad, r - inset, bottom - inset)
        sweepPath.arcTo(sweepRect, 90f, -90f)
        sweepPath.lineTo(r - inset, top)
        sweepPm.setPath(sweepPath, false)
        val len = sweepPm.length
        if (len <= 0f) return
        val segLen = len * 0.62f
        val head = bt * (len + segLen)
        val tail = head - segLen
        val s0 = tail.coerceAtLeast(0f)
        val s1 = head.coerceAtMost(len)
        if (s1 <= s0) return
        val n = 28
        val step = (s1 - s0) / n
        val red = Color.parseColor("#FF3B30")
        val yellow = Color.parseColor("#FFC93C")
        for (i in 0 until n) {
            val a = s0 + step * i
            val b = a + step * 1.15f
            val u = (((a + b) / 2f) - tail) / segLen
            val alpha = Math.pow(u.coerceIn(0f, 1f).toDouble(), 1.4).toFloat()
            val col = mix(red, yellow, u)
            sweepSeg.rewind()
            sweepPm.getSegment(a, b.coerceAtMost(len), sweepSeg, true)
            sweepPaint.strokeWidth = 2.4f * dp
            sweepPaint.color = Ui.withAlpha(col, (alpha * 255).toInt())
            c.drawPath(sweepSeg, sweepPaint)
        }
    }
}
