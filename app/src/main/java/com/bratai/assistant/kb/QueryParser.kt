package com.bratai.assistant.kb

import java.util.Locale

// Разбор фразы в (kind, entity) — чистый Kotlin, без модели.
// Таблица правил идёт сверху вниз: узкие триггеры раньше общих.
object QueryParser {

    // Мусор в начале/внутри фразы — вырезаем до правил.
    private val NOISE = setOf(
        "брат", "подскажи", "пожалуйста", "а", "ну", "слушай", "скажи",
        "мне", "пожалуй", "будь", "добр", "можно", "скажите", "подскажите",
        // Вопросительные слова: без них стем становился «какой» и база не находила.
        "какой", "какая", "какое", "какие", "какого", "каком", "какую",
        "что", "кто", "чем", "чём", "где", "когда", "сколько", "почему",
        "зачем", "каков", "какова", "это", "самый", "самая", "самое",
        "самые", "вообще", "сейчас", "можно",
        // Короткие предлоги и местоимения: стемом они быть не могут.
        "у", "в", "во", "на", "о", "об", "по", "за", "из", "от", "до",
        "и", "а", "но", "же", "ли", "ты", "я", "мы", "он", "она", "они",
        "тебя", "меня", "все", "весь", "вся"
    )

    // Правило: kind, триггеры, что вырезать после срабатывания.
    private class Rule(
        val kind: String,
        val triggers: List<String>,
        val remove: Set<String>
    )

    private val RULES = listOf(

        // Номера экстренных служб.
        Rule(
            "emergency",
            listOf(
                "номер скорой", "номер пожарной", "номер полиции", "единый номер",
                "номер экстренных", "телефон скорой", "телефон полиции"
            ),
            setOf("какой", "какая", "номер", "телефон", "это")
        ),

        // Единицы измерения: «сколько метров в миле».
        Rule(
            "unit",
            listOf(
                "сколько метров в", "сколько грамм в", "сколько километров в",
                "сколько сантиметров в", "сколько килограмм в"
            ),
            setOf("сколько", "это")
        ),

        // Планеты.
        Rule(
            "planet",
            listOf("какая по счёту планета", "какая по счёту", "какая планета", "по счёту планета"),
            setOf("какая", "по", "счёту", "счету", "планета", "это")
        ),

        // Границы стран.
        Rule(
            "neighbours",
            listOf("с кем граничит", "какие соседи", "соседи у", "граничит с"),
            setOf("с", "кем", "какие", "соседи", "у", "граничит", "это")
        ),

        // Блюда и приготовление — раньше общих «что такое».
        Rule(
            "recipe_ingredients",
            listOf(
                "как приготовить", "как сделать", "как сварить", "как испечь",
                "как готовить", "что нужно для", "из чего делают", "из чего готовят",
                "какие ингредиенты", "рецепт"
            ),
            setOf("как", "что", "такое", "это", "мне", "про", "пожалуйста",
                  "нужно", "для", "приготовить", "сделать", "сварить", "испечь",
                  "готовить", "из", "чего", "делают", "готовят", "какие",
                  "ингредиенты", "рецепт", "салат")
        ),

        Rule(
            "recipe_time",
            listOf("сколько варить", "сколько готовить", "сколько печь", "сколько жарить"),
            setOf("сколько", "это", "нужно")
        ),

        // Термины и понятия.
        Rule(
            "term",
            listOf(
                "что значит", "что означает", "объясни термин", "объясни понятие",
                "что такое"
            ),
            setOf("что", "такое", "значит", "означает", "объясни", "термин", "понятие", "это", "мне")
        ),

        Rule(
            "language",
            listOf("какой язык в", "на каком языке"),
            setOf("какой", "язык", "в", "во", "на", "каком", "говорит", "это")
        ),

        Rule(
            "continent",
            listOf("на каком континенте", "какой континент", "какая часть света"),
            setOf("на", "каком", "какой", "континенте", "континент", "часть", "света", "это")
        ),

        // «в какой стране X» — страна города (база: kind=country).
        Rule(
            "country",
            listOf("в какой стране", "в какой стране находится", "какая страна"),
            setOf("в", "какой", "стране", "находится", "какая", "страна", "это")
        ),

        Rule(
            "state",
            listOf("какой штат", "какая провинция", "в каком штате"),
            setOf("какой", "какая", "в", "каком", "штат", "штате", "провинция", "это")
        ),

        // «какие города в Кубе», «крупные города Кубы» — список городов страны.
        Rule(
            "cities",
            listOf(
                "какие города", "крупные города", "города страны", "города в",
                "какие крупные города", "города находятся"
            ),
            setOf("какие", "крупные", "города", "город", "в", "во", "на", "находятся",
                  "находится", "страны", "это", "есть")
        ),

        Rule(
            "currency",
            listOf("валюта", "валютой", "валюту", "деньги", "денежная единица", "какие деньги"),
            setOf("какая", "какие", "какой", "в", "во", "у", "на", "стране", "страны", "это")
        ),

        // «сколько» без признака — население по умолчанию (жителей), но
        // «сколько квадратных километров» перехватывается правилом площади ниже.
        Rule(
            "population",
            listOf(
                "население", "сколько людей", "сколько человек", "сколько жителей",
                "численность", "сколько проживает", "сколько живёт", "сколько живет"
            ),
            setOf("какое", "какая", "какой", "в", "во", "у", "на", "проживает", "живёт", "живет", "это")
        ),

        Rule(
            "area",
            listOf("площадь", "сколько квадратных километров", "размер территории"),
            setOf("какая", "какой", "у", "в", "во", "территории", "это")
        ),

        Rule(
            "capital",
            listOf("столица", "столицей", "столицу", "главный город"),
            setOf("какая", "какой", "у", "в", "во", "страны", "государства", "назови", "это")
        ),

        Rule(
            "location",
            listOf("где находится", "где расположена", "где расположен", "в какой части света", "на каком материке"),
            setOf("на", "в", "во", "это", "страна", "город", "сейчас")
        ),

        Rule(
            "definition",
            listOf(
                "что такое", "кто такой", "кто такая", "кто такие",
                "расскажи про", "расскажи о", "опиши", "что за"
            ),
            setOf("это", "такое", "такой", "такая", "такие", "за", "мне", "про", "о", "об")
        )
    )

    // Общая справка, если триггера нет вовсе.
    private const val DEFAULT_KIND = "definition"

    data class Parsed(
        val kind: String,
        val entity: String,
        val raw: String
    ) {
        // Основа для поиска в базе: первые 5 букв объекта (или всё слово, если короче).
        val stem: String get() = QueryParser.stem(entity)

        // Нормализованная форма для единиц: «миле» → «миля», «метрах» → «метр».
        val stemForKind: String get() = when (kind) {
            // «на кубе» → «куба»: база хранит именительный падеж.
            "cities", "population", "capital", "area", "currency", "location",
            "recipe_ingredients", "recipe_time", "recipe_name", "recipe_description",
            "definition", "term", "recipe", "neighbours", "languages", "continent",
            "country", "state", "region", "region_info", "timezone" ->
                QueryParser.stem(QueryParser.toNominative(entity))
            "unit" -> QueryParser.stem(QueryParser.normalizeUnit(entity))
            "emergency" -> QueryParser.stem(QueryParser.normalizeEmergency(entity))
            // Планеты ищутся по имени, а не по слову «какая».
            "planet" -> QueryParser.stem(
                entity.split(Regex("\\s+")).lastOrNull { it.length > 2 } ?: entity
            )
            else -> stem
        }
    }

    fun parse(phrase: String): Parsed {

        val lowered = phrase.lowercase(Locale("ru")).trim()

        var kind: String? = null
        var matchedTrigger = ""

        var text = lowered

        // Узкие правила первыми; внутри правила — самые длинные триггеры.
        for (rule in RULES) {
            val trigger = rule.triggers.sortedByDescending { it.length }.firstOrNull { lowered.contains(it) }
            if (trigger != null) {
                kind = rule.kind
                matchedTrigger = trigger
                text = removeWords(text, rule.remove + NOISE)
                break
            }
        }

        if (kind == null) {
            text = removeWords(text, NOISE)
        }

        // Из оставшегося убираем ВСЕ слова триггера:
        // «что за растение» → «…», «какие деньги в японии» → «японии».
        if (matchedTrigger.isNotEmpty()) {
            matchedTrigger.split(Regex("\\s+")).forEach { word ->
                if (word.isNotBlank()) {
                    text = text.replace(Regex("\\b" + Regex.escape(word) + "\\b"), " ")
                }
            }
        }

        val entity = cleanEntity(text, phrase)

        return Parsed(kind ?: DEFAULT_KIND, entity, lowered)
    }

    // Слова-мусор и служебные уходят, остаётся название.
    private fun removeWords(text: String, stop: Set<String>): String {

        return text
            .replace(Regex("[^а-яёa-z\\s-]"), " ")
            .split(Regex("[\\s-]+"))
            .filter { word -> word.isNotEmpty() && word !in stop }
            .joinToString(" ")
    }

    // Название: если после чистки ничего не осталось — берём исходную фразу
    // без триггера (на случай нестандартной формулировки).
    private fun cleanEntity(cleaned: String, original: String): String {

        val value = cleaned.trim()
        if (value.isNotEmpty()) return value

        return original
            .lowercase(Locale("ru"))
            .replace(Regex("[^а-яёa-z\\s-]"), " ")
            .trim()
    }

    // Службы в базе: «пожарная охрана», «скорая помощь», «112».
    // Из фразы «номер скорой» значимое слово — последнее.
    fun normalizeEmergency(entity: String): String {

        val value = entity.trim()

        return when {
            value.contains("скор") -> "скорая помощь"
            value.contains("пожар") -> "пожарная охрана"
            value.contains("полиц") -> "полиция"
            value.contains("экстрен") || value.contains("единый") -> "112"
            else -> value
        }
    }

    // Приведение названий к именительному: каждое слово отдельно
    // («южного судана» → «южный судан», «пензе» → «пенза»).
    fun toNominative(entity: String): String {

        return entity.trim().lowercase().split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { nominativeWord(it) }
    }

    private fun nominativeWord(value: String): String {

        if (value.length <= 3) return value

        return when {
            value.endsWith("ии") -> value.dropLast(1)                     // Индии → Индия
            value.endsWith("ия") -> value
            // Прилагательные: «южного» → «южный», «восточной» → «восточный».
            // «южного» → «южный»: отнимаем ровно окончание -ого/-его.
            value.endsWith("ого") -> value.dropLast(3) + "ый"
            value.endsWith("его") -> value.dropLast(3) + "ий"
            value.endsWith("ой") -> value.dropLast(2) + "ый"
            value.endsWith("ей") -> value.dropLast(2) + "ий"
            // Слова на -ие/-ия (население, значение, инфляция) не склоняем.
            value.endsWith("ие") || value.endsWith("ия") -> value
            // -ке/-ве/-зе/-пе… → -ка/-ва/-за/-па
            value.endsWith("ке") || value.endsWith("ве") || value.endsWith("зе") ||
                value.endsWith("пе") || value.endsWith("ге") || value.endsWith("се") ||
                value.endsWith("де") || value.endsWith("те") || value.endsWith("ме") ||
                value.endsWith("не") || value.endsWith("ле") || value.endsWith("ре") ||
                value.endsWith("ше") || value.endsWith("че") || value.endsWith("ще") ||
                value.endsWith("же") || value.endsWith("це") || value.endsWith("фе") ||
                value.endsWith("хе") -> value.dropLast(1) + "а"
            value.endsWith("е") -> value.dropLast(1) + "а"
            value.endsWith("ы") -> value.dropLast(1)                       // Кубы → Куба
            // «борща» → «борщ» (родительный от -щ/-ч/-ш/-ж): отнимаем «а».
            value.endsWith("ща") || value.endsWith("ча") ||
                value.endsWith("ша") || value.endsWith("жа") -> value.dropLast(1)
            value.endsWith("у") -> value.dropLast(1) + "а"
            value.endsWith("ом") -> value.dropLast(2)
            value.endsWith("ах") -> value.dropLast(2) + "а"
            // «судана» → «судан» (если слово кончается на -ана/-ина/-ова и т.п.
            // невозможно отличить от именительного «Пенза») — только длинные формы:
            value.endsWith("ана") || value.endsWith("ина") || value.endsWith("ова") ||
                value.endsWith("ева") -> value.dropLast(1)
            value.endsWith("я") -> value.dropLast(1) + "й"
            else -> value
        }
    }

    // Единицы в базе — в именительном: «миля», «килограмм».
    // Из фразы приходит падеж («миле», «килограмме») — правим окончание.
    fun normalizeUnit(entity: String): String {

        val first = entity.split(Regex("\\s+")).firstOrNull { it.isNotBlank() } ?: return entity

        return when {
            first.endsWith("миле") || first.endsWith("мили") -> "миля"
            first.endsWith("килограмме") || first.endsWith("килограмма") -> "килограмм"
            first.endsWith("километре") || first.endsWith("километра") -> "километр"
            first.endsWith("грамме") || first.endsWith("грамма") -> "грамм"
            first.endsWith("гектаре") || first.endsWith("гектара") -> "гектар"
            first.endsWith("тонне") || first.endsWith("тонны") -> "тонна"
            first.endsWith("футе") || first.endsWith("фута") -> "фут"
            first.endsWith("ярде") || first.endsWith("ярда") -> "ярд"
            first.endsWith("дюйме") || first.endsWith("дюйма") -> "дюйм"
            first.endsWith("сотке") || first.endsWith("сотки") -> "сотка"
            first.endsWith("центнере") || first.endsWith("центнера") -> "центнер"
            else -> first
        }
    }

    // Слова, которые никогда не бывают объектом поиска: «население города Пенза»
    // не должно искать стем «город» (он совпадал с «Город им. 6 Октября»).
    private val GENERIC = setOf(
        "город", "города", "городе", "городов", "городу", "города",
        "население", "населения", "населению", "жители", "жителей",
        "столица", "столицы", "площадь", "валюта", "страна", "страны",
        "регион", "региона", "штат", "штата", "провинция", "остров",
        "самый", "самая", "самое", "самые", "большой", "большая",
        "крупный", "крупная", "крупные", "маленький", "человек", "людей"
    )

    // Первые 5 букв НАЗНАЧЕНИЯ (не служебного слова); короче — целиком.
    fun stem(entity: String): String {

        val words = entity.split(Regex("\\s+")).filter { it.isNotBlank() }

        // Первое слово, которое не общее: «население города Пенза» → «пенза».
        val target = words.firstOrNull { it.lowercase(Locale("ru")) !in GENERIC }
            ?: return ""

        val clean = target.lowercase(Locale("ru"))

        return if (clean.length <= 5) clean else clean.take(5)
    }
}