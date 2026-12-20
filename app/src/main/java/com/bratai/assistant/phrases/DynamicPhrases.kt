package com.bratai.assistant.phrases

import java.util.Locale
import kotlin.random.Random

// Динамический слой банка реплик: триггер → варианты с подстановками
// ({time}, {date}, {battery}, {facts}). Если данных для подстановки нет —
// реплика не считается найденной, фраза идёт дальше.
object DynamicPhrases {

    private val random = Random(System.currentTimeMillis())

    data class DynamicEntry(
        val triggers: List<String>,
        val answers: List<String>
    )

    val entries: List<DynamicEntry> = listOf(
        DynamicEntry(
            triggers = listOf(
                "который час", "сколько время", "сколько времени",
                "какое время", "час сколько", "который щас час"
            ),
            answers = listOf(
                "Сейчас {time}.",
                "{time} на часах.",
                "По времени телефона — {time}."
            )
        ),
        DynamicEntry(
            triggers = listOf(
                "какое сегодня число", "какой день недели",
                "какой сегодня день", "какое число"
            ),
            answers = listOf(
                "Сегодня {date}.",
                "{date} по календарю.",
                "Судя по календарю, {date}."
            )
        ),
        DynamicEntry(
            triggers = listOf(
                "зарядка", "сколько зарядки", "сколько заряда",
                "сколько батареи", "сколько процентов", "телефон садится"
            ),
            answers = listOf(
                "Заряд {battery}%.",
                "{battery}%. Не критично, но следи.",
                "Батарея на {battery}%."
            )
        ),
        DynamicEntry(
            triggers = listOf(
                "что у тебя с памятью", "сколько ты помнишь",
                "сколько фактов ты помнишь"
            ),
            answers = listOf(
                "Помню {facts}; посмотреть можно на экране Память.",
                "Всего {facts}. Удалить что-нибудь?",
                "В памяти {facts}, всё на телефоне."
            )
        )
    )

    // null — не нашлось (или данные для подстановки недоступны).
    fun respond(
        phrase: String,
        slots: Map<String, String>
    ): String? {

        val key = PhraseBank.normalize(phrase)

        if (key.isEmpty()) {
            return null
        }

        entries.forEach { entry ->

            entry.triggers.forEach { trigger ->

                if (PhraseBank.normalize(trigger) == key) {

                    val usable = entry.answers.filter { answer ->
                        placeholders(answer).all { slots.containsKey(it) && !slots[it].isNullOrBlank() }
                    }

                    if (usable.isEmpty()) {
                        return null
                    }

                    val chosen = usable[random.nextInt(usable.size)]

                    var result = chosen

                    placeholders(chosen).forEach { slot ->
                        result = result.replace("{$slot}", slots[slot] ?: "")
                    }

                    return result
                }
            }
        }

        return null
    }

    private fun placeholders(answer: String): List<String> {

        return Regex("\\{([a-z]+)\\}").findAll(answer)
            .map { it.groupValues[1] }
            .toList()
    }

    // Готовые значения слотов.
    fun slotTime(time: String): Pair<String, String> = "time" to time

    fun slotDate(date: String): Pair<String, String> = "date" to date

    fun slotBattery(percent: Int): Pair<String, String> = "battery" to percent.toString()

    fun slotFacts(count: Int): Pair<String, String> = "facts" to TileFormatterLike.facts(count)

    // Русские формы слов для счётчика фактов (дубль из ui без зависимости).
    object TileFormatterLike {
        fun facts(n: Int): String {

            val mod100 = n % 100
            val mod10 = n % 10

            val word = when {
                mod100 in 11..14 -> "фактов"
                mod10 == 1 -> "факт"
                mod10 in 2..4 -> "факта"
                else -> "фактов"
            }

            return "$n $word"
        }
    }

    fun ruLocale(): Locale = Locale("ru", "RU")
}
