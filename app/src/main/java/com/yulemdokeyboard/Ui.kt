package com.yulemdokeyboard

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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
    fun appBackground(ctx: Context): Drawable = ColorDrawable(BG)

    /**
     * Minimal uslub: tekis yuza va ingichka chiziq (ramka).
     * accent = true bo'lsa, ramka to'liq oq / qora bo'ladi va yuza sal ajralib turadi.
     */
    fun glass(ctx: Context, radiusDp: Int = 18, accent: Boolean = false): Drawable {
        val r = dp(ctx, radiusDp).toFloat()
        fun layer(pressed: Boolean): Drawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(
                when {
                    pressed -> withAlpha(TEXT_PRIMARY, 0x26)
                    accent -> withAlpha(TEXT_PRIMARY, 0x12)
                    else -> Color.TRANSPARENT
                }
            )
            setStroke(dp(ctx, 1), if (accent) TEXT_PRIMARY else RIM)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), layer(true))
            addState(intArrayOf(), layer(false))
        }
    }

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
        background = Ui.glass(context, 14)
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
