package org.futo.inputmethod.latin.voicetrain

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import org.futo.inputmethod.latin.uix.SAVE_DICTATIONS_FOR_TRAINING
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.utils.InputTypeUtils
import org.futo.voiceinput.shared.types.RECOGNITION_SAMPLE_RATE
import org.futo.voiceinput.shared.types.RecognitionResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Turns dictations into training samples. At most one sample is pending at a time: it is written
 * as PENDING at commit, then the field is watched until the user moves on, and the sample is
 * rewritten with the label its final text earns.
 */
class DictationCapture(private val service: InputMethodService) {
    internal data class FieldKey(val packageName: String, val fieldId: Int)

    /** The field around the insertion point when a dictation started, before any partial text. */
    class Start internal constructor(
        internal val field: FieldKey,
        internal val textBefore: String,
        internal val textAfter: String
    )

    private class Pending(val sample: DictationSample, val field: FieldKey) {
        var snapshot: String? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var pending: Pending? = null
    private var readIntervalMs = MIN_READ_INTERVAL_MS
    private var readScheduled = false
    private val readField = Runnable {
        readScheduled = false
        refreshSnapshot()
    }

    fun begin(): Start? {
        refreshSnapshot()
        finalizePending()

        if (!service.getSetting(SAVE_DICTATIONS_FOR_TRAINING)) return null
        val editorInfo = service.currentInputEditorInfo ?: return null
        if (!allowsCapture(editorInfo)) return null
        val ic = service.currentInputConnection ?: return null

        return Start(
            field = editorInfo.fieldKey(),
            textBefore = ic.getTextBeforeCursor(MAX_FIELD_CHARS, 0)?.toString() ?: return null,
            textAfter = ic.getTextAfterCursor(MAX_FIELD_CHARS, 0)?.toString() ?: return null
        )
    }

    fun committed(start: Start, result: RecognitionResult, committedText: String) {
        if (result.text.isBlank() || committedText.isBlank()) return
        finalizePending()

        val now = System.currentTimeMillis()
        val sample = DictationSample(
            id = ID_FORMAT.format(Date(now)),
            createdAtMs = now,
            durationMs = result.samples.size * 1000L / RECOGNITION_SAMPLE_RATE,
            sampleRate = RECOGNITION_SAMPLE_RATE,
            modelOutput = result.text,
            tokens = result.tokens,
            alternatives = result.alternatives,
            packageName = start.field.packageName,
            insertion = DictationInsertion(start.textBefore, committedText, start.textAfter)
        )
        pending = Pending(sample, start.field)
        VoiceTrainStore.save(service, sample, result.samples)
        scheduleRead(0L)
    }

    fun onSelectionChanged() {
        if (pending != null) scheduleRead(readIntervalMs)
    }

    fun onStartInput(editorInfo: EditorInfo?, restarting: Boolean) {
        val current = pending ?: return
        val sameField = restarting && editorInfo?.fieldKey() == current.field
        if (!sameField) finalizePending()
    }

    /** Input finished, the keyboard hid, or the service is going away. */
    fun onInputEnded() {
        finalizePending()
    }

    private fun scheduleRead(delayMs: Long) {
        if (readScheduled) return
        readScheduled = true
        handler.postDelayed(readField, delayMs)
    }

    private fun refreshSnapshot() {
        val current = pending ?: return

        val startedAt = SystemClock.uptimeMillis()
        val fieldText = readFieldText()
        // A slow editor gets read less often, so watching it never stalls typing.
        readIntervalMs = maxOf(MIN_READ_INTERVAL_MS, (SystemClock.uptimeMillis() - startedAt) * 4)

        if (fieldText == null) return
        when (val step = DictationOutcomes.observe(current.snapshot, fieldText)) {
            is SnapshotStep.Keep -> current.snapshot = step.snapshot
            is SnapshotStep.FinalizeWith -> {
                current.snapshot = step.snapshot
                finalizePending()
            }
        }
    }

    private fun finalizePending() {
        val current = pending ?: return
        pending = null
        handler.removeCallbacks(readField)
        readScheduled = false

        val outcome = DictationOutcomes.resolve(current.sample.insertion, current.snapshot)
        VoiceTrainStore.update(
            service,
            current.sample.copy(finalFieldText = current.snapshot, outcome = outcome)
        )
        VoiceTrainUpload.sync(service)
    }

    private fun readFieldText(): String? {
        val ic = service.currentInputConnection ?: return null

        val request = ExtractedTextRequest().apply {
            hintMaxChars = MAX_FIELD_CHARS
            hintMaxLines = Int.MAX_VALUE
        }
        val extracted = ic.getExtractedText(request, 0)
        if (extracted != null && extracted.text != null && extracted.startOffset == 0) {
            return extracted.text.toString()
        }

        val before = ic.getTextBeforeCursor(MAX_FIELD_CHARS, 0) ?: return null
        val selected = ic.getSelectedText(0) ?: ""
        val after = ic.getTextAfterCursor(MAX_FIELD_CHARS, 0) ?: return null
        return "$before$selected$after"
    }

    private fun EditorInfo.fieldKey() = FieldKey(packageName ?: "", fieldId)

    private fun allowsCapture(editorInfo: EditorInfo): Boolean {
        val inputType = editorInfo.inputType
        val isPassword = InputTypeUtils.isPasswordInputType(inputType) ||
                InputTypeUtils.isVisiblePasswordInputType(inputType)
        val noLearning = editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        return !isPassword && !noLearning
    }

    private companion object {
        const val MAX_FIELD_CHARS = 20000
        const val MIN_READ_INTERVAL_MS = 300L
        val ID_FORMAT = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US)
    }
}
