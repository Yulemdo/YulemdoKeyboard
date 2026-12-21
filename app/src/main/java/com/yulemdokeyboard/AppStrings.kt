package com.yulemdokeyboard

import android.content.Context

/**
 * Ilova matnlari 4 tilda. O'zbekcha matn (V3) yangi alifbo bo'yicha yoziladi:
 * oʻ→ö, gʻ→ğ, sh→ş, ch→ç; tutuq belgisi ʼ o'zgarmaydi; «ng» ikki harf bo'lib qoladi.
 */
data class Pack(
    val welcomeTitle: String,
    val welcomeBody: String,
    val step1Title: String,
    val step1Body: String,
    val step2Title: String,
    val step2Body: String,
    val tipsTitle: String,
    val tipsBody: String,
    val next: String,
    val back: String,
    val start: String,
    val enableBtn: String,
    val switchBtn: String,
    val editorBtn: String
)

object AppStrings {
    private const val PREFS = "yulemdo_app"
    private const val KEY_LANG = "app_lang"
    private const val KEY_INTRO = "intro_done"

    const val UZ = "uz"
    const val UZ2 = "uz2"
    const val UZC = "uzc"   // V1: kirill
    const val RU = "ru"
    const val EN = "en"
    const val KAA = "kaa"

    fun getLang(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANG, null)

    fun setLang(ctx: Context, lang: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LANG, lang).apply()
    }

    fun isIntroDone(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_INTRO, false)

    fun setIntroDone(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_INTRO, true).apply()
    }

    /**
     * Yangi: foydalanuvchi "Tilni qayta tanlash" tugmasini bosganda chaqiriladi.
     * intro_done belgisini o'chiradi, shunda IntroActivity yana til tanlash
     * sahifasidan (0-sahifa) boshlanadi; MainActivity bu holatda Intro'ni qayta ochadi.
     */
    fun resetIntro(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_INTRO, false).apply()
    }

    /** Klaviatura tanlagichidagi boshqa klaviatura nomi (brendsiz). */
    /** V3 (yangi alifbo) matnini V2 (eski lotin) ga o'giradi: ö→oʻ, ğ→gʻ, ş→sh, ç→ch. */
    fun toV2(s: String): String = s
        .replace("Ö", "O\u02BB").replace("ö", "o\u02BB")
        .replace("Ğ", "G\u02BB").replace("ğ", "g\u02BB")
        .replace("Ş", "Sh").replace("ş", "sh")
        .replace("Ç", "Ch").replace("ç", "ch")

    private val keep = Regex("Yulemdo|CAPS LOCK|Shift")

    /** V3 matnini V1 (kirill) ga o'giradi; brend va tugma nomlari o'zgarmaydi. */
    fun toCyr(s: String): String {
        val out = StringBuilder()
        var from = 0
        keep.findAll(s).forEach { m ->
            out.append(cyr(s.substring(from, m.range.first))).append(m.value)
            from = m.range.last + 1
        }
        return out.append(cyr(s.substring(from))).toString()
    }

    private val pairs = mapOf("yo" to "ё", "yu" to "ю", "ya" to "я", "ye" to "е")
    private const val LAT = "abdefghijklmnopqrstuvxyzöğşç\u02BC"
    private const val CYR = "абдефгҳижклмнопқрстувхйзўғшчъ"

    private fun cyr(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val low = c.lowercaseChar()
            val two = if (i + 1 < s.length) "$low${s[i + 1].lowercaseChar()}" else ""
            val start = i == 0 || !s[i - 1].isLetter() || s[i - 1].lowercaseChar() in "aeiouöаеиоуўэ"
            var r: String? = pairs[two]
            var step = 2
            if (r == null) {
                step = 1
                r = if (low == 'e' && start) "э" else LAT.indexOf(low).let { if (it >= 0) CYR[it].toString() else null }
            }
            if (r == null) out.append(c) else out.append(if (c.isUpperCase()) r.uppercase() else r)
            i += step
        }
        return out.toString()
    }

    /** Til V2 bo'lsa matnni eski lotinga o'giradi, aks holda o'zgarishsiz qoldiradi. */
    fun uzFor(lang: String?, v3: String): String = when (lang) {
        UZ2 -> toV2(v3)
        UZC -> toCyr(v3)
        else -> v3
    }

    fun otherKeyboard(lang: String?): String = when (lang) {
        UZ2 -> "Boshqa klaviatura"
        UZC -> "Бошқа клавиатура"
        RU -> "Другая клавиатура"
        EN -> "Other keyboard"
        KAA -> "Basqa klaviatura"
        else -> "Boşqa klaviatura"
    }

    fun pack(lang: String?): Pack = when (lang) {
        RU -> ru
        EN -> en
        KAA -> kaa
        UZ2 -> uz2
        UZC -> uzc
        else -> uz
    }

    // ===== O'zbekcha (yangi alifbo, V3) =====
    private val uz = Pack(
        welcomeTitle = "Xuş kelibsiz!",
        welcomeBody = "Yulemdo Klaviatura — özbek tili uçun yaratilgan qulay va çiroyli klaviatura.\n\n" +
            "Yangi alifbodagi ö, ğ, ş, ç harflari va tutuq belgisi (ʼ) bir bosişda tayyor.",
        step1Title = "1-qadam: klaviaturani yoqing",
        step1Body = "«Klaviaturani yoqiş» tugmasini bosing va röyxatdan «Yulemdo Klaviatura»ni yoqing.",
        step2Title = "2-qadam: klaviaturani tanlang",
        step2Body = "Matn yoziladigan istalgan maydonni oçing, «Klaviaturani almaştiriş» tugmasini bosing va «Yulemdo Klaviatura»ni tanlang.",
        tipsTitle = "Foydali maslahatlar",
        tipsBody = "• Ö, ğ, ş, ç harflari va tutuq belgisi (ʼ) klaviaturaning özida bor — alohida izlab yurişning hojati yöq.\n" +
            "• «sh», «ch», «oʻ» va «gʻ» ni yozsangiz, klaviatura ularni avtomatik ş, ç, ö va ğ ga aylantiradi.\n" +
            "• Globus tugmasini bosib tursangiz, tillar menyusi oçiladi: har qatorda ikkitadan til.\n" +
            "• Shift ni tez ikki marta bossangiz, CAPS LOCK yoqiladi.\n" +
            "• Yuqoridagi panelda: emoji, şrift, nusxalanganlar va sozlamalar bor.\n" +
            "• Globus tugmasi tillarni almaştiradi: özbek, qoraqalpoq, ingliz, rus. Öz tilingizni «Klaviatura muharriri»da yaratişingiz mumkin.\n" +
            "• «Klaviatura muharriri»da tugmalarni özingizga qulay joylaştirasiz.",
        next = "Keyingisi",
        back = "Orqaga",
        start = "Boşlaş",
        enableBtn = "Klaviaturani yoqiş",
        switchBtn = "Klaviaturani almaştiriş",
        editorBtn = "Klaviatura muharriri"
    )

    // ===== Русский =====
    private val ru = Pack(
        welcomeTitle = "Добро пожаловать!",
        welcomeBody = "Yulemdo Клавиатура — удобная и красивая клавиатура для русского, узбекского, каракалпакского и английского языков.\n\n" +
            "Быстрый набор, эмодзи с поиском, история буфера обмена и свой редактор раскладки.",
        step1Title = "Шаг 1. Включите клавиатуру",
        step1Body = "Нажмите «Включить клавиатуру» и в списке включите «Yulemdo Клавиатура».",
        step2Title = "Шаг 2. Выберите клавиатуру",
        step2Body = "Откройте любое поле ввода, нажмите «Сменить клавиатуру» и выберите «Yulemdo Клавиатура».",
        tipsTitle = "Полезные советы",
        tipsBody = "• Долгое нажатие на «е» вводит «ё», а на «ь» — «ъ». Долгое нажатие на глобус открывает меню языков.\n" +
            "• Удерживайте клавишу удаления — текст стирается непрерывно.\n" +
            "• Два быстрых нажатия на Shift включают CAPS LOCK.\n" +
            "• На верхней панели: эмодзи, стили текста, буфер обмена и настройки.\n" +
            "• Кнопка глобуса переключает язык: русский, узбекский, каракалпакский, английский. Свой язык можно создать в «Редакторе клавиатуры».\n" +
            "• В «Редакторе клавиатуры» клавиши можно расставить по-своему.",
        next = "Далее",
        back = "Назад",
        start = "Начать",
        enableBtn = "Включить клавиатуру",
        switchBtn = "Сменить клавиатуру",
        editorBtn = "Редактор клавиатуры"
    )

    // ===== English =====
    private val en = Pack(
        welcomeTitle = "Welcome!",
        welcomeBody = "Yulemdo Keyboard is a clean, beautiful and easy-to-use keyboard for English, Uzbek, Karakalpak and Russian.\n\n" +
            "Fast typing, emoji with search, clipboard history and your own layout editor.",
        step1Title = "Step 1: Enable the keyboard",
        step1Body = "Tap “Enable keyboard” and turn on “Yulemdo Keyboard” in the list.",
        step2Title = "Step 2: Choose the keyboard",
        step2Body = "Open any text field, tap “Switch keyboard” and select “Yulemdo Keyboard”.",
        tipsTitle = "Handy tips",
        tipsBody = "• A clean, standard QWERTY layout — just type as usual.\n" +
            "• Long-press the globe key to open the language menu, two languages per row.\n" +
            "• Double-tap Shift to turn on CAPS LOCK.\n" +
            "• The top bar has emoji, text styles, your clipboard and settings.\n" +
            "• The globe key switches languages: English, Uzbek, Karakalpak, Russian. You can also create your own language in the keyboard editor.\n" +
            "• Use the “Keyboard editor” to arrange the keys your own way.",
        next = "Next",
        back = "Back",
        start = "Get started",
        enableBtn = "Enable keyboard",
        switchBtn = "Switch keyboard",
        editorBtn = "Keyboard editor"
    )

    // ===== Qaraqalpaqsha (lotin) =====
    private val kaa = Pack(
        welcomeTitle = "Xosh keldińiz!",
        welcomeBody = "Yulemdo Klaviatura — qaraqalpaq, ózbek, rus hám ingliz tilleri ushín jaratílǵan qolaylí klaviatura.\n\n" +
            "Qaraqalpaq álipbesiniń á, ǵ, í, ń, ó, ú háripleri bir basíwda tayar.",
        step1Title = "1-qádem: klaviaturaní qosíń",
        step1Body = "«Klaviaturaní qosíw» túymesin basíń hám dizimnen «Yulemdo Klaviatura»ní qosíń.",
        step2Title = "2-qádem: klaviaturaní saylań",
        step2Body = "Jazíw maydanín ashíń, «Klaviaturaní almastíríw» túymesin basíń hám «Yulemdo Klaviatura»ní saylań.",
        tipsTitle = "Paydalí keńesler",
        tipsBody = "• Qaraqalpaq álipbesine tán á, ǵ, í, ń, ó, ú háripleri klaviaturada tayar turadí.\n" +
            "• Globus túymesin uzaq bassańíz, tiller menyuwi ashíladí: hár qatarda eki til.\n" +
            "• Shift túymesin tez eki ret bassańíz, CAPS LOCK qosíladí.\n" +
            "• Joqarídaǵí panelde: emoji, shrift, kóshirilgenler hám sazlawlar bar.\n" +
            "• Globus túymesi tildi almastíradí: qaraqalpaq, ózbek, ingliz, rus. Óz tilińizdi «Klaviatura redaktorí»nda jaratíwíńíz múmkin.\n" +
            "• «Klaviatura redaktorí» arqalí túymelerdi ózińizge qolaylí jaylastíra alasíz.",
        next = "Keyingi",
        back = "Artqa",
        start = "Baslaw",
        enableBtn = "Klaviaturaní qosíw",
        switchBtn = "Klaviaturaní almastíríw",
        editorBtn = "Klaviatura redaktorí"
    )

    // ===== Oʻzbekcha (eski lotin, V2) =====
    private val uz2: Pack = uz.let { p ->
        p.copy(
            welcomeTitle = toV2(p.welcomeTitle),
            welcomeBody = "Yulemdo Klaviatura \u2014 o\u02BBzbek tili uchun yaratilgan qulay va chiroyli klaviatura.\n\n" +
                "O\u02BB, g\u02BB harflari va tutuq belgisi (\u02BC) bir bosishda tayyor; sh va ch esa odatdagidek yoziladi.",
            step1Title = toV2(p.step1Title),
            step1Body = toV2(p.step1Body),
            step2Title = toV2(p.step2Title),
            step2Body = toV2(p.step2Body),
            tipsTitle = toV2(p.tipsTitle),
            tipsBody = "\u2022 O\u02BB, g\u02BB harflari va tutuq belgisi (\u02BC) klaviaturaning o\u02BBzida bor \u2014 alohida izlab yurishning hojati yo\u02BBq.\n" +
                "\u2022 \u00ABsh\u00BB va \u00ABch\u00BB ni ikki harf qilib odatdagidek yozasiz.\n" +
                "\u2022 \u02BB tugmasini bir marta bossangiz \u02BB, bosib tursangiz \u02BC (tutuq belgisi) yoziladi.\n" +
                "\u2022 Globus tugmasini bosib tursangiz, tillar menyusi ochiladi: har qatorda ikkitadan til.\n" +
                "\u2022 Shift ni tez ikki marta bossangiz, CAPS LOCK yoqiladi.\n" +
                "\u2022 Yuqoridagi panelda: emoji, shrift, nusxalanganlar va sozlamalar bor.\n" +
                "\u2022 Globus tugmasi tillarni almashtiradi: o\u02BBzbek, qoraqalpoq, ingliz, rus. O\u02BBz tilingizni \u00ABKlaviatura muharriri\u00BBda yaratishingiz mumkin.\n" +
                "\u2022 \u00ABKlaviatura muharriri\u00BBda tugmalarni o\u02BBzingizga qulay joylashtirasiz.",
            next = toV2(p.next), back = toV2(p.back), start = toV2(p.start),
            enableBtn = toV2(p.enableBtn), switchBtn = toV2(p.switchBtn), editorBtn = toV2(p.editorBtn)
        )
    }

    // ===== Ўзбекча (кирилл, V1) =====
    private val uzc: Pack by lazy {
        val p = uz
        Pack(
            welcomeTitle = toCyr(p.welcomeTitle),
            welcomeBody = "Yulemdo Клавиатура — ўзбек тили учун яратилган қулай ва чиройли клавиатура.\n\n" +
                "Ў, қ, ғ, ҳ ҳарфлари бир босишда тайёр.",
            step1Title = toCyr(p.step1Title), step1Body = toCyr(p.step1Body),
            step2Title = toCyr(p.step2Title), step2Body = toCyr(p.step2Body),
            tipsTitle = toCyr(p.tipsTitle),
            tipsBody = "• «е» ни босиб турсангиз «ё», «х» — «ъ», «т» — «ь», «ш» — «щ», «и» — «ы» ёзилади.\n" +
                "• Глобус тугмасини босиб турсангиз, тиллар менюси очилади.\n" +
                "• Shift ни тез икки марта боссангиз, CAPS LOCK ёқилади.\n" +
                "• Юқоридаги панелда: эможи, шрифт, нусхаланганлар ва созламалар бор.\n" +
                "• «Клавиатура муҳаррири»да тугмаларни ўзингизга қулай жойлаштирасиз.",
            next = toCyr(p.next), back = toCyr(p.back), start = toCyr(p.start),
            enableBtn = toCyr(p.enableBtn), switchBtn = toCyr(p.switchBtn), editorBtn = toCyr(p.editorBtn)
        )
    }
}
