package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Ветка распознавателя по model_type из метаданных ONNX (задание 01.01.27).
//
// Владелец поставил t-one, а приложение гнало его через zipformer/hotwords:
// лог «вариант=hotwords, bpe_vocab=true» + ANR на загрузке 137 МБ.
class BranchTest {

    private val toneKeys = setOf(
        "model_type", "sample_rate", "frame_length_ms", "state_dim"
    )

    private val gigaKeys = setOf("vocab_size", "subsampling_factor", "is_giga_am")

    @Test
    fun toneGoesToToneBranchWithoutHotwords() {

        val kind = SingleModel.decide(toneKeys).kind
        val line = SingleModel.branchLine("t-one", kind)

        assertEquals(SingleModel.Kind.TONE_ONLINE, kind)
        assertTrue("лог: $line", line.contains("model_type=t-one"))
        assertTrue("лог: $line", line.contains("ветка=tone"))
        assertTrue("hotwords выключены для t-one: $line", line.contains("hotwords выключены"))
    }

    @Test
    fun gigaamGoesToNemoBranch() {

        val kind = SingleModel.decide(gigaKeys).kind
        val line = SingleModel.branchLine("EncDecCTCModelBPE", kind)

        assertEquals(SingleModel.Kind.NEMO_OFFLINE, kind)
        assertTrue(line.contains("ветка=nemo"))
    }

    @Test
    fun unknownModelIsRefused() {

        val kind = SingleModel.decide(setOf("model_type")).kind
        val line = SingleModel.branchLine("something", kind)

        assertEquals(SingleModel.Kind.UNSUPPORTED, kind)
        assertTrue(line.contains("ветка=отказ"))
        assertTrue("sherpa не зовём: $line", line.contains("sherpa не вызываем"))
    }

    @Test
    fun emptyModelTypeShowsNoValue() {

        assertTrue(SingleModel.branchLine("", SingleModel.Kind.TONE_ONLINE).contains("model_type=нет"))
    }
}