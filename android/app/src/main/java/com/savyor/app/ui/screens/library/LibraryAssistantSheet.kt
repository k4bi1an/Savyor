package com.savyor.app.ui.screens.library

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savyor.app.data.remote.LibraryChatMessage
import com.savyor.app.ui.theme.CrystalTier
import com.savyor.app.ui.theme.LocalSavyorColors
import com.savyor.app.ui.theme.SavyorMonoFamily
import com.savyor.app.ui.theme.ApplySheetWindowBlur
import com.savyor.app.ui.theme.savyorLiquidCrystal
import com.savyor.app.ui.theme.savyorCardBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryAssistantSheet(
    messages: List<LibraryChatMessage>,
    isAsking: Boolean,
    activeCategory: String,
    onAsk: (question: String, scopeCategory: String) -> Unit,
    onClearChat: () -> Unit,
    onOpenReel: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalSavyorColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var inputText by remember { mutableStateOf("") }
    var scopeToActiveCategory by remember(activeCategory) {
        mutableStateOf(activeCategory != "All")
    }
    val effectiveScope = if (scopeToActiveCategory && activeCategory != "All") activeCategory else "All"
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = 0.56f),
        dragHandle = null
    ) {
        ApplySheetWindowBlur()

        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .savyorLiquidCrystal(tier = CrystalTier.SHEET, shape = sheetShape)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.inkMuted.copy(alpha = 0.35f))
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .savyorLiquidCrystal(tier = CrystalTier.PILL, shape = CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = colors.inkPrimary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ask Your Library",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.inkPrimary
                    )
                    Text(
                        text = "Search notes, recipes, tools & transcripts",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted
                    )
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = onClearChat) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = "Clear chat",
                            tint = colors.inkMuted
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close",
                        tint = colors.inkMuted
                    )
                }
            }

            if (activeCategory != "All") {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SCOPE:",
                        fontFamily = SavyorMonoFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.inkMuted,
                        letterSpacing = 0.8.sp
                    )
                    FilterScopePill(
                        label = activeCategory,
                        selected = scopeToActiveCategory,
                        onClick = { scopeToActiveCategory = true }
                    )
                    FilterScopePill(
                        label = "All Reels",
                        selected = !scopeToActiveCategory,
                        onClick = { scopeToActiveCategory = false }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (messages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Ask across your saved reels",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.inkPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Savyor finds matching saved reels locally and summarizes answers with clickable citations.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkMuted
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    val suggestions = listOf(
                        "What tools or GitHub repos did I save?",
                        "Summarize my latest unread reels",
                        "Show any quick recipes or workouts I saved"
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { prompt ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.surfaceCard)
                                    .savyorCardBorder(RoundedCornerShape(14.dp))
                                    .clickable {
                                        onAsk(prompt, effectiveScope)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 11.dp)
                            ) {
                                Text(
                                    text = prompt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.inkSecondary
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        val bubbleShape = RoundedCornerShape(16.dp)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
                        ) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 310.dp)
                                    .clip(bubbleShape)
                                    .background(
                                        when {
                                            msg.isUser -> colors.ctaBg
                                            msg.isError -> colors.errorBg
                                            else -> colors.surfaceCard
                                        }
                                    )
                                    .then(
                                        if (!msg.isUser) Modifier.savyorCardBorder(bubbleShape) else Modifier
                                    )
                                    .padding(horizontal = 13.dp, vertical = 10.dp)
                            ) {
                                if (msg.isUser || msg.isError) {
                                    Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (msg.isUser) colors.ctaFg else colors.errorFg
                                    )
                                } else {
                                    val linkColor = if (colors.isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
                                    val formatted = remember(msg.text, colors.inkPrimary, linkColor) {
                                        formatAssistantMessage(msg.text, colors.inkPrimary, linkColor)
                                    }
                                    ClickableText(
                                        text = formatted,
                                        style = MaterialTheme.typography.bodyMedium.copy(color = colors.inkPrimary),
                                        onClick = { offset ->
                                            formatted.getStringAnnotations(tag = "LINK", start = offset, end = offset)
                                                .firstOrNull()?.let { ann ->
                                                    val target = ann.item
                                                    if (target.startsWith("savyor://reel/")) {
                                                        val sc = target.removePrefix("savyor://reel/").trim()
                                                        if (sc.isNotEmpty()) {
                                                            onDismiss()
                                                            onOpenReel(sc)
                                                        }
                                                    } else {
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                                        }.onFailure {
                                                            Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                        }
                                    )
                                }
                            }

                            if (msg.coverageLabel.isNotBlank() && !msg.isUser && !msg.isError) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = msg.coverageLabel,
                                    fontFamily = SavyorMonoFamily,
                                    fontSize = 10.5.sp,
                                    color = colors.inkMuted,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }

                            val extractedWebLinks = remember(msg.text) {
                                if (msg.isUser || msg.isError) emptyList()
                                else extractWebUrls(msg.text)
                            }

                            if (msg.citedReels.isNotEmpty() || extractedWebLinks.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    msg.citedReels.forEach { reel ->
                                        val chipShape = RoundedCornerShape(12.dp)
                                        Row(
                                            modifier = Modifier
                                                .savyorLiquidCrystal(tier = CrystalTier.PILL, shape = chipShape)
                                                .clickable {
                                                    onDismiss()
                                                    onOpenReel(reel.shortcode)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PlayArrow,
                                                contentDescription = null,
                                                tint = colors.inkPrimary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = reel.title.ifBlank { reel.category },
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.inkPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 170.dp)
                                            )
                                        }
                                    }
                                    extractedWebLinks.forEach { url ->
                                        val chipShape = RoundedCornerShape(12.dp)
                                        val hostLabel = remember(url) {
                                            runCatching { Uri.parse(url).host?.removePrefix("www.") ?: url }.getOrDefault(url)
                                        }
                                        Row(
                                            modifier = Modifier
                                                .savyorLiquidCrystal(tier = CrystalTier.PILL, shape = chipShape)
                                                .clickable {
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                    }.onFailure {
                                                        Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.OpenInNew,
                                                contentDescription = null,
                                                tint = colors.inkPrimary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = hostLabel,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.inkPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 170.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isAsking) {
                        item(key = "typing") {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.surfaceCard)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Searching library & synthesizing...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkMuted
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val inputShape = RoundedCornerShape(24.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .savyorLiquidCrystal(tier = CrystalTier.PILL, shape = inputShape)
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (inputText.isEmpty()) {
                        Text(
                            text = "Ask about saved reels...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkMuted
                        )
                    }
                    BasicTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.inkPrimary),
                        cursorBrush = SolidColor(colors.inkPrimary),
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                val trimmed = inputText.trim()
                                if (trimmed.isNotEmpty() && !isAsking) {
                                    onAsk(trimmed, effectiveScope)
                                    inputText = ""
                                }
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                val canSend = inputText.trim().isNotEmpty() && !isAsking
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (canSend) colors.ctaBg else colors.surfaceRecessed)
                        .clickable(enabled = canSend) {
                            val trimmed = inputText.trim()
                            if (trimmed.isNotEmpty()) {
                                onAsk(trimmed, effectiveScope)
                                inputText = ""
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = "Send",
                        tint = if (canSend) colors.ctaFg else colors.inkMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterScopePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalSavyorColors.current
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.ctaBg else colors.surfaceCard)
            .border(1.dp, if (selected) colors.ctaBg else colors.borderSubtle, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) colors.ctaFg else colors.inkSecondary
        )
    }
}

private val WEB_URL_REGEX = Regex("""https?://[^\s)\]>,"']+""")
private val MARKDOWN_LINK_OR_URL_REGEX = Regex("""\[([^\]]+)\]\(((?:https?://|savyor://reel/)[^\s)]+)\)|(https?://[^\s)\]>,"']+)""")
private val BOLD_SPAN_REGEX = Regex("""\*\*(.+?)\*\*""")

private fun extractWebUrls(text: String): List<String> {
    return WEB_URL_REGEX.findAll(text)
        .map { it.value.trimEnd('.', ',', ';', ')', ']') }
        .distinct()
        .take(5)
        .toList()
}

private fun formatAssistantMessage(
    raw: String,
    textColor: Color,
    linkColor: Color
): AnnotatedString {
    val lines = raw.replace("\r\n", "\n").lines()
    return buildAnnotatedString {
        lines.forEachIndexed { idx, originalLine ->
            var line = originalLine.trimEnd()
            val isHeading = line.startsWith("#")
            if (isHeading) {
                line = line.replaceFirst(Regex("""^#+\s*"""), "")
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                line = "• " + line.drop(2)
            }

            if (isHeading) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = textColor)) {
                    appendFormattedLine(line, textColor, linkColor)
                }
            } else {
                appendFormattedLine(line, textColor, linkColor)
            }

            if (idx < lines.lastIndex) {
                append("\n")
            }
        }
    }
}

private fun AnnotatedString.Builder.appendFormattedLine(
    line: String,
    textColor: Color,
    linkColor: Color
) {
    var cursor = 0
    for (match in MARKDOWN_LINK_OR_URL_REGEX.findAll(line)) {
        if (match.range.first > cursor) {
            appendBoldAware(line.substring(cursor, match.range.first), textColor)
        }
        val mdLabel = match.groupValues[1]
        val mdUrl = match.groupValues[2]
        val bareUrl = match.groupValues[3]
        if (mdLabel.isNotBlank() && mdUrl.isNotBlank()) {
            val cleanUrl = mdUrl.trimEnd('.', ',', ';')
            pushStringAnnotation(tag = "LINK", annotation = cleanUrl)
            withStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)) {
                append(mdLabel)
            }
            pop()
        } else if (bareUrl.isNotBlank()) {
            val cleanUrl = bareUrl.trimEnd('.', ',', ';', ')', ']')
            pushStringAnnotation(tag = "LINK", annotation = cleanUrl)
            withStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)) {
                append(cleanUrl)
            }
            pop()
        }
        cursor = match.range.last + 1
    }
    if (cursor < line.length) {
        appendBoldAware(line.substring(cursor), textColor)
    }
}

private fun AnnotatedString.Builder.appendBoldAware(segment: String, textColor: Color) {
    var cursor = 0
    for (match in BOLD_SPAN_REGEX.findAll(segment)) {
        if (match.range.first > cursor) {
            append(segment.substring(cursor, match.range.first).replace("*", ""))
        }
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = textColor)) {
            append(match.groupValues[1])
        }
        cursor = match.range.last + 1
    }
    if (cursor < segment.length) {
        append(segment.substring(cursor).replace("*", ""))
    }
}
