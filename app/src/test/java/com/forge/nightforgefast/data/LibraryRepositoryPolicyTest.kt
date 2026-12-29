package com.forge.nightforgefast.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue #4: which books follow the default audiobook voice picked in Settings. */
class LibraryRepositoryPolicyTest {

    @Test
    fun stockEnglishBookAdoptsNonStockDefault() {
        assertTrue(LibraryRepository.shouldAdoptDefaultVoice("af_heart", "hf_alpha"))
        assertTrue(LibraryRepository.shouldAdoptDefaultVoice("af_heart", "heart_fast"))
        assertTrue(LibraryRepository.shouldAdoptDefaultVoice("af_heart", "ff_siwis"))
    }

    @Test
    fun stockBookStaysWhenDefaultIsStillStock() {
        assertFalse(LibraryRepository.shouldAdoptDefaultVoice("af_heart", "af_heart"))
    }

    @Test
    fun explicitVoiceIsNeverOverwrittenByDefault() {
        assertFalse(LibraryRepository.shouldAdoptDefaultVoice("am_puck", "hf_alpha"))
        assertFalse(LibraryRepository.shouldAdoptDefaultVoice("hf_alpha", "ff_siwis"))
        assertFalse(LibraryRepository.shouldAdoptDefaultVoice("heart_fast", "af_heart"))
    }

    @Test
    fun blankDefaultIsIgnored() {
        assertFalse(LibraryRepository.shouldAdoptDefaultVoice("af_heart", ""))
        assertFalse(LibraryRepository.shouldAdoptDefaultVoice("af_heart", "   "))
    }

    @Test
    fun explicitlyPickedStockVoiceIsPinned() {
        // Default is Hindi; the user picks English (af_heart) on this book.
        // Startup/default adoption must not turn it back into Hindi.
        assertFalse(LibraryRepository.shouldAdoptDefaultVoice("af_heart", "hf_alpha", explicit = true))
        assertFalse(LibraryRepository.shouldAdoptDefaultVoice("af_heart", "heart_fast", explicit = true))
        // Un-pinned stock books still follow the default.
        assertTrue(LibraryRepository.shouldAdoptDefaultVoice("af_heart", "hf_alpha", explicit = false))
    }
}
