package com.bratai.assistant.text

// Лёгкий стеммер русского языка по мотивам Snowball Russian:
// срезает окончания глаголов, существительных и прилагательных.
// Без словарей и зависимостей. Для нашего словаря команд этого
// достаточно; к начальной форме слова приводим с минимальной длиной
// основы, чтобы короткие слова не схлопывались.
object Stemmer {

    private val perfectiveGerund = listOf(
        "вшись", "ившись", "ывшись", "вши", "ивши", "ывши", "в", "ив", "ыв"
    )

    private val reflexive = listOf("ся", "сь")

    private val adjectives = listOf(
        "ее", "ие", "ые", "ое", "ими", "ыми", "ей", "ий", "ый", "ой",
        "ем", "им", "ым", "ом", "его", "ого", "ему", "ому", "их", "ых",
        "ую", "юю", "ая", "яя"
    )

    private val verbs = listOf(
        "илась", "ылась", "енена", "ейте", "уйте", "итесь", "ила", "ыла",
        "ена", "ейте", "уйте", "ите", "или", "ыли", "ей", "уй", "ил",
        "ыл", "им", "ым", "ен", "ило", "ыло", "ено", "ят", "ует", "уют",
        "ит", "ыт", "ены", "ить", "ыть", "ишь", "ую", "ю", "ла", "на",
        "ете", "йте", "ли", "й", "л", "ем", "н", "ло", "но", "ет",
        "ны", "ть", "ешь", "нно"
    )

    private val nouns = listOf(
        "иями", "ями", "иями", "ов", "ев", "ие", "ье", "еи", "ии", "ией",
        "ей", "ой", "ий", "й", "иям", "ям", "ием", "ам", "ом", "о", "у",
        "ах", "иях", "ях", "ы", "ь", "ию", "ью", "ю", "ия", "ья", "я",
        "а", "е", "и"
    )

    private val derivational = listOf("ост", "ость")

    private val adjectivesSorted = adjectives.sortedByDescending { it.length }
    private val verbsSorted = verbs.sortedByDescending { it.length }
    private val nounsSorted = nouns.sortedByDescending { it.length }
    private val gerundsSorted = perfectiveGerund.sortedByDescending { it.length }

    fun stem(wordRaw: String): String {

        var w = wordRaw.lowercase().replace('ё', 'е')

        if (w.length <= 3) {
            return w
        }

        // 1. Деепричастия совершенного вида.
        for (suffix in gerundsSorted) {
            if (w.endsWith(suffix) && w.length - suffix.length >= 3) {
                w = w.dropLast(suffix.length)
                break
            }
        }

        // 2. Два прохода: возвратный суффикс, потом прилагательное/
        //    глагол/существительное.
        repeat(2) {

            for (suffix in reflexive) {
                if (w.endsWith(suffix) && w.length - 2 >= 3) {
                    w = w.dropLast(2)
                    break
                }
            }

            var matched = false

            for (suffix in adjectivesSorted) {
                if (w.endsWith(suffix) && w.length - suffix.length >= 3) {
                    w = w.dropLast(suffix.length)
                    matched = true
                    break
                }
            }

            if (!matched) {
                for (suffix in verbsSorted) {
                    if (w.endsWith(suffix) && w.length - suffix.length >= 3) {
                        w = w.dropLast(suffix.length)
                        matched = true
                        break
                    }
                }
            }

            if (!matched) {
                for (suffix in nounsSorted) {
                    if (w.endsWith(suffix) && w.length - suffix.length >= 3) {
                        w = w.dropLast(suffix.length)
                        matched = true
                        break
                    }
                }
            }
        }

        // 3. Словообразовательный суффикс.
        for (suffix in derivational) {
            if (w.endsWith(suffix) && w.length - suffix.length >= 3) {
                w = w.dropLast(suffix.length)
                break
            }
        }

        // 4. Мягкий знак.
        if (w.endsWith("ь") && w.length - 1 >= 3) {
            w = w.dropLast(1)
        }

        return w
    }

    // Привести фразу к последовательности основ.
    fun stemPhrase(phrase: String): String {

        return phrase
            .lowercase()
            .replace('ё', 'е')
            .replace(Regex("[^а-яa-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { stem(it) }
    }
}
