package com.bratai.assistant.kb

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

// Ответ базы знаний: нашли — готовый текст для озвучки, иначе NotFound.
sealed class Answer {
    data class Found(val text: String) : Answer()
    object NotFound : Answer()
}

// Данные одной страны из SQLite.
data class CountryRow(
    val name: String,
    val capital: String?,
    val population: Long?,
    val area: Double?,
    val currency: String?,
    val iso2: String?
)

// Чистая сборка ответов: без Android, проверяется на JVM.
// Модель-парсер даёт запрос и аргумент в именительном падеже, тут — только текст.
object KbFormatter {

    // 267663435 → «267 миллионов», 1392730000 → «1,4 миллиарда».
    fun human(value: Long): String {

        val (divisor, unit) = when {
            value >= 1_000_000_000L -> 1_000_000_000.0 to "миллиарда"
            value >= 1_000_000L -> 1_000_000.0 to "миллионов"
            value >= 1_000L -> 1_000.0 to "тысяч"
            else -> 1.0 to ""
        }

        if (unit.isEmpty()) return value.toString()

        val scaled = value / divisor

        // Целые миллионы/миллиарды пишем без дробной части: «267 миллионов».
        val pattern = if (scaled >= 100 || scaled % 1.0 == 0.0) "#0" else "#0.#"

        val format = DecimalFormat(pattern, DecimalFormatSymbols(Locale("ru")))

        return "${format.format(scaled)} $unit"
    }

    // Название страны в родительном падеже: «Столица Индонезии», «Население Китая».
    // База хранит именительный, а фраза для озвучки требует падежа — это чистая
    // морфология по окончанию слова (без словаря склонений).
    fun genitive(name: String): String {

        val value = name.trim()
        if (value.isEmpty()) return value

        // Не русские имена (США, ОАЭ) не склоняем.
        if (value.any { it in "0123456789" }) return value

        return when {
            value.endsWith("ия") -> value.dropLast(1) + "и"          // Индонезия/Россия → -ии
            value.endsWith("а") -> value.dropLast(1) + "ы"           // Куба → Кубы
            value.endsWith("ь") -> value.dropLast(1) + "и"           // ...
            value.endsWith("й") -> value.dropLast(1) + "я"           // Китай → Китая
            value.endsWith("я") -> value.dropLast(1) + "и"
            value.endsWith("о") || value.endsWith("е") -> value
            value.endsWith("ы") -> value
            value.endsWith("у") || value.endsWith("ю") -> value      // Перу, Чили
            else -> value + "а"                                       // Казахстан → Казахстана
        }
    }

    fun capital(row: CountryRow): String? {

        val capital = row.capital?.takeIf { it.isNotBlank() } ?: return null
        val population = row.population?.let { " Население ${human(it)}." } ?: ""

        return "Столица ${genitive(row.name)} — $capital.$population"
    }

    fun population(row: CountryRow): String? {

        val population = row.population ?: return null

        return "Население ${genitive(row.name)} — ${human(population)}."
    }

    fun area(row: CountryRow): String? {

        val area = row.area ?: return null

        return "Площадь ${genitive(row.name)} — ${human(area.toLong())} квадратных километров."
    }

    fun currency(row: CountryRow): String? {

        val currency = row.currency?.takeIf { it.isNotBlank() } ?: return null

        return "Валюта ${genitive(row.name)} — $currency."
    }

    fun cityCountry(cityName: String, country: CountryRow): String =
        "$cityName находится в ${genitive(country.name)}. Столица — ${country.capital ?: "—"}."

    fun countryCities(countryName: String, cities: List<String>): String? {

        if (cities.isEmpty()) return null

        return "В $countryName: ${cities.joinToString(", ")}."
    }
}