package com.savyor.app.data.remote

data class RawReelComment(
    val author: String = "",
    val text: String = "",
    val likeCount: Int = 0
)

object CommentFilter {

    private val CAPTION_TRIGGER_REGEX = Regex(
        """(?i)(?:comment|type|drop|reply|send|write)\s+(?:the\s+word\s+)?["'“”‘’]?([A-Za-z0-9_+-]{2,24})["'“”‘’]?"""
    )

    private val COMMON_DM_BAIT_WORDS = setOf(
        "link", "links", "send", "dm", "info", "details", "code", "prompt",
        "prompts", "pls", "please", "price", "need", "want", "me", "interested",
        "yes", "done", "follow", "followed", "sent", "recipe", "pdf", "guide",
        "app", "name", "source", "repo", "tutorial", "how", "where", "same"
    )

    private val GENERIC_PRAISE_REGEX = Regex(
        """^(?:nice|great|awesome|love\s+it|amazing|good|cool|wow|fire|helpful|thanks|thank\s+you|bro|bhai|super|best|real|true|facts)[!.\s]*$""",
        RegexOption.IGNORE_CASE
    )

    private val DM_BOT_REPLY_REGEX = Regex(
        """(?i)^(?:sent|check\s+(?:your\s+)?(?:dm|dms|inbox|messages?)|dm\s+sent|shared)[!.\s]*$"""
    )

    private val URL_OR_MENTION_HINT = Regex("""(?i)(?:https?://|\.[a-z]{2,4}/|github\.com|@[a-z0-9_.]{2,})""")

    fun extractPromptedTriggerWords(caption: String): Set<String> {
        if (caption.isBlank()) return emptySet()
        val triggers = mutableSetOf<String>()
        CAPTION_TRIGGER_REGEX.findAll(caption).forEach { match ->
            val word = match.groupValues.getOrNull(1)?.trim()?.lowercase().orEmpty()
            if (word.length in 2..24 && word !in setOf("below", "down", "here", "this", "that", "for", "and", "the", "your", "with")) {
                triggers.add(word)
            }
        }
        return triggers
    }

    fun filterSubstantiveComments(
        comments: List<RawReelComment>,
        caption: String,
        maxCount: Int = 12
    ): List<String> {
        if (comments.isEmpty()) return emptyList()
        val triggers = extractPromptedTriggerWords(caption)
        val seenTexts = HashSet<String>()

        return comments
            .asSequence()
            .mapNotNull { raw ->
                val text = raw.text.replace(Regex("""\s+"""), " ").trim()
                if (text.isBlank()) return@mapNotNull null

                val normalized = text.lowercase()
                val stripped = normalized.replace(Regex("""[^\p{L}\p{N}\s]"""), "").trim()
                if (stripped.isBlank()) return@mapNotNull null

                // Ignore creator-prompted automation words (e.g. "LINK", "PROMPT", "CODE")
                if (stripped in triggers) return@mapNotNull null
                if (stripped in COMMON_DM_BAIT_WORDS) return@mapNotNull null
                if (DM_BOT_REPLY_REGEX.matches(stripped)) return@mapNotNull null
                if (GENERIC_PRAISE_REGEX.matches(stripped)) return@mapNotNull null

                val wordCount = stripped.split(Regex("""\s+""")).count { it.isNotBlank() }
                val hasUrlOrMention = URL_OR_MENTION_HINT.containsMatchIn(text)
                if (!hasUrlOrMention && (text.length < 15 || wordCount < 3)) {
                    return@mapNotNull null
                }

                if (!seenTexts.add(normalized)) return@mapNotNull null
                raw.copy(text = text)
            }
            .sortedByDescending { it.likeCount }
            .take(maxCount)
            .map { comment ->
                val cleanAuthor = comment.author.trim().removePrefix("@")
                if (cleanAuthor.isNotBlank()) "@$cleanAuthor: ${comment.text}" else comment.text
            }
            .toList()
    }
}
