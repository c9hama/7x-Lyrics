<p align="center"><img src="docs/brand/7x-lyrics-icon.svg" width="96" alt="7x Lyrics icon"></p>

<h1 align="center">7x Lyrics</h1>
<p align="center"><b>by <a href="https://7xdevs.com">7X Devs</a></b></p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/github/v/release/c9hama/7x-Lyrics?label=version&color=F5A524" alt="Latest version"></a>
  <a href="../../releases"><img src="https://img.shields.io/github/downloads/c9hama/7x-Lyrics/total?color=14213D" alt="Downloads"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/c9hama/7x-Lyrics?color=14213D" alt="License: GPL-3.0"></a>
  <img src="https://img.shields.io/badge/Android%20Auto-ready-F5A524" alt="Android Auto">
</p>

<p align="center">
  <a href="../../releases/latest"><b>⬇ Download the APK</b></a> &nbsp;·&nbsp;
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/c9hama/7x-Lyrics"><b>Get updates with Obtainium</b></a>
</p>

**Full-screen, time-synced lyrics for YouTube Music and Spotify on your Android Auto car screen.**
See lyrics in your car while you drive: an Android Auto lyrics app that follows YouTube Music or Spotify,
with karaoke-style highlighting and Arabic and Kurdish (right-to-left) support.

The line being sung is big and bright, the lines around it fade into the colours of the album
cover, and the whole thing scrolls in time with the song. Touch a line to jump there.

![7x Lyrics on an 800×480 head unit](docs/screenshots/demo.gif)

> Screenshots and the animation use made-up demo songs and generated cover art (the app's debug-only demo mode),
> so no real lyrics or artwork live in this repository.

---

## Features

### Made for the car screen
- **Lyrics first.** The lyrics take the left 70% at full height; the album art, title and artist
  sit in the right 30%. On wide screens Android Auto puts 7x Lyrics next to your map
  ([why](#wide-screens-lyrics-next-to-your-map)), and the layout adapts to the panel it gets.
- **Smooth, readable scrolling.** The current line is large and bright, neighbours shrink and
  fade, and lines ease into place instead of jumping.
- **Colours from every cover.** The play button, progress wave and lyric tint pick up the album's
  main colour, behind a soft blurred (optionally slowly drifting) copy of the cover, drawn in
  full 32-bit colour so the dark background stays smooth instead of breaking into tinted patches.
- **Day and night (new).** A light look for daytime: a bright wash of the cover with dark lyrics.
  **Auto** follows Android Auto's own day and night, the same signal the map uses, so the lyrics
  and the map switch together, with a half-second fade; or keep it always **Light** or **Dark**.
  Change it in the phone app (Car screen → Look) or on the car screen (Lyrics → Look). 7x Browser
  and the video bar follow the same choice. If Android Auto's *Day/Night mode for maps* is fixed
  to Day or Night, Auto stays with it.
- **The cover as the side (new).** On wide screens the cover fills the right side from top to
  bottom and fades into the cover-coloured background of the lyrics; the song's name and buttons
  sit on it. How much it takes follows the screen's shape: a third on taller screens, less on
  short, wide ones. Between songs the old cover stays until the new one arrives, then they mix.
  Turn off **Cover as the side** in the phone app for the small square cover instead.
- **Floats over the map (new, Android Auto's newer look).** Where Android Auto draws the map
  across the whole screen and floats apps over it, 7x Lyrics becomes a floating card too: a margin,
  pill-like corners like the rail's, a soft shadow, the map visible around it. Elsewhere nothing
  changes. If a car shows black edges instead, turn off **Floating card** in the phone app.
- **The player's own controls.** Dislike, shuffle, previous, play/pause, next, repeat
  (off / all / one) and like. They press the player's own buttons, so likes and modes are
  saved there.
- **Spotify too (new).** 7x Lyrics follows whichever of the two is playing and adapts: Spotify
  gets a heart for like and no dislike, and a small label shows which app is being followed.
  Lyrics come from the same sources as below, looked up by title, artist and length, not from
  Spotify itself. Adverts and podcast episodes are skipped. Tested with Spotify Premium on the
  head unit emulator; Spotify Free and podcasts are untested.
- **Wavy progress bar** like YouTube Music's; tap anywhere on it to seek.

![The light look by day, with the cover as the side](docs/screenshots/day-look.png)

### Touch the lyrics
- **Drag** to read ahead or back (flick to glide); the view returns to the sung line after a few seconds.
- **Tap any line** to jump the song to it.

### Right-to-left songs
Arabic, Kurdish and other right-to-left lyrics align to the right and the optional karaoke
highlight fills from the right.

![Right-to-left lyrics](docs/screenshots/rtl-arabic.png)

### Lyrics, best match first
1. **Your own synced lyrics** (see tap-to-sync below), or the version you picked with **Other lyrics**.
2. **YouTube Music's own synced lyrics** for the recording you're playing. YouTube Music often lists
   the same song several times (other spellings, scripts or albums, such as "Qeder" and
   "Qadar - قەدەر") and only some entries carry lyrics, so 7x Lyrics checks the song's other entries too.
3. **[LRCLIB](https://lrclib.net)**, the open lyrics database.
4. **Text without timing**, when nobody has synced the song: from YouTube Music, LRCLIB or
   [Genius](https://genius.com). The car scrolls it along with the song, marked "Unsynced lyrics".

The version is chosen by the song's length when it actually plays, so a live cut or a longer album
version doesn't get another recording's timing. When only another version is synced, its lyrics
are still used (synced always wins over plain text) and the timing warning offers a nudge.

The next 5 songs in your queue are fetched ahead, so lyrics keep working in tunnels and dead zones.

### Fix timing and wrong lyrics
On the car screen, the **Lyrics** button (next to **Video**) opens these controls (and **Look**, for day and night):

- **Timing**: lyrics a beat early or late? Shift them in quarter-second steps; remembered for that
  song. A warning also offers this when the playing version's length doesn't match the lyrics.
- **Other lyrics**: wrong words or wrong version? Step through every version found (other
  recordings on YouTube Music and LRCLIB), or show none. Remembered for that song.

The phone app has two tabs. **Home** says in one line whether the car is ready, over a wash of
the playing cover's colour, and shows a **live miniature of the car screen**, drawn by the same code
as in the car: its buttons control the music, and the lyrics tools for the song sit right under it.
**Settings** has a small live preview of the car screen, so a change of look or lyrics size shows
at once, then the Android Auto install and updates. The app is light or dark with the phone.

In the phone app:

- **Timing for all songs**: if every song runs early or late (for example when the car's sound is
  delayed), shift them all once, in tenths of a second.
- **Tap-to-sync**: for songs nobody has synced. The text is pre-filled when any source has it (or
  paste a LyricsTranslate link); press Start and tap once as each line begins. A **Music break**
  button marks instrumental parts. Pasted `.lrc` lyrics keep their timestamps, and single lines can
  be fixed later without redoing the song.
- **Share to LRCLIB** (optional): upload lyrics you synced to LRCLIB's public database, so other
  people get them too, in 7x Lyrics and other apps. Nothing is sent unless you tap Publish.
- **Songs without lyrics**: the songs you played that had no synced lyrics, most played first.

![Timing warning](docs/screenshots/timing-adjust.png)

### Watch the video (experimental)
A **Watch video** button next to the song opens a YouTube search for it on the car screen.
It tries an ad-free [Invidious](https://invidious.io) server first and falls back to YouTube, where
ads are muted and skipped automatically. The music pauses while you watch and resumes when you tap
**Back to lyrics**.

### 7x Browser (experimental)
The same install adds a second app to your Android Auto screen: **7x Browser**, a full web browser
for the car.
- Home page with shortcuts (YouTube ad-free when possible, Google, Wikipedia) and your recent sites.
- Ad and tracker domains blocked on every site.
- Three ways to type, since the phone's keyboard can't appear on the car screen:
  - **Car keyboard** with English, Arabic and Kurdish layouts. It also types into text boxes on
    web pages, such as YouTube's search box.
  - **Voice search** through the car's microphone (allow the microphone on the phone the first time).
  - **Type on your phone**: a notification with a reply box; what you send opens on the car.

### Little things
- **Loading, not paused.** While a song loads, or the internet drops, the play button spins and shows
  *Loading…* or *Waiting for internet…* (YouTube Music itself only reports "paused").
- **Updates inside the app.** A daily check for new releases, a phone notification, and one-tap
  update (see [Install](#install)). The check is set up again after a phone restart and whenever
  a car connects, so it also works if you never open the phone app.
- **Light on the phone.** About a third less CPU than 0.0.9 while a song plays, with the slowest
  frames about six times faster ([measurements](docs/performance.md)).
- ♪ during intros and instrumental breaks, detected automatically when the lyrics don't mark them.
- Optional **karaoke highlight** that sweeps across the current line.
- Lyrics size and moving/still background, set from the phone app.
- Keeps working with the phone locked; respects Android's "Remove animations".

---

## Install

1. **Download** the latest APK from [Releases](../../releases) and install it on your phone
   (or add the repo to [Obtainium](https://github.com/ImranR98/Obtainium) for automatic updates).
2. Open **7x Lyrics** and tap **Grant notification access** (used only to see what YouTube Music or Spotify is playing).
3. **Important:** scroll down and tap **Install for Android Auto**, then **Update**.
   Do this after every manual install, otherwise your car hides the app. (Updates from inside the
   app do it for you.)
4. Android Auto settings → tap **Version** about 10 times → ⋮ → **Developer settings** → turn on **Unknown sources**.
5. Reconnect to the car and open **7x Lyrics** (or **7x Browser**) from the app grid.

From version 0.0.7 on, the app checks GitHub for new releases (once a day, and from **Check now**
in the phone app) and notifies you. **Update** downloads the new version and installs it the same
way as "Install for Android Auto", so the car keeps showing the app; tap **Update** on Android's
screen to finish.

### Car doesn't show 7x Lyrics

Real cars only show sideloaded car apps when Android records the **Play Store** as the app's
installer. **Install for Android Auto** asks Android for exactly that, but some phones ignore the
request: reported so far on **Samsung** (Galaxy S24), **Xiaomi / HyperOS** (Poco F6, Android 16)
and **Pixel on Android 17**. The phone app tells you which installer Android recorded, under the
**Install for Android Auto** button.

**Check it yourself** (with a computer and `adb`):

```sh
adb shell dumpsys package com.aalyrics.view | grep installerPackageName
```

`installerPackageName=com.android.vending` is what the car needs. Anything else (usually
`com.google.android.packageinstaller`) means the car will hide the app. Fix it with one of these:

1. **Built in, with Shizuku (no computer, from 0.0.8).** Install [Shizuku](https://shizuku.rikka.app/),
   start it with wireless debugging, then tap **Install for Android Auto** in 7x Lyrics and allow
   7x Lyrics in Shizuku's prompt. The app reinstalls itself as the shell would (like
   `adb install -i com.android.vending`), and its in-app updates do the same while Shizuku runs.
2. **Shizuku + KingInstaller.** Install [Shizuku](https://shizuku.rikka.app/)
   and start it with wireless debugging, then install the 7x Lyrics APK with KingInstaller's
   **Shizuku** method and the Play Store as installer. On a Galaxy S24 this worked where the
   classic method didn't (thanks to [@4jchen](https://github.com/c9hama/7x-Lyrics/issues/4)).
3. **adb (with a computer).** Download the APK from [Releases](../../releases), then:

   ```sh
   adb install -i com.android.vending -r 7x-Lyrics-0.0.8.apk
   ```

   (Thanks to [@deffan10](https://github.com/c9hama/7x-Lyrics/discussions/3).)

Reconnect to the car afterwards. Without Shizuku running, an update installed from inside the app
goes through Android's installer again, so repeat the fix after updating (or keep Shizuku running
and let the built-in install handle it).

Also check that Android Auto's **Unknown sources** developer setting is on (step 4 above), and on
Samsung that **Auto Blocker** is off.

## How it works

- **Now playing:** reads the playing app's media session (YouTube Music or Spotify: title, artist, position, controls)
  through notification access.
- **Car screen:** real cars hide sideloaded Car App Library apps, so the car screen runs as a legacy
  Android Auto projection app using the unreleased Android Auto SDK (the same approach as
  [Fermata Auto](https://github.com/AndreyPavlenko/Fermata)), drawing every frame itself on a surface.
- **"Install for Android Auto"** reinstalls the app's own APK through Android's package installer
  with the Play Store recorded as installer, the method AAAD uses, which is what real cars check.

## Wide screens: lyrics next to your map

On a wide car screen, 7x Lyrics opens in a large panel with your navigation app (Waze, Google
Maps) in a smaller panel beside it, so you can follow the road and the song at the same time.

### How it works

This is Android Auto's own wide-screen layout, not something 7x Lyrics draws. When the screen
is wide enough, Android Auto splits it: the app you open gets the main panel, and a column beside
it keeps a card from your **navigation app** (and sometimes the media player). 7x Lyrics only
receives the main panel's size and lays itself out to fit:

- a panel clearly wider than tall gets **lyrics on the left, cover and song details on the right**;
- a panel close to square gets the **stacked layout**: song details on top, lyrics in the middle,
  controls underneath. The controls shrink a little rather than drop buttons, so like, dislike,
  shuffle and repeat stay available.

Measured with Google's Desktop Head Unit:

| Screen | Typical cars | 7x Lyrics opens | Its area | Layout |
| --- | --- | --- | --- | --- |
| 800×480 | older 6–7" units | full screen | 800×400 | lyrics + cover |
| 1024×600 | 7" aftermarket | full screen | 1024×520 | lyrics + cover |
| 1280×480 | wide budget units | split, next to the map | 770×460 | lyrics + cover |
| 1280×720 | 7–9" factory screens | split | 770×700 | stacked |
| 1920×720 | 10–12" wide (e.g. 2024–25 Toyota Corolla) | split | wide panel | lyrics + cover |
| 1920×1080 | 10"+ full HD | split | 1155×1050 | stacked |

Portrait screens and 2560×1080 couldn't be tested: the Desktop Head Unit either doesn't offer
them or doesn't accept touches in portrait.

### Why Waze can be full screen and 7x Lyrics can't

Android Auto treats **navigation apps** specially. A navigation app such as Waze or Google Maps
owns the map: Android Auto can show it full screen, or shrink it into the side card while you use
another app. Every other kind of app (music, messaging, and 7x Lyrics) gets the main panel, with
the navigation card beside it on wide screens. Android Auto decides this from the app's category,
and apps can't ask for more space.

7x Lyrics could only get the navigation treatment by declaring itself a navigation app, which it
doesn't do on purpose:

- The legacy projection app type that real cars allow for sideloaded apps (see above) has no
  navigation category. The Car App Library's navigation category exists, but real cars hide
  sideloaded Car App Library apps.
- Android Auto keeps one active navigation app. As a navigation app, 7x Lyrics would compete with
  Waze or Google Maps instead of sitting next to them.

So on wide screens you get both at once: lyrics in the big panel, your map beside it. On narrower
screens (about 1024 pixels wide or less) Android Auto shows one app at a time, so 7x Lyrics fills
the screen.

## Build

```sh
tools/fetch-aauto.sh        # downloads the Android Auto SDK (aauto.aar), not stored in git
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

Test without a car using Google's Desktop Head Unit at the car's resolution:

```sh
adb forward tcp:5277 tcp:5277
~/Library/Android/sdk/extras/google/auto/desktop-head-unit -c tools/dhu/car_800x480.ini
```

Other screen shapes are in `tools/dhu/`: `car_1280x720.ini`, `car_1280x500.ini`,
`car_1920x720.ini` (wide, like the Corolla) and `car_1920x1080.ini`.

The DHU allows sideloaded apps that real cars hide, so always confirm in the car.

Measure drawing and lookup speed with `tools/bench.sh` (debug build, head unit closed); the method
and current numbers are in [docs/performance.md](docs/performance.md).

### Code map

| Path | What |
| --- | --- |
| `source/` | Follows the player's media session, queue and custom actions |
| `lyrics/` | Sources (YouTube Music, LRCLIB, Genius, LyricsTranslate links), title matching, version choice, LRC parsing, caching, break detection |
| `LyricsEngine.kt` | Picks the current line, per-song timing, download-ahead |
| `car/LyricsRenderer.kt` | Draws the whole car screen |
| `car/legacy/` | Legacy Android Auto entry point used in real cars; Watch video (`AdFreeVideo.kt`: Invidious, ad skipper) |
| `car/browser/` | 7x Browser: car screen, keyboard, phone typing |
| `update/` | Release check, notification and one-tap update |
| `SyncEditorActivity.kt` | Tap-to-sync editor |
| `car/DemoMode.kt` | Debug-only demo songs for screenshots |
| `src/debug/…/RendererPreviewActivity.kt` | Debug-only: draws the car screen at any size on a phone, without a car |

---

## Contributing

Bug reports, missing-lyrics reports and ideas are welcome in [Issues](../../issues) and
[Discussions](../../discussions). Pull requests too; please open an issue first for bigger changes.

## License

[GPL-3.0](LICENSE). The Android Auto SDK (`aauto.aar`) is not part of this repository and keeps its own terms.

---

Made by **[7X Devs](https://7xdevs.com)** · support@7xdevs.com

Not affiliated with Google, YouTube, Spotify or any lyrics provider. YouTube Music
lyrics come from an unofficial API and the Android Auto SDK is unreleased, so updates on their
side can break either.
