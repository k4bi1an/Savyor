package com.savyor.app.data.remote

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.savyor.app.work.WorkManagerScheduler
import java.io.InputStream
import java.util.zip.ZipInputStream

data class DiscoveredInstagramItem(
    val shortcode: String,
    val cleanUrl: String,
    val titleHint: String = "",
    val savedTimestampSec: Long = 0L,
    val alreadySaved: Boolean = false
)

/**
 * Parses Instagram official data exports (.zip, saved_posts.json, saved_posts.html)
 * as well as multi-URL pasted text into deduplicated [DiscoveredInstagramItem]s.
 */
object InstagramExportParser {

    private val INSTAGRAM_URL_REGEX = Regex(
        """https?://(?:www\.|m\.)?instagram\.com/(?:reel|p|reels)/[A-Za-z0-9_-]+(?:/[^\s"'<>]*)?""",
        RegexOption.IGNORE_CASE
    )

    fun parseFromZipStream(
        zipStream: InputStream,
        existingShortcodes: Set<String> = emptySet()
    ): List<DiscoveredInstagramItem> {
        val collected = LinkedHashMap<String, DiscoveredInstagramItem>()
        ZipInputStream(zipStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val lowerName = entry.name.lowercase()
                    if (!lowerName.contains("..") && (lowerName.endsWith(".json") || lowerName.endsWith(".html") || lowerName.endsWith(".htm"))) {
                        val content = zis.readBytes().toString(Charsets.UTF_8)
                        val items = when {
                            lowerName.endsWith(".json") -> parseSavedPostsJson(content, existingShortcodes)
                            else -> parseSavedPostsHtml(content, existingShortcodes)
                        }
                        items.forEach { item ->
                            collected.putIfAbsent(item.shortcode, item)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return collected.values.toList()
    }

    fun parseSavedPostsJson(
        jsonText: String,
        existingShortcodes: Set<String> = emptySet()
    ): List<DiscoveredInstagramItem> {
        val collected = LinkedHashMap<String, DiscoveredInstagramItem>()
        runCatching {
            val root = JsonParser.parseString(jsonText)
            collectFromJsonElement(root, collected, existingShortcodes)
        }
        // Fallback regex scan in case export schema differs slightly
        if (collected.isEmpty()) {
            parseMultiUrlText(jsonText, existingShortcodes).forEach {
                collected.putIfAbsent(it.shortcode, it)
            }
        }
        return collected.values.toList()
    }

    private fun collectFromJsonElement(
        element: JsonElement?,
        out: MutableMap<String, DiscoveredInstagramItem>,
        existingShortcodes: Set<String>,
        fallbackTitle: String = ""
    ) {
        if (element == null || element.isJsonNull) return
        when {
            element.isJsonArray -> {
                element.asJsonArray.forEach { child ->
                    collectFromJsonElement(child, out, existingShortcodes, fallbackTitle)
                }
            }
            element.isJsonObject -> {
                val obj = element.asJsonObject
                val titleHint = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    .ifBlank { fallbackTitle }
                val href = obj.get("href")?.takeIf { it.isJsonPrimitive }?.asString
                val ts = obj.get("timestamp")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L

                if (!href.isNullOrBlank()) {
                    WorkManagerScheduler.normalizeInstagramUrl(href)?.let { (sc, clean) ->
                        out.putIfAbsent(
                            sc,
                            DiscoveredInstagramItem(
                                shortcode = sc,
                                cleanUrl = clean,
                                titleHint = titleHint,
                                savedTimestampSec = ts,
                                alreadySaved = sc in existingShortcodes
                            )
                        )
                    }
                }

                obj.entrySet().forEach { (_, value) ->
                    if (value.isJsonPrimitive && value.asJsonPrimitive.isString) {
                        val str = value.asString
                        if (str.contains("instagram.com/", ignoreCase = true)) {
                            WorkManagerScheduler.normalizeInstagramUrl(str)?.let { (sc, clean) ->
                                out.putIfAbsent(
                                    sc,
                                    DiscoveredInstagramItem(
                                        shortcode = sc,
                                        cleanUrl = clean,
                                        titleHint = titleHint,
                                        savedTimestampSec = ts,
                                        alreadySaved = sc in existingShortcodes
                                    )
                                )
                            }
                        }
                    } else {
                        collectFromJsonElement(value, out, existingShortcodes, titleHint)
                    }
                }
            }
        }
    }

    fun parseSavedPostsHtml(
        htmlText: String,
        existingShortcodes: Set<String> = emptySet()
    ): List<DiscoveredInstagramItem> {
        return parseMultiUrlText(htmlText, existingShortcodes)
    }

    fun parseMultiUrlText(
        rawText: String,
        existingShortcodes: Set<String> = emptySet()
    ): List<DiscoveredInstagramItem> {
        val collected = LinkedHashMap<String, DiscoveredInstagramItem>()
        INSTAGRAM_URL_REGEX.findAll(rawText).forEach { match ->
            WorkManagerScheduler.normalizeInstagramUrl(match.value)?.let { (sc, clean) ->
                collected.putIfAbsent(
                    sc,
                    DiscoveredInstagramItem(
                        shortcode = sc,
                        cleanUrl = clean,
                        alreadySaved = sc in existingShortcodes
                    )
                )
            }
        }
        return collected.values.toList()
    }
}
