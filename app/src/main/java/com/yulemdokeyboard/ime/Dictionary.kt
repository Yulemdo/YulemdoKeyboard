package com.yulemdokeyboard.ime

import android.content.Context
import com.yulemdokeyboard.AppStrings
import com.yulemdokeyboard.model.Languages
import com.yulemdokeyboard.model.LayoutStorage

/**
 * Lug'atlarni fon rejimida yuklaydi.
 *  assets/dict/uz.txt  - o'zbek lotin (V3); V2 (eski lotin) shundan hosil qilinadi
 *  assets/dict/uzc.txt - o'zbek kirill (V1)
 *  assets/dict/en.txt  - ingliz
 *  assets/dict/kaa.txt - qoraqalpoq (lotin)
 *  assets/dict/ru.txt  - rus
 * O'z tillar uchun: tayyor lug'atlardan biri yoki foydalanuvchi yuklagan .txt fayl
 * (LayoutStorage.getDictSource / userDictFile).
 */
object Dictionary {
    private val engines = HashMap<String, SuggestEngine>()
    private val loading = HashSet<String>()
    private val generation = HashMap<String, Int>()

    /** Tayyor lug'ati bor tillar. */
    val BUILTIN_DICTS = listOf(Languages.UZ, Languages.UZ2, Languages.UZC, Languages.KAA, Languages.EN, Languages.RU)

    fun hasBuiltin(lang: String) = lang in BUILTIN_DICTS

    /** Tayyor tillar uchun (context kerak emas). O'z tillar uchun supports(ctx, lang) dan foydalaning. */
    fun supports(lang: String) = hasBuiltin(lang)

    fun supports(ctx: Context, lang: String) = resolve(ctx, lang) != null

    /** Til uchun qaysi lug'at ishlatiladi: tayyor til id'si, "file" (o'z fayl) yoki null (lug'atsiz). */
    private fun resolve(ctx: Context, lang: String): String? {
        if (Languages.isBuiltin(lang)) return if (hasBuiltin(lang)) lang else null
        val src = LayoutStorage.getDictSource(ctx, lang)
        return when {
            src.startsWith("builtin:") -> src.removePrefix("builtin:").takeIf { hasBuiltin(it) }
            src == "file" && LayoutStorage.userDictFile(ctx, lang).exists() -> "file"
            else -> null
        }
    }

    private fun assetFor(id: String) = when (id) {
        Languages.UZC -> "dict/uzc.txt"
        Languages.EN -> "dict/en.txt"
        Languages.KAA -> "dict/kaa.txt"
        Languages.RU -> "dict/ru.txt"
        else -> "dict/uz.txt"
    }

    private fun suffixesFor(id: String) = when (id) {
        Languages.EN -> SuggestEngine.EN_SUFFIXES
        Languages.KAA -> SuggestEngine.KAA_SUFFIXES
        Languages.RU -> SuggestEngine.RU_SUFFIXES
        Languages.UZ, Languages.UZ2, Languages.UZC -> SuggestEngine.UZ_SUFFIXES
        else -> emptyList()   // o'z fayl: qo'shimchalar noma'lum
    }

    /** Lug'at manbasi o'zgarganda (yangi fayl, boshqa tanlov) eski mexanizmni tashlaydi. */
    @Synchronized
    fun invalidate(lang: String) {
        engines.remove(lang)
        generation[lang] = (generation[lang] ?: 0) + 1
    }

    /** Tayyor bo'lsa mexanizmni qaytaradi, aks holda yuklashni boshlab null qaytaradi. */
    @Synchronized
    fun get(ctx: Context, lang: String): SuggestEngine? {
        engines[lang]?.let { return it }
        val id = resolve(ctx, lang) ?: return null
        if (!loading.add(lang)) return null
        val app = ctx.applicationContext
        val gen = generation[lang] ?: 0
        Thread {
            try {
                var words = if (id == "file") {
                    LayoutStorage.userDictFile(app, lang).bufferedReader().useLines { l -> l.filter { it.isNotBlank() }.toList() }
                } else {
                    app.assets.open(assetFor(id)).bufferedReader().useLines { l -> l.filter { it.isNotBlank() }.toList() }
                }
                if (id == Languages.UZ2) words = words.map { AppStrings.toV2(it) }
                val engine = SuggestEngine(words, suffixesFor(id))
                synchronized(this) {
                    if ((generation[lang] ?: 0) == gen) {
                        engines.clear()   // xotirada faqat bitta lug'at turadi
                        engines[lang] = engine
                    }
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
