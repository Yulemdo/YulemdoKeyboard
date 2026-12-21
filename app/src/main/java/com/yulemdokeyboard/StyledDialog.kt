package com.yulemdokeyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * Yagona uslubdagi chiroyli pop-up fon: tekis qora/oq shisha, ingichka ramka va burchaklarda JUDA kam miqdordagi
 * qizil + sariq yumshoq gradient. Dialog, xabarnoma (toast) va klaviatura menyularida ishlatiladi.
 */
class WarmBg(private val night: Boolean, private val radius: Float, private val density: Float) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = if (night) Color.parseColor("#0D0D0F") else Color.parseColor("#FFFFFF")
    }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = if (night) Color.parseColor("#40FFFFFF") else Color.parseColor("#33000000")
    }
    private val red = Paint(Paint.ANTI_ALIAS_FLAG)
    private val yellow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val a = if (night) 0x30 else 0x2A

    override fun onBoundsChange(b: android.graphics.Rect) {
        super.onBoundsChange(b)
        rect.set(b)
        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val big = maxOf(b.width(), b.height()).toFloat().coerceAtLeast(1f)
        red.shader = RadialGradient(
            b.left + b.width() * 0.04f, b.top + b.height() * 0.02f, big * 0.85f,
            Color.argb(a, 255, 59, 48), Color.argb(0, 255, 59, 48), Shader.TileMode.CLAMP
        )
        yellow.shader = RadialGradient(
            b.left + b.width() * 0.98f, b.top + b.height() * 0.98f, big * 0.8f,
            Color.argb(a, 255, 201, 60), Color.argb(0, 255, 201, 60), Shader.TileMode.CLAMP
        )
    }

    override fun draw(c: Canvas) {
        if (rect.isEmpty) return
        c.drawRoundRect(rect, radius, radius, fill)
        c.save()
        c.clipPath(path)
        c.drawRect(rect, red)
        c.drawRect(rect, yellow)
        c.restore()
        val h = rim.strokeWidth / 2f
        c.drawRoundRect(rect.left + h, rect.top + h, rect.right - h, rect.bottom - h, radius, radius, rim)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object StyledDialog {

    class Builder(private val ctx: Context) {
        private class Btn(val label: String, val primary: Boolean, val onClick: () -> Boolean)

        private var title: String? = null
        private var message: String? = null
        private var content: View? = null
        private val buttons = ArrayList<Btn>()
        private val items = ArrayList<Pair<String, () -> Unit>>()
        private var vertical = false

        fun title(t: String) = apply { title = t }
        fun message(m: String) = apply { message = m }
        fun view(v: View) = apply { content = v }
        fun item(label: String, onClick: () -> Unit) = apply { items.add(label to onClick) }

        /** onClick true qaytarsa (yoki Unit bo'lsa) oyna yopiladi; false qaytarsa ochiq qoladi. */
        fun button(label: String, primary: Boolean = false, onClick: () -> Boolean = { true }) =
            apply { buttons.add(Btn(label, primary, onClick)) }

        fun stacked() = apply { vertical = true }

        fun show(): Dialog {
            val d = ctx.resources.displayMetrics.density
            fun dp(v: Int) = (v * d).toInt()
            val night = Ui.night
            val dlg = Dialog(ctx)
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = WarmBg(night, 28 * d, d)
                setPadding(dp(22), dp(22), dp(22), dp(18))
                elevation = 0f
            }
            title?.let {
                box.addView(TextView(ctx).apply {
                    text = it
                    setTextColor(Ui.TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                    typeface = Typeface.DEFAULT_BOLD
                })
            }
            message?.let {
                val tv = TextView(ctx).apply {
                    text = it
                    setTextColor(Ui.TEXT_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                    setLineSpacing(0f, 1.15f)
                }
                val sv = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(tv) }
                box.addView(sv, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = if (title != null) dp(10) else 0
                })
            }
            content?.let {
                (it.parent as? ViewGroup)?.removeView(it)
                box.addView(it, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = if (title != null) dp(12) else 0
                })
            }

            fun close(after: (() -> Unit)? = null) {
                box.animate().cancel()
                box.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(dp(10).toFloat())
                    .setDuration(150).setInterpolator(DecelerateInterpolator())
                    .setListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(a: Animator) {
                            try { dlg.dismiss() } catch (_: Exception) { }
                            after?.invoke()
                        }
                    }).start()
            }

            if (items.isNotEmpty()) {
                val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                items.forEach { (label, click) ->
                    list.addView(TextView(ctx).apply {
                        text = label
                        gravity = Gravity.CENTER_VERTICAL
                        setTextColor(Ui.TEXT_PRIMARY)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                        setPadding(dp(16), 0, dp(16), 0)
                        background = Ui.glass(ctx, 16)
                        isClickable = true
                        setOnClickListener { close { click() } }
                    }, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(8) })
                }
                val sv = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }
                box.addView(sv, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = if (title != null) dp(6) else 0
                })
            }

            if (buttons.isNotEmpty()) {
                val stack = vertical || buttons.size > 2
                val row = LinearLayout(ctx).apply {
                    orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                }
                buttons.forEachIndexed { i, b ->
                    val tv = TextView(ctx).apply {
                        text = b.label
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                        typeface = if (b.primary) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        isClickable = true
                        if (b.primary) {
                            setTextColor(Ui.BG)
                            background = android.graphics.drawable.GradientDrawable().apply {
                                cornerRadius = 100 * d
                                setColor(Ui.TEXT_PRIMARY)
                            }
                        } else {
                            setTextColor(Ui.TEXT_PRIMARY)
                            background = Ui.glass(ctx, 100)
                        }
                        setOnClickListener {
                            val shut = try { b.onClick() } catch (_: Exception) { true }
                            if (shut) close()
                        }
                    }
                    val lp = if (stack) LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) }
                    else LinearLayout.LayoutParams(0, dp(48), 1f).apply { if (i > 0) marginStart = dp(10) }
                    row.addView(tv, lp)
                }
                box.addView(row, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(18)
                })
            }

            dlg.setContentView(box)
            dlg.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val w = minOf(dp(340), (ctx.resources.displayMetrics.widthPixels * 0.9f).toInt())
                setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
                setDimAmount(0.6f)
            }
            // Chiqish animatsiyasi: pastdan yumshoq ko'tarilib, kattalashib paydo bo'ladi
            box.alpha = 0f
            box.scaleX = 0.92f; box.scaleY = 0.92f
            box.translationY = dp(18).toFloat()
            dlg.show()
            box.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(280).setInterpolator(PathInterpolator(0.2f, 0.9f, 0.25f, 1f)).start()
            return dlg
        }
    }

    // ===== Qisqa xabarnoma (toast o'rniga) =====
    private var lastToast: WeakReference<View>? = null

    fun toast(act: Activity, msg: String) {
        val host = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        val d = act.resources.displayMetrics.density
        lastToast?.get()?.let { old -> old.animate().cancel(); (old.parent as? ViewGroup)?.removeView(old) }
        val tv = TextView(act).apply {
            text = msg
            setTextColor(Ui.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 2
            gravity = Gravity.CENTER
            setPadding((20 * d).toInt(), (11 * d).toInt(), (20 * d).toInt(), (11 * d).toInt())
            background = WarmBg(Ui.night, 100 * d, d)
            elevation = 10 * d
            alpha = 0f
        }
        lastToast = WeakReference(tv)
        host.addView(tv, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = (96 * d).toInt(); leftMargin = (24 * d).toInt(); rightMargin = (24 * d).toInt() })
        tv.translationY = 14 * d
        tv.animate().alpha(1f).translationY(0f).setDuration(200)
            .setInterpolator(PathInterpolator(0.2f, 0.9f, 0.25f, 1f)).withEndAction {
                tv.animate().alpha(0f).translationY(8 * d).setStartDelay(1700).setDuration(240).withEndAction {
                    (tv.parent as? ViewGroup)?.removeView(tv)
                }.start()
            }.start()
    }
}
