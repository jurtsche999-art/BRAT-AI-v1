package com.bratai.assistant.kb

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

// База фактов (таблица facts: name, stem, kind, value, aliases).
// Поиск: stem + kind (1 мс); при нескольких кандидатах выбирает Левенштейн
// между фразой пользователя и названием — так «Экваториальная Гвинея» не
// склеивается с «Гвинея».
class FactsBase(
    private val context: Context,
    private val onLog: (String) -> Unit = {}
) {

    companion object {

        const val ASSET_NAME = "facts.sqlite"

        // Версия базы: номер растёт при каждом обновлении базы в assets.
        // 4 = база 30.12.26 (144 897 фактов, новые kind).
        const val DB_VERSION = 4

        // Сколько фактов должно быть в актуальной базе. Это надёжный признак:
        // старая копия с тем же country, но меньшим числом строк, не пройдёт.
        const val EXPECTED_FACTS = 144_897

        // Порог «крупного города» для ответа «какие города в …».
        const val MIN_CITY_POPULATION = 300_000

        // База кладётся в files/knowledge при первом запуске и перезаписывается,
        // если версия сменилась или в файле нет таблицы facts.
        // Раньше проверялся только размер — старая база без facts (16,9 МБ)
        // навсегда оставалась в приложении, и ответы были «нет».
        fun ensureFile(context: Context): File {

            val dir = File(context.filesDir, "knowledge")
            val target = File(dir, ASSET_NAME)
            val versionFile = File(dir, "$ASSET_NAME.v")

            // Свежесть — по СОДЕРЖИМОСТИ и числу строк: файл версии мог врать
            // (v65 записала «.v = 3» для старой базы), а «country» есть и в v70.
            val fresh = target.isFile && target.length() > 1_000_000 &&
                hasFactsTable(target) && factsCount(target) >= EXPECTED_FACTS

            if (fresh) return target

            dir.mkdirs()

            context.assets.open(ASSET_NAME).use { source ->
                target.outputStream().use { output -> source.copyTo(output, 256 * 1024) }
            }

            versionFile.writeText(DB_VERSION.toString())

            return target
        }

        // Сколько фактов в файле базы; -1 — открыть не удалось.
        private fun factsCount(file: File): Int = try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
                .use { db ->
                    db.rawQuery("SELECT count(*) FROM facts", null).use { c ->
                        if (c.moveToFirst()) c.getInt(0) else -1
                    }
                }
        } catch (e: Exception) {
            -1
        }

        // Есть ли в файле таблица facts (старая база FTS её не имеет).
        private fun hasFactsTable(file: File): Boolean = try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
                .use { db ->
                    db.rawQuery(
                        "SELECT count(*) FROM sqlite_master WHERE type='table' AND name='facts'",
                        null
                    ).use { c -> c.moveToFirst() && c.getInt(0) > 0 }
                }
        } catch (e: Exception) {
            false
        }
    }

    data class FactRow(val name: String, val kind: String, val value: String)

    private var database: SQLiteDatabase? = null

    // База не открылась — NotFound, приложение не падает.
    // @Synchronized: два вопроса подряд могут прийти из разных потоков.
    @Synchronized
    private fun db(): SQLiteDatabase? {

        database?.let { return it }

        return try {
            val file = ensureFile(context)
            val opened = SQLiteDatabase.openDatabase(
                file.absolutePath, null, SQLiteDatabase.OPEN_READONLY
            )

            val total = runCatching {
                opened.rawQuery("SELECT count(*) FROM facts", null).use { c ->
                    if (c.moveToFirst()) c.getInt(0) else -1
                }
            }.getOrDefault(-1)

            onLog("facts: база=${file.absolutePath} rows=$total ${file.length()} байт")

            opened.also { database = it }
        } catch (e: Exception) {
            onLog("facts: база не открылась (${e.message})")
            null
        }
    }

    @Synchronized
    fun close() {
        runCatching { database?.close() }
        database = null
    }

    // Главный вход: разобранная фраза → готовый ответ или NotFound.
    fun answer(parsed: QueryParser.Parsed): Answer {

        val startedAt = System.currentTimeMillis()

        // «что такое борщ» и «что такое инфляция» разбираются одинаково (term),
        // поэтому для общих вопросов проверяем оба вида: сначала рецепт, потом термин.
        val stem = parsed.stemForKind

        // «какие города в Кубе» — отдельный запрос: факты country с value=Куба.
        if (parsed.kind == "cities") {
            val text = citiesOfCountry(stem)
            onLog("facts: города stem=$stem за ${System.currentTimeMillis() - startedAt} мс → ${text?.take(50) ?: "нет"}")
            return text?.let { Answer.Found(it) } ?: Answer.NotFound
        }

        // Рецепты живут отдельными kind (recipe_name/recipe_ingredients/…),
        // поэтому собираем их сведения вместе и отвечаем одной фразой.
        if (parsed.kind.startsWith("recipe")) {
            val text = recipeAnswer(stem, parsed.kind)
            onLog(
                "recipe: $stem за ${System.currentTimeMillis() - startedAt} мс → " +
                    (text?.take(60) ?: "нет")
            )
            return text?.let { Answer.Found(it) } ?: Answer.NotFound
        }

        val rows = when (parsed.kind) {
            "term" -> lookup(stem, "recipe_name").ifEmpty { lookup(stem, "term") }
            "definition" -> lookup(stem, "definition")
                .ifEmpty { lookup(stem, "term") }
                .ifEmpty { lookup(stem, "recipe_name") }
            else -> lookup(stem, parsed.kind)
        }

        val chosen = choose(rows, parsed.entity)

        val text = chosen?.let { KbFormatter.formatFact(it.name, it.kind, it.value) }

        val elapsed = System.currentTimeMillis() - startedAt
        onLog(
            "facts: stem=${parsed.stem} kind=${parsed.kind} за $elapsed мс → " +
                (text?.take(60) ?: "нет")
        )

        return text?.let { Answer.Found(it) } ?: Answer.NotFound
    }

    // Рецепт: имя, ингредиенты, время. Голосом — только состав (≤120 символов),
    // полный текст шагов остаётся на экране.
    // Стем в базе иногда с хвостовым пробелом («борщ ») — тогда точное сравнение
    // по стему даёт rows=0, хотя рецепты есть. Ищем ещё и по имени (LIKE).
    private fun recipeByName(stem: String): FactRow? {

        val db = db() ?: return null
        val clean = stem.trim().lowercase()
        if (clean.length < 3) return null

        val sql = "SELECT name, kind, value FROM facts WHERE kind = ? AND lower(name) LIKE ? LIMIT 1"

        return try {
            db.rawQuery(sql, arrayOf("recipe_name", "%$clean%")).use { cursor ->
                if (!cursor.moveToNext()) return null
                val row = FactRow(cursor.getString(0), cursor.getString(1), cursor.getString(2) ?: "")
                onLog("facts: рецепт по имени «${row.name}» (стем в базе не совпал)")
                row
            }
        } catch (e: Exception) {
            onLog("facts: рецепт по имени не удался (${e.message})")
            null
        }
    }

    private fun recipeAnswer(stem: String, kind: String): String? {

        fun take(k: String): String? = lookup(stem, k).firstOrNull()?.value?.trim()
            ?.takeIf { it.isNotEmpty() && it != "рецепт" }

        val name = take("recipe_name")
            ?: recipeByName(stem)?.let { it.value.trim() }?.takeIf { it.isNotEmpty() }

        // Рецепт есть, а ингредиентов не сохранили — честно говорим об этом,
        // модель не спрашиваем (задание 02.01.27).
        if (name == null) return null
        val category = take("recipe_category")
        val ingredients = take("recipe_ingredients")
        val time = take("recipe_time")
        val description = take("recipe_description")

        onLog(
            "recipe: $name ингредиенты=${ingredients?.split(';')?.size ?: 0} " +
                "время=${time ?: "нет"}"
        )

        return when (kind) {
            "recipe_time" -> if (time != null) "$name — время готовки: $time." else
                "$name — время не указано."
            "recipe_ingredients" -> {
                if (ingredients == null) {
                    // Рецепт есть, состава нет: говорим прямо и не зовём модель —
                    // пусть не сочиняет «примерно так» (задание 02.01.27).
                    onLog("recipe: у «$name» нет ингредиентов — модели не спрашиваем")
                    "Рецепт «$name» есть, но ингредиенты не сохранены."
                } else {
                    val head = if (category != null) "$name — ${category.lowercase()}." else "$name."
                    "$head Нужно: $ingredients."
                }
            }
            else -> {
                // Общий вопрос о блюде: описание + состав.
                val head = description ?: if (category != null) "$name — ${category.lowercase()}." else "$name."
                if (ingredients != null) "$head Нужно: $ingredients." else head
            }
        }
    }

    // Города страны — только крупные (от 300 000 жителей): перечислять
    // 140 посёлков языком бессмысленно. Работает для ЛЮБОЙ страны: страна
    // берётся из фактов (kind=country), население — из таблицы cities.
    private fun citiesOfCountry(stem: String): String? {

        val db = db() ?: return null

        // Название страны по стему: любая запись, где value — страна.
        val country = try {
            db.rawQuery(
                "SELECT value FROM facts WHERE stem = ? AND kind = 'country' LIMIT 1",
                arrayOf(stem)
            ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) {
            onLog("facts: страна по стему не найдена (${e.message})")
            null
        } ?: return null

        // Привязка по стране (iso2), а не только по имени: иначе в Бразилии
        // появлялся чилийский «Сантьяго» с населением 4,8 млн.
        val sql = """
            SELECT c.name, MAX(c.population) AS pop
            FROM cities c
            JOIN countries co ON co.iso2 = c.iso2
            WHERE co.name = ? AND c.population >= ?
            GROUP BY c.name
            ORDER BY pop DESC
            LIMIT 8
        """.trimIndent()

        val cities = try {
            db.rawQuery(sql, arrayOf(country, MIN_CITY_POPULATION.toString())).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0)) }
            }
        } catch (e: Exception) {
            onLog("facts: города не выбрались (${e.message})")
            emptyList()
        }

        if (cities.isEmpty()) return null

        return KbFormatter.countryCities(country, cities)
    }

    private fun lookup(stem: String, kind: String): List<FactRow> {

        val db = db() ?: return emptyList()

        val sql = "SELECT name, kind, value FROM facts WHERE stem = ? AND kind = ? LIMIT 200"

        return try {
            db.rawQuery(sql, arrayOf(stem, kind)).use { cursor ->
                val rows = buildList {
                    while (cursor.moveToNext()) {
                        val value = cursor.getString(2) ?: continue
                        if (value.isBlank()) continue
                        add(FactRow(cursor.getString(0), cursor.getString(1), value))
                    }
                }

                onLog("facts: SQL=$sql params=($stem,$kind) rows=${rows.size}")

                rows
            }
        } catch (e: Exception) {
            onLog("facts: запрос не удался (${e.message})")
            emptyList()
        }
    }

    // Несколько кандидатов (Москва, Гвинея, Гвинея-Бисау): ближайшее название.
    private fun choose(rows: List<FactRow>, entity: String): FactRow? {

        if (rows.isEmpty()) return null
        if (rows.size == 1) return rows.first()

        val phrase = entity.trim().lowercase()

        // Одинаковые названия (Москва в России и в США): обе дистанции 0 —
        // порядок задаёт база, и первая строка это город («Москва | Россия»).
        // Поэтому при равенстве остаётся первая: minByOrNull стабилен.
        return rows.minByOrNull { row ->
            Levenshtein.distance(phrase, row.name.lowercase())
        }
    }

    // Коллизии: минимальная дистанция по названию («экваториальная гвинея» → 0).
    private fun levenshtein(a: String, b: String): Int = Levenshtein.distance(a, b)
}

// Расстояние Левенштейна: сколько правок нужно, чтобы сделать строки равными.
object Levenshtein {

    fun distance(left: String, right: String): Int {

        val a = left.trim().lowercase()
        val b = right.trim().lowercase()

        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)

        for (i in 1..a.length) {

            current[0] = i

            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost
                )
            }

            val swap = previous
            previous = current
            current = swap
        }

        return previous[b.length]
    }
}