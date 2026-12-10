package app.ownapps.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechLogicTest {
    @Test
    fun wordsIgnoreNumbersPunctuationAndSpellingVariants() {
        assertEquals(listOf("mr", "fox", "colour".replace("colour", "color")), SpeechChecker.words("Mister Fox's colour, 1867!"))
    }

    @Test
    fun editDistanceCountsWordErrors() {
        assertEquals(0, SpeechChecker.editDistance(listOf("a", "b"), listOf("a", "b")))
        assertEquals(1, SpeechChecker.editDistance(listOf("a", "b", "c"), listOf("a", "c")))
        assertEquals(3, SpeechChecker.editDistance(emptyList(), listOf("x", "y", "z")))
    }

    @Test
    fun badClipRules() {
        assertFalse(CheckResult("", words = 10, errors = 1, seconds = 4.0).bad)
        assertTrue(CheckResult("", words = 10, errors = 3, seconds = 4.0).bad)   // too many wrong words
        assertTrue(CheckResult("", words = 10, errors = 0, seconds = 20.0).bad)  // babbling on
    }

    @Test
    fun pocketNormalizesHeadings() {
        assertEquals("Chapter Two.", PocketEngine.normalize("CHAPTER II"))
        assertEquals("She smiled.", PocketEngine.normalize("She smiled"))
    }

    @Test
    fun clausesSplitAtPunctuationWithPauses() {
        val p = Clauses.split("As she said this she looked down at her hands, and was surprised to see that; she had put on one glove.")
        assertEquals(listOf(
            "As she said this she looked down at her hands,",
            "and was surprised to see that;",
            "she had put on one glove.",
        ), p.map { it.text })
        assertEquals(listOf(200, 300, 0), p.map { it.pauseMs })
    }

    @Test
    fun clausesKeepShortPiecesNumbersAndReplaceDashes() {
        // "and then," is too short alone: it goes with the next part
        assertEquals(listOf("Tell me that first,", "and then, if I like being that person,", "I'll come up."),
            Clauses.split("Tell me that first, and then, if I like being that person, I'll come up.").map { it.text })
        // numbers and times are not cut
        assertEquals(1, Clauses.split("It cost 1,000 pounds at 10:30 sharp.").size)
        // a dash becomes a pause, not a sound
        val d = Clauses.split("I'll stay down here till I'm somebody else—but, oh dear!")
        assertEquals("I'll stay down here till I'm somebody else", d[0].text)
        assertEquals(260, d[0].pauseMs)
        assertEquals(1, Clauses.split("Hello there.").size)
    }

    @Test
    fun trimEndKeepsSoundAndShortTail() {
        val sr = 1000
        val pcm = FloatArray(500).also { for (i in 0 until 100) it[i] = 0.5f }
        assertEquals(100 + 30, Clauses.trimEnd(pcm, sr).size)
        assertEquals(0, Clauses.trimEnd(FloatArray(50), sr).size)
    }

    @Test
    fun shortKokoroList() {
        assertEquals(7, KOKORO_VOICES.size)
        assertEquals(DEFAULT_VOICE_ID, offeredKokoroVoice(0)) // af_alloy is no longer offered
        assertEquals(VOICES.first { it.code == "bm_george" }.id, offeredKokoroVoice(VOICES.first { it.code == "bm_george" }.id))
    }

    @Test
    fun voicesTable() {
        assertEquals(28, VOICES.size)
        assertEquals("af_heart", VOICES[DEFAULT_VOICE_ID].code)
        assertTrue(VOICES.first { it.code == "bf_emma" }.isBritish)
    }
}
