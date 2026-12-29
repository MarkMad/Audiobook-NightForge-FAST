package com.forge.nightforgefast.tts

import androidx.annotation.StringRes
import com.forge.nightforgefast.R
import com.forge.nightforgefast.g2p.SpeechLanguage

/**
 * The selectable voices, in a stable index order.
 *
 * Indices 0-7 are the voices of Paradee-8M-v1.3, in the model's own speaker
 * order (`voices` in `assets/paradee/config.json`, which matches the released
 * Python package's VOICES list): English (`af_heart`, `bf_isabella`,
 * `am_puck`, `bm_fable`), Hindi (`hf_alpha`, `hm_omega`), French (`ff_siwis`)
 * and Spanish (`em_alex`).
 *
 * Index 8, `heart_fast`, is a fifth English voice backed by the separate
 * single-voice Paradee v2f_lite graph in `assets/paradee2/`. It is a fast
 * "Heart" voice (Kokoro `af_heart`); the model label tells the UI which graph
 * speaks, and [ParadeeEngine] routes the index to the right session.
 *
 * English is the app default; Hindi, French and Spanish are selected from the
 * language picker on the book screen.
 */
object ParadeeVoices {

    /** Label of the bundled eight-voice Paradee-8M-v1.3 model. */
    const val MODEL_LABEL_V1_3 = "Paradee-8M-v1.3"

    /** Label of the bundled single-voice fast English model. */
    const val MODEL_LABEL_V2F_LITE = "Paradee v2f_lite (fast)"

    /** Internal name of the fast English voice / secondary model's single speaker. */
    const val HEART_FAST_NAME = "heart_fast"

    /** Stable voice index of the fast English voice. */
    const val HEART_FAST_INDEX = 8

    data class Voice(
        val index: Int,
        val name: String,
        val language: SpeechLanguage,
        @StringRes val labelRes: Int,
        val modelLabel: String = MODEL_LABEL_V1_3,
    )

    val ALL: List<Voice> = listOf(
        Voice(0, "af_heart", SpeechLanguage.ENGLISH, R.string.voice_label_af_heart),
        Voice(1, "bf_isabella", SpeechLanguage.ENGLISH, R.string.voice_label_bf_isabella),
        Voice(2, "am_puck", SpeechLanguage.ENGLISH, R.string.voice_label_am_puck),
        Voice(3, "bm_fable", SpeechLanguage.ENGLISH, R.string.voice_label_bm_fable),
        Voice(4, "hf_alpha", SpeechLanguage.HINDI, R.string.voice_label_hf_alpha),
        Voice(5, "hm_omega", SpeechLanguage.HINDI, R.string.voice_label_hm_omega),
        Voice(6, "ff_siwis", SpeechLanguage.FRENCH, R.string.voice_label_ff_siwis),
        Voice(7, "em_alex", SpeechLanguage.SPANISH, R.string.voice_label_em_alex),
        Voice(
            HEART_FAST_INDEX,
            HEART_FAST_NAME,
            SpeechLanguage.ENGLISH,
            R.string.voice_label_heart_fast,
            modelLabel = MODEL_LABEL_V2F_LITE,
        ),
    )

    fun byName(name: String?): Voice = ALL.firstOrNull { it.name == name } ?: ALL[0]

    fun byIndex(index: Int): Voice = ALL.firstOrNull { it.index == index } ?: ALL[0]

    fun index(name: String?): Int = byName(name).index

    fun forLanguage(language: SpeechLanguage): List<Voice> =
        ALL.filter { it.language == language }

    /** First voice of [language] - what picking a language selects. */
    fun defaultFor(language: SpeechLanguage): Voice =
        forLanguage(language).firstOrNull() ?: ALL[0]

    /**
     * True when [voice] is served by the secondary fast model
     * (`assets/paradee2/`) instead of the eight-voice primary model.
     */
    fun usesFastModel(voice: Voice): Boolean =
        voice.name == HEART_FAST_NAME || voice.modelLabel == MODEL_LABEL_V2F_LITE
}
