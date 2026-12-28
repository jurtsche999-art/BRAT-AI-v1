package com.bratai.assistant.kb

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Простой веб-поиск: DuckDuckGo HTML → первые 3 ссылки → текст 1–2 страниц.
// Всё офлайн-терпимо: нет сети — пустой результат, вызывающий говорит «Не знаю».
class WebSearch(
    private val onLog: (String) -> Unit = {},
    private val timeoutMs: Int = 8000
) {

    data class Result(val answer: String)

    // Сеть есть? Дешёвая проверка без загрузки страниц.
    fun online(): Boolean = try {
        (URL("https://duckduckgo.com").openConnection() as HttpURLConnection).run {
            connectTimeout = 3000
            readTimeout = 3000
            requestMethod = "HEAD"
            responseCode in 200..399
        }
    } catch (e: Exception) {
        false
    }

    fun findLinks(query: String): List<String> {

        val googleUrl = "https://html.duckduckgo.com/html/?q=" +
            URLEncoder.encode(query, "UTF-8")

        val html = fetch(googleUrl) ?: return emptyList()

        // Ссылки результатов: <a ... class="result__a" href="https://...">
        val regex = Regex("href=\"(https?://[^\"]+)\"")

        return regex.findAll(html)
            .map { it.groupValues[1] }
            .filter { link ->
                !link.contains("duckduckgo.com") && !link.contains("ad_domain")
            }
            .distinct()
            .take(3)
            .toList()
    }

    // Забрать текст и вырезать первые 2–3 абзаца.
    fun pageText(link: String, maxChars: Int = 2000): String {

        val html = fetch(link) ?: return ""

        val withoutScripts = html
            .replace(Regex("(?is)<script.*?</script>"), " ")
            .replace(Regex("(?is)<style.*?</style>"), " ")
            .replace(Regex("(?is)<nav.*?</nav>"), " ")
            .replace(Regex("(?is)<footer.*?</footer>"), " ")

        val text = withoutScripts
            .replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace(Regex("\\s+"), " ")
            .trim()

        return text.take(maxChars)
    }

    private fun fetch(url: String): String? {

        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
            )
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            onLog("web: $url не открылся (${e.message})")
            null
        }
    }

    // Промпт выжимает один ответ из найденного текста.
    fun answerPrompt(question: String, sources: String): String =
        "" +
            "Ответь одним коротким предложением по-русски, используя ТОЛЬКО текст ниже. " +
            "Если ответа в тексте нет — ответь ровно: НЕ ЗНАЮ. " +
            "Вопрос: $question. Текст: $sources"
}