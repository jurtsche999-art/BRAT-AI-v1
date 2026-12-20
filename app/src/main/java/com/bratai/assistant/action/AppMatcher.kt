package com.bratai.assistant.action

import com.bratai.assistant.matching.PhoneticMatcher

// Чистая логика универсального лаунчера: сопоставление сказанного
// названия с установленными приложениями. Тестируется на JVM.
object AppMatcher {

    // Популярные разговорные названия → как они пишутся в пакетах/лейблах.
    private val synonyms = mapOf(
        "ютуб" to "youtube",
        "you tube" to "youtube",
        "вк" to "vk",
        "вконтакте" to "vk",
        "ватсап" to "whatsapp",
        "вотсап" to "whatsapp",
        "вацап" to "whatsapp",
        "инстаграм" to "instagram",
        "инсту" to "instagram",
        "мессенджер" to "messenger",
        "макс" to "max",
        "тикток" to "tiktok",
        "тг" to "telegram",
        "телега" to "telegram",
        "авито" to "avito",
        "автору" to "avito",
        "авто ру" to "avito",
        "юла" to "youla",
        "гис" to "2gis",
        "дубль гис" to "2gis",
        "дзен" to "dzen",
        "ок" to "ok",
        "одноклассники" to "ok"
    )

    // Транслитерация кириллицы в латиницу + похожие сочетания.
    private val letterMap = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d",
        'е' to "e", 'ё' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
        'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "ts", 'ч' to "ch",
        'ш' to "sh", 'щ' to "sch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya"
    )

    // Слова-«обёртки», которые мешают матчу: «открой приложение ютуб».
    private val fillerWords = listOf(
        "приложение", "приложения", "программу", "программа", "прогу", "прога"
    )

    fun normalize(text: String): String {

        var result = text.lowercase().trim()

        fillerWords.forEach { filler ->

            result = result.replace(Regex("\\b$filler\\b"), " ")
        }

        synonyms.forEach { (spoken, canonical) ->
            if (result == spoken || result.startsWith("$spoken ") || result.endsWith(" $spoken")) {
                result = result.replace(spoken, canonical)
            }
        }

        val builder = StringBuilder()

        result.forEach { char ->
            builder.append(letterMap[char] ?: char)
        }

        var latin = builder.toString()

        // «кс» после согласной часто значит X: maks → max.
        latin = latin.replace("ks", "x")

        // Схлопываем пробелы и убираем мусор.
        return latin
            .replace(Regex("[^a-z0-9 ]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    // Очки совпадения названия приложения со сказанным.
    fun score(
        query: String,
        appName: String,
        packageName: String
    ): Int {

        if (query.isBlank()) return 0

        val q = normalize(query)

        if (q.isBlank()) return 0

        val label = normalize(appName)
        val pkg = normalize(packageName.replace('.', ' '))

        var best = 0

        if (label == q) best = 100
        else if (q.length >= 3 && label.startsWith(q)) best = 90
        else if (q.length >= 3 && label.split(" ").contains(q)) best = 85
        else if (q.length >= 3 && label.contains(q)) best = 70

        if (best == 0) {
            val pkgCompact = q.replace(" ", "")

            if (pkg == pkgCompact) best = 80
            else if (pkgCompact.length >= 2 && pkg.contains(pkgCompact)) best = 55
        }

        // Мягкий фолбэк: почти совпало по названию (опечатки распознавания).
        if (best == 0 && q.length >= 3 && label.length >= 3) {
            val distance = levenshtein(q, label)

            if (distance <= 1) best = 60
            else if (distance <= 2 && q.length >= 5) best = 45
        }

        return best
    }

    // Лучшее приложение из списка (label to packageName), null — ничего похожего.
    // Порядок: точное/префиксное (как было) → фонетический матч → Левенштейн.
    fun bestMatch(
        query: String,
        apps: List<Pair<String, String>>
    ): Pair<String, String>? {

        val phonetic = phoneticFallback(query, apps)

        var best: Pair<String, String>? = null
        var bestScore = 0

        apps.forEach { (label, pkg) ->

            val score = score(query, label, pkg)

            if (score > bestScore) {
                bestScore = score
                best = label to pkg
            }
        }

        // Фолбэк: повторить поиск по одному слову запроса (самому длинному),
        // если по всей фразе не нашлось.
        if (best == null) {

            val words = normalize(query).split(" ")
                .filter { it.length >= 3 }

            val longest = words.maxByOrNull { it.length }

            if (longest != null) {

                apps.forEach { (label, pkg) ->

                    val score = score(longest, label, pkg)

                    if (score > bestScore) {
                        bestScore = score
                        best = label to pkg
                    }
                }
            }
        }

        val loose = if (bestScore >= 45) best else null

        // Фонетика вступает только когда старый путь ничего не нашёл или сомневается.
        if (loose != null && bestScore >= 90) return loose
        if (phonetic != null && (loose == null || bestScore < 70)) return phonetic

        return loose
    }

    // Фонетический проход: порог 0.75, короткие имена — только по префиксу.
    private fun phoneticFallback(
        query: String,
        apps: List<Pair<String, String>>
    ): Pair<String, String>? {

        if (apps.isEmpty()) return null

        val candidates = apps.map { (label, pkg) ->
            PhoneticMatcher.AppEntry(label = label, packageName = pkg, latinLabel = label)
        }

        val match = PhoneticMatcher.matchApp(query, candidates) ?: return null

        return match.label to match.packageName
    }

    private fun levenshtein(a: String, b: String): Int {

        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var previous = IntArray(b.length + 1) { it }

        a.forEachIndexed { i, charA ->

            val current = IntArray(b.length + 1)
            current[0] = i + 1

            b.forEachIndexed { j, charB ->

                val cost = if (charA == charB) 0 else 1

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
}
