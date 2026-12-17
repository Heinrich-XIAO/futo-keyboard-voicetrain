package org.futo.inputmethod.latin.voicetrain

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
}
