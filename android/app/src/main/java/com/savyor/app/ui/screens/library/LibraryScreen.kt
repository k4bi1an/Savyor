package com.savyor.app.ui.screens.library

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.savyor.app.data.local.entity.CategoryEntity
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.ErrorFixHint
import com.savyor.app.data.remote.ErrorMessageMapper
import com.savyor.app.data.remote.PlatformUrlParser
import com.savyor.app.ui.components.BulkImportSheet
import com.savyor.app.ui.components.springPressClickable
import com.savyor.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

private const val DROP_TARGET_TRASH = "__TRASH__"
private const val DROP_CAT_PREFIX = "__CAT__:"
private val GridCardScrimBrush = Brush.verticalGradient(
    0.42f to Color.Transparent,
    1.00f to Color.Black.copy(alpha = 0.78f)
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToManageCategories: () -> Unit = {},
    onNavigateToUpdate: () -> Unit = {},
    openSaveDialogRequested: Boolean = false,
    onConsumeOpenSaveDialog: () -> Unit = {}
) {
    val colors = LocalSavyorColors.current
    val categories by viewModel.categories.collectAsState()
    val baseFilteredReels by viewModel.baseFilteredReels.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val selectedStatus by viewModel.selectedStatus.collectAsState()
    val starredOnly by viewModel.starredOnly.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val viewMode by viewModel.viewMode.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()
    val dateFilter by viewModel.dateFilter.collectAsState()
    val selectedPlatform by viewModel.selectedPlatform.collectAsState()
    val pendingAppUpdate by viewModel.pendingAppUpdate.collectAsState()
    val isDownloadingAppUpdate by viewModel.isDownloadingAppUpdate.collectAsState()
    val appUpdateDownloadProgress by viewModel.appUpdateDownloadProgress.collectAsState()
    val pendingDeleteBanner by viewModel.pendingDeleteBanner.collectAsState()
    val discoveredImportItems by viewModel.discoveredImportItems.collectAsState()
    val bulkImportStatus by viewModel.bulkImportStatus.collectAsState()
    val failedReelsCount by viewModel.failedReelsCount.collectAsState()
    val selectedShortcodes by viewModel.selectedShortcodes.collectAsState()
    val libraryChatMessages by viewModel.libraryChatMessages.collectAsState()
    val isAskingLibrary by viewModel.isAskingLibrary.collectAsState()

    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var showAddSheet by remember { mutableStateOf(false) }
    var showBulkImportSheet by remember { mutableStateOf(false) }
    var showAddTopicDialog by remember { mutableStateOf(false) }
    var showCustomDatePicker by remember { mutableStateOf(false) }
    var isSearchFocused by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showAssistantSheet by remember { mutableStateOf(false) }
    var selectModeArmed by remember { mutableStateOf(false) }
    var showBatchCategoryDialog by remember { mutableStateOf(false) }
    var showBatchStatusDialog by remember { mutableStateOf(false) }

    val selectionMode = selectModeArmed || selectedShortcodes.isNotEmpty()
    LaunchedEffect(openSaveDialogRequested) {
        if (openSaveDialogRequested) {
            showAddSheet = true
            onConsumeOpenSaveDialog()
        }
    }
    BackHandler(enabled = selectionMode) {
        selectModeArmed = false
        viewModel.clearSelection()
    }

    val bulkImportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.discoverBulkImportFromUri(uri)
        }
    }

    // Silky drag-and-drop state
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var draggingReel by remember { mutableStateOf<ReelEntity?>(null) }
    var dragFingerInRoot by remember { mutableStateOf(Offset.Zero) }
    val dropTargetBounds = remember { mutableStateMapOf<String, Rect>() }
    var hoveredTargetKey by remember { mutableStateOf<String?>(null) }

    val smoothGhostFinger by animateOffsetAsState(
        targetValue = dragFingerInRoot,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "smooth_drag_ghost"
    )

    fun updateHoverForFinger(fingerInRoot: Offset) {
        val hit = dropTargetBounds.entries.firstOrNull { (key, rect) ->
            val inflated = if (key.startsWith(DROP_CAT_PREFIX)) {
                Rect(
                    left = rect.left - 48f,
                    top = rect.top - 10f,
                    right = rect.right + 64f,
                    bottom = rect.bottom + 10f
                )
            } else {
                rect.inflate(22f)
            }
            inflated.contains(fingerInRoot)
        }?.key
        if (hit != hoveredTargetKey) {
            if (hit != null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            hoveredTargetKey = hit
        }
    }

    fun startReelDrag(reel: ReelEntity, fingerInRoot: Offset) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        draggingReel = reel
        dragFingerInRoot = fingerInRoot
        hoveredTargetKey = null
    }

    fun moveReelDrag(delta: Offset) {
        dragFingerInRoot += delta
        updateHoverForFinger(dragFingerInRoot)
    }

    fun endReelDrag() {
        val dragged = draggingReel
        val target = hoveredTargetKey
        draggingReel = null
        hoveredTargetKey = null
        if (dragged != null && target != null) {
            if (target == DROP_TARGET_TRASH) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.softDeleteReel(dragged)
            } else if (target.startsWith(DROP_CAT_PREFIX)) {
                val categoryName = target.removePrefix(DROP_CAT_PREFIX)
                viewModel.moveReelToCategory(dragged, categoryName)
            }
        }
    }

    fun cancelReelDrag() {
        draggingReel = null
        hoveredTargetKey = null
    }

    BackHandler(enabled = draggingReel != null) {
        cancelReelDrag()
    }

    val isSearchActive = isSearchFocused || searchQuery.isNotEmpty()
    BackHandler(enabled = isSearchActive && draggingReel == null) {
        viewModel.setSearchQuery("")
        isSearchFocused = false
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    val searchFocusRequester = remember { FocusRequester() }
    val snackbarHostState = remember { SnackbarHostState() }
    val density = LocalDensity.current
    val tabScrollState = rememberScrollState()

    // Scrollable Row category tab strip + content-space drag-and-drop (never disposes offscreen tabs)
    var orderedCategories by remember { mutableStateOf(categories) }
    var draggingCategoryId by remember { mutableStateOf<Long?>(null) }
    var dragCatFingerViewportX by remember { mutableFloatStateOf(0f) }
    var draggedChipWidthPx by remember { mutableFloatStateOf(0f) }
    var dropCatInsertIndex by remember { mutableIntStateOf(-1) }
    var stripViewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var stripContentCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var stripViewportBoundsInRoot by remember { mutableStateOf<Rect?>(null) }
    val catChipContentSpans = remember { mutableStateMapOf<Long, CategoryChipSpan>() }
    val tabKeyContentSpans = remember { mutableStateMapOf<String, CategoryChipSpan>() }

    LaunchedEffect(categories, draggingCategoryId) {
        if (draggingCategoryId == null) {
            orderedCategories = categories
        }
    }

    // Gentle auto-scroll of category strip while dragging near left/right edges
    LaunchedEffect(draggingCategoryId) {
        while (draggingCategoryId != null) {
            val viewportWidth = stripViewportCoords?.size?.width?.toFloat() ?: 0f
            if (viewportWidth > 0f) {
                val edgeZone = with(density) { 56.dp.toPx() }
                val delta = when {
                    dragCatFingerViewportX > viewportWidth - edgeZone -> with(density) { 6.dp.toPx() }
                    dragCatFingerViewportX < edgeZone -> -with(density) { 6.dp.toPx() }
                    else -> 0f
                }
                if (delta != 0f) {
                    val consumed = tabScrollState.scrollBy(delta)
                    if (consumed != 0f) {
                        val contentX = dragCatFingerViewportX + tabScrollState.value
                        val nextInsert = CategoryDragMath.computeInsertIndex(
                            orderedIds = orderedCategories.map { it.id },
                            contentSpans = catChipContentSpans,
                            fingerContentX = contentX
                        )
                        if (nextInsert != dropCatInsertIndex) {
                            dropCatInsertIndex = nextInsert
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
            }
            delay(16L)
        }
    }

    val categoryPages = remember(orderedCategories) {
        listOf("All") + orderedCategories.map { it.name }
    }
    val pagerState = rememberPagerState(
        initialPage = categoryPages.indexOf(selectedCategory).coerceAtLeast(0),
        pageCount = { categoryPages.size }
    )
    var isProgrammaticTabJump by remember { mutableStateOf(false) }

    // Instant visual highlight without intermediate-page flashes during multi-tab jumps
    val activeTabCategory = if (isProgrammaticTabJump) {
        selectedCategory
    } else {
        categoryPages.getOrNull(pagerState.currentPage) ?: selectedCategory
    }

    val latestCategoryPages by rememberUpdatedState(categoryPages)
    val latestSelectedCategory by rememberUpdatedState(selectedCategory)
    val latestIsProgrammaticJump by rememberUpdatedState(isProgrammaticTabJump)

    // Swipe-to-ViewModel sync: ONLY commits once a user swipe settles (never during programmatic jumps)
    LaunchedEffect(pagerState) {
        snapshotFlow { Triple(pagerState.settledPage, pagerState.currentPage, pagerState.isScrollInProgress) }
            .distinctUntilChanged()
            .collect { (settled, current, inProgress) ->
                if (!latestIsProgrammaticJump && !inProgress && settled == current) {
                    val pageCategory = latestCategoryPages.getOrNull(settled) ?: "All"
                    if (pageCategory != latestSelectedCategory) {
                        viewModel.selectCategory(pageCategory)
                    }
                }
            }
    }

    // Keep pager pinned to selectedCategory when category list reorders or changes
    LaunchedEffect(categoryPages) {
        val targetIndex = categoryPages.indexOf(latestSelectedCategory)
        if (targetIndex >= 0 && targetIndex != pagerState.currentPage && !pagerState.isScrollInProgress) {
            isProgrammaticTabJump = true
            try {
                pagerState.scrollToPage(targetIndex)
            } finally {
                isProgrammaticTabJump = false
            }
        }
    }

    // Tab-click / ViewModel-to-Pager sync: jump cleanly without feedback loops or intermediate grid jank
    LaunchedEffect(selectedCategory) {
        val pages = latestCategoryPages
        val targetIndex = pages.indexOf(selectedCategory)
        if (targetIndex >= 0 && targetIndex != pagerState.currentPage) {
            isProgrammaticTabJump = true
            try {
                val distance = abs(targetIndex - pagerState.currentPage)
                if (distance > 2) {
                    pagerState.scrollToPage(targetIndex)
                } else {
                    pagerState.animateScrollToPage(
                        page = targetIndex,
                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                    )
                }
            } finally {
                isProgrammaticTabJump = false
            }
        }
    }

    // Smoothly keep the active tab comfortably inside the strip viewport when activeTabCategory changes
    LaunchedEffect(activeTabCategory) {
        if (draggingCategoryId != null) return@LaunchedEffect
        val span = tabKeyContentSpans[activeTabCategory] ?: return@LaunchedEffect
        val viewportWidth = stripViewportCoords?.size?.width?.toFloat() ?: return@LaunchedEffect
        if (viewportWidth <= 0f) return@LaunchedEffect
        val marginPx = with(density) { 28.dp.toPx() }
        val currentScroll = tabScrollState.value.toFloat()
        val targetScroll = when {
            activeTabCategory == "All" -> 0
            span.left < currentScroll + marginPx ->
                (span.left - marginPx).roundToInt().coerceIn(0, tabScrollState.maxValue)
            span.right > currentScroll + viewportWidth - marginPx ->
                (span.right - viewportWidth + marginPx).roundToInt().coerceIn(0, tabScrollState.maxValue)
            else -> null
        }
        if (targetScroll != null && targetScroll != tabScrollState.value) {
            tabScrollState.animateScrollTo(
                value = targetScroll,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
            )
        }
    }

    val activeFilterCount = remember(selectedStatus, starredOnly, sortOrder, dateFilter, selectedPlatform) {
        (if (selectedStatus != "All") 1 else 0) +
            (if (starredOnly) 1 else 0) +
            (if (sortOrder != SortOrder.NEWEST) 1 else 0) +
            (if (dateFilter !is DateFilter.AnyTime) 1 else 0) +
            (if (selectedPlatform != PlatformFilter.ALL) 1 else 0)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPadding = navBarBottom + 104.dp

    val pullRefreshState = rememberPullToRefreshState()
    LaunchedEffect(pullRefreshState.isRefreshing) {
        if (pullRefreshState.isRefreshing) {
            try {
                viewModel.refreshLibraryAndAwait()
            } finally {
                pullRefreshState.endRefresh()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .onGloballyPositioned { rootCoords = it }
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
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .padding(start = SavyorPageMargin, end = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Savyor",
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.inkPrimary
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        showAssistantSheet = true
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = "Ask Your Library",
                                        tint = colors.inkPrimary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (selectionMode) {
                                            selectModeArmed = false
                                            viewModel.clearSelection()
                                        } else {
                                            selectModeArmed = true
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (selectionMode) Icons.Filled.CheckCircle else Icons.Outlined.Checklist,
                                        contentDescription = if (selectionMode) "Exit Select Mode" else "Select Reels",
                                        tint = if (selectionMode) colors.ctaBg else colors.inkPrimary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                val viewIcon = when (viewMode) {
                                    ViewMode.GRID -> Icons.Outlined.GridView
                                    ViewMode.LIST -> Icons.Outlined.ViewAgenda
                                    ViewMode.COMPACT -> Icons.Outlined.ViewHeadline
                                }
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.toggleViewMode()
                                    }
                                ) {
                                    Icon(
                                        imageVector = viewIcon,
                                        contentDescription = "Cycle View",
                                        tint = colors.inkPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onNavigateToSettings()
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Settings,
                                        contentDescription = "Settings",
                                        tint = colors.inkPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }

                        // Borderless Category Tab Strip (All, Topics..., +) in stationary scrollable Row
                        val latestOrderedCategories by rememberUpdatedState(orderedCategories)
                        val gapHalfPx = with(density) { 10.dp.toPx() }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("category_tab_strip")
                                .onGloballyPositioned { coords ->
                                    stripViewportCoords = coords
                                    stripViewportBoundsInRoot = coords.boundsInRoot()
                                }
                                .pointerInput(Unit) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { startOffset ->
                                            val currentList = latestOrderedCategories
                                            val contentX = startOffset.x + tabScrollState.value
                                            val hitCat = currentList.firstOrNull { cat ->
                                                val span = catChipContentSpans[cat.id] ?: return@firstOrNull false
                                                contentX in (span.left - gapHalfPx)..(span.right + gapHalfPx)
                                            }
                                            if (hitCat != null) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                draggingCategoryId = hitCat.id
                                                draggedChipWidthPx = catChipContentSpans[hitCat.id]?.width ?: with(density) { 96.dp.toPx() }
                                                dragCatFingerViewportX = startOffset.x.coerceIn(0f, size.width.toFloat())
                                                dropCatInsertIndex = CategoryDragMath.computeInsertIndex(
                                                    orderedIds = currentList.map { it.id },
                                                    contentSpans = catChipContentSpans,
                                                    fingerContentX = contentX
                                                )
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            if (draggingCategoryId != null) {
                                                change.consume()
                                                val viewportW = size.width.toFloat().coerceAtLeast(1f)
                                                dragCatFingerViewportX = change.position.x.coerceIn(0f, viewportW)
                                                val contentX = dragCatFingerViewportX + tabScrollState.value
                                                val nextInsert = CategoryDragMath.computeInsertIndex(
                                                    orderedIds = latestOrderedCategories.map { it.id },
                                                    contentSpans = catChipContentSpans,
                                                    fingerContentX = contentX
                                                )
                                                if (nextInsert != dropCatInsertIndex) {
                                                    dropCatInsertIndex = nextInsert
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            val draggedId = draggingCategoryId
                                            val currentList = latestOrderedCategories
                                            val contentX = dragCatFingerViewportX + tabScrollState.value
                                            val rawTarget = if (draggedId != null) {
                                                CategoryDragMath.computeInsertIndex(
                                                    orderedIds = currentList.map { it.id },
                                                    contentSpans = catChipContentSpans,
                                                    fingerContentX = contentX
                                                )
                                            } else {
                                                -1
                                            }
                                            draggingCategoryId = null
                                            dropCatInsertIndex = -1
                                            if (draggedId != null && rawTarget >= 0) {
                                                val reordered = CategoryDragMath.applyReorder(
                                                    items = currentList,
                                                    idSelector = { it.id },
                                                    draggedId = draggedId,
                                                    rawInsertIndex = rawTarget
                                                )
                                                if (reordered !== currentList && reordered != currentList) {
                                                    orderedCategories = reordered
                                                    viewModel.reorderCategories(reordered.map { it.id })
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            draggingCategoryId = null
                                            dropCatInsertIndex = -1
                                        }
                                    )
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(tabScrollState, enabled = draggingCategoryId == null)
                                    .onGloballyPositioned { stripContentCoords = it }
                                    .padding(horizontal = SavyorPageMargin)
                                    .padding(top = 2.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.onGloballyPositioned { coords ->
                                        val contentPos = stripContentCoords?.localPositionOf(coords, Offset.Zero)
                                            ?: coords.positionInParent()
                                        tabKeyContentSpans["All"] = CategoryChipSpan(
                                            left = contentPos.x,
                                            right = contentPos.x + coords.size.width.toFloat()
                                        )
                                    }
                                ) {
                                    CategoryTextTab(
                                        text = "All",
                                        selected = activeTabCategory == "All",
                                        onClick = {
                                            if (draggingCategoryId == null) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                viewModel.selectCategory("All")
                                            }
                                        }
                                    )
                                }

                                orderedCategories.forEach { cat ->
                                    key(cat.id) {
                                        val isDraggingCat = draggingCategoryId == cat.id
                                        DisposableEffect(cat.id) {
                                            onDispose {
                                                catChipContentSpans.remove(cat.id)
                                                tabKeyContentSpans.remove(cat.name)
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .onGloballyPositioned { coords ->
                                                    val contentPos = stripContentCoords?.localPositionOf(coords, Offset.Zero)
                                                        ?: coords.positionInParent()
                                                    val span = CategoryChipSpan(
                                                        left = contentPos.x,
                                                        right = contentPos.x + coords.size.width.toFloat()
                                                    )
                                                    catChipContentSpans[cat.id] = span
                                                    tabKeyContentSpans[cat.name] = span
                                                }
                                                .graphicsLayer {
                                                    alpha = if (isDraggingCat) 0.22f else 1f
                                                }
                                        ) {
                                            CategoryTextTab(
                                                text = cat.name,
                                                selected = activeTabCategory == cat.name,
                                                onClick = {
                                                    if (draggingCategoryId == null) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        viewModel.selectCategory(cat.name)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        if (draggingCategoryId == null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            showAddTopicDialog = true
                                        }
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Add,
                                        contentDescription = "Add Topic",
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            val hasSearchOrFilter = searchQuery.isNotBlank() || starredOnly ||
                selectedStatus != "All" || dateFilter !is DateFilter.AnyTime ||
                selectedPlatform != PlatformFilter.ALL

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .nestedScroll(pullRefreshState.nestedScrollConnection)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (pendingAppUpdate != null) {
                        val updateInfo = pendingAppUpdate!!
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surfaceElevated,
                            border = BorderStroke(1.dp, colors.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = SavyorPageMargin, vertical = 6.dp)
                                .clickable { onNavigateToUpdate() }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(colors.unreadFg)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Savyor v${updateInfo.versionName} available · View update",
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.dismissAppUpdate(updateInfo.versionName) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Dismiss update banner",
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (bulkImportStatus.isRunning || bulkImportStatus.isPausedOnRateLimit || bulkImportStatus.isPausedByUser) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.surfaceCard)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = bulkImportStatus.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (bulkImportStatus.isPausedOnRateLimit) colors.errorFg else colors.inkSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (bulkImportStatus.isRunning) {
                                    TextButton(
                                        onClick = { viewModel.pauseBulkImport() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("Pause", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.inkPrimary)
                                    }
                                } else if (bulkImportStatus.remainingUrls.isNotEmpty()) {
                                    TextButton(
                                        onClick = { viewModel.startBulkImport(bulkImportStatus.remainingUrls) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("Resume", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.inkPrimary)
                                    }
                                }
                                TextButton(
                                    onClick = { viewModel.cancelBulkImport() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("Cancel", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.errorFg)
                                }
                            }
                        }
                    }

                    if (failedReelsCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.errorBg,
                            border = BorderStroke(1.dp, colors.errorFg.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = SavyorPageMargin, vertical = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = colors.errorFg,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "$failedReelsCount failed reel${if (failedReelsCount == 1) "" else "s"}",
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.errorFg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    TextButton(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.clearFailedReels()
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("Clear", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.inkSecondary)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.retryAllFailedReels()
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = colors.errorFg,
                                            contentColor = Color.White
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(13.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Retry All", fontFamily = SavyorSansFamily, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = draggingReel == null,
                        beyondBoundsPageCount = 1,
                        key = { pageIndex -> categoryPages.getOrNull(pageIndex) ?: pageIndex },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) { pageIndex ->
                        val pageCategory = categoryPages.getOrNull(pageIndex) ?: "All"
                        val pageReels = remember(baseFilteredReels, pageCategory) {
                            if (pageCategory == "All") baseFilteredReels
                            else baseFilteredReels.filter { it.category == pageCategory }
                        }

                        if (pageReels.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(bottom = listBottomPadding)
                            ) {
                                when {
                                    hasSearchOrFilter -> {
                                        EmptySearchView(
                                            query = searchQuery,
                                            onClearSearch = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                viewModel.clearAllFilters()
                                            }
                                        )
                                    }
                                    pageCategory != "All" -> {
                                        EmptyCategoryView(
                                            categoryName = pageCategory,
                                            onAddClick = { showAddSheet = true }
                                        )
                                    }
                                    else -> {
                                        EmptyLibraryView(onAddClick = { showAddSheet = true })
                                    }
                                }
                            }
                        } else {
                            when (viewMode) {
                                ViewMode.GRID -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(2),
                                        userScrollEnabled = draggingReel == null,
                                        contentPadding = PaddingValues(
                                            top = 8.dp,
                                            bottom = listBottomPadding,
                                            start = SavyorPageMargin,
                                            end = SavyorPageMargin
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        items(pageReels, key = { it.id }, contentType = { "grid_card" }) { reel ->
                                            Box(
                                                modifier = Modifier
                                                    .reelDragSource(
                                                        reel = reel,
                                                        isDragging = draggingReel?.shortcode == reel.shortcode,
                                                        dragScale = 0.94f,
                                                        onStartDrag = ::startReelDrag,
                                                        onMoveDrag = ::moveReelDrag,
                                                        onEndDrag = ::endReelDrag,
                                                        onCancelDrag = ::cancelReelDrag
                                                    )
                                            ) {
                                                ReelGridCard(
                                                    reel = reel,
                                                    clickEnabled = draggingReel == null,
                                                    selectionMode = selectionMode,
                                                    isSelected = reel.shortcode in selectedShortcodes,
                                                    onClick = {
                                                        if (selectionMode) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            viewModel.toggleSelection(reel.shortcode)
                                                        } else {
                                                            onNavigateToDetail(reel.shortcode)
                                                        }
                                                    },
                                                    onRetry = { viewModel.retryReel(reel.cleanUrl) },
                                                    onDelete = { viewModel.softDeleteReel(reel) },
                                                    onOpenSettings = onNavigateToSettings
                                                )
                                            }
                                        }
                                    }
                                }

                                ViewMode.LIST -> {
                                    LazyColumn(
                                        userScrollEnabled = draggingReel == null,
                                        contentPadding = PaddingValues(
                                            top = 8.dp,
                                            bottom = listBottomPadding,
                                            start = SavyorPageMargin,
                                            end = SavyorPageMargin
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        items(pageReels, key = { it.id }, contentType = { "list_row" }) { reel ->
                                            Box(
                                                modifier = Modifier
                                                    .reelDragSource(
                                                        reel = reel,
                                                        isDragging = draggingReel?.shortcode == reel.shortcode,
                                                        dragScale = 0.96f,
                                                        onStartDrag = ::startReelDrag,
                                                        onMoveDrag = ::moveReelDrag,
                                                        onEndDrag = ::endReelDrag,
                                                        onCancelDrag = ::cancelReelDrag
                                                    )
                                            ) {
                                                ReelListRow(
                                                    reel = reel,
                                                    clickEnabled = draggingReel == null,
                                                    selectionMode = selectionMode,
                                                    isSelected = reel.shortcode in selectedShortcodes,
                                                    onClick = {
                                                        if (selectionMode) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            viewModel.toggleSelection(reel.shortcode)
                                                        } else {
                                                            onNavigateToDetail(reel.shortcode)
                                                        }
                                                    },
                                                    onRetry = { viewModel.retryReel(reel.cleanUrl) },
                                                    onDelete = { viewModel.softDeleteReel(reel) },
                                                    onOpenSettings = onNavigateToSettings,
                                                    onCycleStatus = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        viewModel.cycleReelStatus(reel)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                ViewMode.COMPACT -> {
                                    LazyColumn(
                                        userScrollEnabled = draggingReel == null,
                                        contentPadding = PaddingValues(
                                            top = 8.dp,
                                            bottom = listBottomPadding,
                                            start = SavyorPageMargin,
                                            end = SavyorPageMargin
                                        ),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        itemsIndexed(
                                            pageReels,
                                            key = { _, item -> item.id },
                                            contentType = { _, _ -> "compact_row" }
                                        ) { index, reel ->
                                            Column(
                                                modifier = Modifier
                                                    .reelDragSource(
                                                        reel = reel,
                                                        isDragging = draggingReel?.shortcode == reel.shortcode,
                                                        dragScale = 0.98f,
                                                        onStartDrag = ::startReelDrag,
                                                        onMoveDrag = ::moveReelDrag,
                                                        onEndDrag = ::endReelDrag,
                                                        onCancelDrag = ::cancelReelDrag
                                                    )
                                            ) {
                                                ReelCompactRow(
                                                    reel = reel,
                                                    clickEnabled = draggingReel == null,
                                                    selectionMode = selectionMode,
                                                    isSelected = reel.shortcode in selectedShortcodes,
                                                    onClick = {
                                                        if (selectionMode) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            viewModel.toggleSelection(reel.shortcode)
                                                        } else {
                                                            onNavigateToDetail(reel.shortcode)
                                                        }
                                                    },
                                                    onRetry = { viewModel.retryReel(reel.cleanUrl) },
                                                    onDelete = { viewModel.softDeleteReel(reel) },
                                                    onOpenSettings = onNavigateToSettings
                                                )
                                                if (index < pageReels.lastIndex) {
                                                    HorizontalDivider(
                                                        color = colors.hairlineSubtle,
                                                        thickness = 0.5.dp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Pull-to-Refresh Indicator (unclipped so deep pulls never hide the spinner)
                val showPullIndicator = pullRefreshState.isRefreshing || pullRefreshState.verticalOffset > 2f
                if (showPullIndicator) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        PullToRefreshContainer(
                            state = pullRefreshState,
                            containerColor = colors.surfaceElevated,
                            contentColor = colors.inkPrimary
                        )
                    }
                }
            }
        }

        // Compact Centered Unified Bottom Pill: [ Filter | Search or @user | (+) ]
        val pillWidthFraction by animateFloatAsState(
            targetValue = if (isSearchActive) 0.90f else 0.62f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "bottom_pill_width"
        )

        AnimatedVisibility(
            visible = draggingReel == null && !showFilterSheet,
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(140)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = colors.pillFill,
                tonalElevation = 0.dp,
                shadowElevation = if (colors.isDark) 6.dp else 4.dp,
                modifier = Modifier
                    .fillMaxWidth(pillWidthFraction)
                    .height(50.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Filter button
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showFilterSheet = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = "Filter & Sort",
                            tint = if (activeFilterCount > 0) colors.inkPrimary else colors.inkSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        if (activeFilterCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(colors.unreadFg)
                            )
                        }
                    }

                    // Search or @user input
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = "Search",
                            tint = colors.inkMuted,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search or @user",
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 13.5.sp,
                                    color = colors.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.setSearchQuery(it) },
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 13.5.sp,
                                    color = colors.inkPrimary
                                ),
                                cursorBrush = SolidColor(colors.inkPrimary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester)
                                    .onFocusChanged { isSearchFocused = it.isFocused }
                                    .semantics { contentDescription = "Search or @user" }
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { viewModel.setSearchQuery("") },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear Search",
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // (+) Add Reel / Bulk Import button
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.ctaBg)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showAddSheet = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add Reel",
                            tint = colors.ctaFg,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Floating Batch Action Bar when multi-select is active
        AnimatedVisibility(
            visible = selectionMode && draggingReel == null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            val barShape = RoundedCornerShape(24.dp)
            Surface(
                shape = barShape,
                color = colors.surfaceElevated,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, colors.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${selectedShortcodes.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.inkPrimary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    viewModel.selectAllVisible(baseFilteredReels.map { it.shortcode })
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Select All", fontSize = 12.sp, color = colors.inkPrimary)
                            }
                            IconButton(
                                onClick = {
                                    selectModeArmed = false
                                    viewModel.clearSelection()
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Cancel selection",
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val hasSelection = selectedShortcodes.isNotEmpty()
                        BatchActionChip(
                            icon = Icons.Outlined.DriveFileMove,
                            label = "Category",
                            enabled = hasSelection,
                            onClick = { showBatchCategoryDialog = true }
                        )
                        BatchActionChip(
                            icon = Icons.Outlined.Flag,
                            label = "Status",
                            enabled = hasSelection,
                            onClick = { showBatchStatusDialog = true }
                        )
                        BatchActionChip(
                            icon = Icons.Outlined.StarOutline,
                            label = "Star",
                            enabled = hasSelection,
                            onClick = {
                                viewModel.batchToggleStarred(true)
                                selectModeArmed = false
                            }
                        )
                        BatchActionChip(
                            icon = Icons.Outlined.ContentCopy,
                            label = "Markdown",
                            enabled = hasSelection,
                            onClick = {
                                val md = viewModel.buildSelectedMarkdownBundle()
                                if (md.isNotBlank()) {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Savyor Notes", md))
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Copied ${selectedShortcodes.size} notes as Markdown")
                                    }
                                    selectModeArmed = false
                                    viewModel.clearSelection()
                                }
                            }
                        )
                        BatchActionChip(
                            icon = Icons.Outlined.Delete,
                            label = "Trash",
                            enabled = hasSelection,
                            isDestructive = true,
                            onClick = {
                                viewModel.batchMoveToTrash()
                                selectModeArmed = false
                            }
                        )
                    }
                }
            }
        }

        // 6-second Soft-Delete Undo Banner
        AnimatedVisibility(
            visible = pendingDeleteBanner != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 78.dp)
        ) {
            pendingDeleteBanner?.let { banner ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceElevated,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Your reel has been unsaved · ${banner.secondsRemaining}s",
                            fontFamily = SavyorSansFamily,
                            fontSize = 13.5.sp,
                            color = colors.inkPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.undoSoftDelete()
                            }
                        ) {
                            Text(
                                text = "Undo",
                                fontFamily = SavyorSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.5.sp,
                                color = colors.unreadFg
                            )
                        }
                    }
                }
            }
        }

        // Standard Snackbar Host
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 76.dp)
        )

        // Neutral dim scrim behind drag-to-topic & Trash targets (no blur)
        AnimatedVisibility(
            visible = draggingReel != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
            )
        }

        // Right-aligned "Move to" Category Column + Bottom Muted-Red Trash Drop Target (while dragging a Reel)
        SideRotatingCategorySlider(
            visible = draggingReel != null,
            categories = orderedCategories,
            currentCategory = draggingReel?.category.orEmpty(),
            hoveredKey = hoveredTargetKey,
            onRegisterBounds = { key, rect -> dropTargetBounds[key] = rect },
            onUnregisterBounds = { key -> dropTargetBounds.remove(key) },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = SavyorPageMargin)
        )

        AnimatedVisibility(
            visible = draggingReel != null,
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.85f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 22.dp)
        ) {
            val isTrashHovered = hoveredTargetKey == DROP_TARGET_TRASH
            val trashScale by animateFloatAsState(
                targetValue = if (isTrashHovered) 1.12f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "trash_scale"
            )
            DisposableEffect(Unit) {
                onDispose { dropTargetBounds.remove(DROP_TARGET_TRASH) }
            }
            val mutedRedBg = if (colors.isDark) {
                if (isTrashHovered) Color(0xFF5A2327) else Color(0xFF331B1E)
            } else {
                if (isTrashHovered) Color(0xFFF3C6C6) else Color(0xFFF6E3E3)
            }
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = mutedRedBg,
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = trashScale
                        scaleY = trashScale
                    }
                    .onGloballyPositioned { coords ->
                        dropTargetBounds[DROP_TARGET_TRASH] = coords.boundsInRoot()
                    }
                    .height(48.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 20.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = "Trash",
                        tint = colors.errorFg,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isTrashHovered) "Release to unsave" else "Trash",
                        fontFamily = SavyorSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.5.sp,
                        color = colors.errorFg
                    )
                }
            }
        }

        // Smooth Damped-Spring Floating Drag Ghost (clears right-edge topic column when hovering)
        draggingReel?.let { dragged ->
            val rootOffset = rootCoords?.positionInRoot() ?: Offset.Zero
            val localFinger = smoothGhostFinger - rootOffset
            val ghostWidthPx = with(density) { 184.dp.toPx() }
            val ghostHeightPx = with(density) { 52.dp.toPx() }
            val rightZoneThreshold = (rootCoords?.size?.width ?: 1080) * 0.52f
            val baseX = if (localFinger.x > rightZoneThreshold) {
                localFinger.x - ghostWidthPx - with(density) { 20.dp.toPx() }
            } else {
                localFinger.x - ghostWidthPx / 2f
            }
            val ghostX = baseX.coerceAtLeast(with(density) { SavyorPageMargin.toPx() }).roundToInt()
            val ghostY = (localFinger.y - ghostHeightPx - with(density) { 26.dp.toPx() }).roundToInt()

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceElevated,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .offset { IntOffset(ghostX, ghostY) }
                    .width(184.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceRecessed),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!dragged.thumbnailPath.isNullOrBlank() && File(dragged.thumbnailPath).exists()) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(File(dragged.thumbnailPath))
                                    .size(120, 120)
                                    .build(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.PlayCircle,
                                contentDescription = null,
                                tint = colors.inkMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = sanitizeDisplayTitle(dragged, isProcessing = false, isFailed = false),
                        fontFamily = SavyorSansFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.inkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Overlay for horizontal Category Tab drag ghost + smooth "|" insertion bar
        val draggedCat = draggingCategoryId?.let { id -> orderedCategories.firstOrNull { it.id == id } }
        val stripBounds = stripViewportBoundsInRoot
        if (draggedCat != null && stripBounds != null) {
            val rootOffset = rootCoords?.positionInRoot() ?: Offset.Zero
            val stripLeftInRoot = stripBounds.left - rootOffset.x
            val stripWidth = stripBounds.width.coerceAtLeast(1f)
            val barContentX = CategoryDragMath.computeInsertBarContentX(
                orderedIds = orderedCategories.map { it.id },
                contentSpans = catChipContentSpans,
                insertIdx = dropCatInsertIndex,
                fallbackGapPx = with(density) { 10.dp.toPx() }
            )
            val smoothCatViewportX by animateFloatAsState(
                targetValue = dragCatFingerViewportX,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                label = "cat_ghost_x"
            )

            if (barContentX != null) {
                val barViewportX = (barContentX - tabScrollState.value.toFloat())
                    .coerceIn(with(density) { 8.dp.toPx() }, stripWidth - with(density) { 8.dp.toPx() })
                val smoothBarX by animateFloatAsState(
                    targetValue = stripLeftInRoot + barViewportX,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                    label = "cat_bar_x"
                )
                val barY = (stripBounds.center.y - rootOffset.y - with(density) { 12.dp.toPx() }).roundToInt()
                Box(
                    modifier = Modifier
                        .offset { IntOffset(smoothBarX.roundToInt(), barY) }
                        .width(3.dp)
                        .height(22.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.unreadFg)
                        .testTag("category_drop_bar")
                )
            }

            val chipWidth = draggedChipWidthPx.coerceAtLeast(with(density) { 64.dp.toPx() })
            val ghostPad = with(density) { 12.dp.toPx() }
            val ghostX = (stripLeftInRoot + smoothCatViewportX - (chipWidth / 2f))
                .coerceIn(stripLeftInRoot + ghostPad, (stripLeftInRoot + stripWidth - chipWidth - ghostPad).coerceAtLeast(stripLeftInRoot + ghostPad))
                .roundToInt()
            val ghostY = (stripBounds.top - rootOffset.y - with(density) { 6.dp.toPx() }).roundToInt()
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceElevated,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .offset { IntOffset(ghostX, ghostY) }
                    .testTag("category_drag_ghost")
            ) {
                Text(
                    text = draggedCat.name,
                    fontFamily = SavyorSansFamily,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.inkPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }

    // Filter & Sort Matte Sheet
    if (showFilterSheet) {
        val filterSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = filterSheetState,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            containerColor = colors.surfaceElevated,
            scrimColor = Color.Black.copy(alpha = 0.45f),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 6.dp)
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
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Filter & Sort",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.inkPrimary
                    )
                    if (activeFilterCount > 0) {
                        TextButton(onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.clearAllFilters()
                            viewModel.setSortOrder(SortOrder.NEWEST)
                        }) {
                            Text("Reset", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium, color = colors.inkSecondary)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Saved from",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlatformFilter.entries) { pf ->
                        MatteFilterChip(
                            text = pf.label,
                            selected = selectedPlatform == pf,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.selectPlatform(pf)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Status",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("All", "UNREAD", "REVIEWED", "TRIED", "ARCHIVED")) { st ->
                        val label = if (st == "All") "All" else st.lowercase().replaceFirstChar { it.uppercase() }
                        MatteFilterChip(
                            text = label,
                            selected = selectedStatus == st,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.selectStatus(st)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.toggleStarredOnly()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (starredOnly) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = null,
                                tint = if (starredOnly) colors.starAccent else colors.inkSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Starred only",
                                fontFamily = SavyorSansFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.inkPrimary
                            )
                        }
                        Switch(
                            checked = starredOnly,
                            onCheckedChange = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.toggleStarredOnly()
                            },
                            colors = savyorSwitchColors(colors)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "Date",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                val isCustomDate = dateFilter is DateFilter.SingleDay || dateFilter is DateFilter.Range
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MatteFilterChip(
                        text = "Any time",
                        selected = dateFilter is DateFilter.AnyTime,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setDateFilter(DateFilter.AnyTime)
                        }
                    )
                    MatteFilterChip(
                        text = "Today",
                        selected = dateFilter is DateFilter.Today,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setDateFilter(DateFilter.Today)
                        }
                    )
                    MatteFilterChip(
                        text = "Past week",
                        selected = dateFilter is DateFilter.Last7Days,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setDateFilter(DateFilter.Last7Days)
                        }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MatteFilterChip(
                        text = "Past month",
                        selected = dateFilter is DateFilter.Last30Days,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setDateFilter(DateFilter.Last30Days)
                        }
                    )
                    MatteFilterChip(
                        text = if (isCustomDate) dateFilter.displayLabel() else "Custom",
                        selected = isCustomDate,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showCustomDatePicker = true
                        }
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "Sort by",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortOrder.entries.forEach { order ->
                        MatteFilterChip(
                            text = order.label,
                            selected = sortOrder == order,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.setSortOrder(order)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Surface(
                    onClick = {
                        showFilterSheet = false
                        onNavigateToManageCategories()
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(17.dp), tint = colors.inkPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Manage Categories",
                            fontFamily = SavyorSansFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkPrimary
                        )
                    }
                }
            }
        }
    }

    // Single Custom Date / Range Picker Dialog
    if (showCustomDatePicker) {
        val rangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = when (dateFilter) {
                is DateFilter.SingleDay -> (dateFilter as DateFilter.SingleDay).epochMillis
                is DateFilter.Range -> (dateFilter as DateFilter.Range).startMillis
                else -> null
            },
            initialSelectedEndDateMillis = when (dateFilter) {
                is DateFilter.SingleDay -> (dateFilter as DateFilter.SingleDay).epochMillis
                is DateFilter.Range -> (dateFilter as DateFilter.Range).endMillis
                else -> null
            }
        )
        DatePickerDialog(
            onDismissRequest = { showCustomDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val start = rangeState.selectedStartDateMillis
                        val end = rangeState.selectedEndDateMillis ?: start
                        if (start != null && end != null) {
                            if (start == end) {
                                viewModel.setDateFilter(DateFilter.SingleDay(start))
                            } else {
                                viewModel.setDateFilter(DateFilter.Range(start, end))
                            }
                        }
                        showCustomDatePicker = false
                    }
                ) {
                    Text("Apply", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDatePicker = false }) {
                    Text("Cancel", fontFamily = SavyorSansFamily)
                }
            }
        ) {
            DateRangePicker(
                state = rangeState,
                modifier = Modifier.height(420.dp)
            )
        }
    }

    // Add Topic Dialog
    if (showAddTopicDialog) {
        var newTopicName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddTopicDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Add Topic", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                OutlinedTextField(
                    value = newTopicName,
                    onValueChange = { newTopicName = it },
                    placeholder = { Text("e.g., Motion Design", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newTopicName.trim()
                        if (clean.isNotBlank()) {
                            viewModel.addCategory(clean)
                            viewModel.selectCategory(clean)
                            showAddTopicDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaFg),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Add", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTopicDialog = false }) {
                    Text("Cancel", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                }
            }
        )
    }

    // Add Reel / Bulk Import Sheet
    if (showAddSheet) {
        val sheetContext = LocalContext.current
        val clipboardUrl = remember {
            runCatching {
                val cm = sheetContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(sheetContext)?.toString()?.trim()
                if (!clipText.isNullOrBlank()) {
                    val urlMatch = Regex("https?://\\S+").find(clipText)?.value?.trimEnd('.', ',', ')', ']')
                    if (urlMatch != null && PlatformUrlParser.parseSync(urlMatch) != null) urlMatch else null
                } else null
            }.getOrNull()
        }
        var inputUrl by remember { mutableStateOf(clipboardUrl.orEmpty()) }
        val addSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
            sheetState = addSheetState,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            containerColor = colors.surfaceElevated,
            scrimColor = Color.Black.copy(alpha = 0.45f),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 6.dp)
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
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp)
            ) {
                Text(
                    text = "Save a Reel or video",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.inkPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Paste an Instagram, TikTok, or YouTube link to extract permanent notes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary
                )
                if (clipboardUrl != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            inputUrl = clipboardUrl
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = colors.unreadBg,
                        border = BorderStroke(1.dp, colors.unreadFg.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentPaste,
                                contentDescription = null,
                                tint = colors.unreadFg,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (inputUrl == clipboardUrl) "Prefilled from clipboard" else "Paste from clipboard",
                                fontFamily = SavyorSansFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.unreadFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = inputUrl,
                    onValueChange = { inputUrl = it },
                    placeholder = { Text("https://www.instagram.com/reel/... or YouTube/TikTok", fontSize = 13.sp) },
                    trailingIcon = {
                        if (inputUrl.isNotEmpty()) {
                            IconButton(onClick = { inputUrl = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear URL", tint = colors.inkMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (inputUrl.isNotBlank()) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.enqueueReel(inputUrl)
                            showAddSheet = false
                        }
                    },
                    enabled = inputUrl.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.ctaBg,
                        contentColor = colors.ctaFg
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Analyze & Save", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    onClick = {
                        showAddSheet = false
                        showBulkImportSheet = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileOpen,
                            contentDescription = null,
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Import from Instagram",
                            fontFamily = SavyorSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.5.sp,
                            color = colors.inkPrimary
                        )
                    }
                }
            }
        }
    }

    if (showAssistantSheet) {
        LibraryAssistantSheet(
            messages = libraryChatMessages,
            isAsking = isAskingLibrary,
            activeCategory = selectedCategory,
            onAsk = { q, scopeCat -> viewModel.askLibrary(q, scopeCat) },
            onClearChat = { viewModel.clearLibraryChat() },
            onOpenReel = { shortcode -> onNavigateToDetail(shortcode) },
            onDismiss = { showAssistantSheet = false }
        )
    }

    if (showBatchCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showBatchCategoryDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Move ${selectedShortcodes.size} Reels", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { cat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    viewModel.batchMoveCategory(cat.name)
                                    selectModeArmed = false
                                    showBatchCategoryDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(cat.name, style = MaterialTheme.typography.bodyMedium, color = colors.inkPrimary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBatchCategoryDialog = false }) {
                    Text("Cancel", color = colors.inkMuted)
                }
            }
        )
    }

    if (showBatchStatusDialog) {
        AlertDialog(
            onDismissRequest = { showBatchStatusDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Set Status (${selectedShortcodes.size})", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("UNREAD", "REVIEWED", "TRIED", "ARCHIVED").forEach { st ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    viewModel.batchSetStatus(st)
                                    selectModeArmed = false
                                    showBatchStatusDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(st, style = MaterialTheme.typography.bodyMedium, color = colors.inkPrimary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBatchStatusDialog = false }) {
                    Text("Cancel", color = colors.inkMuted)
                }
            }
        )
    }

    if (showBulkImportSheet) {
        BulkImportSheet(
            discoveredItems = discoveredImportItems,
            onPickExportFile = {
                bulkImportFileLauncher.launch(arrayOf("application/zip", "application/json", "text/html", "*/*"))
            },
            onScanPastedUrls = { viewModel.discoverBulkImportFromText(it) },
            onStartImport = { viewModel.startBulkImport(it) },
            onClearDiscovered = { viewModel.clearDiscoveredImportItems() },
            onDismiss = { showBulkImportSheet = false }
        )
    }

    // Automatic GitHub OTA App Update Dialog
    if (pendingAppUpdate != null) {
        val info = pendingAppUpdate!!
        val mb = "%.1f".format(info.asset.sizeBytes.toDouble() / (1024 * 1024))
        AlertDialog(
            onDismissRequest = {
                if (!isDownloadingAppUpdate) viewModel.dismissAppUpdate(info.versionName)
            },
            containerColor = colors.surfaceElevated,
            title = {
                Text(
                    "Savyor v${info.versionName} Available",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.inkPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "A new signed update is ready (${info.asset.name}, $mb MB).",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                    if (info.releaseNotes.isNotBlank()) {
                        Text(
                            text = info.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isDownloadingAppUpdate) {
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { (appUpdateDownloadProgress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = colors.unreadFg,
                            trackColor = colors.surfaceRecessed
                        )
                        Text(
                            "Downloading update... $appUpdateDownloadProgress%",
                            fontFamily = SavyorSansFamily,
                            fontSize = 11.5.sp,
                            color = colors.inkMuted
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onNavigateToUpdate() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.ctaBg,
                        contentColor = colors.ctaFg
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "View update",
                        fontFamily = SavyorSansFamily,
                        fontWeight = FontWeight.Medium
                    )
                }
            },
            dismissButton = {
                if (!isDownloadingAppUpdate) {
                    TextButton(onClick = { viewModel.dismissAppUpdate(info.versionName) }) {
                        Text("Skip", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                    }
                }
            }
        )
    }
}

@Composable
private fun CategoryTextTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val underlineAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "tab_underline_alpha"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = text,
            fontFamily = SavyorSansFamily,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) colors.inkPrimary else colors.inkMuted
        )
        Spacer(modifier = Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .width(20.dp)
                .height(1.5.dp)
                .graphicsLayer {
                    alpha = underlineAlpha
                    scaleX = if (underlineAlpha > 0.05f) 0.5f + 0.5f * underlineAlpha else 0.5f
                }
                .background(colors.inkPrimary)
        )
    }
}

@Composable
private fun MatteFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalSavyorColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) colors.ctaBg else colors.surfaceCard,
        modifier = Modifier.height(34.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 13.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                fontFamily = SavyorSansFamily,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (selected) colors.ctaFg else colors.inkSecondary
            )
        }
    }
}

/**
 * Curved/vertical rotating category slider anchored on the side edge while dragging a Reel.
 */
@Composable
private fun SideRotatingCategorySlider(
    visible: Boolean,
    categories: List<CategoryEntity>,
    currentCategory: String,
    hoveredKey: String?,
    onRegisterBounds: (String, Rect) -> Unit,
    onUnregisterBounds: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSavyorColors.current

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + slideInHorizontally(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ) { it / 2 },
        exit = fadeOut(tween(120)) + slideOutHorizontally(tween(140)) { it / 2 },
        modifier = modifier
    ) {
        val compactRows = categories.size > 7
        val pillHeight = if (compactRows) 33.dp else 38.dp
        val itemSpacing = if (compactRows) 5.dp else 8.dp
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
            modifier = Modifier
                .width(176.dp)
                .statusBarsPadding()
                .padding(top = 8.dp, bottom = 84.dp)
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "Move to",
                fontFamily = SavyorSansFamily,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )

            categories.forEach { cat ->
                val dropKey = "$DROP_CAT_PREFIX${cat.name}"
                val isHovered = hoveredKey == dropKey
                val isCurrent = currentCategory == cat.name

                DisposableEffect(dropKey) {
                    onDispose { onUnregisterBounds(dropKey) }
                }

                val pillScale by animateFloatAsState(
                    targetValue = if (isHovered) 1.04f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "slider_scale"
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = when {
                        isHovered -> colors.ctaBg
                        isCurrent -> colors.surfaceElevated
                        else -> colors.pillFill
                    },
                    shadowElevation = if (isHovered) 6.dp else 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = pillScale
                            scaleY = pillScale
                        }
                        .onGloballyPositioned { coords ->
                            onRegisterBounds(dropKey, coords.boundsInRoot())
                        }
                        .height(pillHeight)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = cat.name,
                            fontFamily = SavyorSansFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isHovered) colors.ctaFg else colors.inkPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (isCurrent) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = "Current topic",
                                tint = if (isHovered) colors.ctaFg else colors.inkSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.reelDragSource(
    reel: ReelEntity,
    isDragging: Boolean,
    dragScale: Float,
    onStartDrag: (ReelEntity, Offset) -> Unit,
    onMoveDrag: (Offset) -> Unit,
    onEndDrag: () -> Unit,
    onCancelDrag: () -> Unit
): Modifier = composed {
    var itemCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val latestReel by rememberUpdatedState(reel)
    val latestOnStart by rememberUpdatedState(onStartDrag)
    val latestOnMove by rememberUpdatedState(onMoveDrag)
    val latestOnEnd by rememberUpdatedState(onEndDrag)
    val latestOnCancel by rememberUpdatedState(onCancelDrag)

    this
        .onGloballyPositioned { itemCoords = it }
        .pointerInput(reel.shortcode) {
            detectDragGesturesAfterLongPress(
                onDragStart = { localOffset ->
                    val startRoot = itemCoords?.localToRoot(localOffset) ?: Offset.Zero
                    latestOnStart(latestReel, startRoot)
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    latestOnMove(dragAmount)
                },
                onDragEnd = { latestOnEnd() },
                onDragCancel = { latestOnCancel() }
            )
        }
        .graphicsLayer {
            if (isDragging) {
                alpha = 0.28f
                scaleX = dragScale
                scaleY = dragScale
            }
        }
}

private fun sanitizeDisplayTitle(
    reel: ReelEntity,
    isProcessing: Boolean,
    isFailed: Boolean
): String {
    val raw = reel.title.trim()
    val hasShortcodePlaceholder = raw.isBlank() ||
        raw.startsWith("Processing reel @", ignoreCase = true) ||
        (reel.shortcode.isNotBlank() && raw.contains("@${reel.shortcode}", ignoreCase = true))
    return if (!hasShortcodePlaceholder) {
        raw
    } else {
        when {
            isProcessing -> "Analyzing..."
            isFailed -> "Failed Reel"
            else -> "Saved Reel"
        }
    }
}

private fun processingProgressFraction(reel: ReelEntity): Float {
    val fallback = when (reel.processingState.uppercase()) {
        "QUEUED" -> 0.05f
        "DOWNLOADING" -> 0.25f
        "UPLOADING" -> 0.55f
        "ANALYZING" -> 0.78f
        "FRAMES" -> 0.94f
        else -> 0.15f
    }
    return if (reel.processingProgress > 0) {
        (reel.processingProgress / 100f).coerceIn(0.02f, 1f)
    } else {
        fallback
    }
}

@Composable
private fun CircularProgressPercentRing(
    progress: Float,
    sizeDp: androidx.compose.ui.unit.Dp = 56.dp,
    strokeDp: androidx.compose.ui.unit.Dp = 3.dp,
    showText: Boolean = true
) {
    val colors = LocalSavyorColors.current
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 320, easing = LinearOutSlowInEasing),
        label = "circular_progress"
    )
    val pct = (animatedProgress * 100f).roundToInt().coerceIn(0, 100)

    Box(
        modifier = Modifier.size(sizeDp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeDp.toPx()
            drawArc(
                color = colors.inkMuted.copy(alpha = 0.22f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                color = colors.inkPrimary,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        if (showText) {
            Text(
                text = "$pct%",
                fontFamily = SavyorSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = colors.inkPrimary
            )
        }
    }
}

/**
 * Frameless 3:4 portrait card directly on the canvas:
 * - Thumbnail + subtle bottom dark scrim + overlaid short title ONLY (Inter Medium, max 2 lines, white).
 * - No @creator, category name, or chunky UNREAD badge. At most a quiet 6dp unread dot when UNREAD.
 * - Processing cards show a matte 3:4 surface with ONLY a circular progress ring & single % inside.
 */
@Composable
fun ReelGridCard(
    reel: ReelEntity,
    clickEnabled: Boolean = true,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onRetry: () -> Unit = {},
    onDelete: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    val colors = LocalSavyorColors.current
    val cardShape = RoundedCornerShape(14.dp)
    val isProcessing = reel.processingState in setOf("QUEUED", "DOWNLOADING", "UPLOADING", "ANALYZING", "FRAMES") ||
        reel.status.equals("PROCESSING", ignoreCase = true)
    val isFailed = reel.processingState == "FAILED" || reel.status.equals("FAILED", ignoreCase = true)
    var showErrorDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.75f)
            .clip(cardShape)
            .background(colors.surfaceCard)
            .then(
                if (isSelected) Modifier.border(2.dp, colors.ctaBg, cardShape)
                else Modifier
            )
            .springPressClickable(enabled = clickEnabled, onClick = onClick)
    ) {
        if (isProcessing) {
            val progress = processingProgressFraction(reel)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.surfaceCard),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressPercentRing(progress = progress)
            }
        } else {
            var thumbLoadFailed by remember(reel.thumbnailPath) { mutableStateOf(false) }
            val hasThumbPath = !reel.thumbnailPath.isNullOrBlank() && !thumbLoadFailed
            if (hasThumbPath) {
                val context = LocalContext.current
                val imageRequest = remember(reel.thumbnailPath) {
                    ImageRequest.Builder(context)
                        .data(File(reel.thumbnailPath!!))
                        .memoryCacheKey(reel.thumbnailPath)
                        .allowHardware(true)
                        .size(540, 720)
                        .build()
                }
                AsyncImage(
                    model = imageRequest,
                    contentDescription = reel.title,
                    onError = { thumbLoadFailed = true },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.PlayCircle,
                        contentDescription = null,
                        tint = colors.inkMuted.copy(alpha = 0.35f),
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            // Subtle bottom dark scrim for crisp white title contrast
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(GridCardScrimBrush)
            )

            // Quiet minimal 6.dp unread dot (omitted once read/reviewed/tried)
            if (!isFailed && reel.status.equals("UNREAD", ignoreCase = true)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(colors.unreadFg)
                )
            }

            if (isFailed) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.surfaceCard.copy(alpha = 0.88f))
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onRetry,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = colors.errorFg, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Retry", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.errorFg)
                        }
                        if (!reel.errorMessage.isNullOrBlank()) {
                            Text(
                                text = reel.errorMessage,
                                fontFamily = SavyorSansFamily,
                                fontSize = 10.5.sp,
                                color = colors.errorFg.copy(alpha = 0.9f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.clickable { showErrorDialog = true }
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = sanitizeDisplayTitle(reel, isProcessing = false, isFailed = false),
                    fontFamily = SavyorSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 11.dp, vertical = 10.dp)
                )
            }
        }
    }

    if (showErrorDialog && !reel.errorMessage.isNullOrBlank()) {
        ReelErrorDialog(
            errorMessage = reel.errorMessage,
            onRetry = { showErrorDialog = false; onRetry() },
            onDelete = { showErrorDialog = false; onDelete() },
            onOpenSettings = { showErrorDialog = false; onOpenSettings() },
            onDismiss = { showErrorDialog = false }
        )
    }
}

@Composable
private fun ReelErrorDialog(
    errorMessage: String,
    onRetry: () -> Unit,
    onDelete: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val mentionsApiKey = ErrorMessageMapper.mapMessage(errorMessage).fixHint == ErrorFixHint.OPEN_SETTINGS ||
        errorMessage.contains("API key", ignoreCase = true) ||
        errorMessage.contains("Settings", ignoreCase = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        title = { Text("Processing Error", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                if (mentionsApiKey) {
                    FilledTonalButton(
                        onClick = onOpenSettings,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Settings", fontFamily = SavyorSansFamily, fontSize = 12.5.sp)
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDelete) {
                    Text("Delete", color = colors.errorFg)
                }
                TextButton(onClick = onRetry) {
                    Text("Retry", color = colors.unreadFg)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = colors.inkSecondary)
            }
        }
    )
}

@Composable
fun ReelListRow(
    reel: ReelEntity,
    clickEnabled: Boolean = true,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onRetry: () -> Unit = {},
    onDelete: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onCycleStatus: () -> Unit = {}
) {
    val colors = LocalSavyorColors.current
    val shape = RoundedCornerShape(SavyorCardRadius)
    val isProcessing = reel.processingState in setOf("QUEUED", "DOWNLOADING", "UPLOADING", "ANALYZING", "FRAMES") ||
        reel.status.equals("PROCESSING", ignoreCase = true)
    val isFailed = reel.processingState == "FAILED" || reel.status.equals("FAILED", ignoreCase = true)
    var showErrorDialog by remember { mutableStateOf(false) }

    Surface(
        shape = shape,
        color = colors.surfaceCard,
        border = if (isSelected) BorderStroke(2.dp, colors.ctaBg) else null,
        modifier = Modifier
            .fillMaxWidth()
            .springPressClickable(enabled = clickEnabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(SavyorCardInnerPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(66.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(SavyorCardNestedRadius))
                    .background(colors.surfaceRecessed),
                contentAlignment = Alignment.Center
            ) {
                var thumbLoadFailed by remember(reel.thumbnailPath) { mutableStateOf(false) }
                val hasThumbPath = !reel.thumbnailPath.isNullOrBlank() && !thumbLoadFailed
                if (isProcessing) {
                    CircularProgressPercentRing(
                        progress = processingProgressFraction(reel),
                        sizeDp = 42.dp,
                        strokeDp = 2.5.dp
                    )
                } else if (hasThumbPath) {
                    val context = LocalContext.current
                    val imageRequest = remember(reel.thumbnailPath) {
                        ImageRequest.Builder(context)
                            .data(File(reel.thumbnailPath!!))
                            .memoryCacheKey("list_${reel.thumbnailPath}")
                            .allowHardware(true)
                            .size(300, 400)
                            .build()
                    }
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = reel.title,
                        onError = { thumbLoadFailed = true },
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.PlayCircle,
                        contentDescription = null,
                        tint = colors.inkMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sanitizeDisplayTitle(reel, isProcessing, isFailed),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.inkPrimary
                )

                if (isFailed && !reel.errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = reel.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.5.sp,
                        color = colors.errorFg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { showErrorDialog = true }
                    )
                } else if (!isProcessing && reel.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = reel.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val listHandle = reel.creatorUsername.ifBlank { reel.creator }.removePrefix("@")
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        if (listHandle.isNotBlank()) {
                            Text(
                                text = "@$listHandle · ",
                                style = MaterialTheme.typography.bodySmall,
                                fontSize = 11.5.sp,
                                color = colors.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = reel.category,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.5.sp,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (isFailed) {
                        TextButton(
                            onClick = onRetry,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("Retry", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.errorFg)
                        }
                    } else if (!isProcessing) {
                        val statusUpper = reel.status.trim().uppercase()
                        val badgeBg = when (statusUpper) {
                            "UNREAD" -> colors.unreadBg
                            "REVIEWED" -> colors.reviewedBg
                            "TRIED" -> colors.triedBg
                            else -> colors.surfaceRecessed
                        }
                        val badgeFg = when (statusUpper) {
                            "UNREAD" -> colors.unreadFg
                            "REVIEWED" -> colors.reviewedFg
                            "TRIED" -> colors.triedFg
                            else -> colors.inkMuted
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = badgeBg,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onCycleStatus)
                        ) {
                            Text(
                                text = statusUpper.lowercase().replaceFirstChar { it.uppercase() },
                                fontFamily = SavyorSansFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showErrorDialog && !reel.errorMessage.isNullOrBlank()) {
        ReelErrorDialog(
            errorMessage = reel.errorMessage,
            onRetry = { showErrorDialog = false; onRetry() },
            onDelete = { showErrorDialog = false; onDelete() },
            onOpenSettings = { showErrorDialog = false; onOpenSettings() },
            onDismiss = { showErrorDialog = false }
        )
    }
}

@Composable
fun ReelCompactRow(
    reel: ReelEntity,
    clickEnabled: Boolean = true,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onRetry: () -> Unit = {},
    onDelete: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    val colors = LocalSavyorColors.current
    val isProcessing = reel.processingState in setOf("QUEUED", "DOWNLOADING", "UPLOADING", "ANALYZING", "FRAMES") ||
        reel.status.equals("PROCESSING", ignoreCase = true)
    val isFailed = reel.processingState == "FAILED" || reel.status.equals("FAILED", ignoreCase = true)
    var showErrorDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.background(colors.ctaBg.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                else Modifier
            )
            .springPressClickable(enabled = clickEnabled, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceRecessed),
            contentAlignment = Alignment.Center
        ) {
            var thumbLoadFailed by remember(reel.thumbnailPath) { mutableStateOf(false) }
            val hasThumbPath = !reel.thumbnailPath.isNullOrBlank() && !thumbLoadFailed
            if (isProcessing) {
                CircularProgressPercentRing(
                    progress = processingProgressFraction(reel),
                    sizeDp = 30.dp,
                    strokeDp = 2.dp,
                    showText = false
                )
            } else if (hasThumbPath) {
                val context = LocalContext.current
                val imageRequest = remember(reel.thumbnailPath) {
                    ImageRequest.Builder(context)
                        .data(File(reel.thumbnailPath!!))
                        .memoryCacheKey("compact_${reel.thumbnailPath}")
                        .allowHardware(true)
                        .size(160, 160)
                        .build()
                }
                AsyncImage(
                    model = imageRequest,
                    contentDescription = reel.title,
                    onError = { thumbLoadFailed = true },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.PlayCircle,
                    contentDescription = null,
                    tint = colors.inkMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sanitizeDisplayTitle(reel, isProcessing, isFailed),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = colors.inkPrimary
            )
            if (isProcessing) {
                val pct = (processingProgressFraction(reel) * 100f).roundToInt()
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted
                )
            } else if (isFailed && !reel.errorMessage.isNullOrBlank()) {
                Text(
                    text = reel.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.errorFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                val handle = reel.creatorUsername.ifBlank { reel.creator }.removePrefix("@")
                val meta = if (handle.isNotBlank()) "@$handle · ${reel.category}" else reel.category
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isFailed) {
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = { showErrorDialog = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text("Inspect", fontFamily = SavyorSansFamily, fontSize = 11.5.sp, color = colors.errorFg)
            }
        } else if (!isProcessing && reel.status.equals("UNREAD", ignoreCase = true)) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(colors.unreadFg)
            )
        }
    }

    if (showErrorDialog && !reel.errorMessage.isNullOrBlank()) {
        ReelErrorDialog(
            errorMessage = reel.errorMessage,
            onRetry = { showErrorDialog = false; onRetry() },
            onDelete = { showErrorDialog = false; onDelete() },
            onOpenSettings = { showErrorDialog = false; onOpenSettings() },
            onDismiss = { showErrorDialog = false }
        )
    }
}

@Composable
fun EmptyLibraryView(onAddClick: () -> Unit) {
    val colors = LocalSavyorColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = colors.surfaceCard,
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        tint = colors.inkPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Your library is calm",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.inkPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Share any Instagram reel to Savyor, or tap below to paste a reel link.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onAddClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.ctaBg,
                    contentColor = colors.ctaFg
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Save Reel", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
fun EmptySearchView(
    query: String,
    onClearSearch: () -> Unit
) {
    val colors = LocalSavyorColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = colors.inkMuted.copy(alpha = 0.5f),
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "No matching reels",
                style = MaterialTheme.typography.titleLarge,
                color = colors.inkPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (query.isNotBlank()) "No notes, transcripts, or creators matched \"$query\"." else "No reels match the active filters.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            TextButton(
                onClick = onClearSearch,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = if (query.isNotBlank()) "Clear search" else "Clear filters",
                    fontFamily = SavyorSansFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.inkPrimary
                )
            }
        }
    }
}

@Composable
fun EmptyCategoryView(
    categoryName: String,
    onAddClick: () -> Unit
) {
    val colors = LocalSavyorColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = colors.surfaceCard,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = colors.inkPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Nothing in $categoryName yet",
                style = MaterialTheme.typography.titleLarge,
                color = colors.inkPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Share a Reel or video to save it here",
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onAddClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.ctaBg,
                    contentColor = colors.ctaFg
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Save Video", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun BatchActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val fg = when {
        !enabled -> colors.inkMuted.copy(alpha = 0.45f)
        isDestructive -> colors.errorFg
        else -> colors.inkPrimary
    }
    val bg = if (isDestructive && enabled) colors.errorBg else colors.surfaceCard
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, if (isDestructive && enabled) colors.errorFg.copy(alpha = 0.25f) else colors.borderSubtle),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                fontFamily = SavyorSansFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = fg
            )
        }
    }
}
