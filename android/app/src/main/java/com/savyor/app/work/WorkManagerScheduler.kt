package com.savyor.app.work

import android.content.Context
import android.util.Log
import androidx.work.*
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.PlatformUrlParser
import com.savyor.app.data.remote.SourcePlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

sealed class EnqueueResult {
    data class Success(
        val shortcode: String,
        val isNew: Boolean,
        val platform: SourcePlatform = SourcePlatform.INSTAGRAM
    ) : EnqueueResult()
    data class InvalidUrl(val message: String) : EnqueueResult()
    data class Error(val message: String) : EnqueueResult()
}

class WorkManagerScheduler(private val context: Context) {

    companion object {
        private const val TAG = "WorkManagerScheduler"
        private val INSTAGRAM_MEDIA_PATTERN = Pattern.compile(
            """https?://(?:www\.|m\.)?instagram\.com/(reel|p|reels)/([A-Za-z0-9_-]+)""",
            Pattern.CASE_INSENSITIVE
        )

        fun extractShortcode(text: String): String? {
            val matcher = INSTAGRAM_MEDIA_PATTERN.matcher(text)
            return if (matcher.find()) matcher.group(2) else null
        }

        /**
         * Normalizes any Instagram /reel/, /reels/, or /p/ URL, preserving `/p/` vs `/reel/`
         * while stripping query tracking params like `?avpt=...`, `?igsh=...`.
         */
        fun normalizeInstagramUrl(text: String): Pair<String, String>? {
            val matcher = INSTAGRAM_MEDIA_PATTERN.matcher(text)
            if (!matcher.find()) return null
            val kind = matcher.group(1)?.lowercase() ?: "reel"
            val shortcode = matcher.group(2) ?: return null
            val canonicalPath = if (kind == "p") "p" else "reel"
            return shortcode to "https://www.instagram.com/$canonicalPath/$shortcode/"
        }

        fun normalizeUrl(shortcode: String): String {
            return "https://www.instagram.com/reel/$shortcode/"
        }
    }

    suspend fun enqueueReel(sharedText: String, forceReanalyze: Boolean = false): EnqueueResult = withContext(Dispatchers.IO) {
        val parsed = PlatformUrlParser.resolveAndParse(sharedText)
            ?: return@withContext EnqueueResult.InvalidUrl(
                "No valid Instagram, TikTok, or YouTube URL found"
            )

        val storageKey = parsed.storageKey
        val cleanUrl = parsed.canonicalUrl
        val platform = parsed.platform
        val db = SavyorDatabase.getInstance(context)
        val reelDao = db.reelDao()
        val settings = EncryptedSettingsManager(context)

        try {
            val existingReel = reelDao.getReelByShortcode(storageKey)
            var isNew = false

            if (existingReel == null) {
                val newReel = ReelEntity(
                    shortcode = storageKey,
                    originalUrl = sharedText.trim(),
                    cleanUrl = cleanUrl,
                    sourcePlatform = platform.dbValue,
                    title = "",
                    status = "PROCESSING",
                    processingState = "QUEUED",
                    processingProgress = 5,
                    processingDetail = "Queued...",
                    createdAt = System.currentTimeMillis()
                )
                reelDao.insert(newReel)
                isNew = true
                Log.i(TAG, "Created new ${platform.dbValue} entry $storageKey ($cleanUrl) in database")
            } else if (existingReel.processingState == "COMPLETED" && !forceReanalyze) {
                Log.i(TAG, "Media $storageKey is already processed and saved")
                return@withContext EnqueueResult.Success(storageKey, isNew = false, platform = platform)
            } else {
                reelDao.clearLegacyPlaceholderTitle(storageKey)
                reelDao.updateProcessingAndStatus(
                    shortcode = storageKey,
                    state = "QUEUED",
                    status = "PROCESSING",
                    errorMessage = null,
                    progress = 5,
                    detail = "Queued..."
                )
                Log.i(TAG, "Resetting $storageKey to QUEUED (forceReanalyze=$forceReanalyze)")
            }

            enqueueWorker(storageKey, settings.isWifiOnly)

            Log.i(TAG, "Enqueued WorkManager job for $storageKey (${platform.dbValue})")
            EnqueueResult.Success(storageKey, isNew = isNew, platform = platform)
        } catch (e: Exception) {
            val err = e.message ?: e.toString()
            Log.e(TAG, "Failed enqueueing $storageKey: $err", e)
            EnqueueResult.Error(err)
        }
    }

    suspend fun retrySingleReel(shortcode: String): EnqueueResult = withContext(Dispatchers.IO) {
        val db = SavyorDatabase.getInstance(context)
        val reelDao = db.reelDao()
        val settings = EncryptedSettingsManager(context)
        try {
            val reel = reelDao.getReelByShortcode(shortcode)
                ?: return@withContext EnqueueResult.Error("Reel not found")

            reelDao.clearLegacyPlaceholderTitle(shortcode)
            reelDao.updateProcessingAndStatus(
                shortcode = shortcode,
                state = "QUEUED",
                status = "PROCESSING",
                errorMessage = null,
                progress = 5,
                detail = "Queued for retry..."
            )
            enqueueWorker(shortcode, settings.isWifiOnly)
            Log.i(TAG, "Re-queued failed reel $shortcode")
            EnqueueResult.Success(
                shortcode = shortcode,
                isNew = false,
                platform = SourcePlatform.fromDb(reel.sourcePlatform)
            )
        } catch (e: Exception) {
            val err = e.message ?: e.toString()
            Log.e(TAG, "Failed retrying $shortcode: $err", e)
            EnqueueResult.Error(err)
        }
    }

    suspend fun retryAllFailedReels(): Int = withContext(Dispatchers.IO) {
        val db = SavyorDatabase.getInstance(context)
        val reelDao = db.reelDao()
        val settings = EncryptedSettingsManager(context)
        val failedReels = reelDao.getFailedReelsOnce()
        if (failedReels.isEmpty()) return@withContext 0

        var retriedCount = 0
        for (reel in failedReels) {
            runCatching {
                reelDao.clearLegacyPlaceholderTitle(reel.shortcode)
                reelDao.updateProcessingAndStatus(
                    shortcode = reel.shortcode,
                    state = "QUEUED",
                    status = "PROCESSING",
                    errorMessage = null,
                    progress = 5,
                    detail = "Queued for retry..."
                )
                enqueueWorker(reel.shortcode, settings.isWifiOnly)
                retriedCount++
            }.onFailure { err ->
                Log.e(TAG, "Failed re-queueing ${reel.shortcode}: ${err.message}", err)
            }
        }
        Log.i(TAG, "Re-queued $retriedCount/${failedReels.size} failed reels")
        retriedCount
    }

    private fun enqueueWorker(storageKey: String, isWifiOnly: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (isWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .build()

        val workRequest = OneTimeWorkRequestBuilder<ProcessReelWorker>()
            .setInputData(
                workDataOf(ProcessReelWorker.KEY_SHORTCODE to storageKey)
            )
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag("process_reel")
            .addTag("reel_$storageKey")
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "process_reel_$storageKey",
            ExistingWorkPolicy.REPLACE,
            workRequest
        )
    }
}
