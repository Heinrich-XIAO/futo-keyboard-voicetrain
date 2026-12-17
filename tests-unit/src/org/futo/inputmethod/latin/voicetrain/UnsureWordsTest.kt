package org.futo.inputmethod.latin.voicetrain

import org.futo.voiceinput.shared.types.TokenAlternative
import org.futo.voiceinput.shared.types.TranscriptToken
import org.junit.Assert.assertEquals
import org.junit.Test

class UnsureWordsTest {
    @Test
    fun flagsTheWordAnotherBeamHeardDifferently() {
        assertEquals(
            listOf(UnsureSpan(10, 13, listOf("sea"))),
            UnsureWords.find("I want to see it", listOf("I want to sea it"))
        )
    }

    @Test
    fun ignoresDifferencesInCaseAndPunctuation() {
        assertEquals(emptyList<UnsureSpan>(), UnsureWords.find("Hello, world.", listOf("hello world")))
    }

    @Test
    fun mergesBeamsThatDisagreeAtTheSameWord() {
        assertEquals(
            listOf(UnsureSpan(0, 3, listOf("sea", "C")), UnsureSpan(7, 12, listOf("their"))),
            UnsureWords.find("see it there", listOf("sea it there", "see it their", "C it there", "sea it there"))
        )
    }

    @Test
    fun attachesExtraWordsToTheWordBefore() {
        assertEquals(
            listOf(UnsureSpan(9, 11, listOf("on my"))),
            UnsureWords.find("using it on phone", listOf("using it on my phone"))
        )
    }

    @Test
    fun matchesTheCapitalOfTheCommittedWord() {
        assertEquals(
            listOf(UnsureSpan(0, 5, listOf("There"))),
            UnsureWords.find("Their dog", listOf("there dog"))
        )
    }

    @Test
    fun aBeamThatOnlyDropsWordsFlagsNothing() {
        assertEquals(emptyList<UnsureSpan>(), UnsureWords.find("the the cat", listOf("the cat")))
    }

    private fun token(text: String, p: Float, vararg alternatives: Pair<String, Float>) =
        TranscriptToken(text, p, alternatives.map { TokenAlternative(it.first, it.second) })

    @Test
    fun flagsALowProbabilityWordEvenWhenEveryBeamAgrees() {
        val tokens = listOf(
            token(" losing", 0.31f, " using" to 0.22f, " loosing" to 0.1f, "ing" to 0.05f),
            token(" it", 0.97f),
            token(".", 0.9f)
        )
        assertEquals(
            listOf(UnsureSpan(0, 6, listOf("Using", "Loosing"))),
            UnsureWords.find("Losing it.", emptyList(), tokens)
        )
    }

    @Test
    fun aLowProbabilityWordSplitIntoPiecesIsFlaggedWithoutSuggestions() {
        val tokens = listOf(token(" on", 0.95f), token(" Ob", 0.4f, " Ab" to 0.3f), token("tainium", 0.9f))
        assertEquals(
            listOf(UnsureSpan(3, 12, emptyList())),
            UnsureWords.find("on Obtainium", emptyList(), tokens)
        )
    }

    @Test
    fun confidentWordsAreLeftAlone() {
        val tokens = listOf(token(" see", 0.9f, " sea" to 0.05f), token(" it", 0.99f))
        assertEquals(emptyList<UnsureSpan>(), UnsureWords.find("see it", emptyList(), tokens))
    }

    @Test
    fun lowProbabilitySuggestionsJoinTheBeamsOnTheSameWord() {
        val tokens = listOf(token(" see", 0.4f, " C" to 0.2f, " sea" to 0.2f), token(" it", 0.99f))
        assertEquals(
            listOf(UnsureSpan(0, 3, listOf("sea", "C"))),
            UnsureWords.find("see it", listOf("sea it"), tokens)
        )
    }

    @Test
    fun anUnsurePunctuationMarkDoesNotFlagTheWordBeforeIt() {
        val tokens = listOf(token(" creek", 0.9f), token(",", 0.43f, " and" to 0.53f), token(" and", 0.99f))
        assertEquals(emptyList<UnsureSpan>(), UnsureWords.find("creek, and", emptyList(), tokens))
    }
}
