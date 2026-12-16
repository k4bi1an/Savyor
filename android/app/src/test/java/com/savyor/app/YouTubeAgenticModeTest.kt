package com.savyor.app

import com.google.gson.Gson
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.remote.GeminiFilesClient
import com.savyor.app.data.remote.GeminiStageException
import com.savyor.app.data.remote.InMemoryInteractionCheckpointStore
import com.savyor.app.data.remote.SourcePlatform
import com.savyor.app.data.remote.YouTubeMetadataClient
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class YouTubeAgenticModeTest {

    private val validAnalysisJson = """
        {
          "title": "PostgreSQL Indexing Deep Dive",
          "category": "Tech & Code",
          "tags": ["postgres", "sql"],
          "summary": "Explains B-tree vs GIN indexes for large tables.",
          "use_when": "Optimizing slow Postgres queries",
          "visual_memory": "Terminal slide deck",
          "source_language": "English",
          "transcript": "[0:00] Today we benchmark B-tree vs GIN indexes.",
          "key_takeaways": ["Use GIN for JSONB containment queries"],
          "caveats": [],
          "key_moments": [
            {"timestamp_sec": 75, "label": "B-tree vs GIN benchmark"}
          ],
          "extracted_resources": [],
          "structured_content": {"note_type": "tutorial"}
        }
    """.trimIndent()

    @Test
    fun `short videos and youtube shorts use static low resolution mode`() {
        assertFalse(GeminiFilesClient.shouldUseAgenticYouTubeMode(SourcePlatform.YOUTUBE_SHORT, 45))
        assertFalse(GeminiFilesClient.shouldUseAgenticYouTubeMode(SourcePlatform.YOUTUBE_SHORT, 180))
        assertFalse(GeminiFilesClient.shouldUseAgenticYouTubeMode(SourcePlatform.YOUTUBE_VIDEO, 299))
        assertFalse(GeminiFilesClient.shouldUseAgenticYouTubeMode(SourcePlatform.YOUTUBE_VIDEO, null))

        val client = GeminiFilesClient()
        val staticPayload = client.buildYouTubeInteractionPayload(
            modelId = "gemini-3.5-flash-lite",
            videoId = "dQw4w9WgXcQ",
            prompt = "Summarize",
            isAgentic = false
        )
        assertTrue(staticPayload.contains("\"uri\":\"https://www.youtube.com/watch?v=dQw4w9WgXcQ\""))
        assertTrue(staticPayload.contains("\"resolution\":\"low\""))
        assertFalse(staticPayload.contains("\"processing\":\"agentic\""))
        assertFalse(staticPayload.contains("\"background\":true"))
    }

    @Test
    fun `long youtube videos at least 5 min use agentic processing and background execution`() {
        assertTrue(GeminiFilesClient.shouldUseAgenticYouTubeMode(SourcePlatform.YOUTUBE_VIDEO, 300))
        assertTrue(GeminiFilesClient.shouldUseAgenticYouTubeMode(SourcePlatform.YOUTUBE_VIDEO, 5400))

        val client = GeminiFilesClient()
        val agenticPayload = client.buildYouTubeInteractionPayload(
            modelId = "gemini-3.5-flash-lite",
            videoId = "9hE5-98ZeCg",
            prompt = "Summarize long talk",
            isAgentic = true
        )
        assertTrue(agenticPayload.contains("\"uri\":\"https://www.youtube.com/watch?v=9hE5-98ZeCg\""))
        assertTrue(agenticPayload.contains("\"processing\":\"agentic\""))
        assertTrue(agenticPayload.contains("\"background\":true"))
    }

    @Test
    fun `background agentic polling handles in_progress to completed and transient network drop`() = runBlocking {
        val escapedJson = Gson().toJson(validAnalysisJson)
        var getCalls = 0
        val store = InMemoryInteractionCheckpointStore()
        val quota = QuotaTracker(QuotaTracker.InMemoryKeyValueStore())

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            if (req.method == "POST" && url.endsWith("/v1beta/interactions")) {
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"id":"int_yt_123","status":"in_progress"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            } else if (req.method == "GET" && url.endsWith("/v1beta/interactions/int_yt_123")) {
                getCalls++
                when (getCalls) {
                    1 -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":"int_yt_123","status":"in_progress"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    2 -> throw IOException("Simulated Wi-Fi to 5G handoff drop")
                    else -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(
                            """
                            {
                              "id":"int_yt_123",
                              "status":"completed",
                              "usage":{"total_tokens":4250},
                              "steps":[
                                {"type":"thought","content":[{"type":"text","thought":true,"text":"{broken thought"}]},
                                {"type":"model_output","content":[{"type":"text","text":$escapedJson}]}
                              ]
                            }
                            """.trimIndent().toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
            } else {
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                    .body("{}".toResponseBody("application/json".toMediaType())).build()
            }
        }

        val client = GeminiFilesClient(
            client = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            quotaTracker = quota,
            pollIntervalMs = 1L,
            maxPollDurationMs = 5_000L,
            delayFn = {}
        )

        val result = client.analyzeYouTubeVideo(
            apiKey = "test-key",
            videoId = "9hE5-98ZeCg",
            platform = SourcePlatform.YOUTUBE_VIDEO,
            durationSec = 1200,
            prompt = "Analyze",
            storageKey = "yt_9hE5-98ZeCg",
            checkpointStore = store
        )

        assertEquals(3, getCalls)
        assertEquals("PostgreSQL Indexing Deep Dive", result.title)
        assertNull("Checkpoint must clear after completion", store.getInteractionId("yt_9hE5-98ZeCg"))
        assertEquals(4250L, quota.getSnapshot().tokensUsed)
    }

    @Test
    fun `polling timeout keeps checkpoint and surfaces clean error`() = runBlocking {
        val store = InMemoryInteractionCheckpointStore()
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            Response.Builder()
                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"id":"int_timeout_1","status":"in_progress"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }

        val client = GeminiFilesClient(
            client = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            pollIntervalMs = 1L,
            maxPollDurationMs = -1L,
            delayFn = {}
        )

        var caught: GeminiStageException? = null
        try {
            client.analyzeYouTubeVideo(
                apiKey = "test-key",
                videoId = "abc12345",
                platform = SourcePlatform.YOUTUBE_VIDEO,
                durationSec = 900,
                prompt = "Analyze",
                storageKey = "yt_abc12345",
                checkpointStore = store
            )
        } catch (e: GeminiStageException) {
            caught = e
        }

        assertNotNull(caught)
        assertTrue(caught!!.message!!.contains("timed out", ignoreCase = true))
        assertEquals("int_timeout_1", store.getInteractionId("yt_abc12345"))
    }

    @Test
    fun `private unlisted and quota errors map to clear human messages`() {
        assertEquals(
            "Only public YouTube videos can be analyzed",
            GeminiFilesClient.mapYouTubeErrorMessage(403, "Video is private or unavailable")
        )
        assertEquals(
            "Only public YouTube videos can be analyzed",
            GeminiFilesClient.mapYouTubeErrorMessage(400, "PERMISSION_DENIED: age restricted content")
        )
        assertEquals(
            "Daily YouTube or AI quota reached — try again later",
            GeminiFilesClient.mapYouTubeErrorMessage(429, "RESOURCE_EXHAUSTED: 8 hour YouTube preview limit")
        )
    }

    @Test
    fun `youtube duration parser handles lengthSeconds and iso8601`() {
        val html1 = """<html><script>var yt = {"lengthSeconds":"942"};</script></html>"""
        assertEquals(942, YouTubeMetadataClient.parseDurationSecondsFromHtml(html1))

        val html2 = """<meta itemprop="duration" content="PT1H12M5S" />"""
        assertEquals(4325, YouTubeMetadataClient.parseDurationSecondsFromHtml(html2))

        val htmlDesc = """{"shortDescription":"Printer used: Bambu Lab X1 Carbon\nLaser: xTool X1"}"""
        assertEquals(
            "Printer used: Bambu Lab X1 Carbon\nLaser: xTool X1",
            YouTubeMetadataClient.parseShortDescriptionFromHtml(htmlDesc)
        )
    }

    @Test
    fun `youtube interaction failure falls back seamlessly to generateContent`() = runBlocking {
        val escapedJson = Gson().toJson(validAnalysisJson)
        var interactionsCalled = 0
        var generateContentCalled = 0

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            when {
                req.method == "POST" && url.endsWith("/v1beta/interactions") -> {
                    interactionsCalled++
                    Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":"int_fail_1","status":"failed"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
                req.method == "POST" && url.contains(":generateContent") -> {
                    generateContentCalled++
                    val payloadBody = """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [{"text": $escapedJson}]
                              },
                              "finishReason": "STOP"
                            }
                          ],
                          "usageMetadata": {"totalTokenCount": 510}
                        }
                    """.trimIndent()
                    Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(payloadBody.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                else -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                    .body("{}".toResponseBody("application/json".toMediaType())).build()
            }
        }

        val client = GeminiFilesClient(
            client = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            pollIntervalMs = 1L,
            delayFn = {}
        )

        val result = client.analyzeYouTubeVideo(
            apiKey = "test-key",
            videoId = "dQw4w9WgXcQ",
            platform = SourcePlatform.YOUTUBE_SHORT,
            durationSec = 40,
            prompt = "Analyze short",
            storageKey = "yt_dQw4w9WgXcQ"
        )

        assertEquals(1, interactionsCalled)
        assertEquals(1, generateContentCalled)
        assertEquals("PostgreSQL Indexing Deep Dive", result.title)
    }
}
