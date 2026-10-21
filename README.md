# Tunewell

Offline music player for Android (8.0+). Kotlin, Jetpack Compose, Material 3 / Material You, Media3 ExoPlayer.

## Design research (Oct 2026)

| Project | What we took from it |
|---|---|
| [Auxio](https://github.com/OxygenCobalt/Auxio) | MediaStore library, gapless playback, playback state persistence, "simple and rational" UI |
| [Gramophone](https://github.com/AkaneTan/Gramophone) | Media3 + Material 3 with Monet dynamic color, min song length filter, system codecs only (small APK) |
| [PixelPlayer](https://github.com/PixelPlayerHQ/PixelPlayer) | Compose + MVVM/StateFlow, colours pulled from album art |
| [Rhythm](https://github.com/cromaguy/Rhythm) | Material 3 Expressive: shape-morphing play button, big rounded art |
| [Retro Music](https://github.com/RetroMusicPlayer/RetroMusicPlayer) | Now-playing layout, sleep timer, queue editing |
| [Media3 background playback guide](https://developer.android.com/media/media3/session/background-playback) | Service + session setup |

## Background playback (screen off)

`PlaybackService` is a Media3 `MediaSessionService`:

- runs as a `mediaPlayback` foreground service with a media notification + lock-screen controls;
- `WAKE_MODE_LOCAL` holds a partial wake lock while playing so the CPU keeps decoding in Doze;
- handles audio focus (calls, other apps) and pauses when headphones are unplugged;
- saves queue/position/shuffle/repeat and restores them on start; `MediaButtonReceiver` +
  `onPlaybackResumption` let a Bluetooth play button resume after the service died;
- a sleep timer runs inside the service, so it fires with the app closed.

Verified on an API 34 emulator: screen off + battery unplugged + `dumpsys deviceidle force-idle`
→ playback kept advancing, service foreground (`types=2`), `ExoPlayer:WakeLockManager` held.

Some OEM skins (OPPO/Realme/Xiaomi/Vivo) still kill background apps; the Songs tab shows a
one-time card to whitelist Tunewell from battery optimisation.

## Features

Songs / Albums / Artists tabs, search, sort (A–Z, recent, artist), album and artist pages,
shuffle/play all, play next / add to queue, swipeable floating mini player, full-screen player
tinted from the album art, queue sheet (jump, remove, move up), repeat/shuffle, sleep timer.

## Build

```
JAVA_HOME=/d/tools/jdk17 ./gradlew :app:assembleDebug
```
