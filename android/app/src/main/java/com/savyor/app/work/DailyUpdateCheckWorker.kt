package com.savyor.app.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.remote.AppUpdateCheckResult
import com.savyor.app.data.remote.AppUpdateInfo
import com.savyor.app.data.remote.AppUpdateManager
import com.savyor.app.data.remote.YtDlpEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object AppUpdateState {
    private val _latestAppUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val latestAppUpdate: StateFlow<AppUpdateInfo?> = _latestAppUpdate.asStateFlow()

    private val _ytDlpUpdateStatus = MutableStateFlow("UNKNOWN")
    val ytDlpUpdateStatus: StateFlow<String> = _ytDlpUpdateStatus.asStateFlow()

    private val _ytDlpInstalledVersion = MutableStateFlow("")
    val ytDlpInstalledVersion: StateFlow<String> = _ytDlpInstalledVersion.asStateFlow()

    private val _ytDlpLatestVersion = MutableStateFlow("")
    val ytDlpLatestVersion: StateFlow<String> = _ytDlpLatestVersion.asStateFlow()

    private val _lastDailyCheckDate = MutableStateFlow("")
    val lastDailyCheckDate: StateFlow<String> = _lastDailyCheckDate.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private val _lastErrorMessage = MutableStateFlow<String?>(null)
    val lastErrorMessage: StateFlow<String?> = _lastErrorMessage.asStateFlow()

    fun seedFromSettings(settings: EncryptedSettingsManager) {
        _ytDlpUpdateStatus.value = settings.ytDlpUpdateStatus
        _ytDlpInstalledVersion.value = settings.ytDlpInstalledVersion
        _ytDlpLatestVersion.value = settings.ytDlpLatestVersion
        _lastDailyCheckDate.value = settings.lastDailyUpdateCheckDate
    }

    fun setChecking(checking: Boolean) {
        _isChecking.value = checking
    }

    fun recordCheckResult(
        appUpdate: AppUpdateInfo?,
        settings: EncryptedSettingsManager,
        error: String? = null
    ) {
        _latestAppUpdate.value = appUpdate
        _ytDlpUpdateStatus.value = settings.ytDlpUpdateStatus
        _ytDlpInstalledVersion.value = settings.ytDlpInstalledVersion
        _ytDlpLatestVersion.value = settings.ytDlpLatestVersion
        _lastDailyCheckDate.value = settings.lastDailyUpdateCheckDate
        _lastErrorMessage.value = error
        _isChecking.value = false
    }

    fun dismissAppUpdate() {
        _latestAppUpdate.value = null
    }
}

class DailyUpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        performCheck(applicationContext, forceNotification = false)
        scheduleNextLocalMidnightWork(applicationContext)
        return Result.success()
    }

    companion object {
        private const val TAG = "DailyUpdateCheckWorker"
        const val WORK_NAME_DAILY_MIDNIGHT = "savyor_daily_update_check_midnight"
        const val WORK_NAME_NEW_DAY_IMMEDIATE = "savyor_daily_update_check_new_day"

        internal fun computeDelayToNextLocalMidnightMs(nowZoned: ZonedDateTime = ZonedDateTime.now()): Long {
            val nextMidnight = nowZoned.toLocalDate()
                .plusDays(1)
                .atTime(0, 5)
                .atZone(nowZoned.zone)
            return Duration.between(nowZoned, nextMidnight)
                .toMillis()
                .coerceAtLeast(60_000L)
        }

        internal fun isNewLocalDay(
            lastCheckedDate: String,
            todayDate: String = LocalDate.now().toString()
        ): Boolean {
            return lastCheckedDate.trim() != todayDate
        }

        fun scheduleDailyAndCheckIfNewDay(context: Context) {
            val appContext = context.applicationContext
            val settings = EncryptedSettingsManager(appContext)
            AppUpdateState.seedFromSettings(settings)

            val wm = WorkManager.getInstance(appContext)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val delayMs = computeDelayToNextLocalMidnightMs()
            val midnightRequest = OneTimeWorkRequestBuilder<DailyUpdateCheckWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(constraints)
                .addTag(WORK_NAME_DAILY_MIDNIGHT)
                .build()

            wm.enqueueUniqueWork(
                WORK_NAME_DAILY_MIDNIGHT,
                ExistingWorkPolicy.KEEP,
                midnightRequest
            )

            if (isNewLocalDay(settings.lastDailyUpdateCheckDate)) {
                val immediateRequest = OneTimeWorkRequestBuilder<DailyUpdateCheckWorker>()
                    .setConstraints(constraints)
                    .addTag(WORK_NAME_NEW_DAY_IMMEDIATE)
                    .build()
                wm.enqueueUniqueWork(
                    WORK_NAME_NEW_DAY_IMMEDIATE,
                    ExistingWorkPolicy.KEEP,
                    immediateRequest
                )
            }
        }

        fun scheduleNextLocalMidnightWork(context: Context) {
            val appContext = context.applicationContext
            val wm = WorkManager.getInstance(appContext)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val delayMs = computeDelayToNextLocalMidnightMs()
            val request = OneTimeWorkRequestBuilder<DailyUpdateCheckWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(constraints)
                .addTag(WORK_NAME_DAILY_MIDNIGHT)
                .build()

            wm.enqueueUniqueWork(
                WORK_NAME_DAILY_MIDNIGHT,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        suspend fun performCheck(
            context: Context,
            forceNotification: Boolean = false
        ): AppUpdateCheckResult {
            val appContext = context.applicationContext
            val settings = EncryptedSettingsManager(appContext)
            AppUpdateState.setChecking(true)

            val appResult = AppUpdateManager().checkForUpdate()
            val engine = YtDlpEngine(appContext)
            runCatching { engine.refreshUpdateStatusIfNeeded(force = true) }

            if (settings.autoUpdateYtDlp &&
                settings.ytDlpUpdateStatus == "UPDATE_AVAILABLE" &&
                isOnUnmeteredWifi(appContext)
            ) {
                runCatching { engine.updateEngine() }
            }

            val today = LocalDate.now().toString()
            when (appResult) {
                is AppUpdateCheckResult.UpdateAvailable -> {
                    settings.lastAppUpdateCheckMs = System.currentTimeMillis()
                    settings.lastDailyUpdateCheckDate = today
                    AppUpdateState.recordCheckResult(appResult.info, settings, null)
                    if (forceNotification ||
                        settings.lastNotifiedAppUpdateVersion != appResult.info.versionName
                    ) {
                        ReelNotificationHelper.postAppUpdateNotification(
                            context = appContext,
                            versionName = appResult.info.versionName,
                            releaseNotes = appResult.info.releaseNotes
                        )
                        settings.lastNotifiedAppUpdateVersion = appResult.info.versionName
                    }
                    Log.i(TAG, "App update available: v${appResult.info.versionName}")
                }
                is AppUpdateCheckResult.UpToDate -> {
                    settings.lastAppUpdateCheckMs = System.currentTimeMillis()
                    settings.lastDailyUpdateCheckDate = today
                    AppUpdateState.recordCheckResult(null, settings, null)
                }
                is AppUpdateCheckResult.Error -> {
                    AppUpdateState.recordCheckResult(null, settings, appResult.message)
                    Log.w(TAG, "Daily update check error: ${appResult.message}")
                }
            }
            return appResult
        }

        private fun isOnUnmeteredWifi(context: Context): Boolean {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }
    }
}
