# Play Store Submission Guide & Folder Inventory

Everything required to publish **Nothing Music Player** (`com.schusan.nothingmusicplayer`) to Google Play Store is prepared inside `D:\Nothing Music Player Widget\`.

---

## Complete Folder Contents

| Item | Purpose |
| :--- | :--- |
| `release/NothingMusicPlayer-v1.0.0-release.aab` | **Upload this signed Android App Bundle (`.aab`)** to Google Play Console |
| `release/NothingMusicPlayer-v1.0.0-release.apk` | Signed standalone Release APK for direct sideloading/testing |
| `release/mapping.txt` | R8/ProGuard deobfuscation mapping file (upload to Play Console for crash stack traces) |
| `keystore/nothing-music-upload.jks` | **PRIVATE** Play Store upload signing key (DO NOT share or upload to GitHub!) |
| `keystore/KEYSTORE_CREDENTIALS_BACKUP.txt` | **PRIVATE** backup of keystore alias & passwords — keep offline/safe |
| `keystore.properties` | **PRIVATE** Gradle signing configuration pointing to your keystore |
| `LICENSE` | MIT Open-Source License (100% free software) |
| `PRIVACY_POLICY.md` | Full offline Privacy Policy |
| `docs/privacy-policy.html` | HTML Privacy Policy ready for free GitHub Pages hosting |
| `legal/TERMS_OF_USE.md` | Terms of Use |
| `legal/DATA_SAFETY_DECLARATION.md` | Exact answers for Play Console Data Safety & Permissions forms |
| `NOTICE.md` | Apache-2.0 library notices + independent trademark disclaimer |
| `play-store-listing/STORE_LISTING_SEO.md` | SEO-optimized Title, Short Description, Full Description & Keywords |
| `play-store-listing/assets/ic_playstore_512.png` | 512×512 Play Store App Icon |
| `play-store-listing/assets/feature_graphic_1024x500.png` | 1024×500 Play Store Feature Graphic |
| `app/` | Full offline Play Store Android Studio / Gradle source code |

---

## Step-by-Step Play Store Publishing Checklist

1. **Back Up Your Keystore (`CRITICAL`)**
   - Copy `keystore/nothing-music-upload.jks` and `keystore/KEYSTORE_CREDENTIALS_BACKUP.txt` to a safe USB drive or password manager. If you lose this key, Google Play will not let you publish future updates without a key-reset request.

2. **Turn On GitHub Pages for Your Privacy Policy URL (Takes 30 seconds)**
   - Open your GitHub repository: `https://github.com/SchusanP1/nothing-music-player-widget/settings/pages`
   - Under **Build and deployment -> Source**, select **Deploy from a branch**.
   - Select Branch: **`main`**, Folder: **`/docs`**, and click **Save**.
   - Your live Privacy Policy URL will be:
     `https://schusanp1.github.io/nothing-music-player-widget/privacy-policy.html`

3. **Create the App in Google Play Console**
   - Go to **Google Play Console** (`https://play.google.com/console`) -> **Create app**.
   - App name: `Nothing Music Player`
   - Default language: English (United States)
   - App or game: **App**
   - Free or paid: **Free**

4. **Complete App Content Declarations**
   - **Privacy Policy:** Paste `https://schusanp1.github.io/nothing-music-player-widget/privacy-policy.html`.
   - **Ads:** Select **No, my app does not contain ads**.
   - **Data Safety:** Select **No** ("Does your app collect or share any user data? -> No") as detailed in `legal/DATA_SAFETY_DECLARATION.md`.
   - **App Access / Permissions Declaration:** Copy the explanations from `legal/DATA_SAFETY_DECLARATION.md` for `RECORD_AUDIO` (Visualizer FFT only), `SYSTEM_ALERT_WINDOW` (optional lock-screen overlay), and Notification Listener Access.
   - **Content Rating & Target Audience:** Complete IARC questionnaire (All clean / Teen+ / General; zero violence/ads/IAP).

5. **Set Up Store Listing (SEO & Graphics)**
   - Copy Title, Short Description, and Full Description from `play-store-listing/STORE_LISTING_SEO.md`.
   - Upload `play-store-listing/assets/ic_playstore_512.png` (App Icon).
   - Upload `play-store-listing/assets/feature_graphic_1024x500.png` (Feature Graphic).
   - Take 2–8 screenshots on your phone (Home Screen 4×2 Widget + Lock Screen Player + Clock Themes + Ultra ECO mode) and upload them.

6. **Upload the Release Bundle (`.aab`) & Submit**
   - Go to **Testing -> Closed testing** (required for new personal Play Console accounts, or **Production** for established accounts) -> **Create new release**.
   - Enroll in **Play App Signing** (recommended default).
   - Upload `release/NothingMusicPlayer-v1.0.0-release.aab`.
   - Optionally upload `release/mapping.txt` under ReTrace/deobfuscation files.
   - Save, review release, and submit for Google Play review!
