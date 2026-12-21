package com.yulemdokeyboard.ime

import android.content.Context
import com.yulemdokeyboard.model.Languages
import java.text.Normalizer

/**
 * Yozilayotgan harflarni Unicode "shrift"larga aylantiradi (qalin, kursiv, qo'lyozma, doira ichida ...).
 *
 * Uch xil usul:
 *  - base   : har bir ASCII harf/raqam boshqa belgiga almashtiriladi (𝐁𝐨𝐥𝐝, ⓒⓘⓡⓒⓛⓔⓓ, ｆｕｌｌｗｉｄｔｈ ...).
 *             Faqat lotin alifbosi uchun. ö, ğ, ş, ç, á, ǵ, ń kabi harflar asosiy harf + belgi (diakritik) bo'lib chiziladi.
 *  - mark   : har bir belgidan keyin birlashtiruvchi belgi qo'shiladi (tagiga chizilgan, urib o'chirilgan ...).
 *  - suffix : har bir belgidan keyin ingichka bo'shliq qo'shiladi (Y u l e m d o).
 *  mark va suffix har qanday alifboda (kirill ham) ishlaydi, chunki ular harfning o'zini o'zgartirmaydi.
 *  Shuning uchun rus va kirill o'zbek tillarida faqat shu ikki turdagi shriftlar chiqadi.
 */
object FontStyles {

    class Style(
        val id: String,
        val universal: Boolean,                 // eski maydon: true - lotin (base) shriftlar
        val mark: String? = null,               // har bir belgidan keyin qo'shiladigan birlashtiruvchi belgi
        val suffix: String? = null,             // har bir belgidan keyin qo'shiladigan oraliq
        val base: ((Char) -> String)? = null    // ASCII harf/raqamni shriftli belgiga aylantirish
    ) {
        /** Harfning o'zini o'zgartirmaydi - istalgan alifboda ishlaydi. */
        val anyScript: Boolean get() = mark != null || suffix != null
    }

    private fun cp(code: Int) = String(Character.toChars(code))

    /** Unicode "Mathematical Alphanumeric" bloklari: A-Z, a-z va (bo'lsa) raqamlar ketma-ket joylashgan. */
    private fun math(
        upper: Int, lower: Int, digit: Int? = null, ex: Map<Char, String> = emptyMap()
    ): (Char) -> String = { c ->
        ex[c] ?: when {
            c in 'A'..'Z' -> cp(upper + (c - 'A'))
            c in 'a'..'z' -> cp(lower + (c - 'a'))
            digit != null && c in '0'..'9' -> cp(digit + (c - '0'))
            else -> c.toString()
        }
    }

    /** Qo'lda yozilgan jadval (har bir harf bitta BMP belgi). Jadvalda yo'q joy oddiy harf bo'lib qoladi. */
    private fun table(lower: String, upper: String = lower, digits: String? = null): (Char) -> String = { c ->
        when {
            c in 'a'..'z' -> lower.getOrNull(c - 'a')?.toString() ?: c.toString()
            c in 'A'..'Z' -> upper.getOrNull(c - 'A')?.toString() ?: c.toString()
            digits != null && c in '0'..'9' -> digits.getOrNull(c - '0')?.toString() ?: c.toString()
            else -> c.toString()
        }
    }

    private val scriptEx = mapOf(
        'B' to "\u212C", 'E' to "\u2130", 'F' to "\u2131", 'H' to "\u210B", 'I' to "\u2110",
        'L' to "\u2112", 'M' to "\u2133", 'R' to "\u211B", 'e' to "\u212F", 'g' to "\u210A", 'o' to "\u2134"
    )
    private val frakturEx = mapOf('C' to "\u212D", 'H' to "\u210C", 'I' to "\u2111", 'R' to "\u211C", 'Z' to "\u2128")
    private val doubleEx = mapOf(
        'C' to "\u2102", 'H' to "\u210D", 'N' to "\u2115", 'P' to "\u2119",
        'Q' to "\u211A", 'R' to "\u211D", 'Z' to "\u2124"
    )
    private val circledDigits: Map<Char, String> =
        mapOf('0' to "\u24EA") + ('1'..'9').associateWith { cp(0x2460 + (it - '1')) }
    private val blackCircledDigits: Map<Char, String> =
        mapOf('0' to "\u24FF") + ('1'..'9').associateWith { cp(0x2776 + (it - '1')) }
    private val parenDigits: Map<Char, String> = ('1'..'9').associateWith { cp(0x2474 + (it - '1')) }

    private const val SMALL_CAPS = "\u1D00\u0299\u1D04\u1D05\u1D07\uA730\u0262\u029C\u026A\u1D0A\u1D0B\u029F\u1D0D\u0274\u1D0F\u1D18\u01EB\u0280\uA731\u1D1B\u1D1C\u1D20\u1D21x\u028F\u1D22"
    private const val TINY_LOWER = "ᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖqʳˢᵗᵘᵛʷˣʸᶻ"
    private const val TINY_UPPER = "ᴬᴮᶜᴰᴱᶠᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾQᴿˢᵀᵁⱽᵂˣʸᶻ"
    private const val TINY_DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹"
    private const val CANADIAN = "ᗩᗷᑕᗪEᖴGᕼIᒍKᒪᗰᑎOᑭQᖇSTᑌᐯᗯ᙭YZ"
    private const val KANJI = "卂乃匚刀乇下厶卄工丁长乚从冂口尸ᑫ尺丂匕凵ᐯ山乂丫乙"

    /** Ro'yxat tartibi = menyudagi tartib: avval keng tarqalganlari. */
    val all: List<Style> = listOf(
        // ----- Lotin: serif matematik -----
        Style("bold", true, base = math(0x1D400, 0x1D41A, 0x1D7CE)),
        Style("italic", true, base = math(0x1D434, 0x1D44E, null, mapOf('h' to "\u210E"))),
        Style("bolditalic", true, base = math(0x1D468, 0x1D482, 0x1D7CE)),
        Style("script", true, base = math(0x1D49C, 0x1D4B6, null, scriptEx)),
        Style("boldscript", true, base = math(0x1D4D0, 0x1D4EA, 0x1D7CE)),
        Style("fraktur", true, base = math(0x1D504, 0x1D51E, null, frakturEx)),
        Style("boldfraktur", true, base = math(0x1D56C, 0x1D586, 0x1D7CE)),
        Style("double", true, base = math(0x1D538, 0x1D552, 0x1D7D8, doubleEx)),
        // ----- Lotin: sans-serif va mono -----
        Style("sans", true, base = math(0x1D5A0, 0x1D5BA, 0x1D7E2)),
        Style("sansbold", true, base = math(0x1D5D4, 0x1D5EE, 0x1D7EC)),
        Style("sansitalic", true, base = math(0x1D608, 0x1D622, 0x1D7E2)),
        Style("sansbolditalic", true, base = math(0x1D63C, 0x1D656, 0x1D7EC)),
        Style("mono", true, base = math(0x1D670, 0x1D68A, 0x1D7F6)),
        // ----- Lotin: o'ralgan / qutichali -----
        Style("circled", true, base = math(0x24B6, 0x24D0, null, circledDigits)),
        Style("blackcircle", true, base = { c ->
            blackCircledDigits[c] ?: when {
                c in 'A'..'Z' -> cp(0x1F150 + (c - 'A'))
                c in 'a'..'z' -> cp(0x1F150 + (c - 'a'))
                else -> c.toString()
            }
        }),
        Style("squared", true, base = { c ->
            when {
                c in 'A'..'Z' -> cp(0x1F130 + (c - 'A'))
                c in 'a'..'z' -> cp(0x1F130 + (c - 'a'))
                else -> c.toString()
            }
        }),
        Style("blacksquare", true, base = { c ->
            when {
                c in 'A'..'Z' -> cp(0x1F170 + (c - 'A'))
                c in 'a'..'z' -> cp(0x1F170 + (c - 'a'))
                else -> c.toString()
            }
        }),
        Style("parenthesized", true, base = { c ->
            parenDigits[c] ?: when {
                c in 'A'..'Z' -> cp(0x1F110 + (c - 'A'))
                c in 'a'..'z' -> cp(0x249C + (c - 'a'))
                else -> c.toString()
            }
        }),
        // ----- Lotin: boshqa ko'rinishlar -----
        Style("smallcaps", true, base = table(SMALL_CAPS)),
        Style("tiny", true, base = table(TINY_LOWER, TINY_UPPER, TINY_DIGITS)),
        // To'liq kenglik: harf, raqam va tinish belgilari (! ? . , ...) ham kengaytiriladi
        Style("fullwidth", true, base = { c -> if (c in '!'..'~') cp(c.code + 0xFEE0) else c.toString() }),
        Style("canadian", true, base = table(CANADIAN)),
        Style("kanji", true, base = table(KANJI)),
        // ----- Har qanday alifbo (kirill ham): belgi qo'shuvchilar -----
        Style("underline", false, mark = "\u0332"),
        Style("doubleunderline", false, mark = "\u0333"),
        Style("strike", false, mark = "\u0336"),
        Style("shortstrike", false, mark = "\u0335"),
        Style("tildestrike", false, mark = "\u0334"),
        Style("slash", false, mark = "\u0338"),
        Style("overline", false, mark = "\u0305"),
        Style("doubleoverline", false, mark = "\u033F"),
        Style("dotabove", false, mark = "\u0307"),
        Style("dotbelow", false, mark = "\u0323"),
        Style("wavy", false, mark = "\u0330"),
        Style("bridge", false, mark = "\u032A"),
        Style("xabove", false, mark = "\u033D"),
        Style("arrowabove", false, mark = "\u20D7"),
        // ----- Har qanday alifbo: oraliq -----
        Style("spaced", false, suffix = "\u200A")
    )

    /** Joriy klaviatura alifbosiga mos shriftlar: lotin - hammasi, kirill - faqat harfni o'zgartirmaydiganlar. */
    fun forLang(lang: String): List<Style> =
        if (lang == Languages.RU || lang == Languages.UZC) all.filter { it.anyScript } else all

    fun byId(id: String?, lang: String): Style? = forLang(lang).firstOrNull { it.id == id }

    private fun isCombining(cp: Int): Boolean {
        val t = Character.getType(cp)
        return t == Character.NON_SPACING_MARK.toInt() || t == Character.ENCLOSING_MARK.toInt() ||
            t == Character.COMBINING_SPACING_MARK.toInt()
    }

    private fun isLatinLetter(cp: Int) = cp in 0xC0..0x24F || cp in 0x1E00..0x1EFF

    fun apply(style: Style?, text: String): String {
        if (style == null || text.isEmpty()) return text
        val sb = StringBuilder(text.length * 2)
        val extra = style.mark ?: style.suffix
        if (extra != null) {
            var i = 0
            while (i < text.length) {
                val c = Character.codePointAt(text, i)
                i += Character.charCount(c)
                sb.appendCodePoint(c)
                // Bo'shliq, birlashtiruvchi belgi va emoji'ga qo'shilmaydi
                if (!Character.isWhitespace(c) && !isCombining(c) && c !in 0x1F000..0x1FAFF) sb.append(extra)
            }
            return sb.toString()
        }
        val f = style.base ?: return text
        var i = 0
        while (i < text.length) {
            val c = Character.codePointAt(text, i)
            i += Character.charCount(c)
            when {
                c < 0x80 -> sb.append(f(c.toChar()))
                // ö -> o + ̈,  ş -> s + ̧ ...: faqat lotin harflari ajratiladi; asosiy harf shriftlanadi, belgi ustiga qo'shiladi
                isLatinLetter(c) -> {
                    for (d in Normalizer.normalize(String(Character.toChars(c)), Normalizer.Form.NFD)) {
                        sb.append(if (d.code < 0x80) f(d) else d.toString())
                    }
                }
                else -> sb.appendCodePoint(c)
            }
        }
        return sb.toString()
    }

    /**
     * Qurilma shriftining hamma harflarini chiza oladimi? (Kvadratcha / bo'sh joy chiqadigan shriftlar menyudan olib tashlanadi.)
     * Belgi qo'shuvchi va oraliqli shriftlar uchun har doim true.
     */
    fun supported(style: Style, paint: android.graphics.Paint): Boolean {
        if (style.base == null || android.os.Build.VERSION.SDK_INT < 23) return true
        var missing = 0
        for (c in 'A'..'Z') if (!paint.hasGlyph(apply(style, c.toString()))) missing++
        for (c in 'a'..'z') {
            val low = apply(style, c.toString())
            if (low != apply(style, c.uppercaseChar().toString()) && !paint.hasGlyph(low)) missing++
        }
        return missing <= 2
    }

    // ===== Tanlovni saqlash =====
    private const val PREFS = "yulemdo_font"
    fun getActive(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("active", "") ?: ""
    fun setActive(ctx: Context, id: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("active", id).apply()
        if (id.isNotEmpty()) ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("last", id).apply()
    }
    fun getLast(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("last", "") ?: ""
}
