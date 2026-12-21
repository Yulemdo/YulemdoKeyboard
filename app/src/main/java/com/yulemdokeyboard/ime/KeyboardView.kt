package com.yulemdokeyboard.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.PopupWindow
import android.widget.TextView
import android.util.TypedValue
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import com.yulemdokeyboard.model.KeyData
import com.yulemdokeyboard.model.KeyboardLayout
import com.yulemdokeyboard.model.SpecialCodes

/**
 * Ixcham, gradientli "glass" klaviatura.
 * - Balandligi qat'iy (dp) -> tugmalar ekranni to'ldirib yubormaydi.
 * - Maxsus tugmalar (shift, backspace, enter, globus, emoji) emoji emas, Canvas bilan chizilgan ikonkalar.
 * - Raqamlar harflar tepasida alohida qator; istalgan tugma bosib turilsa tinmasdan yoziladi.
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    // Sahifa (harf / belgi) almashganda harflar yumshoq paydo bo'ladi; tugmalar joyi va o'lchami o'zgarmaydi
    private var labelAlpha = 1f
    private val labelAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 160
        addUpdateListener { labelAlpha = it.animatedValue as Float; invalidate() }
        // Animatsiya tugasa yoki bekor bo'lsa harflar har doim to'liq ko'rinadi
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) { labelAlpha = 1f; invalidate() }
            override fun onAnimationCancel(a: android.animation.Animator) { labelAlpha = 1f; invalidate() }
        })
    }
    // Uzoq vaqt ishlatilmaganda animator to'xtab qolsa ham harflar yo'qolib qolmasligi uchun zaxira
    private val labelReset = Runnable { labelAnim.cancel(); labelAlpha = 1f; invalidate() }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            removeCallbacks(labelReset)
            labelAnim.cancel()
            labelAlpha = 1f
            invalidate()
        }
    }

    var layoutModel: KeyboardLayout? = null
        set(value) {
            val hadModel = field != null
            field = value
            if (hadModel && width > 0) {
                labelAnim.cancel()
                labelAlpha = 0.2f
                labelAnim.start()
                removeCallbacks(labelReset)
                postDelayed(labelReset, 400L)
            }
            requestLayout()
            computeRects()
            invalidate()
        }

    var onKeyPressed: ((KeyData) -> Unit)? = null

    /** true - tugma bosib turilgani uchun takror yozilmoqda (xizmat og'ir ishlarni o'tkazib yuboradi). */
    @Volatile var repeating = false
        private set
    var shiftOn = false
    var capsLock = false
    var highlightCode: String? = null   // tanlangan tab (emoji paneli) uchun olovrang ajratish
    var spaceLabel = ""                 // space tugmasi ustidagi til nomi
    // Uzoq bosilganda yoziladigan muqobil belgilar (masalan rus tilida "е" -> "ё", "ь" -> "ъ").
    // Bunday tugmalar raqam ishorasini olmaydi, raqamlar qolgan harflarga bittadan suriladi.
    var altKeys: Map<String, String> = emptyMap()
    var spaceBadge = ""                 // til nomi yonidagi belgi (masalan V3)
    // EditorInfo.IME_ACTION_* qiymati: Enter tugmasi ikonkasi shu amalga mos chiziladi (qidiruv, yuborish, tayyor ...)
    var enterAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED
        set(value) { field = value; invalidate() }

    private val dp = resources.displayMetrics.density
    private val sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)

    // ===== O'lchamlar (dp) =====
    // Gorizontal rejimda ekran past bo'ladi - tugmalar past qilinadi
    // Ekran aylanganda klaviatura qayta yaratilmaydi - o'lchamlar har safar joriy yo'nalishdan olinadi (silliq o'tish)
    private val landscape: Boolean get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val rowHeightPx: Float get() = (if (landscape) 31f else 43f) * dp
    private val rowGapPx: Float get() = (if (landscape) 4f else 10f) * dp
    private val colGapPx = 5.5f * dp
    // Klaviatura balandligi doim 5 qatorga teng (harflar/belgilar almashganda sakramasligi uchun)
    private val fixedRows = 5
    // Gorizontal rejimda klaviatura juda cho'zilib ketmasligi uchun kengligi cheklanadi va markazlanadi
    private var sidePad = 5f * dp
    private val vertPad: Float get() = (if (landscape) 4f else 6f) * dp
    private val corner = 7f * dp

    // ===== Ranglar =====
    // Mavzuga qarab (oq / qora) o'zgaradigan ranglar - refreshTheme() to'ldiradi
    private var iconColor = Color.WHITE
    private var keyFillColor = 0
    private var specialFillColor = 0
    private var pressedFillColor = 0
    private var keyBorderColor = 0
    private var accentColor = Color.WHITE      // urg'u = oq (tunda) / qora (kunduzi)
    private var onAccentColor = Color.BLACK    // urg'u ustidagi belgi rangi

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * dp
    }
    private val insetPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * dp
        color = Color.parseColor("#40FFFFFF")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5F5F5")
        textAlign = Paint.Align.CENTER
        textSize = 21f * sp
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#80FFFFFF")
        textAlign = Paint.Align.RIGHT
        textSize = 9f * sp
    }
    private val iconStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * dp
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = iconColor
    }
    private val iconFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = iconColor
    }

    // 0..1 oraliqdagi vertikal gradientlar (har tugma uchun matrix bilan kattalashtiriladi)
    private val normalShader = LinearGradient(
        0f, 0f, 0f, 1f,
        intArrayOf(Color.parseColor("#3DFFFFFF"), Color.parseColor("#14FFFFFF")),
        null, Shader.TileMode.CLAMP
    )
    private val specialShader = LinearGradient(
        0f, 0f, 0f, 1f,
        intArrayOf(Color.parseColor("#26FFFFFF"), Color.parseColor("#0AFFFFFF")),
        null, Shader.TileMode.CLAMP
    )
    private val pressedShader = LinearGradient(
        0f, 0f, 0f, 1f,
        intArrayOf(Color.parseColor("#66FFFFFF"), Color.parseColor("#33FFFFFF")),
        null, Shader.TileMode.CLAMP
    )
    private val shaderMatrix = Matrix()

    private val keyRects = LinkedHashMap<KeyData, RectF>()
    private val hints = HashMap<KeyData, String>()
    private var pressedKey: KeyData? = null
    private var downTime = 0L

    // Tugma qo'yib yuborilganda bosilgan rang birdan emas, yumshoq so'nadi
    private var releasedKey: KeyData? = null
    private var releaseProgress = 1f
    private val releaseAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 160
        addUpdateListener { releaseProgress = it.animatedValue as Float; invalidate() }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) { releasedKey = null }
        })
    }

    private fun startRelease(old: KeyData?) {
        if (old == null) return
        releasedKey = old
        releaseProgress = 0f
        releaseAnim.cancel()
        releaseAnim.start()
    }

    /** Telefon temasi: yorug' rejimda oq, qorong'i rejimda qora oddiy klaviatura. */
    fun refreshTheme() {
        val night = isNight(context)
        setBackgroundColor(backgroundColorFor(context))
        if (night) {
            keyFillColor = Color.parseColor("#3A3A3C")
            specialFillColor = Color.parseColor("#19191A")
            pressedFillColor = Color.parseColor("#5A5A5E")
            keyBorderColor = 0
            textPaint.color = Color.parseColor("#FFFFFF")
            hintPaint.color = Color.parseColor("#9A9AA0")
            iconColor = Color.parseColor("#FFFFFF")
            spacePaint.color = Color.parseColor("#C9C9CE")
            accentColor = Color.WHITE
            onAccentColor = Color.BLACK
        } else {
            keyFillColor = Color.WHITE
            specialFillColor = Color.parseColor("#CDCFD6")
            pressedFillColor = Color.parseColor("#BFC2CA")
            keyBorderColor = 0
            textPaint.color = Color.parseColor("#000000")
            hintPaint.color = Color.parseColor("#7A7A80")
            iconColor = Color.parseColor("#000000")
            spacePaint.color = Color.parseColor("#55555B")
            accentColor = Color.BLACK
            onAccentColor = Color.WHITE
        }
        iconStroke.color = iconColor
        iconFill.color = iconColor
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        onOrientationChanged()
    }

    /** Ekran gorizontal/vertikal almashganda: tugma o'lchamlari qayta hisoblanadi. */
    fun onOrientationChanged() {
        hidePreview()
        refreshTheme()
        keyRects.clear()
        hints.clear()
        requestLayout()
        invalidate()
    }

    companion object {
        /**
         * Klaviatura endi tizim tun/kun rejimiga emas, ilovadagi quyosh/oy tugmasiga qarab o'zgaradi:
         * ilovada rejim almashtirilsa, klaviatura ham oq/qora bo'lib keyingi ochilishda (yoki darhol,
         * agar ochiq bo'lsa) mos ravishda yangilanadi.
         */
        fun isNight(ctx: Context): Boolean = com.yulemdokeyboard.Ui.isNightPref(ctx)

        fun backgroundColorFor(ctx: Context): Int =
            if (isNight(ctx)) Color.parseColor("#0B0B0C") else Color.parseColor("#E6E7EB")

        /** Klaviatura tepasidagi panel (emoji, nusxalar, sozlamalar) foni. */
        fun toolbarColorFor(ctx: Context): Int =
            if (isNight(ctx)) Color.parseColor("#151517") else Color.parseColor("#E6E7EB")

        /** Panel ikonkalarining dumaloq foni. */
        fun circleColorFor(ctx: Context): Int =
            if (isNight(ctx)) Color.parseColor("#2C2C2F") else Color.parseColor("#D5D7DD")
    }

    // ===== Qat'iy balandlik =====
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), desiredHeight(fixedRows))
    }

    fun desiredHeight(rows: Int): Int =
        (vertPad * 2 + rowHeightPx * rows + rowGapPx * (rows - 1)).toInt()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeRects()
    }

    private fun computeRects() {
        keyRects.clear()
        hints.clear()
        val model = layoutModel ?: return
        if (width == 0) return
        sidePad = if (landscape) maxOf(5f * dp, (width - 640f * dp) / 2f) else 5f * dp

        val byRow = model.keys.groupBy { it.row }
        val rowOrder = byRow.keys.sorted()
        val rowsUsed = rowOrder.count { r -> (byRow[r]?.sumOf { it.width.toDouble() } ?: 0.0) > 0.0 }.coerceAtLeast(1)
        val totalH = if (height > 0) height.toFloat() else desiredHeight(fixedRows).toFloat()
        val rowH = ((totalH - vertPad * 2 - rowGapPx * (rowsUsed - 1)) / rowsUsed).coerceAtLeast(10f * dp)
        val availableFull = { n: Int -> width - sidePad * 2 - colGapPx * (n - 1).coerceAtLeast(0) }
        // Kam tugmali qatorlarda tugmalar ulkan bo'lib ketmasligi uchun kenglik chegarasi (oddiy 10 tugmali qator kengligi)
        val maxUnit = availableFull(10) / 10f * 1.15f

        // Faqat oddiy harflardan iborat qatorlar uchun yagona (eng tor) tugma kengligi -> qator markazlanadi
        var letterUnit = Float.MAX_VALUE
        for ((_, ks) in byRow) {
            if (ks.none { it.isSpecial }) {
                val units = ks.sumOf { it.width.toDouble() }.toFloat()
                letterUnit = minOf(letterUnit, availableFull(ks.size) / units)
            }
        }

        var ri = 0   // faqat tugmasi bor qatorlar ketma-ket joylashadi
        for (r in rowOrder) {
            val rowKeys = byRow[r]?.sortedBy { it.col } ?: continue
            val units = rowKeys.sumOf { it.width.toDouble() }.toFloat()
            if (units <= 0f) continue
            val isLetterRow = rowKeys.none { it.isSpecial }
            val unit = minOf(
                if (isLetterRow && letterUnit != Float.MAX_VALUE) letterUnit else availableFull(rowKeys.size) / units,
                maxUnit
            )

            val rowW = unit * units + colGapPx * (rowKeys.size - 1)
            var x = (width - rowW) / 2f
            val y = vertPad + ri * (rowH + rowGapPx)
            ri++

            rowKeys.forEachIndexed { i, k ->
                val w = unit * k.width
                keyRects[k] = RectF(x, y, x + w, y + rowH)
                x += w + colGapPx
                // Muqobil belgi (ё, ъ) yoki 1-qatordagi birinchi 10 ta harfga raqam ishorasi
                if (!k.isSpecial && altKeys[k.code] != null) {
                    hints[k] = altKeys[k.code]!!
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (keyRects.isEmpty()) computeRects()
        for ((key, rect) in keyRects) drawGlassKey(canvas, key, rect)
    }

    private fun drawGlassKey(canvas: Canvas, key: KeyData, rect: RectF) {
        val isShiftActive = (key.code == SpecialCodes.SHIFT && shiftOn) || (highlightCode != null && key.code == highlightCode)
        val isPressed = key == pressedKey

        // Sodda, tekis (gradientsiz) tugma
        fillPaint.shader = null
        val baseFill = if (key.isSpecial) specialFillColor else keyFillColor
        fillPaint.color = when {
            isShiftActive -> accentColor
            isPressed -> pressedFillColor
            key == releasedKey -> argbEval
                .evaluate(releaseProgress, pressedFillColor, baseFill) as Int
            else -> baseFill
        }
        canvas.drawRoundRect(rect, corner, corner, fillPaint)
        if (!isShiftActive && Color.alpha(keyBorderColor) > 0) {
            borderPaint.color = keyBorderColor
            canvas.drawRoundRect(rect, corner, corner, borderPaint)
        }

        val cx = rect.centerX()
        val cy = rect.centerY()
        if (key.code == SpecialCodes.SPACE) {
            drawSpaceLabel(canvas, rect)
            return
        }
        when (iconType(key)) {
            Icon.SHIFT -> drawShift(canvas, cx, cy, isShiftActive, capsLock)
            Icon.BACKSPACE -> drawBackspace(canvas, cx, cy)
            Icon.ENTER -> drawEnter(canvas, cx, cy)
            Icon.GLOBE -> drawGlobe(canvas, cx, cy)
            Icon.EMOJI -> drawSmile(canvas, cx, cy)
            Icon.NONE -> {
                val label = displayLabel(key)
                if (label.isNotEmpty()) {
                    val ty = cy - (textPaint.descent() + textPaint.ascent()) / 2
                    textPaint.textSize = when {
                        key.code.startsWith("\u0001CAT") -> 20f * sp
                        key.isSpecial -> 14f * sp
                        else -> 21f * sp
                    }
                    val fade = !key.isSpecial && labelAlpha < 1f && labelAnim.isStarted
                    if (fade) textPaint.alpha = (255 * labelAlpha).toInt()
                    canvas.drawText(label, cx, ty, textPaint)
                    if (fade) textPaint.alpha = 255
                }
                hints[key]?.let { raw ->
                    val it = if (shiftOn) raw.uppercase() else raw
                    if (key.code == "\u02BB") {
                        hintPaint.textAlign = Paint.Align.CENTER
                        canvas.drawText(it, rect.centerX(), rect.bottom - 7f * dp, hintPaint)
                    } else {
                        hintPaint.textAlign = Paint.Align.RIGHT
                        canvas.drawText(it, rect.right - 5f * dp, rect.top + 12f * dp, hintPaint)
                    }
                }
            }
        }
    }

    // ===== Space ustidagi til nomi =====
    private val spacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        letterSpacing = 0f
        typeface = android.graphics.Typeface.DEFAULT
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        letterSpacing = 0.05f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    init { refreshTheme() }

    private fun drawSpaceLabel(c: Canvas, rect: RectF) {
        if (spaceLabel.isEmpty()) return
        val label = spaceLabel.lowercase().replaceFirstChar { it.uppercase() }
        val gap = 7f * dp
        val maxW = rect.width() - 14f * dp
        var size = 13f * sp
        var labelW: Float
        var badgeW: Float
        var total: Float
        do {
            spacePaint.textSize = size
            badgePaint.textSize = size * 0.9f
            labelW = spacePaint.measureText(label)
            badgeW = if (spaceBadge.isNotEmpty()) badgePaint.measureText(spaceBadge) else 0f
            total = labelW + if (badgeW > 0f) gap + badgeW else 0f
            size -= 0.5f * sp
        } while (total > maxW && size > 7f * sp)

        var x = rect.centerX() - total / 2f
        val ty = rect.centerY() - (spacePaint.descent() + spacePaint.ascent()) / 2f
        c.drawText(label, x, ty, spacePaint)
        if (badgeW > 0f) {
            x += labelW + gap
            badgePaint.shader = null
            badgePaint.color = textPaint.color
            val by = rect.centerY() - (badgePaint.descent() + badgePaint.ascent()) / 2f
            c.drawText(spaceBadge, x, by, badgePaint)
        }
    }

    // ===== Ikonkalar =====
    private enum class Icon { NONE, SHIFT, BACKSPACE, ENTER, GLOBE, EMOJI }

    private fun iconType(key: KeyData): Icon = when (key.code) {
        SpecialCodes.SHIFT -> Icon.SHIFT
        SpecialCodes.BACKSPACE -> Icon.BACKSPACE
        SpecialCodes.ENTER -> Icon.ENTER
        SpecialCodes.LANG_SWITCH -> Icon.GLOBE
        SpecialCodes.EMOJI, "🙂" -> Icon.EMOJI
        else -> Icon.NONE
    }

    private fun drawShift(c: Canvas, cx: Float, cy: Float, active: Boolean, caps: Boolean = false) {
        val s = 9f * dp
        val p = Path().apply {
            moveTo(cx, cy - s)
            lineTo(cx + s, cy + 0.1f * s)
            lineTo(cx + s * 0.45f, cy + 0.1f * s)
            lineTo(cx + s * 0.45f, cy + s)
            lineTo(cx - s * 0.45f, cy + s)
            lineTo(cx - s * 0.45f, cy + 0.1f * s)
            lineTo(cx - s, cy + 0.1f * s)
            close()
        }
        if (active) c.drawPath(p, iconFill.apply { color = onAccentColor })
        else {
            iconFill.color = iconColor
            c.drawPath(p, iconStroke)
        }
        if (caps) {
            // Caps lock: o'q tagida chiziq
            c.drawRoundRect(
                RectF(cx - s * 0.45f, cy + s + 2.5f * dp, cx + s * 0.45f, cy + s + 4.5f * dp),
                dp, dp, iconFill
            )
        }
        iconFill.color = iconColor
    }

    private fun drawBackspace(c: Canvas, cx: Float, cy: Float) {
        val w = 11f * dp
        val h = 8f * dp
        val p = Path().apply {
            moveTo(cx - w, cy)
            lineTo(cx - w * 0.45f, cy - h)
            lineTo(cx + w, cy - h)
            lineTo(cx + w, cy + h)
            lineTo(cx - w * 0.45f, cy + h)
            close()
        }
        c.drawPath(p, iconStroke)
        val x = 3.5f * dp
        val mx = cx + 2f * dp
        c.drawLine(mx - x, cy - x, mx + x, cy + x, iconStroke)
        c.drawLine(mx - x, cy + x, mx + x, cy - x, iconStroke)
    }

    private fun drawEnter(c: Canvas, cx: Float, cy: Float) {
        when (enterAction) {
            EditorInfo.IME_ACTION_SEARCH -> drawEnterSearch(c, cx, cy)
            EditorInfo.IME_ACTION_DONE -> drawEnterDone(c, cx, cy)
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_NEXT -> drawEnterArrow(c, cx, cy)
            else -> drawEnterReturn(c, cx, cy)
        }
    }

    /** Odatdagi "qator tashlash" ikonkasi (yangi qator / aniq amal yo'q maydonlar uchun). */
    private fun drawEnterReturn(c: Canvas, cx: Float, cy: Float) {
        val w = 9f * dp
        val h = 6f * dp
        val p = Path().apply {
            moveTo(cx + w, cy - h)
            lineTo(cx + w, cy + h * 0.4f)
            lineTo(cx - w, cy + h * 0.4f)
        }
        c.drawPath(p, iconStroke)
        val a = 4.5f * dp
        val head = Path().apply {
            moveTo(cx - w + a, cy + h * 0.4f - a)
            lineTo(cx - w, cy + h * 0.4f)
            lineTo(cx - w + a, cy + h * 0.4f + a)
        }
        c.drawPath(head, iconStroke)
    }

    /** Qidiruv maydoni (IME_ACTION_SEARCH) uchun lupa ikonkasi. */
    private fun drawEnterSearch(c: Canvas, cx: Float, cy: Float) {
        val r = 6f * dp
        val ox = cx - 1.5f * dp
        val oy = cy - 1.5f * dp
        c.drawCircle(ox, oy, r, iconStroke)
        val a = r * 0.72f
        c.drawLine(ox + a, oy + a, cx + 6.5f * dp, cy + 6.5f * dp, iconStroke)
    }

    /** "Tayyor" (IME_ACTION_DONE) uchun belgi (check) ikonkasi. */
    private fun drawEnterDone(c: Canvas, cx: Float, cy: Float) {
        c.drawLine(cx - 7.5f * dp, cy, cx - 2f * dp, cy + 5.5f * dp, iconStroke)
        c.drawLine(cx - 2f * dp, cy + 5.5f * dp, cx + 7.5f * dp, cy - 6f * dp, iconStroke)
    }

    /** "O'tish / Yuborish / Keyingisi" (GO, SEND, NEXT) uchun o'ngga qaragan o'q. */
    private fun drawEnterArrow(c: Canvas, cx: Float, cy: Float) {
        val w = 8.5f * dp
        c.drawLine(cx - w, cy, cx + w, cy, iconStroke)
        val a = 5f * dp
        c.drawLine(cx + w - a, cy - a, cx + w, cy, iconStroke)
        c.drawLine(cx + w - a, cy + a, cx + w, cy, iconStroke)
    }

    private fun drawGlobe(c: Canvas, cx: Float, cy: Float) {
        val r = 9f * dp
        c.drawCircle(cx, cy, r, iconStroke)
        c.drawLine(cx - r, cy, cx + r, cy, iconStroke)
        c.drawOval(RectF(cx - r * 0.45f, cy - r, cx + r * 0.45f, cy + r), iconStroke)
        // yuqori va pastki parallellar
        val dy = r * 0.5f
        val dx = kotlin.math.sqrt((r * r - dy * dy).toDouble()).toFloat()
        c.drawLine(cx - dx, cy - dy, cx + dx, cy - dy, iconStroke)
        c.drawLine(cx - dx, cy + dy, cx + dx, cy + dy, iconStroke)
    }

    private fun drawSmile(c: Canvas, cx: Float, cy: Float) {
        val r = 9f * dp
        c.drawCircle(cx, cy, r, iconStroke)
        c.drawCircle(cx - r * 0.35f, cy - r * 0.2f, 1.3f * dp, iconFill)
        c.drawCircle(cx + r * 0.35f, cy - r * 0.2f, 1.3f * dp, iconFill)
        val arc = RectF(cx - r * 0.55f, cy - r * 0.35f, cx + r * 0.55f, cy + r * 0.55f)
        c.drawArc(arc, 20f, 140f, false, iconStroke)
    }

    private fun displayLabel(key: KeyData): String {
        if (key.code == SpecialCodes.SPACE) return ""
        if (key.isSpecial) {
            return when (key.code) {
                SpecialCodes.SYMBOLS -> "123"
                SpecialCodes.LETTERS -> "ABC"
                else -> key.label
            }
        }
        return if (shiftOn) key.label.uppercase() else key.label
    }

    // ===== Bosilgan harf ustida kichik pop-up (preview) =====
    private val previewW = (54f * dp).toInt()
    private val previewH = (64f * dp).toInt()
    private val argbEval = android.animation.ArgbEvaluator()
    private val previewHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var previewKey: KeyData? = null
    // Globus uzoq bosilganda ochiladigan til menyusi uchun: barmoq ko'tarilmasdan surib tanlash
    var langMenuMove: ((Float, Float) -> Unit)? = null
    var langMenuRelease: ((Float, Float) -> Unit)? = null
    private var langMenuActive = false
    /** Til menyusini ochgan barmoq hali globusni bosib turibdimi. */
    fun isLangMenuHeld() = langMenuActive
    fun keyRectFor(code: String): RectF? = keyRects.entries.firstOrNull { it.key.code == code }?.value

    private var longPressConsumed = false   // uzoq bosishda raqam yozilib bo'lsa, qo'yib yuborganda qayta yozilmaydi

    // Uzoq bosilganda (380ms) pop-up raqamga almashadi - nima yozilishini oldindan ko'rsatadi
    private val hintPreviewRunnable = Runnable {
        val k = previewKey ?: return@Runnable
        val h0 = hints[k] ?: return@Runnable
        val h = if (shiftOn) h0.uppercase() else h0     // shift yoqilgan bo'lsa (masalan, rus Ё, Ъ) katta harf
        if (pressedKey != k) return@Runnable
        // Samsung kabi pop-up: [harf | raqam], raqam olov rangda ajralib turadi. Raqam darhol yoziladi
        showHintPopup(k, h)
        longPressConsumed = true
        com.yulemdokeyboard.Haptics.tick(context, long = true)
        onKeyPressed?.invoke(KeyData(label = h, code = h, row = k.row, col = k.col))
    }

    /**
     * Bubble'lar IME oynasining o'zida (frame ichida) chiziladi - PopupWindow koordinata muammolari
     * (gorizontal rejimda noto'g'ri joyda chiqishi) bo'lmaydi. Vertikal va gorizontalda bir xil ishlaydi.
     */
    var previewHost: android.widget.FrameLayout? = null
    private var previewView: TextView? = null
    private var hintBox: android.widget.LinearLayout? = null

    /** [x, y, h] - bubble frame ichidagi joyi; tugmaning tepasida, joy yetmasa balandligi kamayadi. */
    private fun placeInHost(host: android.widget.FrameLayout, rect: RectF, w: Int, hWanted: Int): IntArray {
        val a = IntArray(2); getLocationOnScreen(a)
        val b = IntArray(2); host.getLocationOnScreen(b)
        val ox = a[0] - b[0]; val oy = a[1] - b[1]
        val gap = (3f * dp).toInt(); val margin = (2f * dp).toInt()
        val keyTop = oy + rect.top.toInt()
        val room = keyTop - gap - margin
        val h = minOf(hWanted, maxOf(room, (36f * dp).toInt()))
        val y = (keyTop - gap - h).coerceAtLeast(margin)
        val x = (ox + rect.centerX() - w / 2f).toInt()
            .coerceIn(margin, maxOf(margin, host.width - w - margin))
        return intArrayOf(x, y, h)
    }

    private fun putInHost(host: android.widget.FrameLayout, v: View, x: Int, y: Int, w: Int, h: Int) {
        // Joy translation bilan beriladi: har tugmada butun klaviatura oynasi qayta o'lchanmaydi (qotishning sababi shu edi)
        val lp = v.layoutParams as? android.widget.FrameLayout.LayoutParams
        if (lp == null || v.parent == null) {
            val n = android.widget.FrameLayout.LayoutParams(w, h)
            n.gravity = Gravity.TOP or Gravity.START
            if (v.parent == null) host.addView(v, n) else v.layoutParams = n
        } else if (lp.width != w || lp.height != h || lp.leftMargin != 0 || lp.topMargin != 0) {
            lp.width = w; lp.height = h; lp.leftMargin = 0; lp.topMargin = 0
            lp.gravity = Gravity.TOP or Gravity.START
            v.layoutParams = lp
        }
        v.translationX = x.toFloat()
        v.translationY = y.toFloat()
    }

    private fun dismissHint() {
        hintBox?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        hintBox = null
    }

    private fun showHintPopup(key: KeyData, number: String) {
        val rect = keyRects[key] ?: return
        val host = previewHost ?: return
        try {
            previewView?.visibility = View.GONE
            dismissHint()
            val night = isNight(context)
            val pad = (4f * dp).toInt()
            val cellW = (50f * dp).toInt()
            val box = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                setPadding(pad, pad, pad, pad)
                background = com.yulemdokeyboard.Ui.glassPopup(night, 16f * dp, dp)
                elevation = 8f * dp
            }
            val w = cellW * 2 + pad * 2
            val pos = placeInHost(host, rect, w, (58f * dp).toInt() + pad * 2)
            val cellH = pos[2] - pad * 2
            val small = cellH < (50f * dp)
            fun cell(t: String, highlighted: Boolean) = TextView(context).apply {
                text = t
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (small) 20f else 26f)
                if (highlighted) {
                    setTextColor(onAccentColor)
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    background = GradientDrawable().apply { setColor(accentColor); cornerRadius = 12f * dp }
                } else setTextColor(textPaint.color)
            }
            val letter = if (shiftOn) key.label.uppercase() else key.label
            box.addView(cell(letter, false), android.widget.LinearLayout.LayoutParams(cellW, cellH))
            box.addView(cell(number, true), android.widget.LinearLayout.LayoutParams(cellW, cellH))
            hintBox = box
            putInHost(host, box, pos[0], pos[1], w, pos[2])
            box.pivotX = w / 2f
            box.pivotY = pos[2].toFloat()
            box.alpha = 0f; box.scaleX = 0.85f; box.scaleY = 0.85f
            box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(110)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        } catch (e: Exception) {
            // bubble chiqmasa ham raqam yoziladi
        }
    }

    // Globus tugmasi bosib turilsa - tillar ro'yxati ochiladi
    private val langLongRunnable = Runnable {
        val k = pressedKey ?: return@Runnable
        if (k.code != SpecialCodes.LANG_SWITCH) return@Runnable
        longPressConsumed = true
        langMenuActive = true
        com.yulemdokeyboard.Haptics.tick(context, long = true)
        onKeyPressed?.invoke(KeyData("", SpecialCodes.LANG_PICKER, k.row, k.col, isSpecial = true))
    }

    private fun showPreview(key: KeyData?) {
        dismissHint()
        previewHandler.removeCallbacks(hintPreviewRunnable)
        previewHandler.removeCallbacks(langLongRunnable)
        previewKey = key
        if (key == null || key.isSpecial || key.label.isEmpty()) {
            hidePreview()   // diqqat: bu langLongRunnable ni ham o'chiradi, shuning uchun uni shundan KEYIN qo'yamiz
            if (key?.code == SpecialCodes.LANG_SWITCH) previewHandler.postDelayed(langLongRunnable, 400L)
            return
        }
        val rect = keyRects[key] ?: return
        val host = previewHost ?: return
        val label = if (shiftOn) key.label.uppercase() else key.label
        try {
            val tv = previewView ?: TextView(context).apply {
                gravity = Gravity.CENTER
                background = com.yulemdokeyboard.Ui.glassPopup(isNight(context), 14f * dp, dp)
                elevation = 6f * dp
                previewView = this
            }
            val pos = placeInHost(host, rect, previewW, previewH)
            tv.text = label
            tv.setTextColor(textPaint.color)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (pos[2] < (52f * dp)) 22f else 28f)
            tv.visibility = View.VISIBLE
            putInHost(host, tv, pos[0], pos[1], previewW, pos[2])
            if (hints[key] != null) previewHandler.postDelayed(hintPreviewRunnable, 350L)
        } catch (e: Exception) {
            // bubble ko'rsatib bo'lmasa, klaviatura ishlashda davom etadi
        }
    }

    private fun hidePreview() {
        previewHandler.removeCallbacks(hintPreviewRunnable)
        previewHandler.removeCallbacks(langLongRunnable)
        previewKey = null
        dismissHint()
        previewView?.visibility = View.GONE
    }

    // ===== Touch =====
    private val repeatHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var repeatCount = 0
    private var backspaceHeld = false

    // Backspace bosib turilsa: 0.4s dan keyin ketma-ket o'chiradi, keyin tezlashadi
    private val repeatRunnable = object : Runnable {
        override fun run() {
            val k = pressedKey ?: return
            if (!backspaceHeld || k.code != SpecialCodes.BACKSPACE) return
            onKeyPressed?.invoke(k)
            repeatCount++
            repeatHandler.postDelayed(this, when { repeatCount > 30 -> 18L; repeatCount > 12 -> 26L; else -> 40L })
        }
    }

    private fun stopRepeat() {
        repeatHandler.removeCallbacks(repeatRunnable)
        repeatHandler.removeCallbacks(charRepeatRunnable)
        backspaceHeld = false
        repeatCount = 0
    }

    // Har qanday harf / raqam / belgi / space bosib turilsa - kompyuterdagidek tinmasdan yoziladi.
    // (Muqobil belgisi bor tugmalar - ё, ъ, ʼ - bundan mustasno: ularda uzoq bosish muqobilni yozadi.)
    private fun repeatsOnHold(k: KeyData): Boolean {
        if (hints[k] != null) return false
        if (k.isSpecial) return k.code == SpecialCodes.SPACE
        return k.label.isNotEmpty()
    }

    private val charRepeatRunnable = object : Runnable {
        override fun run() {
            val k = pressedKey ?: return
            if (!repeatsOnHold(k) || langMenuActive) return
            longPressConsumed = true            // qo'yib yuborganda yana bir marta yozilmasin
            hidePreview()
            repeating = true
            try { onKeyPressed?.invoke(k) } finally { repeating = false }
            repeatCount++
            val base = when { repeatCount > 30 -> 20L; repeatCount > 10 -> 30L; else -> 45L }
            // Space'da har takrorda matn maydoniga bir nechta so'rov ketadi: oraliqni kattaroq qilamiz (qotmasin)
            repeatHandler.postDelayed(this, if (k.code == SpecialCodes.SPACE) maxOf(base, 70L) else base)
        }
    }

    override fun onDetachedFromWindow() {
        releaseAnim.cancel()
        removeCallbacks(labelReset)
        labelAnim.cancel()
        labelAlpha = 1f
        stopRepeat()
        hidePreview()
        previewView?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        super.onDetachedFromWindow()
    }

    // Ko'p barmoqli (rollover) kiritish: ikkinchi barmoq birinchisi ko'tarilmasdan bosilsa, birinchi tugma
    // darhol yoziladi va kuzatuv yangi barmoqqa o'tadi -> juda tez yozganda harf tushib qolmaydi.
    private var activePointerId = -1

    private fun beginPress(x: Float, y: Float, time: Long) {
        langMenuActive = false
        val key = findKeyAt(x, y)
        downTime = time
        stopRepeat()
        longPressConsumed = false
        pressedKey = key
        if (key != null) com.yulemdokeyboard.Haptics.tick(context)
        showPreview(key)
        if (key?.code == SpecialCodes.BACKSPACE) {
            backspaceHeld = true
            onKeyPressed?.invoke(key)
            repeatHandler.postDelayed(repeatRunnable, 330L)
        } else if (key != null && repeatsOnHold(key)) {
            repeatCount = 0
            repeatHandler.postDelayed(charRepeatRunnable, 400L)
        }
        invalidate()
    }

    /** Faol barmoq ko'tarilganda (yoki uni yangi barmoq almashtirganda) tugmani yozadi va holatni tozalaydi. */
    private fun endPress(x: Float, y: Float, rawX: Float, rawY: Float) {
        if (langMenuActive) {
            langMenuActive = false
            longPressConsumed = false
            stopRepeat()
            startRelease(pressedKey)
            pressedKey = null
            hidePreview()
            invalidate()
            langMenuRelease?.invoke(rawX, rawY)
            return
        }
        val key = findKeyAt(x, y)
        val wasBackspace = backspaceHeld
        val consumed = longPressConsumed
        longPressConsumed = false
        stopRepeat()
        startRelease(pressedKey)
        pressedKey = null
        hidePreview()
        invalidate()
        if (key != null && !wasBackspace && !consumed) {
            onKeyPressed?.invoke(key)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                beginPress(event.x, event.y, event.eventTime)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (langMenuActive) return true   // til menyusi ochiq: qo'shimcha barmoqlar hisobga olinmaydi
                val ni = event.actionIndex
                val ai = event.findPointerIndex(activePointerId)
                if (activePointerId != -1 && ai >= 0) {
                    // Oldingi tugma hali ko'tarilmagan bo'lsa ham, endi yoziladi (tez yozishda tushib qolmasligi uchun)
                    endPress(event.getX(ai), event.getY(ai), event.rawX, event.rawY)
                }
                activePointerId = event.getPointerId(ni)
                beginPress(event.getX(ni), event.getY(ni), event.eventTime)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == -1) return true
                val pi = event.findPointerIndex(activePointerId)
                if (pi < 0) return true
                if (langMenuActive) { langMenuMove?.invoke(event.rawX, event.rawY); return true }
                var key = findKeyAt(event.getX(pi), event.getY(pi))
                // Bosib turganda barmoq biroz siljisa ham tugma almashmasin (takrorlash uzilmasin)
                val held = pressedKey
                if (held != null && key != held) {
                    val hr = keyRects[held]
                    val slop = 8f * dp
                    if (hr != null && event.getX(pi) >= hr.left - slop && event.getX(pi) <= hr.right + slop &&
                        event.getY(pi) >= hr.top - slop && event.getY(pi) <= hr.bottom + slop) key = held
                }
                if (key != pressedKey) {
                    stopRepeat()
                    longPressConsumed = false
                    startRelease(pressedKey)
                    pressedKey = key
                    downTime = event.eventTime
                    if (key != null) com.yulemdokeyboard.Haptics.tick(context)
                    showPreview(key)
                    if (key != null && repeatsOnHold(key)) {
                        repeatHandler.postDelayed(charRepeatRunnable, 400L)
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val id = event.getPointerId(event.actionIndex)
                if (id != activePointerId) return true   // bu barmoqning tugmasi allaqachon yozilgan
                val pi = event.actionIndex
                activePointerId = -1
                endPress(event.getX(pi), event.getY(pi), event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val wasActive = activePointerId != -1
                val pi = event.findPointerIndex(activePointerId).let { if (it >= 0) it else 0 }
                activePointerId = -1
                if (wasActive) endPress(event.getX(pi), event.getY(pi), event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activePointerId = -1
                val wasMenu = langMenuActive
                langMenuActive = false
                langMenuMove?.invoke(-1f, -1f)
                if (wasMenu) langMenuRelease?.invoke(-1f, -1f)   // teginish bekor bo'lsa ham oyna ochiq qoladi, lekin "ushlab turish" tugaydi
                longPressConsumed = false
                stopRepeat()
                hidePreview()
                startRelease(pressedKey)
                pressedKey = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findKeyAt(x: Float, y: Float): KeyData? {
        // Tugmalar orasidagi bo'shliqqa tushsa ham eng yaqin tugmani tanlaymiz
        var best: KeyData? = null
        var bestDist = Float.MAX_VALUE
        for ((key, rect) in keyRects) {
            if (rect.contains(x, y)) return key
            val dx = maxOf(rect.left - x, 0f, x - rect.right)
            val dy = maxOf(rect.top - y, 0f, y - rect.bottom)
            val d = dx * dx + dy * dy
            if (d < bestDist) { bestDist = d; best = key }
        }
        return if (bestDist <= (10f * dp) * (10f * dp)) best else null
    }
}
