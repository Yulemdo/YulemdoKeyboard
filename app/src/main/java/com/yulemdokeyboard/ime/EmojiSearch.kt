package com.yulemdokeyboard.ime

import java.text.Normalizer

/**
 * Emoji qidiruvi: kalit so'zlar 4 tilda (ingliz, rus, özbek, qoraqalpoq) birga saqlanadi.
 * Foydalanuvchi qaysi tilda yozmasin (klaviatura tilidan qat'i nazar) natija chiqaveradi.
 * Qidiruv harf belgilariga befarq: ö=o, ş=s, ç=c, ğ=g, ё=е, й=и, ʼ e'tiborga olinmaydi,
 * "sh/ch/gh" ham "s/c/g" kabi qabul qilinadi (ş/ç/ğ o'rniga yozilsa ham topadi).
 */
object EmojiSearch {

    fun norm(s: String): String {
        val d = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        val sb = StringBuilder()
        for (c in d) {
            if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) continue
            if (c == '\'' || c == '\u02BC' || c == '\u02BB' || c == '`' || c == '\u2019') continue
            sb.append(if (c == '\u0131') 'i' else c)
        }
        return sb.toString().replace("sh", "s").replace("ch", "c").replace("gh", "g")
    }

    private val ws = Regex("[\\s;,:()\"«»“”.]+")

    private class Entry(
        val emoji: String,
        val names: List<List<String>>,   // rasmiy nomlar (har tilda bittadan)
        val tags: Set<String>,           // kalit so'zlar
        val related: Set<String>         // ma'nodosh so'zlar
    ) {
        val nameWords = names.flatten().toSet()
    }

    @Volatile
    private var entries: List<Entry> = emptyList()

    private fun words(s: String) = norm(s).split(ws).filter { it.isNotBlank() }
    private fun bare(e: String) = e.replace("\uFE0F", "")

    /** emojiLines - "bo'lim|emoji|nomlar;...|kalit so'zlar|teri ranglari". */
    fun load(emojiLines: List<String>, synonymLines: List<String>) {
        if (entries.isNotEmpty()) return
        val extra = DATA.lines().filter { it.isNotBlank() }
            .associate { line -> bare(line.substringBefore('|').trim()) to line.substringAfter('|').replace('|', ' ') }
        val groups = synonymLines.map { words(it).toSet() }.filter { it.isNotEmpty() }
        entries = emojiLines.mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 4) return@mapNotNull null
            val names = p[2].split(';').map { words(it) }.filter { it.isNotEmpty() }
            val tags = HashSet(words(p[3] + " " + (extra[bare(p[1])] ?: "")))
            val own = tags + names.flatten()
            val related = groups.filter { g -> g.any { it in own } }.flatten().toHashSet() - own
            Entry(p[1], names, tags, related)
        }
    }

    // O'zbek va rus tillaridagi ko'p uchraydigan qo'shimchalar (o'zakni topish uchun)
    private val endings = listOf(
        "larni", "larga", "lar", "ning", "imiz", "ning", "ni", "ga", "da", "im", "lik", "li",
        "ами", "ов", "ами", "ы", "и", "а", "у", "es", "s", "ing"
    )

    private val cyr = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ж' to "j", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s",
        'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "x", 'ч' to "c", 'ш' to "s", 'э' to "e", 'ю' to "yu", 'я' to "ya",
        'ў' to "o", 'қ' to "q", 'ғ' to "g", 'ҳ' to "h", 'ъ' to "", 'ь' to ""
    )

    /** So'zning qidiriladigan shakllari: o'zi, kirilldan lotinga, qo'shimchasiz (jarima bilan). */
    private fun forms(q: String): List<Pair<String, Int>> {
        val out = mutableListOf(q to 0)
        if (q.any { it in cyr }) out.add(q.map { cyr[it] ?: it.toString() }.joinToString("") to 1)
        endings.filter { q.length - it.length >= (if (it == "lar") 2 else 3) && q.endsWith(it) }.forEach { out.add(q.dropLast(it.length) to 2) }
        return out
    }

    /** Bitta harfli xato (yoki qo'shni harflar almashgan) bormi. */
    private fun typo(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        if (i == a.length || i == b.length) return true
        return a.substring(i + 1) == b.substring(i + 1) || a.substring(i) == b.substring(i + 1) ||
            a.substring(i + 1) == b.substring(i) ||
            (i + 1 < a.length && i + 1 < b.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2))
    }

    private fun wordScore(q: String, e: Entry): Int = when {
        q in e.nameWords -> 100
        q in e.tags -> 80
        e.nameWords.any { it.startsWith(q) } -> 60
        e.tags.any { it.startsWith(q) } -> 45
        q in e.related -> 35
        q.length >= 3 && e.related.any { it.startsWith(q) } -> 25
        q.length >= 3 && (e.nameWords.any { it.contains(q) } || e.tags.any { it.contains(q) }) -> 15
        else -> -1
    }

    /** strict=false bo'lsa xatoli yozilgan so'z ham qabul qilinadi. */
    private fun score(qs: List<String>, e: Entry, strict: Boolean): Int {
        var total = 0
        for (q in qs) {
            var best = -1
            for ((f, penalty) in forms(q)) {
                val s = wordScore(f, e)
                if (s >= 0) best = maxOf(best, s - penalty * 5)
            }
            if (best < 0 && !strict && q.length >= 4 &&
                (e.nameWords.any { typo(q, it) } || e.tags.any { typo(q, it) })) best = 8
            if (best < 0) return -1
            total += best
        }
        // butun nom aynan mos kelsa (masalan "quyosh" -> ☀️) eng tepaga
        if (e.names.any { it == qs }) total += 200
        else if (e.names.any { it.firstOrNull() == qs.first() }) total += 20
        return total
    }

    fun search(query: String, categories: List<String>): List<String> {
        val qs = words(query)
        if (qs.isEmpty()) return emptyList()
        fun run(strict: Boolean) = entries.mapNotNull { e ->
            val s = score(qs, e, strict)
            if (s < 0) null else e to s
        }.sortedWith(compareByDescending<Pair<Entry, Int>> { it.second }.thenBy { it.first.nameWords.size })
            .map { it.first.emoji }
        val result = LinkedHashSet(run(true))
        // natija kam bo'lsa - xato yozilgan deb ham qidiramiz
        if (result.size < 8) result.addAll(run(false))
        catTokens.forEachIndexed { i, toks ->
            if (i < categories.size && qs.all { q -> toks.any { it == q } }) {
                categories[i].split(" ").filter { it.isNotBlank() }.forEach { result.add(it) }
            }
        }
        return result.toList()
    }

    /** Bo'lim nomlari: yuzlar, odamlar, hayvonlar, ovqat, sport, sayohat, buyumlar, belgilar, bayroqlar. */
    private val catTokens: List<List<String>> by lazy {
        CATEGORY_DATA.lines().filter { it.isNotBlank() }.map { words(it.replace("|", " ")) }
    }

    // emoji|English|Русский|Özbekça|Qaraqalpaqsha
    private const val CATEGORY_DATA = """
face emotion smile mood|лицо эмоция смайлик настроение|yüz hissiyot kayfiyat|júz sezim
hand gesture person people body|рука жест человек люди тело|qol imo odam tana|qol adam dene
animal nature plant flower weather|животное природа растение цветок погода|hayvon tabiat ösimlik gül ob havo|haywan tábiyat ósimlik gúl
food drink fruit vegetable|еда напиток фрукт овощ|ovqat içimlik meva sabzavot|awqat ishimlik miywe
sport game activity ball music art|спорт игра активность мяч музыка искусство|sport öyin musiqa|sport oyın
travel transport car place building|путешествие транспорт машина место здание|sayohat transport joy bino|sayaxat transport
object tool device office book|предмет инструмент устройство офис книга|buyum asbob qurilma ofis kitob|zat qural
symbol sign heart arrow|символ знак сердце стрелка|belgi yurak strelka|belgi júrek
flag country|флаг страна|bayroq davlat mamlakat|bayraq mámleket
"""

    private const val DATA = """
😀|smile grin happy joy|улыбка радость смайлик весело|kulgu tabassum xursand quvonç|kúlki quwanısh xosh
😂|laugh lol tears funny joy|смех ржу слезы смешно|kulgi kulmoq kulgili|kúlki kúliw
🤣|rofl laugh funny|ржака смех смешно|kulgi qahqaha|kúlki
😊|blush happy smile|смущение радость улыбка|xursand tabassum|quwanısh
😍|love heart eyes|любовь влюблен глаза сердечки|sevgi sevmoq oşiq|muhabbat súyiw
🥰|love adore hearts|любовь обожаю|sevgi mehr|muhabbat
😘|kiss love|поцелуй воздушный|öpiş sevgi|óbiw muhabbat
😉|wink|подмигивание|köz qisiş|kóz qısıw
😎|cool sunglasses|круто очки|zör közoynak|kózayna
😢|cry sad tear|плач грусть слеза|yiğlamoq qayğu|jılaw qayǵı
😭|sob cry loud|рыдать плач|yiğlamoq|jılaw
😡|angry mad|злой гнев|ğazab jahl|ǵázep
😱|scream shock fear|ужас страх шок|qörquv|qorqınısh
😴|sleep tired|сон спать усталость|uyqu|uyqı
🤔|think hmm|думать|oylamoq|oylaw
🤗|hug|объятия|quçoq|qushaq
🙄|roll eyes|закатить глаза|köz|kóz
😷|sick mask|болезнь маска|kasal niqob|awırıw
🤒|sick fever|температура болен|isitma kasal|qızıtpa
🥳|party celebrate|праздник вечеринка|bayram|bayram
🤯|mind blown|взрыв мозга|hayratda|tańlanıw
🥺|please puppy eyes|пожалуйста умоляю|iltimos|ótinish
😇|angel innocent|ангел|farişta|perishte
😜|wink tongue|язык шутка|til|til
🤪|crazy wild|сумасшедший|jinni|aqmaq
👍|thumbs up like ok good|класс лайк хорошо одобрить|yaxşi layk maqul|jaqsı layk
👎|thumbs down dislike bad|дизлайк плохо|yomon|jaman
👏|clap applause bravo|аплодисменты браво|qarsak|qarsaq
🙏|pray please thanks|молитва спасибо пожалуйста|duo rahmat iltimos|dwa raxmet
🤝|handshake deal|рукопожатие сделка|qol siqişiş kelişuv|qol alısıw
✌|victory peace|победа мир|zafar tinçlik|jeńis tınıshlıq
👌|ok perfect|окей отлично|ayla zör|jaqsı
💪|muscle strong|сила мышцы|küç kuçli|kúsh
👋|wave hello bye|привет пока махать|salom xayr|sálem
✋|stop hand|стоп рука|qol töxta|qol
🤞|fingers crossed luck|удача скрестил|omad|ámet
🤫|shh quiet secret|тише секрет|jim sir|sır
👀|eyes look see|глаза смотреть|köz qarash|kóz
🧠|brain mind|мозг ум|miya aql|miy
❤|heart love red|сердце любовь красный|yurak sevgi qizil|júrek muhabbat qızıl
💔|broken heart|разбитое сердце|yurak siniş|júrek
💯|hundred perfect score|сто баллов|yüz|júz
🔥|fire hot flame|огонь горячо|ot olov|ot
✨|sparkles magic shine|блеск магия|yaltirash|jarqıw
⭐|star|звезда|yulduz|juldız
🌟|star glow|звезда сияние|yulduz|juldız
🎉|party tada celebrate congrats|праздник поздравляю хлопушка|tabrik bayram|qutlıqlaw
🎂|birthday cake|торт день рождения|tuğilgan kun tort|tuwılǵan kún tort
🎁|gift present|подарок|sovğa|sıyı
🐶|dog puppy|собака щенок|it kuçuk|it
🐱|cat kitten|кошка кот|mushuk|mısıq
🐭|mouse|мышь|siçqon|sıshqan
🐰|rabbit bunny|кролик заяц|quyon|qoyan
🐻|bear|медведь|ayiq|ayıw
🦁|lion|лев|sher|arıstan
🐯|tiger|тигр|yölbars|jolbarıs
🐴|horse|лошадь конь|ot|at
🐮|cow|корова|sigir|sıyır
🐷|pig|свинья|çöçqa|shoshqa
🐑|sheep|овца баран|qoy|qoy
🐔|chicken hen|курица|tovuq|tawıq
🐦|bird|птица|quş|qus
🦅|eagle|орёл|bürkut|bürkit
🐍|snake|змея|ilon|jılan
🐢|turtle|черепаха|toşbaqa|tasbaqa
🐟|fish|рыба|baliq|balıq
🐘|elephant|слон|fil|pil
🐒|monkey|обезьяна|maymun|maymıl
🦋|butterfly|бабочка|kapalak|kebelek
🐝|bee honey|пчела мёд|asalari|ara
🌹|rose flower|роза цветок|gül|gúl
🌸|flower blossom cherry|цветок вишня|gül|gúl
🌻|sunflower|подсолнух|kungaboqar|kúnbaǵar
🌳|tree|дерево|daraxt|aǵash
🌍|earth world globe|земля мир|yer dunyo|jer dúnya
☀|sun sunny|солнце|quyoş|kún
🌙|moon night|луна ночь|oy tun|ay tún
⛄|snowman snow|снеговик снег|qor|qar
❄|snow cold winter|снег холод зима|qor sovuq qiş|qar suwıq qıs
🌈|rainbow|радуга|kamalak|kemirshek
☔|rain umbrella|дождь зонт|yomğir|jawın
⚡|lightning thunder|молния гром|çaqmaq|shaqmaq
🍎|apple|яблоко|olma|alma
🍌|banana|банан|banan|banan
🍉|watermelon|арбуз|tarvuz|garbız
🍇|grapes|виноград|uzum|júzim
🍊|orange|апельсин|apelsin|apelsin
🍓|strawberry|клубника|qulupnay|qulpınay
🍅|tomato|помидор|pomidor|pomidor
🥕|carrot|морковь|sabzi|sábiz
🍞|bread|хлеб|non|nan
🧀|cheese|сыр|pişloq|irimshik
🍕|pizza|пицца|pitsa|pitstsa
🍔|burger hamburger|бургер гамбургер|burger|burger
🍟|fries|картошка фри|kartoşka|kartoshka
🍰|cake dessert|торт десерт|tort|tort
🍫|chocolate|шоколад|şokolad|shokolad
🍦|ice cream|мороженое|muzqaymoq|muzqaymaq
☕|coffee tea hot|кофе чай|qahva çoy|qáhwe shay
🍵|tea green|чай|çoy|shay
🍺|beer|пиво|pivo|pivo
🍷|wine|вино|vino|vino
🥛|milk|молоко|süt|sút
🍚|rice plov|рис плов|guruç palov|gúrish palaw
🍲|soup|суп|şorva|sorpa
🍳|egg fry|яйцо яичница|tuxum|máyek
🥩|meat|мясо|göşt|et
⚽|soccer football|футбол мяч|futbol koptok|futbol
🏀|basketball|баскетбол|basketbol|basketbol
🏆|trophy win cup|кубок победа|kubok|kubok
🥇|gold medal first|золото медаль|oltin medal|altın
🎮|game controller|игра геймпад|öyin|oyın
🎵|music note|музыка нота|musiqa|muzıka
🎶|music notes|музыка|musiqa|muzıka
🎧|headphones music|наушники|quloqçin|qulaqshın
🎤|microphone sing|микрофон петь|mikrofon qöşiq|mikrofon
🎸|guitar|гитара|gitara|gitara
🎯|target dart|мишень|nişon|nıshan
🎬|movie film|кино фильм|kino|kino
🚗|car auto|машина авто|maşina avtomobil|mashina
🚕|taxi|такси|taksi|taksi
🚌|bus|автобус|avtobus|avtobus
🚲|bicycle bike|велосипед|velosiped|velosiped
✈|plane airplane flight|самолёт полёт|samolyot|samolyot
🚀|rocket space|ракета космос|raketa|raketa
🚂|train|поезд|poyezd|poyezd
⛵|boat sail|лодка парус|qayiq|qayıq
🏠|home house|дом|uy|úy
🏢|office building|офис здание|bino|imarat
🏥|hospital|больница|kasalxona|keselxana
🕌|mosque|мечеть|masjid|meshit
🏰|castle|замок|qasr|qala
⛰|mountain|гора|tağ|taw
🌋|volcano|вулкан|vulqon|vulkan
📱|phone mobile|телефон мобильный|telefon|telefon
💻|laptop computer|ноутбук компьютер|noutbuk kompyuter|noutbuk
📷|camera photo|камера фото|kamera surat|kamera
📺|tv television|телевизор|televizor|televizor
⏰|alarm clock time|будильник время|soat budilnik|saat
⌚|watch time|часы время|soat|saat
💡|idea bulb light|идея лампочка свет|fikr lampoçka|oy
🔋|battery|батарея|batareya|batareya
🔑|key|ключ|kalit|kilt
🔒|lock|замок|qulf|qulıp
💰|money bag|деньги|pul|aqsha
💵|dollar cash money|доллар деньги|dollar pul|dollar
💳|card credit|карта|karta|karta
💎|diamond gem|алмаз|olmos|almas
📚|books|книги|kitob|kitap
📖|book read|книга читать|kitob|kitap
✏|pencil write|карандаш|qalam|qálem
📝|note write memo|заметка|yozuv|jazıw
✂|scissors cut|ножницы|qayçi|qayshı
🔍|search magnifier find|поиск лупа|qidiruv|izlew
📦|box package parcel|коробка посылка|quti posilka|quti
💊|pill medicine|таблетка лекарство|dori|dári
🧸|teddy bear toy|игрушка мишка|öyinçoq|oyınshıq
✅|check done yes|галочка готово да|tayyor ha|tayar
❌|cross no wrong|крестик нет|yöq xato|joq
❓|question|вопрос|savol|sorawı
❗|exclamation warning|восклицание внимание|diqqat|dıqqat
⚠|warning|предупреждение|ogohlantiriş|eskertiw
🔔|bell notification|колокольчик уведомление|qöngiroq|qońıraw
🇺🇿|uzbekistan flag|узбекистан флаг|özbekiston bayroq|ózbekstan bayraq
🇰🇿|kazakhstan flag|казахстан флаг|qozoğiston bayroq|qazaqstan bayraq
🇷🇺|russia flag|россия флаг|rossiya bayroq|rossiya bayraq
🇺🇸|usa america flag|сша америка флаг|amerika aqş bayroq|amerika bayraq
🇬🇧|uk britain england flag|британия англия флаг|angliya bayroq|angliya bayraq
🇹🇷|turkey flag|турция флаг|turkiya bayroq|turkiya bayraq
🇰🇬|kyrgyzstan flag|киргизия флаг|qirğiziston bayroq|qırǵızstan bayraq
🇹🇯|tajikistan flag|таджикистан флаг|toçikiston bayroq|tájikstan bayraq
🇹🇲|turkmenistan flag|туркменистан флаг|turkmaniston bayroq|túrkmenstan bayraq
"""
}
