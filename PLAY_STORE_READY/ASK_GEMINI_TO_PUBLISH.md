# Google Play Store Handoff Package (`PLAY_STORE_READY`)

Everything needed to upload and publish **Nothing Music Player** (`com.schusan.nothingmusicplayer`) on Google Play Store is inside this folder.

> **Moving to Another Laptop? Also Back Up Your Private Signing Key:**
> The private upload keystore (`D:\Nothing Music Player Widget\keystore\nothing-music-upload.jks` and `KEYSTORE_CREDENTIALS_BACKUP.txt`) stays outside public GitHub for security. When moving to your other laptop, copy the **entire** `D:\Nothing Music Player Widget\` folder (or copy `keystore/` privately via USB) so you can sign future app updates cleanly.

---

## Copy & Paste Prompt for Gemini on Your Other Laptop

Open this **`PLAY_STORE_READY`** folder on your other laptop, open **Google Play Console** (`https://play.google.com/console`), and paste this exact prompt into Gemini:

```text
I copied the PLAY_STORE_READY folder for my Android app "Nothing Music Player" (package: com.schusan.nothingmusicplayer) to this laptop and want to publish it to Google Play Console.
Everything is already compiled, signed, and 100% offline-verified (free app, zero ads, zero INTERNET permission, all data stays on-device).

Using the files right inside this PLAY_STORE_READY folder, walk me through / help fill every Google Play Console step in exact order:

1. Create App:
   - App name: Nothing Music Player
   - Default language: English (United States)
   - App or game: App
   - Free or paid: Free

2. App Content & Compliance (copy exact answers from PLAY_CONSOLE_ANSWERS.md):
   - Privacy Policy URL: https://schusanp1.github.io/nothing-music-player-widget/privacy-policy.html
   - Ads: No, my app does not contain ads
   - App Access: All functionality is available without login or special access
   - Data Safety: Does your app collect or share any user data? -> No
   - Target Audience: 13-15, 16-17, 18 and over (not child-directed)
   - Advertising ID: No
   - Government / Financial / Health / News / COVID-19: No / Not applicable
   - Content Rating (IARC): Answer No to all sensitive content / UGC / sharing questions
   - Permissions Declarations (when prompted by Play Console App Content):
     Copy the exact justifications from PLAY_CONSOLE_ANSWERS.md for:
       * RECORD_AUDIO (real-time FFT Visualizer animation only)
       * READ_MEDIA_AUDIO (on-device embedded audio tag & local .lrc offline lyrics extraction only)
       * SYSTEM_ALERT_WINDOW (optional lock-screen music overlay)
       * BIND_NOTIFICATION_LISTENER_SERVICE (Android MediaSession playback control)

3. Main Store Listing (copy copy/paste text & upload images from this folder):
   - App Category: Music & Audio
   - App Name, Short Description, Full Description, and Tags: copy from STORE_LISTING_COPY_PASTE.md
   - App Icon (512x512 PNG): upload graphics/ic_playstore_512.png
   - Feature Graphic (1024x500 PNG): upload graphics/feature_graphic_1024x500.png
   - Phone Screenshots: upload all 3 PNGs from graphics/screenshots/
   - Contact Email: paudelsujan420@gmail.com
   - Website: https://github.com/SchusanP1/nothing-music-player-widget

4. Upload Release Bundle & Submit:
   - Go to Testing -> Closed testing (required for new personal Play Console accounts) or Production -> Create new release
   - Keep Play App Signing enabled (recommended default)
   - Upload NothingMusicPlayer-v1.0.0-release.aab
   - Upload mapping.txt under Deobfuscation / ReTrace files
   - Save, check any warnings, and click Submit for review!
```

---

## Complete File List Inside `PLAY_STORE_READY/`
- `NothingMusicPlayer-v1.0.0-release.aab` — **Upload this `.aab` to Google Play Console**
- `NothingMusicPlayer-v1.0.0-release.apk` — Signed standalone APK for sideload testing on Android
- `mapping.txt` — R8 crash deobfuscation file for Play Console
- `STORE_LISTING_COPY_PASTE.md` — Copy-paste App Name (20 chars), Short Description (78 chars), Full Description (<4,000 chars including Ultra ECO Battery Saver), and SEO keywords
- `PLAY_CONSOLE_ANSWERS.md` — Copy-paste answers for Data Safety, Privacy Policy URL, Ads, Target Audience, and Sensitive Permissions
- `ASK_GEMINI_TO_PUBLISH.md` — This guide + the copy-paste Gemini prompt
- `graphics/ic_playstore_512.png` — 512×512 Play Store App Icon
- `graphics/feature_graphic_1024x500.png` — 1024×500 Play Store Feature Graphic
- `graphics/screenshots/01_home_widget_player.png` — Real 4×2 Dot-Matrix Home Screen Widget screenshot
- `graphics/screenshots/02_lockscreen_overlay.png` — Pitch-black Lock Screen Overlay, Clock Themes & Offline Lyrics
- `graphics/screenshots/03_ultra_eco_mode.png` — Samsung-inspired Ultra ECO Battery Saver showcase
- `legal/` — `LICENSE` (MIT), `NOTICE.md`, `PRIVACY_POLICY.md`, `privacy-policy.html`, `TERMS_OF_USE.md`
