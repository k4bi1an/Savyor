package com.savyor.app.ui.screens.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.CategoryCorrectionEntity
import com.savyor.app.data.local.entity.CategoryEntity
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.work.WorkManagerScheduler
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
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
