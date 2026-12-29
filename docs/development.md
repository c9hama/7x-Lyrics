# Development

[← Back to the README](../README.md)

- [How it works](#how-it-works)
- [Build](#build)
- [Test without a car](#test-without-a-car)
- [Measure performance](#measure-performance)
- [Code map](#code-map)

## How it works

- **Now playing.** The app reads the playing app's media session (YouTube Music or Spotify) through notification access: title, artist, position, queue and the player's own buttons.
- **Lyrics.** `LyricsEngine` looks the song up in the order described in the README's [Where the lyrics come from](../README.md#where-the-lyrics-come-from), picks the version by the song's length, caches the result, and fetches the next 5 queued songs ahead.
- **Car screen.** Real cars hide sideloaded Car App Library apps, so the car screen runs as a legacy Android Auto projection app using the unreleased Android Auto SDK, the same approach as [Fermata Auto](https://github.com/AndreyPavlenko/Fermata). `LyricsRenderer` draws every frame itself on a surface, in software and in 32-bit colour.
- **Install for Android Auto** reinstalls the app's own APK through Android's package installer with the Play Store recorded as installer, the method AAAD uses, which is what real cars check. With Shizuku running it installs as the shell would, like `adb install -i com.android.vending`.
- **Updates.** A daily job asks GitHub for the latest release, compares version numbers and posts a notification. **Update** downloads the APK and installs it through the same route.

## Build

You need JDK 17 or newer and the Android SDK.

```sh
tools/fetch-aauto.sh        # downloads the Android Auto SDK (aauto.aar), not stored in git
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest # unit tests
```

## Test without a car

Use Google's Desktop Head Unit at the car's resolution:

```sh
adb forward tcp:5277 tcp:5277
~/Library/Android/sdk/extras/google/auto/desktop-head-unit -c tools/dhu/car_800x480.ini
```

| Profile | Screen |
| --- | --- |
| `tools/dhu/car_800x480.ini` | 800×480 |
| `tools/dhu/car_1280x500.ini` | 1280×500 |
| `tools/dhu/car_1280x720.ini` | 1280×720 |
| `tools/dhu/car_1920x720.ini` | 1920×720, wide, like the Corolla |
| `tools/dhu/car_1920x1080.ini` | 1920×1080 |

The Desktop Head Unit shows sideloaded apps that real cars hide, so always confirm in a car.

Debug builds also have `RendererPreviewActivity`, which draws the car screen at any size on the phone itself, and `MainPreviewActivity`, which shows the phone screens over the lock screen.

For screenshots, debug builds can show made-up demo songs on the car screen and on the phone's Home, so no real lyrics or artwork end up in the repository:

```sh
adb shell "run-as com.aalyrics.view sh -c 'echo en > files/demo'"   # en, ar and other keys are in car/DemoMode.kt
adb shell "run-as com.aalyrics.view rm -f files/demo"               # back to the real player
```

## Measure performance

`tools/bench.sh` measures drawing time per layer, CPU, memory and lookup speed on a connected phone with the debug build. Run it with the head unit closed, and compare two builds by alternating runs. The method and the current numbers are in [performance.md](performance.md).

## Code map

Paths are under `app/src/main/java/com/aalyrics/`.

| Path | What |
| --- | --- |
| `source/` | Follows the player's media session, queue and custom actions |
| `lyrics/` | Sources (YouTube Music, LRCLIB, Genius, LyricsTranslate links), title matching, version choice, LRC parsing, caching, break detection |
| `LyricsEngine.kt` | Picks the current line, per-song timing, download-ahead |
| `car/LyricsRenderer.kt` | Draws the whole car screen: both layouts, the looks, the cover as the side, the floating card |
| `car/CarLook.kt`, `car/CoverTones.kt` | The day and night choice, and the colours taken from the cover |
| `car/ScreenControls.kt` | What the control buttons do, shared by the car screen and the phone's miniature |
| `car/legacy/` | Legacy Android Auto entry point used in real cars; Video (`AdFreeVideo.kt`: Invidious, ad skipper) |
| `car/browser/` | 7x Browser: car screen, keyboard, phone typing |
| `MainActivity.kt`, `CarPreviewView.kt` | The phone app's Home and Settings, and the live miniature of the car screen |
| `SyncEditorActivity.kt`, `MissingLyricsActivity.kt` | The tap-to-sync editor and the list of songs without lyrics |
| `AutoInstaller.kt`, `ShizukuInstaller.kt` | Install for Android Auto, through Android's installer or Shizuku |
| `update/` | Release check, notification and one-tap update |
| `car/LyricsCarAppService.kt`, `mirror/` | Switched off: a Car App Library entry point, and an experiment that put the current line in Android Auto's media card |
| `car/DemoMode.kt` | Debug-only demo songs for screenshots |
| `src/debug/…/RendererPreviewActivity.kt`, `MainPreviewActivity.kt` | Debug-only: the car screen at any size, and the phone screens, without a car |
