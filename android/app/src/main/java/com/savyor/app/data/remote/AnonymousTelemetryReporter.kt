package com.savyor.app.data.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.savyor.app.BuildConfig
import com.savyor.app.data.local.EncryptedSettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AnonymousDiagnosticPayload(
    val appVersion: String,
    val sdkInt: Int,
    val stageFailed: String?,
    val errorCode: String?,
    val modelUsed: String?,
    val ytDlpDurationMs: Long?,
    val aiAnalysisDurationMs: Long?,
    val frameExtractDurationMs: Long?,
    val totalProcessingDurationMs: Long?,
    val recordedAtEpochMs: Long = System.currentTimeMillis()
)

/**
 * Privacy-safe anonymous diagnostics reporter & local ring-buffer collector.
 * Strictly records ONLY error codes, model fallbacks, and stage timings —
 * NEVER Reel URLs, titles, notes, transcripts, or API keys.
 *
 * When [TELEMETRY_ENDPOINT_URL] is configured (via local.properties DIAGNOSTICS_ENDPOINT_URL),
 * reports are POSTed automatically. Otherwise events are buffered locally so the user
 * can 1-tap submit the scrubbed bundle via GitHub Issues or Share Sheet.
 */
object AnonymousTelemetryReporter {

    private const val TAG = "AnonymousTelemetry"
    private const val LOCAL_BUFFER_FILE = "anonymous_diagnostics_queue.json"
    private const val MAX_BUFFERED_EVENTS = 50
    private const val GITHUB_NEW_ISSUE_URL = "https://github.com/k4bi1an/Savyor/issues/new"

    val TELEMETRY_ENDPOINT_URL: String = BuildConfig.DIAGNOSTICS_ENDPOINT_URL

    private val gson = Gson()
    private val prettyGson = GsonBuilder().setPrettyPrinting().create()
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    fun buildPayload(
        stageFailed: String? = null,
        errorCode: String? = null,
        modelUsed: String? = null,
        ytDlpDurationMs: Long? = null,
        aiAnalysisDurationMs: Long? = null,
        frameExtractDurationMs: Long? = null,
        totalProcessingDurationMs: Long? = null
    ): AnonymousDiagnosticPayload = AnonymousDiagnosticPayload(
        appVersion = BuildConfig.VERSION_NAME,
        sdkInt = Build.VERSION.SDK_INT,
        stageFailed = stageFailed?.take(40),
        errorCode = errorCode?.take(80),
        modelUsed = modelUsed?.take(40),
        ytDlpDurationMs = ytDlpDurationMs,
        aiAnalysisDurationMs = aiAnalysisDurationMs,
        frameExtractDurationMs = frameExtractDurationMs,
        totalProcessingDurationMs = totalProcessingDurationMs
    )

    fun hasRemoteCollector(): Boolean = TELEMETRY_ENDPOINT_URL.isNotBlank()

    fun getBufferedEventsCount(context: Context): Int = readBufferedEvents(context).size

    fun readBufferedEvents(context: Context): List<AnonymousDiagnosticPayload> {
        val file = File(context.applicationContext.filesDir, LOCAL_BUFFER_FILE)
        if (!file.exists() || file.length() <= 0L) return emptyList()
        return runCatching {
            val type = object : TypeToken<List<AnonymousDiagnosticPayload>>() {}.type
            gson.fromJson<List<AnonymousDiagnosticPayload>>(file.readText(), type).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun appendToBuffer(context: Context, payload: AnonymousDiagnosticPayload) {
        runCatching {
            val file = File(context.applicationContext.filesDir, LOCAL_BUFFER_FILE)
            val updated = (readBufferedEvents(context) + payload).takeLast(MAX_BUFFERED_EVENTS)
            file.writeText(gson.toJson(updated))
        }
    }

    fun clearBuffer(context: Context) {
        runCatching {
            File(context.applicationContext.filesDir, LOCAL_BUFFER_FILE).delete()
        }
    }

    fun buildScrubbedReportMarkdown(context: Context): String {
        val events = readBufferedEvents(context)
        return buildString {
            appendLine("## Savyor Anonymous Diagnostics")
            appendLine("- App: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            appendLine("- Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("- Events recorded: ${events.size}")
            appendLine()
            appendLine("```json")
            appendLine(prettyGson.toJson(events.takeLast(20)))
            appendLine("```")
        }
    }

    fun launchGitHubIssueReport(context: Context): Boolean {
        return runCatching {
            val title = URLEncoder.encode("Anonymous Diagnostics v${BuildConfig.VERSION_NAME}", "UTF-8")
            val body = URLEncoder.encode(buildScrubbedReportMarkdown(context), "UTF-8")
            val uri = Uri.parse("$GITHUB_NEW_ISSUE_URL?title=$title&body=$body")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    suspend fun reportIfEnabled(
        context: Context,
        payload: AnonymousDiagnosticPayload,
        endpointOverride: String = TELEMETRY_ENDPOINT_URL
    ): Boolean = withContext(Dispatchers.IO) {
        val settings = EncryptedSettingsManager(context)
        if (!settings.shareAnonymousDiagnostics) return@withContext false

        // Always record locally so user can inspect or submit diagnostics even without a remote endpoint
        appendToBuffer(context, payload)

        if (endpointOverride.isBlank()) return@withContext false

        runCatching {
            val bodyJson = gson.toJson(payload)
            val request = Request.Builder()
                .url(endpointOverride)
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(request).execute().use { resp ->
                resp.isSuccessful
            }
        }.onFailure { err ->
            Log.d(TAG, "Anonymous diagnostic send skipped/failed: ${err.message}")
        }.getOrDefault(false)
    }
}
