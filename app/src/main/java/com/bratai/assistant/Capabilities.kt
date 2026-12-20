package com.bratai.assistant

// Перечень умений для ответа на «что ты умеешь».
// Формулировки — в assets/capabilities.json, правятся без кода.
object Capabilities {

    var short: List<String> = emptyList()
    var noAccess: List<String> = emptyList()
    var missing: List<String> = emptyList()
    var detailed: List<String> = emptyList()

    // Короткий ответ: не больше пяти строк, уведомления — по факту доступа.
    fun shortAnswer(hasNotificationAccess: Boolean): String {

        val lines = ArrayList<String>()

        short.forEach { line ->

            if (line.contains("Уведомления") && !hasNotificationAccess) {
                lines.add(noAccess.firstOrNull() ?: line)
            } else {
                lines.add(line)
            }
        }

        lines.addAll(missing)

        return lines.take(5).joinToString(" ")
    }

    fun longAnswer(): String {
        return detailed.joinToString(" ")
    }

    fun isLoaded(): Boolean {
        return short.isNotEmpty()
    }
}