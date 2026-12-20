package com.bratai.assistant.memory

// Разбор голосового занесения Q/A:
//   «запомни на вопрос <вопрос> — <ответ>»
//   «запомни: на "кто ты" отвечай "я Артём"»
//   «забудь, что на <вопрос> я отвечал»
object QaEntryParser {

    sealed class Command {
        data class Add(val question: String, val answer: String) : Command()
        data class Delete(val question: String) : Command()
    }

    fun parse(phrase: String): Command? {

        var text = phrase.trim()

        text = text.replaceFirst(Regex("^брат[,.\\s]+", RegexOption.IGNORE_CASE), "")

        // Удаление.
        val delete = Regex(
            "^забудь[,.!\\s]+(?:что\\s+)?на\\s+(?:вопрос\\s+)?(.+?)(?:\\s+я\\s+отвечал|\\s+отвечал[аи]?|\\s+я\\s+отвечаю)[?.!]*$",
            RegexOption.IGNORE_CASE
        ).matchEntire(text)

        if (delete != null) {
            val question = delete.groupValues[1].trim().trimEnd('.', '!', '?', ',')
            if (question.isNotEmpty()) return Command.Delete(question)
        }

        // Занесение: «на вопрос X — Y».
        val addDash = Regex(
            "^запомни[,:!\\s]+(?:на\\s+вопрос\\s+)(.+?)\\s*[—–-]\\s*(.+)$",
            RegexOption.IGNORE_CASE
        ).matchEntire(text)

        if (addDash != null) {
            val question = addDash.groupValues[1].trim().trim('"', '«', '»')
            val answer = addDash.groupValues[2].trim().trimEnd('.', '!', '?').trim('"', '«', '»')

            if (question.isNotEmpty() && answer.isNotEmpty()) {
                return Command.Add(question, answer)
            }
        }

        // Занесение: «на X отвечай Y».
        val addReply = Regex(
            "^запомни[,:!\\s]+на\\s+(?:вопрос\\s+)?(.+?)\\s+отвечай\\s+(?:так[,:!\\s]+)?(.+)$",
            RegexOption.IGNORE_CASE
        ).matchEntire(text)

        if (addReply != null) {

            val question = addReply.groupValues[1].trim().trim('"', '«', '»')
            val answer = addReply.groupValues[2].trim().trimEnd('.', '!', '?').trim('"', '«', '»')

            if (question.isNotEmpty() && answer.isNotEmpty()) {
                return Command.Add(question, answer)
            }
        }

        return null
    }
}