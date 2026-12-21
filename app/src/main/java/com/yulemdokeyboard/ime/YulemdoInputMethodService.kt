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
import com.yulemdokeyboard.MediaAccess
import com.yulemdokeyboard.model.KeyData
import com.yulemdokeyboard.model.KeyboardLayout
import com.yulemdokeyboard.model.Languages
import com.yulemdokeyboard.model.LayoutStorage
import com.yulemdokeyboard.model.SpecialCodes

class YulemdoInputMethodService : InputMethodService() {

    private enum class Page { LETTERS, SYM1, SYM2, SYM3, NUMBER, PHONE }

    private lateinit var root: LinearLayout
    private lateinit var frame: FrameLayout   // root + til oynasi (overlay) shu yerda
    private lateinit var keyboardView: KeyboardView
    private lateinit var emojiPanel: EmojiPanel
    private lateinit var clipPanel: ClipboardPanel
    private var fontStyle: FontStyles.Style? = null
    // Emoji qidiruvi: yozilgan harflar kiritish maydoniga emas, qidiruv so'rovi sifatida yig'iladi
    private var searchMode = false
    private val searchQuery = StringBuilder()
    private var toolbarView: View? = null
    private lateinit var toolbarIcons: LinearLayout
    private lateinit var strip: SuggestionStrip
    private lateinit var sectionsPanel: SectionsPanel
    private var suggestionsAllowed = true           // parol, email, havola maydonlarida o'chiq
    private var dismissedStart = -1                 // "<" bosilgan so'zning boshlanish joyi
    private var lastCorrection: Pair<String, String>? = null   // (yozilgan, qo'yilgan + belgi)
    private val rejected = HashSet<String>()        // qaytarilgan so'zlar qayta to'g'rilanmaydi
    private var cached: Pair<String, SuggestEngine.Result>? = null
    private var wanted = ""
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var panelHeightPx = 0
    private lateinit var fontIcon: IconView
    private var fontMenu: PopupWindow? = null
    private var lastLen = 1
    private var clipManager: android.content.ClipboardManager? = null
    private val clipListener = android.content.ClipboardManager.OnPrimaryClipChangedListener { captureClip() }
    private var editorInfo: EditorInfo? = null      // joriy maydonning imeOptions/inputType'i (Enter amali, avto bosh harf uchun)
    private var capSentences = false                // maydon TYPE_TEXT_FLAG_CAP_SENTENCES so'ragan bo'lsa

    private var page = Page.LETTERS
    private var lang = Languages.UZ

    private var shiftOn = false
    private var capsLock = false
    private var lastShiftTime = 0L

    // Layoutlar bir marta yaratiladi (silliq ishlashi uchun)

    override fun onCreate() {
        super.onCreate()
        syncShotWatch()
        EmojiData.warmUp(this)   // emoji ro'yxati va glif tekshiruvi fonda tayyorlanadi: panel birinchi ochilganda qotmaydi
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
        if (!::root.isInitialized || !::frame.isInitialized) return
        dismissPopups()
        searchMode = false
        searchQuery.setLength(0)
        try { buildContent() } catch (_: Exception) { }
    }

    // Gorizontal / vertikal almashganda o'lchamlar va menyular qayta hisoblanadi
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Klaviatura qayta yaratilmaydi (miltillash va xatolarsiz) - mavjud ko'rinishlar yangi o'lchamga moslanadi
        try { dismissPopups(); applyOrientation() } catch (_: Exception) { }
    }

    private fun applyOrientation() {
        if (!::root.isInitialized || !::keyboardView.isInitialized) return
        val d = resources.displayMetrics.density
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        toolbarView?.let { tb ->
            tb.layoutParams?.let { it.height = ((if (land) 34 else 44) * d).toInt(); tb.layoutParams = it }
        }
        val cs = toolCirclePx(land)
        toolIcons.forEach { v -> v.layoutParams?.let { it.width = cs; it.height = cs; v.layoutParams = it } }
        applyOneHand()
        keyboardView.onOrientationChanged()
        panelHeightPx = keyboardView.desiredHeight(5)
        if (::emojiPanel.isInitialized && !searchMode) setEmojiPanelHeight(panelHeightPx)
        if (::clipPanel.isInitialized) clipPanel.applyBaseHeight(panelHeightPx)
        if (::sectionsPanel.isInitialized) sectionsPanel.layoutParams?.let { it.height = panelHeightPx; sectionsPanel.layoutParams = it }
        root.requestLayout()
        if (::frame.isInitialized) frame.requestLayout()
    }

    // Gorizontal rejimda ham ekranni to'ldirib yubormasin
    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun dismissPopups() {
        try { langOverlay?.dismissNow() } catch (_: Exception) { }
        try { fontMenu?.dismiss() } catch (_: Exception) { }
        langOverlay = null
        fontMenu = null
        if (::keyboardView.isInitialized) { keyboardView.langMenuMove = null; keyboardView.langMenuRelease = null }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        main.removeCallbacks(refreshRunnable)
        dismissPopups()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        stopShotWatch()
        dismissPopups()
        worker.shutdown()
        try { clipManager?.removePrimaryClipChangedListener(clipListener) } catch (_: Exception) { }
        try {
            getSharedPreferences("yulemdo_app", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(themeListener)
        } catch (_: Exception) { }
        super.onDestroy()
    }

    /** Joriy maydon parol kiritish uchunmi (matnli yoki raqamli PIN parol). */
    private fun isPasswordField(info: EditorInfo?): Boolean {
        val type = info?.inputType ?: return false
        val cls = type and android.text.InputType.TYPE_MASK_CLASS
        if (cls == android.text.InputType.TYPE_CLASS_TEXT) {
            val variation = type and android.text.InputType.TYPE_MASK_VARIATION
            if (variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            ) return true
        }
        if (cls == android.text.InputType.TYPE_CLASS_NUMBER) {
            if (type and android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD) return true
        }
        return false
    }

    /**
     * Nusxalangan matnni tarixga yozadi (oxirgi 30 ta).
     * Xavfsizlik: sozlamada o'chirilgan bo'lsa, nusxa "maxfiy" deb belgilangan bo'lsa (Android 13+,
     * masalan parol menejerlaridan) yoki joriy maydon parol maydoni bo'lsa - hech narsa saqlanmaydi.
     */
    // ===== Skrinshotlarni avtomatik saqlash: galereyaga tushgan yangi skrinshot nusxalanganlar tarixiga qo'shiladi =====
    private var shotObserver: android.database.ContentObserver? = null

    private fun syncShotWatch() {
        val want = TypingPrefs.clipOn(this) && TypingPrefs.clipImagesOn(this) && MediaAccess.has(this)
        if (want) startShotWatch() else stopShotWatch()
    }

    private fun startShotWatch() {
        if (shotObserver != null) return
        try {
            val o = object : android.database.ContentObserver(main) {
                override fun onChange(selfChange: Boolean) { checkNewScreenshot() }
            }
            contentResolver.registerContentObserver(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, o)
            shotObserver = o
        } catch (_: Exception) { }
    }

    private fun stopShotWatch() {
        shotObserver?.let { try { contentResolver.unregisterContentObserver(it) } catch (_: Exception) { } }
        shotObserver = null
    }

    /** Oxirgi 10 daqiqadagi hali saqlanmagan skrinshotlarni tarixga qo'shadi. */
    private fun checkNewScreenshot() {
        if (!TypingPrefs.clipOn(this) || !TypingPrefs.clipImagesOn(this) || !MediaAccess.has(this)) return
        val app = applicationContext
        worker.execute {
            try {
                val prefs = app.getSharedPreferences("yulemdo_typing", MODE_PRIVATE)
                var last = prefs.getLong("last_shot_id", -1L)
                val media = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val idCol = android.provider.MediaStore.Images.Media._ID
                val dateCol = android.provider.MediaStore.Images.Media.DATE_ADDED
                val proj = arrayOf(
                    idCol,
                    android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                    android.provider.MediaStore.Images.Media.DATA
                )
                val since = System.currentTimeMillis() / 1000 - 600
                var added = false
                app.contentResolver.query(media, proj, "$dateCol >= ?", arrayOf(since.toString()), "$idCol ASC")?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        if (id <= last) continue
                        val hint = ((c.getString(1) ?: "") + " " + (c.getString(2) ?: "")).lowercase()
                        if (listOf("screenshot", "screen_shot", "skrin", "скриншот").none { hint.contains(it) }) continue
                        // O'qib bo'lmasa (fayl hali yozilayotgan bo'lsa) keyingi safar qayta urinamiz
                        if (!ClipStorage.addImage(app, android.content.ContentUris.withAppendedId(media, id))) break
                        last = id
                        prefs.edit().putLong("last_shot_id", id).apply()
                        added = true
                    }
                }
                if (added) main.post { if (::clipPanel.isInitialized && clipPanel.visibility == View.VISIBLE) clipPanel.refresh() }
            } catch (e: Exception) {
                android.util.Log.w("Yulemdo", "screenshot watch", e)
            }
        }
    }

    /** Ruxsat yo'q bo'lsa, nusxalanganlar birinchi ochilganda bir marta so'raladi. */
    private fun askMediaOnce() {
        if (!TypingPrefs.clipOn(this) || !TypingPrefs.clipImagesOn(this) || MediaAccess.has(this)) return
        val prefs = getSharedPreferences("yulemdo_typing", MODE_PRIVATE)
        if (prefs.getBoolean("asked_media", false)) return
        prefs.edit().putBoolean("asked_media", true).apply()
        MediaAccess.request(this)
    }

    private var lastImageUri: String? = null
    private var selfClipUri: String? = null   // o'zimiz qo'ygan rasm nusxasi qayta saqlanmasin

    /** Tarixdagi rasmni maydonga qo'yadi; maydon rasm qabul qilmasa, nusxa sifatida tizim buferiga qo'yadi. */
    private fun pasteClipImage(entry: String) {
        val file = ClipStorage.imageFile(this, entry)
        if (!file.exists()) return
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.clipimages", file)
            val ei = currentInputEditorInfo
            val ic = currentInputConnection
            val accepts = ei != null && androidx.core.view.inputmethod.EditorInfoCompat.getContentMimeTypes(ei)
                .any { android.content.ClipDescription.compareMimeTypes("image/jpeg", it) }
            if (accepts && ic != null) {
                val info = androidx.core.view.inputmethod.InputContentInfoCompat(
                    uri, android.content.ClipDescription("image", arrayOf("image/jpeg")), null
                )
                val flags = if (Build.VERSION.SDK_INT >= 25) androidx.core.view.inputmethod.InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION else 0
                if (androidx.core.view.inputmethod.InputConnectionCompat.commitContent(ic, ei, info, flags, null)) {
                    hideEmoji()
                    return
                }
            }
            selfClipUri = uri.toString()
            clipManager?.setPrimaryClip(android.content.ClipData.newUri(contentResolver, "image", uri))
            val msg = when (lang) {
                Languages.RU -> "Поле не принимает изображения. Изображение скопировано — нажмите и удерживайте поле, затем «Вставить»"
                Languages.EN -> "This field doesn't accept images. Image copied — long-press the field and choose Paste"
                Languages.KAA -> "Bul maydan súwretti qabıllamaydı. Súwret kóshirildi — maydandı uzaq basıp «Qoyıw»dı tańlań"
                Languages.UZC -> "Бу майдон расмни қабул қилмайди. Расм нусхаланди — майдонни босиб туриб «Қўйиш»ни танланг"
                else -> com.yulemdokeyboard.AppStrings.uzFor(lang, "Bu maydon rasm qabul qilmaydi. Rasm nusxalandi — maydonni bosib turib «Qöyiş»ni tanlang")
            }
            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
        } catch (_: Exception) { }
    }

    /** fromOpen = true: bo'lim ochilganda tekshirish. Oldin ko'rilgan nusxa qayta qo'shilmaydi (o'chirilgani qaytib kelmaydi). */
    private fun captureClip(fromOpen: Boolean = false) {
        try {
            if (!TypingPrefs.clipOn(this)) return
            val cm = clipManager ?: return
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            if (Build.VERSION.SDK_INT >= 33) {
                val sensitive = clip.description.extras
                    ?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, false) == true
                if (sensitive) return
            }
            val item = clip.getItemAt(0)
            val desc = clip.description
            val time = if (Build.VERSION.SDK_INT >= 26) desc.timestamp else 0L
            val sig = "$time:${(item.uri?.toString() ?: item.text?.toString() ?: "").hashCode()}"
            val prefs = getSharedPreferences("yulemdo_typing", MODE_PRIVATE)
            if (fromOpen && prefs.getString("last_clip_sig", null) == sig) return
            prefs.edit().putString("last_clip_sig", sig).apply()
            if (isPasswordField(currentInputEditorInfo)) return
            val uri = item.uri
            val isImage = (0 until desc.mimeTypeCount).any { desc.getMimeType(it).startsWith("image/") } ||
                (uri != null && try { contentResolver.getType(uri)?.startsWith("image/") == true } catch (_: Exception) { false })
            if (isImage && uri != null) {
                // Rasm / skrinshot: sozlamada yoqilgan bo'lsa saqlanadi (fonda, kichraytirilgan holda)
                if (!TypingPrefs.clipImagesOn(this)) return
                val u = uri.toString()
                if (u == lastImageUri || u == selfClipUri) return
                lastImageUri = u
                worker.execute {
                    if (ClipStorage.addImage(applicationContext, uri)) {
                        main.post { if (::clipPanel.isInitialized && clipPanel.visibility == View.VISIBLE) clipPanel.refresh() }
                    } else {
                        // Rasm o'qilmadi: URI havolasi matn bo'lib tarixga tushmasin
                        android.util.Log.w("Yulemdo", "clip image not saved: $uri")
                    }
                }
                return
            }
            // Matnsiz fayl havolasi (content://...) tarixga matn bo'lib tushmasin
            if (uri != null && item.text == null && uri.scheme == "content") return
            val t = item.coerceToText(this)?.toString() ?: return
            ClipStorage.addRecent(this, t)
            if (::clipPanel.isInitialized && clipPanel.visibility == View.VISIBLE) clipPanel.refresh()
        } catch (_: Exception) { }
    }

    // Kirish oynasi (frame) BIR MARTA yaratiladi va butun umr shu qoladi. Tun/kun almashganda faqat ichi qayta quriladi
    // (setInputView qayta chaqirilmaydi) - aks holda klaviatura oynasi bo'sh / ko'rinmas bo'lib qolishi mumkin edi.
    override fun onCreateInputView(): View {
        frame = FrameLayout(this)
        buildContent()
        return frame
    }

    private fun buildContent() {
        frame.removeAllViews()
        noticeView = null
        builtNight = KeyboardView.isNight(this)
        keyboardView = KeyboardView(this)
        keyboardView.onKeyPressed = { key -> try { handleKey(key) } catch (e: Exception) { android.util.Log.w("Yulemdo", "key error", e) } }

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
        strip = SuggestionStrip(this, onPick = { pickSuggestion(it) }, onClose = { closeStrip() })
        val top = FrameLayout(this).apply { setBackgroundColor(KeyboardView.toolbarColorFor(this@YulemdoInputMethodService)) }
        top.addView(buildToolbar(), FrameLayout.LayoutParams(-1, -1))
        top.addView(strip, FrameLayout.LayoutParams(-1, -1))
        toolbarView = top
        root.addView(
            top,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ((if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) 34 else 44) * resources.displayMetrics.density).toInt())
        )
        panelHeightPx = keyboardView.desiredHeight(5)
        // Vertikal: emoji paneli (qidiruvda yuqorida), nusxalar paneli, klaviatura
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(
            emojiPanel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeightPx)
        )
        clipPanel = ClipboardPanel(
            this,
            baseHeight = panelHeightPx,
            onPaste = { text ->
                if (ClipStorage.isImage(text)) pasteClipImage(text)
                else { currentInputConnection?.commitText(text, 1); resetTyping(); hideEmoji() }
            },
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
        sectionsPanel = SectionsPanel(this, onOneHand = { applyOneHand() }) { hideEmoji() }
        sectionsPanel.visibility = View.GONE
        body.addView(sectionsPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeightPx))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        emojiPanel.visibility = View.GONE

        loadLang()
        applySpaceLabel()
        showPage(Page.LETTERS)
        loadFont()
        oneHandRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        frame.addView(oneHandRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        applyOneHand()
        keyboardView.previewHost = frame
        frame.requestLayout()
    }

    // ===== Bir qo'l rejimi: klaviatura bir tomonga suriladi, bo'sh joyda kattalashtirish va tomon almashtirish tugmalari =====
    private var oneHandRow: LinearLayout? = null

    private fun applyOneHand() {
        val row = oneHandRow ?: return
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val on = TypingPrefs.oneHandOn(this) && !land
        row.removeAllViews()
        if (!on) {
            row.addView(root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return
        }
        val left = TypingPrefs.oneHandLeft(this)
        val d = resources.displayMetrics.density
        val screen = resources.displayMetrics.widthPixels
        val sideW = (screen * 0.24f).toInt()
        val night = KeyboardView.isNight(this)
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            setBackgroundColor(android.graphics.Color.parseColor(if (night) "#3A3A3C" else "#D4D4D8"))
            setPadding(0, 0, 0, (16 * d).toInt())
        }
        fun button(label: String, desc: String, onClick: () -> Unit) {
            side.addView(android.widget.TextView(this).apply {
                text = label
                contentDescription = desc
                textSize = 30f
                gravity = android.view.Gravity.CENTER
                setTextColor(if (night) android.graphics.Color.WHITE else android.graphics.Color.BLACK)
                setOnClickListener {
                    com.yulemdokeyboard.Haptics.tick(context)
                    dismissPopups()
                    onClick()
                    // Bosilgan tugma o'z ro'yxatidan olinayotgani uchun keyingi kadrda qayta quriladi
                    main.post { applyOneHand() }
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (64 * d).toInt()))
        }
        button("\u2922", "Full width") {
            TypingPrefs.setOneHand(this, false)
            if (::sectionsPanel.isInitialized && sectionsPanel.visibility == View.VISIBLE) sectionsPanel.refresh()
        }
        button(if (left) "\u203A" else "\u2039", "Switch side") { TypingPrefs.setOneHandLeft(this, !left) }

        val keys = LinearLayout.LayoutParams(screen - sideW, ViewGroup.LayoutParams.WRAP_CONTENT)
        val panel = LinearLayout.LayoutParams(sideW, ViewGroup.LayoutParams.MATCH_PARENT)
        if (left) { row.addView(root, keys); row.addView(side, panel) }
        else { row.addView(side, panel); row.addView(root, keys) }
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

    private val toolIcons = ArrayList<View>()
    private fun toolCirclePx(land: Boolean) = ((if (land) 28 else 34) * resources.displayMetrics.density).toInt()
    private fun circleBg(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

    /** Samsung uslubi: kichik dumaloq tugmalar (emoji, shrift, nusxalar, sozlamalar). */
    private fun buildToolbar(): View {
        val night = KeyboardView.isNight(this)
        val iconColor = if (night) Color.parseColor("#FFFFFF") else Color.parseColor("#000000")
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val size = toolCirclePx(land)
        toolIcons.clear()
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addCell(v: View) {
            val cell = FrameLayout(this)
            cell.addView(v, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            toolIcons.add(v)
            bar.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        fun btn(type: IconView.Type, onClick: () -> Unit) {
            val v = IconView(this, type, iconColor).apply {
                isClickable = true
                background = circleBg(KeyboardView.circleColorFor(this@YulemdoInputMethodService))
                setOnClickListener {
                    com.yulemdokeyboard.Haptics.tick(this@YulemdoInputMethodService)
                    onClick()
                }
            }
            pressFeedback(v)
            addCell(v)
        }
        btn(IconView.Type.SMILE) { if (emojiPanel.visibility == View.VISIBLE) hideEmoji() else showEmoji() }
        // Shrift tugmasi: bosish - yoqish/o'chirish, bosib turish - shrift tanlash
        fontIcon = IconView(this, IconView.Type.FONT, iconColor).apply {
            isClickable = true
            setOnClickListener {
                com.yulemdokeyboard.Haptics.tick(this@YulemdoInputMethodService)
                toggleFont()
            }
            setOnLongClickListener {
                com.yulemdokeyboard.Haptics.tick(this@YulemdoInputMethodService, long = true)
                showFontMenu(this)
                true
            }
        }
        pressFeedback(fontIcon)
        addCell(fontIcon)
        refreshFontIcon()
        btn(IconView.Type.CLIPBOARD) { if (clipPanel.visibility == View.VISIBLE) hideEmoji() else showClipboard() }
        btn(IconView.Type.GEAR) { openApp(MainActivity::class.java) }
        btn(IconView.Type.MORE) { if (sectionsPanel.visibility == View.VISIBLE) hideEmoji() else showSections() }
        toolbarIcons = bar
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
        fontIcon.background = circleBg(
            if (fontStyle != null) (if (night) Color.parseColor("#55555A") else Color.parseColor("#B4B7BF"))
            else KeyboardView.circleColorFor(this)
        )
        fontIcon.invalidate()
    }

    private fun setFont(st: FontStyles.Style?) {
        fontStyle = st
        FontStyles.setActive(this, st?.id ?: "")
        lastLen = 1
        refreshFontIcon()
    }

    private fun toggleFont() {
        if (fontStyle != null) { chooseFont(null); return }
        val last = FontStyles.byId(FontStyles.getLast(this), lang)
        if (last == null) showFontMenu(fontIcon) else chooseFont(last)
    }

    /** Shriftni yoqadi / o'chiradi va mos tilda qisqa xabar ko'rsatadi. */
    private fun chooseFont(st: FontStyles.Style?) {
        setFont(st)
        showNotice(fontNotice(st != null))
    }

    /** Xabar tili: klaviatura tili; o'z (custom) tilda - ilova tili. */
    private fun fontNotice(on: Boolean): String {
        val l = if (Languages.isBuiltin(lang)) lang else (AppStrings.getLang(this) ?: AppStrings.UZ)
        return when (l) {
            AppStrings.RU -> if (on) "Шрифт включён" else "Шрифт выключен"
            AppStrings.EN -> if (on) "Font enabled" else "Font disabled"
            AppStrings.KAA -> if (on) "Shrift qosíldí" else "Shrift óshirildi"
            else -> AppStrings.uzFor(l, if (on) "Şrift yoqildi" else "Şrift öçirildi")
        }
    }

    private var noticeView: TextView? = null

    /** Klaviatura ustida qisqa, yumshoq paydo bo'lib yo'qoladigan xabar (har bosishda yangisi eskisini almashtiradi). */
    private fun showNotice(msg: String) {
        if (!::frame.isInitialized) return
        val d = resources.displayMetrics.density
        val night = KeyboardView.isNight(this)
        noticeView?.let { old -> old.animate().cancel(); (old.parent as? ViewGroup)?.removeView(old) }
        val tv = TextView(this).apply {
            text = msg
            textSize = 14f
            maxLines = 1
            gravity = Gravity.CENTER
            setTextColor(if (night) Color.WHITE else Color.BLACK)
            setPadding((18 * d).toInt(), (8 * d).toInt(), (18 * d).toInt(), (8 * d).toInt())
            background = com.yulemdokeyboard.WarmBg(night, 20 * d, d)
            elevation = 8 * d
            alpha = 0f
        }
        noticeView = tv
        frame.addView(
            tv,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (5 * d).toInt() }
        )
        tv.translationY = -6 * d
        tv.animate().alpha(1f).translationY(0f).setDuration(140).withEndAction {
            tv.animate().alpha(0f).setStartDelay(1100).setDuration(220).withEndAction {
                (tv.parent as? ViewGroup)?.removeView(tv)
                if (noticeView === tv) noticeView = null
            }.start()
        }.start()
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

        val sample = if (lang == Languages.RU || lang == Languages.UZC) "Клавиатура" else "Yulemdo"
        val paint = android.graphics.Paint()
        val styles = FontStyles.forLang(lang).filter { st ->
            // Qurilma shu belgilarni chiza olmasa (kvadratcha chiqsa), ro'yxatdan chiqarib tashlaymiz
            FontStyles.supported(st, paint)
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
        cell(normalLabel(), fontStyle == null) { chooseFont(null) }
        styles.forEach { st -> cell(FontStyles.apply(st, sample), fontStyle?.id == st.id) { chooseFont(st) } }

        val box = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setPadding(pad, pad, pad, pad)
            elevation = 8 * d
            background = com.yulemdokeyboard.WarmBg(night, 16 * d, d)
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

    /** Ilovani "Tillar" bo'limida ochadi (til qo'shish / yoqish). */
    private fun openLanguages() {
        dismissPopups()
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_SECTION, MainActivity.SEC_LANGS)
        startActivity(i)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // Ruxsat keyin berilgan bo'lishi mumkin: kuzatuvni yoqamiz va o'tkazib yuborilganlarni olamiz
        syncShotWatch()
        checkNewScreenshot()
        editorInfo = info
        syncShotWatch()   // ruxsat endi berilgan / sozlama o'zgargan bo'lishi mumkin
        if (::root.isInitialized && builtNight != KeyboardView.isNight(this)) rebuildInput()
        resetTyping()
        hideEmoji()
        refreshThemeViews()
        loadLang()
        applySpaceLabel()
        showPage(resolveInputPage(info))
        applyEnterAction(info)
        loadFont()
        suggestionsAllowed = allowsSuggestions(info)
        capSentences = isCapSentences(info)
        lastCorrection = null
        dismissedStart = -1
        rejected.clear()
        if (TypingPrefs.dictOn(this)) Dictionary.get(this, lang)
        refreshSuggestions()
        maybeAutoCapitalize()
    }

    /** Maydon turiga (raqam, telefon, sana/vaqt) qarab mos klaviatura sahifasini tanlaydi. */
    private fun resolveInputPage(info: EditorInfo?): Page {
        val cls = info?.inputType?.and(android.text.InputType.TYPE_MASK_CLASS) ?: android.text.InputType.TYPE_CLASS_TEXT
        return when (cls) {
            android.text.InputType.TYPE_CLASS_PHONE -> Page.PHONE
            android.text.InputType.TYPE_CLASS_NUMBER, android.text.InputType.TYPE_CLASS_DATETIME -> Page.NUMBER
            else -> Page.LETTERS
        }
    }

    /** Enter tugmasi ikonkasini joriy maydonning imeOptions amaliga (qidiruv, yuborish, tayyor ...) moslaydi. */
    private fun applyEnterAction(info: EditorInfo?) {
        if (!::keyboardView.isInitialized) return
        val opts = info?.imeOptions ?: 0
        val noAction = opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        keyboardView.enterAction = if (noAction) EditorInfo.IME_ACTION_UNSPECIFIED else opts and EditorInfo.IME_MASK_ACTION
    }

    /** Maydon gap boshida katta harf so'rayaptimi (TYPE_TEXT_FLAG_CAP_SENTENCES). */
    private fun isCapSentences(info: EditorInfo?): Boolean {
        val type = info?.inputType ?: return false
        if (type and android.text.InputType.TYPE_MASK_CLASS != android.text.InputType.TYPE_CLASS_TEXT) return false
        return type and android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
    }

    /**
     * Gap boshida (maydon bo'sh, yoki tinish belgisi + probeldan keyin) avtomatik Shift yoqadi.
     * CAPS LOCK yoqilgan bo'lsa yoki maydon bunday so'ramasa - hech narsa qilmaydi.
     */
    private fun maybeAutoCapitalize() {
        if (!capSentences || capsLock || shiftOn) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(3, 0)?.toString() ?: ""
        val trimmed = before.trimEnd(' ', '\u00A0', '\n')
        val atStart = before.isEmpty()
        val afterSentence = before.isNotEmpty() && before.last().let { it == ' ' || it == '\n' } &&
            (trimmed.isEmpty() || trimmed.last() in ".!?")
        if (atStart || afterSentence) {
            shiftOn = true
            syncShift()
        }
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        refreshSuggestions()
        maybeAutoCapitalize()
    }

    /**
     * Ilovadagi quyosh/oy tugmasi bosilgan bo'lishi mumkin: klaviatura har ochilganda
     * (maydonga bosilganda) o'z rangini (oq/qora) ilovaning joriy rejimiga moslab yangilaydi.
     */
    private fun refreshThemeViews() {
        if (!::keyboardView.isInitialized) return
        val bg = KeyboardView.backgroundColorFor(this)
        root.setBackgroundColor(bg)
        toolbarView?.setBackgroundColor(KeyboardView.toolbarColorFor(this))
        keyboardView.refreshTheme()
        keyboardView.invalidate()
        if (::emojiPanel.isInitialized) emojiPanel.setBackgroundColor(bg)
        if (::clipPanel.isInitialized) clipPanel.setBackgroundColor(bg)
        refreshFontIcon()
    }

    // ===== Sahifalar / tillar =====
    private fun letterLayout(): KeyboardLayout = LayoutStorage.getLayoutFor(this, lang)

    /** Harflar sahifasi tepasiga alohida raqamlar qatori (1..0) qo'shadi; qolgan qatorlar bir pog'ona pastga suriladi. */
    private fun withNumberRow(l: KeyboardLayout): KeyboardLayout {
        val keys = mutableListOf<KeyData>()
        "1234567890".forEachIndexed { i, c -> keys.add(KeyData(c.toString(), c.toString(), row = 0, col = i)) }
        l.keys.forEach { keys.add(it.copy(row = it.row + 1)) }
        return KeyboardLayout(l.name, l.rows + 1, l.cols, keys)
    }

    /**
     * Raqam (TYPE_CLASS_NUMBER / DATETIME) yoki telefon (TYPE_CLASS_PHONE) maydonlari uchun ixcham raqamli to'r.
     * phone=true bo'lsa "+", "*", "#" qo'shiladi; aks holda "," "." va to'liq klaviaturaga qaytish (ABC) tugmasi bo'ladi.
     */
    private fun numberPadLayout(phone: Boolean): KeyboardLayout {
        val keys = mutableListOf<KeyData>()
        listOf("1", "2", "3").forEachIndexed { c, v -> keys.add(KeyData(v, v, row = 0, col = c)) }
        listOf("4", "5", "6").forEachIndexed { c, v -> keys.add(KeyData(v, v, row = 1, col = c)) }
        listOf("7", "8", "9").forEachIndexed { c, v -> keys.add(KeyData(v, v, row = 2, col = c)) }

        if (phone) {
            keys.add(KeyData("+", "+", row = 3, col = 0))
        } else {
            keys.add(KeyData("ABC", SpecialCodes.LETTERS, row = 3, col = 0, isSpecial = true))
        }
        keys.add(KeyData("0", "0", row = 3, col = 1))
        val right = if (phone) "#" else "."
        keys.add(KeyData(right, right, row = 3, col = 2))

        keys.add(KeyData("", SpecialCodes.BACKSPACE, row = 0, col = 3, isSpecial = true))
        val midRight = if (phone) "*" else ","
        keys.add(KeyData(midRight, midRight, row = 1, col = 3))
        keys.add(KeyData("", SpecialCodes.ENTER, row = 2, col = 3, isSpecial = true))

        return KeyboardLayout(if (phone) "Telefon" else "Raqamlar", 4, 4, keys)
    }

    // Belgilar sahifalari uchun qatorlar (0 = raqamlar qatori o'rnida, 1..3 = harf qatorlari o'rnida).
    // 1-sahifa: raqamlar + keng tarqalgan belgilar; 2-sahifa: matematika, valyuta; 3-sahifa: strelka, shakllar.
    private val symPools: Map<Int, List<List<String>>> = mapOf(
        1 to listOf(
            "1234567890".map { it.toString() },
            listOf("-", "+", "@", "#", "$", "€", "£", "&", "_", "(", ")"),
            listOf("[", "]", "/", "*", "\"", "'", "!", ":", ";", "="),
            listOf("^", "%", "<", ">", "{", "}", "\\", "|", "`", "~")
        ),
        2 to listOf(
            listOf("₁", "₂", "₃", "₄", "₅", "₆", "₇", "₈", "₉", "₀"),   // pastki indekslar
            listOf("±", "×", "÷", "√", "π", "∞", "≈", "≠", "≤", "≥", "∆"),
            listOf("¢", "¥", "₽", "₴", "₺", "₹", "₩", "¤", "฿", "₦", "‰"),
            listOf("™", "©", "®", "§", "¶", "†", "‡", "…", "«", "»")
        ),
        3 to listOf(
            listOf("←", "↑", "→", "↓", "⇐", "⇑", "⇒", "⇓", "⇔", "⇕"),
            listOf("★", "☆", "✦", "✧", "♡", "♢", "♧", "♤", "✓", "✗", "✕"),
            listOf("■", "□", "▲", "△", "▼", "▽", "●", "○", "◆", "◇", "◎"),
            listOf("♪", "♫", "♩", "♬", "※", "⁂", "∴", "∵", "⊕", "⊗")
        )
    )

    // Eski (saqlangan) joylashuvlarda pastki qatorda "?" bo'lsa: 1-sahifada "?", qolgan sahifalarda shu joyda boshqa belgi
    private val symQuestion = mapOf(1 to "?", 2 to "\u00BF", 3 to "\u00A1")

    // O'tish tugmasi (shift o'rnida): 1 -> 2 -> 3 -> 1
    private val symToggles = mapOf(
        1 to ("=\\<" to SpecialCodes.SYMBOLS2),
        2 to ("\u2605\u2192" to SpecialCodes.SYMBOLS3),
        3 to ("123" to SpecialCodes.SYMBOLS1)
    )

    /**
     * Belgilar sahifasi harf sahifasining AYNAN o'zidek joylashadi: shift o'rnida o'tish tugmasi,
     * pastki qatorda "123" o'rnida "ABC"; globus, vergul, space, nuqta, enter, backspace - o'sha joyda, o'sha kenglikda.
     * Faqat harf va raqam tugmalari o'rnida belgilar chiqadi. "?" faqat 1-sahifada turadi (pastki qatordagi o'z joyida).
     * (Foydalanuvchi muharrirda o'z belgilar sahifasini saqlagan bo'lsa - o'sha ishlatiladi.)
     */
    private fun alignedSymbols(pageNo: Int): KeyboardLayout {
        if (LayoutStorage.hasCustomSymbols(this, pageNo)) return LayoutStorage.getSymbolsLayout(this, pageNo)
        val base = withNumberRow(letterLayout())
        val spaceRow = base.keys.firstOrNull { it.code == SpecialCodes.SPACE }?.row ?: Int.MAX_VALUE
        val hasQ = base.keys.any { it.row == spaceRow && !it.isSpecial && it.code == "?" }
        // "?" 1-sahifaning belgilar qatorida turadi; pastki qatorda ham bo'lsa (eski joylashuv) takrorlanmasin
        // 1-sahifada "?" aynan "!" tagida turadi (qatorlardagi tugmalar soni tilga qarab har xil)
        val source = symPools.getValue(pageNo).toMutableList()
        if (pageNo == 1) {
            fun letters(r: Int) = base.keys.count { it.row == r && !it.isSpecial }
            val below = source[3].toMutableList()
            val at = (source[2].indexOf("!") - (letters(2) - letters(3)) / 2).coerceIn(0, maxOf(0, letters(3) - 1))
            below.add(at.coerceAtMost(below.size), "?")
            source[3] = below
        }
        val pools = source.map { row -> if (hasQ) row.map { c -> if (c == "?") "\u00A6" else c } else row }
        val used = IntArray(pools.size)
        val (toggleLabel, toggleCode) = symToggles.getValue(pageNo)
        val q = symQuestion.getValue(pageNo)
        val keys = mutableListOf<KeyData>()
        base.keys.sortedWith(compareBy<KeyData>({ it.row }, { it.col })).forEach { k ->
            when {
                k.isSpecial && k.code == SpecialCodes.SHIFT ->
                    keys.add(k.copy(label = toggleLabel, code = toggleCode))
                k.isSpecial && k.code == SpecialCodes.SYMBOLS ->
                    keys.add(k.copy(label = "ABC", code = SpecialCodes.LETTERS))
                !k.isSpecial && k.row == spaceRow ->
                    keys.add(if (k.code == "?") k.copy(label = q, code = q) else k.copy())
                k.isSpecial || k.row >= pools.size -> keys.add(k.copy())
                else -> {
                    val pool = pools[k.row]
                    val i = used[k.row]++
                    if (i < pool.size) keys.add(k.copy(label = pool[i], code = pool[i]))
                }
            }
        }
        return KeyboardLayout(base.name, base.rows, base.cols, keys)
    }

    private fun showPage(p: Page) {
        page = p
        shiftOn = false
        capsLock = false
        syncShift()
        keyboardView.altKeys =
            // 1-belgilar sahifasida raqamni bosib tursangiz - daraja; harflar sahifasida raqamlar oddiy
            if (p == Page.SYM1) "1234567890".indices.associate { "1234567890"[it].toString() to "¹²³⁴⁵⁶⁷⁸⁹⁰"[it].toString() }
            else if (p != Page.LETTERS) emptyMap()
            else when (lang) {
                Languages.RU -> mapOf("е" to "ё", "ь" to "ъ")
                Languages.UZ2 -> mapOf("ʻ" to "ʼ")
                Languages.UZC -> mapOf("е" to "ё", "х" to "ъ", "т" to "ь", "ш" to "щ", "и" to "ы")
                else -> emptyMap()
            }
        keyboardView.layoutModel = when (p) {
            Page.LETTERS -> withNumberRow(letterLayout())
            Page.SYM1 -> alignedSymbols(1)
            Page.SYM2 -> alignedSymbols(2)
            Page.SYM3 -> alignedSymbols(3)
            Page.NUMBER -> numberPadLayout(phone = false)
            Page.PHONE -> numberPadLayout(phone = true)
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
        lastCorrection = null
        refreshSuggestions()
    }

    private var langOverlay: LangOverlay? = null

    /**
     * Globus tugmasi bosib turilganda: tillar klaviatura bo'ylab dumaloq tugmalar bo'lib yoyiladi,
     * orqa fon blur bo'ladi. Barmoq ko'tarilganda oyna yopilmaydi - tilni bosib tanlanadi,
     * bo'sh joyga bosilsa yopiladi.
     */
    private fun showLangMenu() {
        langOverlay?.dismissNow()
        if (!::frame.isInitialized || keyboardView.windowToken == null) return
        val night = KeyboardView.isNight(this)
        val langList = LayoutStorage.getEnabledLanguages(this)
        val ov = LangOverlay(
            this, night, langList, lang, root,
            onPick = { l -> switchTo(l) },
            onClosed = {
                langOverlay = null
                if (::keyboardView.isInitialized) { keyboardView.langMenuMove = null; keyboardView.langMenuRelease = null }
            },
            // Hamma til qo'shilmagan bo'lsa (masalan, 1-2 ta til yoqilgan) - "+" tugmasi chiqadi
            showAdd = langList.size < Languages.order.size,
            onAdd = { openLanguages() }
        )
        // Globus tugmasi markazi va klaviatura maydoni (frame koordinatalarida)
        val fl = IntArray(2); frame.getLocationOnScreen(fl)
        val kl = IntArray(2); keyboardView.getLocationOnScreen(kl)
        val rect = keyboardView.keyRectFor(SpecialCodes.LANG_SWITCH)
        ov.origin = floatArrayOf(
            (kl[0] - fl[0]) + (rect?.centerX() ?: (keyboardView.width / 2f)),
            (kl[1] - fl[1]) + (rect?.centerY() ?: (keyboardView.height / 2f))
        )
        ov.area = android.graphics.Rect(
            kl[0] - fl[0], kl[1] - fl[1],
            kl[0] - fl[0] + keyboardView.width, kl[1] - fl[1] + keyboardView.height
        )
        langOverlay = ov
        // MUHIM: MATCH_PARENT emas, aniq balandlik. Aks holda WRAP_CONTENT frame butun ekranga cho'zilib,
        // klaviatura yuqoriga siljib ketardi. Endi frame o'lchami o'zgarmaydi - klaviatura joyida turadi.
        val ovH = if (root.height > 0) root.height else frame.height
        if (ovH <= 0) { langOverlay = null; return }
        frame.addView(ov, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ovH, Gravity.TOP or Gravity.START))
        keyboardView.langMenuMove = { rx, ry -> ov.hover(rx, ry) }
        ov.holding = true   // barmoq ko'tarilmaguncha oyna yopilmaydi
        ov.fingerStillDown = { ::keyboardView.isInitialized && keyboardView.isLangMenuHeld() }
        keyboardView.langMenuRelease = { rx, _ ->
            ov.clearHover()
            // rx < 0 - teginish bekor qilindi (barmoq hali bosilgan bo'lishi mumkin): oyna yopilmaydi
            if (rx < 0f) ov.onTouchCancelled() else ov.onFingerUp()
        }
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
                    searchQuery.setLength(clusterStart(searchQuery))
                    emojiPanel.setQuery(searchQuery.toString())
                }
                return true
            }
            SpecialCodes.ENTER, SpecialCodes.EMOJI, "\uD83D\uDE42", SpecialCodes.LANG_PICKER -> return true
            SpecialCodes.SHIFT, SpecialCodes.SYMBOLS, SpecialCodes.SYMBOLS1, SpecialCodes.SYMBOLS2, SpecialCodes.SYMBOLS3,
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

    private fun showSections() {
        hideStrip()
        sectionsPanel.refresh()
        keyboardView.visibility = View.GONE
        emojiPanel.visibility = View.GONE
        clipPanel.visibility = View.GONE
        sectionsPanel.visibility = View.VISIBLE
    }

    private fun showEmoji() {
        hideStrip()
        emojiPanel.setLang(lang)
        sectionsPanel.visibility = View.GONE
        keyboardView.visibility = View.GONE
        clipPanel.visibility = View.GONE
        emojiPanel.visibility = View.VISIBLE
    }

    private fun showClipboard() {
        askMediaOnce()
        syncShotWatch()
        checkNewScreenshot()
        captureClip(fromOpen = true)
        hideStrip()
        sectionsPanel.visibility = View.GONE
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
        if (::sectionsPanel.isInitialized) sectionsPanel.visibility = View.GONE
        keyboardView.visibility = View.VISIBLE
        refreshSuggestions()
    }

    private fun syncShift() {
        keyboardView.shiftOn = shiftOn
        keyboardView.capsLock = capsLock
        keyboardView.invalidate()
    }

    // ===== Lug'at va avto to'g'rilash =====
    private fun allowsSuggestions(info: EditorInfo?): Boolean {
        val type = info?.inputType ?: return false
        if (type and android.text.InputType.TYPE_MASK_CLASS != android.text.InputType.TYPE_CLASS_TEXT) return false
        if (type and android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return false
        return (type and android.text.InputType.TYPE_MASK_VARIATION) !in setOf(
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,
            android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            android.text.InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            android.text.InputType.TYPE_TEXT_VARIATION_URI
        )
    }

    private fun dictActive() = suggestionsAllowed && !searchMode && fontStyle == null &&
        Dictionary.supports(this, lang) && TypingPrefs.dictOn(this)

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '\u2019' || c == '\u2018' || c == '\u02BB' || c == '\u02BC'

    /** Kursor oldidagi so'z. So'z o'rtasida yoki matn belgilangan bo'lsa - bo'sh. */
    private fun currentWord(): String {
        val ic = currentInputConnection ?: return ""
        if (!ic.getSelectedText(0).isNullOrEmpty()) return ""
        if (ic.getTextAfterCursor(1, 0)?.firstOrNull()?.let { isWordChar(it) } == true) return ""
        val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: return ""
        val word = before.takeLastWhile { isWordChar(it) }
        // raqam yoki "@", "#" ga yopishgan bo'lak so'z hisoblanmaydi
        val prev = before.dropLast(word.length).lastOrNull()
        if (prev != null && (prev.isDigit() || prev == '@' || prev == '#' || prev == '_')) return ""
        return word.trimStart('\'', '\u2018', '\u2019')
    }

    private fun wordStart(word: String): Int {
        val ic = currentInputConnection ?: return -1
        val text = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return -1
        return text.startOffset + text.selectionStart - word.length
    }

    private fun hideStrip() {
        wanted = ""
        if (!::strip.isInitialized) return
        strip.hide()
        toolbarIcons.visibility = View.VISIBLE
    }

    private fun closeStrip() {
        dismissedStart = wordStart(currentWord())
        hideStrip()
    }

    // Tavsiyalar yangilanishi ilova bilan sinxron o'qishlarni talab qiladi (3-4 ta). Tez yozish / bosib turishda har
    // tugmada emas, tugmalar tinganda bir marta bajariladi - shunda klaviatura qotmaydi.
    private val refreshRunnable = Runnable { doRefreshSuggestions() }

    private fun refreshSuggestions() {
        main.removeCallbacks(refreshRunnable)
        main.postDelayed(refreshRunnable, 70L)
    }

    private fun doRefreshSuggestions() {
        if (!::strip.isInitialized || !::keyboardView.isInitialized || keyboardView.visibility != View.VISIBLE) return
        val word = if (dictActive()) currentWord() else ""
        if (word.isEmpty()) { dismissedStart = -1; hideStrip(); return }
        if (dismissedStart >= 0 && wordStart(word) == dismissedStart) { hideStrip(); return }
        dismissedStart = -1
        val engine = Dictionary.get(this, lang) ?: return
        wanted = word
        cached?.let { if (it.first == lang + word) { showStrip(word, it.second); return } }
        val key = lang + word
        worker.execute {
            val result = engine.suggest(word)
            main.post {
                if (wanted != word) return@post
                cached = key to result
                showStrip(word, result)
            }
        }
    }

    private fun showStrip(word: String, result: SuggestEngine.Result) {
        val auto = TypingPrefs.autoOn(this) && result.correction != null && SuggestEngine.unify(word.lowercase()) !in rejected
        toolbarIcons.visibility = View.INVISIBLE
        strip.show(word, result.list, auto, KeyboardView.isNight(this))
    }

    private fun pickSuggestion(s: String) {
        val ic = currentInputConnection ?: return
        com.yulemdokeyboard.Haptics.tick(this)
        val word = currentWord()
        if (word.isEmpty()) return
        // chapdagi (yozilgan) so'z tanlansa - u boshqa to'g'rilanmaydi
        if (s == word) rejected.add(SuggestEngine.unify(word.lowercase()))
        ic.beginBatchEdit()
        ic.deleteSurroundingText(word.length, 0)
        ic.commitText("$s ", 1)
        ic.endBatchEdit()
        lastCorrection = null
        resetTyping()
        hideStrip()
    }

    /** Probel / tinish belgisi oldidan: kerak bo'lsa so'zni to'g'rilaydi. end - so'zdan keyin yoziladigan belgi. */
    private fun autoCorrect(end: String) {
        lastCorrection = null
        if (!dictActive() || !TypingPrefs.autoOn(this)) return
        val ic = currentInputConnection ?: return
        val word = currentWord()
        if (word.length < 2 || SuggestEngine.unify(word.lowercase()) in rejected) return
        if (dismissedStart >= 0 && wordStart(word) == dismissedStart) return
        if (word.all { !it.isLowerCase() }) return   // qisqartmalar (BMT, AQŞ)
        val engine = Dictionary.get(this, lang) ?: return
        val result = cached?.takeIf { it.first == lang + word }?.second ?: run {
            // Tavsiya hali tayyor bo'lmasa: fonda hisoblaymiz va ko'pi bilan 60 ms kutamiz (qotmaslik uchun), o'tmasa to'g'rilanmaydi
            try {
                worker.submit(java.util.concurrent.Callable { engine.suggest(word, 3) }).get(60, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (e: Exception) { null }
        } ?: return
        val fix = result.correction ?: return
        // Matn kutilmaganda o'zgargan bo'lsa (ilova bilan sinxron emas) - boshqa joyni buzmaymiz
        if (ic.getTextBeforeCursor(word.length, 0)?.toString() != word) return
        ic.beginBatchEdit()
        ic.deleteSurroundingText(word.length, 0)
        ic.commitText(fix, 1)
        ic.endBatchEdit()
        lastCorrection = word to (fix + end)
    }

    /** To'g'rilashdan keyin darhol o'chirish bosilsa - yozilgan so'z qaytadi. */
    private fun undoCorrection(): Boolean {
        val (typed, put) = lastCorrection ?: return false
        lastCorrection = null
        val ic = currentInputConnection ?: return false
        if (ic.getTextBeforeCursor(put.length, 0)?.toString() != put) return false
        rejected.add(SuggestEngine.unify(typed.lowercase()))
        ic.beginBatchEdit()
        ic.deleteSurroundingText(put.length, 0)
        ic.commitText(typed + put.last(), 1)
        ic.endBatchEdit()
        return true
    }

    // ===== Yozish =====
    private var lastDelTime = 0L

    /**
     * Bitta bosish: kursor oldidagi "grafema"ni (emoji + ZWJ, bayroq, teri rangi, tagiga chizilgan belgilar) butunlay o'chiradi.
     * Tez ketma-ket chaqirilsa (bosib turilgan) - o'qishsiz, to'g'ridan-to'g'ri DEL tugmasi yuboriladi: ilova bilan
     * sinxron aloqa bo'lmagani uchun hech narsa qotmaydi.
     */
    private fun deleteBackward() {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val rapid = now - lastDelTime < 150L
        lastDelTime = now
        if (rapid && fontStyle == null) { sendDel(ic, now); return }
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) { ic.commitText("", 1); return }
        val before = ic.getTextBeforeCursor(64, 0)
        if (before.isNullOrEmpty()) { sendDel(ic, now); return }
        ic.deleteSurroundingText(before.length - clusterStart(before), 0)
    }

    private fun sendDel(ic: android.view.inputmethod.InputConnection, now: Long) {
        val f = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        val vk = android.view.KeyCharacterMap.VIRTUAL_KEYBOARD
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 0, 0, vk, 0, f))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL, 0, 0, vk, 0, f))
    }

    private fun isExtender(cp: Int): Boolean {
        if (cp == 0x200D || cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 || cp == 0x200A) return true
        if (cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F) return true
        val t = Character.getType(cp)
        return t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt() ||
            t == Character.ENCLOSING_MARK.toInt()
    }

    private fun isRegional(cp: Int) = cp in 0x1F1E6..0x1F1FF

    /** end dan oldingi bitta "asosiy belgi + unga yopishgan belgilar" boshlanish indeksi. */
    private fun baseStart(s: CharSequence, end: Int): Int {
        var i = end
        while (i > 0) {
            val cp = Character.codePointBefore(s, i)
            if (isExtender(cp)) i -= Character.charCount(cp) else break
        }
        if (i <= 0) return 0
        val cp = Character.codePointBefore(s, i)
        i -= Character.charCount(cp)
        if (isRegional(cp)) {   // bayroq = ikkita mintaqa belgisi
            var n = 1
            var k = i
            while (k > 0) {
                val c = Character.codePointBefore(s, k)
                if (isRegional(c)) { n++; k -= 2 } else break
            }
            if (n % 2 == 0 && i >= 2) i -= 2
        }
        return i
    }

    /** Matn oxiridagi oxirgi grafema (ZWJ bilan bog'langan emoji ketma-ketligi ham) qayerdan boshlanishini qaytaradi. */
    private fun clusterStart(s: CharSequence): Int {
        var i = baseStart(s, s.length)
        while (i > 0 && s[i - 1] == '\u200D') {
            val j = i - 1
            if (j <= 0) return 0
            i = baseStart(s, j)
        }
        return i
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
    private fun resetTyping() { lastChar = ' '; lastLen = 1; lastOut = ""; lastDigraph = null }

    /** Oxirgi almashtirish: (almashtirilgan belgi ko'rinishi, foydalanuvchi yozgan asl juftlik). Backspace shuni qaytaradi. */
    private var lastDigraph: Pair<String, String>? = null

    /** ş/ç/ö/ğ ga almashtirilgandan keyin darhol o'chirish bosilsa - asl ikki harf ("sh", "ch", "oʻ", "gʻ") qaytadi. */
    private fun undoDigraph(): Boolean {
        val (put, original) = lastDigraph ?: return false
        lastDigraph = null
        val ic = currentInputConnection ?: return false
        if (ic.getTextBeforeCursor(put.length, 0)?.toString() != put) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(put.length, 0)
        ic.commitText(original, 1)
        ic.endBatchEdit()
        return true
    }

    private fun commitWithDigraphCheck(ic: android.view.inputmethod.InputConnection, text: String) {
        if (lang == Languages.UZ && text.length == 1) {
            val nextChar = text[0]
            val match = digraphs.find { it.first == lastChar && it.second == nextChar }
            // Kursor haqiqatan ham oldingi harfdan keyin turganini tekshiramiz (aks holda boshqa matn o'chib ketardi)
            val before = if (match != null) ic.getTextBeforeCursor(lastOut.length.coerceAtLeast(1), 0)?.toString() else null
            if (match != null && before == lastOut) {
                // Oldingi harf shriftlangan bo'lsa, u bir necha belgidan iborat bo'lishi mumkin
                val original = lastOut + FontStyles.apply(fontStyle, text)
                ic.deleteSurroundingText(lastLen, 0)
                val out = FontStyles.apply(fontStyle, match.result.toString())
                ic.commitText(out, 1)
                lastChar = match.result
                lastLen = out.length
                lastOut = out
                lastDigraph = out to original
                return
            }
        }
        val out = FontStyles.apply(fontStyle, text)
        ic.commitText(out, 1)
        lastChar = if (text.length == 1) text[0] else ' '
        lastLen = out.length
        lastOut = out
        lastDigraph = null
    }

    private fun handleKey(key: KeyData) {
        if (searchMode && handleSearchKey(key)) return
        val ic = currentInputConnection ?: return
        when (key.code) {
            SpecialCodes.BACKSPACE -> {
                if (!undoCorrection() && !undoDigraph()) deleteBackward()
                resetTyping()
                maybeAutoCapitalize()
            }
            SpecialCodes.ENTER -> {
                autoCorrect("")
                lastCorrection = null
                val opts = editorInfo?.imeOptions ?: 0
                val action = opts and EditorInfo.IME_MASK_ACTION
                val noEnterAction = opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
                if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    ic.performEditorAction(action)
                } else {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
                resetTyping()
                maybeAutoCapitalize()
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
            SpecialCodes.SYMBOLS3 -> showPage(Page.SYM3)
            SpecialCodes.LETTERS -> showPage(Page.LETTERS)
            SpecialCodes.LANG_SWITCH -> cycleLanguage()
            SpecialCodes.LANG_PICKER -> showLangMenu()
            SpecialCodes.EMOJI, "\uD83D\uDE42" -> showEmoji()
            SpecialCodes.SPACE -> {
                if (keyboardView.repeating) {
                    // Space bosib turilgan: faqat probel yoziladi (to'g'rilash, bosh harf tekshiruvi va lug'at so'rovlari yo'q)
                    lastCorrection = null
                    ic.commitText(" ", 1)
                    lastChar = ' '; lastLen = 1; lastOut = " "; lastDigraph = null
                } else {
                    ic.beginBatchEdit()
                    try { autoCorrect(" "); ic.commitText(" ", 1) } finally { ic.endBatchEdit() }
                    resetTyping(); maybeAutoCapitalize()
                }
            }
            else -> {
                val text = if (shiftOn) key.code.uppercase() else key.code
                if (text.length == 1 && text[0] in ".,!?;:") autoCorrect(text) else lastCorrection = null
                commitWithDigraphCheck(ic, text)
                if (shiftOn && !capsLock) {
                    shiftOn = false
                    syncShift()
                }
            }
        }
        refreshSuggestions()
    }
}
