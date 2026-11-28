package com.jarvisassistant.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordMatcherTest {

    private val matcher = WakeWordMatcher("jarvis")

    @Test
    fun `detects wake word in vosk json and plain transcripts`() {
        val voskPartial = matcher.evaluate("""{"partial": "hey jarvis"}""")
        assertTrue(voskPartial.detected)
        assertNull(voskPartial.trailingCommand)

        val voskFinal = matcher.evaluate("""{"text": "jarvis open chrome on my pc"}""")
        assertTrue(voskFinal.detected)
        assertEquals("open chrome on my pc", voskFinal.trailingCommand)

        val unrelated = matcher.evaluate("""{"text": "turn on the lights"}""")
        assertFalse(unrelated.detected)
    }
}
