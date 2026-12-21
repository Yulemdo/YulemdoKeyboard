package com.yulemdokeyboard.ime

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.exp
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridLayout
import android.widget.ListView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView

/**
 * Qurilmaning o'z emojilarini ko'rsatadigan panel.
 * Faqat shu qurilma shrifti chiza oladigan emojilar ko'rsatiladi (Paint.hasGlyph).
 * Pastki qator: klaviatura ikonkasi (harflarga qaytish), kategoriya ikonkalari
 * (oxirgilar, yuzlar, odamlar, hayvonlar, ovqat, faoliyat, sayohat, buyumlar, belgilar, bayroqlar)
 * va o'chirish tugmasi (bosib turilsa ketma-ket o'chiradi).
 */
class EmojiPanel(
    context: Context,
    private val onEmoji: (String) -> Unit,
    private val onBackspace: () -> Unit,
    private val onBack: () -> Unit,
    private val onSearch: () -> Unit = {},
    private val onExitSearch: () -> Unit = {}
) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private val scroll = ScrollView(context)
    private val grids = HashMap<Int, GridLayout>()
    private val tabViews = LinkedHashMap<Int, IconView>()
    private var currentIndex = 0
    private var lang = "uz"
    private var searching = false
    private var query = ""
    private val handler = Handler(Looper.getMainLooper())

    private val night = KeyboardView.isNight(context)
    private val iconColor = if (night) Color.parseColor("#FFFFFF") else Color.parseColor("#000000")
    private val accent = iconColor

    private val prefs = context.getSharedPreferences("yulemdo_emoji", Context.MODE_PRIVATE)

    private val categories: List<List<String>> by lazy {
        EmojiData.categories.map { supported(it.emojis.split(" ").filter { e -> e.isNotBlank() }) }
    }

    // "Hammasi" bo'limi: ~1900 emoji, shuning uchun faqat ko'ringan qatorlar yaratiladi (ListView)
    private val allList = ListView(context).apply {
        divider = null
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        visibility = GONE
    }
    private val browseBox = LinearLayout(context).apply { orientation = VERTICAL; clipChildren = false; clipToPadding = false }
    private val queryText = TextView(context)
    private val closeIcon = IconView(context, IconView.Type.CLOSE, iconColor)
    private val resultsRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val resultsScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(resultsRow, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        visibility = GONE
    }

    init {
        EmojiData.load(context)
        orientation = VERTICAL
        // Pastki bo'limlar panelidagi ikonkalar kattalashganda panel chegarasidan chiqib ketishi uchun kesish o'chiq.
        // Emojilar ro'yxati esa alohida (outline bo'yicha) kesiladi - ular qidiruv paneli ustiga chiqmaydi.
        clipChildren = false
        clipToPadding = false
        setBackgroundColor(KeyboardView.backgroundColorFor(context))
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER
        // Emojilar o'z maydonidan tashqariga (qidiruv paneli va pastki panel ustiga) chiqib ketmasin: qat'iy kesish
        for (v in listOf<View>(scroll, allList)) {
            v.outlineProvider = android.view.ViewOutlineProvider.BOUNDS
            v.clipToOutline = true
        }

        // Qidiruv maydoni (tepada): bossangiz qidiruv rejimi ochiladi
        addView(buildSearchRow(), LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (46 * dp).toInt()))

        browseBox.addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        browseBox.addView(allList, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // ingichka ajratuvchi chiziq
        val line = View(context).apply {
            setBackgroundColor(if (night) Color.parseColor("#33FFFFFF") else Color.parseColor("#1F000000"))
        }
        browseBox.addView(line, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        browseBox.addView(buildBar(), LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (44 * dp).toInt()))
        addView(browseBox, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Qidiruv natijalari: bitta qatorli gorizontal ro'yxat
        addView(resultsScroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (56 * dp).toInt()))

        // oxirgi turgan bo'lim ochiladi
        select(prefs.getInt(KEY_TAB, 0).coerceIn(ALL_INDEX, EmojiData.categories.size - 1))
    }

    // ===== Qidiruv =====
    private fun buildSearchRow(): View {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = com.yulemdokeyboard.GlassDrawable(night, 12 * dp, dp)
            setPadding((6 * dp).toInt(), 0, (2 * dp).toInt(), 0)
            isClickable = true
            setOnClickListener { if (!searching) onSearch() }
        }
        row.addView(IconView(context, IconView.Type.SEARCH, iconColor), LayoutParams((30 * dp).toInt(), (30 * dp).toInt()))
        queryText.apply {
            textSize = 15f
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
            setPadding((4 * dp).toInt(), 0, 0, 0)
        }
        row.addView(queryText, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        closeIcon.apply {
            isClickable = true
            visibility = GONE
            setOnClickListener { com.yulemdokeyboard.Haptics.tick(context); onExitSearch() }
        }
        row.addView(closeIcon, LayoutParams((38 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT))
        updateQueryText()

        return LinearLayout(context).apply {
            // To'liq yopiq fon + shisha (xira) maydon: orqasidan hech narsa ko'rinmaydi, emojilar ustiga chiqmaydi
            setBackgroundColor(KeyboardView.backgroundColorFor(context))
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun searchHint() = when (lang) {
        "ru" -> "Поиск эмодзи"
        "en" -> "Search emoji"
        "kaa" -> "Emoji izlew"
        "uz2" -> "Emoji qidirish"
        "uzc" -> "Эможи қидириш"
        else -> "Emoji qidiriş"
    }

    private fun noResults() = when (lang) {
        "ru" -> "Ничего не найдено"
        "en" -> "Nothing found"
        "kaa" -> "Eshteńe tabılmadı"
        "uz2" -> "Hech narsa topilmadi"
        "uzc" -> "Ҳеч нарса топилмади"
        else -> "Heç narsa topilmadi"
    }

    private fun updateQueryText() {
        if (searching && query.isNotEmpty()) {
            queryText.text = query + "\u2502"
            queryText.setTextColor(iconColor)
        } else {
            queryText.text = searchHint()
            queryText.setTextColor(if (night) Color.parseColor("#8C8C8C") else Color.parseColor("#8A8A8A"))
        }
    }

    fun setLang(l: String) { lang = l; updateQueryText(); (allList.adapter as? BaseAdapter)?.notifyDataSetChanged(); if (searching) renderResults() }

    /** Qidiruv rejimi boshlanadi (klaviatura pastda ko'rinib turadi, yozilgan harflar shu maydonga tushadi). */
    fun beginSearch(l: String) {
        lang = l
        searching = true
        query = ""
        browseBox.visibility = GONE
        resultsScroll.visibility = VISIBLE
        closeIcon.visibility = VISIBLE
        updateQueryText()
        renderResults()
    }

    fun endSearch() {
        searching = false
        query = ""
        browseBox.visibility = VISIBLE
        resultsScroll.visibility = GONE
        closeIcon.visibility = GONE
        updateQueryText()
    }

    fun setQuery(q: String) {
        query = q
        updateQueryText()
        renderResults()
    }

    private fun renderResults() {
        resultsRow.removeAllViews()
        resultsScroll.scrollTo(0, 0)
        val list: List<String> = if (query.isBlank()) {
            val r = getRecent()
            if (r.isNotEmpty()) r else categories[0].take(40)
        } else {
            supported(EmojiSearch.search(query, EmojiData.categories.map { it.emojis })).take(120)
        }
        if (list.isEmpty()) {
            resultsRow.addView(TextView(context).apply {
                text = noResults()
                textSize = 14f
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(if (night) Color.parseColor("#8C8C8C") else Color.parseColor("#8A8A8A"))
                setPadding((16 * dp).toInt(), 0, 0, 0)
            }, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
            return
        }
        list.forEach { e ->
            val tv = TextView(context).apply {
                text = e
                textSize = 22f
                gravity = Gravity.CENTER
                setOnClickListener { selectEmoji(e) }
                bindSkins(this, e)
            }
            resultsRow.addView(tv, LayoutParams((42 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    // ===== Pastki panel =====
    private fun buildBar(): View {
        val bar = DockBar(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        fun add(v: View, weight: Float) {
            bar.addView(v, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight))
        }

        // Klaviatura ikonkasi - harflarga qaytish (avval "ABC" yozuvi edi)
        add(IconView(context, IconView.Type.KEYBOARD, iconColor).apply {
            isClickable = true
            setOnClickListener { com.yulemdokeyboard.Haptics.tick(context); onBack() }
        }, 1.4f)

        // Oxirgi ishlatilganlar
        addTab(bar, RECENT_INDEX, IconView.Type.CLOCK)
        addTab(bar, ALL_INDEX, IconView.Type.GRID)
        // Oddiy kategoriyalar
        EmojiData.categories.forEachIndexed { i, cat -> addTab(bar, i, cat.icon) }

        // O'chirish (bosib turilsa ketma-ket)
        add(IconView(context, IconView.Type.BACKSPACE, iconColor).apply {
            isClickable = true
            setOnTouchListener { v, ev -> handleBackspaceTouch(v, ev) }
        }, 1.4f)
        return bar
    }

    private fun addTab(bar: LinearLayout, index: Int, type: IconView.Type) {
        val v = IconView(context, type, iconColor).apply {
            isClickable = true
            setOnClickListener { com.yulemdokeyboard.Haptics.tick(context); select(index) }
        }
        tabViews[index] = v
        bar.addView(v, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
    }

    /**
     * Pastki bo'limlar paneli: bo'lim ustida barmoqni bosib turib surish mumkin - barmoq ostidagi bo'lim darhol ochiladi,
     * ikonkalar barmoqqa yaqinlik bo'yicha silliq kattalashadi (dock effekti) va tepaga ko'tariladi.
     */
    private inner class DockBar(ctx: Context) : LinearLayout(ctx) {
        private var dragging = false
        private var fx = 0f
        private val cur = HashMap<Int, Float>()

        private val frame = object : Runnable {
            override fun run() {
                var busy = dragging
                tabViews.forEach { (i, v) ->
                    val target = if (dragging) {
                        val dx = fx - (v.left + v.width / 2f)
                        val sigma = v.width * 1.15f
                        1f + 0.9f * exp(-(dx * dx) / (2f * sigma * sigma))
                    } else 1f
                    var c = cur[i] ?: 1f
                    c += (target - c) * 0.3f
                    if (abs(target - c) < 0.003f) c = target else busy = true
                    cur[i] = c
                    v.scaleX = c
                    v.scaleY = c
                    v.translationY = -(c - 1f) / 0.9f * 10f * dp
                }
                if (busy) postOnAnimation(this)
            }
        }

        private fun tabAt(x: Float): Int? {
            var best: Int? = null
            var bd = Float.MAX_VALUE
            tabViews.forEach { (i, v) ->
                val d = abs(x - (v.left + v.width / 2f))
                if (d < bd) { bd = d; best = i }
            }
            return best
        }

        private fun pick(x: Float, force: Boolean) {
            val i = tabAt(x) ?: return
            if (i != currentIndex) {
                com.yulemdokeyboard.Haptics.tick(context)
                select(i)
            } else if (force) {
                com.yulemdokeyboard.Haptics.tick(context)
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                if (tabViews.isEmpty()) return false
                val first = tabViews.values.first()
                val last = tabViews.values.last()
                return ev.x >= first.left && ev.x <= last.right
            }
            return dragging
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    fx = ev.x
                    pick(ev.x, true)
                    removeCallbacks(frame)
                    postOnAnimation(frame)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) { fx = ev.x; pick(ev.x, false) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    removeCallbacks(frame)
                    postOnAnimation(frame)
                }
            }
            return true
        }

        override fun onDetachedFromWindow() {
            dragging = false
            removeCallbacks(frame)
            super.onDetachedFromWindow()
        }
    }

    private var repeating = false
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (!repeating) return
            onBackspace()
            handler.postDelayed(this, 45L)
        }
    }

    private fun handleBackspaceTouch(v: View, ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                com.yulemdokeyboard.Haptics.tick(context)
                onBackspace()
                repeating = true
                handler.postDelayed(repeatRunnable, 400L)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                repeating = false
                handler.removeCallbacks(repeatRunnable)
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        skinMenu?.dismiss()
        repeating = false
        handler.removeCallbacks(repeatRunnable)
        super.onDetachedFromWindow()
    }

    // ===== Kategoriya tanlash =====
    private fun select(index: Int) {
        currentIndex = index
        prefs.edit().putInt(KEY_TAB, index).apply()
        if (index == ALL_INDEX) {
            scroll.visibility = GONE
            allList.visibility = VISIBLE
            if (allList.adapter == null) allList.adapter = AllAdapter()
        } else {
            allList.visibility = GONE
            scroll.visibility = VISIBLE
            val grid = if (index == RECENT_INDEX) buildRecentGrid()
            else grids.getOrPut(index) { buildGridFromList(categories[index]) }
            scroll.removeAllViews()
            (grid.parent as? ViewGroup)?.removeView(grid)
            scroll.addView(grid)
            scroll.scrollTo(0, 0)
        }
        highlightTab()
    }

    private fun categoryName(i: Int): String {
        val names = when (lang) {
            "ru" -> listOf("Смайлы и эмоции", "Люди", "Животные и природа", "Еда и напитки", "Активности", "Путешествия и места", "Предметы", "Символы", "Флаги")
            "en" -> listOf("Smileys & emotion", "People", "Animals & nature", "Food & drink", "Activities", "Travel & places", "Objects", "Symbols", "Flags")
            "kaa" -> listOf("Júz sezimleri", "Adamlar", "Haywanlar hám tábiyat", "Awqat hám ishimlikler", "Sport hám oyınlar", "Sayaxat hám orınlar", "Zatlar", "Belgiler", "Bayraqlar")
            else -> listOf("Yuzlar va hissiyotlar", "Odamlar", "Hayvonlar va tabiat", "Ovqat va içimliklar", "Faoliyat va öyinlar", "Sayohat va joylar", "Buyumlar", "Belgilar", "Bayroqlar")
                .map { com.yulemdokeyboard.AppStrings.uzFor(lang, it) }
        }
        return names[i]
    }

    /** Qator: bo'lim sarlavhasi (String) yoki 8 tagacha emoji (List). */
    private inner class AllAdapter : BaseAdapter() {
        private val columns = 8
        private val rows: List<Any> = categories.flatMapIndexed { i, list ->
            listOf<Any>(i) + list.chunked(columns)
        }
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (rows[position] is Int) 0 else 1
        override fun isEnabled(position: Int) = false

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val item = rows[position]
            if (item is Int) {
                val tv = convertView as? TextView ?: TextView(context).apply {
                    textSize = 13f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(if (night) Color.parseColor("#A0A0A5") else Color.parseColor("#66666C"))
                    setPadding((12 * dp).toInt(), (10 * dp).toInt(), 0, (4 * dp).toInt())
                }
                tv.text = categoryName(item)
                return tv
            }
            val row = convertView as? LinearLayout ?: LinearLayout(context).apply {
                orientation = HORIZONTAL
                repeat(columns) {
                    addView(TextView(context).apply {
                        textSize = 21f
                        gravity = Gravity.CENTER
                    }, LayoutParams(0, (40 * dp).toInt(), 1f))
                }
            }
            val list = item as List<*>
            for (c in 0 until columns) {
                val tv = row.getChildAt(c) as TextView
                val e = list.getOrNull(c) as String?
                tv.text = e ?: ""
                tv.setOnClickListener(if (e == null) null else OnClickListener { selectEmoji(e) })
                tv.isClickable = e != null
                bindSkins(tv, e)
            }
            return row
        }
    }

    private fun highlightTab() {
        tabViews.forEach { (i, v) ->
            val sel = i == currentIndex
            v.color = if (sel) accent else iconColor
            v.background = if (sel) GradientDrawable().apply {
                cornerRadius = 10 * dp
                setColor(if (night) Color.parseColor("#2AFFFFFF") else Color.parseColor("#1A000000"))
            } else null
            v.invalidate()
        }
    }

    private fun buildRecentGrid(): GridLayout {
        val recent = getRecent()
        if (recent.isEmpty()) {
            // Hali hech narsa ishlatilmagan bo'lsa ham bo'sh joy ko'rinmasin
            return GridLayout(context).apply {
                addView(TextView(context).apply {
                    text = "🕐"
                    textSize = 26f
                    alpha = 0.4f
                    gravity = Gravity.CENTER
                }, GridLayout.LayoutParams().apply {
                    width = contentWidth()
                    height = (80 * dp).toInt()
                })
            }
        }
        return buildGridFromList(recent)
    }

    private fun contentWidth(): Int {
        val screen = resources.displayMetrics.widthPixels
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        return if (TypingPrefs.oneHandOn(context) && !land) screen - (screen * 0.24f).toInt() else screen
    }

    private fun buildGridFromList(list: List<String>): GridLayout {
        val columns = 8
        val cellW = contentWidth() / columns
        val cellH = (40 * dp).toInt()
        val grid = GridLayout(context)
        grid.columnCount = columns
        list.forEach { e ->
            val tv = TextView(context)
            tv.text = e
            tv.textSize = 21f
            tv.gravity = Gravity.CENTER
            tv.setOnClickListener { selectEmoji(e) }
            bindSkins(tv, e)
            val lp = GridLayout.LayoutParams()
            lp.width = cellW
            lp.height = cellH
            grid.addView(tv, lp)
        }
        return grid
    }

    // ===== Teri rangi: emojini bosib turing =====
    private var skinMenu: PopupWindow? = null

    private fun bindSkins(v: View, e: String?) {
        val list = e?.let { EmojiData.skins[it] }
        if (e == null || list == null) {
            v.setOnLongClickListener(null)
            v.isLongClickable = false
            return
        }
        v.setOnLongClickListener { showSkins(it, listOf(e) + supported(list)); true }
    }

    private fun showSkins(anchor: View, variants: List<String>) {
        skinMenu?.dismiss()
        com.yulemdokeyboard.Haptics.tick(context, long = true)
        val cell = (44 * dp).toInt()
        val pad = (4 * dp).toInt()
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(pad, pad, pad, pad)
            background = com.yulemdokeyboard.WarmBg(night, 16 * dp, dp)
        }
        variants.forEach { e ->
            row.addView(TextView(context).apply {
                text = e
                textSize = 26f
                gravity = Gravity.CENTER
                setOnClickListener { skinMenu?.dismiss(); selectEmoji(e) }
            }, LayoutParams(cell, cell))
        }
        val screenW = resources.displayMetrics.widthPixels
        val w = minOf(cell * variants.size + pad * 2, screenW)
        val at = IntArray(2)
        anchor.getLocationOnScreen(at)
        val x = (at[0] + anchor.width / 2 - w / 2).coerceIn(0, maxOf(0, screenW - w))
        skinMenu = PopupWindow(row, w, cell + pad * 2, false).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            showAtLocation(this@EmojiPanel, Gravity.NO_GRAVITY, x, at[1] - cell - pad * 2)
        }
    }

    private fun selectEmoji(e: String) {
        addRecent(e)
        onEmoji(e)
    }

    // ===== Oxirgi ishlatilgan emojilar (SharedPreferences, vergul bilan ajratilgan) =====
    private fun getRecent(): List<String> {
        val raw = prefs.getString(KEY_RECENT, "") ?: ""
        // eski saqlangan belgilar ham rangli emoji ko'rinishiga o'tkaziladi
        return raw.split(",").filter { it.isNotBlank() }.map { EmojiData.qualified(it) }.distinct()
    }

    private fun addRecent(e: String) {
        val list = getRecent().toMutableList()
        list.remove(e)
        list.add(0, e)
        while (list.size > MAX_RECENT) list.removeAt(list.size - 1)
        prefs.edit().putString(KEY_RECENT, list.joinToString(",")).apply()
        // "Oxirgilar" ko'rinishi shu zahoti qayta tartiblanmaydi - tugmalar barmoq ostida siljimasin
    }

    /** Panel qayta ochilganda "oxirgilar" yangilanadi. */
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) skinMenu?.dismiss()
        if (changedView === this && visibility == VISIBLE && currentIndex == RECENT_INDEX && !searching) select(RECENT_INDEX)
    }

    /** Qurilma chiza oladigan emojilar; natija EmojiData'da keshlangan (asosiy oqimda qayta hisoblanmaydi). */
    private fun supported(list: List<String>): List<String> = list.filter { EmojiData.hasGlyph(it) }

    private companion object {
        const val RECENT_INDEX = -1
        const val ALL_INDEX = -2
        const val KEY_RECENT = "recent_emojis"
        const val KEY_TAB = "last_tab"
        const val MAX_RECENT = 40
    }
}

object EmojiData {
    class Category(val icon: IconView.Type, val emojis: String)

    private val icons = listOf(
        IconView.Type.SMILE, IconView.Type.HAND, IconView.Type.PAW, IconView.Type.FOOD, IconView.Type.BALL, IconView.Type.CAR, IconView.Type.BULB, IconView.Type.HEART, IconView.Type.FLAG
    )

    var categories: List<Category> = emptyList()
        private set
    private var full: Map<String, String> = emptyMap()
    /** Emoji -> teri rangi variantlari. */
    var skins: Map<String, List<String>> = emptyMap()
        private set

    /** Emojilarning to'liq ro'yxati assets/emoji dan bir marta o'qiladi. */
    @Synchronized
    fun load(ctx: Context) {
        if (categories.isNotEmpty()) return
        fun lines(name: String) = ctx.assets.open("emoji/$name").bufferedReader().useLines { l -> l.filter { it.isNotBlank() }.toList() }
        val data = lines("emoji.txt")
        val parts = data.map { it.split('|') }
        skins = parts.filter { it.size > 4 && it[4].isNotBlank() }.associate { it[1] to it[4].split(' ') }
        full = parts.associate { it[1].replace("\uFE0F", "") to it[1] }
        categories = icons.mapIndexed { i, icon ->
            Category(icon, parts.filter { it[0].toInt() == i }.joinToString(" ") { it[1] })
        }
        EmojiSearch.load(data, lines("synonyms.txt"))
    }

    private val glyphCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val glyphPaint = Paint()
    @Volatile private var warming = false

    /** Qurilma shrifti shu emojini chiza oladimi (bir marta hisoblanib eslab qolinadi). */
    fun hasGlyph(e: String): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        glyphCache[e]?.let { return it }
        val ok = synchronized(glyphPaint) { glyphPaint.hasGlyph(e) }
        glyphCache[e] = ok
        return ok
    }

    /** Emoji ma'lumoti va shrift tekshiruvini FONDA oldindan tayyorlaydi (klaviatura ochilganda bir marta chaqiriladi). */
    fun warmUp(ctx: Context) {
        if (warming) return
        warming = true
        val app = ctx.applicationContext
        Thread {
            try {
                load(app)
                for (c in categories) for (e in c.emojis.split(" ")) if (e.isNotBlank()) hasGlyph(e)
                for (v in skins.values) for (e in v) hasGlyph(e)
            } catch (e: Exception) {
                android.util.Log.w("Yulemdo", "emoji warm-up", e)
            }
        }.start()
    }

    /** Matn ko'rinishidagi belgini rangli emoji shakliga keltiradi. */
    fun qualified(e: String): String = full[e.replace("\uFE0F", "")] ?: e
}
