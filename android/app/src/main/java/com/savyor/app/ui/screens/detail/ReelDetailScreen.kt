package com.savyor.app.ui.screens.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.window.DialogWindowProvider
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
import com.savyor.app.data.remote.ErrorFixHint
import com.savyor.app.data.remote.ErrorMessageMapper
import com.savyor.app.data.remote.KeyMomentWithImage
import com.savyor.app.data.remote.PlatformUrlParser
import com.savyor.app.data.remote.SourcePlatform
import com.savyor.app.domain.model.ExtractedResource
import com.savyor.app.domain.model.StructuredContent
import com.savyor.app.ui.components.StatusBadge
import com.savyor.app.ui.components.springPressClickable
import com.savyor.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class LightboxFrame(
    val imagePath: String,
    val badgeText: String,
    val caption: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReelDetailScreen(
    viewModel: ReelDetailViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToSettings: () -> Unit = {},
    onFilterByCreator: (String) -> Unit = {},
    onFilterByTag: (String) -> Unit = {},
    onNavigateToRelatedReel: (String) -> Unit = {},
    injectedChatViewModel: InNoteChatViewModel? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val reel by viewModel.reel.collectAsState()
    val categories by viewModel.categories.collectAsState()
    val showUseWhenCues by viewModel.showUseWhenCues.collectAsState()
    val checkedItems by viewModel.checkedItems.collectAsState()
    val relatedReels by viewModel.relatedReels.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.refreshPreferences()
    }

    var showCategoryMenu by remember { mutableStateOf(false) }
    var showStatusMenu by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var showAssistantSheet by remember { mutableStateOf(false) }
    var viewingFrameIndex by remember { mutableStateOf<Int?>(null) }
    var isEditingMyNote by remember { mutableStateOf(false) }
    var showFocusMode by remember { mutableStateOf(false) }

    // Inbuilt step timer state (persists across Notes & Focus Mode)
    val timerScopeKey = reel?.shortcode
    var activeTimerKey by remember(timerScopeKey) { mutableStateOf<String?>(null) }
    var activeTimerLabel by remember(timerScopeKey) { mutableStateOf("") }
    var activeTimerRemainingSec by remember(timerScopeKey) { mutableIntStateOf(0) }
    var activeTimerRunning by remember(timerScopeKey) { mutableStateOf(false) }
    var isAlarmPlaying by remember(timerScopeKey) { mutableStateOf(false) }
    var activeRingtone by remember(timerScopeKey) { mutableStateOf<Ringtone?>(null) }

    fun stopTimerAlarm() {
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
        isAlarmPlaying = false
    }

    fun startStepTimer(key: String, label: String, seconds: Int) {
        stopTimerAlarm()
        activeTimerKey = key
        activeTimerLabel = label
        activeTimerRemainingSec = seconds
        activeTimerRunning = true
    }

    DisposableEffect(timerScopeKey) {
        onDispose {
            runCatching { activeRingtone?.stop() }
            activeRingtone = null
        }
    }

    LaunchedEffect(activeTimerRunning, activeTimerKey) {
        if (activeTimerRunning && activeTimerKey != null) {
            while (true) {
                kotlinx.coroutines.delay(1_000L)
                val prev = activeTimerRemainingSec
                val next = prev - 1
                activeTimerRemainingSec = next
                if (prev > 0 && next <= 0 && !isAlarmPlaying) {
                    runCatching {
                        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        val rt = RingtoneManager.getRingtone(context, alarmUri)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            rt?.isLooping = true
                        }
                        rt?.play()
                        activeRingtone = rt
                        isAlarmPlaying = true
                    }
                }
            }
        }
    }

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
    val app = context.applicationContext as android.app.Application
    val chatViewModel = injectedChatViewModel ?: remember(currentReel.shortcode) {
        InNoteChatViewModel(app, currentReel.shortcode)
    }

    // Auto-transition UNREAD -> REVIEWED at most once per screen entry (never overwrites manual Unread/Tried/Archived)
    var hasAutoMarkedReviewed by rememberSaveable(currentReel.shortcode) { mutableStateOf(false) }
    LaunchedEffect(currentReel.shortcode, currentReel.processingState) {
        if (!hasAutoMarkedReviewed &&
            currentReel.processingState == "COMPLETED" &&
            currentReel.status.equals("UNREAD", ignoreCase = true)
        ) {
            hasAutoMarkedReviewed = true
            viewModel.autoMarkReviewedIfNeeded(currentReel)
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

    val sourcePlatform = remember(currentReel.sourcePlatform, currentReel.cleanUrl) {
        val fromDb = SourcePlatform.fromDb(currentReel.sourcePlatform)
        if (fromDb != SourcePlatform.INSTAGRAM) fromDb
        else PlatformUrlParser.parseSync(currentReel.cleanUrl)?.platform ?: SourcePlatform.INSTAGRAM
    }

    val allFrames: List<LightboxFrame> = remember(currentReel.thumbnailPath, keyMoments) {
        val coverPath = currentReel.thumbnailPath?.trim().orEmpty()
        buildList {
            keyMoments.forEach { moment ->
                val momentPath = moment.webpPath.trim()
                val isCoverFile = (coverPath.isNotEmpty() && momentPath == coverPath) ||
                    momentPath.endsWith("/thumb.webp", ignoreCase = true) ||
                    momentPath.endsWith("\\thumb.webp", ignoreCase = true)
                if (momentPath.isNotEmpty() && !isCoverFile && File(momentPath).exists()) {
                    val cleanLabel = moment.label.replace(Regex("^\\[\\d+:\\d{2}\\]\\s*"), "").trim()
                    add(
                        LightboxFrame(
                            imagePath = momentPath,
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
                            .padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(onClick = onNavigateBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Back",
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(22.dp)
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

                        // Right Cluster: Star, Copy, Icon-only Instagram, More (optically matched sizes)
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
                                    modifier = Modifier.size(20.dp)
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
                            val openPlatformDesc = when {
                                sourcePlatform.isYouTube() -> "Open in YouTube"
                                sourcePlatform == SourcePlatform.TIKTOK -> "Open in TikTok"
                                else -> "Open in Instagram"
                            }
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    openInSourceApp(
                                        context = context,
                                        platform = sourcePlatform,
                                        url = currentReel.cleanUrl.ifBlank { currentReel.originalUrl }
                                    )
                                },
                                modifier = Modifier
                                    .testTag("platform_open_button")
                                    .semantics { contentDescription = openPlatformDesc }
                            ) {
                                PlatformGlyphIcon(
                                    platform = sourcePlatform,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Box {
                                IconButton(onClick = { showMoreMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Outlined.MoreVert,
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
                                        text = { Text("Reel details", fontFamily = SavyorSansFamily) },
                                        leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(20.dp)) },
                                        onClick = {
                                            showMoreMenu = false
                                            showDetailsSheet = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share note", fontFamily = SavyorSansFamily) },
                                        leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(20.dp)) },
                                        onClick = {
                                            showMoreMenu = false
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            shareFormattedNote(context, currentReel, keyTakeaways, structuredContent, extractedResources)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Re-analyze reel", fontFamily = SavyorSansFamily) },
                                        leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(20.dp)) },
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
                                        leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(20.dp)) },
                                        onClick = {
                                            showMoreMenu = false
                                            showCategoryMenu = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Change status", fontFamily = SavyorSansFamily) },
                                        leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp)) },
                                        onClick = {
                                            showMoreMenu = false
                                            showStatusMenu = true
                                        }
                                    )
                                    HorizontalDivider(color = colors.hairlineSubtle, thickness = 0.5.dp)
                                    DropdownMenuItem(
                                        text = { Text("Delete reel", fontFamily = SavyorSansFamily, color = colors.errorFg) },
                                        leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = colors.errorFg, modifier = Modifier.size(20.dp)) },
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
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                // Editorial Headline & One Concise Meta Line
                item {
                    Column(modifier = Modifier.padding(horizontal = SavyorPageMargin)) {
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

                        Spacer(modifier = Modifier.height(10.dp))

                        val cleanUsername = currentReel.creatorUsername.trim().removePrefix("@")
                        val handleText = when {
                            cleanUsername.isNotBlank() -> "@$cleanUsername"
                            currentReel.creator.isNotBlank() -> "@${currentReel.creator.trim().removePrefix("@")}"
                            else -> ""
                        }
                        val savedDateText = remember(currentReel.createdAt) {
                            SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(currentReel.createdAt))
                        }
                        val statusUpper = currentReel.status.trim().uppercase()

                        // Row 1: Full creator username + saved date (never squished by status pills)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (handleText.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.surfaceCard,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onFilterByCreator(handleText.removePrefix("@"))
                                        }
                                ) {
                                    Text(
                                        text = handleText,
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Text(
                                    text = " · $savedDateText",
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 12.5.sp,
                                    color = colors.inkMuted,
                                    maxLines = 1
                                )
                            } else {
                                Text(
                                    text = "Saved $savedDateText",
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 12.5.sp,
                                    color = colors.inkMuted,
                                    maxLines = 1
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Row 2: Category pill + Status badge + Quick action pill
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.surfaceCard,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showCategoryMenu = true }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = currentReel.category,
                                            fontFamily = SavyorSansFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.inkSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Icon(
                                            Icons.Outlined.KeyboardArrowDown,
                                            contentDescription = "Change Category",
                                            tint = colors.inkMuted,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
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

                            val density = LocalDensity.current
                            var statusTriggerWidthPx by remember { mutableIntStateOf(0) }
                            val statusMenuWidthDp = with(density) { statusTriggerWidthPx.toDp() }.coerceAtLeast(86.dp)

                            Box {
                                StatusBadge(
                                    status = statusUpper,
                                    showDropdownArrow = true,
                                    modifier = Modifier
                                        .onGloballyPositioned { coords ->
                                            statusTriggerWidthPx = coords.size.width
                                        }
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            showStatusMenu = true
                                        }
                                )

                                DropdownMenu(
                                    expanded = showStatusMenu,
                                    onDismissRequest = { showStatusMenu = false },
                                    modifier = Modifier.width(statusMenuWidthDp)
                                ) {
                                    listOf("UNREAD", "REVIEWED", "TRIED", "ARCHIVED").forEach { st ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = st.lowercase().replaceFirstChar { it.uppercase() },
                                                    fontFamily = SavyorSansFamily,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                viewModel.updateStatus(st)
                                                showStatusMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            val isFailedReel = currentReel.processingState == "FAILED" ||
                                currentReel.status.equals("FAILED", ignoreCase = true)
                            if (!isFailedReel) {
                                val (quickLabel, quickNextStatus) = when (statusUpper) {
                                    "UNREAD" -> "Mark Reviewed" to "REVIEWED"
                                    "REVIEWED" -> "Mark Tried" to "TRIED"
                                    "TRIED" -> "Mark Unread" to "UNREAD"
                                    else -> "Mark Reviewed" to "REVIEWED"
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.surfaceCard,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.updateStatus(quickNextStatus)
                                            Toast.makeText(
                                                context,
                                                "Marked as ${quickNextStatus.lowercase().replaceFirstChar { it.uppercase() }}",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckCircle,
                                            contentDescription = quickLabel,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = quickLabel,
                                            fontFamily = SavyorSansFamily,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.inkSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(22.dp))
                    }
                }

                // Failed Reel Error Banner (when processing failed)
                val isFailedReel = currentReel.processingState == "FAILED" ||
                    currentReel.status.equals("FAILED", ignoreCase = true)
                if (isFailedReel) {
                    item {
                        val errorText = currentReel.errorMessage?.takeIf { it.isNotBlank() }
                            ?: "Processing failed. Tap Retry to re-run analysis."
                        val mentionsApiKey = ErrorMessageMapper.mapMessage(errorText).fixHint == ErrorFixHint.OPEN_SETTINGS ||
                            errorText.contains("API key", ignoreCase = true) ||
                            errorText.contains("Settings", ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.errorBg,
                            border = androidx.compose.foundation.BorderStroke(1.dp, colors.errorFg.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = SavyorPageMargin)
                                .padding(bottom = 20.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = colors.errorFg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Processing Failed",
                                        fontFamily = SavyorSansFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = colors.errorFg
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = errorText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.reanalyzeReel {
                                                Toast.makeText(context, "Reel queued for retry", Toast.LENGTH_SHORT).show()
                                                onNavigateBack()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.errorFg,
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Retry", fontFamily = SavyorSansFamily, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                                    }
                                    if (mentionsApiKey) {
                                        OutlinedButton(
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onNavigateToSettings()
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Outlined.Settings, contentDescription = null, tint = colors.inkPrimary, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Open Settings", fontFamily = SavyorSansFamily, fontSize = 12.5.sp, color = colors.inkPrimary)
                                        }
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    TextButton(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            showDeleteDialog = true
                                        }
                                    ) {
                                        Text("Delete", fontFamily = SavyorSansFamily, fontSize = 12.5.sp, color = colors.errorFg)
                                    }
                                }
                            }
                        }
                    }
                }

                // 1. Summary
                item {
                    Column(modifier = Modifier.padding(horizontal = SavyorPageMargin)) {
                        Text(
                            text = "Summary",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = currentReel.summary.ifBlank { "No summary available." },
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.inkPrimary
                        )
                        Spacer(modifier = Modifier.height(22.dp))
                    }
                }

                // 2. Key Takeaways
                if (keyTakeaways.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(horizontal = SavyorPageMargin)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Key takeaways",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.inkMuted
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.surfaceCard,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val joined = keyTakeaways.joinToString("\n") { "• $it" }
                                            clipboard.setPrimaryClip(ClipData.newPlainText("Key Takeaways", joined))
                                            Toast.makeText(context, "All takeaways copied", Toast.LENGTH_SHORT).show()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "Copy all takeaways",
                                            tint = colors.inkMuted,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = "Copy all",
                                            fontFamily = SavyorSansFamily,
                                            fontSize = 11.sp,
                                            color = colors.inkSecondary
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            keyTakeaways.forEach { takeaway ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 5.dp, horizontal = 4.dp),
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
                                        color = colors.inkPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(22.dp))
                        }
                    }
                }

                // 3. Visual Moments Strip (for IG/TikTok with extracted frames) OR YouTube Key Moment Timestamp Chips
                if (allFrames.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(bottom = 22.dp)) {
                            Text(
                                text = "Visual moments (${allFrames.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                                modifier = Modifier.padding(horizontal = SavyorPageMargin, vertical = 6.dp)
                            )

                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = SavyorPageMargin),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                } else if (sourcePlatform.isYouTube() && keyMoments.isNotEmpty()) {
                    item {
                        val youtubeId = remember(currentReel.cleanUrl, currentReel.shortcode) {
                            PlatformUrlParser.extractYouTubeIdFromUrl(currentReel.cleanUrl)
                                ?: currentReel.shortcode.removePrefix("yt_")
                        }
                        YouTubeTimestampMomentsRow(
                            keyMoments = keyMoments,
                            onJumpToTimestamp = { tsSec ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                openYouTubeAtTimestamp(context, youtubeId, tsSec)
                            }
                        )
                    }
                }

                // 4. Links (moved ABOVE notes, good to know, and visual memory cue)
                if (extractedResources.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(bottom = 22.dp)) {
                            Text(
                                text = "Links (${extractedResources.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                                modifier = Modifier.padding(horizontal = SavyorPageMargin)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LinksTabContent(
                                extractedResources = extractedResources,
                                onSummarizeLink = { resource ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showAssistantSheet = true
                                    chatViewModel.requestSummarizeSingleLink(
                                        reel = currentReel,
                                        resources = extractedResources,
                                        structured = structuredContent,
                                        url = resource.url,
                                        name = resource.name
                                    )
                                }
                            )
                        }
                    }
                }

                // 5. Note Template, Identified Products, Good to know, optional Usage reminders & My note
                item {
                    NotesBodyContent(
                        reel = currentReel,
                        structuredContent = structuredContent,
                        caveats = caveats,
                        showUseWhenCues = showUseWhenCues,
                        checkedItems = checkedItems,
                        onToggleChecked = { key -> viewModel.toggleCheckedItem(key) },
                        onStartFocusMode = { showFocusMode = true },
                        activeTimerKey = activeTimerKey,
                        onStartStepTimer = { key, label, sec -> startStepTimer(key, label, sec) },
                        isEditingMyNote = isEditingMyNote,
                        myNoteDraft = myNoteDraft,
                        onStartEditingMyNote = {
                            myNoteDraft = currentReel.userNote
                            isEditingMyNote = true
                        },
                        onDraftChange = { myNoteDraft = it }
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                }

                // 6. Smart Compact Transcript (never a giant Word doc)
                if (currentReel.transcript.isNotBlank() || !currentReel.originalTranscript.isNullOrBlank()) {
                    item {
                        SmartTranscriptSection(reel = currentReel)
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }

                // 7. Related Reels at the bottom of notes (Visual memory cue stays indexed in DB/FTS without cluttering UI)
                if (relatedReels.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(bottom = 32.dp)) {
                            Text(
                                text = "Related reels",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                                modifier = Modifier.padding(horizontal = SavyorPageMargin)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = SavyorPageMargin),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(relatedReels, key = { it.shortcode }) { related ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = colors.surfaceCard,
                                        modifier = Modifier
                                            .width(196.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .savyorCardBorder(RoundedCornerShape(14.dp))
                                            .clickable { onNavigateToRelatedReel(related.shortcode) }
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = related.title.ifBlank { related.category },
                                                style = MaterialTheme.typography.titleMedium,
                                                color = colors.inkPrimary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            val relHandle = related.creatorUsername.ifBlank { related.creator }.trim().removePrefix("@")
                                            Text(
                                                text = buildString {
                                                    if (relHandle.isNotBlank()) {
                                                        append("@$relHandle · ")
                                                    }
                                                    append(related.category)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.inkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (currentReel.visualMemory.isBlank()) {
                    item {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }

        // Floating Active Step Timer Pill (opposite Ask button; counts into negative when expired)
        AnimatedVisibility(
            visible = activeTimerKey != null && !isEditingMyNote,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f),
            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.92f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = SavyorPageMargin, bottom = 18.dp)
        ) {
            ActiveStepTimerPill(
                label = activeTimerLabel,
                remainingSec = activeTimerRemainingSec,
                isRunning = activeTimerRunning,
                isAlarmPlaying = isAlarmPlaying,
                onTogglePause = { activeTimerRunning = !activeTimerRunning },
                onStopAlarm = { stopTimerAlarm() },
                onDismiss = {
                    stopTimerAlarm()
                    activeTimerRunning = false
                    activeTimerKey = null
                }
            )
        }

        // Quiet Matte "Ask" pill button (scoped strictly to the open note)
        AnimatedVisibility(
            visible = !isEditingMyNote && currentReel.processingState == "COMPLETED",
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f),
            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.92f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = SavyorPageMargin, bottom = 18.dp)
        ) {
            Surface(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showAssistantSheet = true
                },
                shape = RoundedCornerShape(22.dp),
                color = colors.ctaBg,
                shadowElevation = 4.dp,
                modifier = Modifier.testTag("ask_assistant_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = colors.ctaFg,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Ask",
                        fontFamily = SavyorSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.5.sp,
                        color = colors.ctaFg
                    )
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
                                focusManager.clearFocus()
                                keyboardController?.hide()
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
                                focusManager.clearFocus()
                                keyboardController?.hide()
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

    if (showAssistantSheet) {
        InNoteAssistantSheet(
            reel = currentReel,
            extractedResources = extractedResources,
            structuredContent = structuredContent,
            chatViewModel = chatViewModel,
            onDismiss = { showAssistantSheet = false }
        )
    }

    viewingFrameIndex?.let { initialIndex ->
        FullscreenLightboxDialog(
            frames = allFrames,
            initialIndex = initialIndex,
            onDismiss = { viewingFrameIndex = null }
        )
    }

    if (showFocusMode && structuredContent != null) {
        FocusModeDialog(
            title = currentReel.title.ifBlank { currentReel.category },
            content = structuredContent,
            checkedItems = checkedItems,
            onToggleChecked = { key -> viewModel.toggleCheckedItem(key) },
            activeTimerKey = activeTimerKey,
            activeTimerLabel = activeTimerLabel,
            activeTimerRemainingSec = activeTimerRemainingSec,
            activeTimerRunning = activeTimerRunning,
            isAlarmPlaying = isAlarmPlaying,
            onStartStepTimer = { key, label, sec -> startStepTimer(key, label, sec) },
            onToggleTimerPause = { activeTimerRunning = !activeTimerRunning },
            onStopAlarm = { stopTimerAlarm() },
            onDismissTimer = {
                stopTimerAlarm()
                activeTimerRunning = false
                activeTimerKey = null
            },
            onMarkTried = {
                viewModel.updateStatus("TRIED")
                showFocusMode = false
                Toast.makeText(context, "Marked as Tried", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showFocusMode = false }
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

    if (showDetailsSheet) {
        val fullSavedDate = remember(currentReel.createdAt) {
            SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()).format(Date(currentReel.createdAt))
        }
        val languageValue = if (currentReel.sourceLanguage.isNotBlank() &&
            !currentReel.sourceLanguage.equals("English", ignoreCase = true)
        ) {
            "${currentReel.sourceLanguage} → English"
        } else {
            currentReel.sourceLanguage.ifBlank { "English" }
        }
        ModalBottomSheet(
            onDismissRequest = { showDetailsSheet = false },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            containerColor = colors.surfaceElevated,
            scrimColor = Color.Black.copy(alpha = 0.45f),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 12.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.inkMuted.copy(alpha = 0.35f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = SavyorPageMargin)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Reel details",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.inkPrimary
                )
                HorizontalDivider(color = colors.hairlineSubtle, thickness = 0.5.dp)
                DetailInfoRow("Language", languageValue)
                DetailInfoRow("Topic", currentReel.category)
                DetailInfoRow("Saved", fullSavedDate)
                if (currentReel.creatorUsername.isNotBlank() || currentReel.creator.isNotBlank()) {
                    val creatorVal = if (currentReel.creatorUsername.isNotBlank()) {
                        "@${currentReel.creatorUsername.removePrefix("@")}"
                    } else {
                        "@${currentReel.creator.removePrefix("@")}"
                    }
                    DetailInfoRow("Creator", creatorVal)
                }
                DetailInfoRow("Shortcode", currentReel.shortcode)
            }
        }
    }
}

@Composable
private fun DetailInfoRow(label: String, value: String) {
    val colors = LocalSavyorColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted
        )
        Text(
            text = value,
            fontFamily = SavyorSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.5.sp,
            color = colors.inkPrimary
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
            .width(105.dp)
            .springPressClickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(10.dp))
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
        }

        Spacer(modifier = Modifier.height(5.dp))

        Text(
            text = frame.badgeText,
            fontFamily = SavyorSansFamily,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = colors.inkMuted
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
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close Lightbox",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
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
private fun NotesBodyContent(
    reel: ReelEntity,
    structuredContent: StructuredContent?,
    caveats: List<String>,
    showUseWhenCues: Boolean,
    checkedItems: Set<String>,
    onToggleChecked: (String) -> Unit,
    onStartFocusMode: () -> Unit,
    activeTimerKey: String? = null,
    onStartStepTimer: (key: String, label: String, seconds: Int) -> Unit = { _, _, _ -> },
    isEditingMyNote: Boolean,
    myNoteDraft: String,
    onStartEditingMyNote: () -> Unit,
    onDraftChange: (String) -> Unit
) {
    val colors = LocalSavyorColors.current

    Column(modifier = Modifier.padding(horizontal = SavyorPageMargin)) {
        // Structured Note Template
        structuredContent?.let { content ->
            StructuredContentView(
                content = content,
                checkedItems = checkedItems,
                onToggleChecked = onToggleChecked,
                onStartFocusMode = onStartFocusMode,
                activeTimerKey = activeTimerKey,
                onStartStepTimer = onStartStepTimer
            )
            Spacer(modifier = Modifier.height(22.dp))
        }

        // Optional quick context cue (hidden by default unless enabled in Settings)
        if (showUseWhenCues && reel.useWhen.isNotBlank()) {
            val cleanUseWhen = reel.useWhen.replace(
                Regex("^(Use when:|Use when|Refer to this note when:?|Refer to this note when)\\s*", RegexOption.IGNORE_CASE),
                ""
            ).trim()
            Surface(
                shape = RoundedCornerShape(SavyorCardRadius),
                color = colors.surfaceCard,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "When to use",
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

        // Personal "My note" hairline text field at the bottom of Notes content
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
private fun SmartTranscriptSection(reel: ReelEntity) {
    var showOriginal by remember { mutableStateOf(false) }
    var isExpanded by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val colors = LocalSavyorColors.current

    val activeTranscript = remember(showOriginal, reel.transcript, reel.originalTranscript) {
        if (showOriginal && !reel.originalTranscript.isNullOrBlank()) {
            reel.originalTranscript
        } else {
            reel.transcript
        }.trim()
    }

    val lines = remember(activeTranscript) {
        activeTranscript.lines().map { it.trim() }.filter { it.isNotBlank() }
    }
    val isLong = lines.size > 4 || activeTranscript.length > 240

    Column(modifier = Modifier.padding(horizontal = SavyorPageMargin)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Transcript",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )
                if (lines.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.surfaceRecessed
                    ) {
                        Text(
                            text = "${lines.size} ${if (lines.size == 1) "line" else "lines"}",
                            fontFamily = SavyorSansFamily,
                            fontSize = 10.5.sp,
                            color = colors.inkMuted,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!reel.originalTranscript.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceRecessed
                    ) {
                        Row(modifier = Modifier.padding(2.dp)) {
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showOriginal = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (!showOriginal) colors.ctaBg else Color.Transparent
                            ) {
                                Text(
                                    text = "EN",
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (!showOriginal) colors.ctaFg else colors.inkSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showOriginal = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (showOriginal) colors.ctaBg else Color.Transparent
                            ) {
                                Text(
                                    text = reel.sourceLanguage.take(10),
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (showOriginal) colors.ctaFg else colors.inkSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                if (activeTranscript.isNotBlank()) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Transcript", activeTranscript))
                            Toast.makeText(context, "Transcript copied", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy transcript",
                            tint = colors.inkMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            color = colors.surfaceCard,
            shape = RoundedCornerShape(SavyorCardRadius),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                val visibleLines = if (isExpanded || !isLong) lines else lines.take(3)
                val scrollModifier = if (isExpanded && isLong) {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState())
                } else {
                    Modifier.fillMaxWidth()
                }

                Column(
                    modifier = scrollModifier,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (visibleLines.isEmpty()) {
                        Text(
                            text = "No transcript available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted
                        )
                    } else {
                        visibleLines.forEach { line ->
                            val tsMatch = remember(line) {
                                Regex("""^\[(\d+:\d{2})\]\s*(.*)$""").find(line)
                            }
                            if (tsMatch != null) {
                                val ts = tsMatch.groupValues[1]
                                val spoken = tsMatch.groupValues[2]
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(5.dp),
                                        color = colors.surfaceRecessed,
                                        modifier = Modifier.padding(top = 2.dp)
                                    ) {
                                        Text(
                                            text = ts,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.5.sp,
                                            color = colors.inkMuted,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    Text(
                                        text = spoken,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkPrimary,
                                        maxLines = if (!isExpanded && isLong) 2 else Int.MAX_VALUE,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            } else {
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.inkPrimary,
                                    maxLines = if (!isExpanded && isLong) 3 else Int.MAX_VALUE,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (isLong) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = colors.hairlineSubtle, thickness = 0.5.dp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                isExpanded = !isExpanded
                            }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isExpanded) "Collapse transcript" else "Show full transcript (${lines.size} lines)",
                            fontFamily = SavyorSansFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkSecondary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (isExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LinksTabContent(
    extractedResources: List<ExtractedResource>,
    onSummarizeLink: (ExtractedResource) -> Unit = {}
) {
    val context = LocalContext.current
    val colors = LocalSavyorColors.current
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier.padding(horizontal = SavyorPageMargin),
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

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (resource.url.startsWith("http", ignoreCase = true)) {
                                Surface(
                                    onClick = { onSummarizeLink(resource) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.surfaceRecessed,
                                    modifier = Modifier.testTag("summarize_link_button")
                                ) {
                                    Text(
                                        text = "Summarize",
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.inkPrimary,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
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
}

private val LEADING_LIST_NUMBER_REGEX = Regex("""^\s*(?:\(?\d+[\.\)\:\-]|•|-|\*)\s+""")

internal fun stripLeadingListPrefix(raw: String): String {
    var current = raw.trim()
    while (true) {
        val next = current.replaceFirst(LEADING_LIST_NUMBER_REGEX, "").trim()
        if (next == current) break
        current = next
    }
    return current
}

private fun humanNoteTypeTitle(raw: String): String {
    return when (raw.trim().lowercase()) {
        "recipe" -> "Recipe"
        "tutorial" -> "Steps"
        "code", "code_setup" -> "Commands & code"
        "workout" -> "Workout plan"
        "listicle", "recommendations" -> "Recommendations"
        "product_review" -> "Review notes"
        "concept_breakdown" -> "Key concepts"
        "travel_guide" -> "Places & itinerary"
        "action_items" -> "Action items"
        "general", "" -> "Structured notes"
        else -> raw.trim().replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }
}

@Composable
fun StructuredContentView(
    content: StructuredContent,
    checkedItems: Set<String> = emptySet(),
    onToggleChecked: (String) -> Unit = {},
    onStartFocusMode: (() -> Unit)? = null,
    activeTimerKey: String? = null,
    onStartStepTimer: (key: String, label: String, seconds: Int) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = LocalSavyorColors.current

    val hasFocusSteps = !content.steps.isNullOrEmpty() ||
        !content.ingredients.isNullOrEmpty() ||
        !content.exercises.isNullOrEmpty() ||
        !content.items.isNullOrEmpty() ||
        !content.commands.isNullOrEmpty()

    Column {
        if (hasFocusSteps && onStartFocusMode != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = humanNoteTypeTitle(content.noteType),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.ctaBg,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onStartFocusMode()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = colors.ctaFg,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Focus Mode",
                            fontFamily = SavyorSansFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.ctaFg
                        )
                    }
                }
            }
        } else {
            Text(
                text = humanNoteTypeTitle(content.noteType),
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkMuted
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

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
                val checkKey = "ing:$idx"
                val isChecked = checkKey in checkedItems
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleChecked(checkKey)
                        }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CheckableItemBox(checked = isChecked)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = ing.item,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        color = if (isChecked) colors.inkMuted else colors.inkPrimary,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    if (ing.quantity.isNotBlank()) {
                        Text(
                            text = ing.quantity,
                            fontFamily = SavyorSansFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isChecked) colors.inkMuted else colors.inkSecondary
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
                val checkKey = "step:${step.stepNumber}"
                val isChecked = checkKey in checkedItems
                val waitSec = remember(step.instruction) { StepTimerParser.extractWaitSeconds(step.instruction) }
                val isTimerActiveForStep = activeTimerKey == checkKey
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleChecked(checkKey)
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(modifier = Modifier.padding(top = 2.dp)) {
                        CheckableItemBox(checked = isChecked)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "${step.stepNumber}. ${stripLeadingListPrefix(step.instruction)}",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        color = if (isChecked) colors.inkMuted else colors.inkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (waitSec != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isTimerActiveForStep) colors.ctaBg else colors.surfaceCard,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onStartStepTimer(checkKey, "Step ${step.stepNumber}", waitSec)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Timer,
                                    contentDescription = "Start ${StepTimerParser.formatCompactDurationBadge(waitSec)} timer",
                                    tint = if (isTimerActiveForStep) colors.ctaFg else colors.inkPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = StepTimerParser.formatCompactDurationBadge(waitSec),
                                    fontFamily = SavyorMonoFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isTimerActiveForStep) colors.ctaFg else colors.inkPrimary
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        if (!content.exercises.isNullOrEmpty()) {
            Text("Exercises", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            content.exercises.forEachIndexed { idx, exercise ->
                val checkKey = "ex:$idx"
                val isChecked = checkKey in checkedItems
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleChecked(checkKey)
                        }
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(modifier = Modifier.padding(top = 2.dp)) {
                        CheckableItemBox(checked = isChecked)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "${idx + 1}. ${stripLeadingListPrefix(exercise)}",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        color = if (isChecked) colors.inkMuted else colors.inkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }

        if (!content.commands.isNullOrEmpty()) {
            Text("Commands", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = colors.inkPrimary)
            Spacer(modifier = Modifier.height(6.dp))
            content.commands.forEachIndexed { idx, cmd ->
                val checkKey = "cmd:$idx"
                val isChecked = checkKey in checkedItems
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
                        Box(
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleChecked(checkKey)
                                }
                        ) {
                            CheckableItemBox(checked = isChecked, onDarkSurface = true)
                        }
                        Text(
                            text = cmd,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None,
                            color = if (isChecked) Color(0xFF8A9490) else Color(0xFF4CC99B),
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
            content.items.forEachIndexed { idx, item ->
                val checkKey = "item:$idx"
                val isChecked = checkKey in checkedItems
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleChecked(checkKey)
                        }
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(modifier = Modifier.padding(top = 2.dp)) {
                        CheckableItemBox(checked = isChecked)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "${idx + 1}. ${stripLeadingListPrefix(item)}",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        color = if (isChecked) colors.inkMuted else colors.inkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (!content.commentInsights.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Community alternatives & tips",
                fontFamily = SavyorSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = colors.inkPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                content.commentInsights.forEach { insight ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                            text = insight,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (!content.identifiedProducts.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Identified products",
                fontFamily = SavyorSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = colors.inkPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content.identifiedProducts.forEach { prod ->
                    val isForSure = prod.confidence.equals("FOR_SURE", ignoreCase = true)
                    val badgeBg = if (isForSure) colors.triedBg else colors.reviewedBg
                    val badgeFg = if (isForSure) colors.triedFg else colors.reviewedFg
                    val badgeLabel = if (isForSure) "For sure" else "Maybe"
                    val targetUrl = prod.searchUrl.ifBlank {
                        "https://www.google.com/search?q=${Uri.encode(prod.name)}"
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceCard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                                }
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = prod.name,
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = colors.inkPrimary,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = badgeBg
                                ) {
                                    Text(
                                        text = badgeLabel,
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = badgeFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (prod.reason.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = prod.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun NumberedListItem(
    number: Int,
    text: String,
    verticalPadding: androidx.compose.ui.unit.Dp = 5.dp
) {
    val colors = LocalSavyorColors.current
    val firstLineHeightDp = with(LocalDensity.current) { 23.sp.toDp() }
    val alignedBodyStyle = MaterialTheme.typography.bodyLarge.copy(
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None
        )
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = verticalPadding),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(end = 12.dp)
                .height(firstLineHeightDp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceCard)
                    .testTag("numbered_badge_$number"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$number",
                    style = TextStyle(
                        fontFamily = SavyorSansFamily,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.inkPrimary,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    )
                )
            }
        }
        Text(
            text = text,
            style = alignedBodyStyle,
            color = colors.inkPrimary,
            modifier = Modifier.weight(1f)
        )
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
                steps.forEach { appendLine("${it.stepNumber}. ${stripLeadingListPrefix(it.instruction)}") }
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
                items.forEachIndexed { i, it -> appendLine("${i + 1}. ${stripLeadingListPrefix(it)}") }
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

@OptIn(ExperimentalFoundationApi::class)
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
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val shape = RoundedCornerShape(12.dp)

    var textFieldValue by remember(isEditing) {
        mutableStateOf(
            TextFieldValue(
                text = draftText,
                selection = TextRange(draftText.length)
            )
        )
    }

    LaunchedEffect(draftText) {
        if (textFieldValue.text != draftText) {
            textFieldValue = TextFieldValue(
                text = draftText,
                selection = TextRange(draftText.length)
            )
        }
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            delay(80L)
            runCatching { bringIntoViewRequester.bringIntoView() }
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoViewRequester)
            .clip(shape)
            .border(
                width = 0.8.dp,
                color = if (isEditing) colors.borderFocus else colors.hairlineSubtle,
                shape = shape
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (!isEditing) {
                    onStartEditing()
                } else {
                    runCatching { focusRequester.requestFocus() }
                    keyboardController?.show()
                }
            }
            .padding(14.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = colors.inkMuted,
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
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (isEditing) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (textFieldValue.text.isEmpty()) {
                        Text(
                            text = "Add personal observations, recipe tweaks, or action items...",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted
                        )
                    }
                    BasicTextField(
                        value = textFieldValue,
                        onValueChange = { updated ->
                            textFieldValue = updated
                            onDraftChange(updated.text)
                        },
                        textStyle = TextStyle(
                            fontFamily = SavyorSansFamily,
                            fontSize = 14.5.sp,
                            lineHeight = 21.sp,
                            color = colors.inkPrimary
                        ),
                        cursorBrush = SolidColor(colors.inkPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .focusRequester(focusRequester)
                    )
                }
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
private fun YouTubeTimestampMomentsRow(
    keyMoments: List<KeyMomentWithImage>,
    onJumpToTimestamp: (Int) -> Unit
) {
    val colors = LocalSavyorColors.current
    Column(modifier = Modifier.padding(bottom = 22.dp)) {
        Text(
            text = "Key moments (${keyMoments.size})",
            style = MaterialTheme.typography.labelSmall,
            color = colors.inkMuted,
            modifier = Modifier.padding(horizontal = SavyorPageMargin, vertical = 6.dp)
        )
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("youtube_timestamp_chips"),
            contentPadding = PaddingValues(horizontal = SavyorPageMargin),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(keyMoments) { _, moment ->
                val tsFormatted = formatYouTubeChipTimestamp(moment.timestampSec)
                val cleanLabel = moment.label.replace(Regex("^\\[\\d+:\\d{2}\\]\\s*"), "").trim()
                val chipText = if (cleanLabel.isNotBlank()) "$tsFormatted · $cleanLabel" else tsFormatted
                Surface(
                    onClick = { onJumpToTimestamp(moment.timestampSec) },
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCard
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = "Jump to $tsFormatted",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = chipText,
                            fontFamily = SavyorSansFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

internal fun formatYouTubeChipTimestamp(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val hrs = safe / 3600
    val mins = (safe % 3600) / 60
    val secs = safe % 60
    return if (hrs > 0) "%d:%02d:%02d".format(hrs, mins, secs) else "%02d:%02d".format(mins, secs)
}

@Composable
private fun PlatformGlyphIcon(
    platform: SourcePlatform,
    tint: Color,
    modifier: Modifier = Modifier
) {
    when {
        platform.isYouTube() -> YouTubeGlyphIcon(tint = tint, modifier = modifier)
        platform == SourcePlatform.TIKTOK -> TikTokGlyphIcon(tint = tint, modifier = modifier)
        else -> InstagramGlyphIcon(tint = tint, modifier = modifier)
    }
}

@Composable
private fun YouTubeGlyphIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.testTag("icon_youtube")) {
        val w = size.width
        val h = size.height
        val rectTop = h * 0.16f
        val rectH = h * 0.68f
        val strokeW = size.minDimension * 0.085f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.06f, rectTop),
            size = Size(w * 0.88f, rectH),
            cornerRadius = CornerRadius(w * 0.22f, w * 0.22f),
            style = Stroke(width = strokeW)
        )
        val tri = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.42f, h * 0.36f)
            lineTo(w * 0.66f, h * 0.50f)
            lineTo(w * 0.42f, h * 0.64f)
            close()
        }
        drawPath(path = tri, color = tint)
    }
}

@Composable
private fun TikTokGlyphIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.testTag("icon_tiktok")) {
        val w = size.width
        val h = size.height
        val strokeW = size.minDimension * 0.105f
        // Stem
        drawLine(
            color = tint,
            start = Offset(w * 0.56f, h * 0.14f),
            end = Offset(w * 0.56f, h * 0.68f),
            strokeWidth = strokeW,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        // Top flag curve
        val flag = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.56f, h * 0.16f)
            quadraticBezierTo(w * 0.64f, h * 0.34f, w * 0.82f, h * 0.34f)
        }
        drawPath(
            path = flag,
            color = tint,
            style = Stroke(width = strokeW, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        )
        // Note loop at bottom-left
        drawArc(
            color = tint,
            startAngle = 35f,
            sweepAngle = 295f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.52f),
            size = Size(w * 0.36f, h * 0.34f),
            style = Stroke(width = strokeW, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        )
    }
}

@Composable
private fun InstagramGlyphIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.testTag("icon_instagram")) {
        val outerPad = size.minDimension * 0.085f
        val boxSide = size.minDimension - (outerPad * 2f)
        val strokeWidth = size.minDimension * 0.085f
        val inset = outerPad + strokeWidth / 2f
        val corner = boxSide * 0.28f
        drawRoundRect(
            color = tint,
            topLeft = Offset(inset, inset),
            size = Size(boxSide - strokeWidth, boxSide - strokeWidth),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = strokeWidth)
        )
        drawCircle(
            color = tint,
            radius = boxSide * 0.22f,
            style = Stroke(width = strokeWidth)
        )
        drawCircle(
            color = tint,
            radius = boxSide * 0.065f,
            center = Offset(outerPad + boxSide * 0.74f, outerPad + boxSide * 0.26f)
        )
    }
}

private fun openYouTubeAtTimestamp(context: Context, videoId: String, timestampSec: Int) {
    val url = PlatformUrlParser.youtubeDeepLinkUrl(videoId, timestampSec)
    openInSourceApp(context, SourcePlatform.YOUTUBE_VIDEO, url)
}

private fun openInSourceApp(context: Context, platform: SourcePlatform, url: String) {
    val clean = url.trim()
    if (clean.isEmpty()) return
    val uri = Uri.parse(clean)
    val preferredPackages = when {
        platform.isYouTube() -> listOf("com.google.android.youtube")
        platform == SourcePlatform.TIKTOK -> listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
        else -> listOf("com.instagram.android")
    }
    for (pkg in preferredPackages) {
        val pkgIntent = Intent(Intent.ACTION_VIEW, uri).apply { setPackage(pkg) }
        val launched = runCatching { context.startActivity(pkgIntent); true }.getOrDefault(false)
        if (launched) return
    }
    try {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), "Open video in"))
    } catch (_: Exception) {
        Toast.makeText(context, "No app available to open link", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun CheckableItemBox(
    checked: Boolean,
    onDarkSurface: Boolean = false
) {
    val colors = LocalSavyorColors.current
    val borderColor = when {
        checked -> if (onDarkSurface) Color(0xFF4CC99B) else colors.ctaBg
        onDarkSurface -> Color(0xFF71717A)
        else -> colors.inkMuted.copy(alpha = 0.6f)
    }
    val fillColor = when {
        checked -> if (onDarkSurface) Color(0xFF4CC99B) else colors.ctaBg
        else -> Color.Transparent
    }
    val checkTint = if (onDarkSurface) Color(0xFF0D0D0F) else colors.ctaFg
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(fillColor)
            .border(1.5.dp, borderColor, RoundedCornerShape(5.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "Checked",
                tint = checkTint,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun ActiveStepTimerPill(
    label: String,
    remainingSec: Int,
    isRunning: Boolean,
    isAlarmPlaying: Boolean,
    onTogglePause: () -> Unit,
    onStopAlarm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSavyorColors.current
    val isExpired = remainingSec <= 0
    val bg = if (isExpired) colors.errorBg else colors.surfaceElevated
    val fg = if (isExpired) colors.errorFg else colors.inkPrimary
    val border = if (isExpired) colors.errorFg.copy(alpha = 0.45f) else colors.borderSubtle

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = bg,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, border),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isAlarmPlaying) Icons.Outlined.NotificationsActive else Icons.Outlined.Timer,
                contentDescription = "Step Timer",
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
            Column {
                Text(
                    text = StepTimerParser.formatCountdown(remainingSec),
                    fontFamily = SavyorMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = fg
                )
                if (label.isNotBlank()) {
                    Text(
                        text = if (isExpired) "$label · Time's up" else label,
                        fontFamily = SavyorSansFamily,
                        fontSize = 10.5.sp,
                        color = if (isExpired) fg else colors.inkMuted,
                        maxLines = 1
                    )
                }
            }
            if (isAlarmPlaying) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.errorFg,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onStopAlarm)
                ) {
                    Text(
                        text = "Stop",
                        fontFamily = SavyorSansFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            } else {
                IconButton(onClick = onTogglePause, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = if (isRunning) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (isRunning) "Pause timer" else "Resume timer",
                        tint = fg,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Dismiss timer",
                    tint = colors.inkMuted,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

private data class FocusStepItem(
    val key: String,
    val sectionLabel: String,
    val text: String,
    val secondaryText: String = "",
    val waitSeconds: Int? = null
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FocusModeDialog(
    title: String,
    content: StructuredContent,
    checkedItems: Set<String>,
    onToggleChecked: (String) -> Unit,
    activeTimerKey: String? = null,
    activeTimerLabel: String = "",
    activeTimerRemainingSec: Int = 0,
    activeTimerRunning: Boolean = false,
    isAlarmPlaying: Boolean = false,
    onStartStepTimer: (String, String, Int) -> Unit = { _, _, _ -> },
    onToggleTimerPause: () -> Unit = {},
    onStopAlarm: () -> Unit = {},
    onDismissTimer: () -> Unit = {},
    onMarkTried: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val scope = rememberCoroutineScope()

    val focusSteps = remember(content) {
        buildList {
            content.ingredients?.forEachIndexed { idx, ing ->
                add(FocusStepItem("ing:$idx", "INGREDIENT", ing.item, ing.quantity))
            }
            content.steps?.forEach { step ->
                val clean = stripLeadingListPrefix(step.instruction)
                add(
                    FocusStepItem(
                        key = "step:${step.stepNumber}",
                        sectionLabel = "STEP ${step.stepNumber}",
                        text = clean,
                        waitSeconds = StepTimerParser.extractWaitSeconds(step.instruction)
                    )
                )
            }
            content.exercises?.forEachIndexed { idx, ex ->
                add(FocusStepItem("ex:$idx", "EXERCISE ${idx + 1}", stripLeadingListPrefix(ex)))
            }
            content.commands?.forEachIndexed { idx, cmd ->
                add(FocusStepItem("cmd:$idx", "COMMAND ${idx + 1}", cmd))
            }
            content.items?.forEachIndexed { idx, item ->
                add(FocusStepItem("item:$idx", "ITEM ${idx + 1}", stripLeadingListPrefix(item)))
            }
        }
    }

    if (focusSteps.isEmpty()) {
        onDismiss()
        return
    }

    val pagerState = rememberPagerState(pageCount = { focusSteps.size })

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogWindow = (androidx.compose.ui.platform.LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bgCanvas)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "FOCUS MODE · SCREEN ON",
                        fontFamily = SavyorMonoFamily,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.inkMuted,
                        letterSpacing = 0.8.sp
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Exit Focus Mode", tint = colors.inkPrimary)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { (pagerState.currentPage + 1).toFloat() / focusSteps.size.toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
                color = colors.ctaBg,
                trackColor = colors.surfaceRecessed
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                val step = focusSteps[page]
                val isChecked = step.key in checkedItems
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = "${step.sectionLabel} · ${page + 1} / ${focusSteps.size}",
                        fontFamily = SavyorMonoFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.inkMuted,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = step.text,
                        fontFamily = SavyorSansFamily,
                        fontSize = 24.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (isChecked) colors.inkMuted else colors.inkPrimary
                    )
                    if (step.secondaryText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = step.secondaryText,
                            fontFamily = SavyorMonoFamily,
                            fontSize = 16.sp,
                            color = colors.inkSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(26.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isChecked) colors.triedBg else colors.surfaceCard,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onToggleChecked(step.key) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CheckableItemBox(checked = isChecked)
                                Text(
                                    text = if (isChecked) "Done" else "Mark step done",
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isChecked) colors.triedFg else colors.inkPrimary
                                )
                            }
                        }

                        if (step.waitSeconds != null) {
                            val isActive = activeTimerKey == step.key
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isActive) colors.ctaBg else colors.surfaceCard,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        onStartStepTimer(step.key, step.sectionLabel, step.waitSeconds)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Timer,
                                        contentDescription = "Start step timer",
                                        tint = if (isActive) colors.ctaFg else colors.inkPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Start ${StepTimerParser.formatCompactDurationBadge(step.waitSeconds)}",
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isActive) colors.ctaFg else colors.inkPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (activeTimerKey != null) {
                ActiveStepTimerPill(
                    label = activeTimerLabel,
                    remainingSec = activeTimerRemainingSec,
                    isRunning = activeTimerRunning,
                    isAlarmPlaying = isAlarmPlaying,
                    onTogglePause = onToggleTimerPause,
                    onStopAlarm = onStopAlarm,
                    onDismiss = onDismissTimer,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            if (pagerState.currentPage > 0) {
                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                            }
                        }
                    },
                    enabled = pagerState.currentPage > 0,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Previous", fontFamily = SavyorSansFamily)
                }

                if (pagerState.currentPage < focusSteps.lastIndex) {
                    Button(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaFg),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Next Step", fontFamily = SavyorSansFamily, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = onMarkTried,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaFg),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mark Tried", fontFamily = SavyorSansFamily, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
