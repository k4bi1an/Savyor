package com.savyor.app.ui.screens.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.QuotaSnapshot
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.AssistantReplyResult
import com.savyor.app.data.remote.ChatRole
import com.savyor.app.data.remote.InNoteAssistantClient
import com.savyor.app.data.remote.InNoteChatMessage
import com.savyor.app.domain.model.ExtractedResource
import com.savyor.app.domain.model.StructuredContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

sealed class PendingAssistantAction {
    data class FreeText(val prompt: String) : PendingAssistantAction()
    data class SummarizeLink(val url: String, val name: String) : PendingAssistantAction()
    data object ExplainSimply : PendingAssistantAction()
    data object SummarizeAllLinks : PendingAssistantAction()
    data object FindRelatedLinks : PendingAssistantAction()
}

class InNoteChatViewModel(
    application: Application,
    private val shortcode: String,
    private val assistantClient: InNoteAssistantClient = InNoteAssistantClient(
        quotaTracker = QuotaTracker(application)
    ),
    private val quotaTracker: QuotaTracker = QuotaTracker(application),
    private val settings: EncryptedSettingsManager = EncryptedSettingsManager(application),
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val minSendIntervalMs: Long = 1_500L
) : AndroidViewModel(application) {

    private val db = SavyorDatabase.getInstance(application)
    private val reelDao = db.reelDao()

    private val _messages = MutableStateFlow<List<InNoteChatMessage>>(emptyList())
    val messages: StateFlow<List<InNoteChatMessage>> = _messages.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _quotaSnapshot = MutableStateFlow(quotaTracker.getSnapshot())
    val quotaSnapshot: StateFlow<QuotaSnapshot> = _quotaSnapshot.asStateFlow()

    private val _pendingLowQuotaAction = MutableStateFlow<PendingAssistantAction?>(null)
    val pendingLowQuotaAction: StateFlow<PendingAssistantAction?> = _pendingLowQuotaAction.asStateFlow()

    private var lastSendStartedAtMs: Long = 0L

    fun refreshQuota() {
        _quotaSnapshot.value = quotaTracker.getSnapshot()
    }

    fun isLowQuota(): Boolean {
        val snap = quotaTracker.getSnapshot()
        _quotaSnapshot.value = snap
        return snap.hit429 || snap.remainingPercent < 10
    }

    fun dismissQuotaWarning() {
        _pendingLowQuotaAction.value = null
    }

    fun requestSendMessage(
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?,
        text: String
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        dispatchOrWarnLowQuota(reel, resources, structured, PendingAssistantAction.FreeText(trimmed))
    }

    fun requestExplainSimply(
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?
    ) {
        dispatchOrWarnLowQuota(reel, resources, structured, PendingAssistantAction.ExplainSimply)
    }

    fun requestSummarizeAllLinks(
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?
    ) {
        dispatchOrWarnLowQuota(reel, resources, structured, PendingAssistantAction.SummarizeAllLinks)
    }

    fun requestFindRelatedLinks(
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?
    ) {
        dispatchOrWarnLowQuota(reel, resources, structured, PendingAssistantAction.FindRelatedLinks)
    }

    fun requestSummarizeSingleLink(
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?,
        url: String,
        name: String
    ) {
        dispatchOrWarnLowQuota(reel, resources, structured, PendingAssistantAction.SummarizeLink(url, name))
    }

    fun confirmSendAnyway(
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?
    ) {
        val action = _pendingLowQuotaAction.value ?: return
        _pendingLowQuotaAction.value = null
        executeAction(reel, resources, structured, action)
    }

    private fun dispatchOrWarnLowQuota(
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?,
        action: PendingAssistantAction
    ) {
        if (_isSending.value) return
        val now = nowMsProvider()
        if (lastSendStartedAtMs > 0L && (now - lastSendStartedAtMs) < minSendIntervalMs) {
            return
        }
        if (isLowQuota()) {
            _pendingLowQuotaAction.value = action
            return
        }
        executeAction(reel, resources, structured, action)
    }

    private fun executeAction(
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?,
        action: PendingAssistantAction
    ) {
        if (_isSending.value) return
        val now = nowMsProvider()
        if (lastSendStartedAtMs > 0L && (now - lastSendStartedAtMs) < minSendIntervalMs) {
            return
        }

        val apiKey = settings.geminiApiKey
        if (apiKey.isBlank()) {
            appendAssistantMessage(
                AssistantReplyResult(text = "Please add your Gemini API key in Settings first."),
                isError = true
            )
            return
        }

        lastSendStartedAtMs = now
        _isSending.value = true

        val userDisplayText = when (action) {
            is PendingAssistantAction.FreeText -> action.prompt
            PendingAssistantAction.ExplainSimply -> "Explain simply"
            PendingAssistantAction.SummarizeAllLinks -> "Summarize links"
            PendingAssistantAction.FindRelatedLinks -> "Find related links"
            is PendingAssistantAction.SummarizeLink -> "Summarize ${action.name.ifBlank { action.url }}"
        }

        val priorHistory = _messages.value
        val userMessage = InNoteChatMessage(
            id = UUID.randomUUID().toString(),
            role = ChatRole.USER,
            text = userDisplayText
        )
        _messages.value = InNoteAssistantClient.trimHistoryToLastFourTurns(priorHistory + userMessage)

        viewModelScope.launch {
            try {
                val reply = when (action) {
                    is PendingAssistantAction.FreeText -> assistantClient.askInNote(
                        apiKey = apiKey,
                        reel = reel,
                        resources = resources,
                        history = priorHistory,
                        userQuestion = action.prompt
                    )
                    PendingAssistantAction.ExplainSimply -> assistantClient.askInNote(
                        apiKey = apiKey,
                        reel = reel,
                        resources = resources,
                        history = priorHistory,
                        userQuestion = "Explain the core idea and steps of this saved item in super simple, beginner-friendly plain language."
                    )
                    PendingAssistantAction.SummarizeAllLinks -> {
                        val urls = resources.mapNotNull { it.url.takeIf { u -> u.startsWith("http", ignoreCase = true) } }
                            .distinct()
                            .take(4)
                        if (urls.isEmpty()) {
                            AssistantReplyResult(text = "This note doesn't have external web links to summarize yet.")
                        } else {
                            assistantClient.askInNote(
                                apiKey = apiKey,
                                reel = reel,
                                resources = resources,
                                history = priorHistory,
                                userQuestion = "Summarize each of these extracted links concisely and explain how they connect to this note.",
                                explicitUrlsToRead = urls
                            )
                        }
                    }
                    PendingAssistantAction.FindRelatedLinks -> assistantClient.findRelatedLinks(
                        apiKey = apiKey,
                        reel = reel,
                        resources = resources,
                        structured = structured
                    )
                    is PendingAssistantAction.SummarizeLink -> assistantClient.summarizeLink(
                        apiKey = apiKey,
                        reel = reel,
                        resources = resources,
                        url = action.url,
                        linkName = action.name
                    )
                }
                appendAssistantMessage(reply, isError = false)
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not reach Gemini right now."
                appendAssistantMessage(AssistantReplyResult(text = msg), isError = true)
            } finally {
                _quotaSnapshot.value = quotaTracker.getSnapshot()
                _isSending.value = false
            }
        }
    }

    private fun appendAssistantMessage(reply: AssistantReplyResult, isError: Boolean) {
        val assistantMsg = InNoteChatMessage(
            id = UUID.randomUUID().toString(),
            role = ChatRole.ASSISTANT,
            text = reply.text,
            citations = reply.citations,
            blockedUrlForBrowser = reply.blockedUrlForBrowser,
            githubRepos = reply.githubRepos,
            searchChips = reply.searchChips,
            isError = isError
        )
        _messages.value = InNoteAssistantClient.trimHistoryToLastFourTurns(_messages.value + assistantMsg)
    }

    fun addReplyToMyNote(messageId: String, onSaved: () -> Unit = {}) {
        val target = _messages.value.firstOrNull { it.id == messageId && it.role == ChatRole.ASSISTANT }
            ?: return
        val appendContent = buildString {
            append(InNoteAssistantClient.stripMarkdownForPlainNote(target.text))
            if (target.citations.isNotEmpty()) {
                val baseText = InNoteAssistantClient.stripMarkdownForPlainNote(target.text)
                target.citations.forEach { cite ->
                    if (!baseText.contains(cite.url, ignoreCase = true)) {
                        appendLine()
                        append("• ${cite.title}: ${cite.url}")
                    }
                }
            }
            if (target.githubRepos.isNotEmpty()) {
                target.githubRepos.forEach { repo ->
                    appendLine()
                    append("• ${repo.fullName}: ${repo.htmlUrl}")
                }
            }
            if (target.searchChips.isNotEmpty()) {
                target.searchChips.forEach { query ->
                    appendLine()
                    append("• Search: $query")
                }
            }
        }.trim()
        if (appendContent.isEmpty()) return

        viewModelScope.launch {
            val current = reelDao.getReelByShortcode(shortcode) ?: return@launch
            val existing = current.userNote.trim()
            val merged = if (existing.isBlank()) appendContent else "$existing\n\n$appendContent"
            reelDao.updateUserNote(shortcode, merged)
            _messages.value = _messages.value.map { msg ->
                if (msg.id == messageId) msg.copy(addedToMyNote = true) else msg
            }
            onSaved()
        }
    }
}
