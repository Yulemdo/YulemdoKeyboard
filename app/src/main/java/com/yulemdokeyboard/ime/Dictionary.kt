package com.yulemdokeyboard.ime

import android.content.Context
import com.yulemdokeyboard.AppStrings
import com.yulemdokeyboard.model.Languages

/**
 * Lug'atlarni assets/dict dan fon rejimida yuklaydi.
 *  uz.txt  - o'zbek lotin (V3, yangi alifbo); V2 (eski lotin) shundan hosil qilinadi
 *  uzc.txt - o'zbek kirill (V1)
 *  en.txt  - ingliz
 *  kaa.txt - qoraqalpoq (lotin)
 */
object Dictionary {
    private val engines = HashMap<String, SuggestEngine>()
    private val loading = HashSet<String>()

    fun supports(lang: String) = lang == Languages.UZ || lang == Languages.UZ2 || lang == Languages.UZC ||
        lang == Languages.EN || lang == Languages.KAA

    private fun fileFor(lang: String) = when (lang) {
        Languages.UZC -> "dict/uzc.txt"
        Languages.EN -> "dict/en.txt"
        Languages.KAA -> "dict/kaa.txt"
        else -> "dict/uz.txt"
    }

    private fun suffixesFor(lang: String) = when (lang) {
        Languages.EN -> SuggestEngine.EN_SUFFIXES
        Languages.KAA -> SuggestEngine.KAA_SUFFIXES
        else -> SuggestEngine.UZ_SUFFIXES
    }

    /** Tayyor bo'lsa mexanizmni qaytaradi, aks holda yuklashni boshlab null qaytaradi. */
    @Synchronized
    fun get(ctx: Context, lang: String): SuggestEngine? {
        engines[lang]?.let { return it }
        if (!supports(lang) || !loading.add(lang)) return null
        val app = ctx.applicationContext
        Thread {
            try {
                var words = app.assets.open(fileFor(lang)).bufferedReader().useLines { l -> l.filter { it.isNotBlank() }.toList() }
                if (lang == Languages.UZ2) words = words.map { AppStrings.toV2(it) }
                val engine = SuggestEngine(words, suffixesFor(lang))
                synchronized(this) {
                    engines.clear()   // xotirada faqat bitta lug'at turadi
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
