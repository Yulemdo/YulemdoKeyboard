package com.yulemdokeyboard.ime

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.yulemdokeyboard.AppStrings
import com.yulemdokeyboard.MediaAccess

/** Uch nuqta tugmasi ochadigan "Bo'limlar" sahifasi (klaviatura o'rnida). */
class SectionsPanel(context: Context, private val onOneHand: () -> Unit, private val onBack: () -> Unit) : ScrollView(context) {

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
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(context).apply {
            text = "‹"
            textSize = 24f
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(fg)
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(KeyboardView.circleColorFor(context))
            }
            setOnClickListener { onBack() }
        }, LinearLayout.LayoutParams(px(36), px(36)))
        head.addView(TextView(context).apply {
            text = tr("Bölimlar", "Разделы", "Sections", "Bólimler")
            textSize = 18f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(fg)
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(12) })
        box.addView(head, LinearLayout.LayoutParams(-1, px(48)))

        fun row(title: String, hint: String, on: Boolean, set: (Boolean) -> Unit) {
            var checked = on
            val label = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            label.addView(TextView(context).apply {
                text = title
                textSize = 16f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(fg)
            })
            label.addView(TextView(context).apply {
                text = hint
                textSize = 13f
                setTextColor(Color.parseColor(if (night) "#A0A0A5" else "#66666C"))
                setPadding(0, px(2), 0, 0)
            })
            // Kalit o'zimiz chizamiz: xizmat oynasida AppCompat mavzusi yo'q, SwitchCompat u yerda ishlamaydi
            val knob = android.view.View(context)
            val track = android.widget.FrameLayout(context).apply {
                addView(knob, android.widget.FrameLayout.LayoutParams(px(24), px(24), Gravity.CENTER_VERTICAL).apply {
                    leftMargin = px(3)
                })
            }
            fun oval(color: Int) = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 100 * d
                setColor(color)
            }
            fun paint(animate: Boolean) {
                track.background = oval(if (checked) fg else Color.parseColor("#8A8A90"))
                knob.background = oval(if (night) Color.BLACK else Color.WHITE)
                val x = if (checked) 22 * d else 0f
                if (animate) knob.animate().translationX(x).setDuration(140).start() else knob.translationX = x
            }
            paint(false)
            val line = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14), px(10), px(14), px(10))
                background = com.yulemdokeyboard.WarmBg(night, 16 * d, d)
                addView(label, LinearLayout.LayoutParams(0, -2, 1f))
                addView(track, LinearLayout.LayoutParams(px(52), px(30)).apply { leftMargin = px(10) })
                setOnClickListener {
                    checked = !checked
                    set(checked)
                    paint(true)
                }
            }
            box.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        }
        row(
            tr("Bir qöl rejimi", "Режим одной руки", "One-handed mode", "Bir qol rejimi"),
            tr("Klaviaturani bir tomonga suradi", "Сдвигает клавиатуру в сторону", "Moves the keyboard to one side", "Klaviaturanı bir tárepke jıljıtadı"),
            TypingPrefs.oneHandOn(context)
        ) {
            TypingPrefs.setOneHand(context, it)
            post { onOneHand() }
        }
        row(
            tr("Söz tavsiyalari", "Подсказки слов", "Word suggestions", "Sóz usınısları"),
            tr("Yozayotganingizda mos sözlarni taklif qiladi", "Предлагает слова, пока вы печатаете", "Suggests words as you type", "Jazıp atırǵanda sáykes sózlerdi usınadı"),
            TypingPrefs.dictOn(context)
        ) { TypingPrefs.setDict(context, it) }
        row(
            tr("Avto töğrilaş", "Автоисправление", "Auto-correct", "Avtomat dúzetiw"),
            tr("Probel bosilganda xato sözni özi töğrilaydi", "Исправляет ошибки при нажатии пробела", "Fixes mistakes when you press space", "Probel basılǵanda qáte sózdi dúzetedi"),
            TypingPrefs.autoOn(context)
        ) { TypingPrefs.setAuto(context, it) }
        row(
            tr("Nusxalar tarixi", "История буфера обмена", "Clipboard history", "Bufer tariyxı"),
            tr("Nusxalangan matnlarni saqlaydi. Öçirilsa, saqlangan tarix tozalanadi", "Сохраняет скопированный текст. При выключении история удаляется", "Saves copied text. Turning this off clears saved history", "Kóshirilgen tekstti saqlaydı. Óshirilse, tariyx tazalanadı"),
            TypingPrefs.clipOn(context)
        ) { on ->
            TypingPrefs.setClip(context, on)
            if (!on) ClipStorage.clearRecent(context)
        }
        row(
            tr("Rasm va skrinşotlar", "Изображения и скриншоты", "Images and screenshots", "Súwret hám skrinshotlar"),
            tr("Nusxalangan rasm va skrinşotlarni ham tarixga saqlaydi. Öçirilsa, saqlangan rasmlar tozalanadi", "Сохраняет скопированные изображения и скриншоты в истории. При выключении они удаляются", "Also saves copied images and screenshots in history. Turning this off deletes saved images", "Kóshirilgen súwret hám skrinshotlardı da tariyxqa saqlaydı. Óshirilse, saqlanǵan súwretler tazalanadı"),
            TypingPrefs.clipImagesOn(context)
        ) { on ->
            TypingPrefs.setClipImages(context, on)
            if (!on) ClipStorage.clearRecentImages(context)
            // Skrinshotlarni avtomatik saqlash uchun galereyaga kirish ruxsati kerak (bir marta so'raladi)
            else if (!MediaAccess.has(context)) MediaAccess.request(context)
        }

        // Lug'at manbalari va litsenziyalar: bosilganda matn ochiladi / yopiladi
        val licText = TextView(context).apply {
            textSize = 11f
            setTextColor(fg)
            setPadding(px(14), px(8), px(14), px(8))
            visibility = GONE
        }
        box.addView(TextView(context).apply {
            text = tr("Litsenziyalar", "Лицензии", "Licenses", "Licenziyalar")
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(fg)
            setPadding(px(14), px(14), px(14), px(14))
            background = com.yulemdokeyboard.WarmBg(night, 16 * d, d)
            setOnClickListener {
                if (licText.text.isEmpty()) licText.text = licenses()
                licText.visibility = if (licText.visibility == VISIBLE) GONE else VISIBLE
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        box.addView(licText, LinearLayout.LayoutParams(-1, -2))
    }

    private fun licenses(): String = listOf("NOTICE.txt", "LICENSE-MIT-sozlik.txt", "LICENSE-GPL-3_0.txt")
        .joinToString("\n\n") { name ->
            try {
                context.assets.open("dict/$name").bufferedReader().use { it.readText() }
            } catch (_: Exception) { "" }
        }
}
