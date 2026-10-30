# Tunewell — work log (handoff notes)

Last updated: 30/10/2026 (0.4.2). Written so another agent or Claude account can continue.
Read this, then `README.md` and `CHANGELOG.md`.

## What Tunewell is

Offline music player for Android 8+ (Kotlin, Compose, Material 3, Media3 + FFmpeg + LibVLC), with
a "Discover" tab for free, legal downloads from Jamendo (Openverse API), the Internet Archive and
Wikimedia Commons. Package `app.tunewell`. Repo: `E:\meeraventures\apps\tunewell` (origin
`shubhamdreamworld/tunewell`, pushes only on the owner's word).

## Ground rules

- Commit locally; never push or deploy without the owner. Commit author `Shubham
  <support@biofieldpower.com>`, messages end with the Claude co-author line.
- Release keystore: `keystore/tunewell-release.jks` + `keystore.properties`, both git-ignored
  (see "Signing" below). Never commit a keystore.
- Only legal sources: Creative Commons / public domain / Live Music Archive. Never add a site that
  hosts copyrighted film or pop songs. Public domain must be proven by the item's own metadata,
  not by the category (0.4.2).
- Distributed builds are GPL-3.0 (Jellyfin FFmpeg decoder); LibVLC is LGPL-2.1.

## Build and test

```
export JAVA_HOME="C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot"    # Git Bash
./gradlew --no-daemon --max-workers=2 :app:testDebugUnitTest            # 44 JUnit tests
./gradlew --no-daemon --max-workers=2 :app:lintDebug                    # 0 errors expected
./gradlew --no-daemon --max-workers=2 :app:assembleDebug                # x86_64 + arm64 debug APK
./gradlew --no-daemon --max-workers=2 :app:assembleRelease              # per-ABI APKs, debug-signed
```

`local.properties` (`sdk.dir=E:/Android/Sdk`) is git-ignored; create it on a fresh clone.
Gradle 8.14.3, AGP 8.13.0, Kotlin 2.2.20, compileSdk 36, minSdk 26.

Unit tests live in `app/src/test/java/app/tunewell/`: `NamesTest`, `online/SourcesTest`,
`online/SegmentedHttpTest`. They need no network and no Android: the testable parts of the
sources are plain functions (`Ia.searchQuery/searchUrl/yearOf/licenseLabel`,
`JamendoSource.searchUrl`, `WikimediaSource.searchUrl`, `licenseName`, `licenseFromUrl`,
`prettyIa`, `SegmentedHttp.planSegments/resumeOffsets/rangeHeader/totalFromContentRange`).
`org.json` is Android's stub in unit tests, so keep JSON parsing out of the functions under test.

## Signing

`app/build.gradle.kts` reads the git-ignored `keystore.properties` (storeFile, storePassword,
keyAlias, keyPassword) and creates `signingConfigs.release` from it, the way Patra does; release
builds fall back to the debug key only when the file is absent. The key is
`keystore/tunewell-release.jks` (alias `Tunewell`, RSA 4096, created 30/10/2026 for 0.4.2; the
same key must sign every later update, Android refuses an update signed with a different key).
Never commit the keystore or the properties file; never print the password.

## Done in 0.4.2 (30/10/2026)

- Legal fix for "Old Hindi 78 rpm" (date filter + per-item licence label). Internet Archive
  `advancedsearch.php` is Lucene/Solr syntax: `year` is a string field (lexical range is fine
  for 4-digit years), `date` is a date field (`date:[1800-01-01 TO 1965-12-31]`). Both are
  requested back with `fl[]=year&fl[]=date` and parsed by `Ia.yearOf` (first 4-digit year found,
  1600–2099). `INDIA_PD_LAST_YEAR = 1965` must be moved to 1966 in 2027, and so on.
- TalkBack labels on meaningful icons; strings moved to `strings.xml`.
- 44 unit tests; CHANGELOG; README "What touches the internet" (five items: Openverse/Jamendo,
  archive.org, Wikimedia, MusicBrainz on tap, lrclib.net opt-in).

## Not done / to check on a phone

- `MEDIA_PLAY_FROM_SEARCH` is not handled: Google Assistant's "play Kishore Kumar on Tunewell"
  would open the app without searching. Lint's `MissingIntentFilterForMediaSearch` is suppressed
  on `<application>` in the manifest until an intent-filter + a handler in `MainActivity`
  (query → library search → play) exist. Remove the `tools:ignore` when that lands.

- The new Archive query was checked for syntax, not against the live API (no network calls from
  the build). First thing to verify on a phone: open Discover → "Old Hindi 78 rpm"; results must
  appear, each with "Public domain in India (recorded 19xx)" and no "pre-1965" text. If the list
  is empty, the `date` clause is the likely culprit (try `year` alone in `Ia.yearFilter`).
- TalkBack pass on Home and Discover after the label changes.
- No Play listing yet (release key exists since 0.4.2, see Signing).
- Lyrics lookup (lrclib.net) is opt-in; the README privacy section lists it — keep the website's
  privacy text in step with that list whenever a source is added.
