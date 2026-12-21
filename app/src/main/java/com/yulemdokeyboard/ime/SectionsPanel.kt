package com.yulemdokeyboard.ime

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.yulemdokeyboard.AppStrings

/** Uch nuqta tugmasi ochadigan "Bo'limlar" sahifasi (klaviatura o'rnida). */
class SectionsPanel(context: Context, private val onBack: () -> Unit) : ScrollView(context) {

    private val d = resources.displayMetrics.density
    private val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    init {
        isVerticalScrollBarEnabled = false
        box.setPadding(px(12), px(4), px(12), px(8))
        addView(box)
    }

    private fun px(v: Int) = (v * d).toInt()

    private fun tr(uz: String, ru: String, en: String, kaa: String): String {
        val l = AppStrings.getLang(context)
        return when (l) {
            AppStrings.RU -> ru
            AppStrings.EN -> en
            AppStrings.KAA -> kaa
            else -> AppStrings.uzFor(l, uz)
        }
    }

    fun refresh() {
        val night = KeyboardView.isNight(context)
        val fg = if (night) Color.WHITE else Color.BLACK
        setBackgroundColor(KeyboardView.backgroundColorFor(context))
        box.removeAllViews()
        box.addView(TextView(context).apply {
            text = "<   " + tr("Bölimlar", "Разделы", "Sections", "Bólimler")
            textSize = 18f
            setTextColor(fg)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { onBack() }
        }, LinearLayout.LayoutParams(-1, px(48)))

        fun row(title: String, hint: String, on: Boolean, set: (Boolean) -> Unit) {
            var checked = on
            val label = TextView(context).apply {
                text = "$title\n$hint"
                textSize = 15f
                setTextColor(fg)
            }
            // Kalit o'zimiz chizamiz: xizmat oynasida AppCompat mavzusi yo'q, SwitchCompat u yerda ishlamaydi
            val knob = android.view.View(context)
            val track = android.widget.FrameLayout(context).apply {
                addView(knob, android.widget.FrameLayout.LayoutParams(px(20), px(20), Gravity.CENTER_VERTICAL).apply {
                    leftMargin = px(3)
                })
            }
            fun oval(color: Int) = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 100 * d
                setColor(color)
            }
            fun paint(animate: Boolean) {
                track.background = oval(if (checked) fg else Color.parseColor("#808080"))
                knob.background = oval(if (night) Color.BLACK else Color.WHITE)
                val x = if (checked) 20 * d else 0f
                if (animate) knob.animate().translationX(x).setDuration(140).start() else knob.translationX = x
            }
            paint(false)
            val line = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14), px(10), px(14), px(10))
                background = com.yulemdokeyboard.WarmBg(night, 16 * d, d)
                addView(label, LinearLayout.LayoutParams(0, -2, 1f))
                addView(track, LinearLayout.LayoutParams(px(46), px(26)).apply { leftMargin = px(10) })
                setOnClickListener {
                    checked = !checked
                    set(checked)
                    paint(true)
                }
            }
            box.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        }
        row(
            tr("Luğat", "Словарь", "Dictionary", "Sózlik"),
            tr("Yozayotganda söz tavsiyalari (özbekça)", "Подсказки слов (узбекский)", "Word suggestions (Uzbek)", "Sóz usınısları (ózbekshe)"),
            TypingPrefs.dictOn(context)
        ) { TypingPrefs.setDict(context, it) }
        row(
            tr("Avto töğrilaş", "Автоисправление", "Auto-correct", "Avtomat dúzetiw"),
            tr("Öçiq bölsa, sözni özingiz tanlaysiz", "Если выключено, выбираете сами", "When off, you pick the word yourself", "Óshirilse, sózdi ózińiz saylaysız"),
            TypingPrefs.autoOn(context)
        ) { TypingPrefs.setAuto(context, it) }
    }
}
