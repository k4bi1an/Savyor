package com.savyor.app.work

import android.content.Context
import android.util.Log
import androidx.work.*
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.savyor.app.data.local.SavyorDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BulkImportStatus(
    val isRunning: Boolean = false,
    val isPausedOnRateLimit: Boolean = false,
    val isPausedByUser: Boolean = false,
    val totalCount: Int = 0,
    val completedCount: Int = 0,
    val currentShortcode: String = "",
    val remainingUrls: List<String> = emptyList(),
    val statusMessage: String = ""
)

object BulkImportState {
    private val _status = MutableStateFlow(BulkImportStatus())
    val status: StateFlow<BulkImportStatus> = _status.asStateFlow()

    fun update(newStatus: BulkImportStatus) {
        _status.value = newStatus
    }
}

/**
 * Pure sequential bulk-import runner used both by [BulkImportWorker] and JVM unit tests.
 * Always executes one item at a time, enforces a 20-second cooldown between items,
 * and pauses immediately if an HTTP 429 rate-limit error occurs.
 */
class BulkImportRunner(
    private val processItem: suspend (url: String) -> ItemOutcome,
    private val delayFn: suspend (Long) -> Unit = { ms -> delay(ms) },
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS
) {
    sealed class ItemOutcome {
        data object Success : ItemOutcome()
        data class Failed(val isRateLimit429: Boolean, val reason: String = "") : ItemOutcome()
    }

    data class RunSummary(
        val completedCount: Int,
        val pausedOn429: Boolean,
        val remainingUrls: List<String>
    )

    companion object {
        const val DEFAULT_COOLDOWN_MS = 20_000L

        fun isRateLimitError(errorMessage: String?): Boolean {
            val msg = errorMessage.orEmpty()
            return msg.contains("429") || msg.contains("RESOURCE_EXHAUSTED", ignoreCase = true)
        }
    }

    suspend fun runSequentially(
        urls: List<String>,
        onProgress: (completed: Int, total: Int, currentUrl: String) -> Unit = { _, _, _ -> }
    ): RunSummary {
        var completed = 0
        for ((index, url) in urls.withIndex()) {
            onProgress(completed, urls.size, url)
            when (val outcome = processItem(url)) {
                is ItemOutcome.Success -> {
                    completed++
                }
                is ItemOutcome.Failed -> {
                    if (outcome.isRateLimit429) {
                        val remaining = urls.drop(index)
                        return RunSummary(
                            completedCount = completed,
                            pausedOn429 = true,
                            remainingUrls = remaining
                        )
                    }
                    completed++
                }
            }
            if (index < urls.lastIndex && cooldownMs > 0L) {
                delayFn(cooldownMs)
            }
        }
        return RunSummary(
            completedCount = completed,
            pausedOn429 = false,
            remainingUrls = emptyList()
        )
    }
}

class BulkImportWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_URLS_JSON = "urls_json"
        const val UNIQUE_WORK_NAME = "savyor_bulk_import"
        private const val TAG = "BulkImportWorker"

        fun enqueueSequential(context: Context, urls: List<String>) {
            if (urls.isEmpty()) return
            val json = Gson().toJson(urls)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED) // Always Wi-Fi for bulk imports
                .build()
            val req = OneTimeWorkRequestBuilder<BulkImportWorker>()
                .setInputData(workDataOf(KEY_URLS_JSON to json))
                .setConstraints(constraints)
                .addTag("bulk_import")
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req
            )
            BulkImportState.update(
                BulkImportStatus(
                    isRunning = true,
                    totalCount = urls.size,
                    completedCount = 0,
                    remainingUrls = urls,
                    statusMessage = "Queued ${urls.size} items (Wi-Fi · sequential)..."
                )
            )
        }

        fun pause(context: Context) {
            val current = BulkImportState.status.value
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
            if (current.remainingUrls.isNotEmpty()) {
                BulkImportState.update(
                    current.copy(
                        isRunning = false,
                        isPausedOnRateLimit = false,
                        isPausedByUser = true,
                        statusMessage = "Paused · ${current.remainingUrls.size} left"
                    )
                )
            } else {
                BulkImportState.update(BulkImportStatus())
            }
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
            BulkImportState.update(BulkImportStatus())
        }
    }

    override suspend fun doWork(): Result {
        val urlsJson = inputData.getString(KEY_URLS_JSON) ?: return Result.failure()
        val type = object : TypeToken<List<String>>() {}.type
        val urls: List<String> = runCatching { Gson().fromJson<List<String>>(urlsJson, type) }.getOrNull().orEmpty()
        if (urls.isEmpty()) return Result.success()

        val scheduler = WorkManagerScheduler(applicationContext)
        val db = SavyorDatabase.getInstance(applicationContext)
        val runner = BulkImportRunner(
            processItem = { url ->
                val enqueueRes = scheduler.enqueueReel(url)
                if (enqueueRes !is EnqueueResult.Success) {
                    return@BulkImportRunner BulkImportRunner.ItemOutcome.Failed(false, "Enqueue failed")
                }
                val sc = enqueueRes.shortcode
                // Wait for ProcessReelWorker to finish sequentially
                val workInfos = WorkManager.getInstance(applicationContext)
                while (true) {
                    val info = workInfos.getWorkInfosForUniqueWork("process_reel_$sc").get().firstOrNull()
                    if (info == null || info.state.isFinished) break
                    delay(1_000L)
                }
                val reel = db.reelDao().getReelByShortcode(sc)
                if (reel?.processingState == "FAILED" && BulkImportRunner.isRateLimitError(reel.errorMessage)) {
                    BulkImportRunner.ItemOutcome.Failed(true, reel.errorMessage.orEmpty())
                } else {
                    BulkImportRunner.ItemOutcome.Success
                }
            }
        )

        val summary = try {
            runner.runSequentially(urls) { completed, total, currentUrl ->
                val sc = com.savyor.app.data.remote.PlatformUrlParser.parseSync(currentUrl)?.storageKey
                    ?: WorkManagerScheduler.extractShortcode(currentUrl).orEmpty()
                BulkImportState.update(
                    BulkImportStatus(
                        isRunning = true,
                        totalCount = total,
                        completedCount = completed,
                        currentShortcode = sc,
                        remainingUrls = urls.drop(completed),
                        statusMessage = "Importing ${completed + 1}/$total (20s pacing)..."
                    )
                )
            }
        } catch (ce: CancellationException) {
            // Preserve state already updated by pause() or cancel()
            throw ce
        }

        if (summary.pausedOn429) {
            Log.w(TAG, "Bulk import paused automatically due to HTTP 429 rate limit")
            BulkImportState.update(
                BulkImportStatus(
                    isRunning = false,
                    isPausedOnRateLimit = true,
                    totalCount = urls.size,
                    completedCount = summary.completedCount,
                    remainingUrls = summary.remainingUrls,
                    statusMessage = "Paused on rate limit (429). ${summary.remainingUrls.size} left."
                )
            )
        } else {
            BulkImportState.update(
                BulkImportStatus(
                    isRunning = false,
                    isPausedOnRateLimit = false,
                    totalCount = urls.size,
                    completedCount = summary.completedCount,
                    statusMessage = "Imported ${summary.completedCount} items"
                )
            )
        }
        return Result.success()
    }
}
