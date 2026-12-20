package com.bratai.assistant.query

import com.bratai.assistant.text.Normalizer

// Классификатор непонятой фразы: команда это, вопрос на факты или болтовня.
// Списки слов — в assets/classifier_words.json, расширяются без правки кода.
object QuestionClassifier {

    enum class Type {
        ACTION,
        COMMAND_ALREADY_DONE,
        SMALLTALK,
        FACTUAL,
        UNKNOWN
    }

    var commandVerbs: List<String> = emptyList()
    var commandNouns: List<String> = emptyList()
    var questionWords: List<String> = emptyList()

    fun analyze(phrase: String): Type {

        val text = Normalizer.normalize(phrase)

        if (text.isEmpty()) {
            return Type.UNKNOWN
        }

        val tokens = text.split(" ")

        // ACTION раньше FACTUAL: «сколько у меня зарядки» — команда.
        val hasCommandVerb = tokens.any { it in commandVerbs }
        val hasCommandNoun = tokens.any { it in commandNouns }

        if (hasCommandVerb || hasCommandNoun) {
            return Type.ACTION
        }

        val hasQuestionWord = tokens.any { it in questionWords }

        return if (hasQuestionWord) {
            Type.FACTUAL
        } else {
            Type.UNKNOWN
        }
    }
}