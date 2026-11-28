package com.savyor.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savyor.app.data.remote.DiscoveredInstagramItem
import com.savyor.app.ui.theme.LocalSavyorColors
import com.savyor.app.ui.theme.SavyorSansFamily

@Composable
fun BulkImportSheet(
    discoveredItems: List<DiscoveredInstagramItem>,
    onPickExportFile: () -> Unit,
    onScanPastedUrls: (String) -> Unit,
    onStartImport: (List<String>) -> Unit,
    onClearDiscovered: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalSavyorColors.current
    var pasteText by remember { mutableStateOf("") }

    val selectedMap = remember(discoveredItems) {
        mutableStateMapOf<String, Boolean>().apply {
            discoveredItems.forEach { item ->
                put(item.shortcode, !item.alreadySaved)
            }
        }
    }

    val selectedUrls = remember(discoveredItems, selectedMap.toMap()) {
        discoveredItems.filter { selectedMap[it.shortcode] == true }.map { it.cleanUrl }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onClearDiscovered()
            onDismiss()
        },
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
                text = "Import from Instagram",
                style = MaterialTheme.typography.titleLarge,
                color = colors.inkPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Choose an Instagram export (.zip, saved_posts.json, saved_posts.html) or paste multiple links. Queued sequentially on Wi-Fi with 20s spacing.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (discoveredItems.isEmpty()) {
                Surface(
                    onClick = onPickExportFile,
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileOpen,
                            contentDescription = null,
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Choose Instagram export file",
                                fontFamily = SavyorSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = colors.inkPrimary
                            )
                            Text(
                                text = "Supports .zip, saved_posts.json, or saved_posts.html",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkMuted
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Or paste multiple links",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inkMuted
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = pasteText,
                    onValueChange = { pasteText = it },
                    placeholder = {
                        Text(
                            "Paste one or more Instagram reel / post URLs...",
                            fontFamily = SavyorSansFamily,
                            fontSize = 13.sp,
                            color = colors.inkMuted
                        )
                    },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onScanPastedUrls(pasteText) },
                    enabled = pasteText.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.ctaBg,
                        contentColor = colors.ctaFg
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Scan pasted links",
                        fontFamily = SavyorSansFamily,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                val newCount = discoveredItems.count { !it.alreadySaved }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${discoveredItems.size} found · $newCount new",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            discoveredItems.forEach { selectedMap[it.shortcode] = !it.alreadySaved }
                        }) {
                            Text("New only", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.inkPrimary)
                        }
                        TextButton(onClick = { onClearDiscovered() }) {
                            Text("Back", fontFamily = SavyorSansFamily, fontSize = 12.sp, color = colors.inkMuted)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(discoveredItems, key = { it.shortcode }) { item ->
                        val checked = selectedMap[item.shortcode] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surfaceCard)
                                .clickable {
                                    selectedMap[item.shortcode] = !checked
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (checked) colors.ctaBg else colors.surfaceRecessed),
                                contentAlignment = Alignment.Center
                            ) {
                                if (checked) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = colors.ctaFg,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.titleHint.ifBlank { item.cleanUrl },
                                    fontFamily = SavyorSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = colors.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (item.alreadySaved) "Already saved" else item.cleanUrl,
                                    fontFamily = SavyorSansFamily,
                                    fontSize = 11.5.sp,
                                    color = if (item.alreadySaved) colors.triedFg else colors.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        onStartImport(selectedUrls)
                        onDismiss()
                    },
                    enabled = selectedUrls.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.ctaBg,
                        contentColor = colors.ctaFg
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Import ${selectedUrls.size} items",
                        fontFamily = SavyorSansFamily,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
