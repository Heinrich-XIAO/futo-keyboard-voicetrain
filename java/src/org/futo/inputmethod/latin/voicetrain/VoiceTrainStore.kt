package org.futo.inputmethod.latin.voicetrain

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.futo.voiceinput.shared.types.TranscriptToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class DictationSample(
    val id: String,
    val createdAtMs: Long,
    val durationMs: Long,
    val sampleRate: Int,
    val modelOutput: String,
    val tokens: List<TranscriptToken>,
    /** The other beams' texts, best first. */
    val alternatives: List<String>,
    val packageName: String,
    val insertion: DictationInsertion,
    val finalFieldText: String? = null,
    /** Null while the user's edits are still being watched. */
    val outcome: DictationOutcome? = null
)

data class VoiceTrainStats(val sampleCount: Int, val uploadedCount: Int, val totalBytes: Long)

/**
 * Owns the voicetrain folder. Every file operation runs on one writer thread, so the PENDING
 * row written at commit can never land after the finalized row that replaces it.
 */
object VoiceTrainStore {
    private val writer = Executors.newSingleThreadExecutor()

    private fun directory(context: Context): File? =
        context.getExternalFilesDir(null)?.let { File(it, "voicetrain") }

    fun save(context: Context, sample: DictationSample, samples: FloatArray) {
        val dir = directory(context) ?: return
        writer.execute {
            dir.mkdirs()
            writeAtomically(File(dir, "${sample.id}.wav"), wavBytes(samples, sample.sampleRate))
            writeJson(dir, sample)
        }
    }

    fun update(context: Context, sample: DictationSample) {
        val dir = directory(context) ?: return
        writer.execute {
            if (File(dir, "${sample.id}.wav").exists()) {
                writeJson(dir, sample)
                // The row changed, so a copy already on the server is out of date.
                File(dir, "${sample.id}$UPLOADED_SUFFIX").delete()
            }
        }
    }

    fun stats(context: Context): VoiceTrainStats = onWriter {
        val files = directory(context)?.listFiles().orEmpty()
        VoiceTrainStats(
            sampleCount = files.count { it.name.endsWith(".json") },
            uploadedCount = files.count { it.name.endsWith(UPLOADED_SUFFIX) },
            totalBytes = files.sumOf { it.length() }
        )
    }

    fun idsToUpload(context: Context): List<String> = onWriter {
        val dir = directory(context) ?: return@onWriter emptyList()
        val staleBefore = System.currentTimeMillis() - STALE_PENDING_MS
        finishedNotUploaded(dir.list().orEmpty().toList()) { id ->
            val json = File(dir, "$id.json")
            val label = runCatching { JSONObject(json.readText()).optString("label") }.getOrNull()
            // A PENDING row left by a crash never gets a label; send it once it is clearly abandoned.
            label != null && (label != DictationLabel.PENDING.name || json.lastModified() < staleBefore)
        }
    }

    /** The JSON text and WAV bytes of one sample, or null if it was deleted meanwhile. */
    fun readForUpload(context: Context, id: String): Pair<String, ByteArray>? = onWriter {
        val dir = directory(context) ?: return@onWriter null
        runCatching { File(dir, "$id.json").readText() to File(dir, "$id.wav").readBytes() }.getOrNull()
    }

    fun markUploaded(context: Context, id: String) = onWriter {
        val dir = directory(context) ?: return@onWriter
        if (File(dir, "$id.json").exists()) File(dir, "$id$UPLOADED_SUFFIX").createNewFile()
    }

    fun deleteAll(context: Context) = onWriter {
        directory(context)?.listFiles()?.forEach { it.delete() }
    }

    /** Zips every sample into the cache dir and returns a share intent for it, or null when there is nothing to export. */
    fun export(context: Context): Intent? = onWriter {
        val files = directory(context)?.listFiles()?.filter { it.name.endsWith(".json") || it.name.endsWith(".wav") }.orEmpty()
        if (files.isEmpty()) return@onWriter null

        val exportDir = File(context.cacheDir, EXPORT_DIR).apply { deleteRecursively(); mkdirs() }
        val zip = File(exportDir, "voicetrain.zip")
        ZipOutputStream(FileOutputStream(zip)).use { out ->
            files.sortedBy { it.name }.forEach { file ->
                out.putNextEntry(ZipEntry("voicetrain/${file.name}"))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.voicetrain", zip)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(send, null)
    }

    // Must match the cache-path in res/xml/voicetrain_paths.xml.
    private const val EXPORT_DIR = "voicetrain-export"
    private const val STALE_PENDING_MS = 60 * 60 * 1000L

    private fun <T> onWriter(block: () -> T): T = writer.submit(Callable { block() }).get()

    private fun writeJson(dir: File, sample: DictationSample) {
        writeAtomically(File(dir, "${sample.id}.json"), toJson(sample).toString(2).toByteArray())
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    private fun toJson(sample: DictationSample): JSONObject {
        val outcome = sample.outcome
        val finalText = when (outcome) {
            is DictationOutcome.Unedited -> outcome.finalText
            is DictationOutcome.Edited -> outcome.finalText
            DictationOutcome.Lost, null -> null
        }

        return JSONObject().apply {
            put("id", sample.id)
            put("createdAtMs", sample.createdAtMs)
            put("durationMs", sample.durationMs)
            put("sampleRate", sample.sampleRate)
            put("modelOutput", sample.modelOutput)
            put("committedText", sample.insertion.committedText)
            put("tokens", JSONArray().apply {
                sample.tokens.forEach { token ->
                    put(JSONObject().put("text", token.text).put("p", token.p.toDouble()).put("alt", JSONArray().apply {
                        token.alternatives.forEach { put(JSONObject().put("text", it.text).put("p", it.p.toDouble())) }
                    }))
                }
            })
            put("alternatives", JSONArray(sample.alternatives))
            put("packageName", sample.packageName)
            put("textBefore", sample.insertion.textBefore)
            put("textAfter", sample.insertion.textAfter)
            put("finalFieldText", sample.finalFieldText ?: JSONObject.NULL)
            put("finalText", finalText ?: JSONObject.NULL)
            put("label", (outcome?.label ?: DictationLabel.PENDING).name)
        }
    }

    private fun wavBytes(samples: FloatArray, sampleRate: Int): ByteArray {
        val dataBytes = samples.size * 2
        val buffer = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataBytes)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1)
        buffer.putShort(1)
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2)
        buffer.putShort(2)
        buffer.putShort(16)
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataBytes)
        samples.forEach { buffer.putShort((it.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()) }
        return buffer.array()
    }
}
