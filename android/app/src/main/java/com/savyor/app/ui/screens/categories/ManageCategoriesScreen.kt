package com.savyor.app.ui.screens.categories

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.savyor.app.R
import com.savyor.app.data.local.entity.CategoryEntity
import com.savyor.app.ui.theme.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ManageCategoriesScreen(
    viewModel: ManageCategoriesViewModel,
    onNavigateBack: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val haptic = LocalHapticFeedback.current
    val categoriesWithCounts by viewModel.categoriesWithCounts.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var showAddDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var deletingCategory by remember { mutableStateOf<CategoryWithCount?>(null) }

    var orderedList by remember(categoriesWithCounts) { mutableStateOf(categoriesWithCounts) }
    var draggingCategoryId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    fun onStartDrag(id: Long) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        draggingCategoryId = id
        dragOffsetY = 0f
    }

    fun onDragDelta(id: Long, deltaY: Float) {
        dragOffsetY += deltaY
        val currentIdx = orderedList.indexOfFirst { it.category.id == id }
        if (currentIdx < 0) return

        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val currentItemInfo = visibleItems.firstOrNull { it.key == id } ?: return
        val itemHeight = currentItemInfo.size.toFloat().coerceAtLeast(1f)

        if (dragOffsetY > itemHeight * 0.5f && currentIdx < orderedList.lastIndex) {
            val nextItem = orderedList[currentIdx + 1]
            if (!nextItem.category.name.equals("Other", ignoreCase = true)) {
                val mutable = orderedList.toMutableList()
                val moved = mutable.removeAt(currentIdx)
                mutable.add(currentIdx + 1, moved)
                orderedList = mutable
                dragOffsetY -= itemHeight
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        } else if (dragOffsetY < -itemHeight * 0.5f && currentIdx > 0) {
            val prevItem = orderedList[currentIdx - 1]
            if (!prevItem.category.name.equals("Other", ignoreCase = true)) {
                val mutable = orderedList.toMutableList()
                val moved = mutable.removeAt(currentIdx)
                mutable.add(currentIdx - 1, moved)
                orderedList = mutable
                dragOffsetY += itemHeight
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    fun onFinishDrag() {
        if (draggingCategoryId != null) {
            draggingCategoryId = null
            dragOffsetY = 0f
            viewModel.reorderCategories(orderedList.map { it.category.id })
        }
    }

    fun onCancelDrag() {
        draggingCategoryId = null
        dragOffsetY = 0f
        orderedList = categoriesWithCounts
    }

    LaunchedEffect(Unit) {
        viewModel.userFeedback.collect { message ->
            snackbarHostState.showSnackbar(message)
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onNavigateBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Back",
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Manage Categories",
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.inkPrimary
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            LazyColumn(
                state = listState,
                userScrollEnabled = draggingCategoryId == null,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = navBarBottom + 104.dp,
                    start = SavyorPageMargin,
                    end = SavyorPageMargin
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "header_subtitle") {
                    Column(modifier = Modifier.padding(bottom = 4.dp)) {
                        Text(
                            text = "Topics",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.inkMuted
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "Drag the handle bars to reorder topics, or rename custom ones",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary
                        )
                    }
                }

                itemsIndexed(orderedList, key = { _, item -> item.category.id }) { _, item ->
                    val category = item.category
                    val isOther = category.name.equals("Other", ignoreCase = true)
                    val isDragging = draggingCategoryId == category.id
                    val dragScale by animateFloatAsState(
                        targetValue = if (isDragging) 1.02f else 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "cat_row_drag_scale"
                    )

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .then(
                                if (isDragging) Modifier
                                else Modifier.animateItemPlacement(
                                    spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            )
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                scaleX = dragScale
                                scaleY = dragScale
                            }
                            .then(
                                if (!isOther) {
                                    Modifier.pointerInput(category.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { onStartDrag(category.id) },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                onDragDelta(category.id, dragAmount.y)
                                            },
                                            onDragEnd = { onFinishDrag() },
                                            onDragCancel = { onCancelDrag() }
                                        )
                                    }
                                } else Modifier
                            ),
                        shape = RoundedCornerShape(SavyorCardRadius),
                        color = if (isDragging) colors.surfaceElevated else colors.surfaceCard,
                        shadowElevation = if (isDragging) 8.dp else 0.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!isOther) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .pointerInput(category.id) {
                                            detectDragGestures(
                                                onDragStart = { onStartDrag(category.id) },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    onDragDelta(category.id, dragAmount.y)
                                                },
                                                onDragEnd = { onFinishDrag() },
                                                onDragCancel = { onCancelDrag() }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DragHandle,
                                        contentDescription = "Reorder ${category.name}",
                                        tint = if (isDragging) colors.inkPrimary else colors.inkMuted,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = category.name,
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.inkPrimary
                                    )
                                    if (category.isDefault) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = colors.surfaceRecessed
                                        ) {
                                            Text(
                                                text = if (isOther) "Fallback" else "Default",
                                                fontFamily = SavyorSansFamily,
                                                fontSize = 10.5.sp,
                                                color = colors.inkMuted,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = pluralStringResource(R.plurals.saved_reels_count, item.reelCount, item.reelCount),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }

                            if (!isOther) {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        editingCategory = category
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Edit,
                                        contentDescription = "Rename category",
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                if (!category.isDefault) {
                                    IconButton(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            deletingCategory = item
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = "Delete category",
                                            tint = colors.errorFg,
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

        Surface(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                showAddDialog = true
            },
            shape = RoundedCornerShape(26.dp),
            color = colors.ctaBg,
            contentColor = colors.ctaFg,
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
                .height(48.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = SavyorPageMargin)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Add Topic",
                    fontFamily = SavyorSansFamily,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 80.dp)
        )
    }

    if (showAddDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text("New Category", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Category name", fontFamily = SavyorSansFamily, fontSize = 12.sp) },
                    placeholder = { Text("e.g. Photography", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            viewModel.addCategory(newName)
                            showAddDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaFg),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Create", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                }
            }
        )
    }

    editingCategory?.let { cat ->
        var renameInput by remember { mutableStateOf(cat.name) }
        AlertDialog(
            onDismissRequest = { editingCategory = null },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Rename Category", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                Column {
                    Text(
                        text = "Renaming updates all saved reels in this category and keeps AI suggestions in sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameInput.isNotBlank()) {
                            viewModel.renameCategory(cat.name, renameInput)
                            editingCategory = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaFg),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Rename", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingCategory = null }) {
                    Text("Cancel", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                }
            }
        )
    }

    deletingCategory?.let { item ->
        val cat = item.category
        AlertDialog(
            onDismissRequest = { deletingCategory = null },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Delete \"${cat.name}\"?", style = MaterialTheme.typography.titleLarge, color = colors.errorFg)
            },
            text = {
                val countText = pluralStringResource(R.plurals.saved_reels_count, item.reelCount, item.reelCount)
                Text(
                    text = "This category currently has $countText.\n\nDeleting it will safely move those reels to \"Other\". Your reels and notes will not be deleted.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteCategory(cat.name)
                        deletingCategory = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.errorFg, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Delete & Reassign", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingCategory = null }) {
                    Text("Cancel", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                }
            }
        )
    }
}
