package com.yulemdokeyboard.ime

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/** Panel o'rnida chiqadigan tavsiyalar qatori: [<] yozilgan so'z | eng mos | boshqa. */
class SuggestionStrip(
    context: Context,
    private val onPick: (String) -> Unit,
    private val onClose: () -> Unit
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private val back = TextView(context)
    private val cells = List(3) { TextView(context) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        back.text = "<"
        back.textSize = 20f
        back.gravity = Gravity.CENTER
        back.setOnClickListener { onClose() }
        addView(back, LayoutParams((44 * d).toInt(), LayoutParams.MATCH_PARENT))
        cells.forEach {
            it.textSize = 16f
            it.gravity = Gravity.CENTER
            it.maxLines = 1
            it.ellipsize = TextUtils.TruncateAt.MIDDLE
            it.setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
            addView(it, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        visibility = View.GONE
    }

    /** typed chapda, birinchi tavsiya o'rtada; highlight - probel bosilganda shu so'z qo'yiladi. */
    fun show(typed: String, words: List<String>, highlight: Boolean, night: Boolean) {
        val fg = if (night) Color.WHITE else Color.BLACK
        back.setTextColor(fg)
        val items = listOf(typed, words.getOrNull(0), words.getOrNull(1))
        cells.forEachIndexed { i, tv ->
            val w = items[i]
            tv.text = w ?: ""
            tv.setTextColor(fg)
            tv.typeface = if (i == 1 && highlight) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tv.isClickable = w != null
            tv.setOnClickListener(if (w == null) null else OnClickListener { onPick(w) })
        }
        if (visibility != View.VISIBLE) {
            visibility = View.VISIBLE
            alpha = 0f
            translationY = 10 * d
            animate().alpha(1f).translationY(0f).setDuration(160).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    fun hide() {
        animate().cancel()
        visibility = View.GONE
    }
}
