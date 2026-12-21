package com.yulemdokeyboard

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Ilova dizayni: tekis (gradientsiz) fon, ichkariga qoraytirilgan "shisha" tugmalar,
 * tungi / quyoshli rejim. Rejim har bir Activity.onCreate boshida [applyTheme] bilan o'rnatiladi.
 */
object Ui {
    private const val PREFS = "yulemdo_app"
    private const val KEY_NIGHT = "theme_night"

    @Volatile
    var night: Boolean = true
        private set

    // ===== Rang palitrasi: faqat oq va qora (rejimga qarab) =====
    val BG: Int get() = Color.parseColor(if (night) "#000000" else "#FFFFFF")
    val TEXT_PRIMARY: Int get() = Color.parseColor(if (night) "#FFFFFF" else "#000000")
    val TEXT_SECONDARY: Int get() = Color.parseColor(if (night) "#8C8C8C" else "#6B6B6B")
    val ACCENT: Int get() = TEXT_PRIMARY                // urg'u rangi yo'q: urg'u = to'liq oq / qora
    val FIRE_1: Int get() = ACCENT                      // eski nom (moslik uchun)
    val RIM: Int get() = Color.parseColor(if (night) "#40FFFFFF" else "#33000000")
    val GRID_LINE: Int get() = Color.parseColor(if (night) "#1AFFFFFF" else "#26000000")

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    /**
     * Ilovaning tun/kun sozlamasini to'g'ridan-to'g'ri SharedPreferences'dan o'qiydi.
     * Klaviatura (InputMethodService) Activity emas, shuning uchun u tizim tun rejimiga emas,
     * aynan shu qiymatga qarab o'zgaradi - ilovadagi quyosh/oy tugmasi bosilganda klaviatura ham darhol moslashadi.
     */
    fun isNightPref(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NIGHT, true)

    /**
     * Pop-up (menyu, preview, hint) uchun joy hisoblaydi: ekran ichida qoladi va kerak bo'lsa
     * yuqori-pastga aylantiradi. Natija - ekrandagi (x, y) chap-yuqori burchak koordinatasi.
     * anchorTop/anchorBottom - ekrandagi nishon (tugma) ning tepa/pastki chegarasi.
     */
    fun placePopup(
        anchorX: Int, anchorTop: Int, anchorBottom: Int,
        popupW: Int, popupH: Int, screenW: Int, screenH: Int, marginPx: Int, gapPx: Int
    ): Pair<Int, Int> {
        val x = anchorX.coerceIn(marginPx, (screenW - popupW - marginPx).coerceAtLeast(marginPx))
        val aboveY = anchorTop - popupH - gapPx
        val y = if (aboveY >= marginPx) aboveY
        else {
            val belowY = anchorBottom + gapPx
            if (belowY + popupH + marginPx <= screenH) belowY
            else (screenH - popupH - marginPx).coerceAtLeast(marginPx)
        }
        return x to y
    }

    // ===== Rejim =====
    fun applyTheme(activity: Activity) {
        night = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NIGHT, true)
        val w = activity.window
        w.statusBarColor = BG
        w.navigationBarColor = BG
        WindowCompat.getInsetsController(w, w.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }

    fun toggleTheme(activity: Activity) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_NIGHT, !night).apply()
        activity.recreate()
        // Eski va yangi oyna orasida qattiq "chaqnash" bo'lmasligi uchun yumshoq o'tish
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    /** Burchakka qo'yiladigan matnsiz tugma: tunda - quyosh, kunduzi - oy ikonkasi. */
    fun themeToggle(activity: Activity): View = ThemeToggleView(activity)

    // ===== Fon va tugmalar =====
    /** Tekis, jiddiy fon. */
    fun appBackground(ctx: Context): Drawable = GlassBackground(night)

    /**
     * Minimal uslub: tekis yuza va ingichka chiziq (ramka).
     * accent = true bo'lsa, ramka to'liq oq / qora bo'ladi va yuza sal ajralib turadi.
     */
    fun glass(ctx: Context, radiusDp: Int = 18, accent: Boolean = false, border: Boolean = true): Drawable {
        val r = dp(ctx, radiusDp).toFloat()
        val d = ctx.resources.displayMetrics.density
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GlassDrawable(night, r, d, accent, pressed = true, border = border))
            addState(intArrayOf(), GlassDrawable(night, r, d, accent, pressed = false, border = border))
        }
    }

    /** Pop-up / menyu uchun: deyarli zich, ichkariga qoraytirilgan shisha. */
    fun glassPopup(night: Boolean, radiusPx: Float, density: Float): Drawable =
        GlassDrawable(night, radiusPx, density, solid = true)

    /** Asosiy (urg'uli) tugma - to'liq oq / qora ramkali. */
    fun fire(ctx: Context, radiusDp: Int = 18): Drawable = glass(ctx, radiusDp, accent = true)

    fun button(ctx: Context, label: String, fire: Boolean): Button = Button(ctx).apply {
        text = label
        isAllCaps = false
        stateListAnimator = null
        elevation = 0f
        typeface = if (fire) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setTextColor(if (fire) ACCENT else TEXT_PRIMARY)
        background = glass(ctx, 14, accent = fire)
    }
}

/**
 * Matnsiz rejim tugmasi: quyosh <-> oy silliq o'zgaradi (morph).
 * Bosilganda tugma biroz kichrayadi, ikonka aylanib almashadi, so'ng rejim o'zgaradi.
 */
class ThemeToggleView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val moon = Path()
    private val cut = Path()

    // 0 = quyosh (tun rejimida ko'rinadi), 1 = oy (kunduzgi rejimda ko'rinadi)
    private var morph = if (Ui.night) 0f else 1f
    private var animating = false

    init {
        background = null   // faqat ikonka: fon ham, chiziq ham yo'q
        isClickable = true
        isFocusable = true
        contentDescription = if (Ui.night) "Switch to light theme" else "Switch to dark theme"
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(OvershootInterpolator(2f)).start()
            }
            false
        }
        setOnClickListener { toggle() }
    }

    private fun toggle() {
        if (animating) return
        animating = true
        val to = if (morph < 0.5f) 1f else 0f
        ValueAnimator.ofFloat(morph, to).apply {
            duration = 380
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { morph = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    (context as? Activity)?.let { Ui.toggleTheme(it) }
                }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val s = min(width, height) * 0.5f
        p.color = Ui.TEXT_PRIMARY
        val m = morph

        canvas.save()
        canvas.rotate(m * 180f, cx, cy)

        // Asosiy disk: quyoshda kichik, oyda katta
        p.style = Paint.Style.FILL
        val r = s * (0.34f + 0.28f * m)
        moon.reset()
        moon.addCircle(cx, cy, r, Path.Direction.CW)
        // Oy "tishi": chetdan kirib keladi
        val off = s * (1.4f - 1.04f * m)
        cut.reset()
        cut.addCircle(cx + off * 0.82f, cy - off * 0.6f, s * 0.52f * m.coerceAtLeast(0.001f), Path.Direction.CW)
        if (m > 0.02f) moon.op(cut, Path.Op.DIFFERENCE)
        canvas.drawPath(moon, p)

        // Nurlar: oyga o'tganda qisqarib yo'qoladi
        val rayA = ((1f - m * 1.6f).coerceIn(0f, 1f))
        if (rayA > 0f) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = s * 0.12f
            p.strokeCap = Paint.Cap.ROUND
            p.alpha = (255 * rayA).toInt()
            val r1 = s * 0.58f
            val r2 = s * (0.58f + 0.24f * rayA)
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                canvas.drawLine(
                    cx + (r1 * cos(a)).toFloat(), cy + (r1 * sin(a)).toFloat(),
                    cx + (r2 * cos(a)).toFloat(), cy + (r2 * sin(a)).toFloat(), p
                )
            }
            p.alpha = 255
        }
        canvas.restore()
    }
}


/**
 * AI-chat uslubidagi "suyuq" orqa fon: katta, juda yumshoq rangli yorug'lik dog'lari
 * sekin oqib, cho'zilib, aylanib turadi (Gemini kabi). Faqat olovrang (qizil / to'q sariq / amber) va qora/oq asos. Rang kuchsiz - matn va shisha ustun turadi.
 */
class GlassBackground(private val night: Boolean) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val base = if (night) Color.BLACK else Color.WHITE

    private class Blob(
        val color: Int, val x: Float, val y: Float,      // markaz (ekran ulushi)
        val ax: Float, val ay: Float,                    // harakat amplitudasi
        val size: Float,                                 // radius (katta tomon ulushi)
        val stretch: Float,                              // cho'zilish (suyuqlik)
        val speed: Float, val phase: Float
    ) {
        var shader: android.graphics.Shader? = null
    }

    // Suyuq (liquid) fon: asosiy qismi qora (tunda) / oq (kunduzi) bo'lib qoladi;
    // kichik, lekin kuchli qizil-sariq dog'lar chetlarda va burchaklarda oqib yuradi.
    private val alpha = if (night) 0xE6 else 0xD8
    private val blobs = listOf(
        Blob(Color.parseColor("#F2432F"), 0.12f, 0.88f, 0.20f, 0.10f, 0.30f, 0.55f, 0.00022f, 0.0f),   // qizil (past chap)
        Blob(Color.parseColor("#FFB020"), 0.88f, 0.92f, 0.16f, 0.09f, 0.26f, 0.50f, 0.00018f, 1.7f),   // sariq (past o'ng)
        Blob(Color.parseColor("#FF3B14"), 0.55f, 1.02f, 0.30f, 0.06f, 0.30f, 0.60f, 0.00026f, 3.1f),   // olovrang (pastda)
        Blob(Color.parseColor("#E8702A"), 0.92f, 0.12f, 0.10f, 0.14f, 0.24f, 0.45f, 0.00016f, 4.4f),   // to'q sariq (yuqori o'ng)
        Blob(Color.parseColor("#D9381E"), 0.04f, 0.30f, 0.08f, 0.16f, 0.20f, 0.50f, 0.00020f, 2.3f)    // to'q qizil (chap chet)
    )

    // Tugmalardan tashqarida gradient tiniq (aniq chekkali); tugma ichida esa LiquidFrame uni xiralashtiradi (blur).
    private fun shaderFor(bl: Blob): android.graphics.Shader = bl.shader ?: android.graphics.RadialGradient(
        0f, 0f, 1f,
        intArrayOf(Ui.withAlpha(bl.color, alpha), Ui.withAlpha(bl.color, (alpha * 0.9f).toInt()), Ui.withAlpha(bl.color, (alpha * 0.4f).toInt()), Ui.withAlpha(bl.color, 0)),
        floatArrayOf(0f, 0.5f, 0.82f, 1f), android.graphics.Shader.TileMode.CLAMP
    ).also { bl.shader = it }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.drawColor(base)
        val t = android.os.SystemClock.uptimeMillis().toFloat() * 0.4f   // fon tezligi: 0.4 = 2,5 baravar sekin
        val big = maxOf(b.width(), b.height()).toFloat()
        for (bl in blobs) {
            val ang = t * bl.speed * 6.2832f + bl.phase
            // Ikki xil chastotali harakat -> oqim "to'lqinsimon" va bashoratsiz
            val cx = b.left + b.width() * (bl.x + bl.ax * (kotlin.math.sin(ang) + 0.35f * kotlin.math.sin(ang * 2.3f + 0.8f)) * 0.75f)
            val cy = b.top + b.height() * (bl.y + bl.ay * (kotlin.math.cos(ang * 0.77f) + 0.35f * kotlin.math.cos(ang * 1.9f + 1.4f)) * 0.75f)
            val breathe = 1f + 0.16f * kotlin.math.sin(ang * 1.9f)
            val rx = big * bl.size * breathe
            val ry = rx * (1f - bl.stretch * 0.6f * (1f + kotlin.math.sin(ang * 1.3f + 1f)) * 0.5f)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(Math.toDegrees((ang * 0.6f).toDouble()).toFloat() % 360f)
            canvas.scale(rx, ry.coerceAtLeast(rx * 0.3f))
            paint.shader = shaderFor(bl)
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restore()
        }
        paint.shader = null
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
}

/**
 * Oq-qora shisha: yarim shaffof yuza, chetlari shaffof,
 * ustida ingichka yorug' chekka. solid = true bo'lsa pop-up uchun deyarli zich.
 */
class GlassDrawable(
    private val night: Boolean,
    private val radius: Float,
    private val dpx: Float,
    private val accent: Boolean = false,
    private val pressed: Boolean = false,
    private val border: Boolean = true,
    private val solid: Boolean = false
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dpx.coerceAtLeast(1f) }
    private val rect = RectF()

    companion object {
        /** Berilgan to'rtburchak ichiga chetdan markazga so'nuvchi qora soya chizadi. */
        fun drawInset(c: Canvas, r: RectF, radius: Float, dpx: Float, night: Boolean, p: Paint, strength: Float = 1f) {
            val steps = 6
            val w = dpx * 1.3f
            p.style = Paint.Style.STROKE
            p.strokeWidth = w
            val maxA = (if (night) 0x80 else 0x22) * strength
            val tmp = RectF()
            for (i in 0 until steps) {
                val k = 1f - i / steps.toFloat()
                p.color = Color.argb((maxA * k * k).toInt().coerceIn(0, 255), 0, 0, 0)
                val inset = w * (i + 0.5f)
                tmp.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
                if (tmp.width() <= 0 || tmp.height() <= 0) break
                c.drawRoundRect(tmp, (radius - inset).coerceAtLeast(1f), (radius - inset).coerceAtLeast(1f), p)
            }
        }
    }

    /** Shu shisha tugma orqasini xiralashtirish (backdrop blur) uchun ota LiquidFrame'ga xabar beradi. */
    private fun registerWithFrame() {
        var cb: Callback? = callback
        while (cb is Drawable) cb = cb.callback
        val v = cb as? View ?: return
        var par = v.parent
        while (par != null && par !is LiquidFrame) par = par.parent
        (par as? LiquidFrame)?.registerGlass(v, radius)
    }

    override fun draw(canvas: Canvas) {
        if (!solid) registerWithFrame()
        val b = bounds
        val h = b.height().toFloat().coerceAtLeast(1f)
        rect.set(b.left + 0.5f, b.top + 0.5f, b.right - 0.5f, b.bottom - 0.5f)

        // Shaffof "muzlagan oyna": orqa fon yuza orqali ko'rinib turadi, qoraytirish yo'q
        val top: Int
        val bottom: Int
        if (solid) {
            top = if (night) Color.argb(0xD8, 0x24, 0x24, 0x26) else Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
            bottom = if (night) Color.argb(0xCC, 0x16, 0x16, 0x18) else Color.argb(0xD8, 0xF4, 0xF4, 0xF4)
        } else if (night) {
            top = Ui.withAlpha(Color.WHITE, if (pressed) 0x40 else if (accent) 0x30 else 0x22)
            bottom = Ui.withAlpha(Color.WHITE, if (pressed) 0x26 else if (accent) 0x1A else 0x0E)
        } else {
            top = Ui.withAlpha(Color.WHITE, if (pressed) 0xB0 else if (accent) 0x99 else 0x80)
            bottom = Ui.withAlpha(Color.WHITE, if (pressed) 0x70 else if (accent) 0x5C else 0x3C)
        }
        fill.style = Paint.Style.FILL
        fill.shader = android.graphics.LinearGradient(0f, b.top.toFloat(), 0f, b.top + h, top, bottom, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, fill)
        fill.shader = null

        if (border) {
            // Chekka: tepasi yorqin, pasti xira - shisha qirrasi yorug'lik tushganday
            val c1: Int
            val c2: Int
            if (night) {
                c1 = Ui.withAlpha(Color.WHITE, if (accent) 0xA0 else 0x70)
                c2 = Ui.withAlpha(Color.WHITE, if (accent) 0x40 else 0x18)
            } else {
                c1 = Ui.withAlpha(Color.BLACK, if (accent) 0x70 else 0x30)
                c2 = Ui.withAlpha(Color.BLACK, if (accent) 0x38 else 0x12)
            }
            rim.shader = android.graphics.LinearGradient(0f, b.top.toFloat(), 0f, b.top + h, c1, c2, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, radius, radius, rim)
            rim.shader = null
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}


/**
 * Suyuq fonli kadr + "haqiqiy oyna" effekti: ichidagi shisha tugmalar (GlassDrawable) orqasida
 * fon gradienti xiralashgan (blur) ko'rinadi, tugmadan tashqarida esa tiniq qoladi.
 * Blur Android 12+ da (RenderEffect). Eski versiyada tugmalar avvalgidek shaffof shisha bo'lib qoladi.
 */
class LiquidFrame(context: Context) : FrameLayout(context) {
    private val glass = java.util.WeakHashMap<View, Float>()
    private var node: android.graphics.RenderNode? = null
    private val clip = Path()
    private val clipRect = RectF()
    private val tmp = android.graphics.Rect()

    init { setWillNotDraw(false) }

    fun registerGlass(v: View, radius: Float) { glass[v] = radius }

    override fun dispatchDraw(canvas: Canvas) {
        drawBackdrops(canvas)
        super.dispatchDraw(canvas)
    }

    private fun drawBackdrops(canvas: Canvas) {
        if (android.os.Build.VERSION.SDK_INT < 31 || !canvas.isHardwareAccelerated) return
        val bg = background ?: return
        if (glass.isEmpty() || width <= 0 || height <= 0) return
        try {
            val n = node ?: android.graphics.RenderNode("glassBackdrop").also { node = it }
            n.setPosition(0, 0, width, height)
            val r = 26f * resources.displayMetrics.density
            n.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.CLAMP))
            val rc = n.beginRecording()
            bg.setBounds(0, 0, width, height)
            bg.draw(rc)
            n.endRecording()

            for ((v, radius) in glass.entries.toList()) {
                if (!v.isAttachedToWindow || !v.isShown || v.width <= 0 || v.height <= 0) continue
                tmp.set(0, 0, v.width, v.height)
                offsetDescendantRectToMyCoords(v, tmp)
                clipRect.set(tmp.left.toFloat(), tmp.top.toFloat(), tmp.right.toFloat(), tmp.bottom.toFloat())
                clip.reset()
                clip.addRoundRect(clipRect, radius, radius, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(clip)
                canvas.drawRenderNode(n)
                canvas.restore()
            }
        } catch (_: Throwable) { }
    }
}


/** Hamburger tugmasi: uch chiziq; menyu ochilganda "X" ga aylanadi (progress 0..1). */
class HamburgerView(context: Context) : View(context) {
    private val dens = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.3f * dens
    }
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    init {
        background = null
        isClickable = true
        isFocusable = true
        contentDescription = "Menu"
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(OvershootInterpolator(2f)).start()
            }
            false
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        p.color = Ui.TEXT_PRIMARY
        val t = progress
        val half = 9f * dens
        val gap = 6.5f * dens
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.save(); canvas.translate(0f, -gap * (1f - t)); canvas.rotate(45f * t)
        canvas.drawLine(-half, 0f, half, 0f, p); canvas.restore()
        p.alpha = (255 * (1f - t)).toInt()
        canvas.drawLine(-half, 0f, half, 0f, p)
        p.alpha = 255
        canvas.save(); canvas.translate(0f, gap * (1f - t)); canvas.rotate(-45f * t)
        canvas.drawLine(-half, 0f, half, 0f, p); canvas.restore()
        canvas.restore()
    }
}
