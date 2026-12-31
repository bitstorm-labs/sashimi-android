# Sashimi for Android

<p align="center">
  <img src="sashimi-logo.png" alt="Sashimi Logo" width="160">
</p>

<p align="center">
  <strong>A native Jellyfin client for Android phones, tablets and TVs</strong>
</p>

<p align="center">
  <a href="#features">Features</a> •
  <a href="#get-more-out-of-sashimi">Add-ons</a> •
  <a href="#requirements">Requirements</a> •
  <a href="#installation">Installation</a> •
  <a href="#development">Development</a> •
  <a href="#contributing">Contributing</a>
</p>

---

Sashimi is a Kotlin and Jetpack Compose (Material 3) client for
[Jellyfin](https://jellyfin.org/) media servers. One APK runs on phones,
tablets, and Android TV or Google TV. There is no Sashimi account, no telemetry
and no advertising. The app talks to your Jellyfin server, and to other services
only for the few features that need them, such as Requests, Plex sign-in and
artwork that comes from elsewhere.

It is the Android member of the Sashimi family. Sibling clients for
[Apple TV / iPhone / iPad / Mac](https://github.com/bitstorm-labs/sashimi-apple)
and [Roku](https://github.com/bitstorm-labs/sashimi-roku) live in their own
repositories.

**Android TV is new and early.** It has screens of its own for a remote. It has
been tested on emulators, not yet on a real TV.

## Screenshots

No screenshots yet.

## Features

### Browsing

- **Home.** **Continue Watching** plus a **Recently Added** row per library.
  Reorder or hide rows in *Settings → Home & Side Menu*. Continue Watching cards
  show remaining time, progress and S#:E#; Recently Added rows show one card per
  series, "X new", watched and quality badges, and a See All page. On phones and
  tablets, **Shuffle** picks a random title from the library you choose.
- **Libraries.** Four views (Poster, Thumbnails, Info List and List) and three
  picture sizes, grouping by decade, genre, parental rating or studio, and up to
  ten ways to sort. Each library keeps its own choice of these. Also filters
  (All, Unwatched, Watched, Favorites), shuffle and, on phones and tablets, a
  search inside the library.
- **Search** across every server you have saved. A title on another server says
  which one, and opens there. Your last ten searches are kept, with a Clear
  button.
- **Quality and rating badges** on artwork.

### Channels and the guide

- **SashimiTV.** With the [Channels plugin](#get-more-out-of-sashimi), the
  server runs TV channels made from your own library. Home shows what is on and
  what comes next. Open a channel and you join the program where it is. Nothing
  you watch there is marked as watched.
- **The guide.** What is on every channel now and in the days after, with
  reminders for what is coming up.
- **For admins:** Manage Channels and Add to Channel, on phones, tablets and TV.
  These need version 0.11 or later of the plugin.

### Lists, Watchlist and Requests

- **Lists.** Make lists, share them with the people on your server, and
  subscribe to theirs.
- **Watchlist.** One private Watchlist per person. It can hold titles the server
  doesn't have yet, show only the ones it has, and stay in step with your Plex
  watchlist. Needs the [Sashimi Lists plugin](#get-more-out-of-sashimi).
- **Requests.** Connect a Seerr or Overseerr server to discover titles, request
  them, ask for missing seasons and follow what is on its way. Admins approve and
  decline from the app.
- **Wrapped.** Your year in review as a full-screen story, which phones and
  tablets can share as a picture. Needs the
  [Sashimi Lists plugin](#get-more-out-of-sashimi).

### Detail screens

- **Play**, **Resume** (with **Start Over**) and **Shuffle** for series, plus a
  **Trailer** button. One adaptive screen: stacked on phones, two columns on
  tablets.
- **Trailer button and hero trailer.** Appears when the title has a local
  trailer on the server, for example one downloaded by
  [Trailarr](https://github.com/nandyalu/trailarr). The trailer plays behind
  the detail page. *Settings → Play trailers on detail screens* turns
  that on or off; it starts off on phones, and it never plays on mobile data.
- **Theme songs.** A show's theme music plays while you browse its page. *Settings
  → Play theme songs* turns it on or off; it starts off on phones. It stays quiet when other audio is
  playing.
- **Seasons and episodes.** Season tabs and an episode list, with next-up
  logic for series, cast, ratings and media badges.
- **Mark Watched**, Favorite and Add to List.
- **Chromecast.** The Cast button in the player, on phones and tablets, plays
  the title on a TV, with the controls in the app and in a notification. The
  phone passes the video on, so the TV never learns the server's address or
  your sign-in, and the phone has to stay on the same Wi-Fi. The server converts
  the video for it, up to 1080p. Needs Google Play services.
- **Downloads** of a title or a whole season, on phones and tablets. See
  [Offline](#offline).
- **For admins,** on phones and tablets: Edit Metadata and Edit Artwork.

### Playback

- **Direct play first.** PlaybackInfo negotiation goes direct play → direct
  stream → HLS transcode, with an Android DeviceProfile. 4K Dolby Vision /
  HDR10 HEVC is remuxed instead of re-encoded where the device allows.
- **Adaptive Auto quality.** Auto starts from the link you are on (Ethernet,
  Wi-Fi or metered mobile data) and steps up when throughput allows. It never
  steps up on a metered connection. A **quality menu** re-negotiates from your
  current position, and an OSD chip shows the streams in force.
  A short line says what picture and sound are really playing, such as
  "4K · Dolby Vision · Atmos".
- **Audio and subtitle tracks.** What you pick is remembered for the next
  episode.
- **Preview pictures** while you scrub, when the server has them.
- **Skip Intro / Skip Credits** pill with auto-skip (needs
  [Intro Skipper](https://github.com/intro-skipper/intro-skipper)).
- **Up Next.** A full-screen card at the end of an episode counts down to the
  next one, with auto-play and season rollover.
- **Resume threshold** and progress reporting to Jellyfin, so resume works
  across all your clients.
- **Playback speed** from 0.5× to 2×, and **Picture-in-Picture** on phones and
  tablets.

### Offline

On phones and tablets, download movies and episodes and watch them without a
connection:

- A download queue with a progress notification, and a downloads screen with
  active / completed / failed sections, retry, delete-all and a storage bar.
- Quality tiers (Original / High / Medium / Low); Original fails closed when
  the device cannot play the file.
- Subtitles are downloaded too, and side-loaded on offline playback.
- An offline Home and offline detail and playback, drawn from a local store,
  with position save and sync-on-reconnect.

### Server dashboard

- **Server Dashboard** (under Settings, Jellyfin administrators only):
  now-playing cards for every active stream with **Stop** and **Send a
  message** (shown on the viewer's screen), an Activity log, and a Health
  screen with library scan status, hardware transcoding, failed scheduled
  tasks and storage.
- Sashimi itself accepts Stop and message commands from the Jellyfin
  dashboard.

### Connecting

- **Several servers and accounts.** Switch between them, each with its own
  sign-in and library settings.
- **Find Servers on Network.** Lists the Jellyfin servers on your own network, so
  the address needn't be typed. It looks only when you ask, and needs no
  permission.
- **Quick Connect.** Sign in with a code instead of a password. The phone app can
  also approve the code a TV shows.
- **Deep links.** `sashimi://item/{id}` opens a detail screen and
  `sashimi://play/{id}` starts playback, including after sign-in on a cold
  start.

## Get more out of Sashimi

Sashimi works against a plain Jellyfin server. These server add-ons make it
better. None are required. The first four are made by Bitstorm Labs. The last two
are separate projects by other people; see [Acknowledgments](#acknowledgments).

| Add-on | What you get in Sashimi for Android | Without it |
|--------|-------------------------------------|------------|
| [Sashimi Lists plugin](https://github.com/bitstorm-labs/jellyfin-plugin-sashimi-lists) | Shared lists name who made them. 0.2.0 and later adds the Watchlist, 0.4.0 and later Wrapped. | Shared lists read "Shared list" instead of the creator's name, and there is no Watchlist and no Wrapped. |
| [Continue Watching plugin](https://github.com/bitstorm-labs/jellyfin-plugin-continue-watching) | The server merges Resume and Next Up into one ranked row (`GET /ContinueWatching`), and Home shows it as Continue Watching. | The app builds the same row itself from Resume, Next Up and your recent plays when the server answers 404. |
| [Channels plugin](https://github.com/bitstorm-labs/jellyfin-plugin-channels) | TV channels made from your library: the SashimiTV row on Home, the guide and reminders. 0.11 and later adds Manage Channels and Add to Channel for admins. | No SashimiTV row and no guide. |
| [Theme Songs plugin](https://github.com/bitstorm-labs/jellyfin-theme-songs) (manifest: `https://raw.githubusercontent.com/bitstorm-labs/jellyfin-theme-songs/main/manifest.json`) | Theme music plays on series pages. Toggle: Settings, Play theme songs. | Series pages are silent. |
| [Intro Skipper](https://github.com/intro-skipper/intro-skipper), by the Intro Skipper team (not Bitstorm Labs) | Skip Intro and Skip Credits buttons in the player. Sashimi reads Jellyfin's native `/MediaSegments`, and falls back to the plugin's own endpoint on older servers. | No skip buttons. |
| [Trailarr](https://github.com/nandyalu/trailarr) by nandyalu (separate app, not a plugin, not Bitstorm Labs) | Downloads trailers next to your media. Sashimi plays them from the Trailer button and behind detail pages. Toggle: Settings, Play trailers on detail screens. | The Trailer button and hero trailers only appear for titles that have a local trailer. |

Hardware transcoding on the server also helps Auto quality. When Auto has to
transcode, a GPU keeps it fast, and the admin Health screen shows whether it is
on.

*Settings → Server Plugins* shows which of the plugins your server has.

## Requirements

- An Android phone, tablet or TV on Android 8.0 or newer (min SDK 26).
- A Jellyfin server, version 10.10 or newer.
- To build it yourself: JDK 21 and the Android SDK (platform 37).

## Installation

### Play internal-testing track

Release builds are deployed to the Play internal-testing track. Join the
testing program and install from the Play Store.

### GitHub Releases

Download the signed APK from the
[latest release](https://github.com/bitstorm-labs/sashimi-android/releases) and
install it directly. Android will ask you to allow installs from your browser
or file manager the first time.

This is also the way to install it on Android TV or Google TV: the Play Store
doesn't offer Sashimi on TVs yet.

## Development

### Module layout

| Module   | Contents |
|----------|----------|
| `:core`  | Jellyfin API client (`JellyfinClient`), models, multi-server `SessionManager`, playback negotiation, downloads engine (Room + WorkManager + OkHttp), settings, and the deep-link resolver. **Zero Compose/UI imports**, so the phone and the TV share it. |
| `:app`   | Compose UI. The phone and tablet layout adapts by `WindowSizeClass`: compact = bottom navigation bar, expanded = navigation rail; grids and detail reflow to the wider width. The TV has screens of its own in `ui/tv`, on the same view models. |

Package base: `dev.bitstorm.sashimi`. Min SDK 26, target SDK 36, compile SDK
37. The versions of Gradle, Kotlin and the libraries are in `gradle/`.

### Build Commands

The project ships a Gradle wrapper. You need a JDK 21 and the Android SDK
(platform 37).

```bash
# Use Android Studio's bundled JBR (JDK 21):
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"

# local.properties must contain sdk.dir (git-ignored); create it if missing:
echo "sdk.dir=$ANDROID_HOME" > local.properties

./gradlew :core:test            # unit tests
./gradlew ktlintCheck           # lint
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease  # minified (R8) release APK
```

### Release signing

Release builds are signed from an **upload keystore** supplied via environment
variables (CI) or Gradle properties (local). When none are present the release
build falls back to unsigned so `assembleRelease` still succeeds.

| Variable / property             | Meaning                          |
|---------------------------------|----------------------------------|
| `SASHIMI_UPLOAD_STORE_FILE`     | Path to the `.jks` keystore      |
| `SASHIMI_UPLOAD_STORE_PASSWORD` | Keystore password                |
| `SASHIMI_UPLOAD_KEY_ALIAS`      | Key alias (default `sashimi`)    |
| `SASHIMI_UPLOAD_KEY_PASSWORD`   | Key password (defaults to store) |

```bash
export SASHIMI_UPLOAD_STORE_FILE="$HOME/keystores/sashimi-android-upload.jks"
export SASHIMI_UPLOAD_STORE_PASSWORD="…"
./gradlew :app:bundleRelease :app:assembleRelease
```

The keystore and its passwords live outside the repo (for example in
`~/keystores/`) and are never committed. In CI, provide the keystore as a
base64 secret (`SASHIMI_UPLOAD_KEYSTORE_BASE64`) plus the password and alias
secrets.

### CI and releases

`.github/workflows/ci.yml` runs on every PR and push to `main`: JDK 21,
ktlint, `:core` and `:app` unit tests, `lintRelease`, `assembleDebug` and the
minified `assembleRelease`, whose APK is checked for phones and TVs
(`.github/scripts/check-release-apk.sh`).

Pushing a `v*` tag then builds a signed AAB and APK and checks their signature.
Next, that very APK is used with a remote on an Android TV emulator with a made-up
server (`.github/tv-check`). Only if that passes are the APK published as a GitHub
Release and the AAB deployed to the Play internal-testing track with fastlane
(`fastlane internal`). If it fails, nothing is published. The Play step is
skipped when the `PLAY_STORE_JSON_KEY` secret is not set. Merging to `main` never releases; the tag does. To ship,
set `versionCode` and `versionName` in `app/build.gradle.kts` in a PR, merge it,
then tag the merge commit with `v` and the `versionName`. The same PR
adds what is new in plain words: `release-notes/<versionName>.md` for the GitHub
Release, and up to 500 characters in
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` for Play. Without
them, CI warns, GitHub lists the pull requests and Play shows nothing. Correct
notes in the file as well: publishing again replaces what was edited on GitHub.

One version covers a round of work. The middle number goes up for a round with
new features, the last one for a round of only fixes. Test builds count up inside
it: `0.38.0-beta1`, tagged `v0.38.0-beta1`, then `-beta2`, and `0.38.0` when the
round is finished. `versionCode` goes up by one every time. A beta is marked as a
pre-release on GitHub, and the notes cover the whole version, newest build first.

## Contributing

1. Fork the repository
2. Create a feature branch: `git checkout -b feat/my-feature`
3. Commit using conventional commits: `git commit -m "feat: add new feature"`
4. Push to your fork: `git push origin feat/my-feature`
5. Open a Pull Request

This project uses [Conventional Commits](https://www.conventionalcommits.org/):
`feat:`, `fix:`, `docs:`, `style:`, `refactor:`, `test:` and `chore:`. If you
plan something large, open an issue first.

## Security and privacy

Sashimi collects nothing: no analytics, telemetry, crash reporting or ads.
Your access token for each server, and your Requests sign-in, are kept in
encrypted preferences whose key lives in the Android Keystore. Your password is
never stored; it is sent once, at sign-in, to the server you sign in to.

- **[PRIVACY.md](PRIVACY.md)**: what is stored and what leaves the device.

## License

This project is licensed under the MIT License. See the
[LICENSE](LICENSE) file for details.

## Acknowledgments

Sashimi is built on, and works with, other people's projects. Each one is a
separate project under its own license. Sashimi is not affiliated with or
endorsed by any of them.

**The server**

- [Jellyfin](https://jellyfin.org/) (the Jellyfin project, GPL-2.0). The free
  software media system Sashimi is a client for.

**Server add-ons Sashimi works with** (not made by Bitstorm Labs)

- [Intro Skipper](https://github.com/intro-skipper/intro-skipper) (by the Intro
  Skipper team, GPL-3.0). Detects intros and credits. Sashimi reads the
  segments it writes to Jellyfin and shows the Skip buttons.
- [Trailarr](https://github.com/nandyalu/trailarr) (by nandyalu, GPL-3.0).
  Downloads trailers next to your media. Sashimi plays them behind the detail
  page.

**Libraries**

- [Media3 and ExoPlayer](https://github.com/androidx/media) (Google, Apache-2.0).
  Playback.
- [Jetpack Compose, Room and WorkManager](https://developer.android.com/jetpack)
  (Google, Apache-2.0). UI, local storage and background downloads.
- [Kotlin](https://github.com/JetBrains/kotlin) and
  [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)
  (JetBrains, Apache-2.0).
- [Retrofit](https://github.com/lysine-dev/retrofit) and
  [OkHttp](https://github.com/lysine-dev/okhttp) (Square, Apache-2.0). Talking
  to the Jellyfin API.
- [Coil](https://github.com/coil-kt/coil) (coil-kt, Apache-2.0). Image loading.

The TMDb logo next to ratings belongs to its owner. The ratings themselves come
from your Jellyfin server.
