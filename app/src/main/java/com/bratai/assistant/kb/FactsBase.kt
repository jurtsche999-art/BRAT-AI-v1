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

        const val ASSET_NAME = "страны_города.sqlite"

        // Версия базы: новая сборка с другим набором таблиц должна заменить старую
        // распакованную копию в files/knowledge.
        const val DB_VERSION = 3

        // База кладётся в files/knowledge при первом запуске и перезаписывается,
        // если версия сменилась или в файле нет таблицы facts.
        // Раньше проверялся только размер — старая база без facts (16,9 МБ)
        // навсегда оставалась в приложении, и ответы были «нет».
        fun ensureFile(context: Context): File {

            val dir = File(context.filesDir, "knowledge")
            val target = File(dir, ASSET_NAME)
            val versionFile = File(dir, "$ASSET_NAME.v")

            // Свежесть — по СОДЕРЖИМОСТИ: v65 записала «.v = 3» для старой базы
            // (70k без country), и версия вводила в заблуждение.
            val fresh = target.isFile && target.length() > 1_000_000 &&
                hasFactsTable(target) && hasCityCountries(target)

            if (fresh) return target

            dir.mkdirs()

            context.assets.open(ASSET_NAME).use { source ->
                target.outputStream().use { output -> source.copyTo(output, 256 * 1024) }
            }

            versionFile.writeText(DB_VERSION.toString())

            return target
        }

        // Есть ли в базе страны для городов: признак актуальной сборки
        // (в старой 70k записи kind='country' отсутствовали).
        private fun hasCityCountries(file: File): Boolean = try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
                .use { db ->
                    db.rawQuery(
                        "SELECT count(*) FROM facts WHERE kind = 'country' LIMIT 1",
                        null
                    ).use { c -> c.moveToFirst() && c.getInt(0) > 0 }
                }
        } catch (e: Exception) {
            false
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
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
                .also { database = it }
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

        val rows = lookup(parsed.stem, parsed.kind)

        val chosen = choose(rows, parsed.entity)

        val text = chosen?.let { KbFormatter.formatFact(it.name, it.kind, it.value) }

        val elapsed = System.currentTimeMillis() - startedAt
        onLog(
            "facts: stem=${parsed.stem} kind=${parsed.kind} за $elapsed мс → " +
                (text?.take(60) ?: "нет")
        )

        return text?.let { Answer.Found(it) } ?: Answer.NotFound
    }

    private fun lookup(stem: String, kind: String): List<FactRow> {

        val db = db() ?: return emptyList()

        return try {
            db.rawQuery(
                // Лимит намеренно большой: у «санта» 85 записей, и с LIMIT 20
                // Левенштейн выбирал из произвольной двадцатки. Усечение
                // отсекалось на нужном городе/стране.
                "SELECT name, kind, value FROM facts WHERE stem = ? AND kind = ? LIMIT 200",
                arrayOf(stem, kind)
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val value = cursor.getString(2) ?: continue
                        if (value.isBlank()) continue
                        add(FactRow(cursor.getString(0), cursor.getString(1), value))
                    }
                }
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