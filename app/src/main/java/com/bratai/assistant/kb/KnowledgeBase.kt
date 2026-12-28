package com.bratai.assistant.kb

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

// Локальная база «страны и города» (assets/страны_города.sqlite, 14,5 МБ).
// Один запрос — один ответ из данных; модель факты «из головы» не рассказывает.
class KnowledgeBase(
    private val context: Context,
    private val onLog: (String) -> Unit = {}
) {

    companion object {

        const val ASSET_NAME = "страны_города.sqlite"

        // Запросы, которые база понимает (их же выдаёт модель-парсер).
        val QUERIES = setOf(
            "столица", "население", "площадь", "валюта",
            "где_город", "страна_города", "города_страны"
        )

        // База распаковывается из assets при первом обращении: так APK остаётся
        // сжатым, а SQLite читает обычный файл.
        fun ensureFile(context: Context): File {

            val target = File(context.filesDir, ASSET_NAME)

            if (target.isFile && target.length() > 1_000_000) return target

            target.parentFile?.mkdirs()

            context.assets.open(ASSET_NAME).use { source ->
                target.outputStream().use { output ->
                    source.copyTo(output, 256 * 1024)
                }
            }

            return target
        }
    }

    private var database: SQLiteDatabase? = null

    private fun db(): SQLiteDatabase {

        database?.let { return it }

        val file = ensureFile(context)
        val opened = SQLiteDatabase.openDatabase(
            file.absolutePath, null, SQLiteDatabase.OPEN_READONLY
        )

        database = opened
        return opened
    }

    fun close() {
        runCatching { database?.close() }
        database = null
    }

    fun lookup(query: String, arg: String): Answer {

        val startedAt = System.currentTimeMillis()

        val name = arg.trim()
        if (name.isEmpty()) return Answer.NotFound

        val answer = try {
            when (query) {
                "столица" -> country(name)?.let { KbFormatter.capital(it) }
                "население" -> country(name)?.let { KbFormatter.population(it) }
                "площадь" -> country(name)?.let { KbFormatter.area(it) }
                "валюта" -> country(name)?.let { KbFormatter.currency(it) }
                "где_город", "страна_города" -> countryOfCity(name)
                "города_страны" -> citiesOfCountry(name)
                else -> null
            }
        } catch (e: Exception) {
            onLog("kb: ошибка (${e.message})")
            null
        }

        onLog("kb: запрос=$query arg=$name за ${System.currentTimeMillis() - startedAt} мс")

        return answer?.let { Answer.Found(it) } ?: Answer.NotFound
    }

    private fun countryOfCity(city: String): String? {

        // Самая населённая — так «Казань» не подменяется «Сиазанью».
        val (cityName, iso2) = db().rawQuery(
            "SELECT name, iso2 FROM cities WHERE lower(name) = lower(?) " +
                "ORDER BY population DESC LIMIT 1",
            arrayOf(city)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            cursor.getString(0) to cursor.getString(1)
        }

        if (iso2.isNullOrBlank()) return null

        val row = countryByIso(iso2) ?: return null

        return KbFormatter.cityCountry(cityName, row)
    }

    private fun citiesOfCountry(name: String): String? {

        val row = country(name) ?: countryByIso(name) ?: return null

        val iso2 = row.iso2 ?: return null

        val cities = db().rawQuery(
            "SELECT name FROM cities WHERE iso2 = ? AND population > 0 " +
                "ORDER BY population DESC LIMIT 5",
            arrayOf(iso2)
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

        return KbFormatter.countryCities(row.name, cities)
    }

    private fun country(name: String): CountryRow? =
        countryWhere("name = ?", name) ?: countryWhere("lower(name) = lower(?)", name)

    private fun countryByIso(iso2: String): CountryRow? =
        countryWhere("upper(iso2) = upper(?)", iso2.trim())

    private fun countryWhere(where: String, value: String): CountryRow? {

        val sql = "SELECT name, capital, population, area, currency, iso2 " +
            "FROM countries WHERE $where LIMIT 1"

        return db().rawQuery(sql, arrayOf(value)).use { cursor ->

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