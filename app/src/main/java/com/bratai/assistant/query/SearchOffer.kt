package com.bratai.assistant.query

import com.bratai.assistant.text.Normalizer

// Состояние предложения поиска: живёт 15 секунд, отдельно от
// подтверждений будильника/сценариев. Антиспам: не чаще раза в минуту,
// три отказа подряд за минуту — молчим 5 минут.
object SearchOffer {

    const val TTL_MS = 15_000L
    private const val OFFER_COOLDOWN_MS = 60_000L
    private const val REFUSAL_WINDOW_MS = 60_000L
    private const val REFUSAL_MUTE_MS = 5 * 60_000L

    @Volatile
    private var query: String? = null

    @Volatile
    private var expiresAt = 0L

    private val offerTimestamps = ArrayDeque<Long>()

    private val refusalTimestamps = ArrayDeque<Long>()

    private var mutedUntil = 0L

    // Триггеры да/нет (из assets/triggers.json).
    var yesTriggers: List<String> = listOf("да", "ага", "давай", "го", "открой", "посмотри", "валяй")
    var noTriggers: List<String> = listOf("нет", "не надо", "не открывай", "сам найду", "отмена")

    fun isPending(now: Long = System.currentTimeMillis()): Boolean {
        return query != null && now < expiresAt
    }

    fun canOffer(now: Long = System.currentTimeMillis()): Boolean {

        if (isPending(now)) return false

        if (now < mutedUntil) return false

        offerTimestamps.removeAll { it < now - OFFER_COOLDOWN_MS }

        return offerTimestamps.isEmpty()
    }

    fun ask(clean: String, now: Long = System.currentTimeMillis()) {

        query = clean
        expiresAt = now + TTL_MS
        offerTimestamps.addLast(now)
    }

    fun cleanQuery(): String {
        return query ?: ""
    }

    fun clear() {
        query = null
        expiresAt = 0L
    }

    fun refusal(now: Long = System.currentTimeMillis()) {

        refusalTimestamps.addLast(now)

        refusalTimestamps.removeAll { it < now - REFUSAL_WINDOW_MS }

        if (refusalTimestamps.size >= 3) {
            mutedUntil = now + REFUSAL_MUTE_MS
            refusalTimestamps.clear()
        }
    }

    enum class Decision {
        OPEN,
        DECLINE,
        NOT_A_TRIGGER
    }

    // Проверка фразы против триггеров, пока предложение живо.
    fun decide(phrase: String, now: Long = System.currentTimeMillis()): Decision {

        if (!isPending(now)) {
            return Decision.NOT_A_TRIGGER
        }

        val text = Normalizer.normalize(phrase)

        if (text.isEmpty()) {
            return Decision.NOT_A_TRIGGER
        }

        // Повтор того же вопроса = «да».
        if (text == query?.lowercase()) {
            return Decision.OPEN
        }

        val tokens = text.split(" ")

        val yes = yesTriggers.any { trigger ->
            if (trigger.contains(' ')) text.contains(trigger) else tokens.contains(trigger)
        }



        if (yes) {
            return Decision.OPEN
        }

        val no = noTriggers.any { trigger ->
            if (trigger.contains(' ')) text.contains(trigger) else tokens.contains(trigger)
        }

        if (no) {
            return Decision.DECLINE
        }

        return Decision.NOT_A_TRIGGER
    }

    private fun matchTrigger(
        trigger: String,
        text: String,
        tokens: List<String>
    ): Boolean {

        if (trigger.isEmpty()) return false

        if (trigger.contains(' ')) {
            return text.contains(trigger)
        }

        return tokens.contains(trigger)
    }

    // Чистый запрос: без «брат», филлеров.
    fun cleanUp(phrase: String): String {
        return Normalizer.normalize(phrase)
    }
}