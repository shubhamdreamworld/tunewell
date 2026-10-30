# Changelog

All notable changes to Tunewell. Dates are DD/MM/YYYY.

## 0.4.2 (versionCode 7) — 30/10/2026

**This version is signed with a new key: uninstall the previous version before installing (your data is not kept).** Earlier builds were signed with a
debug key; from 0.4.2 releases carry Tunewell's own release key.

### Fixed
- **"Old Hindi 78 rpm" no longer calls everything public domain.** The Internet Archive query
  now requires the item's own `year` (≤ 1965) or `date` (≤ 1965-12-31) metadata
  (`Ia.yearFilter`, constant `INDIA_PD_LAST_YEAR`), and the licence shown under each result is
  derived from that item: "Public domain in India (recorded 1948)" when the year proves it,
  otherwise the licence URL the Archive states, otherwise "Licence not stated". The constant
  label "Public domain in India (pre-1965)" is gone. The Discover legal note explains this.
- **TalkBack:** the play badge on Home song cards, the "selected" tick on accent colours and in the
  source picker, the Clear button in the Discover search box and the download-status icon
  (Downloaded / Downloading / Download failed) now have labels. Icons that sit next to their own
  text (menu items, chips, the legal note) stay decorative on purpose.

### Added
- `CHANGELOG.md`, `WORKLOG.md`, and a README section "What touches the internet" (for the
  website's privacy text).
- 44 JUnit tests (`:app:testDebugUnitTest`): Internet Archive / Jamendo / Wikimedia URL building
  (including the new date filter), year parsing and licence labelling, licence-name mapping,
  the segmented downloader's split/resume arithmetic, and `Names` cleaning, splitting, keys and
  sorting (Hindi included).

- Lint is clean (0 errors; was 18): media3's `UnstableApi` opt-ins use `androidx.annotation.OptIn`
  (`LyricsRepo`, the widget's `MediaButtonReceiver` intent), `onGetItem` returns
  `SessionError.ERROR_BAD_VALUE` instead of the deprecated `SessionResult` code, a stray
  byte-order mark inside `MainViewModel.kt` is now the `'﻿'` escape, and the manifest
  records that `MEDIA_PLAY_FROM_SEARCH` (Assistant "play X on Tunewell") is not handled yet.

### Changed
- The pure parts of `InternetArchiveSource` moved to `Ia` (query, URL, `yearOf`, `licenseLabel`);
  `SegmentedHttp` gained `planSegments`, `resumeOffsets`, `rangeHeader`, `totalFromContentRange`
  (same behaviour, now testable); `JamendoSource.searchUrl` / `WikimediaSource.searchUrl`.
- Discover and Home strings that were hard-coded in Kotlin moved to `res/values/strings.xml`
  (search hints, source picker, legal note, content descriptions). No new language.
- `versionCode` 7, `versionName` 0.4.2.
- Release builds are signed with `keystore/tunewell-release.jks` when `keystore.properties`
  is present (git-ignored), falling back to the debug key when it is not.

## 0.4.1 (versionCode 6) — 2026-10

Artists split per singer, natural sorting, real Home counts.

## 0.4.0

Precise search, fast resumable downloads (segmented HTTP), stream cache, share, refresh.

## 0.3.1

Revert Liquid Glass, find missing artists (MusicBrainz), legal Bollywood options.

## 0.3.0

Discover free legal music (Jamendo via Openverse, Internet Archive, Wikimedia Commons), Liquid
Glass, new icon, art fix.

## 0.2.0

Every format (Media3 + FFmpeg + LibVLC), voice notes, playlists, EQ, lyrics, widget, Android Auto,
customisable UI.
