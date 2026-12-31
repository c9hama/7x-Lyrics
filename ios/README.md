# 7x Lyrics for iPhone (early build)

Time-synced lyrics for YouTube Music on the iPhone and on the car's screen through CarPlay.
This is the iPhone counterpart of the Android app in this repository. It is an early build:
it runs from Xcode on your own iPhone and is not on the App Store.

<p align="center">
  <img src="docs/carplay-demo.gif" alt="The full-screen lyrics view on a simulated CarPlay screen, playing a made-up demo song" width="560">
</p>

> **Help wanted.** The full-screen CarPlay view above is the point of this app, and so far it only
> runs in Xcode's simulator. A real iPhone gives an app its own car screen only when Apple has
> granted it a CarPlay entitlement, and this app has none. If you use TrollStore with CarPlay, or
> know CarPlay entitlements, please say so in
> [this discussion](https://github.com/c9hama/7x-Lyrics/discussions/5).

## What it does

- **Listen**: YouTube Music's own web player runs inside the app. Because the music plays here,
  the app knows the exact recording and position. Adverts are muted, the lyrics wait for them, and
  when YouTube offers Skip the app takes it.
- **Lyrics**: the playing song's lyrics on the phone. The sung line is large, the cover's colour
  is the background, and touching a line jumps the song to it. Arabic and Kurdish lines read
  right to left.
- **Car**: three places on the CarPlay screen, none of which needs a CarPlay permission from Apple:

  | Place | What shows |
  | --- | --- |
  | Widgets page | The **Lyrics** tile: the sung line large, filling with light as it is sung. Two more tiles (**Lyrics: song** and **Lyrics: page**) sit beside it on wide screens. |
  | Now Playing | The sung line in place of the song's title, and a lyrics picture in place of the cover. |
  | Dashboard | A card with the sung line (the same card shows on the Lock Screen). |

Lyrics come from YouTube Music's own synced lyrics for the exact recording first, then from
[LRCLIB](https://lrclib.net), then as text without timing.

## What it cannot do yet

- **A full-screen lyrics view in the car.** The view is in the code (`App/Car/CarLyricsViewController.swift`)
  and runs in Xcode's simulator, but a real iPhone only gives an app its own car screen when Apple
  has granted it a CarPlay permission. Without one, that code stays dormant. In the simulator it shows
  the lyrics as a scrolling column: the sung line large and filling with light as it is sung, the
  others smaller around it, each line travelling to its new place when the song moves on. The cover
  fades into a background of its colour, light by day and dark at night (**Settings > Car screen >
  Look**). Where the singing stops for a while, three dots fill up until the next line. The car's own
  buttons give previous, play/pause and next; its top bar has **Earlier** and **Later** to correct a
  song's timing, and **Lines**, whose arrows step through the lines.
- **Touch on the car screen.** CarPlay does not pass touches to widget tiles. Play, pause, next and
  previous work from the car's own controls; jumping to a line is done on the phone.
- **Other music apps.** iOS does not let one app read what another is playing, so only music played
  inside this app is followed.
- **Tiles and the dashboard card on iOS older than 26.** CarPlay shows widgets and Live Activities
  from iOS 26 on. Now Playing works on older versions.

## If your account has the CarPlay navigation entitlement

Then you can run the full-screen car view on a real iPhone today, which nobody has done yet:

```sh
./run.sh car-device com.yourname.sevenxlyrics   # a bundle identifier of your own account; add your team id if you have several
```

It builds the app without the tiles, signs it with your team and `com.apple.developer.carplay-maps`,
and installs it on the connected iPhone. Open 7x Lyrics on the car's screen (or in Apple's CarPlay
Simulator) and play a song in the app's Listen tab. In the app, **Settings > Copy diagnostics** gives
a short report; please paste it into
[this discussion](https://github.com/c9hama/7x-Lyrics/discussions/5), whatever happened.

With an account that does not hold the entitlement, the build stops at signing.

## The TrollStore build

`./run.sh trollstore` makes `build/trollstore/7x-Lyrics-TrollStore.tipa`: the app for iOS 15 to 17.0
with the full-screen car view switched on, and without the tiles and the dashboard card (they need
newer iOS). The file is signed ad hoc with the CarPlay navigation entitlement. TrollStore keeps the
entitlements an app is signed with; a normal install refuses this one.

To use it: install the file with TrollStore, connect the iPhone to the car, and open 7x Lyrics on
the car's screen. Play a song in the app's Listen tab.

This build has not run on a real iPhone yet. It compiles for iOS 15, and the same variant runs in
Xcode's simulator on iOS 18. If you try it in a car, please report what you see in
[this discussion](https://github.com/c9hama/7x-Lyrics/discussions/5).

## Build it

You need a Mac with Xcode 16.2 or later and an iPhone on iOS 18 or later.

1. In Xcode, sign in under **Settings > Accounts**. A free Apple account is enough; the app then
   runs for 7 days before it has to be installed again.
2. Connect the iPhone, turn on **Developer Mode** on it (Settings > Privacy & Security), and trust the Mac.
3. From this folder:

   ```sh
   ./run.sh build     # build and sign for the connected iPhone
   ./run.sh install   # install it
   ```

4. The first time, on the iPhone: **Settings > General > VPN & Device Management**, tap your
   Apple account under "Developer App", then **Trust**.
5. To add the tiles to the car: **Settings > General > CarPlay**, choose your car, open **Widgets**
   and add **Lyrics** from 7x Lyrics.

No car nearby? Apple's CarPlay Simulator (in "Additional Tools for Xcode") shows the CarPlay screen
of a connected iPhone on the Mac.

`./run.sh` without arguments lists the other commands, including the simulator builds.

## How the code is laid out

| Folder | What is in it |
| --- | --- |
| `App/Player` | The web player and the two scripts added to its page (`PlayerScripts.swift`). |
| `App/Lyrics` | Lyric lookup (`LyricsSources.swift`) and the engine that follows the song and updates every display (`LyricsEngine.swift`). |
| `App/Car` | The Now Playing picture, the dashboard card, and the dormant full-screen car view. |
| `App/UI` | The four phone screens. |
| `Shared` | What the app hands to the tiles, and the tiles' views (used by the app's preview too). |
| `Widgets` | The widget extension: three tiles and the card. |
| `tools` | `legacy-project.py` writes a copy of the Xcode project that builds the app without the tiles extension, for the TrollStore build. Code that only newer iOS has is left out there with the `LEGACY` compile flag. |

Two details worth knowing before changing things:

- **The tiles refresh by themselves only once a minute on CarPlay.** The app therefore asks for a
  redraw just before every line, and the words fill using a system-drawn timed progress bar as a
  mask (`FillRow` in `Shared/TileViews.swift`), which keeps moving between redraws.
- **The app and the tiles share data through a keychain group**, not an app group, because a free
  Apple account cannot register an app group.
- **The full-screen car view is UIKit and Core Animation, not SwiftUI.** In the car's window SwiftUI
  content was only redrawn when a touch arrived, so the lyrics froze between touches.
- **The car view can be checked at any car screen size without a car.** A development build shows it
  on the phone's own screen on command, for example `./run.sh sim-send "car:960x360:44"` (width and
  height in points, then the width of the car's side bar); `car:off` hides it, and
  `look:light`, `look:dark` or `look:auto` chooses the look. See `App/Support/DebugBridge.swift`.

## Privacy

To look up lyrics, the app sends the playing song's name, artist and length to LRCLIB, and its
recording id to YouTube Music. Nothing else leaves the phone. Signing in to YouTube Music happens
on Google's own page inside the player.

Not affiliated with YouTube or Google. GPL-3.0, like the rest of this repository.
