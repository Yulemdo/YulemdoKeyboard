package com.yulemdokeyboard.editor

import android.content.ClipData
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import android.content.res.ColorStateList
import com.yulemdokeyboard.AppStrings
import com.yulemdokeyboard.StyledDialog
import com.yulemdokeyboard.Ui
import com.yulemdokeyboard.model.KeyData
import com.yulemdokeyboard.model.KeyboardLayout
import com.yulemdokeyboard.model.Languages
import com.yulemdokeyboard.model.LayoutStorage
import com.yulemdokeyboard.model.SpecialCodes
import com.yulemdokeyboard.model.blankLayout

/**
 * Klaviatura muharriri. Yuqoridagi til tugmalari orqali istalgan tilning (uz, kaa, en, ru)
 * layoutini tanlab tahrirlash mumkin. Har bir til uchun layout alohida saqlanadi.
 */
class LayoutEditorActivity : AppCompatActivity() {

    private lateinit var gridView: EditorGridView
    private lateinit var btnUndo: View
    private lateinit var btnRedo: View
    private lateinit var btnSave: Button
    private lateinit var langBar: LinearLayout
    private lateinit var palette: LinearLayout
    private lateinit var palTabs: LinearLayout
    private lateinit var titleSub: TextView
    private lateinit var gridInfo: TextView

    private var curLang = Languages.UZ
    private var baseSig = ""
    private var symDeleteMode = false
    private var curPage = 0            // 0 - harflar (tanlangan til), 1 - Belgilar 1, 2 - Belgilar 2
    private var palTab = 0             // palitradagi tanlangan bo'lim
    private lateinit var pageBar: LinearLayout
    private lateinit var paletteScroll: ScrollView
    private lateinit var enabledSwitch: SwitchCompat
    private lateinit var rowsLabel: TextView
    private lateinit var colsLabel: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun tr(uz: String, ru: String, en: String, kaa: String): String =
        when (AppStrings.getLang(this)) {
            AppStrings.RU -> ru
            AppStrings.EN -> en
            AppStrings.KAA -> kaa
            else -> AppStrings.uzFor(AppStrings.getLang(this), uz)
        }

    // ===== Palitra tarkibi =====
    private val latin = ('a'..'z').map { it.toString() }
    private val cyrillic = listOf(
        "й", "ц", "у", "к", "е", "ё", "н", "г", "ш", "щ", "з", "х", "ъ",
        "ф", "ы", "в", "а", "п", "р", "о", "л", "д", "ж", "э",
        "я", "ч", "с", "м", "и", "т", "ь", "б", "ю"
    )
    private val uzExtra = listOf("ö", "ğ", "ç", "ş", "\u02BC", "ng")
    private val uz2Extra = listOf("o\u02BB", "g\u02BB", "\u02BC", "ng")
    private val kaaExtra = listOf("\u00E1", "\u01F5", "\u00ED", "\u0144", "\u00F3", "\u00FA")
    private val specials = listOf(
        SpecialCodes.SHIFT, SpecialCodes.BACKSPACE, SpecialCodes.ENTER,
        SpecialCodes.SPACE, SpecialCodes.SYMBOLS, SpecialCodes.LANG_SWITCH
    )
    private val digits = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    private val punct = listOf(",", ".", "!", "?", "-", "@", "#", "%", "&", "(", ")")

    private fun sectionsFor(lang: String): List<Pair<String, List<String>>> {
        val out = mutableListOf<Pair<String, List<String>>>()
        when (lang) {
            Languages.RU -> out.add(tr("Harflar", "Буквы", "Letters", "Háripler") to cyrillic)
            Languages.UZC -> {
                out.add(tr("Harflar", "Буквы", "Letters", "Háripler") to cyrillic)
                out.add(tr("Özbekka xos", "Узбекские", "Uzbek letters", "Ózbekshe") to listOf("ў", "қ", "ғ", "ҳ"))
            }
            Languages.UZ -> {
                out.add(tr("Harflar", "Буквы", "Letters", "Háripler") to latin)
                out.add(tr("Özbekka xos", "Узбекские", "Uzbek letters", "Ózbekshe") to uzExtra)
            }
            Languages.UZ2 -> {
                out.add(tr("Harflar", "Буквы", "Letters", "Háripler") to latin)
                out.add(tr("Özbekka xos", "Узбекские", "Uzbek letters", "Ózbekshe") to uz2Extra)
            }
            Languages.KAA -> {
                out.add(tr("Harflar", "Буквы", "Letters", "Háripler") to latin)
                out.add(tr("Qaraqalpaqqa xos", "Каракалпакские", "Karakalpak letters", "Qaraqalpaqsha") to kaaExtra)
            }
            else -> out.add(tr("Harflar", "Буквы", "Letters", "Háripler") to latin)
        }
        out.add(tr("Tugmalar", "Клавиши", "Keys", "Túymeler") to specials)
        out.add(tr("Raqamlar", "Цифры", "Digits", "Sanlar") to digits)
        out.add(tr("Belgilar", "Знаки", "Symbols", "Belgiler") to punct)
        return out
    }

    private fun label(t: String) = TextView(this).apply {
        text = t.uppercase()
        setTextColor(Ui.TEXT_SECONDARY)
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.1f
    }

    private fun iconButton(type: EdIcon.Type, onClick: () -> Unit): EdIcon = EdIcon(this, type).apply {
        background = Ui.glass(this@LayoutEditorActivity, 14)
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun showHelp() {
        val lines = listOf(
            tr("1. Palitradagi tugmaga bossangiz, u birinçi böş katakka qöşiladi.",
                "1. Нажмите на клавишу в палитре — она добавится в первую свободную клетку.",
                "1. Tap a key in the palette to add it to the first free cell.",
                "1. Palitradaǵí túymeni bassańíz, ol birinshi bos katekke qosíladí."),
            tr("2. Palitradagi tugmani bosib turib, kerakli katakka sudrab taşlang.",
                "2. Удерживайте клавишу в палитре и перетащите в нужную клетку.",
                "2. Hold a palette key and drag it to the cell you want.",
                "2. Palitradaǵí túymeni uslap, kerekli katekke sürip taslań."),
            tr("3. Tördagi tugmani bosib turib sudrasangiz, boşqa katakka köçadi.",
                "3. Удерживайте клавишу в сетке и перетащите — она переместится.",
                "3. Hold a key on the grid and drag it to move it.",
                "3. Torda túymeni uslap sürseńiz, basqa katekke kóshedi."),
            tr("4. Tördagi tugmaga bir marta bossangiz, u öçadi. «Ortga» tugmasi uni qaytaradi.",
                "4. Нажатие на клавишу в сетке удаляет её. Кнопка «Назад» вернёт её.",
                "4. Tap a key on the grid to remove it. Undo brings it back.",
                "4. Tordaǵí túymeni bassańíz óshedi. «Artqa» túymesi qaytaradí.")
        )
        StyledDialog.Builder(this)
            .title(tr("Yöriqnoma", "Справка", "How to use", "Qollanba"))
            .message(lines.joinToString("\n\n"))
            .button("OK", primary = true)
            .show()
    }

    /** Status satri: joriy til/sahifa + saqlanganlik holati; tugma soni; "Saqlaş" tugmasi faolligi. */
    private fun refreshStatus() {
        if (!::titleSub.isInitialized || !::gridView.isInitialized) return
        val dirty = isDirty()
        titleSub.text = currentTitle() + "  ·  " + (if (dirty) "● " + tr("Saqlanmagan", "Не сохранено", "Unsaved", "Saqlanbaǵan")
        else "✓ " + tr("Saqlangan", "Сохранено", "Saved", "Saqlanǵan"))
        gridInfo.text = "${gridView.exportKeys().size} " + tr("tugma", "клавиш", "keys", "túyme") + "  ·  ${gridView.rows}×${gridView.cols}"
        if (::btnSave.isInitialized) btnSave.alpha = if (dirty) 1f else 0.55f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.appBackground(this@LayoutEditorActivity)
            setPadding(dp(12), dp(16), dp(12), dp(10))
        }

        // ===== Yuqori panel: orqaga · sarlavha + holat · yo'riqnoma · rejim =====
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(iconButton(EdIcon.Type.BACK) { confirmLeave { finish() } }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        titles.addView(TextView(this).apply {
            text = AppStrings.pack(AppStrings.getLang(this@LayoutEditorActivity)).editorBtn
            setTextColor(Ui.TEXT_PRIMARY)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        })
        titleSub = TextView(this).apply {
            setTextColor(Ui.TEXT_SECONDARY)
            textSize = 12f
            maxLines = 1
        }
        titles.addView(titleSub)
        bar.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconButton(EdIcon.Type.HELP) { showHelp() }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(6) })
        bar.addView(Ui.themeToggle(this), LinearLayout.LayoutParams(dp(40), dp(40)))
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(48)))

        // ===== Til tanlash =====
        langBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val langScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(langBar)
        }
        root.addView(langScroll, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(10) })

        // ===== Sahifa: segmentli tanlagich (harflar / belgilar 1 / belgilar 2) =====
        pageBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.glass(this@LayoutEditorActivity, 14)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        root.addView(pageBar, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })

        // ===== Sozlamalar (yig'iladigan): qator/ustun soni va tilni klaviaturada yoqish =====
        rowsLabel = TextView(this)
        colsLabel = TextView(this)
        fun stepBtn(t: String, onClick: () -> Unit) = TextView(this).apply {
            text = t; textSize = 18f; gravity = Gravity.CENTER
            setTextColor(Ui.TEXT_PRIMARY); typeface = Typeface.DEFAULT_BOLD
            background = Ui.glass(this@LayoutEditorActivity, 10)
            setOnClickListener { onClick() }
        }
        fun stepper(title: String, value: TextView, minus: () -> Unit, plus: () -> Unit): View {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            r.addView(TextView(this).apply { text = title; setTextColor(Ui.TEXT_PRIMARY); textSize = 14f },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(stepBtn("−", minus), LinearLayout.LayoutParams(dp(38), dp(36)))
            value.apply { gravity = Gravity.CENTER; setTextColor(Ui.TEXT_PRIMARY); textSize = 15f; typeface = Typeface.DEFAULT_BOLD }
            r.addView(value, LinearLayout.LayoutParams(dp(46), ViewGroup.LayoutParams.WRAP_CONTENT))
            r.addView(stepBtn("+", plus), LinearLayout.LayoutParams(dp(38), dp(36)))
            return r
        }
        enabledSwitch = SwitchCompat(this).apply {
            textSize = 14f
            setTextColor(Ui.TEXT_PRIMARY)
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Ui.ACCENT, Ui.TEXT_SECONDARY)
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Ui.withAlpha(Ui.ACCENT, 0x66), Ui.RIM)
            )
        }
        val settingsBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.glass(this@LayoutEditorActivity, 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            visibility = View.GONE
        }
        settingsBody.addView(stepper(tr("Qatorlar", "Строки", "Rows", "Qatarlar"), rowsLabel, { resize(-1, 0) }, { resize(1, 0) }),
            LinearLayout.LayoutParams(-1, dp(40)))
        settingsBody.addView(stepper(tr("Ustunlar", "Столбцы", "Columns", "Ustínlar"), colsLabel, { resize(0, -1) }, { resize(0, 1) }),
            LinearLayout.LayoutParams(-1, dp(40)))
        settingsBody.addView(enabledSwitch, LinearLayout.LayoutParams(-1, dp(44)))

        val chevron = TextView(this).apply {
            text = "▾"; textSize = 14f; setTextColor(Ui.TEXT_SECONDARY); gravity = Gravity.CENTER
        }
        val settingsHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.glass(this@LayoutEditorActivity, 12)
            setPadding(dp(14), 0, dp(14), 0)
            isClickable = true
            setOnClickListener {
                val open = settingsBody.visibility != View.VISIBLE
                settingsBody.visibility = if (open) View.VISIBLE else View.GONE
                chevron.text = if (open) "▴" else "▾"
            }
        }
        settingsHeader.addView(TextView(this).apply {
            text = tr("Sozlamalar", "Параметры", "Settings", "Sazlawlar")
            setTextColor(Ui.TEXT_PRIMARY); textSize = 14f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        settingsHeader.addView(TextView(this).apply {
            text = tr("qator · ustun · globus", "строки · столбцы · глобус", "rows · columns · globe", "qatar · ustín · globus")
            setTextColor(Ui.TEXT_SECONDARY); textSize = 11f
            setPadding(0, 0, dp(10), 0)
        })
        settingsHeader.addView(chevron)
        root.addView(settingsHeader, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
        root.addView(settingsBody, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })

        // ===== Joylashuv (to'r) =====
        val gridHead = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        gridHead.addView(label(tr("Joylaşuv", "Раскладка", "Layout", "Jaylasíw")),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        gridInfo = TextView(this).apply { setTextColor(Ui.TEXT_SECONDARY); textSize = 11f }
        gridHead.addView(gridInfo)
        root.addView(gridHead, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12); bottomMargin = dp(4) })

        gridView = EditorGridView(this).apply { background = Ui.glass(this@LayoutEditorActivity, 12) }
        root.addView(gridView, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ===== Palitra: bo'limlar (tab) + tanlangan bo'lim tugmalari =====
        root.addView(label(tr("Tugmalar palitrasi", "Палитра клавиш", "Key palette", "Túymeler palitrasí")),
            LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        palTabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val palTabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(palTabs)
        }
        root.addView(palTabScroll, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(6) })

        palette = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        paletteScroll = ScrollView(this).apply {
            addView(palette)
            setOnDragListener { _, e -> handlePaletteDrag(e) }   // tugmani palitra ustiga tashlash = o'chirish
        }
        root.addView(paletteScroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })

        // ===== Pastki harakatlar paneli: ortga / oldinga · standart · saqlash =====
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        btnUndo = iconButton(EdIcon.Type.UNDO) { gridView.undo(); updateUndoRedoState() }
        btnRedo = iconButton(EdIcon.Type.REDO) { gridView.redo(); updateUndoRedoState() }
        actions.addView(btnUndo, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(6) })
        actions.addView(btnRedo, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(10) })
        fun action(label: String, fire: Boolean, w: Float): Button =
            Ui.button(this, label, fire).also {
                it.minHeight = 0
                it.minimumHeight = 0
                it.setPadding(0, 0, 0, 0)
                it.textSize = 14f
                actions.addView(it, LinearLayout.LayoutParams(0, dp(46), w).apply { marginStart = dp(3); marginEnd = dp(3) })
            }
        val btnReset = action(tr("Standart", "Сброс", "Reset", "Standart"), false, 1f)
        btnSave = action(tr("Saqlaş", "Сохранить", "Save", "Saqlaw"), true, 1.4f)
        root.addView(actions, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        setContentView(root)

        // Orqaga tugmasi ham xuddi shu popup'ni ochadi
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { confirmLeave { finish() } }
        })

        gridView.onHistoryChanged = { updateUndoRedoState() }

        btnReset.setOnClickListener {
            val def = if (curPage == 0) LayoutStorage.defaultLayoutFor(curLang) else LayoutStorage.defaultSymbolsLayout(curPage)
            gridView.setGrid(def.rows, def.cols)
            gridView.replaceKeys(def.keys)
            updateUndoRedoState()
            updateSizeLabels()
            toast(tr("Standart joylaşuv tiklandi. Saqlaş uçun «Saqlaş» tugmasini bosing",
                "Стандартная раскладка восстановлена (нажмите «Сохранить»)",
                "Default layout restored (tap Save to keep it)",
                "Standart jaylasíw tiklendi (saqlaw ushín «Saqlaw»)"))
        }

        btnSave.setOnClickListener { save() }

        val start = LayoutStorage.getLanguage(this).let { if (it in Languages.order) it else Languages.UZ }
        loadLanguage(start)
    }

    // ===== Til almashtirish =====
    private fun selectLang(l: String) {
        if (l == curLang && curPage == 0) return
        confirmLeave { loadLanguage(l) }
    }

    /** Saqlanmagan o'zgarish bo'lsa so'raydi, keyin [then] ni bajaradi. */
    private fun confirmLeave(then: () -> Unit) {
        if (!isDirty()) { then(); return }
        StyledDialog.Builder(this)
            .title(tr("Saqlanmagan özgarişlar", "Несохранённые изменения", "Unsaved changes", "Saqlanbaǵan ózgerisler"))
            .message(currentTitle())
            .button(tr("Saqlaş", "Сохранить", "Save", "Saqlaw"), primary = true) { if (save()) then(); true }
            .button(tr("Saqlamasdan", "Не сохранять", "Discard", "Saqlamastan")) { then(); true }
            .button(tr("Bekor", "Отмена", "Cancel", "Biykar"))
            .stacked()
            .show()
    }

    // ===== O'z til yaratish / o'chirish =====
    private fun promptNewLanguage() {
        confirmLeave {
            val input = EditText(this).apply {
                setSingleLine()
                hint = tr("Til nomi (masalan: Mening tilim)", "Название языка", "Language name", "Til atí")
                setHintTextColor(Ui.TEXT_SECONDARY)
                setTextColor(Ui.TEXT_PRIMARY)
                textSize = 16f
                background = Ui.glass(this@LayoutEditorActivity, 16)
                setPadding(dp(18), dp(14), dp(18), dp(14))
            }
            StyledDialog.Builder(this)
                .title(tr("Yangi til", "Новый язык", "New language", "Taza til"))
                .view(input)
                .button(tr("Bekor", "Отмена", "Cancel", "Biykar"))
                .button("OK", primary = true) {
                    val name = input.text.toString().trim()
                    if (name.isEmpty()) {
                        toast(tr("Nom yozing", "Введите название", "Enter a name", "Atín jazíń"))
                        false
                    } else {
                        chooseTemplate(name)
                        true
                    }
                }
                .show()
        }
    }

    private fun chooseTemplate(name: String) {
        val labels = arrayOf(
            tr("Böş (0 dan boşlaş)", "Пустая (с нуля)", "Blank (from scratch)", "Bos (0 den)")
        ) + Languages.builtin.map { tr("Nusxa: ", "Копия: ", "Copy of: ", "Nusqa: ") + Languages.nativeName(it) }
        val b = StyledDialog.Builder(this)
            .title(tr("Boşlanğiç joylaşuv", "Начальная раскладка", "Starting layout", "Baslanǵísh jaylasíw"))
        labels.forEachIndexed { i, label ->
            b.item(label) {
                val layout = if (i == 0) blankLayout(name) else {
                    val src = LayoutStorage.getLayoutFor(this, Languages.builtin[i - 1])
                    KeyboardLayout(name, src.rows, src.cols, src.keys.map { it.copy() }.toMutableList())
                }
                val id = LayoutStorage.addCustomLanguage(this, name, layout)
                loadLanguage(id)
            }
        }
        b.show()
    }

    private fun confirmDeleteLanguage(id: String) {
        StyledDialog.Builder(this)
            .title(Languages.nativeName(id))
            .message(tr("Bu til va uning joylaşuvi öçiriladi.", "Этот язык и его раскладка будут удалены.",
                "This language and its layout will be deleted.", "Bul til hám oníń jaylasíwí óshiriledi."))
            .button(tr("Bekor", "Отмена", "Cancel", "Biykar"))
            .button(tr("Öçiriş", "Удалить", "Delete", "Óshiriw"), primary = true) {
                val wasCurrent = id == curLang
                LayoutStorage.deleteCustomLanguage(this, id)
                if (wasCurrent) loadLanguage(Languages.UZ) else renderLangBar()
                true
            }
            .show()
    }

    // ===== Qator / ustun =====
    private fun resize(dr: Int, dc: Int) {
        val keys = gridView.exportKeys()
        val nr = gridView.rows + dr
        val nc = gridView.cols + dc
        if (nr < 2 || nr > 6 || nc < 4 || nc > 14) return
        if (dr < 0 && keys.any { it.row >= nr } || dc < 0 && keys.any { it.col >= nc }) {
            toast(tr("Avval oxirgi qator yoki ustundagi tugmalarni olib taşlang",
                "Сначала уберите клавиши из последней строки/столбца",
                "Remove the keys in the last row/column first",
                "Aldín sońǵí qatar/ustíndaǵí túymelerdi alíp taslań"))
            return
        }
        gridView.setGrid(nr, nc)
        updateSizeLabels()
    }

    /** Joriy tilning "klaviaturada yoqilgan" holatini ko'rsatadi; o'zgartirilsa darhol saqlanadi. */
    private fun updateEnabledSwitch() {
        val l = curLang
        enabledSwitch.setOnCheckedChangeListener(null)
        enabledSwitch.text = tr("Klaviaturada yoniq (globus tugmasi)", "Включён в клавиатуре (кнопка глобуса)",
            "Enabled on the keyboard (globe key)", "Klaviaturada qosílǵan (globus túymesi)")
        enabledSwitch.isChecked = l in LayoutStorage.getEnabledLanguages(this)
        enabledSwitch.setOnCheckedChangeListener { v, checked ->
            if (!LayoutStorage.setLanguageEnabled(this, l, checked)) {
                v.setOnCheckedChangeListener(null)
                v.isChecked = true
                updateEnabledSwitch()
                toast(tr("Kamida bitta til yoniq qolişi kerak", "Должен остаться хотя бы один язык",
                    "At least one language must stay on", "Keminde bir til qosílǵan bolíwí kerek"))
            }
        }
    }

    private fun updateSizeLabels() {
        rowsLabel.text = "${gridView.rows}"
        colsLabel.text = "${gridView.cols}"
        refreshStatus()
    }

    private fun loadLanguage(lang: String) = loadTarget(lang, 0)

    private fun loadTarget(lang: String, page: Int) {
        curLang = lang
        curPage = page
        palTab = 0
        val layout = if (page == 0) LayoutStorage.getLayoutFor(this, lang)
                     else LayoutStorage.getSymbolsLayout(this, page)
        gridView.setGrid(layout.rows, layout.cols)
        gridView.loadKeys(layout.keys)
        baseSig = fullSig()
        updateSizeLabels()
        enabledSwitch.visibility = if (page == 0) View.VISIBLE else View.GONE
        updateEnabledSwitch()
        renderLangBar()
        renderPageBar()
        renderPalette()
        updateUndoRedoState()
    }

    private fun pageName(p: Int) = when (p) {
        1 -> tr("Belgilar 1", "Символы 1", "Symbols 1", "Belgiler 1")
        2 -> tr("Belgilar 2", "Символы 2", "Symbols 2", "Belgiler 2")
        3 -> tr("Belgilar 3", "Символы 3", "Symbols 3", "Belgiler 3")
        else -> tr("Harflar", "Буквы", "Letters", "Háripler")
    }

    private fun currentTitle() =
        if (curPage == 0) Languages.nativeName(curLang) else pageName(curPage)

    private fun renderPageBar() {
        pageBar.removeAllViews()
        for (p in 0..3) {
            val sel = p == curPage
            pageBar.addView(TextView(this).apply {
                val custom = p != 0 && LayoutStorage.hasCustomSymbols(this@LayoutEditorActivity, p)
                text = pageName(p) + if (custom) " •" else ""
                textSize = 12f
                gravity = Gravity.CENTER
                maxLines = 1
                setTextColor(if (sel) Ui.BG else Ui.TEXT_PRIMARY)
                typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = if (sel) GradientDrawable().apply {
                    cornerRadius = dp(11).toFloat()
                    setColor(Ui.ACCENT)
                } else null
                isClickable = true
                setOnClickListener {
                    if (p != curPage) confirmLeave { loadTarget(curLang, p) }
                }
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun signature(keys: List<KeyData>): String =
        keys.sortedWith(compareBy({ it.row }, { it.col }))
            .joinToString(";") { "${it.row},${it.col},${it.code},${it.width}" }

    private fun fullSig() = "${gridView.rows}x${gridView.cols}|" + signature(gridView.exportKeys())

    private fun isDirty() = fullSig() != baseSig

    private fun save(): Boolean {
        val keys = gridView.exportKeys()
        if (keys.isEmpty()) {
            toast(tr("Avval kamida bitta tugmani joylaştiring", "Сначала добавьте хотя бы одну клавишу",
                "Add at least one key first", "Aldín keminde bir túyme jaylastíríń"))
            return false
        }
        if (curPage != 0) {
            // Belgilar sahifasidan harflarga qaytish tugmasi (ABC) bo'lmasa klaviatura qotib qoladi
            if (keys.none { it.code == SpecialCodes.LETTERS }) {
                toast(tr("«ABC» tugmasini qoldiring: usiz harflarga qaytib bölmaydi",
                    "Оставьте клавишу «ABC» — без неё не вернуться к буквам",
                    "Keep the “ABC” key, otherwise you can't get back to letters",
                    "«ABC» túymesin qaldíríń — onsíz háriplerge qaytíp bolmaydí"))
                return false
            }
            val def = LayoutStorage.defaultSymbolsLayout(curPage)
            if (signature(keys) == signature(def.keys)) LayoutStorage.clearSymbolsLayout(this, curPage)
            else LayoutStorage.saveSymbolsLayout(
                this, curPage, KeyboardLayout(pageName(curPage), gridView.rows, gridView.cols, keys.toMutableList())
            )
        } else {
            val def = LayoutStorage.defaultLayoutFor(curLang)
            if (signature(keys) == signature(def.keys)) {
                LayoutStorage.clearCustomLayout(this, curLang)   // standartga teng - custom kerak emas
            } else {
                LayoutStorage.saveCustomLayout(
                    this, curLang,
                    KeyboardLayout(Languages.nativeName(curLang), gridView.rows, gridView.cols, keys.toMutableList())
                )
            }
        }
        baseSig = fullSig()
        renderLangBar()
        renderPageBar()
        refreshStatus()
        toast(tr("Saqlandi! Klaviatura endi şu joylaşuvdan foydalanadi.", "Сохранено! Раскладка применена.",
            "Saved! The keyboard now uses this layout.", "Saqlandí! Endi klaviaturada usí jaylasíw isleydi."))
        return true
    }

    // ===== UI qismlari =====
    private fun renderLangBar() {
        langBar.removeAllViews()
        Languages.order.forEach { l ->
            val sel = l == curLang && curPage == 0
            val custom = LayoutStorage.hasCustomLayout(this, l)
            val tv = TextView(this).apply {
                text = Languages.nativeName(l) + if (custom) " •" else ""
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                setTextColor(if (sel) Ui.ACCENT else Ui.TEXT_PRIMARY)
                typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = Ui.glass(this@LayoutEditorActivity, 16, accent = sel)
                setOnClickListener { selectLang(l) }
                if (!Languages.isBuiltin(l)) setOnLongClickListener { confirmDeleteLanguage(l); true }
            }
            langBar.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, -1).apply {
                marginEnd = dp(6)
            })
        }
        langBar.addView(TextView(this).apply {
            text = "＋ " + tr("Yangi til", "Новый язык", "New language", "Taza til")
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            setTextColor(Ui.ACCENT)
            background = Ui.glass(this@LayoutEditorActivity, 16)
            setOnClickListener { promptNewLanguage() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, -1))
    }

    /** To'rdagi tugma palitra ustiga sudrab tashlansa o'chadi. */
    private fun handlePaletteDrag(e: DragEvent): Boolean {
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> return true
            DragEvent.ACTION_DROP -> {
                if (gridView.removeIfPlaced(e.localState)) updateUndoRedoState()
                return true
            }
        }
        return true
    }

    /** keepScroll = true bo'lsa palitra qayta chizilganda scroll joyida qoladi. */
    private fun renderPalette(keepScroll: Boolean = false) {
        val y = if (keepScroll) paletteScroll.scrollY else 0
        renderPaletteInner()
        if (keepScroll) paletteScroll.post { paletteScroll.scrollTo(0, y) }
    }

    private fun renderPaletteInner() {
        palette.removeAllViews()
        palTabs.removeAllViews()
        val chip = dp(44)
        val m = dp(2)
        val avail = resources.displayMetrics.widthPixels - dp(24)
        val colCount = (avail / (chip + 2 * m)).coerceAtLeast(4)

        val secs = when {
            curPage != 0 -> sectionsForSymbols()
            Languages.isBuiltin(curLang) -> sectionsFor(curLang)
            else -> sectionsForCustom()
        }
        val myTitle = tr("Mening belgilarim", "Мои символы", "My symbols", "Meniń belgilerim")
        val titles = secs.map { it.first } + myTitle
        if (palTab !in titles.indices) palTab = 0

        // Bo'limlar (tab) qatori
        titles.forEachIndexed { i, t ->
            val sel = i == palTab
            palTabs.addView(TextView(this).apply {
                text = t
                textSize = 13f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(14), 0, dp(14), 0)
                setTextColor(if (sel) Ui.BG else Ui.TEXT_PRIMARY)
                typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = if (sel) GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Ui.ACCENT)
                } else Ui.glass(this@LayoutEditorActivity, 16)
                setOnClickListener {
                    if (palTab != i) { palTab = i; symDeleteMode = false; renderPalette(); paletteScroll.scrollTo(0, 0) }
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, -1).apply { marginEnd = dp(6) })
        }

        if (palTab == secs.size) { renderMySymbols(chip, m, colCount); return }

        val codes = secs[palTab].second
        val grid = GridLayout(this).apply { columnCount = colCount }
        codes.forEach { code ->
            val name = editorName(keyFromCode(code))
            val tv = TextView(this).apply {
                text = name
                setTextColor(Ui.TEXT_PRIMARY)
                background = Ui.glass(this@LayoutEditorActivity, 10)
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
                textSize = if (name.length > 2) 10f else 15f
                // tap: birinchi bo'sh katakka qo'shadi
                setOnClickListener {
                    if (!gridView.addKey(keyFromCode(code))) {
                        toast(tr("Joy qolmadi", "Сетка заполнена", "Grid is full", "Tor tolǵan"))
                    }
                    updateUndoRedoState()
                }
                // uzoq bosish: sudrab tashlash
                setOnLongClickListener { v ->
                    v.startDragAndDrop(ClipData.newPlainText("key", code), View.DragShadowBuilder(v), null, 0)
                    true
                }
            }
            grid.addView(tv, GridLayout.LayoutParams().apply {
                width = chip; height = chip
                setMargins(m, m, m, m)
            })
        }
        palette.addView(grid)
    }

    private fun sectionTitle(t: String) = TextView(this).apply {
        text = t
        setTextColor(Ui.TEXT_SECONDARY)
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(3), dp(8), dp(3), dp(2))
    }

    /** Belgilar sahifalari uchun palitra. */
    private fun sectionsForSymbols(): List<Pair<String, List<String>>> = listOf(
        tr("Tugmalar", "Клавиши", "Keys", "Túymeler") to listOf(
            SpecialCodes.BACKSPACE, SpecialCodes.ENTER, SpecialCodes.SPACE,
            SpecialCodes.LETTERS, SpecialCodes.SYMBOLS1, SpecialCodes.SYMBOLS2, SpecialCodes.SYMBOLS3, SpecialCodes.LANG_SWITCH
        ),
        tr("Raqamlar", "Цифры", "Digits", "Sanlar") to digits,
        tr("Belgilar", "Знаки", "Symbols", "Belgiler") to symbolChars
    )

    private val symbolChars = listOf(
        "-", "+", "=", "_", "*", "/", "\\", "|", "&", "@", "#", "$", "%", "€", "£", "¥", "₽", "₴", "₸", "¢",
        "(", ")", "[", "]", "{", "}", "<", ">", "\"", "'", "`", "~", "^", ":", ";", ",", ".", "!", "?", "…",
        "•", "√", "π", "÷", "×", "§", "∆", "°", "±", "∞", "™", "©", "®", "✓", "‰", "¶", "†", "‡", "≈", "≠", "≤", "≥"
    )

    /** O'z til uchun: lotin + kirill + maxsus tugmalar + raqam/belgilar (hammasi tanlab olinadi). */
    private fun sectionsForCustom(): List<Pair<String, List<String>>> = listOf(
        tr("Lotin", "Латиница", "Latin", "Latín") to latin,
        tr("Kirill", "Кириллица", "Cyrillic", "Kirill") to cyrillic,
        tr("Tugmalar", "Клавиши", "Keys", "Túymeler") to specials,
        tr("Raqamlar", "Цифры", "Digits", "Sanlar") to digits,
        tr("Belgilar", "Знаки", "Symbols", "Belgiler") to punct
    )

    /** Belgilarni "bo'sh joy bilan ajratilgan" bo'lsa shu bo'yicha, aks holda harf-harf ajratadi. */
    private fun parseSymbols(s: String): List<String> {
        val t = s.trim()
        if (t.isEmpty()) return emptyList()
        if (t.any { it.isWhitespace() }) return t.split(Regex("\\s+")).filter { it.isNotEmpty() && it.length <= 12 }
        val bi = java.text.BreakIterator.getCharacterInstance()
        bi.setText(t)
        val out = mutableListOf<String>()
        var st = bi.first()
        var en = bi.next()
        while (en != java.text.BreakIterator.DONE) { out.add(t.substring(st, en)); st = en; en = bi.next() }
        return out
    }

    /** "Mening belgilarim": paste qilib o'z belgilarini qo'shish (barcha tillar uchun umumiy). */
    private fun renderMySymbols(chip: Int, m: Int, colCount: Int) {
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(sectionTitle(tr("Mening belgilarim", "Мои символы", "My symbols", "Meniń belgilerim")),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val mine = LayoutStorage.getMySymbols(this)
        if (mine.isNotEmpty()) {
            head.addView(TextView(this).apply {
                text = (if (symDeleteMode) "✓ " else "✕ ") + tr("Öçiriş", "Удаление", "Delete mode", "Óshiriw")
                textSize = 11f
                setTextColor(if (symDeleteMode) Ui.ACCENT else Ui.TEXT_SECONDARY)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = Ui.glass(this@LayoutEditorActivity, 10, accent = symDeleteMode)
                setOnClickListener { symDeleteMode = !symDeleteMode; renderPalette(true) }
            })
        }
        palette.addView(head)

        // paste maydoni
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val input = EditText(this).apply {
            hint = tr("Belgilarni şu yerga qöyib (paste) qiling", "Вставьте символы сюда", "Paste your symbols here", "Belgilerdi usí jerge paste etiń")
            setHintTextColor(Ui.withAlpha(Ui.TEXT_SECONDARY, 0xAA))
            setTextColor(Ui.TEXT_PRIMARY)
            textSize = 14f
            maxLines = 2
            setOnDragListener { _, e -> handlePaletteDrag(e) }   // matn maydoniga tushsa ham belgi yozilmaydi, o'chadi
            background = Ui.glass(this@LayoutEditorActivity, 10)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = tr("Qöşiş", "Добавить", "Add", "Qosíw")
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Ui.ACCENT)
            background = Ui.fire(this@LayoutEditorActivity, 10)
            setOnClickListener {
                val list = parseSymbols(input.text.toString())
                if (list.isEmpty()) {
                    toast(tr("Avval belgilarni maydonga qöying", "Сначала вставьте символы", "Paste some symbols first", "Aldín belgilerdi paste etiń"))
                } else {
                    LayoutStorage.addMySymbols(this@LayoutEditorActivity, list)
                    symDeleteMode = false
                    renderPalette(true)
                }
            }
        }, LinearLayout.LayoutParams(dp(76), dp(40)).apply { marginStart = dp(6) })
        palette.addView(row, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (mine.isEmpty()) return
        val grid = GridLayout(this).apply { columnCount = colCount }
        mine.forEach { sym ->
            val tv = TextView(this).apply {
                text = sym
                setTextColor(Ui.TEXT_PRIMARY)
                background = Ui.glass(this@LayoutEditorActivity, 10)
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
                textSize = if (sym.length > 2) 10f else 15f
                if (symDeleteMode) {
                    // o'chirish rejimida chip qizg'ish ko'rinadi
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(Ui.withAlpha(Ui.TEXT_PRIMARY, 0x22))
                        setStroke(dp(1), Ui.TEXT_PRIMARY)
                    }
                }
                setOnClickListener { v ->
                    if (symDeleteMode) {
                        // faqat shu chipni olib tashlaymiz (palitra qayta chizilmaydi, scroll joyida qoladi)
                        LayoutStorage.removeMySymbol(this@LayoutEditorActivity, sym)
                        grid.removeView(v)
                        if (grid.childCount == 0) {
                            symDeleteMode = false
                            renderPalette(true)
                        }
                    } else {
                        if (!gridView.addKey(keyFromCode(sym))) toast(tr("Joy qolmadi", "Сетка заполнена", "Grid is full", "Tor tolǵan"))
                        updateUndoRedoState()
                    }
                }
                setOnLongClickListener { v ->
                    if (symDeleteMode) return@setOnLongClickListener true
                    v.startDragAndDrop(ClipData.newPlainText("key", sym), View.DragShadowBuilder(v), null, 0)
                    true
                }
            }
            grid.addView(tv, GridLayout.LayoutParams().apply { width = chip; height = chip; setMargins(m, m, m, m) })
        }
        palette.addView(grid)
    }

    private fun updateUndoRedoState() {
        if (!::btnUndo.isInitialized) return
        btnUndo.alpha = if (gridView.canUndo()) 1f else 0.35f
        btnUndo.isEnabled = gridView.canUndo()
        btnRedo.alpha = if (gridView.canRedo()) 1f else 0.35f
        btnRedo.isEnabled = gridView.canRedo()
        refreshStatus()
    }

    private fun toast(s: String) = StyledDialog.toast(this, s)
}


/** Muharrir uchun chiziqli ikonkalar: orqaga, ortga (undo), oldinga (redo), yo'riqnoma. */
private class EdIcon(context: Context, val type: Type) : View(context) {
    enum class Type { BACK, UNDO, REDO, HELP }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2.1f
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 13f
    }

    override fun onDraw(c: Canvas) {
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val s = side * 0.56f
        c.save()
        c.translate((width - s) / 2f, (height - s) / 2f)
        c.scale(s / 24f, s / 24f)
        stroke.color = Ui.TEXT_PRIMARY
        txt.color = Ui.TEXT_PRIMARY
        when (type) {
            Type.BACK -> {
                c.drawLine(4.5f, 12f, 19.5f, 12f, stroke)
                c.drawPath(Path().apply { moveTo(11f, 5.5f); lineTo(4.5f, 12f); lineTo(11f, 18.5f) }, stroke)
            }
            Type.UNDO, Type.REDO -> {
                if (type == Type.REDO) c.scale(-1f, 1f, 12f, 12f)
                c.drawPath(Path().apply {
                    moveTo(4.5f, 11f); lineTo(14f, 11f)
                    cubicTo(19.5f, 11f, 19.5f, 19.5f, 14f, 19.5f)
                    lineTo(8f, 19.5f)
                }, stroke)
                c.drawPath(Path().apply { moveTo(9f, 6f); lineTo(4.5f, 11f); lineTo(9f, 16f) }, stroke)
            }
            Type.HELP -> {
                c.drawCircle(12f, 12f, 9f, stroke)
                c.drawText("?", 12f, 16.6f, txt)
            }
        }
        c.restore()
    }
}
