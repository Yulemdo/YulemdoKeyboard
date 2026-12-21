package com.yulemdokeyboard.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Har bir til (uz, kaa, en, ru) uchun alohida custom layout saqlanadi.
 * Custom layout yo'q bo'lsa - tilning standart layouti ishlatiladi.
 * (O'zbek tili eski kalit bilan saqlanadi, shuning uchun avvalgi saqlangan layout yo'qolmaydi.)
 */
object LayoutStorage {
    private const val PREFS = "uz_keyboard_prefs"
    private const val KEY_CUSTOM_LAYOUT = "custom_layout_json"
    private const val KEY_ACTIVE_LAYOUT = "active_layout" // faqat uz uchun: "default" yoki "custom"

    // ===== Tilga bog'liq layoutlar =====
    fun defaultLayoutFor(lang: String): KeyboardLayout = when (lang) {
        Languages.KAA -> karakalpakLayout()
        Languages.EN -> englishLayout()
        Languages.RU -> russianLayout()
        Languages.UZ -> defaultUzbekLayout()
        Languages.UZ2 -> uzbekV2Layout()
        Languages.UZC -> uzbekCyrillicLayout()
        else -> blankLayout(Languages.nativeName(lang))   // o'z til: standart = bo'sh
    }

    // ===== Belgilar sahifalari (?123 -> 1-sahifa, =\\< -> 2-sahifa); barcha tillar uchun umumiy =====
    fun defaultSymbolsLayout(page: Int): KeyboardLayout = when (page) { 2 -> symbolsLayout2(); 3 -> symbolsLayout3(); else -> symbolsLayout() }

    private fun symKey(page: Int) = "custom_symbols_$page"

    fun saveSymbolsLayout(context: Context, page: Int, layout: KeyboardLayout) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(symKey(page), toJson(layout).toString()).apply()
    }

    fun loadSymbolsLayout(context: Context, page: Int): KeyboardLayout? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(symKey(page), null) ?: return null
        return try { fromJson(JSONObject(raw), "sym") } catch (e: Exception) { null }
    }

    fun clearSymbolsLayout(context: Context, page: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(symKey(page)).apply()
    }

    fun hasCustomSymbols(context: Context, page: Int): Boolean = loadSymbolsLayout(context, page) != null

    /** IME shu funksiyani chaqiradi: belgilar sahifasi (custom bo'lsa custom, aks holda standart). */
    fun getSymbolsLayout(context: Context, page: Int): KeyboardLayout =
        loadSymbolsLayout(context, page) ?: defaultSymbolsLayout(page)

    // ===== O'z tillar (foydalanuvchi 0 dan yaratadi) =====
    fun getCustomLanguages(context: Context): List<Pair<String, String>> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("custom_langs", null)
        val list = mutableListOf<Pair<String, String>>()
        if (raw != null) try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(o.getString("id") to o.getString("name"))
            }
        } catch (e: Exception) { }
        Languages.setCustom(list)
        return list
    }

    private fun saveCustomLanguages(context: Context, list: List<Pair<String, String>>) {
        val arr = JSONArray()
        list.forEach { (id, name) -> arr.put(JSONObject().put("id", id).put("name", name)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("custom_langs", arr.toString()).apply()
        Languages.setCustom(list)
    }

    /** Yangi til yaratadi, layoutini saqlaydi va yoqadi. Til id'sini qaytaradi. */
    fun addCustomLanguage(context: Context, name: String, layout: KeyboardLayout): String {
        val list = getCustomLanguages(context).toMutableList()
        val id = "x" + java.lang.Long.toString(System.currentTimeMillis(), 36)
        list.add(id to name)
        saveCustomLanguages(context, list)
        saveCustomLayout(context, id, KeyboardLayout(name, layout.rows, layout.cols, layout.keys))
        setLanguageEnabled(context, id, true)
        return id
    }

    fun deleteCustomLanguage(context: Context, id: String) {
        val list = getCustomLanguages(context).filter { it.first != id }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val enabled = getEnabledLanguages(context).filter { it != id }
        prefs.edit().remove(customKey(id)).remove(dictKey(id))
            .putString("enabled_langs", enabled.joinToString(","))
            .apply()
        try { userDictFile(context, id).delete() } catch (_: Exception) { }
        saveCustomLanguages(context, list)
        if (getLanguage(context) == id) setLanguage(context, Languages.UZ)
    }

    // ===== O'z til lug'ati =====
    private fun dictKey(lang: String) = "dict_src_$lang"

    /** "" - lug'atsiz, "builtin:<til>" - tayyor lug'at, "file" - foydalanuvchi yuklagan .txt. */
    fun getDictSource(context: Context, lang: String): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(dictKey(lang), "") ?: ""

    fun setDictSource(context: Context, lang: String, src: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(dictKey(lang), src).apply()
    }

    fun userDictFile(context: Context, lang: String): java.io.File =
        java.io.File(java.io.File(context.filesDir, "userdict").apply { mkdirs() }, "$lang.txt")

    fun deleteUserDict(context: Context, lang: String) {
        try { userDictFile(context, lang).delete() } catch (_: Exception) { }
    }

    /**
     * Tanlangan .txt fayldan so'zlarni o'qib, ilova ichiga saqlaydi.
     * Format: UTF-8, har qatorda bitta so'z (eng ko'p ishlatiladigani birinchi). "so'z  son" ko'rinishi ham mumkin:
     * u holda son bo'yicha kamayish tartibida saralanadi. Saqlangan so'zlar sonini qaytaradi (10 tadan kam bo'lsa saqlanmaydi).
     */
    fun importUserDict(context: Context, lang: String, uri: android.net.Uri): Int {
        val words = LinkedHashMap<String, Long>()
        var hasCount = false
        val stream = context.contentResolver.openInputStream(uri) ?: return 0
        stream.bufferedReader(Charsets.UTF_8).useLines { seq ->
            for (raw in seq) {
                if (words.size >= 300_000) break
                val line = raw.trim().trimStart('\uFEFF')
                if (line.isEmpty() || line.startsWith("#")) continue
                val parts = line.split(Regex("[\\s,;]+"))
                val w = parts[0].lowercase()
                if (w.length !in 2..40) continue
                if (w.any { !(it.isLetter() || it == '\'' || it == '\u02BC' || it == '\u02BB' || it == '\u2019') }) continue
                var c = 0L
                if (parts.size > 1) parts[1].toLongOrNull()?.let { c = it; hasCount = true }
                if (w !in words) words[w] = c
            }
        }
        var list = words.entries.toList()
        if (hasCount) list = list.sortedByDescending { it.value }
        if (list.size < 10) return list.size
        userDictFile(context, lang).bufferedWriter(Charsets.UTF_8).use { out ->
            list.forEach { out.write(it.key); out.newLine() }
        }
        return list.size
    }

    // ===== Mening belgilarim (paste qilingan, barcha tillar uchun umumiy) =====
    fun getMySymbols(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("my_symbols", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getString(it) }
        } catch (e: Exception) { emptyList() }
    }

    private fun putMySymbols(context: Context, list: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("my_symbols", JSONArray(list).toString()).apply()
    }

    fun addMySymbols(context: Context, add: List<String>) {
        putMySymbols(context, (getMySymbols(context) + add).distinct())
    }

    fun removeMySymbol(context: Context, s: String) {
        putMySymbols(context, getMySymbols(context).filter { it != s })
    }

    private fun customKey(lang: String) =
        if (lang == Languages.UZ) KEY_CUSTOM_LAYOUT else "${KEY_CUSTOM_LAYOUT}_$lang"

    fun saveCustomLayout(context: Context, lang: String, layout: KeyboardLayout) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(customKey(lang), toJson(layout).toString()).apply()
        if (lang == Languages.UZ) setActiveLayout(context, "custom")
    }

    fun loadCustomLayout(context: Context, lang: String): KeyboardLayout? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(customKey(lang), null) ?: return null
        return try {
            fromJson(JSONObject(raw), lang)
        } catch (e: Exception) {
            null
        }
    }

    /** Custom layoutni o'chiradi - til yana standart layoutga qaytadi. */
    fun clearCustomLayout(context: Context, lang: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(customKey(lang)).apply()
        if (lang == Languages.UZ) setActiveLayout(context, "default")
    }

    fun hasCustomLayout(context: Context, lang: String): Boolean {
        if (lang == Languages.UZ && getActiveLayout(context) != "custom") return false
        return loadCustomLayout(context, lang) != null
    }

    /** IME shu funksiyani chaqiradi: tilning joriy layouti (custom bo'lsa custom, aks holda standart). */
    fun getLayoutFor(context: Context, lang: String): KeyboardLayout {
        val custom = if (hasCustomLayout(context, lang)) loadCustomLayout(context, lang) else null
        return custom ?: defaultLayoutFor(lang)
    }

    // ===== Eski API (moslik uchun, o'zbek tili) =====
    fun saveCustomLayout(context: Context, layout: KeyboardLayout) =
        saveCustomLayout(context, Languages.UZ, layout)

    fun loadCustomLayout(context: Context): KeyboardLayout? = loadCustomLayout(context, Languages.UZ)

    fun setActiveLayout(context: Context, which: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_ACTIVE_LAYOUT, which).apply()
    }

    fun getActiveLayout(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_ACTIVE_LAYOUT, "default") ?: "default"
    }

    fun getCurrentLayout(context: Context): KeyboardLayout = getLayoutFor(context, Languages.UZ)

    // ===== Til sozlamalari =====
    fun getLanguage(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("language", "uz") ?: "uz"

    fun setLanguage(context: Context, lang: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("language", lang).apply()
    }

    /** Klaviaturada yoqilgan tillar (globus bilan aylanadi). Hech narsa saqlanmagan bo'lsa - hammasi yoqiq. */
    fun getEnabledLanguages(context: Context): List<String> {
        getCustomLanguages(context)   // o'z tillar ro'yxatini Languages'ga yuklaydi
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("enabled_langs", null)
            ?: return Languages.order
        val set = raw.split(",").toSet()
        return Languages.order.filter { it in set }.ifEmpty { Languages.order }
    }

    /** Faqat bitta tilni yoqadi (qolganlari o'chiq) va uni joriy til qiladi. */
    fun enableOnly(context: Context, lang: String) {
        getCustomLanguages(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("enabled_langs", lang).putString("language", lang).apply()
    }

    /** false qaytarsa - kamida bitta til yoniq qolishi kerak, shuning uchun o'chirilmadi. */
    fun setLanguageEnabled(context: Context, lang: String, enabled: Boolean): Boolean {
        val cur = getEnabledLanguages(context).toMutableList()
        if (enabled) {
            if (lang !in cur) cur.add(lang)
        } else {
            if (lang in cur && cur.size <= 1) return false
            cur.remove(lang)
        }
        val ordered = Languages.order.filter { it in cur }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("enabled_langs", ordered.joinToString(",")).apply()
        return true
    }

    /** Eski saqlangan layoutlarni yangi belgilarga o'tkazadi (harf migratsiyasi faqat o'zbek uchun). */
    private fun migrateKey(k: KeyData, uz: Boolean) {
        when (k.code) {
            SpecialCodes.SHIFT, SpecialCodes.BACKSPACE, SpecialCodes.ENTER, SpecialCodes.LANG_SWITCH -> k.label = ""
            "\uD83D\uDE42" -> { k.label = ""; k.code = SpecialCodes.EMOJI }
            "o\u02BB" -> if (uz) { k.label = "ö"; k.code = "ö" }
            "g\u02BB" -> if (uz) { k.label = "ğ"; k.code = "ğ" }
            "'" -> if (uz && !k.isSpecial) { k.label = "\u02BC"; k.code = "\u02BC" }
        }
    }

    private fun toJson(layout: KeyboardLayout): JSONObject {
        val obj = JSONObject()
        obj.put("name", layout.name)
        obj.put("rows", layout.rows)
        obj.put("cols", layout.cols)
        val arr = JSONArray()
        layout.keys.forEach { k ->
            val ko = JSONObject()
            ko.put("label", k.label)
            ko.put("code", k.code)
            ko.put("row", k.row)
            ko.put("col", k.col)
            ko.put("width", k.width)
            ko.put("special", k.isSpecial)
            arr.put(ko)
        }
        obj.put("keys", arr)
        return obj
    }

    private fun fromJson(obj: JSONObject, lang: String): KeyboardLayout {
        val keys = mutableListOf<KeyData>()
        val arr = obj.getJSONArray("keys")
        for (i in 0 until arr.length()) {
            val ko = arr.getJSONObject(i)
            keys.add(
                KeyData(
                    label = ko.getString("label"),
                    code = ko.getString("code"),
                    row = ko.getInt("row"),
                    col = ko.getInt("col"),
                    width = ko.optDouble("width", 1.0).toFloat(),
                    isSpecial = ko.optBoolean("special", false)
                )
            )
        }
        keys.forEach { migrateKey(it, lang == Languages.UZ) }
        return KeyboardLayout(
            name = obj.optString("name", "Custom"),
            rows = obj.optInt("rows", 4),
            cols = obj.optInt("cols", 10),
            keys = keys
        )
    }
}
