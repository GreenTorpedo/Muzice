# Muzice

Search, stream and download music from YouTube — free, no ads.

Muzice is a web app powered by the same engine as NewPipe (NewPipeExtractor).
It runs as a small self-hosted server (Kotlin + Ktor) with a liquid-glass web UI.

## Features

- YouTube-style search with live suggestions (Songs / Videos / Playlists filters)
- Recommended tracks on load
- In-browser playback with seek, volume and a mini player
- Downloads in M4A, MP3 (128/192/320 kbps), OPUS and WAV (MP3/WAV via bundled FFmpeg)
- Playlist importer: download an entire playlist as one ZIP or as separate files
- Listening history (per browser, optional Google sign-in)
- Dark / light mode, neon green on black, liquid glass design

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

- `web/` — Ktor server + static frontend (the website)
- `app/` — experimental Android client (not required for the website)

## Legal

Muzice streams and downloads content from YouTube. Only download content you
have the right to keep. Respect YouTube's Terms of Service and local copyright
law; this project is for personal, educational use.
