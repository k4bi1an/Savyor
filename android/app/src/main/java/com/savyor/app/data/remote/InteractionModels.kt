package com.savyor.app.data.remote

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.Keep
import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

/**
 * Gemini Interactions API (`/v1beta/interactions`) & In-Note Assistant DTOs.
 * All classes carry @Keep + @SerializedName for R8 full-mode safety.
 */
@Keep
data class InteractionUsage(
    @SerializedName("total_input_tokens") val totalInputTokens: Long? = null,
    @SerializedName("total_output_tokens") val totalOutputTokens: Long? = null,
    @SerializedName("total_thought_tokens") val totalThoughtTokens: Long? = null,
    @SerializedName("total_tokens") val totalTokens: Long? = null
)

@Keep
data class InteractionError(
    @SerializedName("code") val code: String? = null,
    @SerializedName("message") val message: String? = null
)

@Keep
data class InteractionAnnotation(
    @SerializedName("type") val type: String? = null,
    @SerializedName("url") val url: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("start_index") val startIndex: Int? = null,
    @SerializedName("end_index") val endIndex: Int? = null
)

@Keep
data class InteractionContentBlock(
    @SerializedName("type") val type: String? = null,
    @SerializedName("text") val text: String? = null,
    @SerializedName("thought") val thought: Boolean? = null,
    @SerializedName("annotations") val annotations: List<InteractionAnnotation>? = null
)

@Keep
data class InteractionStep(
    @SerializedName("type") val type: String? = null,
    @SerializedName("content") val content: List<InteractionContentBlock>? = null,
    @SerializedName("result") val result: JsonElement? = null,
    @SerializedName("status") val status: String? = null,
    @SerializedName("url") val url: String? = null
)

@Keep
data class InteractionResponse(
    @SerializedName("id") val id: String? = null,
    @SerializedName("status") val status: String? = null,
    @SerializedName("error") val error: InteractionError? = null,
    @SerializedName("usage") val usage: InteractionUsage? = null,
    @SerializedName("steps") val steps: List<InteractionStep>? = null
)

@Keep
data class UrlContextCheckItem(
    val url: String = "",
    val status: String = ""
) {
    fun isBlockedOrUnsafe(): Boolean {
        val s = status.trim().lowercase()
        if (s.isEmpty()) return false
        return s.contains("unsafe") ||
            s.contains("error") ||
            s.contains("fail") ||
            s.contains("paywall") ||
            s.contains("login") ||
            s.contains("forbidden") ||
            s.contains("unsupported") ||
            s.contains("unavailable") ||
            s.contains("denied")
    }
}

@Keep
data class VerifiedCitationChip(
    val title: String,
    val url: String
)

@Keep
data class GitHubRepoItem(
    @SerializedName("full_name") val fullName: String = "",
    @SerializedName("html_url") val htmlUrl: String = "",
    @SerializedName("description") val description: String? = null,
    @SerializedName("stargazers_count") val stargazersCount: Int = 0,
    @SerializedName("language") val language: String? = null
)

@Keep
data class GitHubSearchResponse(
    @SerializedName("total_count") val totalCount: Int = 0,
    @SerializedName("items") val items: List<GitHubRepoItem>? = null
)

/**
 * Persists active background interaction IDs across WorkManager retries / network drops
 * so long YouTube agentic jobs resume polling cleanly without duplicating billing.
 */
interface InteractionCheckpointStore {
    fun getInteractionId(storageKey: String): String?
    fun saveInteractionId(storageKey: String, interactionId: String)
    fun clearInteractionId(storageKey: String)
}

class InMemoryInteractionCheckpointStore : InteractionCheckpointStore {
    private val map = mutableMapOf<String, String>()
    override fun getInteractionId(storageKey: String): String? = map[storageKey]
    override fun saveInteractionId(storageKey: String, interactionId: String) {
        map[storageKey] = interactionId
    }
    override fun clearInteractionId(storageKey: String) {
        map.remove(storageKey)
    }
}

class PrefsInteractionCheckpointStore(context: Context) : InteractionCheckpointStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("savyor_yt_checkpoints", Context.MODE_PRIVATE)

    override fun getInteractionId(storageKey: String): String? =
        prefs.getString(storageKey, null)?.takeIf { it.isNotBlank() }

    override fun saveInteractionId(storageKey: String, interactionId: String) {
        prefs.edit().putString(storageKey, interactionId).apply()
    }

    override fun clearInteractionId(storageKey: String) {
        prefs.edit().remove(storageKey).apply()
    }
}
