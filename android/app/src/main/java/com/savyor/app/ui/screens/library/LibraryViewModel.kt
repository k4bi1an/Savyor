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
import com.savyor.app.data.remote.InstagramExportParser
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
                val snapDir = File(getApplication<Application>().filesDir, "snapshots/$shortcode")
                if (snapDir.exists()) {
                    snapDir.deleteRecursively()
                }
                reelDao.deleteByShortcode(shortcode)
            }
        }
    )

    val pendingDeleteBanner: StateFlow<PendingDeleteBanner?> = softDeleteController.banner

    val categories: StateFlow<List<CategoryEntity>> = categoryDao.getAllCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeJobs: StateFlow<List<ReelEntity>> = reelDao.getActiveProcessingReels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
        val existing = downloadedAppUpdateFile
        if (existing != null && existing.exists()) {
            viewModelScope.launch { launchPendingInstaller(app, existing) }
            return
        }
        if (_isDownloadingAppUpdate.value) return
        _isDownloadingAppUpdate.value = true
        _appUpdateDownloadProgress.value = 0
        viewModelScope.launch {
            val res = appUpdateManager.downloadApk(app, info) { pct, _, _ ->
                _appUpdateDownloadProgress.value = pct
            }
            _isDownloadingAppUpdate.value = false
            res.fold(
                onSuccess = { apk ->
                    downloadedAppUpdateFile = apk
                    launchPendingInstaller(app, apk)
                },
                onFailure = { err ->
                    _snackbarMessage.emit("Update download failed: ${err.message}")
                }
            )
        }
    }

    private suspend fun launchPendingInstaller(app: Application, apk: File) {
        when (val launch = appUpdateManager.launchInstaller(app, apk)) {
            is AppInstallLaunchResult.LaunchedInstaller -> _pendingAppUpdate.value = null
            is AppInstallLaunchResult.NeedsInstallPermission -> {
                _snackbarMessage.emit("Allow 'Install unknown apps' for Savyor, then tap Update again")
            }
            is AppInstallLaunchResult.Error -> {
                _snackbarMessage.emit("Install failed: ${launch.message}")
            }
        }
    }

    private data class BaseFilterState(
        val status: String,
        val query: String,
        val starredOnly: Boolean,
        val sortOrder: SortOrder,
        val dateFilter: DateFilter,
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
            hiddenShortcodes = values[5] as Set<String>,
            refreshTick = values[6] as Long
        )
    }.flatMapLatest { state ->
        val searchMode = SearchAndFilterHelper.parseSearchMode(state.query)
        val baseFlow = when (searchMode) {
            is SearchMode.General -> {
                val ftsQuery = FtsQuerySanitizer.sanitizeForFts5(searchMode.query)
                if (ftsQuery != null) {
                    reelDao.searchReelsFts(ftsQuery).catch {
                        emitAll(reelDao.searchReelsFallback(searchMode.query))
                    }
                } else {
                    reelDao.searchReelsFallback(searchMode.query)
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
                matchesStar && matchesStatus && matchesCreator && matchesDate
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
        _selectedCategory
    ) { list, category ->
        if (category == "All") list else list.filter { it.category == category }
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

    fun clearAllFilters() {
        _searchQuery.value = ""
        _selectedCategory.value = "All"
        _selectedStatus.value = "All"
        _starredOnly.value = false
        _dateFilter.value = DateFilter.AnyTime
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
            }
            _refreshTrigger.value = System.currentTimeMillis()
            kotlinx.coroutines.delay(250L)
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
}
