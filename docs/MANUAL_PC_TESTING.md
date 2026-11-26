# Manual Testing on Windows PC Android Simulator

Run the interactive `SavyorPixel_API34` Android simulator on Windows using [`scripts/run_savyor_emulator.ps1`](../scripts/run_savyor_emulator.ps1).

## Quick Launch Commands

Run from the repository root in PowerShell:

- **Reuse/start emulator and open Savyor:**
  ```powershell
  .\scripts\run_savyor_emulator.ps1
  ```

- **Rebuild `app-x86_64-debug.apk`, install, reset to first-launch onboarding, and stream live logs:**
  ```powershell
  .\scripts\run_savyor_emulator.ps1 -Build -FreshInstall -Logs
  ```

- **Rebuild & install without wiping saved Reels/API key:**
  ```powershell
  .\scripts\run_savyor_emulator.ps1 -Build -Logs
  ```

- **Test an Instagram Share intent directly from PC:**
  ```powershell
  & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://www.instagram.com/reel/DdKXX_mTXLx/" -n com.savyor.app/.ui.ShareReceiverActivity
  ```

## Manual Verification Checklist

1. **First-launch Onboarding (`-FreshInstall`):**
   - Step 1 opens Google AI Studio (`aistudio.google.com/apikey`) and advances to Step 2.
   - Step 2 lets you paste your Gemini API key and run **Test Connection** inline.
   - Step 3 & Step 4 introduce `+` topics, `@username` search, and request `POST_NOTIFICATIONS` on Android 13+.
2. **Home Library:**
   - Top bar shows only `Savyor` + **Cycle View** + **Settings** (no `(N)` count pill, no borders).
   - Borderless category tabs (`All`, topics, `+`) with thin underline on active tab; long-press a custom topic to reorder.
   - Frameless `3:4` portrait thumbnails with only the overlaid short title (plus a tiny `6.dp` unread dot when `UNREAD`).
   - Processing cards show a calm circular ring with a single `%` inside (no top `"Analyzing..."` banner, no pulsing dots).
   - Centered bottom pill `[ Filter | Search or @user | (+) ]` widens smoothly while typing; `@username` filters by creator; hardware Back clears search without exiting.
3. **Side Category Slider & Soft-Delete Trash:**
   - Long-press any Reel card to reveal the curved right-edge category slider and bottom-center **Trash** target.
   - Dropping onto Trash hides the Reel and shows the **6-second** `"Your reel has been unsaved"` banner with **Undo**.
4. **Reel Detail:**
   - Pinned solid header (scrolled text never slices behind top bar).
   - Icon-only Instagram button opens Instagram / browser.
   - `Use when` is hidden by default (toggle in Settings → Appearance → *Show 'Use when' cues*).
   - `My note` sits at the bottom of the Notes tab.
5. **Settings & Backups:**
   - Theme selector: `System` / `Light` / `Dark`.
   - Daily AI quota circular ring inside `Gemini AI` + single-row `AI model` bottom sheet (`Auto`, `Gemini 3.8 Flash`, `Gemini 3.5 Flash-Lite`).
   - `Backup` offers **Notes only (.zip)**, **Full backup (.zip)**, **Restore**, and **Export compressed videos**.
   - `Clear snapshots cache` preserves all `thumb.webp` cover thumbnails.
