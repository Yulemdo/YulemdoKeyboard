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
import android.view.View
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
    }

    /** Burchakka qo'yiladigan matnsiz tugma: tunda - quyosh, kunduzi - oy ikonkasi. */
    fun themeToggle(activity: Activity): View = ThemeToggleView(activity).apply {
        setOnClickListener { toggleTheme(activity) }
    }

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

/** Matnsiz rejim tugmasi (quyosh / oy), shisha fonda. */
class ThemeToggleView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        background = Ui.glass(context, 14)
        isClickable = true
        contentDescription = "Theme"
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val s = min(width, height) * 0.5f
        p.color = Ui.TEXT_PRIMARY
        if (Ui.night) {
            // tun rejimi: kunduzga o'tish uchun quyosh
            p.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, s * 0.34f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = s * 0.12f
            p.strokeCap = Paint.Cap.ROUND
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                val r1 = s * 0.58f
                val r2 = s * 0.82f
                canvas.drawLine(
                    cx + (r1 * cos(a)).toFloat(), cy + (r1 * sin(a)).toFloat(),
                    cx + (r2 * cos(a)).toFloat(), cy + (r2 * sin(a)).toFloat(), p
                )
            }
        } else {
            // kunduzgi rejim: tunga o'tish uchun oy
            p.style = Paint.Style.FILL
            val moon = Path().apply { addCircle(cx, cy, s * 0.62f, Path.Direction.CW) }
            val cut = Path().apply { addCircle(cx + s * 0.36f, cy - s * 0.26f, s * 0.52f, Path.Direction.CW) }
            moon.op(cut, Path.Op.DIFFERENCE)
            canvas.drawPath(moon, p)
        }
    }
}
