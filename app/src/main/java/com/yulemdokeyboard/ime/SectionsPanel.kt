package com.yulemdokeyboard.ime

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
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
            val sw = SwitchCompat(context).apply {
                text = "$title\n$hint"
                textSize = 15f
                setTextColor(fg)
                isChecked = on
                setPadding(px(14), px(10), px(14), px(10))
                background = com.yulemdokeyboard.WarmBg(night, 16 * d, d)
                setOnCheckedChangeListener { _, v -> set(v) }
            }
            box.addView(sw, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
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
