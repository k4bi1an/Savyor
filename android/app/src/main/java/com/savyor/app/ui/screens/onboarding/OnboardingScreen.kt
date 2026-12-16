package com.savyor.app.ui.screens.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.remote.GeminiFilesClient
import com.savyor.app.ui.components.SavyorMiniEmblem
import com.savyor.app.ui.components.StatusBadge
import com.savyor.app.ui.theme.LocalSavyorColors
import com.savyor.app.ui.theme.SavyorCardNestedRadius
import com.savyor.app.ui.theme.SavyorCardRadius
import com.savyor.app.ui.theme.SavyorPageMargin
import com.savyor.app.ui.theme.SavyorSansFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sin

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val settings = remember { EncryptedSettingsManager(context) }

    var currentStep by remember { mutableIntStateOf(0) }
    var apiKeyInput by remember { mutableStateOf(settings.geminiApiKey) }
    var showPlainKey by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testSuccess by remember { mutableStateOf(false) }

    BackHandler(enabled = currentStep > 0) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        currentStep = (currentStep - 1).coerceAtLeast(0)
    }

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
                .padding(horizontal = SavyorPageMargin, vertical = 18.dp)
        ) {
            // Top step indicator (tappable for visited steps) + Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(4) { idx ->
                        val active = idx == currentStep
                        val pillWidth by animateDpAsState(
                            targetValue = if (active) 26.dp else 8.dp,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "step_dot_w"
                        )
                        Box(
                            modifier = Modifier
                                .width(pillWidth)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        active -> colors.inkPrimary
                                        idx < currentStep -> colors.inkSecondary.copy(alpha = 0.55f)
                                        else -> colors.inkMuted.copy(alpha = 0.25f)
                                    }
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentStep = idx
                                }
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

            Spacer(modifier = Modifier.height(14.dp))

            AnimatedContent(
                targetState = currentStep,
                transitionSpec = {
                    val forward = targetState >= initialState
                    val enterSlide = if (forward) 1 else -1
                    (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { enterSlide * it / 6 }) togetherWith
                        (fadeOut(tween(150, easing = FastOutSlowInEasing)) +
                            slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -enterSlide * it / 8 })
                },
                modifier = Modifier.weight(1f),
                label = "onboarding_step"
            ) { step ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    when (step) {
                        0 -> {
                            SavyorMiniEmblem(size = 40.dp)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Save Reels & Videos as notes.",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.inkPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Share from Instagram, YouTube, or TikTok. Extract transcripts, steps, links & commenter pros/cons — then delete the video.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            AuthenticInAppNotePreview()
                        }

                        1 -> {
                            OnboardingIconBadge(icon = Icons.Outlined.DragIndicator)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Organize, batch & automate.",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.inkPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Long-press cards to sort or Trash, use Multi-Select for batch actions, pin the Home Widget, and enable Weekly Auto-Backup.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            AnimatedDragOrganizePreview()
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                QuickPillTag(
                                    icon = Icons.Outlined.Delete,
                                    text = "6s Trash undo",
                                    delayMs = 80,
                                    modifier = Modifier.weight(1f)
                                )
                                QuickPillTag(
                                    icon = Icons.Outlined.SwapHoriz,
                                    text = "| tab drop guide",
                                    delayMs = 150,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        2 -> {
                            val trimmedKey = apiKeyInput.trim()
                            val looksValidKey = trimmedKey.startsWith("AIza") && trimmedKey.length >= 30

                            OnboardingIconBadge(icon = Icons.Outlined.Key)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Connect your free AI key.",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.inkPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "100% free via Google AI Studio, stored encrypted on-device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary
                            )
                            Spacer(modifier = Modifier.height(14.dp))

                            // Beginner 4-step guide (staggered entrance)
                            BeginnerApiKeyStepsCard()

                            Spacer(modifier = Modifier.height(14.dp))

                            OutlinedTextField(
                                value = apiKeyInput,
                                onValueChange = {
                                    apiKeyInput = it.replace("\n", "").replace("\r", "")
                                    testMessage = null
                                    testSuccess = false
                                },
                                placeholder = { Text("Paste Gemini API key (AIza...)", fontSize = 13.sp) },
                                singleLine = true,
                                visualTransformation = if (showPlainKey) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrect = false),
                                trailingIcon = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (looksValidKey) {
                                            Icon(
                                                imageVector = Icons.Outlined.CheckCircle,
                                                contentDescription = "Valid key format",
                                                tint = colors.triedFg,
                                                modifier = Modifier
                                                    .padding(end = 4.dp)
                                                    .size(18.dp)
                                            )
                                        }
                                        if (apiKeyInput.isNotEmpty()) {
                                            IconButton(onClick = { showPlainKey = !showPlainKey }) {
                                                Icon(
                                                    imageVector = if (showPlainKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                    contentDescription = "Toggle key visibility",
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        } else {
                                            IconButton(onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val clip = clipboard.getText()?.text?.trim()?.replace(Regex("\\s+"), "")
                                                if (!clip.isNullOrBlank()) {
                                                    apiKeyInput = clip
                                                    testMessage = null
                                                }
                                            }) {
                                                Icon(
                                                    imageVector = Icons.Outlined.ContentPaste,
                                                    contentDescription = "Paste",
                                                    tint = colors.inkSecondary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Shape-morphing Test Connection button (button -> spinner -> check)
                                Surface(
                                    onClick = {
                                        if (!isTesting) {
                                            val cleaned = apiKeyInput.trim().replace(Regex("\\s+"), "")
                                            if (cleaned.length < 10) {
                                                testSuccess = false
                                                testMessage = "Enter a valid Gemini API key"
                                            } else {
                                                settings.geminiApiKey = cleaned
                                                isTesting = true
                                                testSuccess = false
                                                testMessage = "Testing..."
                                                scope.launch {
                                                    val res = GeminiFilesClient(quotaTracker = QuotaTracker(context))
                                                        .testConnection(cleaned, settings.geminiModelMode)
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
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (testSuccess) colors.triedBg else colors.surfaceCard,
                                    modifier = Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMedium))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        when {
                                            isTesting -> {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
                                                    strokeWidth = 2.dp,
                                                    color = colors.inkPrimary
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text("Testing...", fontFamily = SavyorSansFamily, fontSize = 13.sp, color = colors.inkPrimary)
                                            }
                                            testSuccess -> {
                                                Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.triedFg, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Online", fontFamily = SavyorSansFamily, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.triedFg)
                                            }
                                            else -> {
                                                Text("Test Connection", fontFamily = SavyorSansFamily, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.inkPrimary)
                                            }
                                        }
                                    }
                                }

                                TextButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                                            )
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text("Get free key", fontFamily = SavyorSansFamily, fontSize = 13.sp, color = colors.inkSecondary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(15.dp))
                                }
                            }

                            if (!testMessage.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = testMessage!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (testSuccess) colors.triedFg else colors.errorFg
                                )
                            }
                        }

                        else -> {
                            OnboardingIconBadge(icon = Icons.Outlined.AutoAwesome)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Ask, focus & time every step.",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.inkPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Chat with Ask Your Library (with clickable notes & links), check off steps in Focus Mode, and run built-in step timers with alarms.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.inkSecondary
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            AnimatedSearchAndNotifyPreview()
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Bottom Actions with Back button + squash-and-stretch primary CTA
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentStep > 0) {
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentStep = (currentStep - 1).coerceAtLeast(0)
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(0.8.dp, colors.hairlineSubtle),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                when (currentStep) {
                    0, 1 -> {
                        SquashCtaButton(
                            text = "Next",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentStep++
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    2 -> {
                        TextButton(
                            onClick = { currentStep = 3 },
                            modifier = Modifier.height(50.dp)
                        ) {
                            Text("Skip for now", fontFamily = SavyorSansFamily, color = colors.inkMuted)
                        }
                        SquashCtaButton(
                            text = "Continue",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val cleaned = apiKeyInput.trim().replace(Regex("\\s+"), "")
                                if (cleaned.isNotBlank()) {
                                    settings.geminiApiKey = cleaned
                                }
                                currentStep = 3
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    else -> {
                        SquashCtaButton(
                            text = "Get started",
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                finishWithNotificationCheck()
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SquashCtaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSavyorColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleX by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 1.03f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "squash_x"
    )
    val scaleY by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "squash_y"
    )

    Button(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.ctaBg,
            contentColor = colors.ctaFg
        ),
        modifier = modifier
            .height(50.dp)
            .graphicsLayer {
                this.scaleX = scaleX
                this.scaleY = scaleY
            }
    ) {
        Text(text, fontFamily = SavyorSansFamily, fontWeight = FontWeight.Medium)
    }
}

/**
 * Authentic scaled-down preview matching the real ReelDetailScreen layout inside Savyor:
 * Title -> @creator · Category · Date · StatusBadge -> Summary -> Key takeaways -> Visual moments -> Links
 */
@Composable
private fun AuthenticInAppNotePreview() {
    val colors = LocalSavyorColors.current
    val stagger1 = remember { Animatable(0f) }
    val stagger2 = remember { Animatable(0f) }
    val stagger3 = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch { stagger1.animateTo(1f, tween(240, easing = FastOutSlowInEasing)) }
        launch { delay(70L); stagger2.animateTo(1f, tween(240, easing = FastOutSlowInEasing)) }
        launch { delay(140L); stagger3.animateTo(1f, tween(240, easing = FastOutSlowInEasing)) }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.7.dp, colors.hairlineSubtle, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Mock top bar icons matching ReelDetailScreen
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.StarOutline, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(15.dp))
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(14.dp))
                    Icon(Icons.Outlined.MoreVert, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(15.dp))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Title & Meta line with StatusBadge
            Text(
                text = "Crispy Garlic Chili Oil",
                style = MaterialTheme.typography.titleLarge,
                color = colors.inkPrimary
            )
            Spacer(modifier = Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "@kenji_cooks · Recipes · Nov 27",
                    fontFamily = SavyorSansFamily,
                    fontSize = 11.5.sp,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(6.dp))
                StatusBadge(status = "REVIEWED", showDropdownArrow = true)
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Summary (stagger 1)
            Column(
                modifier = Modifier.graphicsLayer {
                    alpha = stagger1.value
                    translationY = (1f - stagger1.value) * 10f
                }
            ) {
                Text("Summary", style = MaterialTheme.typography.labelSmall, color = colors.inkMuted)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Fry sliced garlic and shallots in neutral oil at 150°C, then pour directly over chili flakes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkPrimary
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Key takeaways + Visual moments (stagger 2)
            Column(
                modifier = Modifier.graphicsLayer {
                    alpha = stagger2.value
                    translationY = (1f - stagger2.value) * 12f
                }
            ) {
                Text("Key takeaways", style = MaterialTheme.typography.labelSmall, color = colors.inkMuted)
                Spacer(modifier = Modifier.height(4.dp))
                listOf(
                    "Pull garlic golden early — carryover heat crisps it",
                    "Use neutral grapeseed or canola oil"
                ).forEach { line ->
                    Row(modifier = Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp, end = 7.dp)
                                .size(3.5.dp)
                                .clip(CircleShape)
                                .background(colors.inkMuted)
                        )
                        Text(line, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Visual moments (2)", style = MaterialTheme.typography.labelSmall, color = colors.inkMuted)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("0:04" to Color(0xFF4A3429), "0:12" to Color(0xFF6A2B24)).forEach { (ts, tint) ->
                        Column {
                            Box(
                                modifier = Modifier
                                    .width(56.dp)
                                    .height(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(tint, colors.surfaceRecessed)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Image, contentDescription = null, tint = Color.White.copy(alpha = 0.45f), modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(ts, fontFamily = SavyorSansFamily, fontSize = 10.sp, color = colors.inkMuted)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Links above notes (stagger 3)
            Column(
                modifier = Modifier.graphicsLayer {
                    alpha = stagger3.value
                    translationY = (1f - stagger3.value) * 12f
                }
            ) {
                Text("Links (1)", style = MaterialTheme.typography.labelSmall, color = colors.inkMuted)
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceRecessed,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Serious Eats Chili Crisp", fontFamily = SavyorSansFamily, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.inkPrimary)
                            Text("seriouseats.com/chili-crisp", fontFamily = SavyorSansFamily, fontSize = 10.5.sp, color = colors.inkMuted)
                        }
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(13.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun BeginnerApiKeyStepsCard() {
    val colors = LocalSavyorColors.current
    val steps = listOf(
        "Tap Get free key below to open Google AI Studio.",
        "Sign in with your Google account.",
        "Tap Create API key → Create API key in new project.",
        "Copy the key, come back here, tap Paste & Test."
    )

    Surface(
        shape = RoundedCornerShape(SavyorCardRadius),
        color = colors.surfaceCard,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Text(
                text = "How to create your free key",
                style = MaterialTheme.typography.labelSmall,
                color = colors.inkMuted
            )
            steps.forEachIndexed { idx, stepText ->
                var visible by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    delay(idx * 55L)
                    visible = true
                }
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 3 }
                ) {
                    val badgeLineHeight = with(androidx.compose.ui.platform.LocalDensity.current) { 17.sp.toDp() }
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier.height(badgeLineHeight),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(colors.surfaceRecessed),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 11.sp,
                                    lineHeight = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.inkPrimary
                                )
                            }
                        }
                        Text(
                            text = stepText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickPillTag(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    delayMs: Long = 0L,
    modifier: Modifier = Modifier
) {
    val colors = LocalSavyorColors.current
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.94f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colors.surfaceCard,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = null, tint = colors.inkPrimary, modifier = Modifier.size(16.dp))
                Text(
                    text = text,
                    fontFamily = SavyorSansFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AnimatedSearchAndNotifyPreview() {
    val colors = LocalSavyorColors.current
    val queries = listOf("@kenji_cooks", "grapeseed oil", "BenQ lamp")
    var idx by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1900L)
            idx = (idx + 1) % queries.size
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = colors.pillFill,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                AnimatedContent(
                    targetState = queries[idx],
                    transitionSpec = {
                        (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 4 }) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 4 })
                    },
                    label = "search_query_cycle"
                ) { q ->
                    Text(
                        text = q,
                        fontFamily = SavyorSansFamily,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.inkPrimary
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(SavyorCardRadius),
            color = colors.surfaceCard,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Espresso Dial-In",
                    fontFamily = SavyorSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = colors.inkPrimary
                )
                Text(
                    text = "Saved to Recipes & Cooking",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("★ Favorite", "Mark Reviewed", "Remind Later").forEach { action ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.surfaceRecessed
                        ) {
                            Text(
                                text = action,
                                fontFamily = SavyorSansFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.inkPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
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
            .size(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceCard),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.inkPrimary,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun AnimatedDragOrganizePreview() {
    val colors = LocalSavyorColors.current
    val transition = rememberInfiniteTransition(label = "drag_demo")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "drag_progress"
    )
    val highlightedTarget = progress > 0.58f
    // Moving in arcs + squash/stretch lift
    val arcY = (-12f * sin(progress * Math.PI)).toFloat()
    val scaleBoost = 1f + (0.06f * sin(progress * Math.PI)).toFloat()

    Surface(
        shape = RoundedCornerShape(SavyorCardRadius),
        color = colors.surfaceCard,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceElevated,
                    shadowElevation = if (progress in 0.08f..0.92f) 8.dp else 2.dp,
                    modifier = Modifier
                        .offset(x = (progress * 54f).dp, y = arcY.dp)
                        .graphicsLayer {
                            scaleX = scaleBoost
                            scaleY = scaleBoost
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayCircle,
                            contentDescription = null,
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Saved Reel",
                            fontFamily = SavyorSansFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkPrimary
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (highlightedTarget) colors.ctaBg else colors.pillFill
                ) {
                    Text(
                        text = if (highlightedTarget) "Design & UI ✓" else "Design & UI",
                        fontFamily = SavyorSansFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (highlightedTarget) colors.ctaFg else colors.inkSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.pillFill
                ) {
                    Text(
                        text = "Tech & Code",
                        fontFamily = SavyorSansFamily,
                        fontSize = 11.5.sp,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}
