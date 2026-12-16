package com.savyor.app.ui.screens.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savyor.app.BuildConfig
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.remote.AppUpdateManager
import com.savyor.app.data.remote.YtDlpEngine
import com.savyor.app.ui.theme.LocalSavyorColors
import com.savyor.app.ui.theme.SavyorSansFamily
import com.savyor.app.work.AppUpdateState
import com.savyor.app.work.DailyUpdateCheckWorker
import kotlinx.coroutines.launch

@Composable
fun UpdateScreen(
    onNavigateBack: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember(context) { EncryptedSettingsManager(context) }
    val appUpdateManager = remember { AppUpdateManager() }

    val availableUpdate by AppUpdateState.latestAppUpdate.collectAsState()
    val ytDlpStatus by AppUpdateState.ytDlpUpdateStatus.collectAsState()
    val ytDlpInstalled by AppUpdateState.ytDlpInstalledVersion.collectAsState()
    val ytDlpLatest by AppUpdateState.ytDlpLatestVersion.collectAsState()
    val lastCheckDate by AppUpdateState.lastDailyCheckDate.collectAsState()
    val isChecking by AppUpdateState.isChecking.collectAsState()
    val errorMsg by AppUpdateState.lastErrorMessage.collectAsState()
    var isUpdatingYtDlp by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        AppUpdateState.seedFromSettings(settings)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .testTag("update_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.inkPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Updates & changelog",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.inkPrimary
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. App update status card
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(colors.surfaceRecessed),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (availableUpdate != null) Icons.Outlined.SystemUpdate else Icons.Outlined.CheckCircle,
                                            contentDescription = null,
                                            tint = if (availableUpdate != null) colors.unreadFg else colors.triedFg,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = if (availableUpdate != null) {
                                                "Savyor v${availableUpdate!!.versionName} ready"
                                            } else {
                                                "Savyor v${BuildConfig.VERSION_NAME}"
                                            },
                                            fontFamily = SavyorSansFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.5.sp,
                                            color = colors.inkPrimary
                                        )
                                        Text(
                                            text = when {
                                                isChecking -> "Checking GitHub Releases & yt-dlp..."
                                                availableUpdate != null -> "New GitHub release available"
                                                !errorMsg.isNullOrBlank() -> "Offline / check error"
                                                else -> "Installed build is up to date"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.inkMuted
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = availableUpdate != null) {
                                val info = availableUpdate
                                if (info != null) {
                                    Column(modifier = Modifier.padding(top = 12.dp)) {
                                        if (info.releaseNotes.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = colors.surfaceRecessed,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = info.releaseNotes.trim(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.inkSecondary,
                                                    modifier = Modifier.padding(12.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(12.dp))
                                        }
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    appUpdateManager.openReleasePage(context, info)
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = colors.ctaBg,
                                                contentColor = colors.ctaFg
                                            ),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "Open GitHub Release (v${info.versionName})",
                                                fontFamily = SavyorSansFamily,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            HorizontalDivider(color = colors.borderSubtle, thickness = 0.5.dp)
                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "Daily timezone check",
                                        fontFamily = SavyorSansFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.5.sp,
                                        color = colors.inkPrimary
                                    )
                                    Text(
                                        text = if (lastCheckDate.isNotBlank()) {
                                            "Last checked: $lastCheckDate (local day)"
                                        } else {
                                            "Runs automatically each new local day"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkMuted
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            DailyUpdateCheckWorker.performCheck(context, forceNotification = false)
                                        }
                                    },
                                    enabled = !isChecking,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, colors.borderSubtle)
                                ) {
                                    if (isChecking) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 1.8.dp,
                                            color = colors.inkPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                            tint = colors.inkPrimary
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Check now",
                                            fontFamily = SavyorSansFamily,
                                            fontSize = 12.5.sp,
                                            color = colors.inkPrimary
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Updating over an existing install preserves all saved notes, categories, and keys.",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.5.sp,
                                    color = colors.inkMuted
                                )
                            }
                        }
                    }
                }

                // 2. yt-dlp extraction engine card
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "yt-dlp Extraction Engine",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                val statusLine = when (ytDlpStatus) {
                                    "UP_TO_DATE" -> "${ytDlpInstalled.ifBlank { "Bundled" }} · Up to date"
                                    "UPDATE_AVAILABLE" -> "${ytDlpInstalled.ifBlank { "Bundled" }} -> ${ytDlpLatest.ifBlank { "Latest" }} available"
                                    else -> ytDlpInstalled.ifBlank { "Bundled runtime" }
                                }
                                Text(
                                    text = statusLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    isUpdatingYtDlp = true
                                    scope.launch {
                                        val engine = YtDlpEngine(context)
                                        runCatching { engine.updateEngine() }
                                        runCatching { engine.refreshUpdateStatusIfNeeded(force = true) }
                                        AppUpdateState.seedFromSettings(settings)
                                        isUpdatingYtDlp = false
                                    }
                                },
                                enabled = !isUpdatingYtDlp,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, colors.borderSubtle)
                            ) {
                                if (isUpdatingYtDlp) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 1.8.dp,
                                        color = colors.inkPrimary
                                    )
                                } else {
                                    Text(
                                        text = if (ytDlpStatus == "UPDATE_AVAILABLE") "Update" else "Refresh",
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 12.5.sp,
                                        color = colors.inkPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. What's new in v2.1.0 card
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.NewReleases,
                                    contentDescription = null,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "What's new in v${BuildConfig.VERSION_NAME}",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = colors.inkPrimary
                                )
                            }
                            val bullets = listOf(
                                "Multi-platform capture: Instagram Reels/Posts, TikTok videos, YouTube Shorts, and long YouTube videos (0 MB YouTube video downloads).",
                                "Filter & Sort by Saved from app (Instagram, TikTok, or YouTube), status, starred, and custom date ranges.",
                                "In-Note Assistant ('Ask'): smart multi-tool escalation with Google Search grounding, Europe PMC science studies, creator channel lookup, verified URL/GitHub chips, and 1-tap Add to My note.",
                                "Resilient YouTube analysis with background polling checkpoints and automatic :generateContent fallback.",
                                "Polished full-height bottom sheets, keyboard-safe chat composer bar, and balanced adaptive launcher & splash icons."
                            )
                            bullets.forEach { bullet ->
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkMuted,
                                        modifier = Modifier.padding(end = 8.dp)
                                    )
                                    Text(
                                        text = bullet,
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
}
