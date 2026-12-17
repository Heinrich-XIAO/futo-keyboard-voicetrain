package org.futo.inputmethod.latin.voicetrain

import org.junit.Assert.assertEquals
import org.junit.Test

class UploadSelectionTest {
    private val labels = mapOf("a" to "EDITED", "b" to "PENDING", "c" to "UNEDITED", "d" to "LOST")

    @Test
    fun sendsFinishedSamplesThatAreNotUploadedYet() {
        val files = listOf("a.json", "a.wav", "b.json", "b.wav", "c.json", "c.wav", "c.uploaded", "d.json", "d.wav")
        assertEquals(listOf("a", "d"), finishedNotUploaded(files) { labels[it] })
    }

    @Test
    fun skipsSamplesMissingAudioOrUnreadable() {
        val files = listOf("a.json", "c.json.tmp", "e.json", "e.wav")
        assertEquals(emptyList<String>(), finishedNotUploaded(files) { labels[it] })
    }
}
