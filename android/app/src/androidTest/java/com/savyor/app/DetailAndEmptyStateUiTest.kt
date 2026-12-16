package com.savyor.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.Gson
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.FtsQuerySanitizer
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.InNoteAssistantClient
import com.savyor.app.data.remote.KeyMomentWithImage
import com.savyor.app.domain.model.ExtractedResource
import com.savyor.app.ui.screens.detail.InNoteChatViewModel
import com.savyor.app.ui.screens.detail.ReelDetailScreen
import com.savyor.app.ui.screens.detail.ReelDetailViewModel
import com.savyor.app.ui.screens.library.LibraryScreen
import com.savyor.app.ui.screens.library.LibraryViewModel
import com.savyor.app.ui.theme.SavyorAppTheme
import com.savyor.app.ui.theme.SavyorThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class DetailAndEmptyStateUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var app: Application

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        app = context as Application
    }

    private fun writeTempWebp(file: File): File {
        file.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { fos ->
            bmp.compress(Bitmap.CompressFormat.WEBP, 80, fos)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun manualStatusChangeToUnreadPersistsAndDoesNotRevert() {
        val db = SavyorDatabase.getInstance(context)
        val sc = "V3_STATUS_GUARD"
        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = sc,
                    originalUrl = "https://www.instagram.com/reel/$sc/",
                    cleanUrl = "https://www.instagram.com/reel/$sc/",
                    title = "Status Guard Test Note",
                    category = "Tech & Code",
                    summary = "Checking UNREAD manual status persistence.",
                    status = "UNREAD",
                    processingState = "COMPLETED"
                )
            )
        }

        val vm = ReelDetailViewModel(app, sc)
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.DARK) {
                ReelDetailScreen(viewModel = vm, onNavigateBack = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithText("Reviewed").fetchSemanticsNodes().isNotEmpty()
        }

        // Manually change status back from Reviewed -> Unread
        composeRule.onNodeWithText("Reviewed").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unread").performClick()

        composeRule.waitUntil(timeoutMillis = 4_000) {
            runBlocking { db.reelDao().getReelByShortcode(sc)?.status == "UNREAD" }
        }

        // Wait a beat and verify it stayed Unread and never reverted to Reviewed
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unread").assertIsDisplayed()
        assertEquals("UNREAD", runBlocking { db.reelDao().getReelByShortcode(sc)?.status })

        runBlocking { db.reelDao().deleteByShortcode(sc) }
    }

    @Test
    fun emptyCategoryShowsTopicEmptyStateWithoutClearSearch() {
        val db = SavyorDatabase.getInstance(context)
        val sc = "V3_EMPTY_CAT_SEED"
        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = sc,
                    originalUrl = "https://www.instagram.com/reel/$sc/",
                    cleanUrl = "https://www.instagram.com/reel/$sc/",
                    title = "Seeded Tech Item",
                    category = "Tech & Code",
                    status = "REVIEWED",
                    processingState = "COMPLETED"
                )
            )
        }

        val vm = LibraryViewModel(app)
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.LIGHT) {
                LibraryScreen(
                    viewModel = vm,
                    onNavigateToDetail = {},
                    onNavigateToSettings = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithText("Health & Fitness").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Health & Fitness").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Nothing in Health & Fitness yet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Nothing in Health & Fitness yet").assertIsDisplayed()
        val subtitleNodes = composeRule.onAllNodesWithText("Share a Reel or video to save it here")
        val displayedCount = (0 until subtitleNodes.fetchSemanticsNodes().size).count { idx ->
            subtitleNodes[idx].isDisplayed()
        }
        assertEquals("Exactly 1 visible empty-topic subtitle expected", 1, displayedCount)
        composeRule.onAllNodesWithText("Clear search").assertCountEquals(0)
        composeRule.onAllNodesWithText("Clear filters").assertCountEquals(0)

        runBlocking { db.reelDao().deleteByShortcode(sc) }
    }

    @Test
    fun visualMomentsExcludesCoverThumbnail() {
        val db = SavyorDatabase.getInstance(context)
        val sc = "V3_NO_COVER_MOMENTS"
        val snapDir = File(context.filesDir, "snapshots/$sc")
        val thumbFile = writeTempWebp(File(snapDir, "thumb.webp"))
        val moment1 = writeTempWebp(File(snapDir, "moment_0_6s.webp"))

        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = sc,
                    originalUrl = "https://www.instagram.com/reel/$sc/",
                    cleanUrl = "https://www.instagram.com/reel/$sc/",
                    title = "Visual Moments Cover Check",
                    category = "Design & UI",
                    summary = "Ensure Cover tile does not appear in Visual moments.",
                    thumbnailPath = thumbFile.absolutePath,
                    keyMoments = Gson().toJson(
                        listOf(KeyMomentWithImage(6, "Color palette grid", moment1.absolutePath))
                    ),
                    status = "REVIEWED",
                    processingState = "COMPLETED"
                )
            )
        }

        val vm = ReelDetailViewModel(app, sc)
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.DARK) {
                ReelDetailScreen(viewModel = vm, onNavigateBack = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithText("Visual moments (1)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Visual moments (1)").assertIsDisplayed()
        composeRule.onAllNodesWithText("Cover").assertCountEquals(0)
        composeRule.onNodeWithText("0:06").assertIsDisplayed()

        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            snapDir.deleteRecursively()
        }
    }

    @Test
    fun inNoteAssistantAppendsReplyToMyNoteAndIndexesInFts4() {
        val db = SavyorDatabase.getInstance(context)
        val sc = "V3_CHAT_TO_NOTE"
        val settings = EncryptedSettingsManager(context)
        settings.geminiApiKey = "test-key-v3"

        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = sc,
                    originalUrl = "https://www.instagram.com/reel/$sc/",
                    cleanUrl = "https://www.instagram.com/reel/$sc/",
                    title = "SQLite Vector Note",
                    category = "Tech & Code",
                    summary = "Embeds vectors locally.",
                    extractedResources = Gson().toJson(
                        listOf(ExtractedResource("sqlite-vec", "https://github.com/asg017/sqlite-vec", "Vector search"))
                    ),
                    status = "REVIEWED",
                    processingState = "COMPLETED"
                )
            )
        }

        val mockAssistant = InNoteAssistantClient(
            client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
                val body = """
                    {
                      "id": "chat_ui_1",
                      "status": "completed",
                      "usage": {"total_tokens": 220},
                      "steps": [
                        {
                          "type": "model_output",
                          "content": [{"type": "text", "text": "QuantumPineconeBridge helps run offline vector similarity cleanly."}]
                        }
                      ]
                    }
                """.trimIndent()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body.toResponseBody("application/json".toMediaType())).build()
            }).build(),
            quotaTracker = QuotaTracker(QuotaTracker.InMemoryKeyValueStore())
        )
        val chatVm = InNoteChatViewModel(
            application = app,
            shortcode = sc,
            assistantClient = mockAssistant,
            quotaTracker = QuotaTracker(QuotaTracker.InMemoryKeyValueStore()),
            settings = settings,
            minSendIntervalMs = 0L
        )
        val detailVm = ReelDetailViewModel(app, sc)

        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.DARK) {
                ReelDetailScreen(
                    viewModel = detailVm,
                    onNavigateBack = {},
                    injectedChatViewModel = chatVm
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithTag("ask_assistant_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("ask_assistant_button").performClick()

        composeRule.waitUntil(timeoutMillis = 4_000) {
            composeRule.onAllNodesWithText("Explain simply").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Summarize links").assertIsDisplayed()
        composeRule.onNodeWithText("Find related links").assertIsDisplayed()

        composeRule.onNodeWithText("Explain simply").performClick()

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithTag("add_to_my_note_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("add_to_my_note_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                db.reelDao().getReelByShortcode(sc)?.userNote?.contains("QuantumPineconeBridge") == true
            }
        }

        // Verify appended text is immediately searchable via FTS4
        val ftsMatches = runBlocking {
            val q = FtsQuerySanitizer.sanitizeForFts5("QuantumPineconeBridge")!!
            db.reelDao().searchReelsFts(q).first()
        }
        assertTrue(ftsMatches.any { it.shortcode == sc })

        runBlocking { db.reelDao().deleteByShortcode(sc) }
    }

    @Test
    fun youtubeItemRendersTimestampJumpChipsAndYouTubeIcon() {
        val db = SavyorDatabase.getInstance(context)
        val sc = "yt_9hE5-98ZeCg"
        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = sc,
                    originalUrl = "https://youtu.be/9hE5-98ZeCg?t=45",
                    cleanUrl = "https://www.youtube.com/watch?v=9hE5-98ZeCg",
                    sourcePlatform = "YOUTUBE_VIDEO",
                    durationSeconds = 900,
                    creator = "Google Developers",
                    creatorUsername = "googledevs",
                    title = "Agentic Video Understanding",
                    category = "Tech & Code",
                    summary = "How Gemini analyzes 3-hour videos with 88% fewer tokens.",
                    keyMoments = Gson().toJson(
                        listOf(
                            KeyMomentWithImage(75, "Timeline search demo", ""),
                            KeyMomentWithImage(252, "Benchmark results", "")
                        )
                    ),
                    status = "REVIEWED",
                    processingState = "COMPLETED"
                )
            )
        }

        val vm = ReelDetailViewModel(app, sc)
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.DARK) {
                ReelDetailScreen(viewModel = vm, onNavigateBack = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithTag("youtube_timestamp_chips").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Open in YouTube").assertIsDisplayed()
        composeRule.onNodeWithText("01:15 · Timeline search demo").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithText("04:12 · Benchmark results").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("04:12 · Benchmark results").assertIsDisplayed()

        runBlocking { db.reelDao().deleteByShortcode(sc) }
    }

    @Test
    fun filterSheetDisplaysPlatformChipsAndManageCategoriesWithoutClipping() {
        val db = SavyorDatabase.getInstance(context)
        val scYt = "yt_FILTER_UI"
        val scIg = "IG_FILTER_UI"
        runBlocking {
            db.reelDao().deleteByShortcode(scYt)
            db.reelDao().deleteByShortcode(scIg)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = scYt,
                    originalUrl = "https://www.youtube.com/watch?v=FILTER1",
                    cleanUrl = "https://www.youtube.com/watch?v=FILTER1",
                    sourcePlatform = "YOUTUBE_VIDEO",
                    title = "YouTube Filter Item",
                    category = "Tech & Code",
                    status = "REVIEWED",
                    processingState = "COMPLETED"
                )
            )
            db.reelDao().insert(
                ReelEntity(
                    shortcode = scIg,
                    originalUrl = "https://www.instagram.com/reel/$scIg/",
                    cleanUrl = "https://www.instagram.com/reel/$scIg/",
                    sourcePlatform = "INSTAGRAM",
                    title = "Instagram Filter Item",
                    category = "Tech & Code",
                    status = "REVIEWED",
                    processingState = "COMPLETED"
                )
            )
        }

        val vm = LibraryViewModel(app)
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.DARK) {
                LibraryScreen(
                    viewModel = vm,
                    onNavigateToDetail = {},
                    onNavigateToSettings = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithContentDescription("Filter & Sort").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Filter & Sort").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Saved from").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Saved from").assertIsDisplayed()
        composeRule.onNodeWithText("TikTok").assertIsDisplayed()
        composeRule.onNodeWithText("YouTube").performClick()
        composeRule.onNodeWithText("Manage Categories").performScrollTo().assertIsDisplayed()

        composeRule.waitUntil(timeoutMillis = 4_000) {
            composeRule.onAllNodesWithText("Instagram Filter Item").fetchSemanticsNodes().isEmpty()
        }
        assertTrue(composeRule.onAllNodesWithText("YouTube Filter Item").fetchSemanticsNodes().isNotEmpty())
        // Dismiss sheet and verify filtered YouTube card is cleanly displayed
        composeRule.runOnUiThread { }
        androidx.test.espresso.Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 4_000) {
            composeRule.onAllNodesWithText("Filter & Sort").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onAllNodesWithText("YouTube Filter Item").onFirst().assertIsDisplayed()

        runBlocking {
            db.reelDao().deleteByShortcode(scYt)
            db.reelDao().deleteByShortcode(scIg)
        }
    }

    @Test
    fun askSheetOpensFullWithVisibleComposerAndCleanMarkdown() {
        val db = SavyorDatabase.getInstance(context)
        val sc = "V3_ASK_UI_MD"
        val settings = EncryptedSettingsManager(context)
        settings.geminiApiKey = "test-key-v3"

        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = sc,
                    originalUrl = "https://www.instagram.com/reel/$sc/",
                    cleanUrl = "https://www.instagram.com/reel/$sc/",
                    title = "Markdown Sheet Check",
                    category = "Tech & Code",
                    summary = "Checks sheet composer and markdown formatting.",
                    status = "REVIEWED",
                    processingState = "COMPLETED"
                )
            )
        }

        val mockAssistant = InNoteAssistantClient(
            client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
                val body = """
                    {
                      "id": "chat_md_1",
                      "status": "completed",
                      "usage": {"total_tokens": 110},
                      "steps": [
                        {
                          "type": "model_output",
                          "content": [{"type": "text", "text": "**Core Idea:**\n- **Step One:** Keep clean UI."}]
                        }
                      ]
                    }
                """.trimIndent()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body.toResponseBody("application/json".toMediaType())).build()
            }).build(),
            quotaTracker = QuotaTracker(QuotaTracker.InMemoryKeyValueStore())
        )
        val chatVm = InNoteChatViewModel(
            application = app,
            shortcode = sc,
            assistantClient = mockAssistant,
            quotaTracker = QuotaTracker(QuotaTracker.InMemoryKeyValueStore()),
            settings = settings,
            minSendIntervalMs = 0L
        )
        val detailVm = ReelDetailViewModel(app, sc)

        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.DARK) {
                ReelDetailScreen(
                    viewModel = detailVm,
                    onNavigateBack = {},
                    injectedChatViewModel = chatVm
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithTag("ask_assistant_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("ask_assistant_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("chat_input_field").fetchSemanticsNodes().isNotEmpty()
        }
        // Input bar and send button must be immediately visible when sheet opens
        composeRule.onNodeWithTag("chat_input_field").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_send_button").assertIsDisplayed()

        // Focus composer (opens IME on emulator) and verify input & send stay unclipped above IME
        composeRule.onNodeWithTag("chat_input_field").performClick()
        composeRule.onNodeWithTag("chat_input_field").performTextInput("follow up")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_input_field").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_send_button").assertIsDisplayed()

        composeRule.onNodeWithText("Explain simply").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Core Idea:", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // Raw markdown asterisks must NOT be shown
        composeRule.onAllNodesWithText("**", substring = true).assertCountEquals(0)

        runBlocking { db.reelDao().deleteByShortcode(sc) }
    }
}
