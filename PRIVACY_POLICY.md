# Privacy Policy — Nothing Music Player

**Effective Date:** December 8, 2026  
**Package Name:** `com.schusan.nothingmusicplayer`  
**Developer:** Schusan (`paudelsujan420@gmail.com`)  
**Repository:** https://github.com/SchusanP1/nothing-music-player-widget

---

## 1. 100% Free, Offline-First, Zero Data Collection
Nothing Music Player ("the App") is completely **100% free**, contains **zero advertisements**, **zero in-app purchases**, **zero analytics**, and **zero tracking SDKs**.

- **Offline-First & Optional Anonymous Lyrics Lookup:** All playback controls, equalizer, widget rendering, battery saver, and local lyrics extraction (`MediaMetadata`, embedded audio tags `ID3v2/MP4/FLAC/Ogg`, `.lrc` files, and the `NothingMusicLyrics` folder) work **100% offline**. When lyrics are not already saved on your phone and network is available (while Ultra ECO is OFF), the App sends only an anonymous query containing the track title, artist name, and duration to the public `lrclib.net` API and saves the exact lyrics into your device's `NothingMusicLyrics` folder so future plays stay offline.
- **100% On-Device Personal Preferences:** Preferences, clock themes, sleep timer state, and cached lyrics files stay strictly inside your phone.
- **No Personal Data Collected or Shared:** Zero accounts, zero device IDs, zero analytics, and zero data sold or shared.

---

## 2. Permissions Used & Why
Every permission requested by Nothing Music Player is processed strictly on-device:

1. **Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`)**
   - Used locally to read active media playback metadata (track title, artist, album art, playback state, and session controls) from whichever Android music app you use (Spotify, YouTube Music, Apple Music, local players, etc.). Notifications themselves are not logged, stored, or transmitted.
2. **Audio Visualizer (`RECORD_AUDIO`)**
   - Used solely to attach Android's `Visualizer` FFT frequency analyzer to the active audio mix so the 20×7 dot-matrix equalizer reacts in real time. Audio is **never** recorded, saved to storage, or transmitted off-device.
3. **Bluetooth Connect (`BLUETOOTH_CONNECT`)**
   - Used locally on Android 12+ to display your connected earbuds/headset name and battery percentage on the home-screen widget and output switcher.
4. **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)**
   - Used optionally (when enabled by you) to display the lock-screen music overlay when waking your screen while media is paused or playing.
5. **Vibration (`VIBRATE`)**
   - Provides tactile haptic feedback on widget and lock-screen buttons (excluding seekbar scrubbing).
6. **Modify System Settings & Sync (`WRITE_SETTINGS`, `WRITE_SYNC_SETTINGS`, optional `WRITE_SECURE_SETTINGS`)**
   - Used strictly when you toggle **Ultra Battery Saver (`ECO`)** or **Lock Screen timeout** to lower display timeout/brightness, pause auto-sync, or adjust supported power-saving settings, and automatically restores your exact previous settings when turned off.
7. **Offline-First Lyrics Extraction & Optional Online Fallback (`READ_MEDIA_AUDIO`, `INTERNET`, `ACCESS_NETWORK_STATE`)**
   - Reads active `MediaMetadata` extras, embedded audio tags (`ID3v2 USLT/SYLT`, `MP4 ©lyr`, `FLAC/Ogg Vorbis`), local `.lrc`/`.srt`/`.vtt`/`.ttml` files, and saves them to the app's `NothingMusicLyrics` folder. Only when lyrics are missing offline and internet is connected does the App query `lrclib.net` anonymously by track title/artist/duration.

---

## 3. Children's Privacy
Because the App operates offline and collects zero personal information from any user, it collects no data from children under 13 (or the applicable age in your jurisdiction).

---

## 4. Deleting Your Data
Uninstalling Nothing Music Player (or clearing app storage in Android Settings) immediately removes 100% of local preferences stored on your device.

---

## 5. Contact
If you have questions about this Privacy Policy, contact:  
**Schusan** — `paudelsujan420@gmail.com`  
GitHub: https://github.com/SchusanP1/nothing-music-player-widget
