package org.futo.inputmethod.latin.voicetrain

import org.junit.Assert.assertEquals
import org.junit.Test

class UploadSelectionTest {
    @Test
    fun sendsReadySamplesThatAreNotUploadedYet() {
        val files = listOf("a.json", "a.wav", "b.json", "b.wav", "c.json", "c.wav", "c.uploaded", "d.json", "d.wav")
        assertEquals(listOf("a", "d"), finishedNotUploaded(files) { it != "b" })
    }

    @Test
    fun skipsSamplesMissingAudioOrHalfWritten() {
        val files = listOf("a.json", "c.json.tmp", "c.wav")
        assertEquals(emptyList<String>(), finishedNotUploaded(files) { true })
    }
}
