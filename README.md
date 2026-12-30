# Tunewell

Offline music & audio player for Android (8.0+). Kotlin, Jetpack Compose, Material 3 / Material You,
Media3 ExoPlayer + FFmpeg + LibVLC.

## Formats

| Engine | Formats |
|---|---|
| Phone decoders (Media3) | MP3, AAC/M4A, OGG Vorbis, Opus, FLAC, WAV, AMR, 3GP, WebM/MKA |
| FFmpeg (`org.jellyfin.media3:media3-ffmpeg-decoder`) | ALAC, AC-3/E-AC-3, DTS, TrueHD, A-law/μ-law PCM, and any codec the phone lacks |
| LibVLC (`org.videolan.android:libvlc-all`) | WMA, APE, WavPack, DSD (DSF/DFF), AIFF, TTA, Musepack, RealAudio, Speex, CAF |

LibVLC files are played through `VlcBridge`: ExoPlayer plays a silent stand-in of the same
length so the queue, notification, lock screen, audio focus and seek bar keep working, while
VLC plays the real audio in sync (VLC's clock leads). The length is corrected once VLC opens
the file, because MediaStore reports 0 ms for these formats.

## Background playback (screen off)

`PlaybackService` is a Media3 `MediaLibraryService`: `mediaPlayback` foreground service, partial
wake lock while playing, audio focus, pause on unplug. Queue/position/shuffle/repeat are saved;
`MediaButtonReceiver` + `onPlaybackResumption` resume from a headset or the widget after the
service died. Verified on an API 34 emulator with the screen off, battery unplugged and
`dumpsys deviceidle force-idle`.

## Features

- **Library:** Home (shuffle-all, quick tiles, carousels), Songs/Albums/Artists/Folders/Voice tabs, search,
  sort, album/artist/folder pages, auto-refresh when files change, hide folders, minimum length filter
- **Voice & long audio:** voice notes, call/voice recordings, podcasts, audiobooks; speed & pitch,
  skip silence, ±10 s buttons, resume position in long files
- **Playlists:** create/rename/delete/reorder, add from anywhere, M3U import/export; smart lists
  (Favourites, Most played, Recently played, Recently added)
- **Sound:** built-in equalizer with presets, bass boost, virtualizer, system-EQ hand-off,
  ReplayGain volume levelling with pre-amp
- **Lyrics:** embedded (ID3 USLT, Vorbis LYRICS), `.lrc` next to the file, optional lrclib.net lookup;
  synced view with highlight, auto-scroll and tap-to-seek
- **Robustness:** unplayable files are skipped with a message; resume when headphones reconnect;
  "Open with Tunewell" / share target for any audio file
- **Everywhere:** media notification, lock screen, 4x1 home-screen widget, Android Auto browsing
- **Edit song info** (stored in Tunewell, file untouched), song details, share
- **Backup & restore** of playlists, favourites, edits and settings
- **Customise the UI:** presets (Expressive, Classic, Minimal, Vinyl) plus theme (system/light/dark/AMOLED),
  Material You or accent colour, Now Playing style (gradient/blur/vinyl), artwork corners,
  album grid/list and columns, floating/docked mini player, start tab, text size, play-button morph

## Discover (free, legal downloads)

Jamendo (via the Openverse API), Internet Archive and Wikimedia Commons: Creative Commons / public-domain music
only, no account or API key. Source picker (or all at once), search, 24 genre/mood chips, stream before
downloading, Internet Archive albums expand into tracks. Downloads use Tunewell's own engine
(WorkManager + byte-range segments: up to 3 connections per file where the host allows it, 1 for
Wikimedia, 3 files at a time, automatic resume) and land in `Music/Tunewell/<source>/`, a shared folder that stays after uninstall; each download keeps its licence and source link.

The "Old Hindi 78 rpm" chip asks the Internet Archive only for items whose own `year` or `date`
metadata is 1965 or earlier (`INDIA_PD_LAST_YEAR` in `online/Sources.kt`; Indian copyright in a
sound recording runs 60 years from the year after publication). Each result is labelled from its
own metadata — "Public domain in India (recorded 1948)", or the licence URL the Archive states, or
"Licence not stated" — never from the category alone.

## What touches the internet

Tunewell is an offline player. It opens a network connection only in these cases, every one of
them started by the listener; nothing is sent in the background, there is no account, no
analytics and no advertising. Requests carry the User-Agent `Tunewell/<version>` and the search
text or song title needed for the request, nothing else.

1. **Discover → Jamendo (via the Openverse API, `api.openverse.org`)** — the search text you
   type or the genre chip you tap; audio files then stream or download from the URL Openverse
   returns (Jamendo's servers).
2. **Discover → Internet Archive (`archive.org`)** — the same search text; album listings,
   cover images, streaming and downloads come from `archive.org`.
3. **Discover → Wikimedia Commons (`commons.wikimedia.org`, files from `upload.wikimedia.org`)** —
   the same search text; streaming and downloads come from Wikimedia's servers.
4. **Settings → "Find missing artist names" (MusicBrainz, `musicbrainz.org`)** — only when you tap
   it; sends the titles of songs that have no artist tag (at most one request per second) and
   stores the answer in Tunewell only (your files are not changed).
5. **Lyrics → "Search online (lrclib.net)" / Settings → "Find lyrics online" (`lrclib.net`)** —
   off by default; when you turn it on, a song without lyrics of its own is looked up by title,
   artist, album and length, and the answer is cached on the phone.

The "Listen elsewhere" chips on the Discover screen only hand a search link to your browser or
the other music app; Tunewell itself does not contact those sites.

Everything else — playback, the library, playlists, equalizer, the widget, Android Auto, backup
and restore — works with the internet switched off.

## Design research (Oct 2026)

Auxio, Gramophone, PixelPlayer, Rhythm, Retro Music; Media3 background-playback and
supported-formats guides.

## Build

```
JAVA_HOME=/d/tools/jdk17 ./gradlew :app:assembleDebug     # x86_64 + arm64 only
JAVA_HOME=/d/tools/jdk17 ./gradlew :app:assembleRelease   # one APK per CPU (arm64, armv7, x86_64)
```

Licences: Jellyfin's FFmpeg decoder is GPL-3.0, so a distributed Tunewell build is GPL-3.0. LibVLC is LGPL-2.1.

The release key is `keystore/tunewell-release.jks` with its passwords in `keystore.properties`
(storeFile, storePassword, keyAlias, keyPassword; both git-ignored, kept only on the owner's PC;
back them up off the PC). Without them a release build is signed with the debug key.
**This version is signed with a new key: uninstall the previous version before installing (your data is not kept).**

## Licence

Meera Ventures' own code is under the MIT License (see LICENSE). Libraries it uses keep their own licences.
