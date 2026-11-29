# Muzice

Search, stream and download music from YouTube — free, no ads.

Muzice comes in three forms, all powered by the same engine as NewPipe (NewPipeExtractor):

- **Windows app** — `MuZice.exe`, a local server plus a chromeless app window
- **Android app** — native Compose app, everything runs on the phone (no server)
- **Web server** — the same UI, self-hosted (Docker / Render)

## Features

- Search with live suggestions (Songs / Videos / Playlists), recommended tracks, recently played
- Playback queue: next/previous, shuffle, repeat, "play next" / "add to queue"
- Windows media keys and the Windows media overlay; Android notification + lock-screen controls
- Downloads: MP3 (128–320 kbps), M4A, OPUS, WAV on Windows/web; M4A and OPUS on Android.
  Files are tagged with title, artist and square cover art
- Playlists: open from search or a pasted link, save to your library, download as one ZIP
  (streamed straight to disk) or as separate files
- Android: "Share → Muzice" from the YouTube apps, downloads to Music/Muzice that play offline
- Dark / light theme

All stream and download traffic is fetched in bounded 4 MB range requests: YouTube throttles a
single open-ended request to ~30 KB/s, which is what made long tracks and playlist ZIPs crawl.

## Windows app

```
gradlew.bat :web:runDesktop          # run from source
gradlew.bat :web:zipDesktop          # build web/build/dist/MuZice-windows-1.1.0.zip
```

The zip contains a `MuZice` folder (`MuZice.exe`, a bundled Java runtime, FFmpeg). Unzip it
anywhere and run `MuZice.exe` — no Java needed. The app listens on `127.0.0.1:47390` (a fixed
port so history and settings survive restarts), opens one window per launch, and quits a few
seconds after its last window is closed. Logs go to `%USERPROFILE%\.muzice\muzice.log`.

Environment switches:

| Variable | Effect |
| --- | --- |
| `MUZICE_PORT` | Use a different port than 47390 |
| `MUZICE_DESKTOP_OPEN=0` | Start the server without opening a window |
| `MUZICE_FFMPEG` | Path to the FFmpeg binary |
| `MUZICE_YTDLP` | Path to a `yt-dlp` binary |

The app exits when you close its window. If it is force-killed, no state is left
behind: resolved stream URLs live in memory only.

## Download engine: yt-dlp (recommended)

Muzice ships with two interchangeable download engines:

1. **yt-dlp** — used automatically when a binary is found. yt-dlp is patched for
   YouTube's anti-bot changes far more often than the bundled extractor, so this
   is the engine that keeps working. Put `yt-dlp.exe` in `tools/yt-dlp/`, install
   it on your `PATH`, or set `MUZICE_YTDLP`.
2. **Built-in extractor** (NewPipeExtractor) — the fallback when yt-dlp is absent.

Search, suggestions and playlists always use the built-in extractor; only stream
resolution and file downloads prefer yt-dlp. The active engine is shown in the
download dialog.

FFmpeg (`tools/ffmpeg/ffmpeg.exe`) is required for MP3/WAV and for converting the
stream to M4A; without it, downloads fall back to the source audio format.

## Run locally

Requires JDK 17+ (built with 24).

```
gradlew.bat :web:installDist
web\build\install\web\bin\web.bat
```

Open http://localhost:8080

Optional: place `ffmpeg.exe` in `tools/ffmpeg/` (or install ffmpeg) to enable MP3/WAV.
Optional: set `muziceGoogleClientId=...` in `local.properties` (or env `MUZICE_GOOGLE_CLIENT_ID`) to enable Google sign-in.

## Deploy (Docker)

```
docker build -t muzice .
docker run -p 8080:8080 -e MUZICE_GOOGLE_CLIENT_ID=your-client-id muzice
```

A `render.yaml` blueprint is included for one-click deploys on Render.

## Project layout

- `web/` — Ktor server, static frontend and the Windows launcher (`Desktop.kt`)
- `app/` — Android app

## Android app

```
gradlew.bat :app:assembleRelease     # app/build/outputs/apk/release/app-release.apk
```

The release APK is signed with your local debug key so it installs directly; use a real
keystore before distributing it. Set `sdk.dir` in `local.properties` to your Android SDK.

## Legal

Muzice streams and downloads content from YouTube. Only download content you
have the right to keep. Respect YouTube's Terms of Service and local copyright
law; this project is for personal, educational use.
