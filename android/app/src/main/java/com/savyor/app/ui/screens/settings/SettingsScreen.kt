package com.savyor.app.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savyor.app.BuildConfig
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.local.ReminderPreferences
import kotlinx.coroutines.launch
import com.savyor.app.data.remote.GeminiModelOption
import com.savyor.app.ui.components.BulkImportSheet
import com.savyor.app.ui.theme.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToManageCategories: () -> Unit = {},
    onNavigateToUpdate: () -> Unit = {},
    onReplayTutorial: () -> Unit = {}
) {
    val colors = LocalSavyorColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val maskedApiKey by viewModel.maskedApiKey.collectAsState()
    val isWifiOnly by viewModel.isWifiOnly.collectAsState()
    val showUseWhenCues by viewModel.showUseWhenCues.collectAsState()
    val shareAnonymousDiagnostics by viewModel.shareAnonymousDiagnostics.collectAsState()
    val reminderDelayHours by viewModel.reminderDelayHours.collectAsState()
    val reminderDisplayLabel by viewModel.reminderDisplayLabel.collectAsState()
    val reminderEnabled by viewModel.reminderEnabled.collectAsState()
    val reminderIntervalHours by viewModel.reminderIntervalHours.collectAsState()
    val reminderPreferredHour by viewModel.reminderPreferredHour.collectAsState()
    val reminderIncludeStarredOnly by viewModel.reminderIncludeStarredOnly.collectAsState()
    val reminderQuietHoursEnabled by viewModel.reminderQuietHoursEnabled.collectAsState()
    val isSendingTestReminder by viewModel.isSendingTestReminder.collectAsState()
    val bufferedDiagnosticsCount by viewModel.bufferedDiagnosticsCount.collectAsState()
    val quotaSnapshot by viewModel.quotaSnapshot.collectAsState()
    val ytDlpVersion by viewModel.ytDlpVersion.collectAsState()
    val ytDlpLatestVersion by viewModel.ytDlpLatestVersion.collectAsState()
    val ytDlpUpdateStatus by viewModel.ytDlpUpdateStatus.collectAsState()
    val ytDlpLastCheckedMs by viewModel.ytDlpLastCheckedMs.collectAsState()
    val isUpdatingEngine by viewModel.isUpdatingEngine.collectAsState()
    val isTestingConnection by viewModel.isTestingConnection.collectAsState()
    val connectionStatus by viewModel.connectionTestStatus.collectAsState()
    val storageStats by viewModel.storageStats.collectAsState()
    val isBackingUp by viewModel.isBackingUp.collectAsState()
    val isRestoring by viewModel.isRestoring.collectAsState()
    val isExportingTelemetry by viewModel.isExportingTelemetry.collectAsState()
    val isExportingVideos by viewModel.isExportingVideos.collectAsState()
    val videoExportProgressText by viewModel.videoExportProgressText.collectAsState()
    val lastBackupMs by viewModel.lastBackupMs.collectAsState()
    val autoBackupEnabled by viewModel.autoBackupEnabled.collectAsState()
    val autoBackupTreeUri by viewModel.autoBackupTreeUri.collectAsState()
    val lastAutoBackupMs by viewModel.lastAutoBackupMs.collectAsState()
    val trashedReels by viewModel.trashedReels.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val geminiModel by viewModel.geminiModel.collectAsState()
    val availableAppUpdate by viewModel.availableAppUpdate.collectAsState()
    val appUpdateStatus by viewModel.appUpdateStatus.collectAsState()
    val appUpdateDownloadProgress by viewModel.appUpdateDownloadProgress.collectAsState()
    val categories by viewModel.categories.collectAsState()
    val discoveredImportItems by viewModel.discoveredImportItems.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var pendingNotificationAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingNotificationAction?.invoke()
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Notification permission is required for reminders")
            }
        }
        pendingNotificationAction = null
    }
    fun runWithNotificationPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNotificationAction = action
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showAppUpdateDialog by remember { mutableStateOf(false) }
    var showReminderMenu by remember { mutableStateOf(false) }
    var showCustomReminderDialog by remember { mutableStateOf(false) }
    var showClearSnapshotsDialog by remember { mutableStateOf(false) }
    var showBulkImportSheet by remember { mutableStateOf(false) }
    var showVideoExportSheet by remember { mutableStateOf(false) }
    var showTrashSheet by remember { mutableStateOf(false) }
    var pendingVideoExportFavorites by remember { mutableStateOf(true) }
    var pendingVideoExportCategory by remember { mutableStateOf<String?>(null) }
    var pendingExportIncludeSnapshots by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        viewModel.refreshQuota()
        viewModel.backupRestoreMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.exportBackup(uri, includeSnapshots = pendingExportIncludeSnapshots)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.importBackup(uri)
        }
    }

    val exportVideoZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.exportCompressedVideos(
                uri = uri,
                favoritesOnly = pendingVideoExportFavorites,
                categoryName = pendingVideoExportCategory
            )
        }
    }

    val exportTelemetryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.exportTelemetry(uri)
        }
    }

    val autoBackupTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.setAutoBackupFolder(uri)
        }
    }

    val bulkImportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.discoverBulkImportFromUri(uri)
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
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                            text = "Settings",
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.inkPrimary
                        )
                    }
                }
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("settings_list"),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = navBarBottom + 36.dp,
                    start = SavyorPageMargin,
                    end = SavyorPageMargin
                ),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // 1. Appearance
                item {
                    SectionLabel("Appearance")
                    Spacer(modifier = Modifier.height(8.dp))

                    MatteSettingsGroup {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Theme",
                                fontFamily = SavyorSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.5.sp,
                                color = colors.inkPrimary
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = colors.surfaceRecessed,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    SavyorThemeMode.entries.forEach { mode ->
                                        val selected = themeMode == mode
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (selected) colors.surfaceElevated else Color.Transparent)
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    viewModel.setThemeMode(mode)
                                                }
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = mode.label,
                                                fontFamily = SavyorSansFamily,
                                                fontSize = 13.sp,
                                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                                color = if (selected) colors.inkPrimary else colors.inkMuted
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SettingsHairline()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Quick context cue",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Show short when-to-open cues at the bottom of notes",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Switch(
                                checked = showUseWhenCues,
                                onCheckedChange = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.setShowUseWhenCues(it)
                                },
                                colors = savyorSwitchColors(colors)
                            )
                        }

                        SettingsHairline()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.resetOnboardingForReplay()
                                    onReplayTutorial()
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Replay tutorial",
                                fontFamily = SavyorSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.5.sp,
                                color = colors.inkPrimary
                            )
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = colors.inkMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // 1b. Reminders
                item {
                    SectionLabel("Reminders")
                    Spacer(modifier = Modifier.height(8.dp))

                    MatteSettingsGroup {
                        // Enable Smart Reminders toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Smart Reminders",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Periodic nudge to review saved unread reels",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Switch(
                                checked = reminderEnabled,
                                onCheckedChange = { enabled ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (enabled) {
                                        runWithNotificationPermission {
                                            viewModel.setReminderEnabled(true)
                                        }
                                    } else {
                                        viewModel.setReminderEnabled(false)
                                    }
                                },
                                colors = savyorSwitchColors(colors)
                            )
                        }

                        SettingsHairline()

                        // Frequency selector
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Frequency",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Text(
                                    text = ReminderPreferences.formatIntervalLabel(reminderIntervalHours),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val frequencyOptions = listOf(
                                    12 to "12h",
                                    24 to "24h",
                                    48 to "48h",
                                    72 to "72h",
                                    168 to "Weekly"
                                )
                                frequencyOptions.forEach { (hrs, label) ->
                                    val selected = reminderIntervalHours == hrs
                                    Surface(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.setReminderIntervalHours(hrs)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) colors.ctaBg else colors.surfaceRecessed,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = label,
                                                fontFamily = SavyorSansFamily,
                                                fontSize = 12.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (selected) colors.ctaFg else colors.inkSecondary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SettingsHairline()

                        // Preferred time presets
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Preferred time",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Text(
                                    text = ReminderPreferences.formatPreferredHourLabel(reminderPreferredHour),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val timePresets = listOf(
                                    9 to "Morning",
                                    14 to "Afternoon",
                                    19 to "Evening"
                                )
                                timePresets.forEach { (hour, label) ->
                                    val selected = reminderPreferredHour == hour
                                    Surface(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.setReminderPreferredHour(hour)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) colors.ctaBg else colors.surfaceRecessed,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = label,
                                                fontFamily = SavyorSansFamily,
                                                fontSize = 12.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (selected) colors.ctaFg else colors.inkSecondary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SettingsHairline()

                        // Quiet hours toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Quiet hours",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Pause reminders between 22:00 and 08:00",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Switch(
                                checked = reminderQuietHoursEnabled,
                                onCheckedChange = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.setReminderQuietHoursEnabled(it)
                                },
                                colors = savyorSwitchColors(colors)
                            )
                        }

                        SettingsHairline()

                        // Starred only toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Starred only",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Only remind about starred unread reels",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Switch(
                                checked = reminderIncludeStarredOnly,
                                onCheckedChange = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.setReminderIncludeStarredOnly(it)
                                },
                                colors = savyorSwitchColors(colors)
                            )
                        }

                        SettingsHairline()

                        // Send Test Reminder button
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Test notification",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Preview how a reminder notification looks",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Surface(
                                onClick = {
                                    if (!isSendingTestReminder) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        runWithNotificationPermission {
                                            viewModel.sendTestReminder()
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = colors.surfaceRecessed,
                                border = BorderStroke(1.dp, colors.borderSubtle)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isSendingTestReminder) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.inkPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.NotificationsActive,
                                            contentDescription = null,
                                            tint = colors.inkPrimary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Text(
                                        text = "Send Test Reminder",
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.inkPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Gemini AI
                item {
                    SectionLabel("Gemini AI")
                    Spacer(modifier = Modifier.height(8.dp))

                    val localResetTime = remember(quotaSnapshot.dateKeyPt) {
                        QuotaTracker.formattedLocalResetTime()
                    }
                    MatteSettingsGroup {
                        // Daily AI Quota circular ring + local reset time
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QuotaCircularRing(remainingPercent = quotaSnapshot.remainingPercent)
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Daily quota remaining",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                val detailText = if (quotaSnapshot.hit429) {
                                    "Rate limited · Resets at $localResetTime"
                                } else {
                                    "Today: ${quotaSnapshot.requestsUsed} requests · Resets at $localResetTime"
                                }
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (quotaSnapshot.hit429) colors.errorFg else colors.inkMuted
                                )
                            }
                        }

                        SettingsHairline()

                        // API Key Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "API key",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = maskedApiKey,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            SettingsActionButton(
                                text = "Set key",
                                onClick = { showApiKeyDialog = true }
                            )
                        }

                        SettingsHairline()

                        // Single Collapsed AI Model Row (no raw model IDs on main screen)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showModelSheet = true
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "AI model",
                                fontFamily = SavyorSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.5.sp,
                                color = colors.inkPrimary
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val shortLabel = when (geminiModel) {
                                    GeminiModelOption.AUTO -> "Auto"
                                    else -> geminiModel.displayName
                                }
                                Text(
                                    text = shortLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        SettingsHairline()

                        // Test Connection Row
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SettingsActionButton(
                                    text = "Test connection",
                                    enabled = !isTestingConnection,
                                    isLoading = isTestingConnection,
                                    onClick = { viewModel.testGeminiConnection() }
                                )

                                when {
                                    isTestingConnection -> {
                                        Text(
                                            text = "Testing...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.inkSecondary
                                        )
                                    }
                                    !connectionStatus.isNullOrBlank() -> {
                                        val isSuccess = connectionStatus!!.startsWith("Connected")
                                        Text(
                                            text = if (isSuccess) "Connected" else "Failed",
                                            fontFamily = SavyorSansFamily,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isSuccess) colors.triedFg else colors.errorFg
                                        )
                                    }
                                }
                            }
                            if (!connectionStatus.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = connectionStatus!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                        }
                    }
                }

                // 3. Downloads
                item {
                    SectionLabel("Downloads")
                    Spacer(modifier = Modifier.height(8.dp))

                    MatteSettingsGroup {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "Wi-Fi only downloads",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    "Only process reels on unmetered Wi-Fi",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Switch(
                                checked = isWifiOnly,
                                onCheckedChange = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.setWifiOnly(it)
                                },
                                colors = savyorSwitchColors(colors)
                            )
                        }

                        SettingsHairline()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showBulkImportSheet = true
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "Import from Instagram",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    "Bulk import saved_posts.json / .zip or pasted links",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(20.dp))
                        }

                        SettingsHairline()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "yt-dlp engine",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                val statusSummary = when (ytDlpUpdateStatus) {
                                    "UP_TO_DATE" -> "$ytDlpVersion · Up to date"
                                    "UPDATE_AVAILABLE" -> "$ytDlpVersion · Update available ($ytDlpLatestVersion)"
                                    "CHECKING" -> "$ytDlpVersion · Checking..."
                                    else -> ytDlpVersion
                                }
                                Text(
                                    text = statusSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                                if (ytDlpLastCheckedMs > 0L) {
                                    val rel = DateUtils.getRelativeTimeSpanString(
                                        ytDlpLastCheckedMs,
                                        System.currentTimeMillis(),
                                        DateUtils.MINUTE_IN_MILLIS
                                    )
                                    Text(
                                        text = "Checked $rel",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontSize = 11.5.sp,
                                        color = colors.inkMuted
                                    )
                                }
                            }
                            SettingsActionButton(
                                text = "Update",
                                enabled = !isUpdatingEngine,
                                isLoading = isUpdatingEngine,
                                onClick = { viewModel.updateYtDlpEngine() }
                            )
                        }

                        SettingsHairline()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onNavigateToUpdate()
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "Savyor app version",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                val appSub = when (appUpdateStatus) {
                                    "UP_TO_DATE" -> "v${BuildConfig.VERSION_NAME} · Up to date (tap for release notes)"
                                    "UPDATE_AVAILABLE" -> "v${BuildConfig.VERSION_NAME} · v${availableAppUpdate?.versionName ?: ""} available"
                                    "DOWNLOADING" -> "Downloading update $appUpdateDownloadProgress%"
                                    "READY_TO_INSTALL" -> "Ready to install"
                                    "ERROR" -> "v${BuildConfig.VERSION_NAME} · Check failed"
                                    else -> "v${BuildConfig.VERSION_NAME} · Tap for updates & changelog"
                                }
                                Text(
                                    text = appSub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            val hasUpdate = availableAppUpdate != null
                            val btnLabel = when (appUpdateStatus) {
                                "READY_TO_INSTALL" -> "Install"
                                "DOWNLOADING" -> "$appUpdateDownloadProgress%"
                                else -> if (hasUpdate) "Update" else "Check"
                            }
                            SettingsActionButton(
                                text = btnLabel,
                                enabled = appUpdateStatus != "CHECKING",
                                isLoading = appUpdateStatus == "CHECKING" || appUpdateStatus == "DOWNLOADING",
                                onClick = {
                                    if (hasUpdate) onNavigateToUpdate()
                                    else viewModel.checkForAppUpdate(force = true)
                                }
                            )
                        }
                    }
                }

                // 4. Organization
                item {
                    SectionLabel("Organization")
                    Spacer(modifier = Modifier.height(8.dp))

                    MatteSettingsGroup {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onNavigateToManageCategories()
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        "Manage categories",
                                        fontFamily = SavyorSansFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.5.sp,
                                        color = colors.inkPrimary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        "Add, rename, and reorder topics",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkMuted
                                    )
                                }
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // 5. Backup
                item {
                    SectionLabel("Backup")
                    Spacer(modifier = Modifier.height(8.dp))

                    MatteSettingsGroup {
                        // Full backup (.zip)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "Full backup (.zip)",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    "Database and all WebP snapshots to Drive or Files",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                                if (lastBackupMs > 0L) {
                                    val formattedDate = remember(lastBackupMs) {
                                        java.text.SimpleDateFormat("MMM d, yyyy · h:mm a", java.util.Locale.getDefault())
                                            .format(java.util.Date(lastBackupMs))
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = "Last backup: $formattedDate",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.triedFg
                                    )
                                }
                            }
                            SettingsActionButton(
                                text = "Export",
                                enabled = !isBackingUp && !isRestoring,
                                isLoading = isBackingUp,
                                onClick = {
                                    pendingExportIncludeSnapshots = true
                                    exportBackupLauncher.launch("savyor-full-backup-${System.currentTimeMillis()}.zip")
                                }
                            )
                        }

                        SettingsHairline()

                        // Restore from Backup (.zip)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "Restore from backup (.zip)",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    "Restore notes, categories, and snapshots",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            SettingsActionButton(
                                text = "Restore",
                                enabled = !isBackingUp && !isRestoring,
                                isLoading = isRestoring,
                                onClick = {
                                    importBackupLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                                }
                            )
                        }

                        SettingsHairline()

                        // Weekly Auto-Backup to SAF folder
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        "Weekly auto-backup",
                                        fontFamily = SavyorSansFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.5.sp,
                                        color = colors.inkPrimary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val autoSub = when {
                                        autoBackupTreeUri.isBlank() -> "Choose a folder to keep the last 3 backups"
                                        lastAutoBackupMs > 0L -> {
                                            val fmt = remember(lastAutoBackupMs) {
                                                java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.getDefault())
                                                    .format(java.util.Date(lastAutoBackupMs))
                                            }
                                            "Folder linked · Last run: $fmt"
                                        }
                                        else -> "Folder linked · Scheduled weekly"
                                    }
                                    Text(
                                        text = autoSub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkMuted
                                    )
                                }
                                Switch(
                                    checked = autoBackupEnabled && autoBackupTreeUri.isNotBlank(),
                                    onCheckedChange = { checked ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (checked && autoBackupTreeUri.isBlank()) {
                                            autoBackupTreeLauncher.launch(null)
                                        } else {
                                            viewModel.setAutoBackupEnabled(checked)
                                        }
                                    },
                                    colors = savyorSwitchColors(colors)
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            SettingsActionButton(
                                text = if (autoBackupTreeUri.isBlank()) "Select Folder" else "Change Folder",
                                enabled = true,
                                isLoading = false,
                                onClick = { autoBackupTreeLauncher.launch(null) }
                            )
                        }

                        SettingsHairline()

                        // Recently Deleted (Trash)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showTrashSheet = true
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "Recently deleted (Trash)",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${trashedReels.size} item${if (trashedReels.size == 1) "" else "s"} · auto-purged after 30 days",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = "Open Trash",
                                tint = colors.inkMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        SettingsHairline()

                        // Export compressed videos (Favorites / Category)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isExportingVideos) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showVideoExportSheet = true
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "Export compressed videos",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (isExportingVideos) videoExportProgressText else "Re-fetch Favorites or a category, compress natively, and save .zip",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isExportingVideos) colors.unreadFg else colors.inkMuted
                                )
                            }
                            if (isExportingVideos) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.inkPrimary)
                            } else {
                                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                // 6. Storage
                item {
                    SectionLabel("Storage")
                    Spacer(modifier = Modifier.height(8.dp))

                    MatteSettingsGroup {
                        Column(modifier = Modifier.padding(16.dp)) {
                            StorageRow(label = "Notes & FTS database", bytes = storageStats.dbSizeBytes)
                            SettingsHairline(modifier = Modifier.padding(vertical = 8.dp))
                            StorageRow(label = "Visual WebP snapshots", bytes = storageStats.snapshotsSizeBytes)
                            SettingsHairline(modifier = Modifier.padding(vertical = 8.dp))
                            StorageRow(
                                label = "Permanent video storage",
                                subtitle = "Auto-cleaned after analysis",
                                bytes = storageStats.videoSizeBytes
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            SettingsActionButton(
                                text = "Clear snapshots cache",
                                isDestructive = true,
                                onClick = { showClearSnapshotsDialog = true }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Clears key-moment frames only. Cover thumbnails are always preserved.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted
                            )
                        }
                    }
                }

                // 7. Device
                item {
                    SectionLabel("Device")
                    Spacer(modifier = Modifier.height(8.dp))

                    val (oemTitle, oemGuidance) = remember { oemBatteryGuidance() }
                    MatteSettingsGroup {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.BatteryChargingFull, contentDescription = null, tint = colors.inkPrimary, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    oemTitle,
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = oemGuidance,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            SettingsActionButton(
                                text = "Open app settings",
                                onClick = {
                                    try {
                                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                    }
                                }
                            )
                        }
                    }
                }

                // 8. Diagnostics (quiet bottom section)
                item {
                    SectionLabel("Diagnostics")
                    Spacer(modifier = Modifier.height(8.dp))

                    MatteSettingsGroup {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Share anonymous diagnostics",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Sends only crash codes, model fallbacks, and stage timings — never Reel links, notes, or API keys",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            Switch(
                                checked = shareAnonymousDiagnostics,
                                onCheckedChange = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.setShareAnonymousDiagnostics(it)
                                },
                                colors = savyorSwitchColors(colors)
                            )
                        }

                        SettingsHairline()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    "Export processing telemetry (.json)",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    "Save local stage timings and device specs",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            SettingsActionButton(
                                text = "Export",
                                enabled = !isExportingTelemetry,
                                isLoading = isExportingTelemetry,
                                onClick = {
                                    exportTelemetryLauncher.launch("savyor-telemetry-${System.currentTimeMillis()}.json")
                                }
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        )
    }

    // AI Model Selector Matte Bottom Sheet
    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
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
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "AI model",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.inkPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                GeminiModelOption.entries.forEach { option ->
                    val selected = geminiModel == option
                    val subtitle = when (option) {
                        GeminiModelOption.AUTO -> "Smart fallback across Gemini Flash models"
                        GeminiModelOption.GEMINI_3_8_FLASH -> "Best multimodal quality & speed"
                        GeminiModelOption.GEMINI_3_5_FLASH_LITE -> "Fastest & lightest quota usage"
                    }
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setGeminiModel(option)
                            showModelSheet = false
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) colors.surfaceCard else Color.Transparent,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = option.displayName,
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Clear Snapshots Confirmation (Clarifies Cover Thumbnails Preserved)
    if (showClearSnapshotsDialog) {
        AlertDialog(
            onDismissRequest = { showClearSnapshotsDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Clear snapshots cache?", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                Text(
                    "This removes extracted key-moment frames to free space. Your cover thumbnails and notes are always preserved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearSnapshots()
                        showClearSnapshotsDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.errorFg, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Clear moments", fontFamily = SavyorSansFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearSnapshotsDialog = false }) {
                    Text("Cancel", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                }
            }
        )
    }

    // Export Compressed Videos Sheet (Favorites / Category)
    if (showVideoExportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showVideoExportSheet = false },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            containerColor = colors.surfaceElevated,
            scrimColor = Color.Black.copy(alpha = 0.45f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Export compressed videos",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.inkPrimary
                )
                Text(
                    text = "Choose a group to re-fetch, compress with native MediaCodec, and save as a .zip.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))

                Surface(
                    onClick = {
                        pendingVideoExportFavorites = true
                        pendingVideoExportCategory = null
                        showVideoExportSheet = false
                        exportVideoZipLauncher.launch("savyor-favorites-videos-${System.currentTimeMillis()}.zip")
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Starred favorites",
                            fontFamily = SavyorSansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            color = colors.inkPrimary
                        )
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(20.dp))
                    }
                }

                categories.forEach { cat ->
                    Surface(
                        onClick = {
                            pendingVideoExportFavorites = false
                            pendingVideoExportCategory = cat.name
                            showVideoExportSheet = false
                            val safe = cat.name.lowercase().replace(Regex("[^a-z0-9]+"), "-")
                            exportVideoZipLauncher.launch("savyor-$safe-videos-${System.currentTimeMillis()}.zip")
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceCard,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = cat.name,
                                fontFamily = SavyorSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = colors.inkPrimary
                            )
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }

    if (showTrashSheet) {
        val trashSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showTrashSheet = false },
            sheetState = trashSheetState,
            containerColor = colors.surfaceElevated,
            scrimColor = Color.Black.copy(alpha = 0.56f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Recently deleted", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
                        Text(
                            "Items are permanently removed after 30 days",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkMuted
                        )
                    }
                    if (trashedReels.isNotEmpty()) {
                        TextButton(onClick = { viewModel.emptyTrash() }) {
                            Text("Empty Trash", color = colors.errorFg, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                if (trashedReels.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Trash is empty", style = MaterialTheme.typography.bodyMedium, color = colors.inkMuted)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(trashedReels.size, key = { trashedReels[it].shortcode }) { idx ->
                            val item = trashedReels[idx]
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceCard,
                                border = BorderStroke(1.dp, colors.borderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title.ifBlank { item.category },
                                            style = MaterialTheme.typography.titleMedium,
                                            color = colors.inkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.category,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.inkMuted
                                        )
                                    }
                                    TextButton(onClick = { viewModel.restoreFromTrash(item.shortcode) }) {
                                        Text("Restore", color = colors.inkPrimary, fontSize = 12.5.sp)
                                    }
                                    TextButton(onClick = { viewModel.permanentlyDeleteFromTrash(item.shortcode) }) {
                                        Text("Delete", color = colors.errorFg, fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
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

    // Set API Key Dialog
    if (showApiKeyDialog) {
        val clipboardManager = LocalClipboardManager.current
        val initialKey = remember(showApiKeyDialog) { viewModel.getEditableApiKey() }
        var keyInput by remember(showApiKeyDialog) { mutableStateOf(initialKey) }
        var showKeyPlaintext by remember(showApiKeyDialog) { mutableStateOf(false) }
        var keyError by remember(showApiKeyDialog) { mutableStateOf<String?>(null) }

        fun submitKey() {
            val cleaned = keyInput.trim().replace(Regex("\\s+"), "")
            if (cleaned.length < 10) {
                keyError = "Enter a valid Gemini API key"
                return
            }
            viewModel.saveApiKey(cleaned)
            showApiKeyDialog = false
        }

        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Gemini API key", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                Column {
                    Text(
                        "Stored securely in Android Keystore encrypted storage and never leaves your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = {
                            keyInput = it.replace("\n", "").replace("\r", "")
                            keyError = null
                        },
                        placeholder = { Text("Paste Gemini API key...", fontSize = 13.sp) },
                        singleLine = true,
                        isError = keyError != null,
                        visualTransformation = if (showKeyPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            autoCorrect = false,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitKey() }),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (keyInput.isNotEmpty()) {
                                    IconButton(onClick = { showKeyPlaintext = !showKeyPlaintext }, modifier = Modifier.size(32.dp)) {
                                        Icon(
                                            imageVector = if (showKeyPlaintext) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (showKeyPlaintext) "Hide key" else "Show key",
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(onClick = { keyInput = ""; keyError = null }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Clear input", tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    IconButton(
                                        onClick = {
                                            val clip = clipboardManager.getText()?.text?.trim()?.replace(Regex("\\s+"), "")
                                            if (!clip.isNullOrBlank()) {
                                                keyInput = clip
                                                keyError = null
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste API key", tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (keyError != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(text = keyError!!, style = MaterialTheme.typography.bodySmall, color = colors.errorFg)
                    }
                    if (initialKey.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                viewModel.clearApiKey()
                                showApiKeyDialog = false
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text("Remove saved key", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.errorFg)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { submitKey() },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaFg),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save & Test", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Cancel", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                }
            }
        )
    }

    // OTA App Update Dialog
    if (showAppUpdateDialog && availableAppUpdate != null) {
        val info = availableAppUpdate!!
        val isDownloading = appUpdateStatus == "DOWNLOADING"
        val mb = "%.1f".format(info.asset.sizeBytes.toDouble() / (1024 * 1024))
        AlertDialog(
            onDismissRequest = { if (!isDownloading) showAppUpdateDialog = false },
            containerColor = colors.surfaceElevated,
            title = {
                Text("Savyor v${info.versionName} Available", style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Package: ${info.asset.name} ($mb MB)", style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
                    if (info.releaseNotes.isNotBlank()) {
                        Text(text = info.releaseNotes, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary, maxLines = 8)
                    }
                    if (isDownloading) {
                        LinearProgressIndicator(
                            progress = { (appUpdateDownloadProgress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = colors.unreadFg,
                            trackColor = colors.surfaceRecessed
                        )
                        Text("Downloading update... $appUpdateDownloadProgress%", style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.downloadAndInstallAppUpdate()
                        showAppUpdateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaFg),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "Open release",
                        fontFamily = SavyorSansFamily,
                        fontWeight = FontWeight.Medium
                    )
                }
            },
            dismissButton = {
                if (!isDownloading) {
                    TextButton(onClick = { showAppUpdateDialog = false }) {
                        Text("Later", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                    }
                }
            }
        )
    }

    if (showCustomReminderDialog) {
        CustomReminderTimerDialog(
            initialHours = reminderDelayHours,
            onDismiss = { showCustomReminderDialog = false },
            onSaveHours = { hrs ->
                viewModel.setReminderDelayHours(hrs)
                showCustomReminderDialog = false
            },
            onSaveDateTime = { epochMs ->
                viewModel.setReminderCustomDateTime(epochMs)
                showCustomReminderDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomReminderTimerDialog(
    initialHours: Int,
    onDismiss: () -> Unit,
    onSaveHours: (Int) -> Unit,
    onSaveDateTime: (Long) -> Unit
) {
    val colors = LocalSavyorColors.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = By hours, 1 = Date & time
    var hoursText by remember { mutableStateOf(initialHours.toString()) }
    var pickedDate by remember { mutableStateOf(LocalDate.now()) }
    val defaultTime = remember {
        LocalTime.now().plusHours(1).withSecond(0).withNano(0)
    }
    var pickedTime by remember { mutableStateOf(defaultTime) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val parsedHours = hoursText.trim().toIntOrNull()
    val hoursValid = parsedHours != null && parsedHours in 1..168
    val candidateDateTime = remember(pickedDate, pickedTime) {
        LocalDateTime.of(pickedDate, pickedTime).atZone(ZoneId.systemDefault())
    }
    val candidateEpochMs = candidateDateTime.toInstant().toEpochMilli()
    val dateTimeValid = candidateEpochMs > System.currentTimeMillis() + 30_000L

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        shape = RoundedCornerShape(18.dp),
        title = {
            Text(
                text = "Custom reminder timer",
                style = MaterialTheme.typography.titleLarge,
                color = colors.inkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceRecessed,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("By hours", "Date & time").forEachIndexed { idx, label ->
                            val selected = selectedTab == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) colors.surfaceElevated else Color.Transparent)
                                    .clickable { selectedTab = idx }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    color = if (selected) colors.inkPrimary else colors.inkMuted
                                )
                            }
                        }
                    }
                }

                if (selectedTab == 0) {
                    OutlinedTextField(
                        value = hoursText,
                        onValueChange = { raw ->
                            if (raw.length <= 3 && raw.all { it.isDigit() }) {
                                hoursText = raw
                            }
                        },
                        label = { Text("Hours (1 - 168)", fontFamily = SavyorSansFamily) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = hoursText.isNotEmpty() && !hoursValid,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    )
                    Text(
                        text = if (hoursValid) {
                            "Reminder fires $parsedHours hour(s) after you tap Remind later."
                        } else {
                            "Enter between 1 and 168 hours."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hoursText.isNotEmpty() && !hoursValid) colors.errorFg else colors.inkMuted
                    )
                } else {
                    val dateLabel = pickedDate.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy"))
                    val timeLabel = pickedTime.format(DateTimeFormatter.ofPattern("h:mm a"))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showDatePicker = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(dateLabel, fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.inkPrimary)
                        }
                        OutlinedButton(
                            onClick = { showTimePicker = true },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(timeLabel, fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.inkPrimary)
                        }
                    }
                    Text(
                        text = if (dateTimeValid) {
                            "Scheduled for ${candidateDateTime.format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))}"
                        } else {
                            "Pick a date & time in the future."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (!dateTimeValid) colors.errorFg else colors.inkMuted
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedTab == 0 && hoursValid && parsedHours != null) {
                        onSaveHours(parsedHours)
                    } else if (selectedTab == 1 && dateTimeValid) {
                        onSaveDateTime(candidateEpochMs)
                    }
                },
                enabled = if (selectedTab == 0) hoursValid else dateTimeValid,
                colors = ButtonDefaults.buttonColors(containerColor = colors.ctaBg, contentColor = colors.ctaFg),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Save", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
            }
        }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = pickedDate.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            pickedDate = Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("OK", fontFamily = SavyorSansFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", fontFamily = SavyorSansFamily)
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = pickedTime.hour,
            initialMinute = pickedTime.minute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            containerColor = colors.surfaceElevated,
            confirmButton = {
                TextButton(
                    onClick = {
                        pickedTime = LocalTime.of(timePickerState.hour, timePickerState.minute)
                        showTimePicker = false
                    }
                ) {
                    Text("OK", fontFamily = SavyorSansFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel", fontFamily = SavyorSansFamily)
                }
            },
            text = {
                TimePicker(state = timePickerState)
            }
        )
    }
}

@Composable
private fun QuotaCircularRing(remainingPercent: Int) {
    val colors = LocalSavyorColors.current
    val clamped = remainingPercent.coerceIn(0, 100)
    val fraction = clamped / 100f
    val ringColor = when {
        clamped <= 0 -> colors.errorFg
        clamped < 25 -> colors.reviewedFg
        else -> colors.inkPrimary
    }
    Box(
        modifier = Modifier.size(48.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 3.5.dp.toPx()
            drawArc(
                color = colors.inkMuted.copy(alpha = 0.2f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Text(
            text = "$clamped%",
            fontFamily = SavyorSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 11.5.sp,
            color = ringColor
        )
    }
}

@Composable
private fun SettingsActionButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    isDestructive: Boolean = false
) {
    val colors = LocalSavyorColors.current
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = if (isDestructive) colors.errorFg else colors.inkPrimary
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            fontFamily = SavyorSansFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            color = when {
                !enabled -> colors.inkMuted
                isDestructive -> colors.errorFg
                else -> colors.inkPrimary
            }
        )
    }
}

@Composable
private fun MatteSettingsGroup(
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalSavyorColors.current
    Surface(
        shape = RoundedCornerShape(SavyorCardRadius),
        color = colors.surfaceCard,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun SettingsHairline(modifier: Modifier = Modifier) {
    val colors = LocalSavyorColors.current
    HorizontalDivider(
        modifier = modifier.padding(horizontal = 16.dp),
        color = colors.hairlineSubtle,
        thickness = 0.5.dp
    )
}

@Composable
private fun SectionLabel(text: String) {
    val colors = LocalSavyorColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = colors.inkMuted,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

private fun oemBatteryGuidance(): Pair<String, String> {
    val manufacturer = Build.MANUFACTURER.lowercase()
    return when {
        manufacturer.contains("samsung") -> {
            "Samsung One UI background processing" to
                "Set App Battery usage to 'Unrestricted' so reel analysis finishes when your screen is off."
        }
        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> {
            "Xiaomi / HyperOS background processing" to
                "Set Battery saver to 'No restrictions' and enable Autostart in App settings."
        }
        manufacturer.contains("oneplus") || manufacturer.contains("oppo") || manufacturer.contains("realme") -> {
            "OxygenOS / ColorOS background processing" to
                "Allow 'Background activity' under Battery usage in App settings."
        }
        else -> {
            "Android background processing" to
                "Set Battery optimization to 'Unrestricted' in App settings so analysis finishes reliably."
        }
    }
}

@Composable
fun StorageRow(
    label: String,
    bytes: Long,
    subtitle: String = ""
) {
    val colors = LocalSavyorColors.current
    val mb = bytes.toDouble() / (1024 * 1024)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = label,
                fontFamily = SavyorSansFamily,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = colors.inkPrimary
            )
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted
                )
            }
        }
        Text(
            text = "${"%.2f".format(mb)} MB",
            fontFamily = SavyorSansFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = if (bytes == 0L) colors.triedFg else colors.inkPrimary
        )
    }
}
