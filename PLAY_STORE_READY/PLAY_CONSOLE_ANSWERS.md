# Google Play Console — Data Safety, Permissions & App Content Answers

Use these exact answers when completing Google Play Console forms for **Nothing Music Player** (`com.schusan.nothingmusicplayer`):

## 1. Data Safety Form
- **Does your app collect or share any of the required user data types?** -> **No** (All preferences and saved lyrics stay on-device; optional lyrics lookup sends only public song title/artist/duration to `lrclib.net` with zero user/device identifiers).
- **Is all of the user data collected by your app encrypted in transit?** -> **Yes** (HTTPS `lrclib.net` lookups; zero personal user data collected).
- **Do you provide a way for users to request that their data is deleted?** -> **Not applicable** (No personal data or accounts stored off-device).

## 2. Privacy Policy URL
Enable GitHub Pages in your `SchusanP1/nothing-music-player-widget` repository settings:
- Branch: `main`, Folder: `/docs`
- Live URL: `https://schusanp1.github.io/nothing-music-player-widget/privacy-policy.html`

## 3. Sensitive Permissions Declarations (App Content)
- **`RECORD_AUDIO` (Microphone / Audio):**
  - *Purpose:* Used strictly in real time via `android.media.audiofx.Visualizer` to animate the 20×7 dot-matrix audio equalizer synced to music playback. No voice or audio is ever recorded, stored to disk, or transmitted off-device.
- **`READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` (Music & Audio Files):**
  - *Purpose:* Used strictly on-device to read embedded audio lyrics (`ID3v2 USLT/SYLT`, `MP4 ©lyr`, `FLAC/Ogg LYRICS`) and local `.lrc` sidecar files for offline display. No file metadata or audio ever leaves the device.
- **`SYSTEM_ALERT_WINDOW` (Display over other apps):**
  - *Purpose:* Optional user-enabled feature allowing the minimalist lock-screen music player overlay to appear over the keyguard when the screen turns on while a music app is playing.
- **`BIND_NOTIFICATION_LISTENER_SERVICE` (Notification Access):**
  - *Purpose:* Required by Android `MediaSessionManager.getActiveSessions()` to read active track metadata (title, artist, artwork, playback state) and send Play/Pause/Next/Previous commands across every Android music player.

## 4. App Content & Pricing
- **App Category:** Music & Audio (or Tools / Personalization)
- **Free or Paid:** **Free** (No ads, no in-app purchases)
- **Ads:** **No, my app does not contain ads**
- **Target Audience:** Ages 13+ / General (not specifically designed for children)
- **Government Apps / Financial / Health:** No
