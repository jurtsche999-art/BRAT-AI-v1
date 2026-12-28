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
// Форма ответа выбирается по признакам вопроса (QueryTokens.flags).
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

        // Для озвучки хватает целого: «10 миллионов», «1,4 миллиарда»,
        // «0,7 миллиарда» — дробь только если она < 10 и не ноль.
        val pattern = if (scaled >= 10 || scaled % 1.0 == 0.0) "#0" else "#0.#"


        val format = DecimalFormat(pattern, DecimalFormatSymbols(Locale("ru")))

        return "${format.format(scaled)} $unit"
    }

    // Название в родительном падеже: «Столица Индонезии», «Население Китая».
    fun genitive(name: String): String {

        val value = name.trim()
        if (value.isEmpty()) return value
        if (value.any { it in "0123456789" }) return value

        return when {
            value.endsWith("ия") -> value.dropLast(1) + "и"       // Индонезия → Индонезии
            value.endsWith("а") -> value.dropLast(1) + "ы"        // Куба → Кубы
            value.endsWith("ь") -> value.dropLast(1) + "и"
            value.endsWith("й") -> value.dropLast(1) + "я"        // Китай → Китая
            value.endsWith("я") -> value.dropLast(1) + "и"
            value.endsWith("о") || value.endsWith("е") -> value
            value.endsWith("ы") -> value
            value.endsWith("у") || value.endsWith("ю") -> value
            else -> value + "а"                                    // Казахстан → Казахстана
        }
    }

    // Ответ про страну по признакам вопроса. Без признака — сводка.
    fun describe(row: CountryRow, flags: Set<String>): String? {

        if (QueryTokens.FLAG_CAPITAL in flags) {
            val capital = row.capital?.takeIf { it.isNotBlank() } ?: return null
            val population = row.population?.let { " Население ${human(it)}." } ?: ""
            return "Столица ${genitive(row.name)} — $capital.$population"
        }

        if (QueryTokens.FLAG_POPULATION in flags) {
            val population = row.population ?: return null
            return "Население ${genitive(row.name)} — ${human(population)}."
        }

        if (QueryTokens.FLAG_AREA in flags) {
            val area = row.area ?: return null
            return "Площадь ${genitive(row.name)} — ${human(area.toLong())} квадратных километров."
        }

        if (QueryTokens.FLAG_CURRENCY in flags) {
            val currency = row.currency?.takeIf { it.isNotBlank() } ?: return null
            return "Валюта ${genitive(row.name)} — $currency."
        }

        // Без признака — сводка по стране (в т.ч. для «где находится Казань».
        val capital = row.capital?.takeIf { it.isNotBlank() }
        val population = row.population?.let { " Население ${human(it)}." }

        if (capital == null && population == null) return null

        return buildString {
            append(row.name)
            if (capital != null) append(" — столица $capital")
            append(".")
            population?.let { append(it) }
        }
    }

    // Ответ про город: просят «где» — страна; иначе краткие сведения.
    fun describeCity(
        city: String,
        country: CountryRow?,
        population: Long?,
        flags: Set<String>
    ): String? {

        val where = QueryTokens.FLAG_WHERE in flags || flags.isEmpty()

        if (country != null && (where || QueryTokens.FLAG_CAPITAL in flags)) {
            return "$city находится в ${genitive(country.name)}. Столица — ${country.capital ?: "—"}."
        }

        if (QueryTokens.FLAG_POPULATION in flags) {
            if (population == null) return null
            return "Население $city — ${human(population)}."
        }

        if (country != null) {
            return "$city находится в ${genitive(country.name)}."
        }

        return city
    }

    fun countryCities(countryName: String, cities: List<String>): String? {

        if (cities.isEmpty()) return null

        return "В $countryName: ${cities.joinToString(", ")}."
    }
}