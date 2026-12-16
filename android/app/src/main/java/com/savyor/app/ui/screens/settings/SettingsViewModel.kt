package com.savyor.app.ui.screens.settings

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.GsonBuilder
import com.savyor.app.BuildConfig
import com.savyor.app.data.local.BackupRestoreManager
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.QuotaSnapshot
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.local.ReminderPreferences
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.SnapshotCacheManager
import com.savyor.app.data.local.entity.CategoryEntity
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.*
import com.savyor.app.ui.theme.SavyorThemeMode
import com.savyor.app.ui.theme.SavyorThemeState
import com.savyor.app.work.AutoBackupWorker
import com.savyor.app.work.BulkImportState
import com.savyor.app.work.BulkImportStatus
import com.savyor.app.work.BulkImportWorker
import com.savyor.app.work.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class StorageStats(
    val dbSizeBytes: Long = 0L,
    val snapshotsSizeBytes: Long = 0L,
    val videoSizeBytes: Long = 0L
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = EncryptedSettingsManager(application)
    private val reminderPrefs = ReminderPreferences(application)
    private val quotaTracker = QuotaTracker(application)
    private val geminiClient = GeminiFilesClient(quotaTracker = quotaTracker)
    private val ytEngine = YtDlpEngine(application)
    private val appUpdateManager = AppUpdateManager()
    private val db = SavyorDatabase.getInstance(application)

    private val _maskedApiKey = MutableStateFlow(settings.getMaskedApiKey())
    val maskedApiKey: StateFlow<String> = _maskedApiKey.asStateFlow()

    private val _isWifiOnly = MutableStateFlow(settings.isWifiOnly)
    val isWifiOnly: StateFlow<Boolean> = _isWifiOnly.asStateFlow()

    private val _autoUpdateYtDlp = MutableStateFlow(settings.autoUpdateYtDlp)
    val autoUpdateYtDlp: StateFlow<Boolean> = _autoUpdateYtDlp.asStateFlow()

    private val _showUseWhenCues = MutableStateFlow(settings.showUseWhenCues)
    val showUseWhenCues: StateFlow<Boolean> = _showUseWhenCues.asStateFlow()

    private val _shareAnonymousDiagnostics = MutableStateFlow(settings.shareAnonymousDiagnostics)
    val shareAnonymousDiagnostics: StateFlow<Boolean> = _shareAnonymousDiagnostics.asStateFlow()

    private val _reminderMode = MutableStateFlow(settings.reminderMode)
    val reminderMode: StateFlow<String> = _reminderMode.asStateFlow()

    private val _reminderDelayHours = MutableStateFlow(settings.reminderDelayHours)
    val reminderDelayHours: StateFlow<Int> = _reminderDelayHours.asStateFlow()

    private val _reminderTargetEpochMs = MutableStateFlow(settings.reminderTargetEpochMs)
    val reminderTargetEpochMs: StateFlow<Long> = _reminderTargetEpochMs.asStateFlow()

    private val _reminderDisplayLabel = MutableStateFlow(settings.getReminderDisplayLabel())
    val reminderDisplayLabel: StateFlow<String> = _reminderDisplayLabel.asStateFlow()

    private val _reminderEnabled = MutableStateFlow(reminderPrefs.enabled)
    val reminderEnabled: StateFlow<Boolean> = _reminderEnabled.asStateFlow()

    private val _reminderIntervalHours = MutableStateFlow(reminderPrefs.intervalHours)
    val reminderIntervalHours: StateFlow<Int> = _reminderIntervalHours.asStateFlow()

    private val _reminderPreferredHour = MutableStateFlow(reminderPrefs.preferredHour)
    val reminderPreferredHour: StateFlow<Int> = _reminderPreferredHour.asStateFlow()

    private val _reminderIncludeStarredOnly = MutableStateFlow(reminderPrefs.includeStarredOnly)
    val reminderIncludeStarredOnly: StateFlow<Boolean> = _reminderIncludeStarredOnly.asStateFlow()

    private val _reminderQuietHoursEnabled = MutableStateFlow(reminderPrefs.quietHoursEnabled)
    val reminderQuietHoursEnabled: StateFlow<Boolean> = _reminderQuietHoursEnabled.asStateFlow()

    private val _isSendingTestReminder = MutableStateFlow(false)
    val isSendingTestReminder: StateFlow<Boolean> = _isSendingTestReminder.asStateFlow()

    private val _bufferedDiagnosticsCount = MutableStateFlow(AnonymousTelemetryReporter.getBufferedEventsCount(application))
    val bufferedDiagnosticsCount: StateFlow<Int> = _bufferedDiagnosticsCount.asStateFlow()

    private val _autoBackupEnabled = MutableStateFlow(settings.autoBackupEnabled)
    val autoBackupEnabled: StateFlow<Boolean> = _autoBackupEnabled.asStateFlow()

    private val _autoBackupTreeUri = MutableStateFlow(settings.autoBackupTreeUri)
    val autoBackupTreeUri: StateFlow<String> = _autoBackupTreeUri.asStateFlow()

    private val _lastAutoBackupMs = MutableStateFlow(settings.lastAutoBackupMs)
    val lastAutoBackupMs: StateFlow<Long> = _lastAutoBackupMs.asStateFlow()

    val trashedReels: StateFlow<List<ReelEntity>> = db.reelDao().getTrashedReels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _quotaSnapshot = MutableStateFlow(quotaTracker.getSnapshot())
    val quotaSnapshot: StateFlow<QuotaSnapshot> = _quotaSnapshot.asStateFlow()

    private val _ytDlpVersion = MutableStateFlow(settings.ytDlpInstalledVersion.ifBlank { "Checking..." })
    val ytDlpVersion: StateFlow<String> = _ytDlpVersion.asStateFlow()

    private val _ytDlpLatestVersion = MutableStateFlow(settings.ytDlpLatestVersion)
    val ytDlpLatestVersion: StateFlow<String> = _ytDlpLatestVersion.asStateFlow()

    private val _ytDlpUpdateStatus = MutableStateFlow(settings.ytDlpUpdateStatus)
    val ytDlpUpdateStatus: StateFlow<String> = _ytDlpUpdateStatus.asStateFlow()

    private val _ytDlpLastCheckedMs = MutableStateFlow(settings.ytDlpLastCheckedEpochMs)
    val ytDlpLastCheckedMs: StateFlow<Long> = _ytDlpLastCheckedMs.asStateFlow()

    private val _isUpdatingEngine = MutableStateFlow(false)
    val isUpdatingEngine: StateFlow<Boolean> = _isUpdatingEngine.asStateFlow()

    private val _isExportingTelemetry = MutableStateFlow(false)
    val isExportingTelemetry: StateFlow<Boolean> = _isExportingTelemetry.asStateFlow()

    private val _isExportingVideos = MutableStateFlow(false)
    val isExportingVideos: StateFlow<Boolean> = _isExportingVideos.asStateFlow()

    private val _videoExportProgressText = MutableStateFlow("")
    val videoExportProgressText: StateFlow<String> = _videoExportProgressText.asStateFlow()

    private val _connectionTestStatus = MutableStateFlow<String?>(null)
    val connectionTestStatus: StateFlow<String?> = _connectionTestStatus.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private var connectionTestJob: Job? = null

    private val _storageStats = MutableStateFlow(StorageStats())
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _isBackingUp = MutableStateFlow(false)
    val isBackingUp: StateFlow<Boolean> = _isBackingUp.asStateFlow()

    private val _isRestoring = MutableStateFlow(false)
    val isRestoring: StateFlow<Boolean> = _isRestoring.asStateFlow()

    private val _backupRestoreMessage = MutableSharedFlow<String>()
    val backupRestoreMessage: SharedFlow<String> = _backupRestoreMessage.asSharedFlow()

    private val _lastBackupMs = MutableStateFlow(settings.lastBackupMs)
    val lastBackupMs: StateFlow<Long> = _lastBackupMs.asStateFlow()

    private val _themeMode = MutableStateFlow(SavyorThemeMode.fromString(settings.themeMode))
    val themeMode: StateFlow<SavyorThemeMode> = _themeMode.asStateFlow()

    private val _geminiModel = MutableStateFlow(GeminiModelOption.fromModeKey(settings.geminiModelMode))
    val geminiModel: StateFlow<GeminiModelOption> = _geminiModel.asStateFlow()

    private val _availableAppUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableAppUpdate: StateFlow<AppUpdateInfo?> = _availableAppUpdate.asStateFlow()

    private val _appUpdateStatus = MutableStateFlow("IDLE")
    val appUpdateStatus: StateFlow<String> = _appUpdateStatus.asStateFlow()

    private val _appUpdateDownloadProgress = MutableStateFlow(0)
    val appUpdateDownloadProgress: StateFlow<Int> = _appUpdateDownloadProgress.asStateFlow()

    private val _downloadedApkFile = MutableStateFlow<File?>(null)
    val downloadedApkFile: StateFlow<File?> = _downloadedApkFile.asStateFlow()

    val categories: StateFlow<List<CategoryEntity>> = db.categoryDao().getAllCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _discoveredImportItems = MutableStateFlow<List<DiscoveredInstagramItem>>(emptyList())
    val discoveredImportItems: StateFlow<List<DiscoveredInstagramItem>> = _discoveredImportItems.asStateFlow()

    val bulkImportStatus: StateFlow<BulkImportStatus> = BulkImportState.status

    init {
        refreshEngineVersion()
        calculateStorage()
        refreshQuota()
        checkForAppUpdate(force = false)
    }

    fun refreshQuota() {
        _quotaSnapshot.value = quotaTracker.getSnapshot()
    }

    fun checkForAppUpdate(force: Boolean = true) {
        if (_appUpdateStatus.value == "CHECKING" || _appUpdateStatus.value == "DOWNLOADING") return
        val twelveHoursMs = 12L * 3600L * 1000L
        val now = System.currentTimeMillis()
        if (!force && (now - settings.lastAppUpdateCheckMs) < twelveHoursMs && _appUpdateStatus.value != "IDLE") {
            return
        }
        _appUpdateStatus.value = "CHECKING"
        viewModelScope.launch {
            when (val res = appUpdateManager.checkForUpdate()) {
                is AppUpdateCheckResult.UpdateAvailable -> {
                    settings.lastAppUpdateCheckMs = System.currentTimeMillis()
                    _availableAppUpdate.value = res.info
                    _appUpdateStatus.value = "UPDATE_AVAILABLE"
                }
                is AppUpdateCheckResult.UpToDate -> {
                    settings.lastAppUpdateCheckMs = System.currentTimeMillis()
                    _availableAppUpdate.value = null
                    _appUpdateStatus.value = "UP_TO_DATE"
                    if (force) {
                        _backupRestoreMessage.emit("Savyor v${BuildConfig.VERSION_NAME} is up to date")
                    }
                }
                is AppUpdateCheckResult.Error -> {
                    _appUpdateStatus.value = "ERROR"
                    if (force) {
                        _backupRestoreMessage.emit("Update check failed: ${res.message}")
                    }
                }
            }
        }
    }

    fun downloadAndInstallAppUpdate() {
        val info = _availableAppUpdate.value ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            when (val launch = appUpdateManager.openReleasePage(app, info)) {
                is AppInstallLaunchResult.LaunchedInstaller -> Unit
                is AppInstallLaunchResult.NeedsInstallPermission -> Unit
                is AppInstallLaunchResult.Error -> {
                    _backupRestoreMessage.emit("Could not open release: ${launch.message}")
                }
            }
        }
    }

    fun getEditableApiKey(): String = settings.geminiApiKey

    fun saveApiKey(key: String) {
        val sanitized = key.trim().replace(Regex("\\s+"), "")
        connectionTestJob?.cancel()
        _isTestingConnection.value = false
        settings.geminiApiKey = sanitized
        _maskedApiKey.value = settings.getMaskedApiKey()
        _connectionTestStatus.value = null
        if (sanitized.isNotBlank()) {
            testGeminiConnection()
        }
    }

    fun clearApiKey() {
        connectionTestJob?.cancel()
        _isTestingConnection.value = false
        settings.geminiApiKey = ""
        _maskedApiKey.value = settings.getMaskedApiKey()
        _connectionTestStatus.value = null
    }

    fun setWifiOnly(enabled: Boolean) {
        settings.isWifiOnly = enabled
        _isWifiOnly.value = enabled
    }

    fun setShowUseWhenCues(enabled: Boolean) {
        settings.showUseWhenCues = enabled
        _showUseWhenCues.value = enabled
    }

    fun setShareAnonymousDiagnostics(enabled: Boolean) {
        settings.shareAnonymousDiagnostics = enabled
        _shareAnonymousDiagnostics.value = enabled
        refreshDiagnosticsCount()
    }

    fun setReminderDelayHours(hours: Int) {
        val safeHours = hours.coerceIn(1, 168)
        settings.reminderMode = EncryptedSettingsManager.REMINDER_MODE_HOURS
        settings.reminderDelayHours = safeHours
        _reminderMode.value = settings.reminderMode
        _reminderDelayHours.value = safeHours
        _reminderDisplayLabel.value = settings.getReminderDisplayLabel()
    }

    fun setReminderCustomDateTime(targetEpochMs: Long) {
        settings.reminderMode = EncryptedSettingsManager.REMINDER_MODE_DATETIME
        settings.reminderTargetEpochMs = targetEpochMs
        _reminderMode.value = settings.reminderMode
        _reminderTargetEpochMs.value = targetEpochMs
        _reminderDisplayLabel.value = settings.getReminderDisplayLabel()
    }

    fun setReminderEnabled(enabled: Boolean) {
        reminderPrefs.enabled = enabled
        _reminderEnabled.value = enabled
        ReminderScheduler.syncSchedule(getApplication())
    }

    fun setReminderIntervalHours(hours: Int) {
        reminderPrefs.intervalHours = hours
        _reminderIntervalHours.value = reminderPrefs.intervalHours
        ReminderScheduler.syncSchedule(getApplication())
    }

    fun setReminderPreferredHour(hour: Int) {
        reminderPrefs.preferredHour = hour
        _reminderPreferredHour.value = reminderPrefs.preferredHour
        ReminderScheduler.syncSchedule(getApplication())
    }

    fun setReminderIncludeStarredOnly(starredOnly: Boolean) {
        reminderPrefs.includeStarredOnly = starredOnly
        _reminderIncludeStarredOnly.value = starredOnly
    }

    fun setReminderQuietHoursEnabled(enabled: Boolean) {
        reminderPrefs.quietHoursEnabled = enabled
        _reminderQuietHoursEnabled.value = enabled
        ReminderScheduler.syncSchedule(getApplication())
    }

    fun sendTestReminder() {
        if (_isSendingTestReminder.value) return
        _isSendingTestReminder.value = true
        viewModelScope.launch {
            try {
                val sent = withContext(Dispatchers.IO) {
                    ReminderScheduler.sendTestReminderNow(getApplication())
                }
                if (sent) {
                    _backupRestoreMessage.emit("Test reminder notification sent")
                } else {
                    _backupRestoreMessage.emit("No unread reels available to remind about")
                }
            } catch (e: Exception) {
                _backupRestoreMessage.emit("Failed to send test reminder: ${e.message ?: "unknown error"}")
            } finally {
                _isSendingTestReminder.value = false
            }
        }
    }

    fun refreshDiagnosticsCount() {
        _bufferedDiagnosticsCount.value = AnonymousTelemetryReporter.getBufferedEventsCount(getApplication())
    }

    fun sendAnonymousDiagnostics() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val count = AnonymousTelemetryReporter.getBufferedEventsCount(app)
            if (count == 0) {
                _backupRestoreMessage.emit("No buffered anonymous diagnostics to send")
                return@launch
            }
            if (AnonymousTelemetryReporter.hasRemoteCollector()) {
                val events = withContext(Dispatchers.IO) {
                    AnonymousTelemetryReporter.readBufferedEvents(app)
                }
                if (events.isNotEmpty()) {
                    AnonymousTelemetryReporter.clearBuffer(app)
                    refreshDiagnosticsCount()
                    _backupRestoreMessage.emit("Submitted $count anonymous diagnostic event(s)")
                }
            } else {
                val opened = AnonymousTelemetryReporter.launchGitHubIssueReport(app)
                if (opened) {
                    AnonymousTelemetryReporter.clearBuffer(app)
                    refreshDiagnosticsCount()
                } else {
                    _backupRestoreMessage.emit("Could not open browser for diagnostics report")
                }
            }
        }
    }

    fun resetOnboardingForReplay() {
        settings.hasCompletedOnboarding = false
    }

    fun setThemeMode(mode: SavyorThemeMode) {
        settings.themeMode = mode.name
        _themeMode.value = mode
        SavyorThemeState.setThemeMode(mode)
    }

    fun setGeminiModel(option: GeminiModelOption) {
        connectionTestJob?.cancel()
        _isTestingConnection.value = false
        settings.geminiModelMode = option.modeKey
        _geminiModel.value = option
        _connectionTestStatus.value = null
    }

    fun refreshEngineVersion() {
        viewModelScope.launch {
            val v = ytEngine.getEngineVersion()
            _ytDlpVersion.value = v
            if (_ytDlpUpdateStatus.value == "UNKNOWN") {
                _ytDlpUpdateStatus.value = "CHECKING"
            }
            ytEngine.refreshUpdateStatusIfNeeded(force = false)
            _ytDlpVersion.value = settings.ytDlpInstalledVersion.ifBlank { v }
            _ytDlpLatestVersion.value = settings.ytDlpLatestVersion
            _ytDlpUpdateStatus.value = settings.ytDlpUpdateStatus
            _ytDlpLastCheckedMs.value = settings.ytDlpLastCheckedEpochMs
        }
    }

    fun updateYtDlpEngine() {
        if (_isUpdatingEngine.value) return
        _isUpdatingEngine.value = true
        _ytDlpUpdateStatus.value = "CHECKING"
        viewModelScope.launch {
            try {
                val (status, version) = ytEngine.updateEngine()
                _ytDlpVersion.value = version
                _ytDlpLatestVersion.value = settings.ytDlpLatestVersion
                _ytDlpUpdateStatus.value = settings.ytDlpUpdateStatus
                _ytDlpLastCheckedMs.value = settings.ytDlpLastCheckedEpochMs
                if (status.startsWith("ERROR")) {
                    _backupRestoreMessage.emit("yt-dlp update error: $status")
                } else {
                    _backupRestoreMessage.emit("yt-dlp $version ($status)")
                }
            } catch (e: Exception) {
                _ytDlpVersion.value = "Error: ${e.message}"
                _ytDlpUpdateStatus.value = "UNKNOWN"
            } finally {
                _isUpdatingEngine.value = false
            }
        }
    }

    fun exportTelemetry(uri: Uri) {
        if (_isExportingTelemetry.value) return
        _isExportingTelemetry.value = true
        viewModelScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val reels = db.reelDao().getAllReelsOnce()
                    val timedReels = reels.filter { it.totalProcessingDurationMs != null }

                    val avgTotalMs = timedReels.mapNotNull { it.totalProcessingDurationMs }.average().takeIf { !it.isNaN() }?.toLong() ?: 0L
                    val avgYtDlpMs = timedReels.mapNotNull { it.ytDlpDurationMs }.average().takeIf { !it.isNaN() }?.toLong() ?: 0L
                    val avgAiMs = timedReels.mapNotNull { it.aiAnalysisDurationMs }.average().takeIf { !it.isNaN() }?.toLong() ?: 0L
                    val avgCoverKb = timedReels.mapNotNull { it.coverSizeBytes }.average().takeIf { !it.isNaN() }?.div(1024.0) ?: 0.0
                    val totalFrames = reels.sumOf { it.framesExtractedCount ?: 0 }

                    val report = mapOf(
                        "exportedAtEpochMs" to System.currentTimeMillis(),
                        "device" to mapOf(
                            "manufacturer" to Build.MANUFACTURER,
                            "model" to Build.MODEL,
                            "sdkInt" to Build.VERSION.SDK_INT,
                            "supportedAbis" to Build.SUPPORTED_ABIS.toList(),
                            "appVersion" to BuildConfig.VERSION_NAME,
                            "ytDlpVersion" to settings.ytDlpInstalledVersion.ifBlank { _ytDlpVersion.value }
                        ),
                        "aggregate" to mapOf(
                            "totalReels" to reels.size,
                            "timedReelsCount" to timedReels.size,
                            "avgTotalProcessingMs" to avgTotalMs,
                            "avgYtDlpMs" to avgYtDlpMs,
                            "avgGeminiMs" to avgAiMs,
                            "avgCoverKb" to String.format("%.1f", avgCoverKb).toDouble(),
                            "totalFramesExtracted" to totalFrames
                        ),
                        "reels" to reels.map { r ->
                            mapOf(
                                "shortcode" to r.shortcode,
                                "title" to r.title,
                                "status" to r.status,
                                "processingState" to r.processingState,
                                "ytDlpDurationMs" to r.ytDlpDurationMs,
                                "frameExtractDurationMs" to r.frameExtractDurationMs,
                                "aiAnalysisDurationMs" to r.aiAnalysisDurationMs,
                                "totalProcessingDurationMs" to r.totalProcessingDurationMs,
                                "videoDurationSec" to r.videoDurationSec,
                                "downloadedVideoBytes" to r.downloadedVideoBytes,
                                "coverSizeBytes" to r.coverSizeBytes,
                                "framesExtractedCount" to r.framesExtractedCount,
                                "linksExtractedCount" to r.linksExtractedCount,
                                "aiModelUsed" to r.aiModelUsed,
                                "processingError" to r.processingError
                            )
                        }
                    )

                    val json = GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(report)
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw Exception("Could not open output stream for telemetry export")
                    reels.size
                }
                _backupRestoreMessage.emit("Exported telemetry for $count reels")
            } catch (e: Exception) {
                _backupRestoreMessage.emit("Telemetry export failed: ${e.message}")
            } finally {
                _isExportingTelemetry.value = false
            }
        }
    }

    fun testGeminiConnection() {
        val key = settings.geminiApiKey.trim()
        if (key.isBlank()) {
            _connectionTestStatus.value = "Error: API key is blank"
            return
        }

        connectionTestJob?.cancel()
        _isTestingConnection.value = true
        _connectionTestStatus.value = "Testing connection..."
        val modelMode = _geminiModel.value.modeKey
        connectionTestJob = viewModelScope.launch {
            try {
                val res = geminiClient.testConnection(key, modelMode)
                _connectionTestStatus.value = res.fold(
                    onSuccess = { it },
                    onFailure = { "Failed: ${it.message}" }
                )
                refreshQuota()
            } finally {
                _isTestingConnection.value = false
            }
        }
    }

    fun calculateStorage() {
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val dbFile = app.getDatabasePath("savyor.db")
                val dbSize = if (dbFile.exists()) dbFile.length() else 0L

                val snapshotsDir = File(app.filesDir, "snapshots")
                var snapshotsSize = 0L
                if (snapshotsDir.exists()) {
                    snapshotsDir.walkTopDown().forEach { if (it.isFile) snapshotsSize += it.length() }
                }

                val tempDir = File(app.cacheDir, "reels_temp")
                var tempSize = 0L
                if (tempDir.exists()) {
                    tempDir.walkTopDown().forEach { if (it.isFile) tempSize += it.length() }
                }

                StorageStats(
                    dbSizeBytes = dbSize,
                    snapshotsSizeBytes = snapshotsSize,
                    videoSizeBytes = tempSize
                )
            }
            _storageStats.value = stats
        }
    }

    /**
     * Deletes ONLY key-moment snapshot frames while strictly preserving all thumb.webp cover thumbnails.
     */
    fun clearSnapshots() {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                SnapshotCacheManager.clearMomentSnapshotsPreservingCovers(getApplication<Application>().filesDir)
            }
            calculateStorage()
            _backupRestoreMessage.emit(
                if (deleted > 0) "Cleared $deleted moment snapshots (cover thumbnails kept)"
                else "No moment snapshots to clear (cover thumbnails kept)"
            )
        }
    }

    fun exportBackup(uri: Uri, includeSnapshots: Boolean = true) {
        if (_isBackingUp.value) return
        _isBackingUp.value = true
        viewModelScope.launch {
            val res = BackupRestoreManager.exportBackup(getApplication(), uri, includeSnapshots = includeSnapshots)
            _isBackingUp.value = false
            res.fold(
                onSuccess = { stats ->
                    val now = System.currentTimeMillis()
                    settings.lastBackupMs = now
                    _lastBackupMs.value = now
                    val mb = "%.2f".format(stats.fileSizeBytes.toDouble() / (1024 * 1024))
                    val modeLabel = if (includeSnapshots) "Full backup" else "Notes-only backup"
                    _backupRestoreMessage.emit("$modeLabel created ($mb MB, ${stats.snapshotCount} snapshots)")
                },
                onFailure = { err ->
                    _backupRestoreMessage.emit("Backup failed: ${err.message}")
                }
            )
        }
    }

    fun importBackup(uri: Uri) {
        if (_isRestoring.value) return
        _isRestoring.value = true
        viewModelScope.launch {
            val res = BackupRestoreManager.importBackup(getApplication(), uri)
            _isRestoring.value = false
            res.fold(
                onSuccess = { stats ->
                    calculateStorage()
                    _backupRestoreMessage.emit("Restored ${stats.reelsRestored} reels (${stats.snapshotCount} snapshots)")
                },
                onFailure = { err ->
                    _backupRestoreMessage.emit("Restore failed: ${err.message}")
                }
            )
        }
    }

    fun exportCompressedVideos(uri: Uri, favoritesOnly: Boolean, categoryName: String?) {
        if (_isExportingVideos.value) return
        _isExportingVideos.value = true
        _videoExportProgressText.value = "Preparing video export..."
        viewModelScope.launch {
            val res = VideoExportManager.exportCompressedVideos(
                context = getApplication(),
                destUri = uri,
                favoritesOnly = favoritesOnly,
                categoryName = categoryName
            ) { idx, total, title ->
                _videoExportProgressText.value = "Compressing $idx/$total: $title"
            }
            _isExportingVideos.value = false
            _videoExportProgressText.value = ""
            res.fold(
                onSuccess = { summary ->
                    val mb = "%.1f".format(summary.archiveBytes.toDouble() / (1024 * 1024))
                    _backupRestoreMessage.emit("Exported ${summary.exportedCount} videos ($mb MB)")
                },
                onFailure = { err ->
                    _backupRestoreMessage.emit("Video export failed: ${err.message}")
                }
            )
        }
    }

    fun discoverBulkImportFromUri(uri: Uri) {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val existing = db.reelDao().getAllShortcodes().toSet()
                val name = uri.toString().lowercase()
                app.contentResolver.openInputStream(uri)?.use { stream ->
                    when {
                        name.endsWith(".zip") -> InstagramExportParser.parseFromZipStream(stream, existing)
                        name.endsWith(".json") -> InstagramExportParser.parseSavedPostsJson(stream.readBytes().toString(Charsets.UTF_8), existing)
                        name.endsWith(".html") || name.endsWith(".htm") -> InstagramExportParser.parseSavedPostsHtml(stream.readBytes().toString(Charsets.UTF_8), existing)
                        else -> {
                            val bytes = stream.readBytes()
                            if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
                                InstagramExportParser.parseFromZipStream(bytes.inputStream(), existing)
                            } else {
                                val text = bytes.toString(Charsets.UTF_8)
                                if (text.trimStart().startsWith("{") || text.trimStart().startsWith("[")) {
                                    InstagramExportParser.parseSavedPostsJson(text, existing)
                                } else {
                                    InstagramExportParser.parseSavedPostsHtml(text, existing)
                                }
                            }
                        }
                    }
                }.orEmpty()
            }
            _discoveredImportItems.value = items
            if (items.isEmpty()) {
                _backupRestoreMessage.emit("No Instagram reel or post links found in file")
            }
        }
    }

    fun discoverBulkImportFromText(rawText: String) {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val existing = db.reelDao().getAllShortcodes().toSet()
                InstagramExportParser.parseMultiUrlText(rawText, existing)
            }
            _discoveredImportItems.value = items
            if (items.isEmpty()) {
                _backupRestoreMessage.emit("No valid Instagram links found")
            }
        }
    }

    fun clearDiscoveredImportItems() {
        _discoveredImportItems.value = emptyList()
    }

    fun startBulkImport(selectedUrls: List<String>) {
        if (selectedUrls.isEmpty()) return
        BulkImportWorker.enqueueSequential(getApplication(), selectedUrls)
        _discoveredImportItems.value = emptyList()
        viewModelScope.launch {
            _backupRestoreMessage.emit("Queued ${selectedUrls.size} items sequentially on Wi-Fi")
        }
    }

    fun setAutoBackupFolder(uri: Uri) {
        val app = getApplication<Application>()
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            app.contentResolver.takePersistableUriPermission(uri, flags)
        }
        val uriString = uri.toString()
        settings.autoBackupTreeUri = uriString
        settings.autoBackupEnabled = true
        _autoBackupTreeUri.value = uriString
        _autoBackupEnabled.value = true
        AutoBackupWorker.schedule(app)
        viewModelScope.launch {
            _backupRestoreMessage.emit("Weekly auto-backup folder saved")
        }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        val app = getApplication<Application>()
        settings.autoBackupEnabled = enabled
        _autoBackupEnabled.value = enabled
        if (enabled && settings.autoBackupTreeUri.isNotBlank()) {
            AutoBackupWorker.schedule(app)
        } else if (!enabled) {
            AutoBackupWorker.cancel(app)
        }
    }

    fun restoreFromTrash(shortcode: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                db.reelDao().restoreFromTrash(shortcode)
            }
            _backupRestoreMessage.emit("Reel restored to library")
        }
    }

    fun permanentlyDeleteFromTrash(shortcode: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val snapshotDir = File(getApplication<Application>().filesDir, "snapshots/$shortcode")
                if (snapshotDir.exists()) snapshotDir.deleteRecursively()
                db.reelDao().deleteByShortcode(shortcode)
            }
            _backupRestoreMessage.emit("Reel permanently deleted")
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val trashed = db.reelDao().getTrashedReelsOnce()
                trashed.forEach { reel ->
                    val snapshotDir = File(getApplication<Application>().filesDir, "snapshots/${reel.shortcode}")
                    if (snapshotDir.exists()) snapshotDir.deleteRecursively()
                }
                db.reelDao().emptyTrash()
            }
            _backupRestoreMessage.emit("Trash emptied")
        }
    }
}
