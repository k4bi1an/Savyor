package com.savyor.app.data.remote

import androidx.annotation.Keep
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.domain.model.ExtractedResource
import com.savyor.app.domain.model.StructuredContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

enum class ChatRole { USER, ASSISTANT }

@Keep
data class InNoteChatMessage(
    val id: String,
    val role: ChatRole,
    val text: String,
    val citations: List<VerifiedCitationChip> = emptyList(),
    val blockedUrlForBrowser: String? = null,
    val githubRepos: List<GitHubRepoItem> = emptyList(),
    val searchChips: List<String> = emptyList(),
    val isError: Boolean = false,
    val addedToMyNote: Boolean = false
)

sealed class GitHubSearchOutcome {
    data class Success(val repos: List<GitHubRepoItem>) : GitHubSearchOutcome()
    data class RateLimited(val message: String) : GitHubSearchOutcome()
    data class Failed(val message: String) : GitHubSearchOutcome()
}

data class AssistantReplyResult(
    val text: String,
    val citations: List<VerifiedCitationChip> = emptyList(),
    val blockedUrlForBrowser: String? = null,
    val githubRepos: List<GitHubRepoItem> = emptyList(),
    val searchChips: List<String> = emptyList(),
    val tokensUsed: Long = 0L
)

class InNoteAssistantClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val githubClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build(),
    private val gson: Gson = GsonBuilder().disableHtmlEscaping().create(),
    private val quotaTracker: QuotaTracker? = null
) {
    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com"
        const val CHAT_MODEL = "gemini-3.5-flash-lite"
        const val CHAT_MAX_OUTPUT_TOKENS = 2048
        const val MAX_NOTE_CONTEXT_CHARS = 3000
        const val MAX_HISTORY_MESSAGES = 8 // 4 user/assistant turns
        const val PAYWALL_FALLBACK_MESSAGE =
            "This link can't be read automatically (paywall or login required)"

        private val URL_EXTRACT_REGEX = Regex("""https?://[^\s)\]>,"'`]+""", RegexOption.IGNORE_CASE)

        val STRICT_SYSTEM_INSTRUCTION = """
You are Savyor's In-Note Assistant. Answer clearly and concisely using ONLY the provided saved note context and verified tool outputs (such as url_context).
STRICT RULES:
1. NEVER invent, guess, or recall external URLs from memory. Only output a URL if it was explicitly provided in the saved note context OR returned by the url_context tool.
2. If url_context cannot access a URL (paywall, login, unsafe, or unsupported), state honestly that the page could not be read automatically.
3. Keep replies tight, scannable, and directly useful for someone reviewing their saved note.
        """.trimIndent()

        fun trimHistoryToLastFourTurns(messages: List<InNoteChatMessage>): List<InNoteChatMessage> {
            return if (messages.size <= MAX_HISTORY_MESSAGES) {
                messages
            } else {
                messages.takeLast(MAX_HISTORY_MESSAGES)
            }
        }

        fun extractUrlsFromText(text: String): List<String> {
            return URL_EXTRACT_REGEX.findAll(text)
                .mapNotNull { LinkExtractor.normalizeUrl(it.value) }
                .distinct()
                .toList()
        }

        fun buildBoundedNoteContext(
            reel: ReelEntity,
            resources: List<ExtractedResource>,
            maxChars: Int = MAX_NOTE_CONTEXT_CHARS
        ): String {
            val raw = buildString {
                if (reel.title.isNotBlank()) appendLine("Title: ${reel.title.trim()}")
                appendLine("Category: ${reel.category} | Platform: ${reel.sourcePlatform}")
                if (reel.creatorUsername.isNotBlank() || reel.creator.isNotBlank()) {
                    appendLine("Creator: @${reel.creatorUsername.ifBlank { reel.creator }.removePrefix("@")}")
                }
                if (reel.summary.isNotBlank()) {
                    appendLine("Summary: ${reel.summary.trim()}")
                }
                val takeaways: List<String> = runCatching {
                    val t = object : TypeToken<List<String>>() {}.type
                    Gson().fromJson<List<String>>(reel.keyTakeaways, t)
                }.getOrNull().orEmpty()
                if (takeaways.isNotEmpty()) {
                    appendLine("Key takeaways:")
                    takeaways.forEach { appendLine("- $it") }
                }
                if (resources.isNotEmpty()) {
                    appendLine("Links:")
                    resources.forEach { res ->
                        val urlPart = if (res.url.isNotBlank()) " (${res.url})" else ""
                        appendLine("- ${res.name}$urlPart: ${res.description}")
                    }
                }
                if (reel.userNote.isNotBlank()) {
                    appendLine("User personal note: ${reel.userNote.trim()}")
                }
                if (reel.transcript.isNotBlank()) {
                    appendLine("Transcript: ${reel.transcript.trim()}")
                }
            }.trim()

            if (raw.length <= maxChars) return raw
            return raw.take(maxChars - 3).trimEnd() + "..."
        }

        fun isTechOrCodingItem(
            reel: ReelEntity,
            resources: List<ExtractedResource>,
            structured: StructuredContent?
        ): Boolean {
            val cat = reel.category.lowercase()
            if (cat.contains("tech") || cat.contains("code") || cat.contains("dev") || cat.contains("ai")) {
                return true
            }
            if (resources.any { it.kind.equals("REPO", ignoreCase = true) || it.url.contains("github.com/", ignoreCase = true) }) {
                return true
            }
            if (structured != null) {
                if (!structured.commands.isNullOrEmpty() || !structured.codeSnippets.isNullOrEmpty()) return true
                if (structured.noteType.equals("code", ignoreCase = true)) return true
            }
            return false
        }

        fun parseGitHubSearchJson(json: String): List<GitHubRepoItem> {
            val parsed = runCatching { Gson().fromJson(json, GitHubSearchResponse::class.java) }.getOrNull()
            return parsed?.items.orEmpty()
                .filter { it.fullName.isNotBlank() && it.htmlUrl.startsWith("https://github.com/") }
                .take(4)
        }

        fun buildSearchChipUrl(query: String): String {
            val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
            return "https://www.google.com/search?q=$encoded"
        }
    }

    internal fun buildChatInteractionPayload(
        prompt: String,
        enableUrlContext: Boolean,
        systemInstruction: String = STRICT_SYSTEM_INSTRUCTION
    ): String {
        val payload = LinkedHashMap<String, Any>().apply {
            put("model", CHAT_MODEL)
            put("system_instruction", systemInstruction)
            put("input", prompt)
            put(
                "generation_config",
                mapOf(
                    "max_output_tokens" to CHAT_MAX_OUTPUT_TOKENS,
                    "temperature" to 0.3
                )
            )
            if (enableUrlContext) {
                put("tools", listOf(mapOf("type" to "url_context")))
            }
        }
        return gson.toJson(payload)
    }

    suspend fun askInNote(
        apiKey: String,
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        history: List<InNoteChatMessage>,
        userQuestion: String,
        explicitUrlsToRead: List<String> = emptyList()
    ): AssistantReplyResult = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Configure your Gemini API key in Settings first." }

        val noteContext = buildBoundedNoteContext(reel, resources)
        val urlsFromQuestion = extractUrlsFromText(userQuestion)
        val asksAboutNoteLinks = userQuestion.contains("link", ignoreCase = true) ||
            userQuestion.contains("summarize", ignoreCase = true) ||
            userQuestion.contains("url", ignoreCase = true) ||
            userQuestion.contains("repo", ignoreCase = true)

        val candidateNoteUrls = if (asksAboutNoteLinks) {
            resources.mapNotNull { LinkExtractor.normalizeUrl(it.url, it.kind) }
                .filter { it.startsWith("https://", ignoreCase = true) }
        } else {
            emptyList()
        }

        val targetUrls = (explicitUrlsToRead + urlsFromQuestion + candidateNoteUrls)
            .mapNotNull { LinkExtractor.normalizeUrl(it) }
            .filter { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
            .distinct()
            .take(4)

        val enableUrlContext = targetUrls.isNotEmpty()
        val trimmedHistory = trimHistoryToLastFourTurns(history)
        val historyBlock = if (trimmedHistory.isNotEmpty()) {
            buildString {
                appendLine("Recent conversation:")
                trimmedHistory.forEach { msg ->
                    val speaker = if (msg.role == ChatRole.USER) "User" else "Assistant"
                    appendLine("$speaker: ${msg.text.take(400)}")
                }
            }
        } else ""

        val urlDirective = if (targetUrls.isNotEmpty()) {
            "\nURLs to inspect with url_context:\n" + targetUrls.joinToString("\n") { "- $it" }
        } else ""

        val fullPrompt = """
Saved Note Context:
$noteContext

$historyBlock
$urlDirective
User Request:
${userQuestion.trim()}
        """.trimIndent()

        val rawResponse = executeInteractionPost(
            apiKey = apiKey,
            payloadJson = buildChatInteractionPayload(
                prompt = fullPrompt,
                enableUrlContext = enableUrlContext
            )
        )
        parseChatInteractionResponse(rawResponse, targetUrls)
    }

    suspend fun summarizeLink(
        apiKey: String,
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        url: String,
        linkName: String = ""
    ): AssistantReplyResult {
        val cleanUrl = LinkExtractor.normalizeUrl(url) ?: url.trim()
        val label = if (linkName.isNotBlank()) " ($linkName)" else ""
        val question = "Read and summarize the key takeaways from $cleanUrl$label in 3–5 concise bullet points relevant to this saved note."
        return askInNote(
            apiKey = apiKey,
            reel = reel,
            resources = resources,
            history = emptyList(),
            userQuestion = question,
            explicitUrlsToRead = listOf(cleanUrl)
        )
    }

    suspend fun findRelatedLinks(
        apiKey: String,
        reel: ReelEntity,
        resources: List<ExtractedResource>,
        structured: StructuredContent?
    ): AssistantReplyResult = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Configure your Gemini API key in Settings first." }
        val noteContext = buildBoundedNoteContext(reel, resources)
        val isTech = isTechOrCodingItem(reel, resources, structured)

        if (isTech) {
            val queryPrompt = """
Based on the saved tech/coding note below, generate ONE concise GitHub repository search query (2 to 5 keywords, no quotes or URLs) to find related open-source projects.
Return ONLY raw JSON: {"query": "concise github search query", "search_chips": ["search phrase 1", "search phrase 2"]}

Saved Note:
$noteContext
            """.trimIndent()

            val respJson = executeInteractionPost(
                apiKey = apiKey,
                payloadJson = buildChatInteractionPayload(
                    prompt = queryPrompt,
                    enableUrlContext = false
                )
            )
            val parsed = parseInteractionTextAndUsage(respJson)
            val (ghQuery, fallbackChips) = parseQueryAndChipsFromJson(
                rawText = parsed.first,
                fallbackTopic = reel.title.ifBlank { reel.category }
            )

            when (val ghOutcome = searchGitHubRepositories(ghQuery)) {
                is GitHubSearchOutcome.Success -> {
                    if (ghOutcome.repos.isNotEmpty()) {
                        return@withContext AssistantReplyResult(
                            text = "Found ${ghOutcome.repos.size} related GitHub repositories for \"$ghQuery\":",
                            githubRepos = ghOutcome.repos,
                            tokensUsed = parsed.second
                        )
                    }
                }
                is GitHubSearchOutcome.RateLimited -> {
                    return@withContext AssistantReplyResult(
                        text = "GitHub search rate limit reached — tap a search chip below:",
                        searchChips = fallbackChips,
                        tokensUsed = parsed.second
                    )
                }
                is GitHubSearchOutcome.Failed -> Unit
            }

            return@withContext AssistantReplyResult(
                text = "Here are focused search queries to explore related projects:",
                searchChips = fallbackChips,
                tokensUsed = parsed.second
            )
        }

        // General topics (Recipes, Fashion, Fitness, etc.): 2-3 laser-focused search chips
        val generalPrompt = """
Based on the saved note below, generate 3 laser-focused, specific web search queries (3 to 7 words each) that help the user explore guides, gear, sizing, or variations. NEVER invent URLs.
Return ONLY raw JSON: {"search_chips": ["query 1", "query 2", "query 3"]}

Saved Note:
$noteContext
        """.trimIndent()

        val respJson = executeInteractionPost(
            apiKey = apiKey,
            payloadJson = buildChatInteractionPayload(
                prompt = generalPrompt,
                enableUrlContext = false
            )
        )
        val parsed = parseInteractionTextAndUsage(respJson)
        val (_, chips) = parseQueryAndChipsFromJson(
            rawText = parsed.first,
            fallbackTopic = reel.title.ifBlank { reel.category }
        )
        AssistantReplyResult(
            text = "Tap any search chip to explore verified results in your browser:",
            searchChips = chips,
            tokensUsed = parsed.second
        )
    }

    suspend fun searchGitHubRepositories(query: String): GitHubSearchOutcome = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim().ifBlank { return@withContext GitHubSearchOutcome.Failed("Empty query") }
        val encoded = URLEncoder.encode(cleanQuery, StandardCharsets.UTF_8.name())
        val url = "https://api.github.com/search/repositories?q=$encoded&sort=stars&per_page=4"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Savyor-Android")
            .get()
            .build()

        try {
            githubClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 403 || resp.code == 429) {
                    return@withContext GitHubSearchOutcome.RateLimited("GitHub API rate limit (HTTP ${resp.code})")
                }
                if (!resp.isSuccessful) {
                    return@withContext GitHubSearchOutcome.Failed("GitHub HTTP ${resp.code}")
                }
                GitHubSearchOutcome.Success(parseGitHubSearchJson(body))
            }
        } catch (e: Exception) {
            GitHubSearchOutcome.Failed(e.message ?: "GitHub request failed")
        }
    }

    private fun executeInteractionPost(apiKey: String, payloadJson: String): String {
        val url = "$BASE_URL/v1beta/interactions"
        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey.trim())
            .header("Content-Type", "application/json")
            .header("Api-Revision", GeminiFilesClient.API_REVISION)
            .post(payloadJson.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                if (resp.code == 429) {
                    quotaTracker?.recordRateLimit429()
                }
                val errMsg = runCatching {
                    JsonParser.parseString(body).asJsonObject
                        .getAsJsonObject("error")?.get("message")?.asString
                }.getOrNull() ?: "Request failed (HTTP ${resp.code})"
                throw GeminiApiException(resp.code, errMsg)
            }
            return body
        }
    }

    private fun parseInteractionTextAndUsage(responseJson: String): Pair<String, Long> {
        val interaction = gson.fromJson(responseJson, InteractionResponse::class.java)
            ?: return "" to 0L
        val totalTokens = interaction.usage?.totalTokens ?: 0L
        quotaTracker?.recordSuccess(totalTokens)

        val text = interaction.steps.orEmpty()
            .filter { it.type.equals("model_output", ignoreCase = true) }
            .flatMap { it.content.orEmpty() }
            .filter { block ->
                block.thought != true &&
                    !block.type.equals("thought", ignoreCase = true) &&
                    !block.text.isNullOrBlank()
            }
            .joinToString("") { it.text!! }
            .trim()
        return text to totalTokens
    }

    internal fun parseChatInteractionResponse(
        responseJson: String,
        requestedUrls: List<String> = emptyList()
    ): AssistantReplyResult {
        val interaction = gson.fromJson(responseJson, InteractionResponse::class.java)
            ?: throw Exception("Empty response from Gemini")

        val totalTokens = interaction.usage?.totalTokens ?: 0L
        quotaTracker?.recordSuccess(totalTokens)

        val steps = interaction.steps.orEmpty()

        // 1. Inspect url_context_result steps for unsafe / paywall / login-required / unsupported failures
        val urlChecks = extractUrlContextResults(steps)
        val blockedItem = urlChecks.firstOrNull { it.isBlockedOrUnsafe() }
        if (blockedItem != null) {
            val browserUrl = blockedItem.url.ifBlank { requestedUrls.firstOrNull().orEmpty() }
            return AssistantReplyResult(
                text = PAYWALL_FALLBACK_MESSAGE,
                blockedUrlForBrowser = browserUrl.takeIf { it.isNotBlank() },
                tokensUsed = totalTokens
            )
        }

        // 2. Collect non-thought model_output text + inline url_citation annotations
        val citations = LinkedHashMap<String, VerifiedCitationChip>()
        val replyText = buildString {
            steps.filter { it.type.equals("model_output", ignoreCase = true) }
                .forEach { step ->
                    step.content.orEmpty().forEach { block ->
                        if (block.thought != true &&
                            !block.type.equals("thought", ignoreCase = true) &&
                            !block.text.isNullOrBlank()
                        ) {
                            append(block.text)
                        }
                        block.annotations.orEmpty().forEach { ann ->
                            if (ann.type.equals("url_citation", ignoreCase = true) && !ann.url.isNullOrBlank()) {
                                val normalized = LinkExtractor.normalizeUrl(ann.url) ?: ann.url
                                citations.putIfAbsent(
                                    normalized,
                                    VerifiedCitationChip(
                                        title = ann.title?.trim()?.takeIf { it.isNotBlank() } ?: normalized,
                                        url = normalized
                                    )
                                )
                            }
                        }
                    }
                }
        }.trim()

        // If model explicitly echoed refusal because of login/paywall and we had a requested URL
        val lowerReply = replyText.lowercase()
        if (requestedUrls.isNotEmpty() &&
            replyText.length < 240 &&
            (lowerReply.contains("could not access") ||
                lowerReply.contains("cannot access") ||
                lowerReply.contains("unable to read") ||
                lowerReply.contains("paywall") ||
                lowerReply.contains("login required"))
        ) {
            return AssistantReplyResult(
                text = PAYWALL_FALLBACK_MESSAGE,
                blockedUrlForBrowser = requestedUrls.firstOrNull(),
                tokensUsed = totalTokens
            )
        }

        return AssistantReplyResult(
            text = replyText.ifBlank { "No answer returned for this request." },
            citations = citations.values.toList(),
            tokensUsed = totalTokens
        )
    }

    internal fun extractUrlContextResults(steps: List<InteractionStep>): List<UrlContextCheckItem> {
        val results = mutableListOf<UrlContextCheckItem>()
        steps.filter { it.type.equals("url_context_result", ignoreCase = true) }.forEach { step ->
            if (!step.status.isNullOrBlank() || !step.url.isNullOrBlank()) {
                results.add(UrlContextCheckItem(url = step.url.orEmpty(), status = step.status.orEmpty()))
            }
            parseUrlResultElement(step.result, results)
        }
        return results
    }

    private fun parseUrlResultElement(elem: JsonElement?, out: MutableList<UrlContextCheckItem>) {
        if (elem == null || elem.isJsonNull) return
        when {
            elem.isJsonArray -> elem.asJsonArray.forEach { parseUrlResultElement(it, out) }
            elem.isJsonObject -> {
                val obj = elem.asJsonObject
                val url = obj.get("url")?.asString
                    ?: obj.get("retrieved_url")?.asString
                    ?: ""
                val status = obj.get("status")?.asString
                    ?: obj.get("url_retrieval_status")?.asString
                    ?: ""
                if (url.isNotBlank() || status.isNotBlank()) {
                    out.add(UrlContextCheckItem(url = url, status = status))
                }
                obj.get("urls")?.let { parseUrlResultElement(it, out) }
                obj.get("url_metadata")?.let { parseUrlResultElement(it, out) }
            }
            elem.isJsonPrimitive && elem.asJsonPrimitive.isString -> {
                val s = elem.asString
                if (s.contains("unsafe", ignoreCase = true) || s.contains("error", ignoreCase = true)) {
                    out.add(UrlContextCheckItem(url = "", status = s))
                }
            }
        }
    }

    internal fun parseQueryAndChipsFromJson(
        rawText: String,
        fallbackTopic: String
    ): Pair<String, List<String>> {
        val cleaned = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val firstBrace = cleaned.indexOf('{')
        val lastBrace = cleaned.lastIndexOf('}')
        val jsonSlice = if (firstBrace >= 0 && lastBrace > firstBrace) {
            cleaned.substring(firstBrace, lastBrace + 1)
        } else {
            cleaned
        }

        val obj = runCatching { JsonParser.parseString(jsonSlice).asJsonObject }.getOrNull()
        val query = obj?.get("query")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            .ifBlank { fallbackTopic.take(60).trim() }
        val chips = obj?.getAsJsonArray("search_chips")
            ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString?.trim() }
            ?.filter { it.isNotBlank() }
            ?.take(3)
            .orEmpty()
            .ifEmpty {
                listOf(
                    "$fallbackTopic guide".trim(),
                    "$fallbackTopic alternatives".trim()
                ).filter { it.isNotBlank() }.distinct()
            }
        return query to chips
    }
}
