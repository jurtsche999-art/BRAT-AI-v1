package com.bratai.assistant.phrases

import java.util.Locale
import kotlin.random.Random

// Подбор реплики из банка: точное совпадение нормализованной фразы,
// затем триггер, содержащийся в фразе («а что ты умеешь» → «что ты умеешь»).
// Ответ — случайный из вариантов записи.
object PhraseBank {

    private val random = Random(System.currentTimeMillis())

    private val triggerCache: Map<String, List<String>> by lazy {
        buildMap {
            PhrasesBank.entries.forEach { entry ->
                entry.triggers.forEach { trigger ->
                    val key = normalize(trigger)
                    if (key.isNotEmpty() && !containsKey(key)) {
                        put(key, entry.answers)
                    }
                }
            }
        }
    }

    fun normalize(phrase: String): String {

        var text = phrase
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("^брат[,.\\s]+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[^а-яёa-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        // Инфинитив → императив: «открыть ютуб» == «открой ютуб».
        val verbFixes = listOf(
            "открыть" to "открой",
            "запустить" to "запусти",
            "включить" to "включи",
            "выключить" to "выключи",
            "поставить" to "поставь",
            "показать" to "покажи",
            "перезапустить" to "перезапусти"
        )

        verbFixes.forEach { (infinitive, imperative) ->
            text = text.replaceFirst(
                Regex("^$infinitive(?=\\s|$)"),
                imperative
            )
        }

        return text
    }

    // null — фразы нет в банке (идёт дальше в обычный разбор).
    fun respond(phrase: String): String? {

        val key = normalize(phrase)

        if (key.isEmpty()) {
            return null
        }

        fun pick(variants: List<String>): String? {

            if (variants.isEmpty()) {
                return null
            }

            return variants[random.nextInt(variants.size)]
        }

        // 1. Точное совпадение.
        triggerCache[key]?.let { variants ->
            return pick(variants)
        }

        // 2. Триггер содержится в фразе: «а что ты умеешь» → «что ты умеешь».
        for ((trigger, variants) in triggerCache) {

            if (trigger.length >= 4 && key.contains(trigger)) {
                return pick(variants)
            }
        }

        return null
    }

    fun size(): Int {
        return PhrasesBank.entries.size
    }
}