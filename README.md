# Nothing Music Player — Nothing Theme Music Player Overlay for Every Android App

A **100% Free, 100% Offline, Ad-Free** Nothing OS–inspired **4×2 dot-matrix music widget**, **lock-screen music player overlay**, and **Samsung Ultra Power Saving–inspired Battery Saver** that works seamlessly with every Android music player.

> **Zero Wi-Fi • Zero Mobile Data • Zero Servers** — All state stays strictly on your phone.

---

## Key Features

- **Universal Overlay for Every Android Music App:** Works out of the box with Spotify, YouTube Music, Apple Music, Poweramp, Echo Music, VLC, and local players via `MediaSessionManager`.
- **4×2 Dot-Matrix Home Screen Widget (`eQuilibrium Dot Player`):**
  - Real-time 20×7 dot-matrix audio FFT equalizer (`Visualizer`).
  - Monochrome dot-matrix halftone backdrop + aesthetic cover card + dot-matrix track/artist typography.
  - Vertical dot-matrix volume bar with `+`, `-`, and 5 direct tap zones.
  - Output device pill (`Phone` / Bluetooth earbuds) + live Bluetooth/phone battery percentage + 1-tap **Ultra ECO** toggle.
  - 5-minute step **Sleep Timer** (`-` / toggle / `+`, up to 2 hours).
- **Pitch-Black AMOLED Lock Screen Player Overlay:**
  - Centered monochrome card over pure `#000000` black background.
  - **6 Lock Screen Clock, Date & Day Themes:** Touch and hold the clock for haptic feedback, then swipe left/right to switch across *Classic Serif*, *Nothing Mono*, *Editorial Light*, *Poster Bold*, *Ice Serif*, and *Minimal Box*.
  - **Local Synced Lyrics (`LocalLyricsFinder`):** Reads embedded `MediaMetadata` lyrics and local `.lrc` / `.txt` files offline.
  - **Strict Horizontal Landscape Mode:** Album art left + synced lyrics right when held horizontally.
- **Tactile Haptics Everywhere (Except Seekbar Scrubbing):** Haptic clicks/ticks across widget and lock-screen buttons, volume changes, track switching, timer wheel, and clock theme switching — with haptics intentionally disabled on the seekbar.
- **Ultra Battery Saver (`UltraEcoController`):**
  - Inspired by **Samsung Ultra Power Saving Mode**.
  - Turns widget and lock-screen cards pure `#000000` black, hides cover art, dims OLED luminance (`0.01f`), shortens lock-screen timeout to `5s`, pauses `unlockGlowAnimator` and portrait accelerometer polling, shuts down audio DSP FFT capture, and toggles hardware grayscale, Extra Dim, Wi-Fi background scan reduction, auto-sync pause, and system battery saver—restoring every saved baseline setting when turned off.

---

## Project Structure

- `app/` — Kotlin Android project (`com.schusan.nothingmusicplayer`, `minSdk 31`, `targetSdk 35`)
- `play-store-listing/` — SEO Store Listing copy & Play Store 512×512 icon / 1024×500 feature graphic
- `legal/` & `docs/` — MIT `LICENSE`, `PRIVACY_POLICY.md`, hosted `docs/privacy-policy.html`, `TERMS_OF_USE.md`, `NOTICE.md`, `DATA_SAFETY_DECLARATION.md`
- `PLAY_STORE_SUBMISSION_STEPS.md` — Exact Google Play Console submission checklist

---

## License & Privacy

- Licensed under the [MIT License](LICENSE).
- Read our [Privacy Policy](PRIVACY_POLICY.md) — **0 network permissions, 0 data collected, 100% offline.**
- Open-source & trademark disclaimers in [NOTICE.md](NOTICE.md).
