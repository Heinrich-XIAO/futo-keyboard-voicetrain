package org.futo.voiceinput.shared

import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.AudioRecord
import android.util.Log
import kotlinx.coroutines.delay
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val SAMPLE_RATE = 16000
private const val TEST_TAG = "VoiceTrainTest"
private const val TEST_INPUT_NAME = "voicetrain-test-input.wav"

internal sealed interface SampleSource {
    fun start()

    /**
     * Fills [samples] and returns how many were written. When [blocking] is false and no samples
     * are ready yet, returns 0 at once.
     */
    suspend fun read(samples: ShortArray, blocking: Boolean): Int

    fun stop()
    fun release()

    class Microphone(private val recorder: AudioRecord) : SampleSource {
        override fun start() = recorder.startRecording()

        override suspend fun read(samples: ShortArray, blocking: Boolean): Int = recorder.read(
            samples, 0, samples.size,
            if (blocking) AudioRecord.READ_BLOCKING else AudioRecord.READ_NON_BLOCKING
        )

        override fun stop() = recorder.stop()
        override fun release() = recorder.release()
    }

    /**
     * Debug-only stand-in for the microphone: plays back [pcm] in real time, then silence forever,
     * so voice activity detection ends the dictation the same way it does for a speaker.
     */
    class TestFile(private val pcm: ShortArray) : SampleSource {
        private var position = 0
        private var startedAtNanos = 0L
        private var delivered = 0L

        override fun start() {
            startedAtNanos = System.nanoTime()
        }

        override suspend fun read(samples: ShortArray, blocking: Boolean): Int {
            val readyAtNanos = startedAtNanos + (delivered + samples.size) * 1_000_000_000L / SAMPLE_RATE
            val waitNanos = readyAtNanos - System.nanoTime()
            if (waitNanos > 0) {
                if (!blocking) return 0
                delay((waitNanos + 999_999) / 1_000_000)
            }
            delivered += samples.size

            val fromFile = (pcm.size - position).coerceIn(0, samples.size)
            pcm.copyInto(samples, 0, position, position + fromFile)
            samples.fill(0, fromFile, samples.size)
            position += fromFile
            return samples.size
        }

        override fun stop() {}
        override fun release() {}
    }
}

/**
 * Chooses the sample source for one recording. Debuggable builds take their audio from
 * [TEST_INPUT_NAME] in the app's external files dir when that file exists, so voice input can be
 * tested end to end on an emulator without a microphone.
 */
@Throws(SecurityException::class)
internal fun openSampleSource(context: Context, createMicrophone: () -> AudioRecord): SampleSource {
    val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    val testFile = if (debuggable) context.getExternalFilesDir(null)?.let { File(it, TEST_INPUT_NAME) } else null

    if (testFile != null && testFile.exists()) {
        try {
            val pcm = parsePcm16kMonoWav(testFile.readBytes())
            Log.i(
                TEST_TAG,
                "Using test input ${testFile.absolutePath}: ${pcm.size} samples, " +
                    "%.2f s".format(pcm.size / SAMPLE_RATE.toFloat())
            )
            return SampleSource.TestFile(pcm)
        } catch (e: IllegalArgumentException) {
            Log.e(TEST_TAG, "Ignoring test input ${testFile.absolutePath}: ${e.message}")
        }
    }

    return SampleSource.Microphone(createMicrophone())
}

@Throws(IllegalArgumentException::class)
internal fun parsePcm16kMonoWav(bytes: ByteArray): ShortArray {
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    fun fourCC(at: Int) = String(bytes, at, 4, Charsets.US_ASCII)

    require(bytes.size >= 12 && fourCC(0) == "RIFF" && fourCC(8) == "WAVE") { "not a RIFF/WAVE file" }

    var formatChecked = false
    var offset = 12
    while (offset + 8 <= bytes.size) {
        val id = fourCC(offset)
        val declaredSize = buf.getInt(offset + 4).toLong() and 0xFFFFFFFFL
        val body = offset + 8
        val size = minOf(declaredSize, (bytes.size - body).toLong()).toInt()

        when (id) {
            "fmt " -> {
                require(size >= 16) { "fmt chunk too short" }
                val formatTag = buf.getShort(body).toInt() and 0xFFFF
                val channels = buf.getShort(body + 2).toInt()
                val rate = buf.getInt(body + 4)
                val bits = buf.getShort(body + 14).toInt()
                require(formatTag == 1 && channels == 1 && rate == SAMPLE_RATE && bits == 16) {
                    "need PCM 16000 Hz mono 16-bit, got format=$formatTag channels=$channels rate=$rate bits=$bits"
                }
                formatChecked = true
            }
            "data" -> {
                require(formatChecked) { "data chunk before fmt chunk" }
                val pcm = ShortArray(size / 2)
                ByteBuffer.wrap(bytes, body, pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
                return pcm
            }
        }

        offset = body + size + (size and 1)
    }

    throw IllegalArgumentException(if (formatChecked) "no data chunk" else "no fmt chunk")
}
