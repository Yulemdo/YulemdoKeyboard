package com.yulemdokeyboard.ime

import android.content.Context
import com.yulemdokeyboard.AppStrings
import com.yulemdokeyboard.model.Languages

/** Lug'atlarni assets/dict dan fon rejimida yuklaydi. V2 lug'ati V3 dan hosil qilinadi. */
object Dictionary {
    private val engines = HashMap<String, SuggestEngine>()
    private val loading = HashSet<String>()

    fun supports(lang: String) = lang == Languages.UZ || lang == Languages.UZ2 || lang == Languages.UZC

    /** Tayyor bo'lsa mexanizmni qaytaradi, aks holda yuklashni boshlab null qaytaradi. */
    @Synchronized
    fun get(ctx: Context, lang: String): SuggestEngine? {
        engines[lang]?.let { return it }
        if (!supports(lang) || !loading.add(lang)) return null
        val app = ctx.applicationContext
        Thread {
            try {
                var words = app.assets.open(if (lang == Languages.UZC) "dict/uzc.txt" else "dict/uz.txt").bufferedReader().useLines { l -> l.filter { it.isNotBlank() }.toList() }
                if (lang == Languages.UZ2) words = words.map { AppStrings.toV2(it) }
                val engine = SuggestEngine(words)
                synchronized(this) {
                    engines.clear()   // xotirada faqat bitta alifbo turadi
                    engines[lang] = engine
                }
            } catch (e: Exception) {
                android.util.Log.w("Yulemdo", "dictionary", e)
            } finally {
                synchronized(this) { loading.remove(lang) }
            }
        }.start()
        return null
    }
}
