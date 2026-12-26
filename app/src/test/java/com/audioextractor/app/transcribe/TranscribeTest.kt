package com.audioextractor.app.transcribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscribeTest {
    @Test
    fun cutsInThePauseNearTheEnd() {
        val rate = 1000
        val loud = ShortArray(20 * rate) { if (it % 2 == 0) 8000 else -8000 }
        loud.fill(0, 5 * rate, 6 * rate) // an early pause must not make a tiny chunk
        loud.fill(0, 17 * rate, 18 * rate)
        assertTrue(quietestCut(loud, rate) in 17 * rate..18 * rate)
    }

    @Test
    fun alwaysCutsSomewhereInTheLastQuarter() {
        val steady = ShortArray(20_000) { 5000 }
        assertTrue(quietestCut(steady, 1000) in 15_000..20_000)
    }

    @Test
    fun sectionsEndAtSentencesAndLoseNothing() {
        val text = (1..400).joinToString(" ") { "این جملهٔ شمارهٔ $it است؟" }
        val sections = splitSections(text, 1000)
        assertTrue(sections.size > 5)
        assertTrue(sections.all { it.length <= 1000 && it.endsWith("؟") })
        assertEquals(text, sections.joinToString(" "))
    }

    @Test
    fun textWithoutAnyPunctuationStillSplits() {
        assertEquals(listOf("aaaa bbbb", "cccc dddd"), splitSections("aaaa bbbb cccc dddd", 12))
        assertEquals("x".repeat(25), splitSections("x".repeat(25), 10).joinToString(""))
        assertEquals(emptyList<String>(), splitSections("  \n ", 10))
    }

    @Test
    fun pastedKeysAreCleaned() {
        assertEquals("sk-proj-Ab_9", cleanKey(" \u200Fsk-proj-\nAb_9\u200C "))
    }

    @Test
    fun onlyRealBillingProblemsStopTheRetries() {
        assertTrue(isBillingProblem("insufficient_quota", "project_spend_limit_exceeded"))
        assertTrue(isBillingProblem(null, "credit_balance_exhausted"))
        assertFalse(isBillingProblem("rate_limit_error", "slow_down"))
        assertFalse(isBillingProblem("requests", "rate_limit_exceeded"))
    }

    @Test
    fun smoothingAlwaysNeedsOpenAi() {
        val google = TranscriptOptions(service = SpeechService.GOOGLE)
        assertEquals(setOf(SpeechService.GOOGLE, SpeechService.OPENAI), google.services)
        assertEquals(setOf(SpeechService.GOOGLE), google.copy(smooth = false).services)
    }
}
