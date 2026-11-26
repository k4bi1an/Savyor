package com.savyor.app.data.remote

import android.content.Context
import android.content.SharedPreferences
import com.savyor.app.data.local.entity.ReelEntity

data class StageLatencyAverages(
    val avgYtDlpMs: Long = 6_000L,
    val avgAiMs: Long = 12_000L,
    val avgFramesMs: Long = 2_000L
)

/**
 * Tracks rolling per-stage latency averages locally so the processing progress ring
 * advances at a realistic pace calibrated to the user's device and connection speed.
 */
object StageLatencyTracker {

    private const val PREFS_NAME = "savyor_stage_latencies"
    private const val KEY_YTDLP_MS = "avg_ytdlp_ms"
    private const val KEY_AI_MS = "avg_ai_ms"
    private const val KEY_FRAMES_MS = "avg_frames_ms"
    private const val KEY_SAMPLES = "sample_count"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAverages(context: Context): StageLatencyAverages {
        val sp = prefs(context)
        return StageLatencyAverages(
            avgYtDlpMs = sp.getLong(KEY_YTDLP_MS, 6_000L).coerceIn(1_500L, 45_000L),
            avgAiMs = sp.getLong(KEY_AI_MS, 12_000L).coerceIn(3_000L, 60_000L),
            avgFramesMs = sp.getLong(KEY_FRAMES_MS, 2_000L).coerceIn(500L, 15_000L)
        )
    }

    fun recordCompletion(
        context: Context,
        ytDlpMs: Long,
        aiMs: Long,
        framesMs: Long
    ) {
        val sp = prefs(context)
        val prevCount = sp.getInt(KEY_SAMPLES, 0).coerceAtLeast(0)
        val alpha = if (prevCount == 0) 1.0 else 0.35
        val current = getAverages(context)

        val nextYt = ((1.0 - alpha) * current.avgYtDlpMs + alpha * ytDlpMs.coerceAtLeast(500L)).toLong()
        val nextAi = ((1.0 - alpha) * current.avgAiMs + alpha * aiMs.coerceAtLeast(1_000L)).toLong()
        val nextFrames = ((1.0 - alpha) * current.avgFramesMs + alpha * framesMs.coerceAtLeast(250L)).toLong()

        sp.edit()
            .putLong(KEY_YTDLP_MS, nextYt)
            .putLong(KEY_AI_MS, nextAi)
            .putLong(KEY_FRAMES_MS, nextFrames)
            .putInt(KEY_SAMPLES, (prevCount + 1).coerceAtMost(1000))
            .apply()
    }

    fun computeRollingFromReels(reels: List<ReelEntity>): StageLatencyAverages {
        val recent = reels.filter { it.totalProcessingDurationMs != null }.take(15)
        if (recent.isEmpty()) return StageLatencyAverages()
        val yt = recent.mapNotNull { it.ytDlpDurationMs }.average().takeIf { !it.isNaN() }?.toLong() ?: 6_000L
        val ai = recent.mapNotNull { it.aiAnalysisDurationMs }.average().takeIf { !it.isNaN() }?.toLong() ?: 12_000L
        val fr = recent.mapNotNull { it.frameExtractDurationMs }.average().takeIf { !it.isNaN() }?.toLong() ?: 2_000L
        return StageLatencyAverages(yt, ai, fr)
    }
}
