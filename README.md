<p align="center">
  <img src="assets/logo.png" alt="Muzice" width="112" />
</p>

<h1 align="center">Muzice</h1>

<p align="center">
  Search, stream, and download music from YouTube — free, ad-free, and open source.
</p>

<p align="center">
  <a href="https://github.com/GreenTorpedo/Muzice/releases/latest"><img src="https://img.shields.io/github/v/release/GreenTorpedo/Muzice?label=Download&color=a3e635&style=flat-square" alt="Latest Release" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Windows-64--bit-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Windows" />
  <img src="https://img.shields.io/badge/Docker-Ready-2496ED?style=flat-square&logo=docker&logoColor=white" alt="Docker Ready" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square" alt="License: GPL-3.0" /></a>
</p>

---

Muzice comes in three forms, all powered by [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor):

- **Android app** — native Jetpack Compose app; everything runs on your phone with no server needed
- **Windows desktop app** — standalone `MuZice.exe` with a bundled Java runtime and native media key support
- **Self-hosted Web app** — the same frosted-glass UI, ready for Docker or Render

## Download & Install

Grab the latest pre-built packages from the [**Releases page**](https://github.com/GreenTorpedo/Muzice/releases/latest) — no developer tools required.

### Android (Android 8.0+)
1. Download **`Muzice-v*.apk`** from the [latest release](https://github.com/GreenTorpedo/Muzice/releases/latest).
2. Open the APK on your phone (if prompted, allow **Install unknown apps** for your browser or file manager).
3. Launch **Muzice** — no sign-in or server setup required.

### Windows (64-bit)
1. Download **`MuZice-windows-*.zip`** from the [latest release](https://github.com/GreenTorpedo/Muzice/releases/latest).
2. Extract the ZIP anywhere and double-click **`MuZice.exe`**.
3. Java is bundled inside the ZIP, so nothing else needs to be installed.

> **Optional for Windows MP3/WAV downloads:** Place `ffmpeg.exe` in `tools/ffmpeg/` and `yt-dlp.exe` in `tools/yt-dlp/` inside the extracted `MuZice` folder (or have them on your `PATH`). Without FFmpeg, downloads still work in the original audio format.

### Self-Hosted Web (Docker / Render)
```bash
docker build -t muzice .
docker run -p 8080:8080 muzice
```
Open `http://localhost:8080`. A `render.yaml` blueprint is also included for one-click deployment on Render.

---

## Features

- **Fast playback** — audio-only stream extraction, background prefetching, pooled HTTP/2 range streaming, and fast-start buffering
- **Search & discovery** — live search suggestions, Songs / Videos / Playlists filters, Quick Picks, Recommendations, and Recently Played
- **Full playback controls** — queue management, Play Next / Add to Queue, shuffle, repeat, lock-screen & notification controls on Android, and Windows media keys
- **Offline downloads with metadata** — M4A and OPUS on Android (saved to `Music/Muzice` and played offline automatically); MP3 (128–320 kbps), M4A, OPUS, and WAV on Windows/Web — tagged with title, artist, and square cover art
- **Playlists** — open from search, paste a YouTube link, or use **Share → Muzice** from the YouTube app; save playlists to your library and download as a single ZIP or separate files
- **Liquid-glass UI** — adaptive artwork-tinted backdrop, floating sliding navigation dock on mobile, and Dark / Light / System themes

---

## Build from Source

Requires **JDK 17+** (JDK 21+ recommended for `jpackage` Windows packaging) and the **Android SDK** (for the Android module).

### Android
Create `local.properties` in the repo root pointing to your Android SDK:
```properties
sdk.dir=C\:\\Path\\To\\Android\\Sdk
```
Then build:
```bash
./gradlew :app:assembleRelease    # app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
```
> Note: The release build is signed with your local debug keystore so you can sideload it right away. Configure a release keystore in `app/build.gradle.kts` before publishing to an app store.

### Windows Desktop App
```bash
./gradlew :web:runDesktop         # run directly from source
./gradlew :web:zipDesktop         # package web/build/dist/MuZice-windows-1.1.0.zip
```
The desktop app binds to `127.0.0.1:47390` (so history and settings persist across launches), opens a single app window, and shuts down automatically after the window closes. Logs are written to `%USERPROFILE%\.muzice\muzice.log`.

### Local Web Server
```bash
./gradlew :web:installDist
web/build/install/web/bin/web     # or web.bat on Windows
```
Open `http://localhost:8080`.

### Environment Variables (Web / Desktop)

| Variable | Description |
| --- | --- |
| `MUZICE_PORT` | Override the default port (`47390` on desktop, `8080` on web) |
| `MUZICE_DESKTOP_OPEN=0` | Start the local server without opening a window |
| `MUZICE_FFMPEG` | Custom path to the `ffmpeg` binary |
| `MUZICE_YTDLP` | Custom path to a `yt-dlp` binary |
| `MUZICE_GOOGLE_CLIENT_ID` | Optional Google OAuth client ID for sign-in |

---

## Project Layout

```text
Muzice/
├── app/                 # Native Android app (Jetpack Compose, Media3/ExoPlayer, WorkManager)
├── web/                 # Ktor web server, static frontend, and Windows desktop launcher
├── assets/              # Brand logos
├── .github/workflows/   # Automated Android + Windows release builds
├── Dockerfile           # Container image for self-hosting
└── render.yaml          # Render deployment blueprint
```

## License & Legal

Muzice is licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE) for details.

Only download content you have the right to keep, and respect YouTube's Terms of Service and local copyright law. This project is provided for personal and educational use.
