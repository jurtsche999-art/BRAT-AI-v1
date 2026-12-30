package com.bratai.assistant.kb

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

// Ответ базы: нашли — готовый текст для озвучки, иначе NotFound.
sealed class Answer {
    data class Found(val text: String) : Answer()
    object NotFound : Answer()
}

// Сборка ответа из значения базы — без модели и без Android.
object KbFormatter {

    // 10381222 → «около 10 миллионов», 17098242 → «17,1 миллиона».
    fun humanNumber(raw: String): String {

        val value = raw.trim().toDoubleOrNull() ?: return raw.trim()

        val (divisor, forms) = when {
            value >= 1_000_000_000 -> 1_000_000_000.0 to Triple("миллиард", "миллиарда", "миллиардов")
            value >= 1_000_000 -> 1_000_000.0 to Triple("миллион", "миллиона", "миллионов")
            value >= 1_000 -> 1_000.0 to Triple("тысяча", "тысячи", "тысяч")
            else -> return raw.trim()
        }

        val scaled = value / divisor

        // Крупные числа озвучиваем целыми: «около 10 миллионов», а не «10,4».
        val rounded = if (scaled >= 10) Math.round(scaled).toDouble() else scaled

        // DecimalFormat: '%' — умножитель на 100, поэтому экранируем как '%'.
        val pattern = if (scaled >= 10 || scaled % 1.0 == 0.0) "#0" else "#0.#"

        val format = DecimalFormat(pattern, DecimalFormatSymbols(Locale("ru"))).apply {
            // Без этого франк/рубль и проценты не нужны — но и «10» не станет «0,1».
            multiplier = 1
        }

        return "${format.format(rounded).replace('.', ',')} ${plural(rounded, forms)}"
    }

    // Согласование числительного: «10 миллионов», «1,4 миллиарда», «2 миллиона».
    private fun plural(scaled: Double, forms: Triple<String, String, String>): String {

        val whole = scaled.toLong()
        val lastTwo = whole % 100
        val last = whole % 10

        // Дробные («1,4») — форма родительного единственного: «1,4 миллиарда».
        if (scaled % 1.0 != 0.0) return forms.second

        return when {
            lastTwo in 11L..14L -> forms.third
            last == 1L -> forms.first
            last in 2L..4L -> forms.second
            else -> forms.third
        }
    }

    // Название в родительном падеже: «Столица Индонезии», «Население Китая».
    fun genitive(name: String): String {

        val value = name.trim()
        if (value.isEmpty()) return value
        if (value.any { it in "0123456789" }) return value

        return when {
            value.endsWith("ия") -> value.dropLast(1) + "и"
            // «Мексика» → «Мексики», но «Куба» → «Кубы»: после -к всегда -и.
            value.endsWith("ка") -> value.dropLast(1) + "и"
            value.endsWith("га") -> value.dropLast(1) + "и"
            value.endsWith("ха") -> value.dropLast(1) + "и"
            value.endsWith("жа") -> value.dropLast(1) + "и"
            value.endsWith("ша") -> value.dropLast(1) + "и"
            value.endsWith("ча") -> value.dropLast(1) + "и"
            value.endsWith("ща") -> value.dropLast(1) + "и"
            value.endsWith("а") -> value.dropLast(1) + "ы"
            value.endsWith("ь") -> value.dropLast(1) + "и"
            value.endsWith("й") -> value.dropLast(1) + "я"
            value.endsWith("я") -> value.dropLast(1) + "и"
            value.endsWith("о") || value.endsWith("е") || value.endsWith("ы") -> value
            value.endsWith("у") || value.endsWith("ю") -> value
            else -> value + "а"
        }
    }

    // Ответ по kind: форма выбирается по типу факта.
    fun formatFact(name: String, kind: String, value: String): String? {

        val clean = value.trim()
        if (clean.isEmpty()) return null

        return when (kind) {

            "capital" -> "Столица ${genitive(name)} — $clean."

            "currency" -> "Валюта ${genitive(name)} — $clean."

            "population" -> "Население ${genitive(name)} — ${humanNumber(clean)}."

            "area" -> "Площадь ${genitive(name)} — ${humanNumber(clean)} квадратных километров."

            "location" -> "$name находится в регионе $clean."

            // Город→страна и страна→город.
            "country" -> "$name находится в $clean."

            "regional" -> "$name находится в $clean."

            // Новые типы (база 30.12.26).
            "emergency" -> clean

            "recipe" -> "«$name» — блюдо, рецепт есть в базе."

            "term" -> clean

            "planet" -> "$name — $clean."

            "unit" -> "В $name — $clean."

            "neighbours" -> "Соседи ${genitive(name)}: $clean."

            "languages" -> "Языки ${genitive(name)}: $clean."

            "continent" -> "$name находится на континенте $clean."

            "state" -> "$name — штат/провинция ($clean)."

            "region" -> "$name — регион ($clean)."

            "region_info" -> "$name — $clean."

            "timezone" -> "$name — часовой пояс $clean."

            else -> clean
        }
    }

    // «Крупные города Кубы: Гавана, Сантьяго-де-Куба, …»
    fun countryCities(country: String, cities: List<String>): String? {

        if (cities.isEmpty()) return null

        return "Крупные города ${genitive(country)}: ${cities.joinToString(", ")}."
    }
}
