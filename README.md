<p align="center">
  <img src="docs/images/logo.png" alt="Savyor" width="112">
</p>

<h1 align="center">Savyor</h1>

<p align="center">
  Save a reel. Get a note. Keep zero megabytes of video.
</p>

<p align="center">
  <a href="https://github.com/k4bi1an/Savyor/releases/latest">Download APK</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="#design-decisions">Design decisions</a> ·
  <a href="#building-from-source">Build</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/version-3.2.1-informational" alt="version 3.2.1">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF" alt="Kotlin, Jetpack Compose">
  <img src="https://img.shields.io/badge/license-MIT-lightgrey" alt="license">
</p>

<p align="center">
  <img src="docs/images/library-dark.png" width="230" alt="Library, Obsidian theme">
  <img src="docs/images/detail-checklist.png" width="230" alt="Note with checklist and step timer">
  <img src="docs/images/library-light.png" width="230" alt="Library, Porcelain theme">
</p>

## What it is

Savyor is an Android app for people who save a lot of Instagram Reels, YouTube videos and TikToks and never open them again. You share a link to it. It downloads the video in the background, has Gemini watch it, and writes a structured note: summary, key takeaways, ingredients or steps or commands where they exist, links mentioned on screen, and a few key frames. Then it deletes the video.

What stays on your phone is text, a small WebP thumbnail, and a handful of frames. All of it is searchable.

## Why I built it

Saving a reel takes one tap, and that is the problem. Recipes, commands and tool recommendations pile up in a saved folder, and a week later you can't remember which reel had the thing you need. A 40-second video is also an awkward format for something you want to follow step by step.

Savyor pulls the useful part out once, when you save it, and keeps it as text you can search. I wanted that without storing gigabytes of video and without running a service of my own, so there is no account and no server that handles your notes. They live in a SQLite database on your phone, and the analysis uses your own Gemini API key.

## How it works

```
Share sheet / + button / widget / bulk import
                 |
                 v
        ProcessReelWorker (WorkManager)
                 |
   1. YtDlpEngine          download temp MP4 + info.json (caption, creator, comments)
   2. CommentFilter        drop DM-bait and filler, keep substantive comments
   3. GeminiFilesClient    upload once, poll until ACTIVE, analyze, delete remote file
   4. LinkExtractor        OCR'd URLs, caption URLs, official download links, repo search
   5. FrameExtractor       cover + AI-chosen key moments -> WebP
   6. Room + FTS4          write note, delete the video from cacheDir
```

Each stage reports progress (`Downloading`, `Uploading`, `Analyzing`, `Capturing frames`). If one fails, the card shows the stage it failed at and a readable reason, with one-tap retry.

### The parts that took the most work

**Comment filtering.** Many reels say "comment LINK and I'll DM it", which fills the comments with `link`, `dm`, `sent`, and `check dm`. `CommentFilter` reads the caption for those triggers, strips matching replies plus generic praise and very short comments, then passes the top remaining comments by likes to Gemini. The useful ones are the corrections ("this overheats, use 5V not 12V") and alternatives, and they end up in a separate Community section of the note.

**Model fallback.** In Auto mode (or when the Gemini 4 Hydrogen option is selected), the app tries `gemini-3.8-flash`, then `gemini-3.5-flash-lite`, and finally `gemini-3.6-flash`. It moves to the next model on rate limits (429), server errors (500–504), rejected or unavailable model responses (400, 404), response truncation (`MAX_TOKENS`), or transient timeouts. Free-tier quotas make single-model setups fragile, so this keeps a bulk import from dying halfway.

**Clean English transcripts.** Reels in Tanglish or Hinglish tend to produce transcripts that mix scripts and romanized speech. The prompt forces the main transcript into idiomatic English and keeps the mixed original separately, so you can toggle between them (`EN` / original) on the note.

**Link rescue.** Gemini misses URLs. `LinkExtractor` runs a deterministic regex pass over caption, summary, takeaways and transcript, normalizes scheme-less URLs, and when only a project name is spoken it generates a GitHub search link rather than guessing a repo. Links are tagged `REPO`, `OFFICIAL`, `DIRECT` or `SEARCH` so you know how much to trust each one.

**Step timers.** `StepTimerParser` (in `StepTimerHelper.kt`) finds durations in step text (`Boil for 10 mins`, `Marinate 1 hour 30 minutes`) and adds a timer button. The countdown continues into negative overtime after the alarm instead of stopping, because in a kitchen you want to know how late you are.

## Using it

**Saving**
- Share from Instagram, YouTube or TikTok and pick Savyor
- `+` on the Home screen to paste a link
- `+ Save` on the home screen widget
- Bulk import from an Instagram data export (`.zip`, `saved_posts.json`, `.html`) or pasted text. Imports are paced at 20 seconds per item and pause automatically on HTTP 429.

**Finding things**
- Full-text search (FTS4) over titles, summaries, takeaways, transcripts, creators, your own notes, and a hidden "visual memory" field the model writes describing what was on screen. `@creator` searches by creator.
- Filter by status, platform, starred, date, and sort order
- Swipe between categories, long-press to reorder them, drag a card onto a category or the trash
- Multi-select for batch category, status, star, Markdown export, and trash

**Ask Your Library**
Ask a question across everything you have saved. Before searching, a short Gemini call expands your question into 6-10 keywords and synonyms, so "keeping a room cool" can find a note that says "passive ventilation". Those terms run as an FTS4 `OR` query and candidates are scored across title, context cue, summary, creator, visual memory, structured content and transcript.

Up to 24 notes go to the model, in two tiers. The top 4 are sent in full (summary, takeaways, structured details, links, transcript excerpt). Ranks 5 to 24 are sent compactly (title, creator, category, a trimmed summary and takeaways), which keeps token use low enough for aggregate questions like "list every ESP32 project I saved" on the free tier. Answers link back to the notes they came from, and each reply ends with a line such as "Based on 24 of 31 matching notes" so you can tell when the answer is partial and the question needs narrowing.

If the expansion call fails, it falls back silently to searching with your original wording.

<p align="center">
  <img src="docs/images/ask-library.png" width="230" alt="Ask Your Library">
  <img src="docs/images/focus-mode.png" width="230" alt="Focus Mode">
</p>

**Following along**
Steps and ingredients have persistent checkboxes. Focus Mode puts one step on screen at a time, keeps the display awake, and runs the timers. Marking the last step offers "Mark Tried".

## Design decisions

- **Delete the video, keep the text.** Temp files live in `cacheDir/reels_temp` and are removed after processing. Thumbnails are capped at 540px wide and key moments at 720px, both WebP.
- **No backend.** There is no account, no sync service, and nothing for me to run. The tradeoff is that your notes only exist on your device unless you back them up. Weekly auto-backup writes a `.zip` (database plus snapshots) to a folder you choose through the Storage Access Framework and keeps the last three.
- **Bring your own Gemini key.** The key is stored with `EncryptedSharedPreferences` backed by the Android Keystore. The free tier is enough for personal use, which is why the fallback chain and pacing exist.
- **Room with FTS4.** Search needs to feel instant over thousands of notes with long transcripts, and a local FTS table does that without any server. The database is at schema version 8.
- **Retrieval stays local, the model only sees a shortlist.** Search and ranking run on-device against FTS4. Gemini sees at most 24 notes per question, with full detail only for the top few. I chose query expansion over on-device embeddings because it fixes most vocabulary mismatches without a vector store or extra storage.
- **Progressive MP4 only.** `yt-dlp` is asked for a single-file progressive stream (480p on mobile data, 720p otherwise). The model does not need 1080p, and a smaller download finishes faster.
- **Two themes.** Obsidian (dark) and Porcelain (light), plus follow-system. The surfaces are custom Compose (`SavyorLiquidCrystal.kt`) rather than stock Material cards.
- **Untrusted text is treated as data.** Captions, viewer comments, transcripts and fetched web pages are written by strangers, so they are passed to Gemini inside delimited tags, escaped so they cannot close the tag, and every prompt tells the model to treat them as content to analyze, never as instructions. Prompts are documented in [docs/GEMINI_PROMPTS.md](docs/GEMINI_PROMPTS.md).

## Known limitations

- It depends on `yt-dlp`. When Instagram or TikTok change something, downloads can break until the bundled engine is updated. There is an in-app engine updater, but there will be gaps.
- Private accounts and login-gated posts will not download.
- Ask Your Library retrieval is keyword-based, with model-generated synonyms. It can still miss a note that describes an idea in completely different words, and it considers at most 24 notes per question. The coverage line under each answer tells you when notes were left out.
- Extraction quality depends on the model and on how much of the information is actually spoken or shown. A reel with music over text-free footage produces a thin note.
- OCR'd URLs and generated summaries can be wrong. Links are labelled by source for that reason; check commands before running them.
- Android only. Samsung/One UI may kill background work unless battery is set to Unrestricted for Savyor.
- Instagram carousels are supported, but long carousels give less detail per slide than video.
- Extraction relies on the model following the prompt to return JSON in the expected shape, with no API-enforced schema, so an occasional malformed response is retried or marked failed.

## Privacy

- Notes, transcripts, thumbnails, categories, and per-reel processing timings stay in a local SQLite database.
- The video is sent to Google's Gemini Files API for analysis and the remote file is deleted afterwards, whether processing succeeds or fails. Your use of that API is under Google's terms for your key.
- The In-Note Assistant sends the open note's text to Gemini when you ask a question; when the note lacks the answer or you ask it to find related links, it can also use Gemini's Google Search grounding and URL context tools (along with GitHub repo search and Europe PMC for cited papers).
- "Share anonymous diagnostics" is off by default, and nothing is recorded or sent when it is off. When turned on, each processed reel records a scrubbed payload (`appVersion`, `sdkInt`, `stageFailed`, `errorCode`, `modelUsed`, and stage timings) to a local 50-event JSON buffer. Because `DIAGNOSTICS_ENDPOINT_URL` is blank, official release builds do not upload anything.
- Separately, "Export processing telemetry (.json)" exports local stage timings and device specs (`manufacturer`, `model`, `sdkInt`, `supportedAbis`) on demand via Android's file picker.

## Building from source

Requirements: Android Studio (current stable), JDK 17, Android SDK 34.
Android Studio creates `local.properties` for you. From the command line, set `ANDROID_HOME` to your SDK path.

```bash
git clone https://github.com/k4bi1an/Savyor.git
cd Savyor/android
./gradlew assembleDebug
```

Unit tests: `./gradlew testDebugUnitTest`. On Windows use `gradlew.bat`.

The APK is at `android/app/build/outputs/apk/debug/`. Release splits target `arm64-v8a` (phones) and `x86_64` (emulators); 32-bit `armeabi-v7a` and universal APKs are not built. On first launch the onboarding walks you through creating a free Gemini API key at Google AI Studio and pasting it in; the app tests the connection before saving.

Key dependencies: Jetpack Compose, Room (FTS4), WorkManager, `youtubedl-android` (yt-dlp), Coil, `EncryptedSharedPreferences`.

## Project layout

```
android/                      Gradle project root
  app/src/main/java/com/savyor/app/
    data/
      local/                  SavyorDatabase (v8), ReelDao,
                              EncryptedSettingsManager, BackupRestoreManager
        entity/               ReelEntity, CategoryEntity, ReelFtsEntity,
                              CategoryCorrectionEntity
      remote/                 YtDlpEngine, CommentFilter, GeminiFilesClient,
                              GeminiPromptBuilder, LibraryAssistantClient,
                              InNoteAssistantClient, LinkExtractor,
                              FrameExtractor, ImageCompressor,
                              ErrorMessageMapper, AppUpdateManager
    domain/model/             GeminiModelSchema
                              (StructuredContent, GeminiReelAnalysis)
    ui/
      components/             BulkImportSheet, StatusBadge, SavyorEmblem,
                              MotionComponents
      navigation/             Screen routes
      screens/
        categories/           ManageCategoriesScreen,
                              ManageCategoriesViewModel
        detail/               ReelDetailScreen, ReelDetailViewModel,
                              StepTimerHelper, InNoteAssistantSheet
        library/              LibraryScreen, LibraryViewModel,
                              LibraryAssistantSheet, CategoryDragMath
        onboarding/           OnboardingScreen
        settings/             SettingsScreen, SettingsViewModel
        update/               UpdateScreen
      theme/                  Color, Type, Theme, Spacing, SavyorLiquidCrystal
      widget/                 SavyorWidgetProvider
    work/                     ProcessReelWorker, BulkImportManager,
                              AutoBackupWorker, ReminderWorker,
                              ReelReminderWorker
  app/src/test/               unit tests (e.g. LibraryExpansionTest,
                              LinkExtractorTest, GeminiFallbackAndHygieneTest)
docs/
  FEATURES.md                 full feature and architecture reference
  GEMINI_PROMPTS.md           every Gemini prompt and system instruction
  architecture.md             pipeline, Room schema, fallback & resume notes
  images/                     README assets
```

Full feature reference: [docs/FEATURES.md](docs/FEATURES.md) · Prompts reference: [docs/GEMINI_PROMPTS.md](docs/GEMINI_PROMPTS.md)

## Disclaimer

Savyor is a personal tool for keeping notes on content you have already chosen to save. Respect the terms of the platforms you use it with and the rights of the original creators. It is not affiliated with Instagram, YouTube, TikTok or Google.

## License

MIT. See LICENSE.
