package com.savyor.app.ui.screens.detail

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.data.remote.ChatRole
import com.savyor.app.data.remote.InNoteAssistantClient
import com.savyor.app.data.remote.InNoteChatMessage
import com.savyor.app.domain.model.ExtractedResource
import com.savyor.app.domain.model.StructuredContent
import com.savyor.app.ui.theme.LocalSavyorColors
import com.savyor.app.ui.theme.SavyorPageMargin
import com.savyor.app.ui.theme.SavyorSansFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InNoteAssistantSheet(
    reel: ReelEntity,
    extractedResources: List<ExtractedResource>,
    structuredContent: StructuredContent?,
    chatViewModel: InNoteChatViewModel,
    onDismiss: () -> Unit
) {
    val colors = LocalSavyorColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val messages by chatViewModel.messages.collectAsState()
    val isSending by chatViewModel.isSending.collectAsState()
    val quotaSnapshot by chatViewModel.quotaSnapshot.collectAsState()
    val pendingLowQuotaAction by chatViewModel.pendingLowQuotaAction.collectAsState()

    var inputDraft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val hasWebLinks = remember(extractedResources) {
        extractedResources.any { it.url.startsWith("http", ignoreCase = true) }
    }

    LaunchedEffect(Unit) {
        chatViewModel.refreshQuota()
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        windowInsets = WindowInsets(0, 0, 0, 0),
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
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .fillMaxHeight(0.84f)
                .padding(horizontal = SavyorPageMargin)
                .padding(bottom = 14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ask about this note",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.inkPrimary
                    )
                    Text(
                        text = reel.title.ifBlank { "Saved note" },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close assistant",
                        tint = colors.inkMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick-action chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistantQuickChip(
                    label = "Explain simply",
                    enabled = !isSending,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        chatViewModel.requestExplainSimply(reel, extractedResources, structuredContent)
                    }
                )
                if (hasWebLinks) {
                    AssistantQuickChip(
                        label = "Summarize links",
                        enabled = !isSending,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            chatViewModel.requestSummarizeAllLinks(reel, extractedResources, structuredContent)
                        }
                    )
                }
                AssistantQuickChip(
                    label = "Find related links",
                    enabled = !isSending,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        chatViewModel.requestFindRelatedLinks(reel, extractedResources, structuredContent)
                    }
                )
            }

            // Low daily quota inline warning (< 10% remaining or 429 hit)
            if (pendingLowQuotaAction != null || quotaSnapshot.hit429 || quotaSnapshot.remainingPercent < 10) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("low_quota_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Low daily quota — save remaining room for Reels",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.reviewedFg,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        if (pendingLowQuotaAction != null) {
                            TextButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    chatViewModel.confirmSendAnyway(reel, extractedResources, structuredContent)
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Send anyway",
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.inkPrimary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Conversation list
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceCard,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = "Session-scoped note assistant",
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.5.sp,
                                    color = colors.inkPrimary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Ask follow-up questions, summarize links from this note, or discover related GitHub repos & guides. Tap \"Add to My note\" on any reply to save it permanently.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary
                                )
                            }
                        }
                    }
                } else {
                    items(messages, key = { it.id }) { msg ->
                        ChatBubbleItem(
                            message = msg,
                            onAddToMyNote = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                chatViewModel.addReplyToMyNote(msg.id) {
                                    Toast.makeText(context, "Added to My note", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onOpenUrl = { url -> openUrlInBrowser(context, url) },
                            onSummarizeUrl = { url, name ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                chatViewModel.requestSummarizeSingleLink(
                                    reel = reel,
                                    resources = extractedResources,
                                    structured = structuredContent,
                                    url = url,
                                    name = name
                                )
                            }
                        )
                    }
                }

                if (isSending) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceCard,
                            modifier = Modifier.fillMaxWidth(0.6f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.inkPrimary
                                )
                                Text(
                                    text = "Thinking...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Matte Input Bar
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = colors.surfaceCard,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (inputDraft.isEmpty()) {
                            Text(
                                text = "Ask a question or paste a link...",
                                fontFamily = SavyorSansFamily,
                                fontSize = 13.5.sp,
                                color = colors.inkMuted
                            )
                        }
                        BasicTextField(
                            value = inputDraft,
                            onValueChange = { inputDraft = it },
                            maxLines = 3,
                            textStyle = TextStyle(
                                fontFamily = SavyorSansFamily,
                                fontSize = 13.5.sp,
                                color = colors.inkPrimary
                            ),
                            cursorBrush = SolidColor(colors.inkPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_input_field")
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    val canSend = inputDraft.isNotBlank() && !isSending
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (canSend) colors.ctaBg else colors.surfaceRecessed)
                            .clickable(enabled = canSend) {
                                val textToSend = inputDraft.trim()
                                inputDraft = ""
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                chatViewModel.requestSendMessage(
                                    reel = reel,
                                    resources = extractedResources,
                                    structured = structuredContent,
                                    text = textToSend
                                )
                            }
                            .testTag("chat_send_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Send",
                            tint = if (canSend) colors.ctaFg else colors.inkMuted,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantQuickChip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalSavyorColors.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceCard
    ) {
        Text(
            text = label,
            fontFamily = SavyorSansFamily,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) colors.inkPrimary else colors.inkMuted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ChatBubbleItem(
    message: InNoteChatMessage,
    onAddToMyNote: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSummarizeUrl: (String, String) -> Unit
) {
    val colors = LocalSavyorColors.current
    if (message.role == ChatRole.USER) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.ctaBg,
                modifier = Modifier.widthIn(max = 280.dp)
            ) {
                Text(
                    text = message.text,
                    fontFamily = SavyorSansFamily,
                    fontSize = 13.5.sp,
                    color = colors.ctaFg,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        return
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCard,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            val textColor = if (message.isError) colors.errorFg else colors.inkPrimary
            val formattedText = remember(message.text, colors.unreadFg) {
                parseMarkdownToAnnotatedString(message.text, linkColor = colors.unreadFg)
            }
            @Suppress("DEPRECATION")
            ClickableText(
                text = formattedText,
                style = MaterialTheme.typography.bodyMedium.copy(color = textColor),
                onClick = { offset ->
                    formattedText.getStringAnnotations(tag = "URL", start = offset, end = offset)
                        .firstOrNull()?.let { ann ->
                            onOpenUrl(ann.item)
                        }
                }
            )

            // Paywall / unsafe link fallback -> Open in browser button
            if (!message.blockedUrlForBrowser.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    onClick = { onOpenUrl(message.blockedUrlForBrowser) },
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceRecessed
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInBrowser,
                            contentDescription = null,
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Open in browser",
                            fontFamily = SavyorSansFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkPrimary
                        )
                    }
                }
            }

            // Verified clickable links (url_citation, google_search, Europe PMC, creator links)
            if (message.citations.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    message.citations.forEach { cite ->
                        Surface(
                            onClick = { onOpenUrl(cite.url) },
                            shape = RoundedCornerShape(10.dp),
                            color = colors.surfaceRecessed,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Link,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = cite.title,
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 12.5.sp,
                                    color = colors.inkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Verified GitHub Repository Cards
            if (message.githubRepos.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    message.githubRepos.forEach { repo ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surfaceRecessed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenUrl(repo.htmlUrl) }
                        ) {
                            Column(modifier = Modifier.padding(11.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = repo.fullName,
                                        fontFamily = SavyorSansFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.5.sp,
                                        color = colors.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Text(
                                        text = "★ ${formatCompactStars(repo.stargazersCount)}",
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 11.5.sp,
                                        color = colors.inkSecondary
                                    )
                                }
                                if (!repo.description.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = repo.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        onClick = { onSummarizeUrl(repo.htmlUrl, repo.fullName) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = colors.surfaceCard
                                    ) {
                                        Text(
                                            text = "Summarize",
                                            fontFamily = SavyorSansFamily,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.inkPrimary,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                    Text(
                                        text = "Open repo",
                                        fontFamily = SavyorSansFamily,
                                        fontSize = 11.5.sp,
                                        color = colors.inkMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Focused Search Chips (general topics or GitHub 403 fallback)
            if (message.searchChips.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    message.searchChips.forEach { query ->
                        Surface(
                            onClick = { onOpenUrl(InNoteAssistantClient.buildSearchChipUrl(query)) },
                            shape = RoundedCornerShape(10.dp),
                            color = colors.surfaceRecessed,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = query,
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 12.5.sp,
                                    color = colors.inkPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Subtle "Add to My note" action on every non-error AI reply
            if (!message.isError && message.blockedUrlForBrowser == null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Surface(
                        onClick = { if (!message.addedToMyNote) onAddToMyNote() },
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceRecessed,
                        modifier = Modifier.testTag("add_to_my_note_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (message.addedToMyNote) Icons.Outlined.Check else Icons.Outlined.EditNote,
                                contentDescription = null,
                                tint = if (message.addedToMyNote) colors.triedFg else colors.inkSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (message.addedToMyNote) "Added to My note" else "Add to My note",
                                fontFamily = SavyorSansFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (message.addedToMyNote) colors.triedFg else colors.inkPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

private val INLINE_TOKEN_REGEX = Regex(
    """\[([^\]]+)]\((https?://[^)\s]+)\)|(https?://[^\s)\]>,"'`]+)|\*\*(.+?)\*\*|__(.+?)__|`([^`]+)`|\*([^\s*][^*]*?)\*""",
    RegexOption.IGNORE_CASE
)
private val HEADING_PREFIX_REGEX = Regex("""^\s{0,3}#{1,6}\s+""")
private val BULLET_PREFIX_REGEX = Regex("""^(\s*)[-*]\s+""")

private fun parseMarkdownToAnnotatedString(
    rawText: String,
    linkColor: Color
): AnnotatedString = buildAnnotatedString {
    val lines = rawText.trimEnd().lines()
    lines.forEachIndexed { index, rawLine ->
        val isHeading = HEADING_PREFIX_REGEX.containsMatchIn(rawLine)
        val normalizedLine = rawLine
            .replace(HEADING_PREFIX_REGEX, "")
            .replace(BULLET_PREFIX_REGEX, "$1•  ")

        if (isHeading) {
            pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
        }
        appendInlineMarkdownLine(this, normalizedLine, linkColor)
        if (isHeading) {
            pop()
        }
        if (index < lines.lastIndex) {
            append("\n")
        }
    }
}

private fun appendInlineMarkdownLine(
    builder: AnnotatedString.Builder,
    line: String,
    linkColor: Color
) {
    var cursor = 0
    INLINE_TOKEN_REGEX.findAll(line).forEach { match ->
        if (match.range.first > cursor) {
            builder.append(line.substring(cursor, match.range.first))
        }
        val linkLabel = match.groups[1]?.value
        val linkUrl = match.groups[2]?.value
        val bareUrl = match.groups[3]?.value
        val boldAsterisk = match.groups[4]?.value
        val boldUnderscore = match.groups[5]?.value
        val inlineCode = match.groups[6]?.value
        val italicText = match.groups[7]?.value

        when {
            linkLabel != null && linkUrl != null -> {
                builder.pushStringAnnotation(tag = "URL", annotation = linkUrl)
                builder.withStyle(
                    SpanStyle(
                        color = linkColor,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline
                    )
                ) {
                    append(linkLabel)
                }
                builder.pop()
            }
            bareUrl != null -> {
                builder.pushStringAnnotation(tag = "URL", annotation = bareUrl)
                builder.withStyle(
                    SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline
                    )
                ) {
                    append(bareUrl)
                }
                builder.pop()
            }
            boldAsterisk != null || boldUnderscore != null -> {
                builder.withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(boldAsterisk ?: boldUnderscore.orEmpty())
                }
            }
            inlineCode != null -> {
                builder.withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium
                    )
                ) {
                    append(inlineCode)
                }
            }
            italicText != null -> {
                builder.withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(italicText)
                }
            }
        }
        cursor = match.range.last + 1
    }
    if (cursor < line.length) {
        builder.append(line.substring(cursor))
    }
}

private fun formatCompactStars(stars: Int): String {
    return if (stars >= 1000) "%.1fk".format(stars / 1000.0) else stars.toString()
}

private fun openUrlInBrowser(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())))
    }.onFailure {
        Toast.makeText(context, "No browser available to open link", Toast.LENGTH_SHORT).show()
    }
}
