package com.savyor.app

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.Gson
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.CategoryEntity
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.domain.model.RecipeStep
import com.savyor.app.domain.model.StructuredContent
import com.savyor.app.ui.screens.detail.ReelDetailScreen
import com.savyor.app.ui.screens.detail.ReelDetailViewModel
import com.savyor.app.ui.screens.detail.StructuredContentView
import com.savyor.app.ui.screens.library.LibraryScreen
import com.savyor.app.ui.screens.library.LibraryViewModel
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
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class V211UiRegressionTest {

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
    fun testDefaultModelIsGemini35FlashLiteForNewUsers() {
        val settings = EncryptedSettingsManager(context)
        settings.clear()
        assertEquals("gemini-3.5-flash-lite", settings.geminiModelMode)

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
        composeRule.onNodeWithText("AI model").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini 3.5 Flash-Lite").assertIsDisplayed()
    }

    @Test
    fun testReminderPresetsReducedToSensibleHours() {
        val settings = EncryptedSettingsManager(context)
        settings.clear()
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
        composeRule.onNodeWithText("6 hours").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("1 hour").assertIsDisplayed()
        composeRule.onAllNodesWithText("6 hours").assertCountEquals(2) // trigger + dropdown item
        composeRule.onNodeWithText("24 hours").assertIsDisplayed()
        composeRule.onNodeWithText("Custom...").assertIsDisplayed()

        composeRule.onAllNodesWithText("3 hours").assertCountEquals(0)
        composeRule.onAllNodesWithText("8 hours").assertCountEquals(0)
        composeRule.onAllNodesWithText("12 hours").assertCountEquals(0)
    }

    @Test
    fun testVisualMemoryCueMovedToVeryBottomInNotes() {
        val db = SavyorDatabase.getInstance(context)
        val sc = "V211_VISUAL_BOTTOM"
        val structured = StructuredContent(
            noteType = "tutorial",
            steps = listOf(
                RecipeStep(1, "Open terminal and initialize the repository"),
                RecipeStep(2, "Run the verification suite")
            )
        )
        runBlocking {
            db.reelDao().deleteByShortcode(sc)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = sc,
                    originalUrl = "https://www.instagram.com/reel/$sc/",
                    cleanUrl = "https://www.instagram.com/reel/$sc/",
                    creator = "dev_creator",
                    creatorUsername = "dev_creator",
                    title = "Visual Cue Bottom Ordering",
                    category = "Tech & Code",
                    summary = "Summary text here.",
                    structuredContent = Gson().toJson(structured),
                    transcript = "[0:00] First spoken line\n[0:05] Second spoken line",
                    userNote = "My personal bottom note text",
                    visualMemory = "Developer wearing gray hoodie at dark desk",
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
            composeRule.onAllNodesWithText("Visual Cue Bottom Ordering").fetchSemanticsNodes().isNotEmpty()
        }

        val myNoteTop = composeRule.onNodeWithText("My note").performScrollTo().fetchSemanticsNode().boundsInRoot.top
        val transcriptTop = composeRule.onNodeWithText("Transcript").performScrollTo().fetchSemanticsNode().boundsInRoot.top
        val visualCueTop = composeRule.onNodeWithText("Visual memory cue").performScrollTo().fetchSemanticsNode().boundsInRoot.top

        assertTrue(
            "Visual memory cue ($visualCueTop) must appear below Transcript ($transcriptTop) and My note ($myNoteTop)",
            visualCueTop > transcriptTop && visualCueTop > myNoteTop
        )

        runBlocking { db.reelDao().deleteByShortcode(sc) }
    }

    @Test
    fun testNumberedListBadgeAlignedWithFirstLineOfContent() {
        val content = StructuredContent(
            noteType = "listicle",
            items = listOf(
                "1. Short item",
                "2. A much longer numbered list item that wraps across multiple lines so we verify the circle stays aligned with the first line"
            )
        )
        composeRule.setContent {
            SavyorAppTheme(themeMode = SavyorThemeMode.LIGHT) {
                Column(modifier = Modifier.padding(20.dp)) {
                    StructuredContentView(content = content)
                }
            }
        }

        composeRule.waitForIdle()
        val badge1Bounds = composeRule.onNodeWithTag("numbered_badge_1").fetchSemanticsNode().boundsInRoot
        val text1Bounds = composeRule.onNodeWithText("Short item").fetchSemanticsNode().boundsInRoot

        val badge2CircleBounds = composeRule.onNodeWithTag("numbered_badge_2").fetchSemanticsNode().boundsInRoot
        val badge2DigitBounds = composeRule.onNodeWithText("2").fetchSemanticsNode().boundsInRoot
        val text2Node = composeRule.onNodeWithText(
            "A much longer numbered list item",
            substring = true
        ).fetchSemanticsNode()
        val text2Bounds = text2Node.boundsInRoot

        // For single-line item 1, badge circle center and text vertical center must align cleanly
        val centerDiff1 = abs(badge1Bounds.center.y - text1Bounds.center.y)
        assertTrue("Single-line numbered badge center diff was $centerDiff1 px", centerDiff1 <= 4f)

        // For multi-line item 2, badge circle top must align with first line top, and digit center with first line center
        val topDiff2 = abs(badge2CircleBounds.top - text2Bounds.top)
        assertTrue("Multi-line numbered badge circle top diff was $topDiff2 px", topDiff2 <= 4f)
        val firstLineCenterY = text2Bounds.top + (text1Bounds.height / 2f)
        val digitCenterDiff2 = abs(badge2DigitBounds.center.y - firstLineCenterY)
        assertTrue("Multi-line numbered digit center diff was $digitCenterDiff2 px", digitCenterDiff2 <= 4f)
    }

    @Test
    fun testSwitchingFromDistantCategoryToAllHasNoJitterOrBounceBack() {
        val db = SavyorDatabase.getInstance(context)
        val cats = listOf(
            CategoryEntity(name = "Looksmaxxing", isDefault = false, displayOrder = 0),
            CategoryEntity(name = "Recipes & Cooking", isDefault = true, displayOrder = 1),
            CategoryEntity(name = "Posture", isDefault = false, displayOrder = 2),
            CategoryEntity(name = "Fashion", isDefault = false, displayOrder = 3),
            CategoryEntity(name = "Tech & Code", isDefault = true, displayOrder = 4),
            CategoryEntity(name = "Health & Fitness", isDefault = true, displayOrder = 5),
            CategoryEntity(name = "Other", isDefault = true, displayOrder = 6)
        )
        val scAll = "V211_ALL_1"
        val scTech = "V211_TECH_2"

        runBlocking {
            val existing = db.categoryDao().getAllCategoriesList()
            existing.forEach { db.categoryDao().delete(it) }
            db.categoryDao().insertAll(cats)

            db.reelDao().deleteByShortcode(scAll)
            db.reelDao().deleteByShortcode(scTech)
            db.reelDao().insert(
                ReelEntity(
                    shortcode = scAll,
                    originalUrl = "https://www.instagram.com/reel/$scAll/",
                    cleanUrl = "https://www.instagram.com/reel/$scAll/",
                    title = "Crispy Garlic Chili Oil",
                    category = "Recipes & Cooking",
                    status = "UNREAD",
                    processingState = "COMPLETED"
                )
            )
            db.reelDao().insert(
                ReelEntity(
                    shortcode = scTech,
                    originalUrl = "https://www.instagram.com/reel/$scTech/",
                    cleanUrl = "https://www.instagram.com/reel/$scTech/",
                    title = "Local LLM Quantization",
                    category = "Tech & Code",
                    status = "UNREAD",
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
            composeRule.onAllNodesWithText("Tech & Code").fetchSemanticsNodes().isNotEmpty()
        }

        // Jump to distant category "Tech & Code" (index 5, distance > 2 from All)
        composeRule.onNodeWithText("Tech & Code").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 4_000) {
            vm.selectedCategory.value == "Tech & Code" &&
                composeRule.onAllNodesWithText("Local LLM Quantization").fetchSemanticsNodes().isNotEmpty()
        }

        // Switch back to "All" -> must NOT bounce back to Looksmaxxing (index 1)
        composeRule.onNodeWithText("All").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("All", vm.selectedCategory.value)
        composeRule.waitUntil(timeoutMillis = 4_000) {
            composeRule.onAllNodesWithText("Crispy Garlic Chili Oil").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("All", vm.selectedCategory.value)

        runBlocking {
            db.reelDao().deleteByShortcode(scAll)
            db.reelDao().deleteByShortcode(scTech)
            val existing = db.categoryDao().getAllCategoriesList()
            existing.forEach { db.categoryDao().delete(it) }
            db.categoryDao().insertAll(SavyorDatabase.DEFAULT_CATEGORIES)
        }
    }

    @Test
    fun testDraggingCategoryToEndDoesNotVanishOrSnapBack() {
        val db = SavyorDatabase.getInstance(context)
        val cats = listOf(
            CategoryEntity(name = "Looksmaxxing", isDefault = false, displayOrder = 0),
            CategoryEntity(name = "Recipes & Cooking", isDefault = true, displayOrder = 1),
            CategoryEntity(name = "Posture", isDefault = false, displayOrder = 2),
            CategoryEntity(name = "Fashion", isDefault = false, displayOrder = 3),
            CategoryEntity(name = "Tech & Code", isDefault = true, displayOrder = 4),
            CategoryEntity(name = "Health & Fitness", isDefault = true, displayOrder = 5),
            CategoryEntity(name = "Other", isDefault = true, displayOrder = 6)
        )
        runBlocking {
            val existing = db.categoryDao().getAllCategoriesList()
            existing.forEach { db.categoryDao().delete(it) }
            db.categoryDao().insertAll(cats)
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
            vm.categories.value.size >= 7 &&
                composeRule.onAllNodesWithText("Looksmaxxing").fetchSemanticsNodes().isNotEmpty()
        }

        val stripBounds = composeRule.onNodeWithTag("category_tab_strip").fetchSemanticsNode().boundsInRoot
        val looksBounds = composeRule.onNodeWithText("Looksmaxxing").fetchSemanticsNode().boundsInRoot

        // Long-press "Looksmaxxing" and drag it to the right edge of the strip to auto-scroll to the end
        val start = Offset(looksBounds.center.x - stripBounds.left, looksBounds.center.y - stripBounds.top)
        val rightEdge = Offset(stripBounds.width - 12f, start.y)
        composeRule.onNodeWithTag("category_tab_strip").performTouchInput {
            down(start)
            advanceEventTime(650L)
            moveTo(rightEdge)
            repeat(18) {
                advanceEventTime(100L)
                moveTo(rightEdge)
            }
        }

        // While still holding at the right edge, ghost and drop bar MUST still exist and drop bar must be on the right
        composeRule.onNodeWithTag("category_drag_ghost").assertIsDisplayed()
        val dropBarBounds = composeRule.onNodeWithTag("category_drop_bar").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Drop bar (${dropBarBounds.center.x}) must be in the right half of strip (${stripBounds.width})",
            dropBarBounds.center.x > stripBounds.left + (stripBounds.width * 0.5f)
        )

        composeRule.onNodeWithTag("category_tab_strip").performTouchInput {
            up()
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            val names = vm.categories.value.map { it.name }
            names.indexOf("Looksmaxxing") > 0
        }

        val finalOrder = vm.categories.value.map { it.name }
        assertTrue(
            "Looksmaxxing must move past index 0 toward the end, actual=$finalOrder",
            finalOrder.indexOf("Looksmaxxing") >= 4
        )

        runBlocking {
            val existing = db.categoryDao().getAllCategoriesList()
            existing.forEach { db.categoryDao().delete(it) }
            db.categoryDao().insertAll(SavyorDatabase.DEFAULT_CATEGORIES)
        }
    }
}
