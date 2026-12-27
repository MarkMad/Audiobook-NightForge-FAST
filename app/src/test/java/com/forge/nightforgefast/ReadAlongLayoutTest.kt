package com.forge.nightforgefast

import com.forge.nightforgefast.ui.READ_ALONG_MAX_FONT_SP
import com.forge.nightforgefast.ui.READ_ALONG_MIN_FONT_SP
import com.forge.nightforgefast.ui.readAlongCenterOffset
import com.forge.nightforgefast.ui.stepReadAlongFont
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadAlongLayoutTest {
    @Test
    fun fontStepsInThreePointIncrementsAndClamps() {
        assertEquals(25f, stepReadAlongFont(22f, larger = true))
        assertEquals(19f, stepReadAlongFont(22f, larger = false))
        assertEquals(READ_ALONG_MAX_FONT_SP, stepReadAlongFont(READ_ALONG_MAX_FONT_SP, larger = true))
        assertEquals(READ_ALONG_MIN_FONT_SP, stepReadAlongFont(READ_ALONG_MIN_FONT_SP, larger = false))
    }

    @Test
    fun centringOffsetPutsCurrentSentenceInUpperThird() {
        assertEquals(-300, readAlongCenterOffset(900))
        assertEquals(0, readAlongCenterOffset(0))
    }
}
