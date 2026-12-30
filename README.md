# SD MUSIC — Standalone Kotlin Android App

Keywords: SD MUSIC, Android Music Player, Kotlin Music App, Jetpack Compose Music Player, Open Source Android App, Offline Music Player Android, Music Streaming App Kotlin, Android Audio Player, Github Music Project, Material Design Music App, Android MP3 Player, Custom Music Controller Android, ExoPlayer Android Kotlin, Material 3 Music Player, Android Sound Player, Lyrics Support Android App, Lightweight Music Player Android, Free Music Player Android, Playlist Manager Android, Android Media Player.

**SD MUSIC** is a standalone native Android music player written in **Kotlin** and **Jetpack Compose**, isolating and porting the full music discovery, streaming, lyrics, metadata, and playback engine into an independent Android project (`com.sdmusic.app`).

## Features
- **100% Standalone On-Device Music Engine (`MusicApiClient.kt`)**: ![home screen](Screenshot_2026-12-21-00-10-19-574_com.sdmusic.app.jpg)
  - YouTube Music & YouTube search with category filters (`All`, `Songs`, `Videos`, `Albums`, `Artists`, `Playlists`, `Channels`) and live autocomplete suggestions.
  - Curated Home discovery across 9 moods (`All`, `Podcasts`, `Feel good`, `Work out`, `Relax`, `Focus`, `Party`, `Commute`, `Romance`), 13 languages, 40-page pagination, spotlight banner, featured artists, and home shelves (`Speed dial`, `Listen together`, `Covers & remixes`, `From the community`).
  - Pull-to-refresh on Home and Playlists prepends newly fetched unique tracks to the top without losing loaded items.
  - Full-track audio stream extraction (Tier 1 YouTube Innertube multi-client direct audio + Tier 2 JioSaavn full-track fallback).
  - Synced LRC lyrics via LRCLIB with YouTube Music plain lyrics fallback and tap-to-seek lines.
  - Hydrated Track & Artist metadata cards and Song -> Artist -> Album chain discovery.
- **Background Audio Playback (`Media3 / ExoPlayer`)**: to ![music player](Screenshot_2026-12-21-00-10-08-841_com.sdmusic.app.jpg)
  - `SdMusicPlaybackService` foreground `MediaSessionService` with lock-screen & notification media controls, audio focus handling, headphone disconnect pause, and wake lock.
  - Smart queue management (Play Now, Play Next, Add to Queue, Shuffle, Repeat Off/All/One), neighbor track prefetching, live audio quality switching (`64`–`320 kbps`) preserving playback position, and automatic stream fallback on playback errors.
- **User Authentication (`SupabaseAuthClient.kt` & `LoginScreen.kt`)**:![settings](Screenshot_2026-12-21-00-10-03-668_com.sdmusic.app.jpg)
  - Full Email/Password Sign In, Sign Up, Forgot Password reset email, and Sign Out backed by Supabase Auth REST API.
  - Google OAuth browser flow returning directly to `MainActivity` via the `sdmusic://auth/callback` deep link configured in `AndroidManifest.xml`.
  - Automatic session persistence and token refresh via Jetpack DataStore.
- **Custom SD MUSIC App Logo & Preferences**:![listen together](Screenshot_2026-12-21-00-10-39-544_com.sdmusic.app.jpg)
  - Custom generated SD MUSIC launcher icon across `mdpi`–`xxxhdpi` + adaptive icon XMLs + in-app branding (`drawable-nodpi/sd_music_logo.png`).
  - Persistent DataStore settings for Music Source, multi-select Languages (with Reset All), Preferred Audio Quality, and Light/Dark/System theme.

## Opening & Building Locally ![library](Screenshot_2026-12-21-00-16-38-302_com.sdmusic.app.jpg)
1. Open the repository root directory in **Android Studio Ladybug (2024.2+)** or newer with **JDK 17** and **Android SDK 35** installed.
2. Let Android Studio sync Gradle (pinned to **Gradle 8.11.1** in `gradle/wrapper/gradle-wrapper.properties` with dependencies declared in `gradle/libs.versions.toml`).
3. Optional: override `SD_MUSIC_SUPABASE_URL` / `SD_MUSIC_SUPABASE_PUBLISHABLE_KEY` via Gradle properties or environment variables (defaults are pre-wired in `app/build.gradle.kts`). Add `sdmusic://auth/callback` to your Supabase project's Redirect URLs for Google OAuth sign-in.![mixes](Screenshot_2026-12-21-00-09-51-328_com.sdmusic.app.jpg
4. )
5. Click **Run** on an Android device or emulator (API 26+), or build from CLI via `./scripts/build-android.sh debug`.

## GitHub Actions CI/CD & Deployment
The GitHub Actions workflow `.github/workflows/main.yml` builds the Debug APK (`gradle assembleDebug`), uploads `app/build/outputs/apk/debug/app-debug.apk`, and publishes the release artifact.

### GitHub Repository Secrets (for Signed Releases & Deployment)
Generate a release keystore locally with `./scripts/generate-keystore.sh`, then add these secrets in **GitHub → Settings → Secrets and variables → Actions**:
- `ANDROID_KEYSTORE_BASE64`: Base64-encoded `.jks` keystore file
- `ANDROID_KEYSTORE_PASSWORD`: Keystore password
- `ANDROID_KEY_ALIAS`: Key alias (e.g., `sdmusic`)
- `ANDROID_KEY_PASSWORD`: Key password
- `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` *(optional)*: Google Play Console service account JSON for automated Play Store deployment
- `SD_MUSIC_SUPABASE_URL` / `SD_MUSIC_SUPABASE_PUBLISHABLE_KEY` *(optional)*: Override bundled public Supabase Auth config


