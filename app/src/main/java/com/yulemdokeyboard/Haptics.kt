package com.yulemdokeyboard

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Klaviatura vibratsiyasi: yoqish/o'chirish va kuch (1..300). Sozlamalar ilovada (Tillar ostida) o'zgartiriladi.
 * Vibrator va uning imkoniyatlari (hasVibrator / hasAmplitudeControl - bular tizimga murojaat qiladi) bir marta
 * aniqlanib eslab qolinadi: har tugma bosilganda qayta so'ralmaydi.
 */
object Haptics {
    private const val PREFS = "yulemdo_app"
    private const val KEY_ON = "vib_on"
    private const val KEY_LEVEL = "vib_level2"
    const val MAX_LEVEL = 300
    const val DEFAULT_LEVEL = 80

    @Volatile private var inited = false
    @Volatile private var vib: Vibrator? = null
    @Volatile private var ampControl = false

    fun isOn(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)

    fun setOn(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
    }

    fun level(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LEVEL, DEFAULT_LEVEL).coerceIn(1, MAX_LEVEL)

    fun setLevel(ctx: Context, v: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_LEVEL, v.coerceIn(1, MAX_LEVEL)).apply()
    }

    private fun vibrator(ctx: Context): Vibrator? {
        if (inited) return vib
        synchronized(this) {
            if (inited) return vib
            val app = ctx.applicationContext ?: ctx
            val v: Vibrator? = try {
                if (Build.VERSION.SDK_INT >= 31) {
                    (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            } catch (_: Exception) { null }
            val usable = try { if (v != null && v.hasVibrator()) v else null } catch (_: Exception) { null }
            ampControl = try { Build.VERSION.SDK_INT >= 26 && usable?.hasAmplitudeControl() == true } catch (_: Exception) { false }
            vib = usable
            inited = true
            return usable
        }
    }

    /** Yengil vibratsiya (tugma bosilganda). long = true bo'lsa biroz kuchliroq (uzoq bosish). */
    fun tick(ctx: Context, long: Boolean = false) {
        if (!isOn(ctx)) return
        buzz(ctx, if (long) (level(ctx) * 1.3f).toInt().coerceAtMost(MAX_LEVEL) else level(ctx), if (long) 1.6f else 1f)
    }

    /** Sozlamada slayder surilganda kuchni sinab ko'rsatish (o'chiq bo'lsa ham ishlamaydi). */
    fun preview(ctx: Context) {
        if (!isOn(ctx)) return
        buzz(ctx, level(ctx), 1f)
    }

    private fun buzz(ctx: Context, lvl: Int, durMul: Float) {
        val v = vibrator(ctx) ?: return
        try {
            val dur = ((6 + lvl * 0.3f) * durMul).toLong()            // 1 -> ~6 ms, 300 -> ~96 ms
            if (Build.VERSION.SDK_INT >= 26) {
                val amp = if (ampControl) (10 + lvl * 2.1f).toInt().coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE   // ~120 da amplituda to'liq, undan keyin davomiylik o'sadi
                v.vibrate(VibrationEffect.createOneShot(dur, amp))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(dur)
            }
        } catch (_: Exception) { }
    }
}
