package com.savyor.app

import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.remote.GeminiFilesClient
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class QuotaTrackerTest {

    @Test
    fun testTokenAndRequestTrackingAndRemainingPercentMath() {
        var nowMs = ZonedDateTime.of(2026, 11, 26, 10, 0, 0, 0, ZoneId.of("America/Los_Angeles"))
            .toInstant().toEpochMilli()
        val tracker = QuotaTracker(QuotaTracker.InMemoryKeyValueStore()) { nowMs }

        val initial = tracker.getSnapshot()
        assertEquals(100, initial.remainingPercent)
        assertEquals(0, initial.requestsUsed)

        // Consume 500,000 tokens (50% of 1M token budget) in 1 request
        val afterHalf = tracker.recordSuccess(500_000L)
        assertEquals(1, afterHalf.requestsUsed)
        assertEquals(500_000L, afterHalf.tokensUsed)
        assertEquals(50, afterHalf.remainingPercent)

        // Consume another 250,000 tokens -> 25% remaining
        val afterThreeQuarters = tracker.recordSuccess(250_000L)
        assertEquals(25, afterThreeQuarters.remainingPercent)
    }

    @Test
    fun testMidnightPacificTimeResetBoundary() {
        val ptZone = ZoneId.of("America/Los_Angeles")
        var nowMs = ZonedDateTime.of(2026, 11, 26, 23, 59, 50, 0, ptZone)
            .toInstant().toEpochMilli()
        val tracker = QuotaTracker(QuotaTracker.InMemoryKeyValueStore()) { nowMs }

        tracker.recordSuccess(600_000L)
        assertEquals(40, tracker.getSnapshot().remainingPercent)

        // Advance 20 seconds across midnight Pacific Time
        nowMs += 20_000L
        val afterMidnight = tracker.getSnapshot()
        assertEquals(100, afterMidnight.remainingPercent)
        assertEquals(0, afterMidnight.requestsUsed)
        assertEquals(0L, afterMidnight.tokensUsed)
        assertFalse(afterMidnight.hit429)
    }

    @Test
    fun testHttp429ImmediatelyDropsQuotaToZero() = runBlocking {
        val tracker = QuotaTracker(QuotaTracker.InMemoryKeyValueStore())
        tracker.recordSuccess(50_000L)
        assertTrue(tracker.getSnapshot().remainingPercent > 90)

        val interceptor = Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too Many Requests")
                .body("""{"error": {"message": "Quota exhausted"}}""".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val client = GeminiFilesClient(
            client = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            quotaTracker = tracker
        )
        client.testConnection("fake-key", modelMode = "gemini-3.8-flash")

        val snap = tracker.getSnapshot()
        assertTrue(snap.hit429)
        assertEquals(0, snap.remainingPercent)
    }

    @Test
    fun testFormattedLocalResetTimeMatchesZoneConversion() {
        val instantMs = ZonedDateTime.of(2026, 11, 26, 10, 0, 0, 0, ZoneId.of("America/Los_Angeles"))
            .toInstant().toEpochMilli()
        val istFormatted = QuotaTracker.formattedLocalResetTime(
            epochMillis = instantMs,
            localZone = ZoneId.of("Asia/Kolkata")
        )
        // Standard time PT (UTC-8) midnight -> UTC 08:00 -> IST (UTC+5:30) 1:30 PM / 1:30 pm
        assertEquals("1:30 pm", istFormatted.lowercase())
    }
}
