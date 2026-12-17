package org.futo.voiceinput.shared.types

const val RECOGNITION_SAMPLE_RATE = 16000

data class TranscriptToken(val text: String, val p: Float)

/** [alternatives] are the texts of the other beams, best first. */
class InferenceOutput(
    val text: String,
    val tokens: List<TranscriptToken>,
    val alternatives: List<String> = emptyList()
)

/** [samples] is the 16 kHz mono audio (-1..1) the model consumed; it is shared, not copied. */
class RecognitionResult(
    val text: String,
    val tokens: List<TranscriptToken>,
    val samples: FloatArray,
    val alternatives: List<String> = emptyList()
)
