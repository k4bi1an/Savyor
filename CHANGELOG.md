# Changelog

## 3.2.1
- Hardened Gemini extraction, Ask Your Library, and In-Note Assistant prompts with delimited untrusted-text tags and narrowed tag escaping (`GeminiPromptBuilder`)
- Added grounded search support in `InNoteAssistantClient`, `ErrorMessageMapper` user-facing error mapping, and `CommentFilter` improvements
- Bumped `versionCode` to 8 (`3.2.1`)

## 3.2.0
- Added Ask Your Library cross-library assistant with query expansion (6-10 synonyms), 24-note tiered context, coverage indicator, clickable saved-note chips, and clickable web links
- Added persistent interactive checklists on steps, ingredients, exercises, commands, and items
- Added Focus Mode with `FLAG_KEEP_SCREEN_ON`, step progress bar, and Mark Tried completion
- Added inbuilt step wait timers (`StepTimerParser`) with system alarm playback and negative overtime counting
- Added multi-select batch triage bar (Move Category, Set Status, Star, Copy Markdown Bundle, Trash)
- Added Android Home Screen Widget (`SavyorWidgetProvider`) with unread count and `+ Save` shortcut
- Added weekly SAF Auto-Backup (`AutoBackupWorker`, retains last 3 archives) and 30-day Recently Deleted (Trash)
- Added `yt-dlp` comment extraction + `CommentFilter` for commenter alternatives and pros/cons while stripping DM-bait
- Enforced pure English `EN` transcripts separate from mixed/native `original_transcript`
- Updated onboarding tutorial and configured it to display on first install and app updates

## 3.0.0
- Added multi-platform support for Instagram Reels/carousels, YouTube videos/Shorts, and TikTok
- Added In-Note Assistant (`InNoteAssistantSheet`) scoped to the open reel
- Added Gemini model fallback chain and R8/ProGuard hardening for release builds

## 2.1.1
- Replaced `LazyRow` in the top category strip with a non-disposing scrollable `Row` (`CategoryDragMath`) to fix drag-to-end reordering and tab jitter
- Moved `Visual memory cue` to the bottom of Reel notes and aligned numbered list badges via `NumberedListItem`
- Set `gemini-3.5-flash-lite` as the default model for new users and streamlined reminder presets to 1h, 6h, 24h, and custom

## 2.1.0
- Moved status editing into Note Detail with matte pills and restored minimal `6.dp` unread dots on Library cards
- Added `"Remind later timer"` custom presets and `Dismiss` / `Remind Again` / `Completed` notification actions
- Added `UpdateScreen` (`Updates & changelog`), `DailyUpdateCheckWorker`, onboarding tutorial overhaul, `/p/` carousel deduplication, and optional anonymous diagnostics buffering

## 2.0.0
- Redesigned UI with Obsidian & Porcelain Liquid Crystal surfaces and sans-serif/monospace typography
- Added drag-and-drop category sorting, 6-second undo delete, and bulk import from Instagram exports
- Added Room FTS4 search, WebP image compression, and `LinkExtractor` regex rescue

## 1.0.0
- Initial Android release with `yt-dlp` download, Gemini video analysis, Room persistence, and GitHub OTA updater
