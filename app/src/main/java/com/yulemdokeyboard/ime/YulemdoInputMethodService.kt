package com.yulemdokeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.widget.GridLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.yulemdokeyboard.AppStrings
import com.yulemdokeyboard.MainActivity
import com.yulemdokeyboard.model.KeyData
import com.yulemdokeyboard.model.KeyboardLayout
import com.yulemdokeyboard.model.Languages
import com.yulemdokeyboard.model.LayoutStorage
import com.yulemdokeyboard.model.SpecialCodes

class YulemdoInputMethodService : InputMethodService() {

    private enum class Page { LETTERS, SYM1, SYM2 }

    private lateinit var root: LinearLayout
    private lateinit var keyboardView: KeyboardView
    private lateinit var emojiPanel: EmojiPanel
    private lateinit var clipPanel: ClipboardPanel
    private var fontStyle: FontStyles.Style? = null
    // Emoji qidiruvi: yozilgan harflar kiritish maydoniga emas, qidiruv so'rovi sifatida yig'iladi
    private var searchMode = false
    private val searchQuery = StringBuilder()
    private var toolbarView: View? = null
    private var panelHeightPx = 0
    private lateinit var fontIcon: IconView
    private var fontMenu: PopupWindow? = null
    private var lastLen = 1
    private var clipManager: android.content.ClipboardManager? = null
    private val clipListener = android.content.ClipboardManager.OnPrimaryClipChangedListener { captureClip() }

    private var page = Page.LETTERS
    private var lang = Languages.UZ

    private var shiftOn = false
    private var capsLock = false
    private var lastShiftTime = 0L

    // Layoutlar bir marta yaratiladi (silliq ishlashi uchun)

    override fun onCreate() {
        super.onCreate()
        try {
            clipManager = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipManager?.addPrimaryClipChangedListener(clipListener)
        } catch (_: Exception) { }
        try {
            getSharedPreferences("yulemdo_app", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(themeListener)
        } catch (_: Exception) { }
    }

    private var builtNight = true

    // Ilovada quyosh/oy tugmasi bosilganda klaviatura darhol oq/qora bo'lib qayta quriladi
    private val themeListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "theme_night") rebuildInput()
    }

    private fun rebuildInput() {
        if (!::root.isInitialized) return
        dismissPopups()
        searchMode = false
        searchQuery.setLength(0)
        setInputView(onCreateInputView())
    }

    // Gorizontal / vertikal almashganda o'lchamlar va menyular qayta hisoblanadi
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        rebuildInput()
    }

    // Gorizontal rejimda ham ekranni to'ldirib yubormasin
    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun dismissPopups() {
        try { langMenu?.dismiss() } catch (_: Exception) { }
        try { fontMenu?.dismiss() } catch (_: Exception) { }
        langMenu = null
        fontMenu = null
        if (::keyboardView.isInitialized) { keyboardView.langMenuMove = null; keyboardView.langMenuRelease = null }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        dismissPopups()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        dismissPopups()
        try { clipManager?.removePrimaryClipChangedListener(clipListener) } catch (_: Exception) { }
        try {
            getSharedPreferences("yulemdo_app", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(themeListener)
        } catch (_: Exception) { }
        super.onDestroy()
    }

    /** Nusxalangan matnni tarixga yozadi (oxirgi 30 ta). */
    private fun captureClip() {
        try {
            val cm = clipManager ?: return
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            val t = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
            ClipStorage.addRecent(this, t)
            if (::clipPanel.isInitialized && clipPanel.visibility == View.VISIBLE) clipPanel.refresh()
        } catch (_: Exception) { }
    }

    override fun onCreateInputView(): View {
        builtNight = KeyboardView.isNight(this)
        keyboardView = KeyboardView(this)
        keyboardView.onKeyPressed = { key -> handleKey(key) }

        emojiPanel = EmojiPanel(
            this,
            onEmoji = { currentInputConnection?.commitText(it, 1); resetTyping() },
            onBackspace = { deleteBackward() },
            onBack = { hideEmoji() },
            onSearch = { enterEmojiSearch() },
            onExitSearch = { exitEmojiSearch() }
        )

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(KeyboardView.backgroundColorFor(this@YulemdoInputMethodService))
        }
        root.addView(
            buildToolbar(),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (44 * resources.displayMetrics.density).toInt())
        )
        panelHeightPx = keyboardView.desiredHeight(4)
        // Vertikal: emoji paneli (qidiruvda yuqorida), nusxalar paneli, klaviatura
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(
            emojiPanel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeightPx)
        )
        clipPanel = ClipboardPanel(
            this,
            baseHeight = panelHeightPx,
            onPaste = { text -> currentInputConnection?.commitText(text, 1); resetTyping(); hideEmoji() },
            onBack = { hideEmoji() }
        )
        body.addView(
            clipPanel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeightPx)
        )
        body.addView(
            keyboardView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        clipPanel.visibility = View.GONE
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        emojiPanel.visibility = View.GONE

        loadLang()
        applySpaceLabel()
        showPage(Page.LETTERS)
        loadFont()
        return root
    }

    // ===== Klaviatura tepasidagi panel: emoji, klaviatura almashtirish, nusxalanganlar, sozlamalar =====
    /** Panel ikonkalariga bosilganda yumshoq kichrayish (bosilganini sezdiradi). */
    private fun pressFeedback(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.82f).scaleY(0.82f).alpha(0.7f).setDuration(70).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start()
            }
            false
        }
    }

    private fun buildToolbar(): View {
        val night = KeyboardView.isNight(this)
        val iconColor = if (night) Color.parseColor("#FFFFFF") else Color.parseColor("#000000")
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(KeyboardView.backgroundColorFor(this@YulemdoInputMethodService))
        }
        fun btn(type: IconView.Type, onClick: () -> Unit) {
            val v = IconView(this, type, iconColor).apply {
                isClickable = true
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            }
            pressFeedback(v)
            bar.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        btn(IconView.Type.SMILE) { if (emojiPanel.visibility == View.VISIBLE) hideEmoji() else showEmoji() }
        // Shrift tugmasi: bosish - yoqish/o'chirish, bosib turish - shrift tanlash
        fontIcon = IconView(this, IconView.Type.FONT, iconColor).apply {
            isClickable = true
            setOnClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                toggleFont()
            }
            setOnLongClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                showFontMenu(this)
                true
            }
        }
        pressFeedback(fontIcon)
        bar.addView(fontIcon, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        refreshFontIcon()
        btn(IconView.Type.CLIPBOARD) { if (clipPanel.visibility == View.VISIBLE) hideEmoji() else showClipboard() }
        btn(IconView.Type.GEAR) { openApp(MainActivity::class.java) }
        toolbarView = bar
        return bar
    }

    // ===== Shriftlar =====
    private fun loadFont() {
        val st = FontStyles.byId(FontStyles.getActive(this), lang)
        if (st == null) FontStyles.setActive(this, "")   // bu alifboda mavjud bo'lmasa, o'chiriladi
        fontStyle = st
        if (::fontIcon.isInitialized) refreshFontIcon()
    }

    private fun refreshFontIcon() {
        val night = KeyboardView.isNight(this)
        val normal = if (night) Color.parseColor("#FFFFFF") else Color.parseColor("#000000")
        fontIcon.color = normal
        fontIcon.background = if (fontStyle != null) GradientDrawable().apply {
            cornerRadius = 10 * resources.displayMetrics.density
            setColor(if (night) Color.parseColor("#2A2A2A") else Color.parseColor("#E6E6E6"))
        } else null
        fontIcon.invalidate()
    }

    private fun setFont(st: FontStyles.Style?) {
        fontStyle = st
        FontStyles.setActive(this, st?.id ?: "")
        lastLen = 1
        refreshFontIcon()
    }

    private fun toggleFont() {
        if (fontStyle != null) { setFont(null); return }
        val last = FontStyles.byId(FontStyles.getLast(this), lang)
        if (last == null) showFontMenu(fontIcon) else setFont(last)
    }

    private fun normalLabel() = when (lang) {
        Languages.RU -> "Обычный"
        Languages.EN -> "Normal"
        Languages.KAA -> "Ápiwayí"
        else -> AppStrings.uzFor(lang, "Oddiy")
    }

    private fun showFontMenu(anchor: View) {
        try { fontMenu?.dismiss() } catch (_: Exception) { }
        val d = resources.displayMetrics.density
        val night = KeyboardView.isNight(this)
        val fg = if (night) Color.parseColor("#FFFFFF") else Color.parseColor("#000000")
        val border = if (night) Color.parseColor("#44FFFFFF") else Color.parseColor("#33000000")
        val selBg = if (night) Color.parseColor("#2A2A2A") else Color.parseColor("#EDEDED")
        val screenW = resources.displayMetrics.widthPixels
        val menuW = minOf(screenW - (16 * d).toInt(), (340 * d).toInt())
        val pad = (6 * d).toInt()
        val cellMargin = (3 * d).toInt()
        val cellW = (menuW - pad * 2) / 2 - cellMargin * 2

        val sample = if (lang == Languages.RU) "Клавиатура" else "Yulemdo"
        val paint = android.graphics.Paint()
        val styles = FontStyles.forLang(lang).filter { st ->
            // Qurilma shu belgilarni chiza olmasa (kvadratcha chiqsa), ro'yxatdan chiqarib tashlaymiz
            st.mark != null || android.os.Build.VERSION.SDK_INT < 23 || paint.hasGlyph(FontStyles.apply(st, "A"))
        }

        val grid = GridLayout(this).apply { columnCount = 2 }
        fun cell(label: String, active: Boolean, onClick: () -> Unit) {
            val tv = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 16f
                maxLines = 1
                setTextColor(fg)
                setPadding((6 * d).toInt(), (11 * d).toInt(), (6 * d).toInt(), (11 * d).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 10 * d
                    setColor(if (active) selBg else Color.TRANSPARENT)
                    setStroke(((if (active) 2f else 1f) * d).toInt().coerceAtLeast(1), if (active) fg else border)
                }
                setOnClickListener { try { fontMenu?.dismiss() } catch (_: Exception) { }; onClick() }
            }
            grid.addView(tv, GridLayout.LayoutParams().apply {
                width = cellW
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                setMargins(cellMargin, cellMargin, cellMargin, cellMargin)
            })
        }
        cell(normalLabel(), fontStyle == null) { setFont(null) }
        styles.forEach { st -> cell(FontStyles.apply(st, sample), fontStyle?.id == st.id) { setFont(st) } }

        val box = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setPadding(pad, pad, pad, pad)
            elevation = 8 * d
            background = com.yulemdokeyboard.Ui.glassPopup(night, 16 * d, d)
            addView(grid)
        }
        grid.measure(
            View.MeasureSpec.makeMeasureSpec(menuW - pad * 2, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.UNSPECIFIED
        )
        val screenH = resources.displayMetrics.heightPixels
        // Gorizontal rejimda ham sig'sin: ekran balandligidan oshmaydi, kerak bo'lsa aylantiriladi
        val h = minOf(grid.measuredHeight + pad * 2, (260 * d).toInt(), screenH - (16 * d).toInt())
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val margin = (4 * d).toInt()
        val gap = (4 * d).toInt()
        val (x, y) = com.yulemdokeyboard.Ui.placePopup(
            (screenW - menuW) / 2, loc[1], loc[1] + anchor.height, menuW, h, screenW, screenH, margin, gap
        )
        val above = y < loc[1]
        try {
            fontMenu = PopupWindow(box, menuW, h, false).apply {
                isOutsideTouchable = true
                isTouchable = true
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
                animationStyle = 0
                showAtLocation(root, Gravity.NO_GRAVITY, x, y)
            }
            popIn(box, pivotYBottom = above)
        } catch (_: Exception) { fontMenu = null }
    }

    /** Menyular yumshoq chiqishi uchun: kichik masshtab + shaffoflikdan. */
    private fun popIn(v: View, pivotYBottom: Boolean = true) {
        v.post {
            v.pivotX = v.width / 2f
            v.pivotY = if (pivotYBottom) v.height.toFloat() else 0f
            v.alpha = 0f; v.scaleX = 0.9f; v.scaleY = 0.9f
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    private fun openApp(cls: Class<*>) {
        val i = Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (::root.isInitialized && builtNight != KeyboardView.isNight(this)) rebuildInput()
        resetTyping()
        hideEmoji()
        refreshThemeViews()
        loadLang()
        applySpaceLabel()
        showPage(Page.LETTERS)
        loadFont()
    }

    /**
     * Ilovadagi quyosh/oy tugmasi bosilgan bo'lishi mumkin: klaviatura har ochilganda
     * (maydonga bosilganda) o'z rangini (oq/qora) ilovaning joriy rejimiga moslab yangilaydi.
     */
    private fun refreshThemeViews() {
        if (!::keyboardView.isInitialized) return
        val bg = KeyboardView.backgroundColorFor(this)
        root.setBackgroundColor(bg)
        toolbarView?.setBackgroundColor(bg)
        keyboardView.refreshTheme()
        keyboardView.invalidate()
        if (::emojiPanel.isInitialized) emojiPanel.setBackgroundColor(bg)
        if (::clipPanel.isInitialized) clipPanel.setBackgroundColor(bg)
        refreshFontIcon()
    }

    // ===== Sahifalar / tillar =====
    private fun letterLayout(): KeyboardLayout = LayoutStorage.getLayoutFor(this, lang)

    private fun showPage(p: Page) {
        page = p
        shiftOn = false
        capsLock = false
        syncShift()
        keyboardView.altKeys =
            if (p != Page.LETTERS) emptyMap()
            else when (lang) {
                Languages.RU -> mapOf("е" to "ё", "ь" to "ъ")
                Languages.UZ2 -> mapOf("ʻ" to "ʼ")
                else -> emptyMap()
            }
        keyboardView.layoutModel = when (p) {
            Page.LETTERS -> letterLayout()
            Page.SYM1 -> LayoutStorage.getSymbolsLayout(this, 1)
            Page.SYM2 -> LayoutStorage.getSymbolsLayout(this, 2)
        }
    }

    private fun applySpaceLabel() {
        keyboardView.spaceLabel = Languages.spaceLabel(lang)
        keyboardView.spaceBadge = Languages.badge(lang)
        keyboardView.invalidate()
    }

    /** Saqlangan tilni o'qiydi; agar u endi o'chirilgan bo'lsa, birinchi yoniq tilga o'tadi. */
    private fun loadLang() {
        lang = LayoutStorage.getLanguage(this)
        val enabled = LayoutStorage.getEnabledLanguages(this)
        if (lang !in enabled) {
            lang = enabled.first()
            LayoutStorage.setLanguage(this, lang)
        }
    }

    private fun cycleLanguage() {
        switchTo(Languages.next(lang, LayoutStorage.getEnabledLanguages(this)))
    }

    private fun switchTo(l: String) {
        lang = l
        LayoutStorage.setLanguage(this, lang)
        loadFont()
        applySpaceLabel()
        if (page == Page.LETTERS) showPage(Page.LETTERS)
    }

    private var langMenu: PopupWindow? = null

    /**
     * Globus tugmasi bosib turilganda: yoqilgan tillar ro'yxati globus ustida ochiladi.
     * Barmoqni ko'tarmasdan ro'yxat bo'ylab surib, kerakli tilda qo'yib yuborsangiz - shu tilga o'tadi.
     * Qo'yib yuborganda hech qaysi qatorga tushmasa, menyu ochiq qoladi va qatorni bosib tanlash mumkin.
     */
    private fun showLangMenu() {
        try { langMenu?.dismiss() } catch (_: Exception) { }
        if (keyboardView.windowToken == null) return
        val d = resources.displayMetrics.density
        val night = KeyboardView.isNight(this)
        val fg = if (night) Color.parseColor("#FFFFFF") else Color.parseColor("#000000")
        val sub = if (night) Color.parseColor("#8C8C8C") else Color.parseColor("#6B6B6B")
        val border = if (night) Color.parseColor("#44FFFFFF") else Color.parseColor("#33000000")
        val selBg = if (night) Color.parseColor("#2A2A2A") else Color.parseColor("#EDEDED")
        val hoverBg = fg
        val pad = (6 * d).toInt()
        val screenW = resources.displayMetrics.widthPixels
        val screenH0 = resources.displayMetrics.heightPixels
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val rowH = ((if (landscape) 38 else 46) * d).toInt()
        val rowGap = (2 * d).toInt()
        val langList = LayoutStorage.getEnabledLanguages(this)
        // Ekranga sig'masa (masalan gorizontal rejim) ro'yxat 2-3 ustunga bo'linadi
        // Menyu butunlay globus tugmasidan tepada ochiladi (barmoq tagida qolmaydi)
        val kvLoc = IntArray(2)
        keyboardView.getLocationOnScreen(kvLoc)
        val globeTop = (kvLoc[1] + (keyboardView.keyRectFor(SpecialCodes.LANG_SWITCH)?.top ?: (keyboardView.height / 2f))).toInt()
        val availH = (globeTop - (20 * d).toInt()).coerceAtLeast((120 * d).toInt())
        var cols = 1
        while (cols < 3 && langList.size.let { (it + cols - 1) / cols } * (rowH + rowGap * 2) + pad * 2 > availH) cols++
        val colW = minOf((210 * d).toInt(), (screenW - (16 * d).toInt() - pad * 2) / cols)
        val menuW = colW * cols + pad * 2

        val box = GridLayout(this).apply {
            columnCount = cols
            setPadding(pad, pad, pad, pad)
            elevation = 8 * d
            background = com.yulemdokeyboard.Ui.glassPopup(night, 16 * d, d)
        }

        class MenuRow(val tv: TextView, val active: Boolean, val muted: Boolean, val onClick: () -> Unit)
        val rows = ArrayList<MenuRow>()

        fun baseBg(active: Boolean) = GradientDrawable().apply {
            cornerRadius = 10 * d
            setColor(if (active) selBg else Color.TRANSPARENT)
            if (active) setStroke((1.5f * d).toInt(), fg)
        }

        fun row(label: String, active: Boolean, muted: Boolean, onClick: () -> Unit) {
            val tv = TextView(this).apply {
                text = label
                textSize = if (muted) 14f else 17f
                typeface = if (active) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                setTextColor(if (muted) sub else fg)
                gravity = Gravity.CENTER_VERTICAL
                setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
                background = baseBg(active)
                setOnClickListener { try { langMenu?.dismiss() } catch (_: Exception) { }; onClick() }
            }
            box.addView(tv, GridLayout.LayoutParams().apply {
                width = colW
                height = rowH
                setMargins(0, rowGap, 0, rowGap)
            })
            rows.add(MenuRow(tv, active, muted, onClick))
        }
        langList.forEach { l ->
            val name = Languages.nativeName(l) + if (Languages.badge(l).isNotEmpty()) "  " + Languages.badge(l) else ""
            row(name, l == lang, false) { switchTo(l) }
        }
        box.measure(
            View.MeasureSpec.makeMeasureSpec(menuW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.UNSPECIFIED
        )
        val h = box.measuredHeight
        val screenH = resources.displayMetrics.heightPixels

        // Menyu globus tugmasiga moslashadi: ekranda qanday joy bo'lsa, shunga qarab yuqoriga yoki pastga,
        // va chapga yoki o'ngga tekislanadi - burchakka yoki tor ekranga tiqilib qolmaydi.
        val loc = IntArray(2)
        keyboardView.getLocationOnScreen(loc)
        val keyRect = keyboardView.keyRectFor(SpecialCodes.LANG_SWITCH)
        // Menyu globus tugmasi markaziga tekislanadi (ekran chetidan chiqmaydi)
        val keyLeft = (loc[0] + (keyRect?.centerX() ?: 0f) - menuW / 2f).toInt()
        val keyTop = (loc[1] + (keyRect?.top ?: (keyboardView.height / 2f))).toInt()
        val keyBottom = (loc[1] + (keyRect?.bottom ?: (keyboardView.height / 2f))).toInt()
        val margin = (6 * d).toInt()
        val gap = (12 * d).toInt()
        val (x, y0) = com.yulemdokeyboard.Ui.placePopup(keyLeft, keyTop, keyBottom, menuW, h, screenW, screenH, margin, gap)
        val y = minOf(y0, keyTop - h - gap).coerceAtLeast(margin)

        // Barmoq ustidagi qatorni ajratib ko'rsatish
        fun rowAt(rx: Float, ry: Float): MenuRow? {
            val p = IntArray(2)
            for (r in rows) {
                r.tv.getLocationOnScreen(p)
                if (rx >= p[0] && rx <= p[0] + r.tv.width && ry >= p[1] && ry <= p[1] + r.tv.height) return r
            }
            return null
        }
        fun highlight(target: MenuRow?) {
            rows.forEach { r ->
                if (r === target) {
                    r.tv.background = GradientDrawable().apply { cornerRadius = 10 * d; setColor(hoverBg) }
                    r.tv.setTextColor(if (night) Color.BLACK else Color.WHITE)
                } else {
                    r.tv.background = baseBg(r.active)
                    r.tv.setTextColor(if (r.muted) sub else fg)
                }
            }
        }
        var hovered = false
        keyboardView.langMenuMove = { rx, ry -> val r = rowAt(rx, ry); if (r != null) hovered = true; highlight(r) }
        keyboardView.langMenuRelease = { rx, ry ->
            val target = if (hovered) rowAt(rx, ry) else null
            if (target != null) {
                try { langMenu?.dismiss() } catch (_: Exception) { }
                target.onClick()
            } else {
                highlight(null)   // menyu ochiq qoladi - qatorni bosib tanlash mumkin
            }
        }
        try {
            langMenu = PopupWindow(box, menuW, h, false).apply {
                isOutsideTouchable = true
                isTouchable = true
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
                animationStyle = 0
                setOnDismissListener {
                    if (::keyboardView.isInitialized) { keyboardView.langMenuMove = null; keyboardView.langMenuRelease = null }
                }
                showAtLocation(root, Gravity.NO_GRAVITY, x, y)
            }
            popIn(box, pivotYBottom = y < keyTop)
        } catch (_: Exception) { langMenu = null }
    }

    // ===== Emoji qidiruvi =====
    private fun setEmojiPanelHeight(h: Int) {
        val lp = emojiPanel.layoutParams ?: return
        lp.height = h
        emojiPanel.layoutParams = lp
    }

    private fun enterEmojiSearch() {
        searchMode = true
        searchQuery.setLength(0)
        emojiPanel.beginSearch(lang)
        setEmojiPanelHeight(ViewGroup.LayoutParams.WRAP_CONTENT)
        toolbarView?.visibility = View.GONE
        keyboardView.visibility = View.VISIBLE
        showPage(Page.LETTERS)
    }

    /** Qidiruv rejimidan chiqadi (emoji katalogiga qaytadi). */
    private fun leaveSearchMode() {
        searchMode = false
        searchQuery.setLength(0)
        emojiPanel.endSearch()
        setEmojiPanelHeight(panelHeightPx)
        toolbarView?.visibility = View.VISIBLE
    }

    private fun exitEmojiSearch() {
        leaveSearchMode()
        keyboardView.visibility = View.GONE
        emojiPanel.visibility = View.VISIBLE
    }

    /** true - tugma qidiruv uchun ishlatildi; false - odatdagidek ishlanadi (shift, til almashtirish, belgilar sahifasi). */
    private fun handleSearchKey(key: KeyData): Boolean {
        when (key.code) {
            SpecialCodes.BACKSPACE -> {
                if (searchQuery.isNotEmpty()) {
                    val cp = Character.codePointBefore(searchQuery, searchQuery.length)
                    searchQuery.setLength(searchQuery.length - Character.charCount(cp))
                    emojiPanel.setQuery(searchQuery.toString())
                }
                return true
            }
            SpecialCodes.ENTER, SpecialCodes.EMOJI, "\uD83D\uDE42", SpecialCodes.LANG_PICKER -> return true
            SpecialCodes.SHIFT, SpecialCodes.SYMBOLS, SpecialCodes.SYMBOLS1, SpecialCodes.SYMBOLS2,
            SpecialCodes.LETTERS -> return false
            SpecialCodes.LANG_SWITCH -> {
                cycleLanguage()
                emojiPanel.setLang(lang)
                return true
            }
            SpecialCodes.SPACE -> searchQuery.append(' ')
            else -> {
                searchQuery.append(if (shiftOn) key.code.lowercase() else key.code)
                if (shiftOn && !capsLock) { shiftOn = false; syncShift() }
            }
        }
        emojiPanel.setQuery(searchQuery.toString())
        return true
    }

    private fun showEmoji() {
        keyboardView.visibility = View.GONE
        clipPanel.visibility = View.GONE
        emojiPanel.visibility = View.VISIBLE
    }

    private fun showClipboard() {
        captureClip()
        clipPanel.setLang(lang)
        keyboardView.visibility = View.GONE
        emojiPanel.visibility = View.GONE
        clipPanel.visibility = View.VISIBLE
    }

    private fun hideEmoji() {
        if (!::emojiPanel.isInitialized) return
        if (searchMode) leaveSearchMode()
        emojiPanel.visibility = View.GONE
        if (::clipPanel.isInitialized) clipPanel.visibility = View.GONE
        keyboardView.visibility = View.VISIBLE
    }

    private fun syncShift() {
        keyboardView.shiftOn = shiftOn
        keyboardView.capsLock = capsLock
        keyboardView.invalidate()
    }

    // ===== Yozish =====
    private fun deleteBackward() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else if (deleteWithMarks(ic)) {
            // shriftli harf (asosiy belgi + birlashtiruvchi belgilar) bittada o'chirildi
        } else if (Build.VERSION.SDK_INT >= 24) {
            ic.deleteSurroundingTextInCodePoints(1, 0)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    /** Kursor oldida birlashtiruvchi belgilar (ö = o + ̈, tagiga chizilgan harf va h.k.) bo'lsa, harfni belgilari bilan birga o'chiradi. */
    private fun deleteWithMarks(ic: android.view.inputmethod.InputConnection): Boolean {
        val before = ic.getTextBeforeCursor(10, 0) ?: return false
        var i = before.length
        while (i > 0) {
            val cp = Character.codePointBefore(before, i)
            val t = Character.getType(cp)
            if (t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt() ||
                t == Character.ENCLOSING_MARK.toInt()) i -= Character.charCount(cp) else break
        }
        if (i <= 0 || i == before.length) return false
        i -= Character.charCount(Character.codePointBefore(before, i))
        ic.deleteSurroundingText(before.length - i, 0)
        return true
    }

    // sh->ş, ch->ç, oʻ/o'->ö, gʻ/g'->ğ. Faqat uz tilida, harflar ketma-ket yozilganda ishlaydi.
    private data class Digraph(val first: Char, val second: Char, val result: Char)
    private val digraphs = listOf(
        Digraph('s', 'h', 'ş'), Digraph('S', 'h', 'Ş'), Digraph('S', 'H', 'Ş'),
        Digraph('c', 'h', 'ç'), Digraph('C', 'h', 'Ç'), Digraph('C', 'H', 'Ç'),
        Digraph('o', '\u02BB', 'ö'), Digraph('o', '\'', 'ö'), Digraph('O', '\u02BB', 'Ö'), Digraph('O', '\'', 'Ö'),
        Digraph('g', '\u02BB', 'ğ'), Digraph('g', '\'', 'ğ'), Digraph('G', '\u02BB', 'Ğ'), Digraph('G', '\'', 'Ğ')
    )
    private var lastChar: Char = ' '
    private var lastOut: String = ""   // oxirgi yozilgan belgi (shriftlangan ko'rinishda)

    /** Oxirgi harf holatini tozalaydi: boshqa maydon, emoji yoki paste'dan keyin "sh" kabi juftlik noto'g'ri ishlamasin. */
    private fun resetTyping() { lastChar = ' '; lastLen = 1; lastOut = "" }

    private fun commitWithDigraphCheck(ic: android.view.inputmethod.InputConnection, text: String) {
        if (lang == Languages.UZ && text.length == 1) {
            val nextChar = text[0]
            val match = digraphs.find { it.first == lastChar && it.second == nextChar }
            // Kursor haqiqatan ham oldingi harfdan keyin turganini tekshiramiz (aks holda boshqa matn o'chib ketardi)
            val before = if (match != null) ic.getTextBeforeCursor(lastOut.length.coerceAtLeast(1), 0)?.toString() else null
            if (match != null && before == lastOut) {
                // Oldingi harf shriftlangan bo'lsa, u bir necha belgidan iborat bo'lishi mumkin
                ic.deleteSurroundingText(lastLen, 0)
                val out = FontStyles.apply(fontStyle, match.result.toString())
                ic.commitText(out, 1)
                lastChar = match.result
                lastLen = out.length
                lastOut = out
                return
            }
        }
        val out = FontStyles.apply(fontStyle, text)
        ic.commitText(out, 1)
        lastChar = if (text.length == 1) text[0] else ' '
        lastLen = out.length
        lastOut = out
    }

    private fun handleKey(key: KeyData) {
        if (searchMode && handleSearchKey(key)) return
        val ic = currentInputConnection ?: return
        when (key.code) {
            SpecialCodes.BACKSPACE -> { deleteBackward(); resetTyping() }
            SpecialCodes.ENTER -> {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                resetTyping()
            }
            SpecialCodes.SHIFT -> {
                // 1 marta bosish: keyingi harf katta. Tez ikki marta bosish: CAPS LOCK. Caps paytida bosilsa o'chadi.
                val now = SystemClock.uptimeMillis()
                when {
                    capsLock -> { capsLock = false; shiftOn = false }
                    shiftOn && now - lastShiftTime < 350 -> capsLock = true
                    else -> shiftOn = !shiftOn
                }
                lastShiftTime = now
                syncShift()
            }
            SpecialCodes.SYMBOLS, SpecialCodes.SYMBOLS1 -> showPage(Page.SYM1)
            SpecialCodes.SYMBOLS2 -> showPage(Page.SYM2)
            SpecialCodes.LETTERS -> showPage(Page.LETTERS)
            SpecialCodes.LANG_SWITCH -> cycleLanguage()
            SpecialCodes.LANG_PICKER -> showLangMenu()
            SpecialCodes.EMOJI, "\uD83D\uDE42" -> showEmoji()
            SpecialCodes.SPACE -> { ic.commitText(" ", 1); resetTyping() }
            else -> {
                val text = if (shiftOn) key.code.uppercase() else key.code
                commitWithDigraphCheck(ic, text)
                if (shiftOn && !capsLock) {
                    shiftOn = false
                    syncShift()
                }
            }
        }
    }
}
