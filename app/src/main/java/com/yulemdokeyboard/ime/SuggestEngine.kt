package com.yulemdokeyboard.ime

/**
 * So'z tavsiyasi va avto to'g'rilash (Android'ga bog'liq emas).
 * words - ko'p ishlatiladiganidan boshlab tartiblangan ro'yxat.
 * Qidiruv "kalit" bo'yicha: ö=o, ğ=g, ş=s, ç=c, tutuq belgisi hisobga olinmaydi.
 */
class SuggestEngine(words: List<String>, private val suffixes: List<String> = UZ_SUFFIXES) {

    private val byRank: Array<String> = words.toTypedArray()
    private val keys: Array<String> = Array(byRank.size) { fold(byRank[it]) }
    private val sorted: IntArray = byRank.indices.sortedBy { keys[it] }.toIntArray()
    /** Kalit uzunligi bo'yicha indeks: similar() faqat uzunligi yaqin so'zlarni ko'radi (butun ro'yxatni emas). */
    private val byLen: Array<IntArray> = run {
        val counts = IntArray(MAX_KEY + 1)
        for (k in keys) if (k.length <= MAX_KEY) counts[k.length]++
        val arr = Array(MAX_KEY + 1) { IntArray(counts[it]) }
        val fill = IntArray(MAX_KEY + 1)
        for (i in keys.indices) { val l = keys[i].length; if (l <= MAX_KEY) arr[l][fill[l]++] = i }
        arr
    }
    private val known: HashSet<String> = byRank.mapTo(HashSet(byRank.size * 2)) { unify(it) }

    class Result(val list: List<String>, val correction: String?)

    /** So'z to'g'rimi: lug'atda bor yoki lug'atdagi o'zak + odatiy qo'shimchalar. */
    fun isKnown(word: String): Boolean = knownStem(unify(word.lowercase()), 0)

    private fun knownStem(w: String, depth: Int): Boolean {
        if (w in known) return true
        if (depth >= 3) return false
        return suffixes.any { s -> w.length - s.length >= 3 && w.endsWith(s) && knownStem(w.dropLast(s.length), depth + 1) }
    }

    /** list - eng mos so'zlar (ko'pi bilan [limit]); correction - avto to'g'rilash uchun so'z (yoki null). */
    fun suggest(typed: String, limit: Int = 3): Result {
        val low = unify(typed.lowercase())
        val key = fold(low)
        if (key.isEmpty()) return Result(emptyList(), null)
        val valid = isKnown(low)
        val similar = if (key.length >= 2) similar(low, key) else emptyList()
        val out = LinkedHashSet<String>()
        var correction: String? = null
        if (!valid && similar.isNotEmpty()) {
            val best = similar[0]
            // Qisqa so'zlarda faqat harf belgisi tiklanadi (masalan yoq -> yöq), aks holda ehtiyot bo'lamiz
            val max = when { key.length <= 3 -> 0.2f; key.length <= 5 -> 1.0f; else -> 1.6f }
            if (best.cost <= max) correction = byRank[best.index]
        }
        // Butun so'z topilmasa: o'zakdagi xatoni to'g'rilab, qo'shimchani qaytaradi
        if (!valid && correction == null) correction = stemCorrection(low)
        correction?.let { out.add(it) }
        // Lug'atdagi so'z ham belgili shaklga ega bo'lishi mumkin: ular birinchi ko'rsatiladi
        similar.filter { it.cost < 0.2f }.forEach { out.add(byRank[it.index]) }
        prefix(key, limit + 1).forEach { out.add(byRank[it]) }
        similar.forEach { out.add(byRank[it.index]) }
        out.removeAll { unify(it) == low }
        return Result(out.take(limit).map { matchCase(typed, it) }, correction?.let { matchCase(typed, it) })
    }

    private fun stemCorrection(low: String): String? {
        for (s in suffixes.sortedByDescending { it.length }) {
            if (s.length < 2 || low.length - s.length < 4 || !low.endsWith(s)) continue
            val stem = low.dropLast(s.length)
            if (isKnown(stem)) continue
            val best = similar(stem, fold(stem)).firstOrNull() ?: continue
            if (best.cost <= 0.9f) return byRank[best.index] + s
        }
        return null
    }

    /** Shu harflar bilan boshlanadigan eng ko'p ishlatiladigan so'zlar. */
    private fun prefix(key: String, n: Int): List<Int> {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[sorted[mid]] < key) lo = mid + 1 else hi = mid
        }
        val top = ArrayList<Int>(n + 1)
        while (lo < sorted.size && keys[sorted[lo]].startsWith(key)) {
            val idx = sorted[lo++]
            val at = top.binarySearch(idx).let { if (it < 0) -it - 1 else it }
            if (at < n) { top.add(at, idx); if (top.size > n) top.removeAt(n) }
        }
        return top
    }

    private class Match(val index: Int, val cost: Float, val score: Float)

    /** O'xshash so'zlar: xato "narxi" + ishlatilish chastotasi bo'yicha. */
    private fun similar(low: String, key: String): List<Match> {
        val max = when { key.length <= 3 -> 1.0f; key.length <= 5 -> 1.3f; else -> 2.0f }
        val found = ArrayList<Match>()
        var prev2 = FloatArray(64)
        var prev = FloatArray(64)
        var cur = FloatArray(64)
        if (key.length > MAX_KEY) return emptyList()
        val lo = maxOf(0, key.length - 2)
        val hi = minOf(MAX_KEY, key.length + 2)
        for (len in lo..hi) {
            // uzunlik farqi har bir harf uchun kamida 0.6 turadi: byudjetdan oshsa, bu guruhni o'tkazib yuboramiz
            if (kotlin.math.abs(len - key.length) * 0.6f > max) continue
            for (i in byLen[len]) {
            val w = keys[i]
            for (j in 0..w.length) prev[j] = j.toFloat()
            var alive = true
            var a = 1
            while (a <= key.length && alive) {
                cur[0] = a.toFloat()
                var rowMin = cur[0]
                val c = key[a - 1]
                for (b in 1..w.length) {
                    val d = w[b - 1]
                    var v = prev[b - 1] + substitution(c, d)
                    // ortiqcha yoki tushib qolgan harf; qo'sh harfdagi xato arzonroq
                    val extra = if (a > 1 && isDigraphH(key[a - 2], c)) 0.3f else if (a > 1 && key[a - 2] == c) 0.6f else 1f
                    val missing = if (b > 1 && isDigraphH(w[b - 2], d)) 0.3f else if (b > 1 && w[b - 2] == d) 0.6f else 1f
                    v = minOf(v, prev[b] + extra, cur[b - 1] + missing)
                    // yonma-yon harflar o'rni almashgan
                    if (a > 1 && b > 1 && c == w[b - 2] && key[a - 2] == d) v = minOf(v, prev2[b - 2] + 0.7f)
                    cur[b] = v
                    if (v < rowMin) rowMin = v
                }
                alive = rowMin <= max
                val t = prev2; prev2 = prev; prev = cur; cur = t
                a++
            }
            if (!alive) continue
            var cost = prev[w.length]
            if (cost > max) continue
            if (unify(byRank[i]) != low && cost == 0f) cost = 0.1f   // faqat belgi farqi
            // Birinchi harf kamdan-kam xato yoziladi
            val first = if (w.isNotEmpty() && w[0] != key[0]) 0.4f else 0f
            found.add(Match(i, cost + first, cost + first + kotlin.math.ln(i + 10f) * 0.09f))
            }
        }
        found.sortBy { it.score }
        return found.take(6)
    }

    /** "sh"/"ch" o'rniga "s"/"c" (ş, ç) yozish yoki aksincha - arzon xato. */
    private fun isDigraphH(before: Char, c: Char) = c == 'h' && (before == 's' || before == 'c')

    private fun substitution(a: Char, b: Char): Float = when {
        a == b -> 0f
        (a == 'x' && b == 'h') || (a == 'h' && b == 'x') -> 0.5f   // o'zbek tilida eng ko'p adashtiriladi
        SOUND.any { a != b && a in it && b in it } -> 0.65f      // talaffuzi o'xshash harflar
        NEAR[a]?.contains(b) == true -> 0.8f                        // klaviaturada yonma-yon
        else -> 1.2f
    }

    companion object {
        private const val MAX_KEY = 60

        /** Tutuq va okina belgisining barcha ko'rinishlarini bittaga keltiradi. */
        fun unify(s: String): String = s.replace('\'', '\u02BC').replace('\u2019', '\u02BC')
            .replace('\u2018', '\u02BC').replace('\u02BB', '\u02BC').replace('`', '\u02BC')

        fun fold(s: String): String {
            val sb = StringBuilder(s.length)
            for (c in s.lowercase()) when (c) {
                'ў' -> sb.append('у'); 'қ' -> sb.append('к'); 'ғ' -> sb.append('г'); 'ҳ' -> sb.append('х'); 'ё' -> sb.append('е')
                'ö' -> sb.append('o'); 'ğ' -> sb.append('g'); 'ş' -> sb.append('s'); 'ç' -> sb.append('c')
                // Qoraqalpoq va ingliz: á ǵ í ı ń ó ú é belgisiz harfga tenglashtiriladi
                'á' -> sb.append('a'); 'ǵ' -> sb.append('g'); 'í', 'ı' -> sb.append('i'); 'ń' -> sb.append('n')
                'ó' -> sb.append('o'); 'ú' -> sb.append('u'); 'é' -> sb.append('e')
                '\'', '\u02BC', '\u02BB', '\u2019', '\u2018', '`' -> {}
                else -> sb.append(c)
            }
            return sb.toString()
        }

        fun matchCase(typed: String, word: String): String = when {
            typed.length > 1 && typed.any { it.isLetter() } && typed.none { it.isLowerCase() && it != '\u02BB' && it != '\u02BC' } -> word.uppercase()
            typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercase() }
            else -> word
        }

        /** ЙЦУКЕН klaviaturasida yonma-yon harflar (rus va o'zbek kirill uchun). */
        private fun cyrillicNear(): Map<Char, String> {
            val rows = listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю")
            val m = HashMap<Char, StringBuilder>()
            fun link(a: Char, b: Char) {
                m.getOrPut(a) { StringBuilder() }.append(b)
                m.getOrPut(b) { StringBuilder() }.append(a)
            }
            rows.forEachIndexed { r, row ->
                row.forEachIndexed { i, c ->
                    if (i + 1 < row.length) link(c, row[i + 1])
                    if (r + 1 < rows.size) {
                        val below = rows[r + 1]
                        if (i < below.length) link(c, below[i])
                        if (i >= 1 && i - 1 < below.length) link(c, below[i - 1])
                    }
                }
            }
            return m.mapValues { it.value.toString() }
        }

        /** Lotin klaviaturasida yonma-yon va diagonal harflar (QWERTY va o'zbek joylashuvi, fold() dan keyin). */
        private fun latinNear(): Map<Char, String> {
            val m = HashMap<Char, HashSet<Char>>()
            fun link(a: Char, b: Char) {
                if (a == b) return
                m.getOrPut(a) { HashSet() }.add(b)
                m.getOrPut(b) { HashSet() }.add(a)
            }
            for (rows in listOf(
                listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"),
                listOf("qertyuiopog", "asdfghjkl", "zxcvbnmcs")
            )) rows.forEachIndexed { r, row ->
                row.forEachIndexed { i, c ->
                    if (i + 1 < row.length) link(c, row[i + 1])
                    if (r + 1 < rows.size) for (k in intArrayOf(i - 1, i)) rows[r + 1].getOrNull(k)?.let { link(c, it) }
                }
            }
            return m.mapValues { it.value.joinToString("") }
        }

        /** Ko'p adashtiriladigan jarangli/jarangsiz va unli juftliklar. */
        private val SOUND = listOf("oa", "ou", "ei", "qk", "dt", "bp", "ао", "еи", "дт", "бп")

        private val NEAR: Map<Char, String> = latinNear() + cyrillicNear()

        /** O'zbek (lotin va kirill) qo'shimchalari. */
        val UZ_SUFFIXES = listOf(
            "lar", "ning", "ni", "ga", "ka", "qa", "da", "dan", "im", "ing", "i", "si", "imiz", "ingiz", "miz", "ngiz",
            "m", "ng", "dek", "day", "gi", "mi", "çi", "ku", "yu", "dir", "lik", "li", "siz", "man", "san", "di",
            "gan", "yapti", "yapman", "moqda", "sa", "sak", "ydi", "adi", "ib", "gina", "cha", "ça",
            "лар", "нинг", "ни", "га", "ка", "қа", "да", "дан", "им", "инг", "и", "си", "имиз", "ингиз", "миз", "нгиз",
            "м", "нг", "дек", "дай", "ги", "ми", "чи", "ку", "ю", "дир", "лик", "ли", "сиз", "ман", "сан", "ди",
            "ган", "япти", "япман", "моқда", "са", "сак", "йди", "ади", "иб", "гина", "ча"
        )
    
        /** Rus qo'shimchalari (eng keng tarqalgan tugatmalar; asosiy so'z shakllari lug'atning o'zida bor). */
        val RU_SUFFIXES = listOf(
            "ом", "ой", "ам", "ах", "ов", "ей", "ого", "ему", "ым", "ых", "ая", "ое", "ые", "ую", "ами", "ями",
            "ться", "ется", "ают", "ает", "ала", "али", "ало", "ять", "ить", "ешь", "ишь", "ете", "ите"
        )

        /** Ingliz qo'shimchalari (tutuq belgisi unify() dan keyingi shaklda). */
        val EN_SUFFIXES = listOf(
            "s", "es", "ed", "d", "ing", "ly", "er", "ers", "est", "ness", "ment", "ments", "able", "ful", "less",
            "\u02BCs", "\u02BCll", "\u02BCre", "\u02BCve", "\u02BCd"
        )

        /** Qoraqalpoq (lotin) qo'shimchalari: á ǵ í ń ó ú harflari bilan, unli uyg'unligi hisobga olingan. */
        val KAA_SUFFIXES = listOf(
            "lar", "ler", "dar", "der", "tar", "ter",
            "díń", "diń", "tíń", "tiń", "níń", "niń", "dí", "di", "tí", "ti", "ní", "ni",
            "ǵa", "ge", "qa", "ke", "na", "ne", "da", "de", "ta", "te", "dan", "den", "tan", "ten", "nan", "nen",
            "ím", "im", "íń", "iń", "ímíz", "imiz", "íńíz", "ińiz", "sí", "si",
            "líq", "lik", "shí", "shi", "síz", "siz", "lí", "li", "law", "lew", "ǵan", "gen", "qan", "ken",
            "atír", "adí", "edi", "pen", "ben"
        )
    }
}
