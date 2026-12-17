# Savyor Architecture

## Processing Pipeline

```
Share Sheet / + Button / Widget / BulkImportManager
        |
        v
ProcessReelWorker (WorkManager, UniqueWork per shortcode)
  1. YtDlpEngine         -> downloads progressive MP4 + .info.json (caption, creator, comments)
  2. CommentFilter       -> extracts caption triggers, strips DM-bait & praise, keeps top comments
  3. GeminiFilesClient   -> uploads temp media once, polls until ACTIVE, analyzes, deletes remote file
  4. LinkExtractor       -> normalizes OCR/caption/official/search URLs + regex backfill
  5. FrameExtractor      -> extracts cover + key_moments via MediaMetadataRetriever -> WebP
  6. SavyorDatabase      -> writes ReelEntity + updates FTS4, deletes temp MP4 from cacheDir/reels_temp
```

## Room Database (Schema v8)

| Entity | Table | Purpose |
|---|---|---|
| `ReelEntity` | `reels` | Core note data, transcripts, `structured_content` JSON, `checked_items_json`, `deleted_at`, and stage telemetry |
| `ReelFtsEntity` | `reels_fts` | FTS4 virtual table indexing title, summary, takeaways, transcript, creator, `user_note`, and `visual_memory` |
| `CategoryEntity` | `categories` | User-defined topics with sort order and color token |
| `CategoryCorrectionEntity` | `category_corrections` | Recent user category reassignments fed back into `GeminiPromptBuilder` |

## Gemini Model Fallback Rules (`GeminiFilesClient`)

- **Auto / `gemini-4-hydrogen` mode** walks `FALLBACK_CHAIN`:
  1. `gemini-3.8-flash`
  2. `gemini-3.5-flash-lite`
  3. `gemini-3.6-flash`
- YouTube videos start on `gemini-3.5-flash-lite` before falling back to `gemini-3.8-flash`.
- Automatic fallthrough triggers on HTTP `429` (rate limit), `500`/`503` (transient server error), `404` (model unavailable), `400` (unsupported config), or `finishReason == "MAX_TOKENS"`.
- Uploaded media is reused across fallback attempts via the same `fileUri` and always deleted in `finally`.

## Ask Your Library Retrieval & Ranking (`LibraryAssistantClient`)

1. **Query expansion (`expandQueryKeywords`):** Calls `gemini-3.5-flash-lite` (or fallback model, `maxOutputTokens = 96`, no thinking) to expand the user's question into 6–10 keywords and synonyms. Falls back silently to the original query on error.
2. **FTS4 lookup (`ReelDao.searchReelsFtsOnce`):** Runs FTS4 against both the sanitized original query and the `OR`-joined expanded terms (up to 20 matches each).
3. **Local scoring (`rankCandidatesWithCoverage`):** Scores completed, non-trashed reels in the active scope (`All` or selected category): `+20` for FTS match, plus per-token weights (`title +8`, `use_when +6`, `summary +4`, `creator +4`, `visual_memory +4`, `structured_content +3`, `transcript +2`), and `+3` if starred and matched.
4. **Tiered context (`buildLibraryContextBlock`):** Sends up to **24** notes wrapped in `<saved_notes>...</saved_notes>` (tag-escaped): ranks `1..4` as `FULL` (summary, takeaways, structured details, links, transcript excerpt) and ranks `5..24` as `COMPACT` (title, creator, category, trimmed summary and takeaways). The UI displays `"Based on X of Y matching notes"` below the reply.

## WorkManager & Process-Death Recovery

- `ProcessReelWorker` runs as unique work (`process_reel_<shortcode>`) with `ExistingWorkPolicy.KEEP` (or `REPLACE` on explicit Retry).
- `LibraryViewModel.reconcileStalledJobs()` (called on startup and Pull-to-Refresh) checks WorkManager state for any reel stuck in `QUEUED`/`DOWNLOADING`/`UPLOADING`/`ANALYZING`/`FRAMES` whose worker is missing, cancelled, or failed, and transitions it to `FAILED` with a retryable error message.
- `BulkImportManager` processes URLs sequentially with 20-second pacing, persists remaining URLs in `BulkImportState` on HTTP 429 or user pause, and supports Resume and Cancel.
- `AutoBackupWorker` runs weekly (`ExistingPeriodicWorkPolicy.UPDATE`) to write a `.zip` to the user's SAF folder, keep the last 3 archives, and purge Trash items older than 30 days.
