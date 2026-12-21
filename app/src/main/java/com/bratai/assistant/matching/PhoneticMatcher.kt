package com.bratai.assistant.matching

// Фонетический ключ и близость: чистая логика, тестируется на JVM.
//
// Порядок преобразований в toPhoneticKey — часть алгоритма:
//   1. lowercase, ё→е, убрать пунктуацию/пробелы
//   2. редукция: о→а, э/и/й/ы→е
//   3. оглушение: б→п, в→ф, г→к, д→т, ж→ш, з→с
//   4. щ→ш, ц→с
//   5. схлопывание двойных букв
//   6. транслит кириллицы в латиницу
// Если транслит сделать раньше (1→6), шаги 2–4 перестанут работать:
// в латинице нет о/э/й/ы и нет кириллического оглушения.
object PhoneticMatcher {

    const val APP_THRESHOLD = 0.75
    const val PHRASE_THRESHOLD = 0.85

    // Короче этого — только префиксное совпадение, иначе Левенштейн «ловит» мусор.
    const val SHORT_NAME = 4

    private val reduction = mapOf(
        'о' to 'а',
        'э' to 'е',
        'и' to 'е',
        'й' to 'е',
        'ы' to 'е'
    )

    // Оглушение применяем не ко всем буквам, а по позиции: на конце, перед
    // глухим и рядом с шумным согласным. Между гласными и после сонорных
    // (м/н/л/р) русское произношение сохраняет звонкость — иначе «ютуб» и
    // «телеграм» оглушались бы в «ютуп», «телеграм» → «телеграм» терялось.
    private val voicing = mapOf(
        'п' to 'б',
        'ф' to 'в',
        'к' to 'г',
        'т' to 'д',
        'ш' to 'ж',
        'с' to 'з'
    )

    private val sonorants = setOf('м', 'н', 'л', 'р')
    private val vowels = setOf('а', 'е', 'о', 'у', 'ы', 'э', 'и', 'ю', 'я', 'е')

    // Транслит фонетической формы в латиницу.
    // Диграфы решают то, что не даёт редукция: «ю» после пары согласных читается как
    // «ью» (ютуб → youtube, тьюб → tube), «ч»/«ш» дают то же, что английские ch/sh.
    private val translit = mapOf(
        'а' to "a", 'б' to "b", 'в' to "f", 'г' to "g", 'д' to "d",
        'е' to "e", 'ж' to "sh", 'з' to "s", 'и' to "i", 'к' to "k",
        'л' to "l", 'м' to "m", 'н' to "n", 'о' to "a", 'п' to "p",
        'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f",
        'х' to "h", 'ц' to "s", 'ч' to "ch", 'ш' to "sh", 'щ' to "sh",
        'ъ' to "", 'ь' to "", 'ы' to "e", 'э' to "e",
        'ю' to "ju", 'я' to "ja", 'ё' to "e"
    )

    // Regex'ы — поля объекта, а не по одному на вызов: toPhoneticKey зовётся
    // сотни раз за поиск приложения (по числу имён в индексе), и компиляция
    // regex'ов на главном потоке была заметной паузой.
    private val softSign = Regex("([бвгджзклмнпрстфхцчшщ])ь")
    private val latinWAfterVowel = Regex("(?<=[aeiou])w")
    private val latinWBeforeVowel = Regex("w(?=[aeiou])")
    private val latinCSoft = Regex("c([eiy])")
    private val latinYStart = Regex("^y")
    private val latinPalatalU = Regex("(t|d|n|l|s|z|r)u")
    private val latinHDropped = Regex("h(?=[aeiou])")

    private fun normalizeLatin(text: String): String {

        var value = text

        // Сначала словарные диграфы — в начале и во всех позициях.
        value = value.replace("you", "ju")
        value = value.replace("ph", "f")
        value = value.replace("ck", "k")
        value = value.replace("qu", "k")
        value = value.replace("x", "ks")
        value = value.replace("q", "k")
        // «z» в английских названиях близко к русскому «з» (ozon → озон).
        value = value.replace("z", "s")
        // «w»: в начале слова и перед/после согласной — «в» (whatsapp → вотсап),
        // между гласными — «у» (youtube → ютуб).
        value = value.replace(latinWAfterVowel, "u")
        value = value.replace(latinWBeforeVowel, "v")
        value = value.replace("w", "v")
        // «c» перед e/i/y читается как «с» (youtube), иначе как «к» (telegram).
        value = value.replace(latinCSoft, "s$1")
        value = value.replace("c", "k")
        // «y» в начале слова — «ю» в русском чтении, в остальных местах «и».
        value = value.replace(latinYStart, "")
        value = value.replace("y", "i")
        // «u» после палатального согласного читается «ю»: тьюб → tube.
        value = value.replace(latinPalatalU, "$1ju")
        value = value.replace("jju", "ju")

        // «h» после гласной в английском не читается (whatsapp → вотсап).
        value = value.replace(latinHDropped, "")

        // Гласные латинских названий после ключа приводим к той же редукции,
        // что даёт кириллица: «ozon» → «asan» (озон/азон), «youtube» → «jutub».
        value = value.replace("o", "a")

        return value
    }

    // Шаг 1: lowercase, ё→е, только буквы.
    private fun clean(text: String): String {

        val builder = StringBuilder(text.length)

        for (char in text.lowercase()) {
            val mapped = if (char == 'ё') 'е' else char
            if (mapped in 'а'..'я' || mapped in 'a'..'z' || mapped in '0'..'9') {
                builder.append(mapped)
            }
        }

        return builder.toString()
    }

    // Шаги 1–5: русская орфография → фонетическая форма кириллицей.
    fun reduce(text: String): String {

        val cleaned = clean(text)
        if (cleaned.isEmpty()) return ""

        val step1 = StringBuilder(cleaned.length)

        for (char in cleaned) {
            val first = reduction[char] ?: char
            val second = when (first) {
                'щ' -> 'ш'
                'ц' -> 'с'
                else -> first
            }
            step1.append(second)
        }

        // Схлопывание двойных.
        val collapsed = StringBuilder(step1.length)
        var previous = ' '

        for (char in step1) {
            if (char != previous) collapsed.append(char)
            previous = char
        }

        return collapsed.toString()
    }

    // Оглушение по позиции: конец фразы, перед глухим, рядом с шумным.
    // Не трогаем между гласными и после сонорных — там звонкость сохраняется.
    private fun devoiceByPosition(text: String): String {

        if (text.isEmpty()) return text

        val glottal = mapOf(
            'б' to 'п', 'в' to 'ф', 'г' to 'к', 'д' to 'т', 'ж' to 'ш', 'з' to 'с'
        )

        val voicedSounds = setOf('б', 'в', 'г', 'д', 'ж', 'з', 'м', 'н', 'л', 'р')

        val builder = StringBuilder(text.length)

        text.forEachIndexed { index, char ->

            val replacement = glottal[char]

            if (replacement == null) {
                builder.append(char)
                return@forEachIndexed
            }

            val before = text.getOrNull(index - 1)
            val after = text.getOrNull(index + 1)

            val keepVoiced = (before in vowels || before in sonorants) &&
                (after == null || after in vowels || after in sonorants)

            builder.append(if (keepVoiced) char else replacement)
        }

        return builder.toString()
    }

    // Шаги 1–6: полный ключ (кириллица и латиница → латиница).
    fun toPhoneticKey(text: String): String {

        val reduced = devoiceByPosition(reduce(text))
        if (reduced.isEmpty()) return ""

        var prepared = reduced

        prepared = prepared.replace(softSign, "$1")

        // Диграфы «ю» после пары согласных.
        val builder = StringBuilder(prepared.length + 4)

        for (char in prepared) {
            builder.append(translit[char] ?: char.toString())
        }

        val latin = normalizeLatin(builder.toString())

        // Латиница может уже быть фонетической — идемпотентность:
        // результат прогоняем через шаги 2–5 и обратно, он не должен меняться.
        return latin
    }

    // Коэффициент близости 0..1 через Левенштейн.
    fun similarity(a: String, b: String): Double {

        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0

        val distance = levenshtein(a, b)
        val longest = maxOf(a.length, b.length)

        return 1.0 - distance.toDouble() / longest
    }

    fun levenshtein(a: String, b: String): Int {

        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var previous = IntArray(b.length + 1) { it }

        for (i in a.indices) {

            val current = IntArray(b.length + 1)
            current[0] = i + 1

            for (j in b.indices) {

                val cost = if (a[i] == b[j]) 0 else 1

                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
            }

            previous = current
        }

        return previous[b.length]
    }

    // Совпадение названия приложения: порог 0.75, короткие имена — только по префиксу.
    fun appSimilarity(spokenKey: String, appKey: String): Double {

        if (spokenKey.isEmpty() || appKey.isEmpty()) return 0.0
        if (spokenKey == appKey) return 1.0

        val spokenWords = spokenKey.split(" ")
        val appWords = appKey.split(" ")

        // Совпадение целого слова названия — сильный сигнал даже для коротких имён.
        if (appWords.any { it.isNotEmpty() && it in spokenWords }) return 1.0

        val shorter = minOf(spokenKey.length, appKey.length)

        if (shorter < SHORT_NAME) {
            // Короткое название: «макс» не должен находить «Максидом».
            val prefixScore = if (appKey.startsWith(spokenKey) || spokenKey.startsWith(appKey)) {
                shorter.toDouble() / maxOf(spokenKey.length, appKey.length)
            } else {
                0.0
            }

            return prefixScore
        }

        // Для названий от 4 символов допускаем «почти точное» совпадение
        // (Левенштейн не больше 1) по ключу целиком — иначе русские падежи
        // («телегам» → «telegram») не дотягивают до 0.75.
        val direct = similarity(spokenKey, appKey)

        if (direct >= APP_THRESHOLD) return direct

        if (levenshtein(spokenKey, appKey) <= 1) return APP_THRESHOLD

        return direct
    }

    fun matchApp(spoken: String, candidates: List<AppEntry>): AppEntry? {

        val key = toPhoneticKey(spoken)
        if (key.isEmpty()) return null

        var best: AppEntry? = null
        var bestScore = 0.0

        candidates.forEach { candidate ->

            val candidateKeys = ArrayList<String>(2)
            candidateKeys.add(toPhoneticKey(candidate.label))
            candidate.latinLabel?.let { candidateKeys.add(toPhoneticKey(it)) }

            candidateKeys.forEach { candidateKey ->

                val score = appSimilarity(key, candidateKey)

                if (score > bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
        }

        return if (bestScore >= APP_THRESHOLD) best else null
    }

    // Совпадение фразы с вариантами словаря: порог 0.85.
    fun matchPhrase(spoken: String, variants: List<String>): String? {

        val key = toPhoneticKey(spoken)
        if (key.isEmpty()) return null

        var best: String? = null
        var bestScore = 0.0

        variants.forEach { variant ->

            val score = similarity(key, toPhoneticKey(variant))

            if (score > bestScore) {
                bestScore = score
                best = variant
            }
        }

        return if (bestScore >= PHRASE_THRESHOLD) best else null
    }

    data class AppEntry(
        val label: String,
        val packageName: String,
        val latinLabel: String? = null
    )
}