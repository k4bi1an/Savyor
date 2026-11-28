package com.savyor.app

import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.ChatRole
import com.savyor.app.data.remote.GitHubSearchOutcome
import com.savyor.app.data.remote.InNoteAssistantClient
import com.savyor.app.data.remote.InNoteChatMessage
import com.savyor.app.domain.model.ExtractedResource
import com.savyor.app.domain.model.StructuredContent
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class InNoteChatGuardrailsTest {

    private fun sampleReel(longTranscript: String = "Short transcript"): ReelEntity {
        return ReelEntity(
            shortcode = "CHAT_TEST_1",
            originalUrl = "https://www.instagram.com/reel/CHAT_TEST_1/",
            cleanUrl = "https://www.instagram.com/reel/CHAT_TEST_1/",
            creator = "dev_guru",
            creatorUsername = "dev_guru",
            title = "Local RAG with SQLite Vec",
            summary = "Run fast vector search locally inside SQLite.",
            category = "Tech & Code",
            transcript = longTranscript,
            userNote = "Remember to pin sqlite-vec v0.1.6",
            status = "REVIEWED",
            processingState = "COMPLETED"
        )
    }

    @Test
    fun `note context is strictly capped at 3000 chars`() {
        val giantTranscript = "word ".repeat(3000) // ~15,000 chars
        val reel = sampleReel(longTranscript = giantTranscript)
        val resources = listOf(
            ExtractedResource("asg017/sqlite-vec", "https://github.com/asg017/sqlite-vec", "Vector search SQLite extension", "REPO")
        )
        val context = InNoteAssistantClient.buildBoundedNoteContext(reel, resources)
        assertTrue("Context length ${context.length} must be <= 3000", context.length <= 3000)
        assertTrue(context.contains("Local RAG with SQLite Vec"))
    }

    @Test
    fun `rolling chat history is capped at 4 turns or 8 messages`() {
        val tenMessages = (1..10).map { i ->
            InNoteChatMessage(
                id = "m$i",
                role = if (i % 2 == 1) ChatRole.USER else ChatRole.ASSISTANT,
                text = "Message $i"
            )
        }
        val trimmed = InNoteAssistantClient.trimHistoryToLastFourTurns(tenMessages)
        assertEquals(8, trimmed.size)
        assertEquals("m3", trimmed.first().id)
        assertEquals("m10", trimmed.last().id)
    }

    @Test
    fun `chat payload uses flash lite 2048 tokens and url_context tool without thinkingBudget`() {
        val client = InNoteAssistantClient()
        val payload = client.buildChatInteractionPayload(
            prompt = "Summarize https://github.com/asg017/sqlite-vec",
            enableUrlContext = true
        )
        assertTrue(payload.contains("\"model\":\"gemini-3.5-flash-lite\""))
        assertTrue(payload.contains("\"max_output_tokens\":2048"))
        assertTrue(payload.contains("\"type\":\"url_context\""))
        assertFalse(payload.contains("thinkingBudget"))
        assertFalse(payload.contains("minimal"))
    }

    @Test
    fun `parses url_citation chips and skips thought parts`() {
        val quota = QuotaTracker(QuotaTracker.InMemoryKeyValueStore())
        val client = InNoteAssistantClient(quotaTracker = quota)
        val json = """
            {
              "id": "chat_1",
              "status": "completed",
              "usage": {"total_tokens": 640},
              "steps": [
                {
                  "type": "thought",
                  "content": [{"type": "text", "thought": true, "text": "Internal reasoning should never be shown"}]
                },
                {
                  "type": "url_context_result",
                  "result": [{"url": "https://github.com/asg017/sqlite-vec", "status": "URL_RETRIEVAL_STATUS_SUCCESS"}]
                },
                {
                  "type": "model_output",
                  "content": [
                    {"type": "text", "thought": true, "text": "Hidden thought text"},
                    {
                      "type": "text",
                      "text": "sqlite-vec is a dependency-free C extension for vector search.",
                      "annotations": [
                        {
                          "type": "url_citation",
                          "title": "asg017/sqlite-vec",
                          "url": "https://github.com/asg017/sqlite-vec",
                          "start_index": 0,
                          "end_index": 61
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = client.parseChatInteractionResponse(json, listOf("https://github.com/asg017/sqlite-vec"))
        assertFalse(result.text.contains("Internal reasoning"))
        assertFalse(result.text.contains("Hidden thought"))
        assertTrue(result.text.contains("sqlite-vec is a dependency-free"))
        assertEquals(1, result.citations.size)
        assertEquals("https://github.com/asg017/sqlite-vec", result.citations.first().url)
        assertNull(result.blockedUrlForBrowser)
        assertEquals(640L, quota.getSnapshot().tokensUsed)
    }

    @Test
    fun `unsafe or paywalled url_context_result triggers honest fallback with browser url`() {
        val client = InNoteAssistantClient()
        val json = """
            {
              "id": "chat_paywall",
              "status": "completed",
              "steps": [
                {
                  "type": "url_context_result",
                  "result": [{"url": "https://medium.com/paywalled-article", "status": "unsafe"}]
                },
                {
                  "type": "model_output",
                  "content": [{"type": "text", "text": "I could not read that page."}]
                }
              ]
            }
        """.trimIndent()

        val result = client.parseChatInteractionResponse(json, listOf("https://medium.com/paywalled-article"))
        assertEquals(InNoteAssistantClient.PAYWALL_FALLBACK_MESSAGE, result.text)
        assertEquals("https://medium.com/paywalled-article", result.blockedUrlForBrowser)
    }

    @Test
    fun `github search api parsing and 403 rate limit graceful fallback to search chips`() = runBlocking {
        val ghSuccessJson = """
            {
              "total_count": 2,
              "items": [
                {
                  "full_name": "asg017/sqlite-vec",
                  "html_url": "https://github.com/asg017/sqlite-vec",
                  "description": "A vector search SQLite extension that runs anywhere",
                  "stargazers_count": 4820,
                  "language": "C"
                },
                {
                  "full_name": "pgvector/pgvector",
                  "html_url": "https://github.com/pgvector/pgvector",
                  "description": "Open-source vector similarity search for Postgres",
                  "stargazers_count": 13500,
                  "language": "C"
                }
              ]
            }
        """.trimIndent()

        val repos = InNoteAssistantClient.parseGitHubSearchJson(ghSuccessJson)
        assertEquals(2, repos.size)
        assertEquals("asg017/sqlite-vec", repos[0].fullName)
        assertEquals(4820, repos[0].stargazersCount)

        // Simulate Gemini query generation + GitHub 403 rate limit
        val geminiMockClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val req = chain.request()
            val respBody = """
                {
                  "id": "q1",
                  "status": "completed",
                  "usage": {"total_tokens": 120},
                  "steps": [
                    {
                      "type": "model_output",
                      "content": [{"type": "text", "text": "{\"query\": \"sqlite vector search\", \"search_chips\": [\"sqlite-vec android setup\", \"local vector database comparison\"]}"}]
                    }
                  ]
                }
            """.trimIndent()
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(respBody.toResponseBody("application/json".toMediaType())).build()
        }).build()

        val gh403Client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(403).message("Forbidden")
                .body("""{"message":"API rate limit exceeded"}""".toResponseBody("application/json".toMediaType())).build()
        }).build()

        val quota = QuotaTracker(QuotaTracker.InMemoryKeyValueStore())
        val assistant = InNoteAssistantClient(
            client = geminiMockClient,
            githubClient = gh403Client,
            quotaTracker = quota
        )

        val ghOutcome = assistant.searchGitHubRepositories("sqlite vector search")
        assertTrue(ghOutcome is GitHubSearchOutcome.RateLimited)

        val related = assistant.findRelatedLinks(
            apiKey = "test-key",
            reel = sampleReel(),
            resources = emptyList(),
            structured = StructuredContent(noteType = "code", commands = listOf("pip install sqlite-vec"))
        )
        assertTrue(related.githubRepos.isEmpty())
        assertEquals(2, related.searchChips.size)
        assertEquals("sqlite-vec android setup", related.searchChips[0])
        assertEquals(120L, quota.getSnapshot().tokensUsed)
    }

    @Test
    fun `quota tracker detects less than 10 percent remaining quota`() {
        val quota = QuotaTracker(QuotaTracker.InMemoryKeyValueStore())
        // Consume 92% of daily token budget (920,000 / 1,000,000) -> 8% remaining (< 10%)
        val snap = quota.recordSuccess(920_000L)
        assertEquals(8, snap.remainingPercent)
        assertTrue(snap.remainingPercent < 10)
    }
}
