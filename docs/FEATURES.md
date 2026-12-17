# Savyor — Complete Feature & Architecture Guide

**Version:** `3.2.1` (`versionCode 8`) · **Package:** `com.savyor.app` · **Android:** `minSdk 26` (Android 8.0+) / `targetSdk 34`

Savyor is a local-first Android app that turns Instagram Reels, Instagram photo carousels, YouTube videos/Shorts, and TikTok videos into structured, searchable, permanent reference notes — and immediately deletes the downloaded video file so your library uses **0 MB of permanent video storage**.

---

## 1. Core Architecture & Privacy

- **0 MB Permanent Video Storage:** Videos are downloaded temporarily to `cacheDir/reels_temp`, analyzed by Gemini and `MediaMetadataRetriever`, and deleted immediately after processing. Only lightweight compressed WebP thumbnails (`<= 540px` wide) and key-moment snapshots (`<= 720px` wide) are kept.
- **Local-First Database:** All notes, transcripts, checklists, links, categories, and telemetry live in a local SQLite database (`SavyorDatabase` v8 via Room) with **FTS4 full-text search** (`reels_fts`) across titles, summaries, takeaways, transcripts, creators, personal notes, and visual memory cues.
- **Encrypted Credentials:** Your Gemini API key and preferences are stored on-device using `EncryptedSharedPreferences` backed by Android Keystore (`EncryptedSettingsManager`).
- **Liquid Crystal UI:** Built in Jetpack Compose with two calibrated themes (**Obsidian** dark and **Porcelain** light, plus **System** auto-follow) and a custom Liquid Crystal surface system (`SavyorLiquidCrystal.kt`).

---

## 2. Supported Platforms & Capture Entry Points

Savyor supports **Instagram** (Reels and multi-slide photo carousels), **YouTube** (standard videos and Shorts), and **TikTok** videos.

You can save items in four ways:
1. **Android Share Sheet (`ShareReceiverActivity`):** In Instagram, YouTube, or TikTok, tap **Share → Savyor** to queue background processing immediately without leaving the app.
2. **Home `+` Button:** Tap the `+` button in the bottom floating pill on the Home screen to paste a link or open Bulk Import.
3. **Home Screen Widget (`+ Save`):** Tap `+ Save` on the Savyor Home Screen Widget to jump straight into the Save Reel dialog.
4. **Bulk Import (`BulkImportSheet`):** Import multiple links at once from an Instagram data export (`.zip`, `saved_posts.json`, `.html`) or pasted multi-URL text.

---

## 3. AI Extraction & Processing Pipeline (`ProcessReelWorker`)

When a video or post is queued, `ProcessReelWorker` runs sequentially in the background with live stage progress (`Downloading` → `Uploading` → `Analyzing` → `Capturing frames`):

1. **Download & Metadata (`YtDlpEngine`):**
   - Uses `youtubedl-android` (`yt-dlp`) with progressive single-file MP4 selection (`480p` on slow mobile data, `720p` fast progressive otherwise) and `--write-info-json`.
   - Extracts creator name, `@username`, original caption, and up to 15 comments (`--write-comments`).
2. **Smart Comment Filtering (`CommentFilter`):**
   - Scans the creator's caption for comment-automation triggers (e.g., `comment "MUX"`, `type LINK`, `reply CODE`).
   - Strips automated DM-bait replies (`link`, `dm`, `code`, `info`, `sent`, `check dm`), generic praise (`nice`, `fire`, `awesome`), and short low-signal comments.
   - Passes the top substantive comments (sorted by likes) to Gemini to extract **alternatives, pros & cons, corrections, and warnings**.
3. **Gemini Multimodal Analysis & Fallback Chain (`GeminiFilesClient` & `GeminiPromptBuilder`):**
   - Uploads the temporary video once via the Gemini Resumable Files API, polls until `ACTIVE`, and deletes the remote file in `finally`.
   - In **Auto (Recommended)** mode, automatically falls through `gemini-4-hydrogen` → `gemini-3.8-flash` → `gemini-3.5-flash-lite` → `gemini-3.6-flash` on `429`, `500`/`503`, `404`, `400`, or `MAX_TOKENS`.
   - Enforces **100% pure idiomatic English** in `transcript` (preventing Tanglish/Hinglish/mixed romanized speech from leaking into the English transcript) while preserving mixed/native speech in `original_transcript`.
   - Extracts `title`, `category` (informed by your past category corrections), `summary`, `use_when`, `key_takeaways`, `structured_content` (ingredients, steps, prerequisites, commands, code snippets, exercises, items, identified products, `comment_insights`), `key_moments`, `extracted_resources`, and `visual_memory` (saved for search recall without cluttering the detail UI).
4. **Link Extraction & Regex Rescue (`LinkExtractor`):**
   - Captures on-screen OCR URLs/GitHub `owner/repo` paths (`REPO`), caption/spoken URLs (`DIRECT`), canonical official software download links (`OFFICIAL`), and safe GitHub repository search links (`SEARCH`) when only a project name is spoken.
   - Normalizes scheme-less URLs and runs a deterministic regex backfill over captions, summaries, takeaways, and transcripts.
5. **Hardware Frame Extraction & WebP Compression (`FrameExtractor` & `ImageCompressor`):**
   - Uses `MediaMetadataRetriever` to extract cover thumbnails (with black-frame fallback) and AI-selected `key_moments`.
   - Filters out blank/transition frames and near-duplicate frames, then compresses covers to `<= 540px` WebP and moments to `<= 720px` WebP.
6. **Transparent Error Handling & Retry (`ErrorMessageMapper`):**
   - Failed reels display a concise stage + human-readable error message with **1-tap Retry** on individual cards or **Retry All** / **Clear** in the failed-reels banner.

---

## 4. Home Library Screen & Ease-of-Access Controls (`LibraryScreen`)

### Top Header Buttons
- **Ask Your Library (`AutoAwesome` icon):** Opens the cross-library AI chat sheet.
- **Multi-Select (`Checklist` icon):** Toggles batch selection mode across all visible cards.
- **View Mode Cycle (`GridView` / `ViewAgenda` / `ViewHeadline`):** Cycles between **Grid**, **List**, and **Compact** layouts.
- **Settings (`Settings` icon):** Opens the Settings screen.

### Category Strip & Swipe Navigation
- **Swipeable Feed (`HorizontalPager`):** Swipe left or right anywhere on the library feed to switch between `All` and your custom categories; the top tab strip auto-scrolls to stay in sync.
- **Add Topic (`+`):** Pinned at the end of the category strip to create a new category directly from Home.
- **Reorder Categories:** Long-press any category tab in the top strip to drag and reorder it.

### Drag-and-Drop Card Triage
- **Long-Press & Drag:** Long-press any reel card in Grid, List, or Compact view to reveal:
  - Right-side **`Move to`** category column (adaptive compact sizing so every category including `Other` fits cleanly without clipping).
  - Bottom **`Trash`** drop zone (moves the reel to Trash with a **6-second Undo** banner).

### Multi-Select Batch Action Bar
When Multi-Select is active, tapping cards toggles selection and reveals a floating bottom bar with:
- **Select All** — selects all currently filtered/visible reels.
- **Category** — batch-move selected reels to any category.
- **Status** — batch-set status (`UNREAD`, `REVIEWED`, `TRIED`, `ARCHIVED`).
- **Star** — batch-star selected reels.
- **Markdown** — copies all selected reels formatted as a clean Markdown bundle to the clipboard.
- **Trash** — moves all selected reels to Recently Deleted (30-day Trash).

### Bottom Floating Pill (`[ Filter | Search or @user | + ]`)
- **Filter Icon:** Opens the **Filter & Sort** Liquid Crystal sheet (shows a live active-filter badge count).
  - Filter by **Status** (`All`, `Unread`, `Reviewed`, `Tried`, `Archived`), **Platform** (`All`, `Instagram`, `YouTube`, `TikTok`), **Starred only**, **Date** (`Any time`, `Today`, `Past week`, `Pick Date`, `Date Range`), **Sort** (`Newest`, `Oldest`, `Title`), plus quick links to **Manage Categories** and **Reset**.
- **Search Bar:** Instant FTS4 + `@creator` search across titles, notes, transcripts, and visual memory cues. Pressing the system Back button cleanly closes Search without exiting the app.
- **`+` Button:** Opens the Save Reel / Bulk Import sheet.

### Pull-to-Refresh & Bulk Import Controls
- **Pull-to-Refresh:** Swipe down on the library feed (unclipped indicator even on deep pulls) to reconcile stalled background jobs, clear Coil's image memory cache, and refresh Home Widgets.
- **Bulk Import Banner (`BulkImportManager`):** Shows live sequential Wi-Fi progress (`20s` pacing, auto-pauses on HTTP `429`) with **Pause**, **Resume**, and **Cancel** buttons directly on the banner.

---

## 5. Ask Your Library — Cross-Library AI Assistant (`LibraryAssistantSheet`)

- **Query Expansion & Tiered Context:** Before FTS4 runs, Gemini expands the user's question into 6–10 search keywords and synonyms (`expandQueryKeywords`) to catch vocabulary mismatches. It then ranks up to **24** matching completed reels using tiered context (full summaries, takeaways, details, links, and transcript excerpts for the top 4; compact title, summary, and takeaways for ranks 5–24) and displays an honest coverage line (e.g., `"Based on 24 of 31 matching notes"`).
- **Scope Toggle:** Switch between querying only the active category or **All Reels**.
- **Clickable Formatting, Links & Saved Notes:**
  - Cleanly formats bullets and bold spans without raw Markdown clutter.
  - Inline `[Reel Title](savyor://reel/...)` links and bottom **saved-note chips** jump straight to that reel's Detail screen.
  - Inline `https://...` links and bottom **web-link pills** open directly in your browser.

---

## 6. Reel Detail Screen & Action Tools (`ReelDetailScreen`)

### Floating Top Bar
- **Back:** Returns to Library.
- **Star (`★`):** Toggles favorite status.
- **Copy (`ContentCopy`):** Copies the complete note (including your personal `My Note` and Markdown links) to the clipboard.
- **Open Original App:** Opens the original link directly in **Instagram**, **YouTube**, or **TikTok** (with browser fallback).
- **More (`⋮`):** Re-analyze reel, view **Reel Details & Telemetry** sheet, or Delete reel.

### Two-Row Header Metadata
- **Row 1:** Full clickable **`@username`** pill (tapping jumps back to Library filtered by that creator) + saved date.
- **Row 2:** **Category** dropdown pill, **Status** dropdown badge (`UNREAD` with luminous glow; auto-transitions to `REVIEWED` on view unless manually overridden), and a 1-tap quick-action pill (**Mark Reviewed** / **Mark Tried** / **Mark Unread**).

### Notes Content & Productivity Features
- **Summary & Key Takeaways:** Direct answer summary and clean bulleted takeaways with a **Copy all** button.
- **Visual Moments:** Horizontal thumbnail strip of extracted key moments; tap any frame to open the pinch-to-zoom/pan **Fullscreen Lightbox** (with timestamp badges and captions).
- **Links:** Tappable cards tagged `REPO`, `OFFICIAL`, `DIRECT`, or `SEARCH`, with a **Copy Link** button and **Summarize Link** button (opens the in-note assistant).
- **Structured Notes & Interactive Checklists:**
  - Persists per-item checkmarks (`checked_items_json`) on **Ingredients**, **Steps**, **Exercises**, **Commands** (with 1-tap Copy), and **Items**.
  - **Inbuilt Step Timers (`StepTimerParser` in `StepTimerHelper.kt`):** Any step containing a wait duration (e.g., `Boil for 10 mins`, `Rest 45 sec`, `Marinate 1 hour 30 minutes`) displays a visible **Timer** button (`⏱ 10m`). Starting it shows a floating live countdown pill that plays the default system **Alarm** when reaching `00:00` and continues counting into **negative overtime** (`-00:01`, `-00:02`, ...) until stopped or dismissed.
  - **Focus Mode (`FocusModeDialog`):** Launches a full-screen step-by-step `HorizontalPager` with **`FLAG_KEEP_SCREEN_ON`**, progress bar, step checkboxes, step timers, Previous/Next navigation, and a final **Mark Tried** button.
- **Community Alternatives & Tips:** Displays commenter-suggested alternatives, pros & cons, and corrections filtered from DM-bait spam.
- **My Note:** Tap to write personal observations or tweaks with a sticky `Editing note` / `Cancel` / `Save note` bar docked cleanly above the keyboard.
- **Transcript:** Switch between **`EN`** (pure English) and the original mixed/native transcript, expand/collapse long transcripts, or copy the full transcript.
- **Related Reels:** Horizontal strip at the bottom recommending other saved reels from the same creator or category.
- **Ask Button:** Floating pill at bottom-right opening `InNoteAssistantSheet` for Q&A scoped strictly to the open reel.

---

## 7. Home Screen Widget, Launch Reveal & Onboarding

- **Home Screen Widget (`SavyorWidgetProvider`):** Obsidian-styled widget showing your total unread count, a highlighted unread/starred reel title + `When to use` cue (tap to open Detail), and a **`+ Save`** pill.
- **Liquid Obsidian Launch Reveal (`MainActivity`):** 750 ms cold-start animation with a crystal light-sweep across the emblem and ripple reveal (automatically skipped if system Animator Duration Scale is `0`).
- **Interactive Tutorial (`OnboardingScreen`):** 4-step walkthrough covering multi-platform saving & comment insights, organization & automation, free Gemini API key setup (with paste & live connection test), and Ask Your Library / Focus Mode / Step Timers. Automatically shown on **first install** and **every app update** (tracked via `onboarding_seen_version_code` vs `BuildConfig.VERSION_CODE`), and replayable anytime in Settings.

---

## 8. Settings & Data Management (`SettingsScreen` & `ManageCategoriesScreen`)

- **Appearance:** Switch between **System**, **Obsidian**, and **Porcelain**; toggle **Quick context cue** (`When to use` card); **Replay tutorial**.
- **Reminders:** Enable **Smart Reminders**, set **Frequency** (`12h`, `24h`, `48h`, `72h`, `Weekly`), **Preferred time**, **Quiet hours** (`10 PM – 8 AM`), **Starred only**, and **Send Test Reminder**.
- **Gemini AI:** Set/edit encrypted API key, **Test connection**, and choose **Model** (`Auto (Recommended)`, `Gemini 4 Hydrogen`, `Gemini 3.8 Flash`, `Gemini 3.5 Flash-Lite`).
- **Downloads:** Toggle **Wi-Fi only downloads**, **Import from Instagram** (bulk import), inspect/update **`yt-dlp` engine** (with auto-check status), and check/install **Savyor app updates** (`UpdateScreen`).
- **Organization:** **Manage categories** (create, rename, delete, reorder topics).
- **Backup & Trash:**
  - **Full backup (.zip)** & **Restore from backup (.zip)** (database + WebP snapshots).
  - **Weekly auto-backup** (`AutoBackupWorker`) to a user-selected SAF folder, automatically retaining the last 3 archives.
  - **Recently deleted (Trash)** sheet with 30-day automatic retention, **Restore**, **Delete**, and **Empty Trash**.
  - **Export compressed videos (.zip)** for Favorites or a selected category.
- **Storage & Device:** View DB/snapshot/temp storage usage, clear cached snapshots, and open Android Battery settings (`Unrestricted` recommended on Samsung/One UI).
- **Diagnostics:** Opt-in **Share anonymous diagnostics** toggle (off by default; when on, buffers scrubbed error codes, model fallbacks, and stage timings locally and POSTs only if `DIAGNOSTICS_ENDPOINT_URL` is configured at build time) and **Export processing telemetry (.json)** for local stage timings and device specs.
