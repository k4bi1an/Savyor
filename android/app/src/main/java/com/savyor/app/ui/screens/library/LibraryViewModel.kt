package com.savyor.app.ui.screens.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import coil.Coil
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.FtsQuerySanitizer
import com.savyor.app.data.local.PendingDeleteBanner
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.SoftDeleteController
import com.savyor.app.data.local.entity.CategoryCorrectionEntity
import com.savyor.app.data.local.entity.CategoryEntity
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.AppInstallLaunchResult
import com.savyor.app.data.remote.AppUpdateCheckResult
import com.savyor.app.data.remote.AppUpdateInfo
import com.savyor.app.data.remote.AppUpdateManager
import com.savyor.app.data.remote.DiscoveredInstagramItem
import com.savyor.app.data.remote.ErrorMessageMapper
import com.savyor.app.data.remote.InstagramExportParser
import com.savyor.app.data.remote.LibraryAssistantClient
import com.savyor.app.data.remote.LibraryChatMessage
import com.savyor.app.data.remote.PlatformUrlParser
import com.savyor.app.data.remote.SourcePlatform
import com.savyor.app.ui.widget.SavyorWidgetProvider
import com.savyor.app.work.AppUpdateState
import com.savyor.app.work.BulkImportState
import com.savyor.app.work.BulkImportStatus
import com.savyor.app.work.BulkImportWorker
import com.savyor.app.work.EnqueueResult
import com.savyor.app.work.WorkManagerScheduler
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class ViewMode {
    GRID, LIST, COMPACT;

    fun next(): ViewMode = when (this) {
        GRID -> LIST
        LIST -> COMPACT
        COMPACT -> GRID
    }

    companion object {
        fun fromString(raw: String): ViewMode = entries.firstOrNull { it.name == raw } ?: GRID
    }
}

enum class SortOrder(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    TITLE_AZ("Title A–Z");

    companion object {
        fun fromString(raw: String): SortOrder = entries.firstOrNull { it.name == raw } ?: NEWEST
    }
}

enum class PlatformFilter(val label: String) {
    ALL("All"),
    INSTAGRAM("Instagram"),
    TIKTOK("TikTok"),
    YOUTUBE("YouTube");

    fun matches(reel: ReelEntity): Boolean {
        val dbPlatform = SourcePlatform.fromDb(reel.sourcePlatform)
        val effective = if (dbPlatform != SourcePlatform.INSTAGRAM) {
            dbPlatform
        } else {
            PlatformUrlParser.parseSync(reel.cleanUrl)?.platform ?: SourcePlatform.INSTAGRAM
        }
        return when (this) {
            ALL -> true
            INSTAGRAM -> effective == SourcePlatform.INSTAGRAM
            TIKTOK -> effective == SourcePlatform.TIKTOK
            YOUTUBE -> effective.isYouTube()
        }
    }
}

sealed class DateFilter {
    data object AnyTime : DateFilter()
    data object Today : DateFilter()
    data object Last7Days : DateFilter()
    data object Last30Days : DateFilter()
    data class SingleDay(val epochMillis: Long) : DateFilter()
    data class Range(val startMillis: Long, val endMillis: Long) : DateFilter()

    fun displayLabel(): String {
        val fmt = DateTimeFormatter.ofPattern("MMM d, yyyy")
        val shortFmt = DateTimeFormatter.ofPattern("MMM d")
        val zone = ZoneId.systemDefault()
        return when (this) {
            AnyTime -> "Any time"
            Today -> "Today"
            Last7Days -> "Past week"
            Last30Days -> "Past month"
            is SingleDay -> Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().format(fmt)
            is Range -> {
                val s = Instant.ofEpochMilli(startMillis).atZone(zone).toLocalDate().format(shortFmt)
                val e = Instant.ofEpochMilli(endMillis).atZone(zone).toLocalDate().format(shortFmt)
                "$s \u2013 $e"
            }
        }
    }

    fun matches(createdAtMillis: Long): Boolean {
        if (this is AnyTime) return true
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        return when (this) {
            AnyTime -> true
            Today -> {
                val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
                createdAtMillis in start..end
            }
            Last7Days -> {
                val start = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
                createdAtMillis >= start
            }
            Last30Days -> {
                val start = today.minusDays(29).atStartOfDay(zone).toInstant().toEpochMilli()
                createdAtMillis >= start
            }
            is SingleDay -> {
                val date = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.of("UTC")).toLocalDate()
                val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
                createdAtMillis in start..end
            }
            is Range -> {
                val sDate = Instant.ofEpochMilli(startMillis).atZone(ZoneId.of("UTC")).toLocalDate()
                val eDate = Instant.ofEpochMilli(endMillis).atZone(ZoneId.of("UTC")).toLocalDate()
                val start = minOf(sDate, eDate).atStartOfDay(zone).toInstant().toEpochMilli()
                val end = maxOf(sDate, eDate).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
                createdAtMillis in start..end
            }
        }
    }
}

sealed class SearchMode {
    data object Empty : SearchMode()
    data class Creator(val handle: String) : SearchMode()
    data class General(val query: String) : SearchMode()
}

object SearchAndFilterHelper {
    fun parseSearchMode(rawQuery: String): SearchMode {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return SearchMode.Empty
        if (trimmed.startsWith("@")) {
            val handle = trimmed.removePrefix("@").trim()
            return SearchMode.Creator(handle)
        }
        return SearchMode.General(trimmed)
    }

    fun matchesCreatorFilter(reel: ReelEntity, handle: String): Boolean {
        if (handle.isBlank()) {
            return reel.creatorUsername.isNotBlank() || reel.creator.isNotBlank()
        }
        val needle = handle.lowercase()
        return reel.creatorUsername.removePrefix("@").lowercase().contains(needle) ||
            reel.creator.removePrefix("@").lowercase().contains(needle)
    }

    fun matchesPlainKeyword(reel: ReelEntity, keyword: String): Boolean {
        val needle = keyword.trim().lowercase()
        if (needle.isEmpty()) return true
        return reel.title.lowercase().contains(needle) ||
            reel.summary.lowercase().contains(needle) ||
            reel.transcript.lowercase().contains(needle) ||
            (reel.originalTranscript?.lowercase()?.contains(needle) == true) ||
            reel.userNote.lowercase().contains(needle) ||
            reel.tags.lowercase().contains(needle) ||
            reel.visualMemory.lowercase().contains(needle) ||
            reel.structuredContent.lowercase().contains(needle) ||
            reel.keyTakeaways.lowercase().contains(needle) ||
            reel.extractedResources.lowercase().contains(needle) ||
            reel.creator.lowercase().contains(needle) ||
            reel.creatorUsername.lowercase().contains(needle)
    }
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val db = SavyorDatabase.getInstance(application)
    private val reelDao = db.reelDao()
    private val categoryDao = db.categoryDao()
    private val correctionDao = db.categoryCorrectionDao()
    private val scheduler = WorkManagerScheduler(application)
    private val settings = EncryptedSettingsManager(application)
    private val appUpdateManager = AppUpdateManager()

    private val softDeleteController = SoftDeleteController(
        scope = viewModelScope,
        onCommitDelete = { shortcode ->
            withContext(Dispatchers.IO) {
                reelDao.softDeleteToTrash(shortcode)
                SavyorWidgetProvider.refreshAll(getApplication())
            }
        }
    )

    private val libraryAssistantClient = LibraryAssistantClient()

    val pendingDeleteBanner: StateFlow<PendingDeleteBanner?> = softDeleteController.banner

    val trashedReels: StateFlow<List<ReelEntity>> = reelDao.getTrashedReels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val categories: StateFlow<List<CategoryEntity>> = categoryDao.getAllCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeJobs: StateFlow<List<ReelEntity>> = reelDao.getActiveProcessingReels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val failedReelsCount: StateFlow<Int> = reelDao.getAllReels()
        .map { list ->
            list.count { it.processingState == "FAILED" || it.status.equals("FAILED", ignoreCase = true) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _selectedCategory = MutableStateFlow("All")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _selectedStatus = MutableStateFlow("All")
    val selectedStatus: StateFlow<String> = _selectedStatus.asStateFlow()

    private val _starredOnly = MutableStateFlow(false)
    val starredOnly: StateFlow<Boolean> = _starredOnly.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _viewMode = MutableStateFlow(ViewMode.fromString(settings.libraryViewMode))
    val viewMode: StateFlow<ViewMode> = _viewMode.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.fromString(settings.librarySortOrder))
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _dateFilter = MutableStateFlow<DateFilter>(DateFilter.AnyTime)
    val dateFilter: StateFlow<DateFilter> = _dateFilter.asStateFlow()

    private val _selectedPlatform = MutableStateFlow(PlatformFilter.ALL)
    val selectedPlatform: StateFlow<PlatformFilter> = _selectedPlatform.asStateFlow()

    private val _selectedTag = MutableStateFlow<String?>(null)
    val selectedTag: StateFlow<String?> = _selectedTag.asStateFlow()

    private val _selectedShortcodes = MutableStateFlow<Set<String>>(emptySet())
    val selectedShortcodes: StateFlow<Set<String>> = _selectedShortcodes.asStateFlow()

    private val _libraryChatMessages = MutableStateFlow<List<LibraryChatMessage>>(emptyList())
    val libraryChatMessages: StateFlow<List<LibraryChatMessage>> = _libraryChatMessages.asStateFlow()

    private val _isAskingLibrary = MutableStateFlow(false)
    val isAskingLibrary: StateFlow<Boolean> = _isAskingLibrary.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _refreshTrigger = MutableStateFlow(0L)

    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _pendingAppUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val pendingAppUpdate: StateFlow<AppUpdateInfo?> = _pendingAppUpdate.asStateFlow()

    private val _isDownloadingAppUpdate = MutableStateFlow(false)
    val isDownloadingAppUpdate: StateFlow<Boolean> = _isDownloadingAppUpdate.asStateFlow()

    private val _appUpdateDownloadProgress = MutableStateFlow(0)
    val appUpdateDownloadProgress: StateFlow<Int> = _appUpdateDownloadProgress.asStateFlow()

    private val _showOnboarding = MutableStateFlow(!settings.hasCompletedOnboarding)
    val showOnboarding: StateFlow<Boolean> = _showOnboarding.asStateFlow()

    private val _discoveredImportItems = MutableStateFlow<List<DiscoveredInstagramItem>>(emptyList())
    val discoveredImportItems: StateFlow<List<DiscoveredInstagramItem>> = _discoveredImportItems.asStateFlow()

    val bulkImportStatus: StateFlow<BulkImportStatus> = BulkImportState.status

    private var downloadedAppUpdateFile: File? = null

    init {
        viewModelScope.launch {
            AppUpdateState.latestAppUpdate.collect { latest ->
                if (latest != null && !latest.versionName.equals(settings.dismissedAppUpdateVersion, ignoreCase = true)) {
                    _pendingAppUpdate.value = latest
                }
            }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                reconcileStalledJobs()
            }
            checkAppUpdateSilentlyIfNeeded()
        }
    }

    fun refreshOnboardingFlag() {
        _showOnboarding.value = !settings.hasCompletedOnboarding
    }

    fun completeOnboarding() {
        settings.hasCompletedOnboarding = true
        _showOnboarding.value = false
    }

    private suspend fun checkAppUpdateSilentlyIfNeeded() {
        val twelveHoursMs = 12L * 3600L * 1000L
        val now = System.currentTimeMillis()
        if ((now - settings.lastAppUpdateCheckMs) < twelveHoursMs) return
        when (val res = appUpdateManager.checkForUpdate()) {
            is AppUpdateCheckResult.UpdateAvailable -> {
                settings.lastAppUpdateCheckMs = System.currentTimeMillis()
                if (!res.info.versionName.equals(settings.dismissedAppUpdateVersion, ignoreCase = true)) {
                    _pendingAppUpdate.value = res.info
                }
            }
            is AppUpdateCheckResult.UpToDate -> {
                settings.lastAppUpdateCheckMs = System.currentTimeMillis()
            }
            is AppUpdateCheckResult.Error -> Unit
        }
    }

    fun dismissAppUpdate(versionName: String) {
        settings.dismissedAppUpdateVersion = versionName
        _pendingAppUpdate.value = null
    }

    fun downloadAndInstallPendingUpdate() {
        val info = _pendingAppUpdate.value ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            when (val launch = appUpdateManager.openReleasePage(app, info)) {
                is AppInstallLaunchResult.LaunchedInstaller -> _pendingAppUpdate.value = null
                is AppInstallLaunchResult.NeedsInstallPermission -> Unit
                is AppInstallLaunchResult.Error -> {
                    _snackbarMessage.emit("Could not open release: ${launch.message}")
                }
            }
        }
    }

    private data class BaseFilterState(
        val status: String,
        val query: String,
        val starredOnly: Boolean,
        val sortOrder: SortOrder,
        val dateFilter: DateFilter,
        val platformFilter: PlatformFilter,
        val hiddenShortcodes: Set<String>,
        val refreshTick: Long
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val baseFilteredReels: StateFlow<List<ReelEntity>> = combine(
        _selectedStatus,
        _searchQuery,
        _starredOnly,
        _sortOrder,
        _dateFilter,
        _selectedPlatform,
        softDeleteController.hiddenShortcodes,
        _refreshTrigger
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        BaseFilterState(
            status = values[0] as String,
            query = values[1] as String,
            starredOnly = values[2] as Boolean,
            sortOrder = values[3] as SortOrder,
            dateFilter = values[4] as DateFilter,
            platformFilter = values[5] as PlatformFilter,
            hiddenShortcodes = values[6] as Set<String>,
            refreshTick = values[7] as Long
        )
    }.flatMapLatest { state ->
        val searchMode = SearchAndFilterHelper.parseSearchMode(state.query)
        val baseFlow = when (searchMode) {
            is SearchMode.General -> {
                val ftsQuery = FtsQuerySanitizer.sanitizeForFts5(searchMode.query)
                val fallbackFlow = reelDao.searchReelsFallback(searchMode.query)
                if (ftsQuery != null) {
                    val ftsFlow = reelDao.searchReelsFts(ftsQuery).catch { emit(emptyList()) }
                    combine(ftsFlow, fallbackFlow) { fts, fb ->
                        (fts + fb).distinctBy { it.shortcode }
                    }
                } else {
                    fallbackFlow
                }
            }
            is SearchMode.Creator -> {
                if (state.status == "All") reelDao.getAllReels() else reelDao.getReelsByStatus(state.status)
            }
            SearchMode.Empty -> {
                if (state.status == "All") reelDao.getAllReels() else reelDao.getReelsByStatus(state.status)
            }
        }

        baseFlow.map { list ->
            val filtered = list.filter { reel ->
                if (reel.shortcode in state.hiddenShortcodes) return@filter false
                val matchesStar = !state.starredOnly || reel.isStarred
                val matchesStatus = when (searchMode) {
                    is SearchMode.General -> state.status == "All" || reel.status == state.status
                    else -> true
                }
                val matchesCreator = when (searchMode) {
                    is SearchMode.Creator -> SearchAndFilterHelper.matchesCreatorFilter(reel, searchMode.handle)
                    else -> true
                }
                val matchesDate = state.dateFilter.matches(reel.createdAt)
                val matchesPlatform = state.platformFilter.matches(reel)
                matchesStar && matchesStatus && matchesCreator && matchesDate && matchesPlatform
            }
            when (state.sortOrder) {
                SortOrder.NEWEST -> filtered.sortedByDescending { it.createdAt }
                SortOrder.OLDEST -> filtered.sortedBy { it.createdAt }
                SortOrder.TITLE_AZ -> filtered.sortedBy { it.title.lowercase() }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reels: StateFlow<List<ReelEntity>> = combine(
        baseFilteredReels,
        _selectedCategory,
        _selectedTag
    ) { list, category, tag ->
        list.filter { reel ->
            val matchesCat = category == "All" || reel.category == category
            val matchesTag = tag.isNullOrBlank() || reel.tags.contains(tag, ignoreCase = true)
            matchesCat && matchesTag
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun selectCategory(category: String) {
        _selectedCategory.value = category
    }

    fun selectStatus(status: String) {
        _selectedStatus.value = status
    }

    fun toggleStarredOnly() {
        _starredOnly.value = !_starredOnly.value
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setDateFilter(filter: DateFilter) {
        _dateFilter.value = filter
    }

    fun selectPlatform(platform: PlatformFilter) {
        _selectedPlatform.value = platform
    }

    fun selectTag(tag: String?) {
        _selectedTag.value = tag?.trim()?.takeIf { it.isNotBlank() }
    }

    fun filterByCreator(handle: String) {
        val clean = handle.trim().removePrefix("@")
        if (clean.isNotBlank()) {
            _selectedCategory.value = "All"
            _selectedTag.value = null
            _searchQuery.value = "@$clean"
        }
    }

    fun clearAllFilters() {
        _searchQuery.value = ""
        _selectedCategory.value = "All"
        _selectedStatus.value = "All"
        _starredOnly.value = false
        _dateFilter.value = DateFilter.AnyTime
        _selectedPlatform.value = PlatformFilter.ALL
        _selectedTag.value = null
    }

    fun softDeleteReel(reel: ReelEntity) {
        softDeleteController.softDelete(reel.shortcode, reel.title)
    }

    fun undoSoftDelete() {
        softDeleteController.undo()
    }

    private suspend fun reconcileStalledJobs() {
        val app = getApplication<Application>()
        val workManager = WorkManager.getInstance(app)
        val activeReels = reelDao.getActiveProcessingReelsOnce()
        val now = System.currentTimeMillis()
        activeReels.forEach { reel ->
            if (reel.title.startsWith("Processing reel @", ignoreCase = true)) {
                reelDao.clearLegacyPlaceholderTitle(reel.shortcode)
            }
            val infos = runCatching {
                workManager.getWorkInfosForUniqueWork("process_reel_${reel.shortcode}").get()
            }.getOrDefault(emptyList())
            val hasLiveWork = infos.any { info ->
                info.state == WorkInfo.State.ENQUEUED ||
                    info.state == WorkInfo.State.RUNNING ||
                    info.state == WorkInfo.State.BLOCKED
            }
            val staleWithoutUpdates = (now - reel.updatedAt) > 10L * 60L * 1000L
            val pastStartupGrace = (now - reel.updatedAt) > 5_000L
            if ((!hasLiveWork && pastStartupGrace) || staleWithoutUpdates) {
                if (hasLiveWork && staleWithoutUpdates) {
                    runCatching { workManager.cancelUniqueWork("process_reel_${reel.shortcode}") }
                }
                reelDao.updateProcessingAndStatus(
                    shortcode = reel.shortcode,
                    state = "FAILED",
                    status = "FAILED",
                    errorMessage = "Processing job timed out or was interrupted. Tap Retry to re-run.",
                    progress = 0,
                    detail = null
                )
            }
        }
    }

    fun refreshLibrary() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            refreshLibraryAndAwait()
        }
    }

    suspend fun refreshLibraryAndAwait() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        try {
            withContext(Dispatchers.IO) {
                reconcileStalledJobs()
                val app = getApplication<Application>()
                runCatching {
                    Coil.imageLoader(app).memoryCache?.clear()
                }
                SavyorWidgetProvider.refreshAll(app)
            }
            _refreshTrigger.value = System.currentTimeMillis()
            kotlinx.coroutines.delay(450L)
        } finally {
            _isRefreshing.value = false
        }
    }

    fun retryReel(url: String) {
        viewModelScope.launch {
            when (val res = scheduler.enqueueReel(url, forceReanalyze = true)) {
                is EnqueueResult.Success -> _snackbarMessage.emit("Retrying reel analysis...")
                is EnqueueResult.InvalidUrl -> _snackbarMessage.emit(res.message)
                is EnqueueResult.Error -> _snackbarMessage.emit("Retry failed: ${res.message}")
            }
        }
    }

    fun retryAllFailedReels() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                scheduler.retryAllFailedReels()
            }
            if (count > 0) {
                _snackbarMessage.emit("Retrying $count failed reel${if (count == 1) "" else "s"}...")
            } else {
                _snackbarMessage.emit("No failed reels to retry")
            }
        }
    }

    fun clearFailedReels() {
        viewModelScope.launch {
            val failed = withContext(Dispatchers.IO) {
                reelDao.getFailedReelsOnce()
            }
            if (failed.isEmpty()) return@launch
            withContext(Dispatchers.IO) {
                failed.forEach { reel ->
                    val snapDir = File(getApplication<Application>().filesDir, "snapshots/${reel.shortcode}")
                    if (snapDir.exists()) snapDir.deleteRecursively()
                    reelDao.deleteByShortcode(reel.shortcode)
                }
            }
            _snackbarMessage.emit("Cleared ${failed.size} failed reel(s)")
        }
    }

    fun cycleReelStatus(reel: ReelEntity) {
        val nextStatus = when (reel.status.trim().uppercase()) {
            "UNREAD" -> "REVIEWED"
            "REVIEWED" -> "TRIED"
            "TRIED" -> "UNREAD"
            else -> "REVIEWED"
        }
        viewModelScope.launch {
            reelDao.updateStatus(reel.shortcode, nextStatus)
            val label = nextStatus.lowercase().replaceFirstChar { it.uppercase() }
            _snackbarMessage.emit("Marked as $label")
        }
    }

    fun toggleViewMode() {
        val next = _viewMode.value.next()
        _viewMode.value = next
        settings.libraryViewMode = next.name
    }

    fun setSortOrder(order: SortOrder) {
        _sortOrder.value = order
        settings.librarySortOrder = order.name
    }

    fun enqueueReel(url: String) {
        viewModelScope.launch {
            when (val res = scheduler.enqueueReel(url)) {
                is EnqueueResult.Success -> {
                    val msg = if (res.isNew) "Reel queued for analysis" else "Reel already exists in library"
                    _snackbarMessage.emit(msg)
                }
                is EnqueueResult.InvalidUrl -> _snackbarMessage.emit(res.message)
                is EnqueueResult.Error -> _snackbarMessage.emit("Error: ${res.message}")
            }
        }
    }

    fun discoverBulkImportFromUri(uri: Uri) {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val existing = reelDao.getAllShortcodes().toSet()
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
                _snackbarMessage.emit("No Instagram reel or post links found in file")
            }
        }
    }

    fun discoverBulkImportFromText(rawText: String) {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val existing = reelDao.getAllShortcodes().toSet()
                InstagramExportParser.parseMultiUrlText(rawText, existing)
            }
            _discoveredImportItems.value = items
            if (items.isEmpty()) {
                _snackbarMessage.emit("No valid Instagram links found")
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
            _snackbarMessage.emit("Queued ${selectedUrls.size} items sequentially on Wi-Fi")
        }
    }

    fun pauseBulkImport() {
        BulkImportWorker.pause(getApplication())
        viewModelScope.launch {
            _snackbarMessage.emit("Bulk import paused")
        }
    }

    fun cancelBulkImport() {
        BulkImportWorker.cancel(getApplication())
        viewModelScope.launch {
            _snackbarMessage.emit("Bulk import cancelled")
        }
    }

    fun addCategory(name: String) {
        viewModelScope.launch {
            val clean = name.trim()
            if (clean.isNotBlank()) {
                categoryDao.insert(CategoryEntity(name = clean, isDefault = false, displayOrder = 99))
                _snackbarMessage.emit("Category \"$clean\" created")
            }
        }
    }

    fun deleteCategory(name: String) {
        viewModelScope.launch {
            categoryDao.deleteCustomCategory(name)
            if (_selectedCategory.value == name) {
                _selectedCategory.value = "All"
            }
            _snackbarMessage.emit("Category \"$name\" deleted")
        }
    }

    fun reorderCategories(orderedIds: List<Long>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                categoryDao.updateCategoryOrder(orderedIds)
            }
        }
    }

    fun moveReelToCategory(reel: ReelEntity, newCategory: String) {
        if (reel.category == newCategory) return
        viewModelScope.launch {
            correctionDao.insertCorrection(
                CategoryCorrectionEntity(
                    reelShortcode = reel.shortcode,
                    title = reel.title,
                    fromCategory = reel.category,
                    toCategory = newCategory
                )
            )
            reelDao.updateCategory(reel.shortcode, newCategory)
            _snackbarMessage.emit("Moved to \"$newCategory\"")
        }
    }

    // --- Multi-Select Batch Triage ---
    fun toggleSelection(shortcode: String) {
        val current = _selectedShortcodes.value
        _selectedShortcodes.value = if (shortcode in current) current - shortcode else current + shortcode
    }

    fun selectAllVisible(shortcodes: List<String>) {
        _selectedShortcodes.value = shortcodes.toSet()
    }

    fun clearSelection() {
        _selectedShortcodes.value = emptySet()
    }

    fun batchMoveCategory(newCategory: String) {
        val targets = _selectedShortcodes.value.toList()
        if (targets.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                targets.forEach { reelDao.updateCategory(it, newCategory) }
            }
            _selectedShortcodes.value = emptySet()
            _snackbarMessage.emit("Moved ${targets.size} reel(s) to \"$newCategory\"")
        }
    }

    fun batchSetStatus(newStatus: String) {
        val targets = _selectedShortcodes.value.toList()
        if (targets.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                targets.forEach { reelDao.updateStatus(it, newStatus) }
                SavyorWidgetProvider.refreshAll(getApplication())
            }
            _selectedShortcodes.value = emptySet()
            _snackbarMessage.emit("Marked ${targets.size} reel(s) as $newStatus")
        }
    }

    fun batchToggleStarred(starred: Boolean) {
        val targets = _selectedShortcodes.value.toList()
        if (targets.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                targets.forEach { reelDao.updateStarred(it, starred) }
                SavyorWidgetProvider.refreshAll(getApplication())
            }
            _selectedShortcodes.value = emptySet()
            _snackbarMessage.emit(if (starred) "Starred ${targets.size} reel(s)" else "Unstarred ${targets.size} reel(s)")
        }
    }

    fun batchMoveToTrash() {
        val targets = _selectedShortcodes.value.toList()
        if (targets.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                targets.forEach { reelDao.softDeleteToTrash(it) }
                SavyorWidgetProvider.refreshAll(getApplication())
            }
            _selectedShortcodes.value = emptySet()
            _snackbarMessage.emit("Moved ${targets.size} reel(s) to Recently Deleted")
        }
    }

    fun buildSelectedMarkdownBundle(): String {
        val selected = _selectedShortcodes.value
        val matching = reels.value.filter { it.shortcode in selected }
        return matching.joinToString("\n\n---\n\n") { reel ->
            buildString {
                appendLine("# ${reel.title.ifBlank { "Saved Reel" }}")
                if (reel.creator.isNotBlank()) appendLine("**Creator:** @${reel.creator} | **Category:** ${reel.category}")
                if (reel.useWhen.isNotBlank()) appendLine("**Use when:** ${reel.useWhen}")
                if (reel.summary.isNotBlank()) appendLine("\n${reel.summary}")
                if (reel.cleanUrl.isNotBlank()) appendLine("\nSource: ${reel.cleanUrl}")
            }.trim()
        }
    }

    // --- Recently Deleted (Trash) ---
    fun restoreFromTrash(shortcode: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                reelDao.restoreFromTrash(shortcode)
                SavyorWidgetProvider.refreshAll(getApplication())
            }
            _snackbarMessage.emit("Reel restored to library")
        }
    }

    fun permanentlyDeleteFromTrash(shortcode: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val snapDir = File(getApplication<Application>().filesDir, "snapshots/$shortcode")
                if (snapDir.exists()) snapDir.deleteRecursively()
                reelDao.deleteByShortcode(shortcode)
            }
            _snackbarMessage.emit("Permanently deleted")
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val trashed = reelDao.getTrashedReelsOnce()
                trashed.forEach { r ->
                    val snapDir = File(getApplication<Application>().filesDir, "snapshots/${r.shortcode}")
                    if (snapDir.exists()) snapDir.deleteRecursively()
                }
                reelDao.emptyTrash()
            }
            _snackbarMessage.emit("Recently Deleted emptied")
        }
    }

    // --- Cross-Library AI Assistant ---
    fun askLibrary(question: String, scopeCategory: String = _selectedCategory.value) {
        val clean = question.trim()
        if (clean.isBlank() || _isAskingLibrary.value) return
        val userMsg = LibraryChatMessage(
            id = java.util.UUID.randomUUID().toString(),
            isUser = true,
            text = clean
        )
        _libraryChatMessages.value = _libraryChatMessages.value + userMsg
        _isAskingLibrary.value = true

        viewModelScope.launch {
            try {
                val reply = libraryAssistantClient.askLibrary(
                    apiKey = settings.geminiApiKey,
                    query = clean,
                    reelDao = reelDao,
                    categoryFilter = scopeCategory,
                    modelMode = settings.geminiModelMode
                )
                val aiMsg = LibraryChatMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    isUser = false,
                    text = reply.answerText,
                    citedReels = reply.citedReels,
                    coverageLabel = reply.coverageLabel
                )
                _libraryChatMessages.value = _libraryChatMessages.value + aiMsg
            } catch (e: Exception) {
                val mapped = ErrorMessageMapper.map(e, stage = "AI Analysis")
                val errMsg = LibraryChatMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    isUser = false,
                    text = mapped.userMessage,
                    isError = true
                )
                _libraryChatMessages.value = _libraryChatMessages.value + errMsg
            } finally {
                _isAskingLibrary.value = false
            }
        }
    }

    fun clearLibraryChat() {
        _libraryChatMessages.value = emptyList()
    }
}
