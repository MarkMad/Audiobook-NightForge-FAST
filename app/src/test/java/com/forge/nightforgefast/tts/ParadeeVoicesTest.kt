package com.forge.nightforgefast.tts

import com.forge.nightforgefast.R
import com.forge.nightforgefast.g2p.SpeechLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ParadeeVoicesTest {

    @Test
    fun `all voices keep the original eight plus heart_fast`() {
        assertEquals(9, ParadeeVoices.ALL.size)
        assertEquals((0..8).toList(), ParadeeVoices.ALL.map { it.index })
        assertEquals(9, ParadeeVoices.ALL.map { it.name }.toSet().size)
        assertEquals(9, ParadeeVoices.ALL.map { it.labelRes }.toSet().size)
    }

    @Test
    fun `original voices and their order are unchanged`() {
        assertEquals(
            listOf(
                "af_heart", "bf_isabella", "am_puck", "bm_fable",
                "hf_alpha", "hm_omega", "ff_siwis", "em_alex",
            ),
            ParadeeVoices.ALL.take(8).map { it.name },
        )
        assertEquals(
            listOf("af_heart", "bf_isabella", "am_puck", "bm_fable"),
            ParadeeVoices.forLanguage(SpeechLanguage.ENGLISH).take(4).map { it.name },
        )
        assertEquals(
            listOf("hf_alpha", "hm_omega"),
            ParadeeVoices.forLanguage(SpeechLanguage.HINDI).map { it.name },
        )
        assertEquals(
            listOf("ff_siwis"),
            ParadeeVoices.forLanguage(SpeechLanguage.FRENCH).map { it.name },
        )
        assertEquals(
            listOf("em_alex"),
            ParadeeVoices.forLanguage(SpeechLanguage.SPANISH).map { it.name },
        )
    }

    @Test
    fun `english has five voices and appends heart_fast after bm_fable`() {
        assertEquals(
            listOf("af_heart", "bf_isabella", "am_puck", "bm_fable", "heart_fast"),
            ParadeeVoices.forLanguage(SpeechLanguage.ENGLISH).map { it.name },
        )
        assertEquals("af_heart", ParadeeVoices.defaultFor(SpeechLanguage.ENGLISH).name)
        assertEquals("hf_alpha", ParadeeVoices.defaultFor(SpeechLanguage.HINDI).name)
    }

    @Test
    fun `heart_fast metadata and lookup`() {
        val voice = ParadeeVoices.byName("heart_fast")
        assertEquals(8, voice.index)
        assertEquals("heart_fast", voice.name)
        assertEquals(SpeechLanguage.ENGLISH, voice.language)
        assertEquals(R.string.voice_label_heart_fast, voice.labelRes)
        assertEquals("Paradee v2f_lite (fast)", voice.modelLabel)

        assertSame(voice, ParadeeVoices.byIndex(8))
        assertEquals(8, ParadeeVoices.index("heart_fast"))
        assertEquals(8, ParadeeVoices.HEART_FAST_INDEX)
        assertEquals("Paradee v2f_lite (fast)", ParadeeVoices.MODEL_LABEL_V2F_LITE)
    }

    @Test
    fun `original voices keep the primary model label`() {
        val primaryLabels = ParadeeVoices.ALL.filter { it.index != 8 }
        assertEquals(8, primaryLabels.size)
        assertTrue(primaryLabels.all { it.modelLabel == "Paradee-8M-v1.3" })
        assertEquals("Paradee-8M-v1.3", ParadeeVoices.MODEL_LABEL_V1_3)
    }

    @Test
    fun `routing sends only heart_fast to the fast model`() {
        assertTrue(ParadeeVoices.usesFastModel(ParadeeVoices.byIndex(8)))
        assertTrue(ParadeeVoices.usesFastModel(ParadeeVoices.byName("heart_fast")))
        for (index in 0..7) {
            assertFalse(
                "voice $index must stay on the primary model",
                ParadeeVoices.usesFastModel(ParadeeVoices.byIndex(index)),
            )
        }
    }

    @Test
    fun `unknown voice names and indices fall back to the default English voice`() {
        assertEquals("af_heart", ParadeeVoices.byName(null).name)
        assertEquals("af_heart", ParadeeVoices.byName("does_not_exist").name)
        assertEquals("af_heart", ParadeeVoices.byIndex(-1).name)
        assertEquals("af_heart", ParadeeVoices.byIndex(99).name)
        assertEquals(0, ParadeeVoices.index("does_not_exist"))
        assertFalse(ParadeeVoices.usesFastModel(ParadeeVoices.byIndex(99)))
    }
}
