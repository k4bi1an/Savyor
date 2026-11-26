package com.savyor.app.data.remote

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.gson.Gson
import com.savyor.app.BuildConfig
import com.savyor.app.data.local.EncryptedSettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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
    val totalProcessingDurationMs: Long?
)

/**
 * Privacy-safe anonymous diagnostics hook.
 * Strictly sends ONLY error codes, model fallbacks, and stage timings —
 * NEVER Reel URLs, titles, notes, transcripts, or API keys.
 * Remains a silent no-op when [TELEMETRY_ENDPOINT_URL] is blank or user opts out.
 */
object AnonymousTelemetryReporter {

    private const val TAG = "AnonymousTelemetry"

    /**
     * Configure a collector endpoint URL here when ready; blank = safe no-op.
     */
    const val TELEMETRY_ENDPOINT_URL = ""

    private val gson = Gson()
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

    suspend fun reportIfEnabled(
        context: Context,
        payload: AnonymousDiagnosticPayload,
        endpointOverride: String = TELEMETRY_ENDPOINT_URL
    ): Boolean = withContext(Dispatchers.IO) {
        val settings = EncryptedSettingsManager(context)
        if (!settings.shareAnonymousDiagnostics) return@withContext false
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
