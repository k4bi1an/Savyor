package com.savyor.app.data.local

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PendingDeleteBanner(
    val shortcode: String,
    val title: String,
    val secondsRemaining: Int
)

/**
 * Coordinates soft-delete with a 6-second Undo window.
 * Immediately hides the target shortcode from UI lists, counts down 6..1s,
 * restores immediately on [undo], and invokes [onCommitDelete] only when the timer expires.
 */
class SoftDeleteController(
    private val scope: CoroutineScope,
    private val countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS,
    private val tickDelayMs: Long = 1_000L,
    private val onCommitDelete: suspend (shortcode: String) -> Unit
) {
    companion object {
        const val DEFAULT_COUNTDOWN_SECONDS = 6
    }

    private val _hiddenShortcodes = MutableStateFlow<Set<String>>(emptySet())
    val hiddenShortcodes: StateFlow<Set<String>> = _hiddenShortcodes.asStateFlow()

    private val _banner = MutableStateFlow<PendingDeleteBanner?>(null)
    val banner: StateFlow<PendingDeleteBanner?> = _banner.asStateFlow()

    private var timerJob: Job? = null
    private var activeShortcode: String? = null

    fun softDelete(shortcode: String, title: String) {
        val previous = activeShortcode
        timerJob?.cancel()
        if (previous != null && previous != shortcode) {
            scope.launch {
                onCommitDelete(previous)
                _hiddenShortcodes.value = _hiddenShortcodes.value - previous
            }
        }

        activeShortcode = shortcode
        _hiddenShortcodes.value = _hiddenShortcodes.value + shortcode
        _banner.value = PendingDeleteBanner(
            shortcode = shortcode,
            title = title,
            secondsRemaining = countdownSeconds
        )

        timerJob = scope.launch {
            for (sec in countdownSeconds downTo 1) {
                _banner.value = PendingDeleteBanner(
                    shortcode = shortcode,
                    title = title,
                    secondsRemaining = sec
                )
                delay(tickDelayMs)
            }
            activeShortcode = null
            _banner.value = null
            onCommitDelete(shortcode)
            _hiddenShortcodes.value = _hiddenShortcodes.value - shortcode
        }
    }

    fun undo(): Boolean {
        val current = activeShortcode ?: return false
        timerJob?.cancel()
        timerJob = null
        activeShortcode = null
        _banner.value = null
        _hiddenShortcodes.value = _hiddenShortcodes.value - current
        return true
    }

    fun flushPendingNow() {
        val current = activeShortcode ?: return
        timerJob?.cancel()
        timerJob = null
        activeShortcode = null
        _banner.value = null
        scope.launch {
            onCommitDelete(current)
            _hiddenShortcodes.value = _hiddenShortcodes.value - current
        }
    }
}
