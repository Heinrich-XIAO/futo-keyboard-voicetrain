package org.futo.inputmethod.latin.voicetrain

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.uix.VOICETRAIN_UPLOAD_URL
import org.futo.inputmethod.latin.uix.dataStore
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

sealed class UploadReport {
    object NotConfigured : UploadReport()
    data class Done(val sent: Int) : UploadReport()
    data class Failed(val sent: Int, val error: String) : UploadReport()
}

/** Ids whose label is final and that have not reached the server yet, oldest first. */
internal fun finishedNotUploaded(fileNames: Collection<String>, labelOf: (String) -> String?): List<String> {
    val names = fileNames.toSet()
    return names
        .filter { it.endsWith(".json") }
        .map { it.removeSuffix(".json") }
        .filter { "$it.wav" in names && "$it$UPLOADED_SUFFIX" !in names }
        .filter { id -> labelOf(id).let { it != null && it != DictationLabel.PENDING.name } }
        .sorted()
}

internal const val UPLOADED_SUFFIX = ".uploaded"

/**
 * Sends finished samples to the URL in settings. The server overwrites by id, so a sample sent
 * twice after a crash is harmless; a failure stops the run and the next run retries.
 */
object VoiceTrainUpload {
    private val uploader = Executors.newSingleThreadExecutor()
    private val queued = AtomicBoolean(false)

    /** Starts a background run unless one is already waiting to start. */
    fun sync(context: Context) {
        if (!queued.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        uploader.execute {
            queued.set(false)
            run(appContext)
        }
    }

    /** Runs now and waits for the result. Call off the main thread. */
    fun syncNow(context: Context): UploadReport {
        val appContext = context.applicationContext
        return uploader.submit(Callable { run(appContext) }).get()
    }

    private fun run(context: Context): UploadReport {
        val url = runBlocking { context.dataStore.data.first()[VOICETRAIN_UPLOAD_URL.key] }
            ?.trim().orEmpty()
        if (url.isEmpty()) return UploadReport.NotConfigured

        var sent = 0
        for (id in VoiceTrainStore.idsToUpload(context)) {
            val sample = VoiceTrainStore.readForUpload(context, id) ?: continue
            val error = post(url, id, sample.first, sample.second)
            if (error != null) return UploadReport.Failed(sent, error)
            VoiceTrainStore.markUploaded(context, id)
            sent++
        }
        return UploadReport.Done(sent)
    }

    /** Returns null on success, or what went wrong. */
    private fun post(url: String, id: String, json: String, wav: ByteArray): String? {
        val body = JSONObject()
            .put("id", id)
            .put("json", json)
            .put("wav", Base64.encodeToString(wav, Base64.NO_WRAP))
            .toString()
            .toByteArray()

        return try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                // Apps Script answers a POST with a redirect to its output, which must be fetched with GET.
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(body.size)
            }
            connection.outputStream.use { it.write(body) }
            var reply = connection.readReply()

            if (reply.code in 300..399) {
                val location = reply.location ?: return "Redirect without a location"
                val redirected = (URL(location).openConnection() as HttpURLConnection).apply {
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                }
                reply = redirected.readReply()
            }

            val code = reply.code
            if (code !in 200..299) return "HTTP $code"
            val parsed = runCatching { JSONObject(reply.body) }.getOrNull() ?: return "Unexpected reply from server"
            if (parsed.optBoolean("ok")) null else parsed.optString("error").ifEmpty { "Server refused the sample" }
        } catch (e: IOException) {
            e.message ?: e.javaClass.simpleName
        }
    }

    private class Reply(val code: Int, val body: String, val location: String?)

    private fun HttpURLConnection.readReply(): Reply {
        try {
            val code = responseCode
            val stream = if (code >= 400) errorStream else inputStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return Reply(code, body, getHeaderField("Location"))
        } finally {
            disconnect()
        }
    }

    private const val TIMEOUT_MS = 60_000
}
