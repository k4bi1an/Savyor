package com.savyor.app.ui.screens.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.remote.GeminiFilesClient
import com.savyor.app.ui.theme.LocalSavyorColors
import com.savyor.app.ui.theme.SavyorSansFamily
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val settings = remember { EncryptedSettingsManager(context) }

    var currentStep by remember { mutableIntStateOf(0) }
    var apiKeyInput by remember { mutableStateOf(settings.geminiApiKey) }
    var showPlainKey by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testSuccess by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onFinished()
    }

    fun finishWithNotificationCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        onFinished()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.bgCanvas
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            // Top step indicator + Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(4) { idx ->
                        val active = idx == currentStep
                        Box(
                            modifier = Modifier
                                .width(if (active) 24.dp else 8.dp)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(if (active) colors.inkPrimary else colors.inkMuted.copy(alpha = 0.25f))
                        )
                    }
                }
                TextButton(onClick = onFinished) {
                    Text(
                        text = "Skip",
                        fontFamily = SavyorSansFamily,
                        fontSize = 13.sp,
                        color = colors.inkMuted
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            AnimatedContent(
                targetState = currentStep,
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInHorizontally(tween(240)) { it / 6 }) togetherWith
                        (fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { -it / 6 })
                },
                modifier = Modifier.weight(1f),
                label = "onboarding_step"
            ) { step ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    when (step) {
                        0 -> {
                            Column {
                                OnboardingIconBadge(icon = Icons.Outlined.AutoAwesome)
                                Spacer(modifier = Modifier.height(22.dp))
                                Text(
                                    text = "Turn Instagram Reels into permanent notes",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Savyor downloads reels temporarily, extracts structured summaries, recipes, code, and links using your own free Gemini API key, then deletes the video immediately.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.inkSecondary
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = colors.surfaceCard,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Text(
                                            text = "Step 1 · Free Google AI Studio Key",
                                            fontFamily = SavyorSansFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 14.sp,
                                            color = colors.inkPrimary
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Create a free Gemini API key in Google AI Studio. Your key stays encrypted on your device.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.inkSecondary
                                        )
                                    }
                                }
                            }
                        }

                        1 -> {
                            Column {
                                OnboardingIconBadge(icon = Icons.Outlined.Key)
                                Spacer(modifier = Modifier.height(22.dp))
                                Text(
                                    text = "Paste and verify your Gemini key",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Paste your API key below and test the connection so Savyor is ready to analyze reels.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.inkSecondary
                                )
                                Spacer(modifier = Modifier.height(20.dp))

                                OutlinedTextField(
                                    value = apiKeyInput,
                                    onValueChange = {
                                        apiKeyInput = it.replace("\n", "").replace("\r", "")
                                        testMessage = null
                                    },
                                    placeholder = { Text("Paste Gemini API key...", fontSize = 13.5.sp) },
                                    singleLine = true,
                                    visualTransformation = if (showPlainKey) VisualTransformation.None else PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrect = false),
                                    trailingIcon = {
                                        Row {
                                            if (apiKeyInput.isNotEmpty()) {
                                                IconButton(onClick = { showPlainKey = !showPlainKey }) {
                                                    Icon(
                                                        imageVector = if (showPlainKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                        contentDescription = "Toggle key visibility",
                                                        tint = colors.inkSecondary
                                                    )
                                                }
                                            } else {
                                                IconButton(onClick = {
                                                    val clip = clipboard.getText()?.text?.trim()?.replace(Regex("\\s+"), "")
                                                    if (!clip.isNullOrBlank()) {
                                                        apiKeyInput = clip
                                                        testMessage = null
                                                    }
                                                }) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.ContentPaste,
                                                        contentDescription = "Paste",
                                                        tint = colors.inkSecondary
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            val cleaned = apiKeyInput.trim().replace(Regex("\\s+"), "")
                                            if (cleaned.length < 10) {
                                                testSuccess = false
                                                testMessage = "Enter a valid Gemini API key"
                                                return@FilledTonalButton
                                            }
                                            settings.geminiApiKey = cleaned
                                            isTesting = true
                                            testMessage = "Testing..."
                                            scope.launch {
                                                val res = GeminiFilesClient(quotaTracker = QuotaTracker(context))
                                                    .testConnection(cleaned, "AUTO")
                                                isTesting = false
                                                res.fold(
                                                    onSuccess = {
                                                        testSuccess = true
                                                        testMessage = it
                                                    },
                                                    onFailure = {
                                                        testSuccess = false
                                                        testMessage = it.message ?: "Connection failed"
                                                    }
                                                )
                                            }
                                        },
                                        enabled = !isTesting,
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        if (isTesting) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text("Test Connection", fontFamily = SavyorSansFamily)
                                    }

                                    if (!testMessage.isNullOrBlank()) {
                                        Text(
                                            text = testMessage!!,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (testSuccess) colors.triedFg else colors.errorFg,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        2 -> {
                            Column {
                                OnboardingIconBadge(icon = Icons.Outlined.BookmarkAdd)
                                Spacer(modifier = Modifier.height(22.dp))
                                Text(
                                    text = "Save Reels & organize effortlessly",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Share any Reel or post directly from Instagram to Savyor, or tap (+) in the bottom bar to paste a link or import your Instagram archive.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.inkSecondary
                                )
                                Spacer(modifier = Modifier.height(20.dp))

                                OnboardingGuideCard(
                                    title = "Add custom topics anytime",
                                    body = "Tap + at the end of the category strip to create topics like Workouts, AI Tools, or Design."
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OnboardingGuideCard(
                                    title = "Long-press any Reel to move or remove",
                                    body = "Drag onto the side category slider to re-categorize, or drop onto Trash with 6 seconds to undo."
                                )
                            }
                        }

                        else -> {
                            Column {
                                OnboardingIconBadge(icon = Icons.Outlined.Search)
                                Spacer(modifier = Modifier.height(22.dp))
                                Text(
                                    text = "Links & instant search",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Every GitHub repo, app download, and website mentioned in a video is saved in the Links tab.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.inkSecondary
                                )
                                Spacer(modifier = Modifier.height(20.dp))

                                OnboardingGuideCard(
                                    title = "Search notes or @creators",
                                    body = "Type any keyword to search summaries, transcripts, and visual cues—or type @username to filter by creator."
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OnboardingGuideCard(
                                    title = "Quick actions from notifications",
                                    body = "Allow notifications so Savyor can alert you when a Reel is ready with 1-tap Favorite and Mark Reviewed buttons."
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Bottom Actions
            when (currentStep) {
                0 -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                                    )
                                }
                                currentStep = 1
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.ctaBg,
                                contentColor = colors.ctaFg
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Text("Get free Gemini key", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        TextButton(
                            onClick = { currentStep = 1 },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("I already have a key", fontFamily = SavyorSansFamily, color = colors.inkSecondary)
                        }
                    }
                }

                1 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TextButton(
                            onClick = { currentStep = 2 },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Skip for now", fontFamily = SavyorSansFamily, color = colors.inkMuted)
                        }
                        Button(
                            onClick = {
                                val cleaned = apiKeyInput.trim().replace(Regex("\\s+"), "")
                                if (cleaned.isNotBlank()) {
                                    settings.geminiApiKey = cleaned
                                }
                                currentStep = 2
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.ctaBg,
                                contentColor = colors.ctaFg
                            ),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                        ) {
                            Text("Continue", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                2 -> {
                    Button(
                        onClick = { currentStep = 3 },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.ctaBg,
                            contentColor = colors.ctaFg
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text("Next", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                    }
                }

                else -> {
                    Button(
                        onClick = { finishWithNotificationCheck() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.ctaBg,
                            contentColor = colors.ctaFg
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text("Get started", fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingIconBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    val colors = LocalSavyorColors.current
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceCard),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.inkPrimary,
            modifier = Modifier.size(26.dp)
        )
    }
}

@Composable
private fun OnboardingGuideCard(
    title: String,
    body: String
) {
    val colors = LocalSavyorColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCard,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                fontFamily = SavyorSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = colors.inkPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary
            )
        }
    }
}
