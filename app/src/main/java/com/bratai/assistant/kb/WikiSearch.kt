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

    // Первые кандидаты названия по нечёткому запросу (падеж, опечатки).
    // «индонезии» → «Индонезия», «пушкина» → «Пушкин».
    fun resolveTitle(query: String): String? {

        val url = "https://ru.wikipedia.org/w/api.php?action=opensearch" +
            "&search=" + URLEncoder.encode(query, "UTF-8") +
            "&limit=1&namespace=0&format=json"

        val body = fetchRaw(url, System.currentTimeMillis()) ?: return null

        return try {
            val array = org.json.JSONArray(body)
            val titles = array.optJSONArray(1) ?: return null
            if (titles.length() == 0) null else titles.getString(0)
        } catch (e: Exception) {
            onLog("wiki: opensearch не разобран (${e.message})")
            null
        }
    }

    // Текст вступления статьи Википедии или null (нет сети, таймаут, пусто).
    fun extract(query: String): String? {

        val startedAt = System.currentTimeMillis()

        val url = "https://ru.wikipedia.org/w/api.php?action=query" +
            "&titles=" + URLEncoder.encode(query, "UTF-8") +
            "&prop=extracts&exintro=1&explaintext=1&format=json&redirects=1"

        var body = fetch(url, startedAt)

        // «Индонезии» / «Пушкина» — статьи с таким названием нет: уточняем
        // падеж через opensearch и повторяем один раз.
        if (body == null || body.contains("\"missing\"")) {

            val title = resolveTitle(query)

            if (title != null && title != query) {
                onLog("wiki: уточнил «$query» → «$title»")

                val retryUrl = "https://ru.wikipedia.org/w/api.php?action=query" +
                    "&titles=" + URLEncoder.encode(title, "UTF-8") +
                    "&prop=extracts&exintro=1&explaintext=1&format=json&redirects=1"

                body = fetch(retryUrl, startedAt)
            }
        }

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

            // Страховка: если JSON пришёл битым (обрыв), вытаскиваем extract
            // грубым разбором — текст статьи важнее строгого формата.
            onLog("wiki: json битый (" + (e.message ?: "обрыв") + "), беру текстом")

            val raw = body ?: return null

            val match = Regex("\"extract\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(raw)

            if (match == null) {
                onLog("wiki: ответ не разобран")
                return null
            }

            val extracted = unescape(match.groupValues[1])
            val result = extracted.take(MAX_CHARS).trim()

            onLog(
                "wiki: извлечено ${result.length} символов регуляркой за " +
                    "${System.currentTimeMillis() - startedAt} мс (статья ${extracted.length})"
            )

            return result
        }

        if (text.isBlank()) {
            onLog("wiki: статьи нет ($query)")
            return null
        }

        val result = text.take(MAX_CHARS).trim()

        onLog(
            "wiki: извлечено ${result.length} символов за " +
                "${System.currentTimeMillis() - startedAt} мс (статья ${text.length})"
        )

        return result
    }

    private fun fetch(url: String, startedAt: Long): String? = fetchRaw(url, startedAt)

    private fun fetchRaw(url: String, startedAt: Long): String? {

        return try {
            val connection = URL(url).openConnection() as HttpURLConnection

            connection.connectTimeout = CONNECT_MS
            connection.readTimeout = READ_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)

            if (connection.responseCode != 200) {
                onLog("wiki: ответ ${connection.responseCode}")
                return null
            }

            // Общий лимит 3,5 с считаем от старта: читаем, пока не вышли за него.
            // Раньше проверка стояла до запроса и ничего не ограничивала
            // (худший случай connect 2 с + read 3 с = 5 с).
            val deadline = startedAt + TOTAL_MS

            val builder = StringBuilder()

            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(2048)
                while (true) {
                    if (System.currentTimeMillis() > deadline) {
                        onLog("wiki: интернет медленный (лимит ${TOTAL_MS} мс)")
                        break
                    }
                    val read = reader.read(buffer)
                    if (read <= 0) break
                    builder.append(buffer, 0, read)
                    // Читаем поток ДО КОНЦА: обрыв на произвольном месте разрубает
                    // \uXXXX и JSON перестаёт разбираться («character 6143»).
                    // Ограничение — только по времени.
                }
            }

            if (builder.isEmpty()) {
                onLog("wiki: пустой ответ")
                return null
            }

            builder.toString()
        } catch (e: Exception) {
            onLog("wiki: сеть (${e.message ?: e.javaClass.simpleName})")
            null
        }
    }

    // Раскодировать JSON-escape: \u043c → «м», \n → перевод строки.
    private fun unescape(value: String): String {

        val builder = StringBuilder(value.length)

        var index = 0

        while (index < value.length) {

            val char = value[index]

            if (char != '\\' || index + 1 >= value.length) {
                builder.append(char)
                index++
                continue
            }

            when (val next = value[index + 1]) {
                'u' -> {
                    if (index + 6 <= value.length) {
                        val code = value.substring(index + 2, index + 6).toIntOrNull(16)
                        if (code != null) {
                            builder.append(code.toChar())
                            index += 6
                            continue
                        }
                    }
                    builder.append(next)
                    index += 2
                }
                'n' -> { builder.append(' '); index += 2 }
                'r' -> { builder.append(' '); index += 2 }
                't' -> { builder.append(' '); index += 2 }
                '"' -> { builder.append('"'); index += 2 }
                '\\' -> { builder.append('\\'); index += 2 }
                else -> { builder.append(next); index += 2 }
            }
        }

        return builder.toString()
    }

    // Промпт пересказа: модель только пересказывает найденное.
    fun answerPrompt(question: String, text: String): String =
        "Ответь одним-двумя короткими предложениями по-русски, используя ТОЛЬКО этот текст. " +
            "Если ответа нет — скажи \"В поиске нет точного ответа\". " +
            "Вопрос: $question. Текст: $text"
}