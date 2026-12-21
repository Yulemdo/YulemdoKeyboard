package com.yulemdokeyboard.ime

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.yulemdokeyboard.AppStrings
import com.yulemdokeyboard.model.Languages
import org.json.JSONArray

/** Nusxalangan matnlar: oxirgi 30 ta va pinlangan 25 ta (SharedPreferences, JSON). */
object ClipStorage {
    const val MAX_RECENT = 30
    const val MAX_PINNED = 25
    private const val PREFS = "yulemdo_clipboard"

    private fun load(ctx: Context, key: String): MutableList<String> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null) ?: return mutableListOf()
        return try {
            val a = JSONArray(raw)
            MutableList(a.length()) { a.getString(it) }
        } catch (e: Exception) { mutableListOf() }
    }

    private fun save(ctx: Context, key: String, list: List<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key, JSONArray(list).toString()).apply()
    }

    fun recent(ctx: Context) = load(ctx, "recent")
    fun pinned(ctx: Context) = load(ctx, "pinned")

    /** Yangi nusxalangan matn: ro'yxat boshiga qo'shiladi, takrori olib tashlanadi, 30 tadan oshsa eskisi ketadi. */
    fun addRecent(ctx: Context, text: String) {
        if (text.isBlank()) return
        val t = text.take(5000)
        if (pinned(ctx).contains(t)) return
        val list = recent(ctx)
        list.remove(t)
        list.add(0, t)
        while (list.size > MAX_RECENT) list.removeAt(list.size - 1)
        save(ctx, "recent", list)
    }

    fun removeRecent(ctx: Context, text: String) {
        val l = recent(ctx); l.remove(text); save(ctx, "recent", l)
    }

    fun clearRecent(ctx: Context) = save(ctx, "recent", emptyList())

    /** false qaytarsa - limit (25) to'lgan. */
    fun pin(ctx: Context, text: String): Boolean {
        val p = pinned(ctx)
        if (p.contains(text)) return true
        if (p.size >= MAX_PINNED) return false
        p.add(0, text)
        save(ctx, "pinned", p)
        removeRecent(ctx, text)
        return true
    }

    fun unpin(ctx: Context, text: String) {
        val p = pinned(ctx); p.remove(text); save(ctx, "pinned", p)
        addRecent(ctx, text)
    }

    fun removePinned(ctx: Context, text: String) {
        val p = pinned(ctx); p.remove(text); save(ctx, "pinned", p)
    }
}

/** Klaviatura tilida (uz / kaa / en / ru) yozuvlar. */
private class ClipStrings(
    val tabRecent: String, val tabPinned: String,
    val emptyRecent: String, val emptyRecentHint: String,
    val emptyPinned: String, val emptyPinnedHint: String,
    val showFull: String, val showLess: String, val limit: String,
    val delete: String, val pin: String, val unpin: String,
    val selectAll: String, val clearAll: String, val confirmClear: String, val cancel: String,
    val kText: String, val kLink: String, val kMail: String, val kPhone: String, val kNum: String, val chars: String,
    val selectedFmt: (Int) -> String
)

private fun clipStrings(lang: String): ClipStrings {
    val u = { v3: String -> AppStrings.uzFor(lang, v3) }
    return when (lang) {
        Languages.RU -> ClipStrings(
            "Недавние", "Закреплённые",
            "Пока пусто", "Скопированный текст появится здесь",
            "Нет закреплённых", "Закрепите важное — оно не удалится само",
            "Полностью", "Свернуть", "Лимит закреплённых — 25. Сначала удалите лишнее",
            "Удалить", "Закрепить", "Открепить",
            "Все", "Очистить", "Подтвердить", "Отмена",
            "Текст", "Ссылка", "Почта", "Телефон", "Число", "симв.",
            { n -> "Выбрано: $n" }
        )
        Languages.EN -> ClipStrings(
            "Recent", "Pinned",
            "Nothing here yet", "Copied text will show up here",
            "No pinned items", "Pin what you need — it never expires",
            "Show full", "Show less", "Pin limit is 25. Remove some first",
            "Delete", "Pin", "Unpin",
            "Select all", "Clear", "Confirm", "Cancel",
            "Text", "Link", "Email", "Phone", "Number", "chars",
            { n -> "$n selected" }
        )
        Languages.KAA -> ClipStrings(
            "Sońǵí", "Bekitilgen",
            "Házirshe bos", "Kóshirilgen tekst usı jerde kórinedi",
            "Bekitilgen joq", "Áhmiyetli tekstti bekitiń — ol óshpeydi",
            "Tolíq", "Qísqartíw", "Bekitiw limiti — 25. Aldín artíqmashín óshiriń",
            "Óshiriw", "Bekitiw", "Bekitiwden alíw",
            "Barlíǵí", "Tazalaw", "Tastıyıqlań", "Bekor etiw",
            "Tekst", "Siltew", "Pochta", "Telefon", "San", "belgi",
            { n -> "$n belgilendi" }
        )
        else -> ClipStrings(
            u("Yaqinda"), u("Mahkamlangan"),
            u("Hozirça heç narsa yöq"), u("Nusxalagan matnlaringiz şu yerda saqlanadi"),
            u("Mahkamlangan matn yöq"), u("Muhim matnni mahkamlang — u heç qaçon öçmaydi"),
            u("Töliq"), u("Yiğiş"), u("Mahkamlanganlar limiti — 25 ta. Avval keraksizlarini öçiring"),
            u("Öçiriş"), u("Mahkamlaş"), u("Mahkamdan çiqariş"),
            u("Hammasi"), u("Tozalaş"), u("Tasdiqlang"), u("Bekor qiliş"),
            u("Matn"), u("Havola"), u("Poçta"), u("Telefon"), u("Raqam"), u("belgi"),
            { n -> u("$n ta tanlandi") }
        )
    }
}

/**
 * Nusxalanganlar paneli.
 *  - Tepada: klaviaturaga qaytish, ikki bo'limli tanlagich (Yaqinda / Mahkamlangan), panelni kattalashtirish, tozalash.
 *  - Har bir yozuv - to'liq kenglikdagi karta: matn (3 qatorgacha, "Töliq" bilan ochiladi), turi va uzunligi.
 *  - Karta ustiga bosilsa matn yoziladi; o'ng tomonda ko'rinib turgan "mahkamlash" va "öçiriş" tugmalari bor.
 *  - Kartani bosib turilsa belgilash rejimi yoqiladi: bir nechtasini tanlab birga mahkamlash / öçirish mumkin.
 */
class ClipboardPanel(
    context: Context,
    var baseHeight: Int,
    private val onPaste: (String) -> Unit,
    private val onBack: () -> Unit
) : LinearLayout(context) {

    private companion object {
        const val TAB_RECENT = 0
        const val TAB_PINNED = 1
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }

    private val dp = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private fun px(v: Float) = (v * dp).toInt()

    private var lang = Languages.UZ
    private var tab = TAB_RECENT
    private var tall = false                 // true: panel balandroq (1.75x)
    private var selecting = false
    private val selected = LinkedHashSet<String>()
    private val expanded = HashSet<String>() // "Töliq" bosilgan kartalar
    private var confirmClear = false
    private var ready = false

    private var night = true
    private var fg = Color.WHITE
    private var sub = Color.GRAY
    private var onFg = Color.BLACK           // fg rangidagi fon ustidagi yozuv rangi

    private val header = LinearLayout(context)
    private val scroll = ScrollView(context)
    private val list = LinearLayout(context)

    private val resetConfirm = Runnable { confirmClear = false; refresh() }

    private val urlRe = Regex("^(https?://|www\\.)\\S+$", RegexOption.IGNORE_CASE)
    private val mailRe = Regex("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$")
    private val phoneRe = Regex("^\\+?[\\d\\s().-]{7,20}$")
    private val numRe = Regex("^[\\d\\s.,]+$")

    init {
        orientation = VERTICAL
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(px(8), 0, px(8), 0)
        addView(header, LayoutParams(MATCH, px(44)))

        list.orientation = VERTICAL
        list.setPadding(0, px(2), 0, px(8))
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.isFillViewport = true
        scroll.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        addView(scroll, LayoutParams(MATCH, 0, 1f))

        applyTheme()
        ready = true
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (ready && visibility != View.VISIBLE) {
            selecting = false
            selected.clear()
            confirmClear = false
            removeCallbacks(resetConfirm)
        }
    }

    fun setLang(l: String) { lang = l; refresh() }

    /** Ekran aylanganda balandlikni yangi o'lchamga moslaydi (panel qayta yaratilmaydi). */
    fun applyBaseHeight(h: Int) {
        baseHeight = h
        layoutParams?.let {
            it.height = if (tall) baseHeight * 7 / 4 else baseHeight
            layoutParams = it
        }
    }

    private fun setTall(v: Boolean) {
        tall = v
        layoutParams?.let {
            it.height = if (v) baseHeight * 7 / 4 else baseHeight
            layoutParams = it
        }
        refresh()
    }

    private fun applyTheme() {
        night = KeyboardView.isNight(context)
        fg = if (night) Color.WHITE else Color.BLACK
        onFg = if (night) Color.BLACK else Color.WHITE
        sub = Color.parseColor(if (night) "#8C8C8C" else "#6B6B6B")
        setBackgroundColor(KeyboardView.backgroundColorFor(context))
    }

    private fun pillBg() = com.yulemdokeyboard.GlassDrawable(night, 16 * dp, dp)

    // ===== Yig'ish =====
    fun refresh() {
        if (!ready) return
        applyTheme()
        val s = clipStrings(lang)
        val recent = ClipStorage.recent(context)
        val pinned = ClipStorage.pinned(context)
        val items = if (tab == TAB_RECENT) recent else pinned
        selected.retainAll(items.toSet())
        if (selecting && selected.isEmpty()) selecting = false
        expanded.retainAll((recent + pinned).toSet())
        if (tab != TAB_RECENT || recent.isEmpty()) confirmClear = false

        buildHeader(s, recent.size, pinned.size, items)
        buildList(s, items)
    }

    // ===== Tepa qator =====
    private fun hp(w: Int, h: Int) = LayoutParams(px(w), px(h))

    private fun iconBtn(type: IconView.Type, desc: String, filled: Boolean = false, onClick: () -> Unit): View =
        FrameLayout(context).apply {
            background = pillBg()
            contentDescription = desc
            addView(IconView(context, type, fg, filled), FrameLayout.LayoutParams(MATCH, MATCH))
            setOnClickListener { com.yulemdokeyboard.Haptics.tick(context); onClick() }
        }

    private fun textPill(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(fg)
        isSingleLine = true
        setPadding(px(12), 0, px(12), 0)
        background = pillBg()
        setOnClickListener { com.yulemdokeyboard.Haptics.tick(context); onClick() }
    }

    private fun buildHeader(s: ClipStrings, recentCount: Int, pinnedCount: Int, items: List<String>) {
        header.removeAllViews()
        if (selecting) {
            header.addView(iconBtn(IconView.Type.CLOSE, s.cancel) { exitSelection() }, hp(44, 32).apply { marginEnd = px(4) })
            header.addView(TextView(context).apply {
                text = s.selectedFmt(selected.size)
                setTextColor(fg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setPadding(px(8), 0, px(6), 0)
            }, LayoutParams(0, WRAP, 1f))
            if (selected.size < items.size) {
                header.addView(textPill(s.selectAll) {
                    selected.addAll(items); refresh()
                }, LayoutParams(WRAP, px(32)).apply { marginEnd = px(6) })
            }
            val pinning = tab == TAB_RECENT
            header.addView(
                iconBtn(IconView.Type.PIN, if (pinning) s.pin else s.unpin, filled = !pinning) {
                    val targets = selected.toList()
                    if (pinning) pinTexts(targets, s) else unpinTexts(targets)
                    finishAction()
                }, hp(40, 32).apply { marginEnd = px(6) }
            )
            header.addView(iconBtn(IconView.Type.TRASH, s.delete) {
                removeTexts(selected.toList()); finishAction()
            }, hp(40, 32))
            return
        }

        header.addView(iconBtn(IconView.Type.KEYBOARD, "ABC") { onBack() }, hp(52, 32))
        header.addView(tabsView(s, recentCount, pinnedCount), LayoutParams(0, px(32), 1f).apply {
            marginStart = px(8); marginEnd = px(8)
        })
        header.addView(TextView(context).apply {
            text = if (tall) "\u25BC" else "\u25B2"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(fg)
            background = pillBg()
            setOnClickListener { com.yulemdokeyboard.Haptics.tick(context); setTall(!tall) }
        }, hp(34, 32))

        if (tab == TAB_RECENT && recentCount > 0) {
            if (confirmClear) {
                header.addView(textPill(s.confirmClear) {
                    removeCallbacks(resetConfirm)
                    confirmClear = false
                    ClipStorage.clearRecent(context)
                    refresh()
                }, LayoutParams(WRAP, px(32)).apply { marginStart = px(6) })
            } else {
                header.addView(iconBtn(IconView.Type.TRASH, s.clearAll) {
                    confirmClear = true
                    removeCallbacks(resetConfirm)
                    postDelayed(resetConfirm, 2500)
                    refresh()
                }, hp(40, 32).apply { marginStart = px(6) })
            }
        }
    }

    /** Ikki bo'limli tanlagich: faol bo'lim to'liq oq/qora, ustidagi yozuv teskari rangda. */
    private fun tabsView(s: ClipStrings, recentCount: Int, pinnedCount: Int): View {
        val wrap = LinearLayout(context).apply {
            orientation = HORIZONTAL
            background = pillBg()
            setPadding(px(2), px(2), px(2), px(2))
        }
        fun t(label: String, count: Int, idx: Int) = TextView(context).apply {
            val on = tab == idx
            text = "$label  $count"
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (on) onFg else fg)
            if (on) background = GradientDrawable().apply { cornerRadius = 100 * dp; setColor(fg) }
            setOnClickListener {
                if (tab != idx) {
                    com.yulemdokeyboard.Haptics.tick(context)
                    tab = idx
                    confirmClear = false
                    scroll.scrollTo(0, 0)
                    refresh()
                }
            }
        }
        wrap.addView(t(s.tabRecent, recentCount, TAB_RECENT), LayoutParams(0, MATCH, 1f))
        wrap.addView(t(s.tabPinned, pinnedCount, TAB_PINNED), LayoutParams(0, MATCH, 1f))
        return wrap
    }

    // ===== Ro'yxat =====
    private fun buildList(s: ClipStrings, items: List<String>) {
        list.removeAllViews()
        if (items.isEmpty()) {
            list.addView(emptyState(s), LayoutParams(MATCH, MATCH))
            return
        }
        items.forEach { t ->
            list.addView(card(t, s), LayoutParams(MATCH, WRAP).apply { setMargins(px(8), px(3), px(8), px(3)) })
        }
    }

    private fun emptyState(s: ClipStrings): View = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        val pinnedTab = tab == TAB_PINNED
        addView(IconView(context, if (pinnedTab) IconView.Type.PIN else IconView.Type.CLIPBOARD, sub),
            LayoutParams(px(44), px(44)))
        addView(TextView(context).apply {
            text = if (pinnedTab) s.emptyPinned else s.emptyRecent
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }, LayoutParams(WRAP, WRAP).apply { topMargin = px(4) })
        addView(TextView(context).apply {
            text = if (pinnedTab) s.emptyPinnedHint else s.emptyRecentHint
            setTextColor(sub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(px(24), 0, px(24), 0)
        }, LayoutParams(WRAP, WRAP).apply { topMargin = px(2) })
    }

    private fun kindOf(t: String, s: ClipStrings): String {
        val x = t.trim()
        val digits = x.count { it.isDigit() }
        return when {
            urlRe.matches(x) -> s.kLink
            mailRe.matches(x) -> s.kMail
            phoneRe.matches(x) && digits >= 7 && (x.startsWith("+") || digits >= 9) -> s.kPhone
            numRe.matches(x) && digits > 0 -> s.kNum
            else -> s.kText
        }
    }

    /**
     * To'liq kenglikdagi karta. Bosish: matnni yozadi (belgilash rejimida - belgilaydi / olib tashlaydi).
     * Bosib turish: belgilash rejimini yoqadi. O'ngda: mahkamlash va öçiriş tugmalari.
     */
    private fun card(text: String, s: ClipStrings): View {
        val isPinned = tab == TAB_PINNED
        val sel = selecting && selected.contains(text)
        val open = expanded.contains(text)
        val longText = text.length > 110 || text.count { it == '\n' } >= 3

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(54)
            background = com.yulemdokeyboard.GlassDrawable(night, 12 * dp, dp, accent = sel)
            setPadding(px(12), px(6), px(4), px(6))
            isClickable = true
            setOnClickListener {
                if (selecting) toggleSelect(text)
                else { com.yulemdokeyboard.Haptics.tick(context); onPaste(text) }
            }
            setOnLongClickListener {
                com.yulemdokeyboard.Haptics.tick(context, long = true)
                if (selecting) toggleSelect(text)
                else { selecting = true; selected.clear(); selected.add(text); refresh() }
                true
            }
        }

        val col = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(TextView(context).apply {
            this.text = text
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setLineSpacing(0f, 1.08f)
            maxLines = if (open) 60 else 3
            ellipsize = TextUtils.TruncateAt.END
        })
        val meta = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        meta.addView(TextView(context).apply {
            this.text = "${kindOf(text, s)} \u00B7 ${text.length} ${s.chars}"
            setTextColor(sub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            isSingleLine = true
        })
        if (longText && !selecting) {
            meta.addView(TextView(context).apply {
                this.text = if (open) s.showLess else s.showFull
                setTextColor(fg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(px(12), px(4), px(10), px(2))
                setOnClickListener {
                    if (!expanded.remove(text)) expanded.add(text)
                    refresh()
                }
            })
        } else {
            meta.setPadding(0, px(3), 0, 0)
        }
        col.addView(meta)
        row.addView(col, LayoutParams(0, WRAP, 1f))

        if (selecting) {
            val box = FrameLayout(context)
            if (sel) {
                box.addView(IconView(context, IconView.Type.CHECK, fg), FrameLayout.LayoutParams(px(32), px(32), Gravity.CENTER))
            } else {
                box.addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setStroke(px(1.5f).coerceAtLeast(1), sub)
                    }
                }, FrameLayout.LayoutParams(px(20), px(20), Gravity.CENTER))
            }
            row.addView(box, LayoutParams(px(40), px(40)))
        } else {
            row.addView(IconView(context, IconView.Type.PIN, if (isPinned) fg else sub, isPinned).apply {
                contentDescription = if (isPinned) s.unpin else s.pin
                setOnClickListener {
                    com.yulemdokeyboard.Haptics.tick(context)
                    if (isPinned) ClipStorage.unpin(context, text) else pinTexts(listOf(text), s)
                    refresh()
                }
            }, LayoutParams(px(40), px(40)))
            row.addView(IconView(context, IconView.Type.TRASH, sub).apply {
                contentDescription = s.delete
                setOnClickListener {
                    com.yulemdokeyboard.Haptics.tick(context)
                    removeTexts(listOf(text))
                    refresh()
                }
            }, LayoutParams(px(40), px(40)))
        }
        return row
    }

    // ===== Amallar =====
    private fun toggleSelect(text: String) {
        if (!selected.remove(text)) selected.add(text)
        if (selected.isEmpty()) selecting = false
        refresh()
    }

    private fun exitSelection() {
        selecting = false
        selected.clear()
        refresh()
    }

    private fun removeTexts(list: List<String>) {
        list.forEach { t ->
            if (tab == TAB_PINNED) ClipStorage.removePinned(context, t) else ClipStorage.removeRecent(context, t)
        }
    }

    private fun pinTexts(list: List<String>, s: ClipStrings) {
        val pinned = ClipStorage.pinned(context)
        var failed = false
        list.filter { !pinned.contains(it) }.forEach { if (!ClipStorage.pin(context, it)) failed = true }
        if (failed) Toast.makeText(context, s.limit, Toast.LENGTH_SHORT).show()
    }

    private fun unpinTexts(list: List<String>) {
        val pinned = ClipStorage.pinned(context)
        list.filter { pinned.contains(it) }.forEach { ClipStorage.unpin(context, it) }
    }

    private fun finishAction() {
        selecting = false
        selected.clear()
        refresh()
    }
}
