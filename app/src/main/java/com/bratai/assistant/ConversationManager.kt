
package com.bratai.assistant

import java.util.Locale

sealed class ConversationResponse {

    data class Resolved(
        val command: AssistantCommand
    ) : ConversationResponse()

    data class AskAgain(
        val question: String
    ) : ConversationResponse()

    object Cancelled : ConversationResponse()

    // Ответ на подтверждение сценария: да или нет.
    data class ConfirmationAnswer(
        val confirmed: Boolean
    ) : ConversationResponse()

    // Ответ на вопрос про существующую Q/A-пару: заменить/добавить/оставить.
    enum class QaOverwriteChoice {
        REPLACE, ADD_VARIANT, KEEP
    }

    data class QaOverwriteAnswer(
        val choice: QaOverwriteChoice
    ) : ConversationResponse()
}

class ConversationManager {

    private enum class PendingDialog {
        MUSIC_CONFLICT,
        CONFIRMATION,
        QA_OVERWRITE
    }

    private var pendingDialog: PendingDialog? = null

    private var confirmationQuestion: String? = null

    private val musicQuestion =
        "Ты хочешь включить музыку или поставить её на паузу?"

    fun startMusicClarification() {
        pendingDialog = PendingDialog.MUSIC_CONFLICT
    }

    // Ждём «да/нет» перед действием без отмены.
    fun startConfirmation(question: String) {
        pendingDialog = PendingDialog.CONFIRMATION
        confirmationQuestion = question
    }

    // Ожидание выбора про существующую Q/A-пару.
    private var qaOverwrite: com.bratai.assistant.memory.QaFact? = null
    private var qaOverwriteAnswer: String? = null
    private var qaOverwriteSource: String? = null

    fun startQaOverwrite(
        existing: com.bratai.assistant.memory.QaFact,
        newAnswer: String,
        source: String
    ) {
        pendingDialog = PendingDialog.QA_OVERWRITE
        qaOverwrite = existing
        qaOverwriteAnswer = newAnswer
        qaOverwriteSource = source
    }

    fun hasPendingDialog(): Boolean {
        return pendingDialog != null
    }

    fun handleReply(phrase: String): ConversationResponse? {

        if (pendingDialog == null) {
            return null
        }

        if (pendingDialog == PendingDialog.QA_OVERWRITE) {
            return handleQaOverwriteReply(phrase)
        }

        if (pendingDialog == PendingDialog.CONFIRMATION) {
            return handleConfirmationReply(phrase)
        }

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        if (text.isBlank()) {
            return ConversationResponse.AskAgain(musicQuestion)
        }

        // Отмена текущего диалога
        if (text.contains("отмена") ||
            text.contains("не надо") ||
            text.contains("отбой") ||
            text.contains("забудь")) {

            pendingDialog = null
            return ConversationResponse.Cancelled
        }

        val wantsPause =
            text.contains("пауз") ||
            text.contains("останов") ||
            text.contains("приостанов")

        val wantsPlay =
            text.contains("включ") ||
            text.contains("запуст") ||
            text.contains("играй") ||
            text.contains("продолж") ||
            text.contains("возобнов")

        // Если ответ снова неоднозначный
        if (wantsPause && wantsPlay) {
            return ConversationResponse.AskAgain(musicQuestion)
        }

        // Ответ: поставить на паузу
        if (wantsPause) {
            pendingDialog = null

            return ConversationResponse.Resolved(
                AssistantCommand.MusicControl(
                    MusicAction.PAUSE
                )
            )
        }

        // Ответ: включить музыку
        if (wantsPlay) {
            pendingDialog = null

            return ConversationResponse.Resolved(
                AssistantCommand.MusicControl(
                    MusicAction.PLAY
                )
            )
        }

        // Не удалось понять ответ — продолжаем диалог
        return ConversationResponse.AskAgain(musicQuestion)
    }

    private fun handleQaOverwriteReply(phrase: String): ConversationResponse {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        pendingDialog = null

        val existing = qaOverwrite
        val answer = qaOverwriteAnswer

        if (existing == null || answer == null) {
            qaOverwrite = null
            qaOverwriteAnswer = null
            qaOverwriteSource = null
            return ConversationResponse.Cancelled
        }

        val choice = when {

            text.contains("замен") -> ConversationResponse.QaOverwriteChoice.REPLACE

            text.contains("добав") || text.contains("вариант") ->
                ConversationResponse.QaOverwriteChoice.ADD_VARIANT

            else -> ConversationResponse.QaOverwriteChoice.KEEP
        }

        return ConversationResponse.QaOverwriteAnswer(choice)
    }

    fun qaOverwriteData(): Triple<Long, String, String>? {

        val existing = qaOverwrite ?: return null

        val data = Triple(existing.id, qaOverwriteAnswer ?: "", qaOverwriteSource ?: "")

        // Данные выданы — слот закрывается.
        qaOverwrite = null
        qaOverwriteAnswer = null
        qaOverwriteSource = null

        return data
    }

    fun clear() {
        pendingDialog = null
        confirmationQuestion = null
        qaOverwrite = null
        qaOverwriteAnswer = null
        qaOverwriteSource = null
    }

    // Разбор ответа на подтверждение: «да»/«нет», отмена — это «нет».
    private fun handleConfirmationReply(phrase: String): ConversationResponse {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        val tokens = text.split(" ")

        val saysNo =
            tokens.contains("нет") ||
            tokens.contains("отмена") ||
            tokens.contains("отбой") ||
            tokens.contains("забудь") ||
            tokens.contains("не") && tokens.contains("надо") ||
            tokens.contains("не") && tokens.contains("ставь")

        val saysYes =
            tokens.contains("да") ||
            tokens.contains("давай") ||
            tokens.contains("ставь") ||
            tokens.contains("окей") ||
            tokens.contains("ок") ||
            tokens.contains("хорошо") ||
            tokens.contains("ага") ||
            tokens.contains("конечно") ||
            tokens.contains("подтверждаю")

        val question = confirmationQuestion ?: "Подтверждаешь?"

        val answer = when {
            saysNo -> false
            saysYes -> true
            else -> null
        }

        if (answer != null) {
            pendingDialog = null
            confirmationQuestion = null
            return ConversationResponse.ConfirmationAnswer(answer)
        }

        return ConversationResponse.AskAgain(question)
    }
}
