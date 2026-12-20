package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Реальные assets JSON имеют отступы и переносы строк внутри массивов —
// без пропуска пробелов после запятой они не парсятся.
class JsonCodecNestedTest {

    @Test
    fun triggersWithIndentationParse() {

        val raw = """
        {
         "yes": [
          "да",
          "ага",
          "открой",
          "ну открывай уже"
         ],
         "no": [
          "нет",
          "не надо"
         ]
        }
        """.trimIndent()

        val obj = JsonCodec.parseObject(raw)

        val yes = obj["yes"] as List<*>

        assertEquals(4, yes.size)
        assertEquals("да", yes[0])
        assertEquals("ну открывай уже", yes[3])
    }

    @Test
    fun classifierWordsParse() {

        val raw = """
        {
         "command_verbs": [
          "открой",
          "включи"
         ],
         "question_words": [
          "кто",
          "что"
         ]
        }
        """.trimIndent()

        val obj = JsonCodec.parseObject(raw)

        assertEquals(2, (obj["command_verbs"] as List<*>).size)
        assertEquals(2, (obj["question_words"] as List<*>).size)
    }

    @Test
    fun qaPairsWithArraysParse() {

        val raw = """[{"id":1,"question":"кто ты","answers":["я Артём","вариант"],"source":"фраза"}]"""

        val arr = JsonCodec.parseArray(raw)

        assertEquals(1, arr.size)
        assertEquals("кто ты", arr[0]["question"])

        val answers = arr[0]["answers"] as List<*>

        assertEquals(2, answers.size)
        assertEquals("вариант", answers[1])
    }
}