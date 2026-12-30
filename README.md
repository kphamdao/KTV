# KTV

A web browser for Android TV and Google TV, made to be used from the couch with the TV's remote.

KTV opens your usual websites from big tiles, lets the remote's arrows jump from link to link, fills the screen with
a video as soon as it plays, and blocks ads and pop-ups on every page. It is plain Java with no libraries, and runs
on Android TV 7.0 and newer (made and tested on a Google TV Streamer).

**KTV is only a browser.** It doesn't host, store or provide any video; the websites it opens belong to other people.
The default tiles are just a starting list: change them on the TV, or in `sites.json` in your own copy.

## What it does

- **My Websites:** a tile per website, and a **Continue watching** row that carries on where you stopped (with a
  picture of the show and the minutes left).
- **The remote:** the arrows jump between links and buttons (an outline shows which); hold an arrow to move a free
  pointer instead; OK clicks; Back goes back. Hold OK on a tile to change or hide it.
- **Video:** a video you start fills the TV; a bar at the top shows its name, the time, and when it will end
  ("Live" for live streams); the remote's play, pause, skip buttons and Google Assistant work; "Next episode" near
  the end of an episode.
- **Ad blocking, always on:** the StevenBlack hosts list, EasyList and EasyPrivacy (fresh with every build), plus a
  guard against pop-ups, pop-unders, redirects and fake "click here" layers.
- **Websites that move:** the usual websites' addresses are read from `sites.json` in this repo, so when a site moves
  to a new address the tile follows without a new app. This repo's site checker (`tools/sitecheck`) watches them
  every few hours; a move goes into `sites.json` once someone has looked at it.
- **Made-to-measure fixes** for the default websites (their clutter hidden, their own ad scripts blocked): `SiteFit.java`.
- **Saved sign-ins:** encrypted, kept only on the TV, and can sign in by themselves.
- **Updates itself:** when `update.json` here names a newer version, KTV offers it on My Websites.

## Install it on a TV (sideload)

1. On the TV: **Settings → System → About**, then press OK on **Android TV OS build** seven times. This turns on
   developer options.
2. Install the free **Downloader** app (by AFTVnews) from the Play Store, open it, and allow it to install apps when
   asked (or in **Settings → Apps → Security & restrictions → Unknown sources**).
3. In Downloader, type this address and install:

   ```
   https://raw.githubusercontent.com/kphamdao/KTV/main/download/KTV.apk
   ```

4. Open KTV from the TV's apps. When it offers an update later, allow KTV to install apps too.

From a computer instead: `adb connect <the TV's address>` then `adb install download/KTV.apk`.

## Build it yourself

You need JDK 21 and the Android SDK (Android Studio installs both).

```
./gradlew assembleDebug      # a test copy: app/build/outputs/apk/debug/ (installs next to KTV, pages inspectable in Chrome)
./gradlew assembleRelease    # the real app, signed with your key (below)
```

To sign the release, make a key once and tell the build where it is (the `keystore/` folder is never committed):

```
mkdir keystore
keytool -genkeypair -v -keystore keystore/ktv.jks -alias ktv -keyalg RSA -keysize 4096 -validity 36500
```

and create `keystore/keystore.properties`:

```
storeFile=ktv.jks
storePassword=...
keyAlias=ktv
keyPassword=...
```

Keep the key safe: Android only installs an update over KTV when it is signed with the same key.

## Make your own copy (fork)

1. Fork this repo, and in `gradle.properties` point `ktv.updatesUrl` at your fork's `update.json` (otherwise your
   copy offers this repo's updates, which won't install over a copy signed with your key).
2. The websites: by default your copy reads this repo's `sites.json` (`ktv.sitesUrl`), kept current with this
   repo's site checker. For your own list, point `ktv.sitesUrl` at your fork's `sites.json`, change it, and if you like run
   your own site checker for it (`tools/sitecheck/README.md`). A site in the list looks like this:

   ```json
   { "id": "mysite", "name": "My Site", "address": "https://example.com", "also": ["https://example.net"], "section": "Movies & TV shows" }
   ```

   `id` never changes (tiles and fixes follow it), `address` is where the site is now, `also` lists its other
   addresses. `section` is the heading it stands under on
   My Websites. A TV picks up changes to the list on GitHub by itself; the app also carries a copy for its first start.
3. Optional: fixes for one website (CSS to hide clutter, addresses to block, a small script) go in `SiteFit.java`,
   by the site's `id`.
4. To publish a version: raise `versionCode` and `versionName` in `app/build.gradle`, build the release, put it at
   `download/KTV.apk`, and update `update.json` (its `versionCode` must match the file).

## Where things are

| Path | What |
| --- | --- |
| `app/src/main/java/com/familybrowser/tv/` | The app: `MainActivity` (the remote, video, pages), `Browser` (the web view), `HomeScreen` (My Websites), `SiteFit` (per-site fixes), `SiteList` (the usual sites), `AdBlocker`, `TvPlayer`, `Hud` (the video bar) |
| `app/src/main/assets/js/` | Scripts KTV puts into pages: `jump.js` (arrow jumping), `guard.js` (pop-ups and redirects), `video.js` (finding the video), `probe.js` (what's under the pointer) |
| `app/src/main/assets/shims/` | Do-nothing stand-ins for ad scripts, so pages that wait for them still work |
| `app/adblock/` | The last downloaded ad-block lists (used when a build can't download them) |
| `sites.json` | The default websites (read by every TV from GitHub) |
| `update.json` | The newest version, for KTV's own updates |
| `tools/screens/` | Checks of the real app on a computer, no TV needed: `tools/screens/run.sh` |
| `tools/sitecheck/` | Finds where the websites moved, and can update `sites.json` by itself |
| `art/make_icons.py` | Draws the icon and banner |

## License

MIT: see `LICENSE`. Fonts: Figtree (`app/src/main/assets/fonts/`) and, for the icon, Pixelify Sans (`art/`), under the SIL Open Font License.
