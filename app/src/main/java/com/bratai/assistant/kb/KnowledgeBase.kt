package com.bratai.assistant.kb

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

// База «страны и города» на SQLite FTS5 (assets/страны_города.sqlite).
//
// Разбор фразы — чистый Kotlin (QueryTokens, ~2 мс), поиск — FTS5 (~5–15 мс).
// Модель в этом конвейере не участвует: факты берутся только из данных.
class KnowledgeBase(
    private val context: Context,
    private val onLog: (String) -> Unit = {}
) {

    companion object {

        const val ASSET_NAME = "страны_города.sqlite"

        // Распаковка из assets при первом обращении: SQLite читает обычный файл,
        // а в APK база лежит несжатой (noCompress += "sqlite").
        fun ensureFile(context: Context): File {

            val target = File(context.filesDir, ASSET_NAME)

            if (target.isFile && target.length() > 1_000_000) return target

            target.parentFile?.mkdirs()

            context.assets.open(ASSET_NAME).use { source ->
                target.outputStream().use { output -> source.copyTo(output, 256 * 1024) }
            }

            return target
        }
    }

    private var database: SQLiteDatabase? = null

    private fun db(): SQLiteDatabase {

        database?.let { return it }

        val file = ensureFile(context)

        return SQLiteDatabase.openDatabase(
            file.absolutePath, null, SQLiteDatabase.OPEN_READONLY
        ).also { database = it }
    }

    fun close() {
        runCatching { database?.close() }
        database = null
    }

    // Главный вход: фраза человека → готовый ответ из данных или NotFound.
    fun answer(phrase: String): Answer {

        val startedAt = System.currentTimeMillis()

        val match = QueryTokens.toMatch(phrase)
        val flags = QueryTokens.flags(phrase)

        val result = try {
            if (match == null) null else search(match, flags)
        } catch (e: Exception) {
            onLog("kb: ошибка (${e.message})")
            null
        }

        val elapsed = System.currentTimeMillis() - startedAt
        onLog("kb: fts ${match ?: "—"} за $elapsed мс → ${result?.take(60) ?: "нет"}")

        return result?.let { Answer.Found(it) } ?: Answer.NotFound
    }

    // FTS по странам → FTS по городам → LIKE по alt_names.
    private fun search(match: String, flags: Set<String>): String? {

        countryByFts(match, flags)?.let { return it }

        cityByFts(match, flags)?.let { return it }

        return null
    }

    // --- страны ---

    private fun countryByFts(match: String, flags: Set<String>): String? {

        val sql = """
            SELECT c.name, c.capital, c.population, c.area, c.currency, c.iso2
            FROM fts_countries f JOIN countries c ON c.rowid = f.rowid
            WHERE fts_countries MATCH ?
            ORDER BY bm25(fts_countries, 10.0, 3.0, 1.0)
            LIMIT 1
        """.trimIndent()

        val row = db().rawQuery(sql, arrayOf(match)).use { cursor ->
            if (!cursor.moveToFirst()) return null
            CountryRow(
                name = cursor.getString(0),
                capital = cursor.getString(1),
                population = if (cursor.isNull(2)) null else cursor.getLong(2),
                area = if (cursor.isNull(3)) null else cursor.getDouble(3),
                currency = cursor.getString(4),
                iso2 = cursor.getString(5)
            )
        }

        return KbFormatter.describe(row, flags)
    }

    // --- города ---

    private fun cityByFts(match: String, flags: Set<String>): String? {

        // Города сортируем не только по bm25: «Казань» (1,2 млн) должна быть
        // выше «Казанлыка» (47 тыс.) — при равной релевантности решает население.
        val sql = """
            SELECT c.name, c.iso2, c.population
            FROM fts_cities f JOIN cities c ON c.rowid = f.rowid
            WHERE fts_cities MATCH ?
            ORDER BY bm25(fts_cities, 10.0, 5.0), c.population DESC
            LIMIT 1
        """.trimIndent()

        val city = db().rawQuery(sql, arrayOf(match)).use { cursor ->
            if (!cursor.moveToFirst()) return null
            Triple(
                cursor.getString(0),
                cursor.getString(1),
                if (cursor.isNull(2)) null else cursor.getLong(2)
            )
        }

        val (name, iso2, population) = city

        val country = iso2?.takeIf { it.isNotBlank() }?.let { countryByIso(it) }

        return KbFormatter.describeCity(name, country, population, flags)
    }

    private fun countryByIso(iso2: String): CountryRow? {

        val sql = "SELECT name, capital, population, area, currency, iso2 " +
            "FROM countries WHERE upper(iso2) = upper(?) LIMIT 1"

        return db().rawQuery(sql, arrayOf(iso2.trim())).use { cursor ->
            if (!cursor.moveToFirst()) return null
            CountryRow(
                name = cursor.getString(0),
                capital = cursor.getString(1),
                population = if (cursor.isNull(2)) null else cursor.getLong(2),
                area = if (cursor.isNull(3)) null else cursor.getDouble(3),
                currency = cursor.getString(4),
                iso2 = cursor.getString(5)
            )
        }
    }
}