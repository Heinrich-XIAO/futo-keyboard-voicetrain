package org.futo.inputmethod.latin.voicetrain

enum class DictationLabel { PENDING, UNEDITED, EDITED, LOST }

sealed class DictationOutcome(val label: DictationLabel) {
    object Lost : DictationOutcome(DictationLabel.LOST)
    data class Unedited(val finalText: String) : DictationOutcome(DictationLabel.UNEDITED)
    data class Edited(val finalText: String) : DictationOutcome(DictationLabel.EDITED)
}

/** The field as it stood around the insertion point, and what the dictation typed there. */
data class DictationInsertion(
    val textBefore: String,
    val committedText: String,
    val textAfter: String
)

sealed class SnapshotStep {
    data class Keep(val snapshot: String) : SnapshotStep()

    /** The field emptied after holding text, so the message was most likely sent. */
    data class FinalizeWith(val snapshot: String) : SnapshotStep()
}

object DictationOutcomes {
    fun observe(previousSnapshot: String?, fieldText: String): SnapshotStep =
        if (fieldText.isEmpty() && !previousSnapshot.isNullOrEmpty()) {
            SnapshotStep.FinalizeWith(previousSnapshot)
        } else {
            SnapshotStep.Keep(fieldText)
        }

    /**
     * The dictated region is what remains of [snapshot] after removing the longest prefix it
     * shares with the text that was before the insertion point and the longest suffix it shares
     * with the text that was after it. A null snapshot means the field was never read.
     */
    fun resolve(insertion: DictationInsertion, snapshot: String?): DictationOutcome {
        if (snapshot == null) return DictationOutcome.Lost

        val prefixLength = snapshot.commonPrefixWith(insertion.textBefore).length
        val rest = snapshot.substring(prefixLength)
        val suffixLength = rest.commonSuffixWith(insertion.textAfter).length
        val finalText = rest.substring(0, rest.length - suffixLength)

        return if (finalText == insertion.committedText) {
            DictationOutcome.Unedited(finalText)
        } else {
            DictationOutcome.Edited(finalText)
        }
    }
}
