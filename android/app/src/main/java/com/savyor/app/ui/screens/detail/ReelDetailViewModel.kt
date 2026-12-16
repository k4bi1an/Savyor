package com.savyor.app.ui.screens.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.CategoryCorrectionEntity
import com.savyor.app.data.local.entity.CategoryEntity
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.work.WorkManagerScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pure per-visit state guard ensuring UNREAD -> REVIEWED happens at most once per screen entry
 * and never overwrites a user's manual status change (e.g., reverting back to UNREAD).
 */
class StatusAutoReviewGuard {
    private val autoMarkedIds = mutableSetOf<String>()
    private val manualOverrideIds = mutableSetOf<String>()

    fun shouldAutoMarkReviewed(
        reelId: String,
        processingState: String,
        currentStatus: String
    ): Boolean {
        if (reelId in autoMarkedIds || reelId in manualOverrideIds) return false
        if (processingState == "COMPLETED" && currentStatus.equals("UNREAD", ignoreCase = true)) {
            autoMarkedIds.add(reelId)
            return true
        }
        return false
    }

    fun recordManualStatusChange(reelId: String) {
        autoMarkedIds.add(reelId)
        manualOverrideIds.add(reelId)
    }
}

class ReelDetailViewModel(
    application: Application,
    private val shortcode: String
) : AndroidViewModel(application) {

    private val db = SavyorDatabase.getInstance(application)
    private val reelDao = db.reelDao()
    private val categoryDao = db.categoryDao()
    private val correctionDao = db.categoryCorrectionDao()
    private val settings = EncryptedSettingsManager(application)

    val reel: StateFlow<ReelEntity?> = reelDao.getReelByShortcodeFlow(shortcode)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val categories: StateFlow<List<CategoryEntity>> = categoryDao.getAllCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _showUseWhenCues = MutableStateFlow(settings.showUseWhenCues)
    val showUseWhenCues: StateFlow<Boolean> = _showUseWhenCues.asStateFlow()

    private val statusAutoReviewGuard = StatusAutoReviewGuard()
    private val gson = Gson()
    private val stringListType = object : TypeToken<List<String>>() {}.type

    val checkedItems: StateFlow<Set<String>> = reel
        .map { current ->
            if (current == null || current.checkedItemsJson.isBlank()) {
                emptySet()
            } else {
                runCatching {
                    gson.fromJson<List<String>>(current.checkedItemsJson, stringListType)
                        ?.toSet()
                        ?: emptySet()
                }.getOrDefault(emptySet())
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val _relatedReels = MutableStateFlow<List<ReelEntity>>(emptyList())
    val relatedReels: StateFlow<List<ReelEntity>> = _relatedReels.asStateFlow()

    private fun parseTagsSet(raw: String): Set<String> {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return emptySet()
        return runCatching {
            val list = if (trimmed.startsWith("[")) {
                gson.fromJson<List<String>>(trimmed, stringListType).orEmpty()
            } else {
                trimmed.split(",")
            }
            list.map { it.trim().removePrefix("#").lowercase() }.filter { it.isNotBlank() }.toSet()
        }.getOrDefault(emptySet())
    }

    init {
        viewModelScope.launch {
            reel.filterNotNull()
                .distinctUntilChangedBy { "${it.shortcode}|${it.category}|${it.creatorUsername}|${it.creator}|${it.tags}" }
                .collect { current ->
                    val currentCreator = current.creatorUsername.ifBlank { current.creator }.trim()
                    val related = withContext(Dispatchers.IO) {
                        val candidates = reelDao.getRelatedReelsCandidates(
                            excludeShortcode = current.shortcode,
                            creator = currentCreator,
                            category = current.category,
                            limit = 20
                        )
                        val currentTags = parseTagsSet(current.tags)

                        candidates
                            .map { candidate ->
                                var score = 0
                                val candCreator = candidate.creatorUsername.ifBlank { candidate.creator }.trim()
                                if (currentCreator.isNotBlank() &&
                                    candCreator.equals(currentCreator, ignoreCase = true)
                                ) {
                                    score += 3
                                }
                                if (candidate.category.equals(current.category, ignoreCase = true)) {
                                    score += 1
                                }
                                if (currentTags.isNotEmpty()) {
                                    val candTags = parseTagsSet(candidate.tags)
                                    score += (currentTags intersect candTags).size * 2
                                }
                                candidate to score
                            }
                            .filter { it.second > 0 }
                            .sortedByDescending { it.second }
                            .take(6)
                            .map { it.first }
                    }
                    _relatedReels.value = related
                }
        }
    }

    fun toggleCheckedItem(key: String) {
        viewModelScope.launch {
            val currentSet = checkedItems.value.toMutableSet()
            if (!currentSet.add(key)) {
                currentSet.remove(key)
            }
            val json = gson.toJson(currentSet.sorted())
            reelDao.updateCheckedItems(shortcode, json)
        }
    }

    fun refreshPreferences() {
        _showUseWhenCues.value = settings.showUseWhenCues
    }

    /**
     * Auto-transitions UNREAD -> REVIEWED at most once per screen entry / ViewModel session.
     * Never overwrites a status the user manually changed during this visit.
     */
    fun autoMarkReviewedIfNeeded(currentReel: ReelEntity) {
        if (statusAutoReviewGuard.shouldAutoMarkReviewed(
                reelId = currentReel.shortcode,
                processingState = currentReel.processingState,
                currentStatus = currentReel.status
            )
        ) {
            viewModelScope.launch {
                reelDao.updateStatus(currentReel.shortcode, "REVIEWED")
            }
        }
    }

    fun updateStatus(newStatus: String) {
        statusAutoReviewGuard.recordManualStatusChange(shortcode)
        viewModelScope.launch {
            reelDao.updateStatus(shortcode, newStatus)
        }
    }

    fun updateUserNote(note: String) {
        viewModelScope.launch {
            reelDao.updateUserNote(shortcode, note)
        }
    }

    fun toggleStarred() {
        viewModelScope.launch {
            val current = reel.value ?: return@launch
            reelDao.updateStarred(shortcode, !current.isStarred)
        }
    }

    fun reanalyzeReel(onEnqueued: () -> Unit) {
        viewModelScope.launch {
            val current = reel.value ?: return@launch
            WorkManagerScheduler(getApplication()).enqueueReel(current.cleanUrl, forceReanalyze = true)
            onEnqueued()
        }
    }

    fun updateCategory(newCategory: String) {
        viewModelScope.launch {
            val current = reel.value ?: return@launch
            if (current.category != newCategory) {
                correctionDao.insertCorrection(
                    CategoryCorrectionEntity(
                        reelShortcode = shortcode,
                        title = current.title,
                        fromCategory = current.category,
                        toCategory = newCategory
                    )
                )
                reelDao.updateCategory(shortcode, newCategory)
            }
        }
    }

    fun deleteReel(onDeleted: () -> Unit) {
        viewModelScope.launch {
            val snapshotDir = File(getApplication<Application>().filesDir, "snapshots/$shortcode")
            if (snapshotDir.exists()) {
                snapshotDir.deleteRecursively()
            }
            reelDao.deleteByShortcode(shortcode)
            onDeleted()
        }
    }
}
