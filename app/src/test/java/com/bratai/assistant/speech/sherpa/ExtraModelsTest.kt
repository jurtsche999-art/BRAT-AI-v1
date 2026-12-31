package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Список альтернативных моделей из assets/models_extra.json (31.12.26).
// Нужен для сравнения: t-one и gigaam ставятся рядом с zipformer и
// переключаются в настройках, не удаляя остальные.
class ExtraModelsTest {

    private val json = """
        {
          "tone": {
            "name": "sherpa-onnx-streaming-t-one-russian",
            "dir": "t-one",
            "files": [
              {
                "url": "https://huggingface.co/x/model.onnx",
                "sha256": "aa",
                "sizeBytes": 144193702
              },
              {
                "url": "https://huggingface.co/x/tokens.txt",
                "sha256": "bb",
                "sizeBytes": 202
              }
            ]
          },
          "broken": {
            "name": "пусто",
            "files": []
          }
        }
    """.trimIndent()

    @Test
    fun parsesEntriesAndSizes() {

        val entries = ExtraModels.parse(json)

        assertEquals(1, entries.size)
        val tone = entries.first()

        assertEquals("tone", tone.key)
        assertEquals("t-one", tone.dir)
        assertEquals(2, tone.files.size)
        assertEquals("model.onnx", tone.files.first().name)
        assertEquals(144193702L, tone.files.first().sizeBytes)
    }

    @Test
    fun titleShowsSizeAndKind() {

        val tone = ExtraModels.parse(json).first()

        assertTrue(ExtraModels.title(tone).startsWith("tone (137 МБ"))
        assertTrue(ExtraModels.title(tone).contains("streaming"))
    }

    @Test
    fun emptyFilesAreSkipped() {

        assertTrue(ExtraModels.parse(json).none { it.key == "broken" })
    }
}