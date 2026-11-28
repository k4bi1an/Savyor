package com.savyor.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.ui.screens.detail.ReelDetailScreen
import com.savyor.app.ui.screens.detail.ReelDetailViewModel
import com.savyor.app.ui.screens.library.LibraryScreen
import com.savyor.app.ui.screens.library.LibraryViewModel
import com.savyor.app.ui.screens.onboarding.OnboardingScreen
import com.savyor.app.ui.screens.settings.SettingsScreen
import com.savyor.app.ui.screens.settings.SettingsViewModel
import com.savyor.app.ui.theme.SavyorAppTheme
import com.savyor.app.ui.theme.SavyorThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class V2UiSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var app: Application

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        app = context as Application
    }

    @Test
    fun testShowUseWhenCuesDefaultsToFalse() {
        val settings = EncryptedSettingsManager(context)
        settings.clear()
        assertFalse("showUseWhenCues must default to false", settings.showUseWhenCues)
        assertFalse("hasCompletedOnboarding must default to false", settings.hasCompletedOnboarding)
    }

    @Test
    fun testOnboardingFourStepProgression() {
        var finished = false
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.DARK) {
                OnboardingScreen(onFinished = { finished = true })
            }
        }

        // Step 1: Hook + Authentic scaled-down example note preview
        composeRule.onNodeWithText("Save Reels as notes.").assertIsDisplayed()
        composeRule.onNodeWithText("Crispy Garlic Chili Oil").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()

        // Step 2: Save & organize + Back button test
        composeRule.onNodeWithText("Flick, file, forget.").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("Save Reels as notes.").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Next").performClick()

        // Step 3: API key setup + 4-step beginner guide
        composeRule.onNodeWithText("Connect your free AI key.").assertIsDisplayed()
        composeRule.onNodeWithText("Test Connection").assertIsDisplayed()
        composeRule.onNodeWithText("Skip for now").performClick()

        // Step 4: Links & search
        composeRule.onNodeWithText("Find anything in 1 second.").assertIsDisplayed()
        composeRule.onNodeWithText("Get started").assertIsDisplayed()
        assertFalse(finished)
    }

    @Test
    fun testLibraryFramelessCardsProcessingRingAndAtUserSearch() {
        val db = SavyorDatabase.getInstance(context)
        val scDone = "SMOKE_DONE_1"
        val scProc = "SMOKE_PROC_2"
        runBlocking {
            db.reelDao().deleteByShortcode(scDone)
            db.reelDao().deleteByShortcode(scProc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = scDone,
                    originalUrl = "https://www.instagram.com/reel/$scDone/",
                    cleanUrl = "https://www.instagram.com/reel/$scDone/",
                    creator = "Uniqlo Stylist",
                    creatorUsername = "menswear_daily",
                    title = "Expensive Uniqlo Outfits",
                    category = "Design & UI",
                    summary = "Boxy tees with pleated trousers.",
                    status = "UNREAD",
                    processingState = "COMPLETED"
                )
            )
            db.reelDao().insert(
                ReelEntity(
                    shortcode = scProc,
                    originalUrl = "https://www.instagram.com/reel/$scProc/",
                    cleanUrl = "https://www.instagram.com/reel/$scProc/",
                    creator = "Coach",
                    creatorUsername = "jawline_fit",
                    title = "",
                    category = "Health & Fitness",
                    status = "PROCESSING",
                    processingState = "ANALYZING",
                    processingProgress = 57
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
            composeRule.onAllNodesWithText("Expensive Uniqlo Outfits").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Savyor").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Cycle View").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Expensive Uniqlo Outfits").assertIsDisplayed()
        composeRule.onNodeWithText("57%").assertIsDisplayed()

        // Processing banner & badge must NOT exist
        composeRule.onAllNodesWithText("PROCESSING").assertCountEquals(0)
        composeRule.onAllNodesWithText("Analyzing 1 reel(s)...").assertCountEquals(0)
        composeRule.onAllNodesWithText("Save Reel").assertCountEquals(0)

        // @username search filters by creator
        composeRule.onNodeWithContentDescription("Search or @user").performTextInput("@menswear_daily")
        composeRule.waitUntil(timeoutMillis = 4_000) {
            composeRule.onAllNodesWithText("57%").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("Expensive Uniqlo Outfits").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Clear Search").performClick()
        composeRule.waitForIdle()

        runBlocking {
            db.reelDao().deleteByShortcode(scDone)
            db.reelDao().deleteByShortcode(scProc)
        }
    }

    @Test
    fun testReelDetailIconOnlyInstagramAndHiddenUseWhenAndBottomMyNote() {
        val settings = EncryptedSettingsManager(context)
        settings.showUseWhenCues = false

        val db = SavyorDatabase.getInstance(context)
        val sc = "SMOKE_DETAIL_1"
        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = sc,
                    originalUrl = "https://www.instagram.com/reel/$sc/",
                    cleanUrl = "https://www.instagram.com/reel/$sc/",
                    creator = "Chef",
                    creatorUsername = "chef_pro",
                    title = "Chin Tuck Jawline Routine",
                    category = "Health & Fitness",
                    summary = "Three simple posture drills.",
                    useWhen = "Correcting forward head posture",
                    userNote = "My personal bottom note",
                    status = "UNREAD",
                    processingState = "COMPLETED"
                )
            )
        }

        val vm = ReelDetailViewModel(app, sc)
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.LIGHT) {
                ReelDetailScreen(viewModel = vm, onNavigateBack = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 6_000) {
            composeRule.onAllNodesWithText("Chin Tuck Jawline Routine").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            runBlocking { db.reelDao().getReelByShortcode(sc)?.status == "REVIEWED" }
        }
        composeRule.onNodeWithText("Chin Tuck Jawline Routine").assertIsDisplayed()
        composeRule.onAllNodesWithText("Instagram").assertCountEquals(0)
        composeRule.onNodeWithText("Reviewed").assertIsDisplayed()
        composeRule.onAllNodesWithText("Use when").assertCountEquals(0)
        composeRule.onAllNodesWithText("Usage reminder").assertCountEquals(0)
        composeRule.onNodeWithText("My note").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("My personal bottom note").assertIsDisplayed()

        runBlocking {
            db.reelDao().deleteByShortcode(sc)
        }
    }

    @Test
    fun testSettingsLayoutQuotaRingThemesAndNoRawModelIds() {
        val vm = SettingsViewModel(app)
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.DARK) {
                SettingsScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onNavigateToManageCategories = {},
                    onReplayTutorial = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("System").assertIsDisplayed()
        composeRule.onNodeWithText("Light").assertIsDisplayed()
        composeRule.onNodeWithText("Dark").assertIsDisplayed()
        composeRule.onNodeWithText("Daily quota remaining").assertIsDisplayed()
        composeRule.onNodeWithText("AI model").assertIsDisplayed()
        composeRule.onNodeWithText("Quick context cue").assertIsDisplayed()
        composeRule.onNodeWithText("Remind later timer").assertIsDisplayed()
        composeRule.onAllNodesWithText("Usage reminders").assertCountEquals(0)

        // No gemini-4-hydrogen or raw model IDs on main Settings screen
        composeRule.onAllNodesWithText("gemini-4-hydrogen").assertCountEquals(0)
        composeRule.onAllNodesWithText("gemini-3.8-flash").assertCountEquals(0)
        composeRule.onAllNodesWithText("Obsidian").assertCountEquals(0)
        composeRule.onAllNodesWithText("Porcelain").assertCountEquals(0)

        // Scroll mid-page and verify pinned Settings header stays cleanly visible
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Backup"))
        composeRule.onNodeWithText("Backup").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
    }
}
