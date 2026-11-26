package com.savyor.app.ui.screens.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.KeyMomentWithImage
import com.savyor.app.domain.model.ExtractedResource
import com.savyor.app.domain.model.StructuredContent
import com.savyor.app.ui.components.StatusBadge
import com.savyor.app.ui.components.springPressClickable
import com.savyor.app.ui.theme.*
import kotlinx.coroutines.launch
import java.io.File

private data class LightboxFrame(
    val imagePath: String,
    val badgeText: String,
    val caption: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReelDetailScreen(
    viewModel: ReelDetailViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val reel by viewModel.reel.collectAsState()
    val categories by viewModel.categories.collectAsState()
    val showUseWhenCues by viewModel.showUseWhenCues.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.refreshPreferences()
    }

    var showCategoryMenu by remember { mutableStateOf(false) }
    var showStatusMenu by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var viewingFrameIndex by remember { mutableStateOf<Int?>(null) }
    var isEditingMyNote by remember { mutableStateOf(false) }

    if (reel == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LocalSavyorColors.current.bgCanvas),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = LocalSavyorColors.current.inkPrimary)
        }
        return
    }

    val colors = LocalSavyorColors.current
    val currentReel = reel!!
    var myNoteDraft by remember(currentReel.userNote) { mutableStateOf(currentReel.userNote) }
    val gson = remember { Gson() }

    // Auto-transition UNREAD -> REVIEWED after viewing a completed reel for 2.5 seconds
    var hasAutoReviewedThisVisit by remember(currentReel.shortcode) { mutableStateOf(false) }
    LaunchedEffect(currentReel.shortcode, currentReel.status, currentReel.processingState) {
        if (!hasAutoReviewedThisVisit &&
            currentReel.processingState == "COMPLETED" &&
            currentReel.status.equals("UNREAD", ignoreCase = true)
        ) {
            kotlinx.coroutines.delay(2500L)
            hasAutoReviewedThisVisit = true
            viewModel.updateStatus("REVIEWED")
        }
    }

    val keyMoments: List<KeyMomentWithImage> = remember(currentReel.keyMoments) {
        try {
            val type = object : TypeToken<List<KeyMomentWithImage>>() {}.type
            gson.fromJson(currentReel.keyMoments, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    val keyTakeaways: List<String> = remember(currentReel.keyTakeaways) {
        try {
            val type = object : TypeToken<List<String>>() {}.type
            gson.fromJson(currentReel.keyTakeaways, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    val caveats: List<String> = remember(currentReel.caveats) {
        try {
            val type = object : TypeToken<List<String>>() {}.type
            gson.fromJson(currentReel.caveats, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    val structuredContent: StructuredContent? = remember(currentReel.structuredContent) {
        try {
            gson.fromJson(currentReel.structuredContent, StructuredContent::class.java)
        } catch (_: Exception) { null }
    }

    val extractedResources: List<ExtractedResource> = remember(currentReel.extractedResources) {
        try {
            val type = object : TypeToken<List<ExtractedResource>>() {}.type
            gson.fromJson(currentReel.extractedResources, type) ?: emptyList()
        } catch (_: Exception) { emptyList() }
    }

    val allFrames: List<LightboxFrame> = remember(currentReel.thumbnailPath, keyMoments) {
        buildList {
            if (!currentReel.thumbnailPath.isNullOrBlank() && File(currentReel.thumbnailPath).exists()) {
                add(
                    LightboxFrame(
                        imagePath = currentReel.thumbnailPath,
                        badgeText = "Cover",
                        caption = "Cover snapshot"
                    )
                )
            }
            keyMoments.forEach { moment ->
                if (File(moment.webpPath).exists()) {
                    val cleanLabel = moment.label.replace(Regex("^\\[\\d+:\\d{2}\\]\\s*"), "").trim()
                    add(
                        LightboxFrame(
                            imagePath = moment.webpPath,
                            badgeText = formatTimestamp(moment.timestampSec),
                            caption = cleanLabel
                        )
                    )
                }
            }
        }
    }

    val listState = rememberLazyListState()
    val showTopBarTitle by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 180
        }
    }

    val tabPagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        Scaffold(
            containerColor = colors.bgCanvas,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                // Pinned solid top bar (zero text slicing underneath)
                Surface(
                    color = colors.bgCanvas,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(54.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(onClick = onNavigateBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = colors.inkPrimary
                                )
                            }
                            AnimatedVisibility(
                                visible = showTopBarTitle,
                                enter = fadeIn(tween(160)),
                                exit = fadeOut(tween(140)),
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                val topBarTitle = currentReel.title
                                    .takeIf {
                                        it.isNotBlank() &&
                                            !it.startsWith("Processing reel @", ignoreCase = true) &&
                                            !it.contains("@${currentReel.shortcode}", ignoreCase = true)
                                    }
                                    ?: "Saved Reel"
                                Text(
                                    text = topBarTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.inkPrimary
                                )
                            }
                        }

                        // Right Cluster: Star, Copy, Icon-only Instagram, More
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.toggleStarred()
                                }
                            ) {
                                Icon(
                                    imageVector = if (currentReel.isStarred) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                    contentDescription = if (currentReel.isStarred) "Unstar Reel" else "Star Reel",
                                    tint = if (currentReel.isStarred) colors.starAccent else colors.inkPrimary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    copyMarkdownNotes(context, currentReel, keyTakeaways, structuredContent, extractedResources)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "Copy Markdown",
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    openInInstagram(context, currentReel.cleanUrl.ifBlank { currentReel.originalUrl })
                                }
                            ) {
                                InstagramGlyphIcon(
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Box {
                                IconButton(onClick = { showMoreMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "More Options",
                                        tint = colors.inkPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Share note", fontFamily = SavyorSansFamily) },
                                        leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            shareFormattedNote(context, currentReel, keyTakeaways, structuredContent, extractedResources)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Re-analyze reel", fontFamily = SavyorSansFamily) },
                                        leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.reanalyzeReel {
                                                Toast.makeText(context, "Reel queued for re-analysis", Toast.LENGTH_SHORT).show()
                                                onNavigateBack()
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Change category", fontFamily = SavyorSansFamily) },
                                        leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            showCategoryMenu = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Change status", fontFamily = SavyorSansFamily) },
                                        leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            showStatusMenu = true
                                        }
                                    )
                                    HorizontalDivider(color = colors.hairlineSubtle, thickness = 0.5.dp)
                                    DropdownMenuItem(
                                        text = { Text("Delete reel", fontFamily = SavyorSansFamily, color = colors.errorFg) },
                                        leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = colors.errorFg) },
                                        onClick = {
                                            showMoreMenu = false
                                            showDeleteDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = navBarBottom + 96.dp
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                // Editorial Headline & Metadata
                item {
                    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { showCategoryMenu = true }
                                        .padding(vertical = 2.dp, horizontal = 2.dp)
                                ) {
                                    Text(
                                        text = currentReel.category,
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.inkSecondary
                                    )
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        contentDescription = "Change Category",
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = showCategoryMenu,
                                    onDismissRequest = { showCategoryMenu = false }
                                ) {
                                    categories.forEach { cat ->
                                        DropdownMenuItem(
                                            text = { Text(cat.name, fontFamily = SavyorSansFamily) },
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                viewModel.updateCategory(cat.name)
                                                showCategoryMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Text(
                                text = " · ",
                                fontFamily = SavyorSansFamily,
                                fontSize = 12.5.sp,
                                color = colors.inkMuted
                            )

                            Box {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { showStatusMenu = true }
                                ) {
                                    StatusBadge(status = currentReel.status)
                                }

                                DropdownMenu(
                                    expanded = showStatusMenu,
                                    onDismissRequest = { showStatusMenu = false }
                                ) {
                                    listOf("UNREAD", "REVIEWED", "TRIED", "ARCHIVED").forEach { st ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    st.lowercase().replaceFirstChar { it.uppercase() },
                                                    fontFamily = SavyorSansFamily
                                                )
                                            },
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                viewModel.updateStatus(st)
                                                showStatusMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            if (currentReel.sourceLanguage.isNotBlank() && !currentReel.sourceLanguage.equals("English", ignoreCase = true)) {
                                Text(
                                    text = " · ${currentReel.sourceLanguage} → English",
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 12.sp,
                                    color = colors.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        val displayTitle = currentReel.title
                            .takeIf {
                                it.isNotBlank() &&
                                    !it.startsWith("Processing reel @", ignoreCase = true) &&
                                    !it.contains("@${currentReel.shortcode}", ignoreCase = true)
                            }
                            ?: "Saved Reel"
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.inkPrimary
                        )

                        val hasCreator = currentReel.creator.isNotBlank()
                        val cleanUsername = currentReel.creatorUsername.trim().removePrefix("@")
                        if (hasCreator || cleanUsername.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            val creatorLine = when {
                                hasCreator && cleanUsername.isNotBlank() && !cleanUsername.equals(currentReel.creator.trim(), ignoreCase = true) ->
                                    "${currentReel.creator} · @$cleanUsername"
                                cleanUsername.isNotBlank() -> "@$cleanUsername"
                                else -> "@${currentReel.creator.removePrefix("@")}"
                            }
                            Text(
                                text = creatorLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }

                // Visual Moments Carousel
                if (allFrames.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(bottom = 20.dp)) {
                            Text(
                                text = "Visual moments (${allFrames.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                            )

                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(allFrames) { index, frame ->
                                    MomentPortraitCard(
                                        frame = frame,
                                        onClick = { viewingFrameIndex = index }
                                    )
                                }
                            }
                        }
                    }
                }

                // Segmented Matte Tab Rail
                item {
                    val tabTitles = listOf("Notes", "Transcript", "Links (${extractedResources.size})")
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceRecessed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            tabTitles.forEachIndexed { index, title ->
                                val selected = tabPagerState.currentPage == index
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) colors.surfaceElevated else Color.Transparent)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            coroutineScope.launch {
                                                tabPagerState.animateScrollToPage(index)
                                            }
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = title,
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        color = if (selected) colors.inkPrimary else colors.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                }

                // Swipeable HorizontalPager for Tab Bodies
                item {
                    HorizontalPager(
                        state = tabPagerState,
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                    ) { page ->
                        when (page) {
                            0 -> NotesTabContent(
                                reel = currentReel,
                                keyTakeaways = keyTakeaways,
                                structuredContent = structuredContent,
                                caveats = caveats,
                                showUseWhenCues = showUseWhenCues,
                                isEditingMyNote = isEditingMyNote,
                                myNoteDraft = myNoteDraft,
                                onStartEditingMyNote = {
                                    myNoteDraft = currentReel.userNote
                                    isEditingMyNote = true
                                },
                                onDraftChange = { myNoteDraft = it }
                            )
                            1 -> TranscriptTabContent(reel = currentReel)
                            2 -> LinksTabContent(extractedResources = extractedResources)
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(40.dp))
                }
            }
        }

        // Sticky Matte Editing Note Bar
        AnimatedVisibility(
            visible = isEditingMyNote,
            enter = slideInVertically { it } + fadeIn(tween(180)),
            exit = slideOutVertically { it } + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Surface(
                color = colors.surfaceElevated,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Editing note",
                        fontFamily = SavyorSansFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.inkSecondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = {
                                myNoteDraft = currentReel.userNote
                                isEditingMyNote = false
                            }
                        ) {
                            Text(
                                "Cancel",
                                fontFamily = SavyorSansFamily,
                                fontSize = 13.sp,
                                color = colors.inkSecondary
                            )
                        }
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.updateUserNote(myNoteDraft.trim())
                                isEditingMyNote = false
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.ctaBg,
                                contentColor = colors.ctaFg
                            ),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text("Save", fontFamily = SavyorSansFamily, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    viewingFrameIndex?.let { initialIndex ->
        FullscreenLightboxDialog(
            frames = allFrames,
            initialIndex = initialIndex,
            onDismiss = { viewingFrameIndex = null }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Delete Reel Note?", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                Text(
                    "This will permanently delete this note and its extracted WebP visual snapshots.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteReel { onNavigateBack() }
                        showDeleteDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.errorFg, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Delete", fontFamily = SavyorSansFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                }
            }
        )
    }
}

@Composable
private fun MomentPortraitCard(
    frame: LightboxFrame,
    onClick: () -> Unit
) {
    val colors = LocalSavyorColors.current
    Column(
        modifier = Modifier
            .width(134.dp)
            .springPressClickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceCard)
        ) {
            val context = LocalContext.current
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(frame.imagePath))
                    .crossfade(true)
                    .size(480, 640)
                    .build(),
                contentDescription = frame.caption,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            Surface(
                color = colors.surfaceElevated.copy(alpha = 0.88f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
            ) {
                Text(
                    text = frame.badgeText,
                    fontFamily = SavyorSansFamily,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.inkPrimary,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = frame.caption,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = colors.inkSecondary
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullscreenLightboxDialog(
    frames: List<LightboxFrame>,
    initialIndex: Int,
    onDismiss: () -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (frames.size - 1).coerceAtLeast(0)),
        pageCount = { frames.size }
    )
    var isCurrentPageZoomed by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF20D0D0F))
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isCurrentPageZoomed,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val frame = frames[page]
                var scale by remember(page) { mutableFloatStateOf(1f) }
                var offset by remember(page) { mutableStateOf(Offset.Zero) }

                val animatedScale by animateFloatAsState(
                    targetValue = scale,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "zoom_scale"
                )

                LaunchedEffect(pagerState.currentPage, scale) {
                    if (pagerState.currentPage == page) {
                        isCurrentPageZoomed = scale > 1.02f
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.02f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(page) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    val pointerCount = event.changes.count { it.pressed }
                                    if (pointerCount > 1 || scale > 1.02f) {
                                        val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                                        scale = newScale
                                        if (newScale > 1.02f) {
                                            val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                                            val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                                            offset = Offset(
                                                x = (offset.x + panChange.x).coerceIn(-maxOffsetX, maxOffsetX),
                                                y = (offset.y + panChange.y).coerceIn(-maxOffsetY, maxOffsetY)
                                            )
                                            event.changes.forEach { it.consume() }
                                        } else {
                                            offset = Offset.Zero
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = File(frame.imagePath),
                        contentDescription = frame.caption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = animatedScale
                                scaleY = animatedScale
                                translationX = offset.x
                                translationY = offset.y
                            }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color(0x40FFFFFF),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${frames.size}",
                        fontFamily = SavyorSansFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0x40FFFFFF))
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Lightbox",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            val activeFrame = frames.getOrNull(pagerState.currentPage)
            if (activeFrame != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 28.dp)
                        .align(Alignment.BottomCenter)
                ) {
                    Surface(
                        color = Color(0x33FFFFFF),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = activeFrame.badgeText,
                            fontFamily = SavyorSansFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = activeFrame.caption,
                        fontFamily = SavyorSansFamily,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        color = Color.White.copy(alpha = 0.92f)
                    )
                }
            }
        }
    }
}

@Composable
private fun NotesTabContent(
    reel: ReelEntity,
    keyTakeaways: List<String>,
    structuredContent: StructuredContent?,
    caveats: List<String>,
    showUseWhenCues: Boolean,
    isEditingMyNote: Boolean,
    myNoteDraft: String,
    onStartEditingMyNote: () -> Unit,
    onDraftChange: (String) -> Unit
) {
    val colors = LocalSavyorColors.current

    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
        // 1. Summary
        Text(
            text = "Summary",
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = reel.summary.ifBlank { "No summary available." },
            style = MaterialTheme.typography.bodyLarge,
            color = colors.inkPrimary
        )

        Spacer(modifier = Modifier.height(22.dp))

        // 2. Key Takeaways
        if (keyTakeaways.isNotEmpty()) {
            Text(
                text = "Key takeaways",
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkMuted
            )
            Spacer(modifier = Modifier.height(8.dp))
            keyTakeaways.forEach { takeaway ->
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 9.dp, end = 10.dp)
                            .size(4.5.dp)
                            .clip(CircleShape)
                            .background(colors.inkMuted)
                    )
                    Text(
                        text = takeaway,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.inkPrimary
                    )
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
        }

        // 3. Structured Content
        structuredContent?.let { content ->
            StructuredContentView(content)
            Spacer(modifier = Modifier.height(22.dp))
        }

        // 4. Caveats & Context
        if (caveats.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.caveatBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            tint = colors.caveatText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Caveats & context",
                            fontFamily = SavyorSansFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.caveatText
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    caveats.forEach { caveat ->
                        Row(
                            modifier = Modifier.padding(vertical = 3.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "•",
                                fontFamily = SavyorSansFamily,
                                fontSize = 14.sp,
                                color = colors.caveatText,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            Text(
                                text = caveat,
                                fontFamily = SavyorSansFamily,
                                fontSize = 14.sp,
                                lineHeight = 21.sp,
                                color = colors.caveatText
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        // 5. Visual Memory Cue
        if (reel.visualMemory.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceCard,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Visual memory cue",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = reel.visualMemory,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        // 6. Optional "Use when" cue (hidden by default unless enabled in Settings)
        if (showUseWhenCues && reel.useWhen.isNotBlank()) {
            val cleanUseWhen = reel.useWhen.replace(
                Regex("^(Use when:|Use when|Refer to this note when:?|Refer to this note when)\\s*", RegexOption.IGNORE_CASE),
                ""
            ).trim()
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceCard,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Use when",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = cleanUseWhen,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkPrimary
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        // 7. Personal "My note" at the bottom of Notes tab
        MyNoteCard(
            userNote = reel.userNote,
            isEditing = isEditingMyNote,
            draftText = myNoteDraft,
            onStartEditing = onStartEditingMyNote,
            onDraftChange = onDraftChange
        )
    }
}

@Composable
private fun TranscriptTabContent(reel: ReelEntity) {
    var showOriginal by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val colors = LocalSavyorColors.current

    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
        if (!reel.originalTranscript.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surfaceRecessed
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showOriginal = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (!showOriginal) colors.ctaBg else Color.Transparent
                        ) {
                            Text(
                                text = "English",
                                fontFamily = SavyorSansFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (!showOriginal) colors.ctaFg else colors.inkSecondary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showOriginal = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (showOriginal) colors.ctaBg else Color.Transparent
                        ) {
                            Text(
                                text = "Original (${reel.sourceLanguage})",
                                fontFamily = SavyorSansFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (showOriginal) colors.ctaFg else colors.inkSecondary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        AnimatedContent(
            targetState = showOriginal,
            transitionSpec = {
                fadeIn(tween(180)) togetherWith fadeOut(tween(150))
            },
            label = "transcript_language_transition"
        ) { original ->
            val activeTranscript = if (original && !reel.originalTranscript.isNullOrBlank()) {
                reel.originalTranscript
            } else {
                reel.transcript
            }

            Surface(
                color = colors.surfaceCard,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = activeTranscript.ifBlank { "No transcript available." },
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.inkPrimary,
                    modifier = Modifier.padding(18.dp)
                )
            }
        }
    }
}

@Composable
private fun LinksTabContent(extractedResources: List<ExtractedResource>) {
    val context = LocalContext.current
    val colors = LocalSavyorColors.current
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier.padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (extractedResources.isEmpty()) {
            Text(
                text = "No external resources or URLs were mentioned in this reel.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.inkSecondary
            )
        } else {
            extractedResources.forEach { resource ->
                val targetUrl = resource.url.ifBlank {
                    "https://www.google.com/search?q=${Uri.encode(resource.name)}"
                }
                val parsedSubtitle = remember(targetUrl) {
                    runCatching {
                        val u = Uri.parse(targetUrl)
                        val host = (u.host ?: "").removePrefix("www.")
                        val path = (u.path ?: "").trimEnd('/')
                        if (path.isNotBlank() && path != "/") "$host$path" else host.ifBlank { targetUrl }
                    }.getOrDefault(targetUrl)
                }
                val kindLabel = resource.kind.ifBlank { if (resource.url.isBlank()) "Search" else "Link" }
                    .lowercase().replaceFirstChar { it.uppercase() }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            runCatching {
                                val uri = Uri.parse(targetUrl)
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }.onFailure {
                                Toast.makeText(context, "No browser available to open link", Toast.LENGTH_SHORT).show()
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = resource.name,
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = colors.surfaceRecessed
                                ) {
                                    Text(
                                        text = kindLabel,
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 10.5.sp,
                                        color = colors.inkMuted,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = parsedSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (resource.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = resource.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Link", targetUrl))
                                Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Copy Link",
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StructuredContentView(content: StructuredContent) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = LocalSavyorColors.current

    Column {
        Text(
            text = "Details · ${content.noteType.replace('_', ' ')}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted
        )
        Spacer(modifier = Modifier.height(10.dp))

        if (!content.prerequisites.isNullOrEmpty()) {
            Text("Prerequisites", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            content.prerequisites.forEach { prereq ->
                Row(
                    modifier = Modifier.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text("• ", fontFamily = SavyorSansFamily, color = colors.inkMuted)
                    Text(prereq, style = MaterialTheme.typography.bodyLarge, color = colors.inkPrimary)
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (!content.ingredients.isNullOrEmpty()) {
            Text("Ingredients", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            content.ingredients.forEachIndexed { idx, ing ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ing.item,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.inkPrimary,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    if (ing.quantity.isNotBlank()) {
                        Text(
                            text = ing.quantity,
                            fontFamily = SavyorSansFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkSecondary
                        )
                    }
                }
                if (idx < content.ingredients.lastIndex) {
                    HorizontalDivider(color = colors.hairlineSubtle, thickness = 0.5.dp)
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        if (!content.steps.isNullOrEmpty()) {
            Text("Steps", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            content.steps.forEach { step ->
                Row(
                    modifier = Modifier.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp, end = 12.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceCard),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${step.stepNumber}",
                            fontFamily = SavyorSansFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkPrimary
                        )
                    }
                    Text(
                        text = step.instruction,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.inkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        if (!content.exercises.isNullOrEmpty()) {
            Text("Exercises", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            content.exercises.forEachIndexed { idx, exercise ->
                Row(
                    modifier = Modifier.padding(vertical = 5.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp, end = 12.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceCard),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${idx + 1}",
                            fontFamily = SavyorSansFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkPrimary
                        )
                    }
                    Text(
                        text = exercise,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.inkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        if (!content.commands.isNullOrEmpty()) {
            Text("Commands", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            content.commands.forEach { cmd ->
                Surface(
                    color = Color(0xFF17171B),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = cmd,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = Color(0xFF4CC99B),
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Command", cmd))
                                Toast.makeText(context, "Command copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = Color.LightGray, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        if (!content.codeSnippets.isNullOrEmpty()) {
            Text("Code snippets", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            content.codeSnippets.forEach { snippet ->
                Surface(
                    color = Color(0xFF17171B),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Code", snippet))
                                    Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = Color.LightGray, modifier = Modifier.size(15.dp))
                            }
                        }
                        Text(
                            text = snippet,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = Color(0xFFF3F3F5)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        if (!content.items.isNullOrEmpty()) {
            Text("Items", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            content.items.forEachIndexed { idx, item ->
                Row(
                    modifier = Modifier.padding(vertical = 5.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp, end = 12.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceCard),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${idx + 1}",
                            fontFamily = SavyorSansFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkPrimary
                        )
                    }
                    Text(
                        text = item,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.inkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

fun formatTimestamp(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return "%d:%02d".format(mins, secs)
}

fun buildFormattedNoteText(
    reel: ReelEntity,
    takeaways: List<String>,
    structured: StructuredContent?,
    resources: List<ExtractedResource> = emptyList(),
    includeTranscript: Boolean = true
): String {
    return buildString {
        appendLine("# ${reel.title}")
        appendLine("**Category:** ${reel.category} | **Creator:** @${reel.creator} | **Language:** ${reel.sourceLanguage}")
        appendLine("**Original Reel:** ${reel.cleanUrl}")
        if (reel.useWhen.isNotBlank()) appendLine("> **Use when:** ${reel.useWhen}")
        appendLine()
        if (reel.userNote.isNotBlank()) {
            appendLine("## My Note")
            appendLine(reel.userNote)
            appendLine()
        }
        appendLine("## Summary")
        appendLine(reel.summary)
        appendLine()
        if (takeaways.isNotEmpty()) {
            appendLine("## Key Takeaways")
            takeaways.forEach { appendLine("- $it") }
            appendLine()
        }
        if (structured != null) {
            appendLine("## Details (${structured.noteType})")
            structured.ingredients?.let { ings ->
                appendLine("### Ingredients")
                ings.forEach { appendLine("- ${it.item}: ${it.quantity}") }
            }
            structured.steps?.let { steps ->
                appendLine("### Steps")
                steps.forEach { appendLine("${it.stepNumber}. ${it.instruction}") }
            }
            structured.commands?.let { cmds ->
                appendLine("### Commands")
                cmds.forEach { appendLine("`$it`") }
            }
            structured.codeSnippets?.let { snippets ->
                appendLine("### Code")
                snippets.forEach { appendLine(it) }
            }
            structured.items?.let { items ->
                items.forEachIndexed { i, it -> appendLine("${i + 1}. $it") }
            }
            appendLine()
        }
        if (resources.isNotEmpty()) {
            appendLine("## Links & Resources")
            resources.forEach { res ->
                val urlPart = if (res.url.isNotBlank()) " — ${res.url}" else ""
                appendLine("- **${res.name}**$urlPart: ${res.description}")
            }
            appendLine()
        }
        if (includeTranscript && reel.transcript.isNotBlank()) {
            appendLine("## Transcript")
            appendLine(reel.transcript)
        }
    }.trim()
}

fun copyMarkdownNotes(
    context: Context,
    reel: ReelEntity,
    takeaways: List<String>,
    structured: StructuredContent?,
    resources: List<ExtractedResource> = emptyList()
) {
    val md = buildFormattedNoteText(reel, takeaways, structured, resources, includeTranscript = true)
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Savyor Note", md))
    Toast.makeText(context, "Markdown notes copied to clipboard", Toast.LENGTH_SHORT).show()
}

fun shareFormattedNote(
    context: Context,
    reel: ReelEntity,
    takeaways: List<String>,
    structured: StructuredContent?,
    resources: List<ExtractedResource>
) {
    val noteText = buildFormattedNoteText(reel, takeaways, structured, resources, includeTranscript = false)
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, reel.title.ifBlank { "Savyor Note" })
        putExtra(Intent.EXTRA_TEXT, noteText)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share note via"))
}

@Composable
fun MyNoteCard(
    userNote: String,
    isEditing: Boolean,
    draftText: String,
    onStartEditing: () -> Unit,
    onDraftChange: (String) -> Unit
) {
    val colors = LocalSavyorColors.current
    val haptic = LocalHapticFeedback.current

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !isEditing) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onStartEditing()
            }
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = colors.inkPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "My note",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkMuted
                    )
                }

                if (!isEditing && userNote.isNotBlank()) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onStartEditing()
                        },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Edit note",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (isEditing) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = onDraftChange,
                    placeholder = {
                        Text(
                            text = "Add personal observations, recipe tweaks, or action items...",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    minLines = 3,
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = SavyorSansFamily,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = colors.inkPrimary
                    )
                )
            } else {
                if (userNote.isNotBlank()) {
                    Text(
                        text = userNote,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkPrimary
                    )
                } else {
                    Text(
                        text = "Tap to add personal observations, recipe tweaks, or reminders...",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun InstagramGlyphIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val strokeWidth = size.minDimension * 0.11f
        val inset = strokeWidth / 2f
        val corner = size.minDimension * 0.28f
        drawRoundRect(
            color = tint,
            topLeft = Offset(inset, inset),
            size = Size(size.width - strokeWidth, size.height - strokeWidth),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = strokeWidth)
        )
        drawCircle(
            color = tint,
            radius = size.minDimension * 0.22f,
            style = Stroke(width = strokeWidth)
        )
        drawCircle(
            color = tint,
            radius = size.minDimension * 0.065f,
            center = Offset(size.width * 0.75f, size.height * 0.25f)
        )
    }
}

private fun openInInstagram(context: Context, url: String) {
    val clean = url.trim()
    if (clean.isEmpty()) return
    val uri = Uri.parse(clean)
    val igIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        setPackage("com.instagram.android")
    }
    try {
        context.startActivity(igIntent)
    } catch (_: Exception) {
        try {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), "Open reel in"))
        } catch (_: Exception) {
            Toast.makeText(context, "No app available to open link", Toast.LENGTH_SHORT).show()
        }
    }
}
