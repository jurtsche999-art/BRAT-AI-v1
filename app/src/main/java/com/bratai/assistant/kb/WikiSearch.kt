package com.bratai.assistant.kb

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Поиск справки: Википедия API (DuckDuckGo не годится — CGNAT у мобильных
// операторов приводит к капче).
//
// GET ru.wikipedia.org/w/api.php?action=query&titles=…&prop=extracts&exintro=1
// Заголовок User-Agent обязателен: без него 400.
class WikiSearch(
    private val onLog: (String) -> Unit = {}
) {

    companion object {
        // Задание: connect 2 с, read 3 с, Общий лимит 3,5 с.
        const val CONNECT_MS = 2000
        const val READ_MS = 3000
        const val TOTAL_MS = 3500L
        const val MAX_CHARS = 1400
        const val USER_AGENT = "BRAT-AI/1.0 (Android; voice assistant; contact: brat@local)"
    }

    // Текст вступления статьи Википедии или null (нет сети, таймаут, пусто).
    fun extract(query: String): String? {

        val startedAt = System.currentTimeMillis()

        val url = "https://ru.wikipedia.org/w/api.php?action=query" +
            "&titles=" + URLEncoder.encode(query, "UTF-8") +
            "&prop=extracts&exintro=1&explaintext=1&format=json&redirects=1"

        val body = fetch(url, startedAt) ?: return null

        val text = try {
            val pages = JSONObject(body).getJSONObject("query").getJSONObject("pages")

            var extract = ""

            val keys = pages.keys()
            while (keys.hasNext()) {
                val page = pages.optJSONObject(keys.next()) ?: continue
                val value = page.optString("extract", "")
                if (value.isNotBlank()) {
                    extract = value
                    break
                }
            }

            extract
        } catch (e: Exception) {
            onLog("wiki: ответ не разобран (${e.message})")
            return null
        }

        if (text.isBlank()) {
            onLog("wiki: статьи нет ($query)")
            return null
        }

        onLog("wiki: $query за ${System.currentTimeMillis() - startedAt} мс, ${text.length} символов")

        return text.take(MAX_CHARS).trim()
    }

    private fun fetch(url: String, startedAt: Long): String? {

        return try {
            val connection = URL(url).openConnection() as HttpURLConnection

            connection.connectTimeout = CONNECT_MS
            connection.readTimeout = READ_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)

            // Общий лимит 3,5 с: чтение тоже под контролем.
            if (System.currentTimeMillis() - startedAt > TOTAL_MS) {
                onLog("wiki: интернет медленный")
                return null
            }

            if (connection.responseCode != 200) {
                onLog("wiki: ответ ${connection.responseCode}")
                return null
            }

            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            onLog("wiki: сеть (${e.message ?: e.javaClass.simpleName})")
            null
        }
    }

    // Промпт пересказа: модель только пересказывает найденное.
    fun answerPrompt(question: String, text: String): String =
        "Ответь одним-двумя короткими предложениями по-русски, используя ТОЛЬКО этот текст. " +
            "Если ответа нет — скажи \"В поиске нет точного ответа\". " +
            "Вопрос: $question. Текст: $text"
}