package org.futo.inputmethod.latin.voicetrain

import org.junit.Assert.assertEquals
import org.junit.Test

class DictationOutcomeTest {
    private fun resolve(before: String, committed: String, after: String, snapshot: String?) =
        DictationOutcomes.resolve(DictationInsertion(before, committed, after), snapshot)

    @Test
    fun uneditedDictationIsUnedited() {
        assertEquals(
            DictationOutcome.Unedited("see you at noon"),
            resolve("", "see you at noon", "", "see you at noon")
        )
    }

    @Test
    fun oneWordFixIsEditedWithTheCorrectedRegion() {
        assertEquals(
            DictationOutcome.Edited("Meet me at the station"),
            resolve("", "Meet me at the nation", "", "Meet me at the station")
        )
    }

    @Test
    fun textAroundTheInsertionIsStripped() {
        assertEquals(
            DictationOutcome.Unedited(" running late"),
            resolve("Sorry, I'm", " running late", " today.", "Sorry, I'm running late today.")
        )
    }

    @Test
    fun textTypedNextToTheDictationAfterwardCountsAsAnEdit() {
        assertEquals(
            DictationOutcome.Edited("Hey, running late today. Bye"),
            resolve("", "running late today.", "", "Hey, running late today. Bye")
        )
    }

    @Test
    fun editInsideKnownContextKeepsOnlyTheDictatedRegion() {
        assertEquals(
            DictationOutcome.Edited(" running very late"),
            resolve("Sorry, I'm", " running late", " today.", "Sorry, I'm running very late today.")
        )
    }

    @Test
    fun fieldClearedAfterSendFinalizesWithThePreviousSnapshot() {
        val step = DictationOutcomes.observe("On my way", "")
        assertEquals(SnapshotStep.FinalizeWith("On my way"), step)
        val snapshot = (step as SnapshotStep.FinalizeWith).snapshot
        assertEquals(DictationOutcome.Unedited("On my way"), resolve("", "On my way", "", snapshot))
    }

    @Test
    fun emptyFieldWithoutAnEarlierSnapshotIsKept() {
        assertEquals(SnapshotStep.Keep(""), DictationOutcomes.observe(null, ""))
        assertEquals(SnapshotStep.Keep("abc"), DictationOutcomes.observe("ab", "abc"))
    }

    @Test
    fun wholeRewriteIsEditedWithTheNewText() {
        assertEquals(
            DictationOutcome.Edited("Call me tomorrow instead"),
            resolve("", "Coal meat tomato in bed", "", "Call me tomorrow instead")
        )
    }

    @Test
    fun overlappingContextDoesNotEatTheDictation() {
        assertEquals(
            DictationOutcome.Unedited("ha"),
            resolve("ha", "ha", "ha", "hahaha")
        )
    }

    @Test
    fun deletedDictationIsEditedToEmpty() {
        assertEquals(DictationOutcome.Edited(""), resolve("Hi ", "there", "!", "Hi !"))
    }

    @Test
    fun neverReadFieldIsLost() {
        assertEquals(DictationOutcome.Lost, resolve("a", "b", "c", null))
        assertEquals(DictationLabel.LOST, resolve("a", "b", "c", null).label)
    }
}
