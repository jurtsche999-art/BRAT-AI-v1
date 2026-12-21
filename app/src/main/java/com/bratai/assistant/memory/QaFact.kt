package com.bratai.assistant.memory

import com.bratai.assistant.text.Normalizer
import kotlin.random.Random

// Пара «на что отвечать» → «что отвечать». Вторая сущность памяти,
// живёт отдельно от фактов (brat_qa_memory).
data class QaFact(
    val id: Long,
    val question: String,
    val answers: List<String>,
    val source: String,
    val createdAt: Long,
    val updatedAt: Long
)

interface QaStorage {
    fun read(): String?
    fun write(json: String)
}

// Хранение и поиск пар. Ключ поиска — нормализованный вопрос
// (та же Normalizer, что в словаре).
class QaMemory(
    private val storage: QaStorage
) {

    private val random = Random(System.currentTimeMillis())

    private var nextId: Long = 1

    private var facts: MutableList<QaFact> = load()

    private fun load(): MutableList<QaFact> {

        val raw = storage.read() ?: return mutableListOf()

        return try {

            val parsed = com.bratai.assistant.JsonCodec.parseArray(raw)

            parsed.mapNotNull { element ->
                (element as? Map<*, *>)?.let { obj ->

                    val answers = (obj["answers"] as? List<*>)
                        ?.filterIsInstance<String>()
                        .orEmpty()

                    // Одна битая запись не должна обнулять всю память:
                    // раньше исключение здесь отдавало пустой список, и следующая
                    // запись затирала файл целиком.
                    val question = obj["question"] as? String ?: return@let null

                    if (question.isBlank() || answers.isEmpty()) {
                        null
                    } else {
                        QaFact(
                            id = (obj["id"] as? Double)?.toLong()
                                ?: (obj["id"] as? Long)
                                ?: nextId,
                            question = question,
                            answers = answers,
                            source = obj["source"] as? String ?: "",
                            createdAt = (obj["createdAt"] as? Double)?.toLong()
                                ?: (obj["createdAt"] as? Long)
                                ?: 0L,
                            updatedAt = (obj["updatedAt"] as? Double)?.toLong()
                                ?: (obj["updatedAt"] as? Long)
                                ?: 0L
                        )
                    }
                }
            }.toMutableList()
        } catch (e: Exception) {
            mutableListOf()
        }.also { list ->
            nextId = (list.maxOfOrNull { it.id } ?: 0L) + 1
        }
    }

    private fun save() {

        val json = facts.joinToString(
            prefix = "[",
            postfix = "]",
            separator = ","
        ) { fact ->

            val answers = fact.answers.joinToString(prefix = "[", postfix = "]") {
                "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
            }

            val source = "\"" + fact.source
                .replace("\\", "\\\\").replace("\"", "\\\"") + "\""

            val question = "\"" + fact.question
                .replace("\\", "\\\\").replace("\"", "\\\"") + "\""

            "{\"id\":${fact.id},\"question\":$question,\"answers\":$answers," +
                "\"source\":$source,\"createdAt\":${fact.createdAt}," +
                "\"updatedAt\":${fact.updatedAt}}"
        }

        storage.write(json)
    }

    fun all(): List<QaFact> {
        return facts.toList()
    }

    fun size(): Int {
        return facts.size
    }

    fun findByQuestion(phrase: String): QaFact? {

        val key = Normalizer.normalize(phrase)

        if (key.isEmpty()) return null

        return facts.firstOrNull {
            Normalizer.normalize(it.question) == key
        }
    }

    // Добавить пару. Если вопрос уже есть — вернуть существующий
    // факт (вызывающий код спросит про замену).
    fun add(
        question: String,
        answers: List<String>,
        source: String,
        now: Long = System.currentTimeMillis()
    ): QaResult {

        val existing = findByQuestion(question)

        if (existing != null) {
            return QaResult.Exists(existing)
        }

        val fact = QaFact(
            id = nextId++,
            question = question.trim(),
            answers = answers.map { it.trim() }.filter { it.isNotEmpty() },
            source = source,
            createdAt = now,
            updatedAt = now
        )

        facts.add(fact)
        save()

        return QaResult.Added(fact)
    }

    fun replace(id: Long, answers: List<String>, source: String, now: Long = System.currentTimeMillis()): Boolean {

        val index = facts.indexOfFirst { it.id == id }

        if (index == -1) return false

        val old = facts[index]

        facts[index] = old.copy(
            answers = answers.map { it.trim() }.filter { it.isNotEmpty() },
            source = source,
            updatedAt = now
        )

        save()

        return true
    }

    fun addVariant(id: Long, answer: String, source: String, now: Long = System.currentTimeMillis()): Boolean {

        val index = facts.indexOfFirst { it.id == id }

        if (index == -1) return false

        val old = facts[index]

        if (old.answers.contains(answer.trim())) {
            return true
        }

        facts[index] = old.copy(
            answers = (old.answers + answer.trim()).take(3),
            source = source,
            updatedAt = now
        )

        save()

        return true
    }

    fun delete(id: Long): Boolean {

        val removed = facts.removeAll { it.id == id }

        if (removed) {
            save()
        }

        return removed
    }

    fun deleteByQuestion(phrase: String): Boolean {

        val fact = findByQuestion(phrase) ?: return false

        return delete(fact.id)
    }

    fun randomAnswer(fact: QaFact): String {

        if (fact.answers.isEmpty()) return ""

        return fact.answers[random.nextInt(fact.answers.size)]
    }

    sealed class QaResult {
        data class Added(val fact: QaFact) : QaResult()
        data class Exists(val fact: QaFact) : QaResult()
    }
}