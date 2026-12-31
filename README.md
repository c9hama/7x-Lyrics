<p align="center">
  <img src="docs/brand/7x-lyrics-icon.svg" width="140" height="140" alt="7x Lyrics icon">
</p>

<h1 align="center">7x Lyrics</h1>

<p align="center">
  <b>Synced lyrics on your Android Auto car screen.</b><br>
  7x Lyrics follows YouTube Music or Spotify on your phone and shows the words in your car, in time with the song.<br>
  Light by day, dark at night, and right to left for Arabic and Kurdish.
</p>

<p align="center">
  <a href="https://github.com/c9hama/7x-Lyrics/releases/latest"><img src="https://img.shields.io/github/v/release/c9hama/7x-Lyrics?style=flat&color=F5A524&label=release" alt="Latest release"></a>
  <a href="https://github.com/c9hama/7x-Lyrics/releases"><img src="https://img.shields.io/github/downloads/c9hama/7x-Lyrics/total?style=flat&color=F5A524&label=downloads" alt="Downloads"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat&logo=android&logoColor=white" alt="Android 8.0 or later">
  <img src="https://img.shields.io/badge/Android%20Auto-car%20screen-14213D?style=flat" alt="For the Android Auto car screen">
  <img src="https://img.shields.io/badge/YouTube%20Music-follows-ff0000?style=flat&logo=youtubemusic&logoColor=white" alt="Follows YouTube Music">
  <img src="https://img.shields.io/badge/Spotify-follows-1db954?style=flat&logo=spotify&logoColor=white" alt="Follows Spotify">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue?style=flat" alt="GPL-3.0 license"></a>
</p>

<p align="center">
  <a href="https://github.com/c9hama/7x-Lyrics/releases/latest"><b>Download 7x Lyrics</b></a>
  &nbsp;·&nbsp;
  <a href="#features">Features</a>
  &nbsp;·&nbsp;
  <a href="#screenshots">Screenshots</a>
  &nbsp;·&nbsp;
  <a href="#install">Install</a>
  &nbsp;·&nbsp;
  <a href="#where-the-lyrics-come-from">Lyrics</a>
  &nbsp;·&nbsp;
  <a href="#car-screens">Car screens</a>
  &nbsp;·&nbsp;
  <a href="#build-from-source">Build</a>
  &nbsp;·&nbsp;
  <a href="docs/troubleshooting.md">Troubleshooting</a>
</p>

<p align="center">
  <img src="docs/screenshots/day-night.gif" width="800" alt="The car screen changing between its dark and light looks: the line being sung is large, the album cover fills the right side, and the player's buttons sit underneath">
</p>

<p align="center"><sub>The pictures on this page use made-up demo songs and generated covers, so no real lyrics or artwork live in this repository.</sub></p>

## Why 7x Lyrics

Android Auto shows a song's title and cover, but never its words. 7x Lyrics adds them: it reads what YouTube Music or Spotify is playing, finds lyrics timed to that recording, and draws them on the car screen with the line being sung large enough to read at a glance. The player's own buttons sit underneath, and on wide screens Android Auto places the lyrics beside your map. It's free and open source, with no account, no ads and no tracking.

## Features

### On the car screen

- **The sung line, big and bright.** The lines around it shrink and fade into the album cover's colours, and everything glides in time with the song.
- **Light by day, dark at night.** **Auto** follows Android Auto's own day and night, the signal your map uses, so the two switch together. Or keep it **Light** or **Dark**.
- **The cover as the side.** On wide screens the album cover fills the right side and fades into the lyrics. Switch it off for a small square cover.
- **Beside your map.** Wide screens show 7x Lyrics next to your navigation app, and on Android Auto's newer look it floats over the map as a rounded card. See [Car screens](#car-screens).
- **Right to left.** Arabic, Kurdish and other right-to-left lyrics align to the right, and the highlight fills from the right.
- **Karaoke highlight** that sweeps across the line being sung, if you want it.

### Made for driving

- **Touch a line to jump to it.** Drag to read ahead or back; the view returns to the sung line after a few seconds.
- **The player's own buttons.** Like, dislike, shuffle, previous, play or pause, next and repeat press YouTube Music's or Spotify's own controls, so likes and modes are saved there. Tap the wavy progress bar to seek.
- **Ready before the tunnel.** Lyrics for the next 5 songs in your queue are fetched ahead, so they keep working where there's no signal.
- **Loading, not paused.** While a song loads or the internet drops, the play button spins and says *Loading…* or *Waiting for internet…*, where the player itself only reports "paused".
- **♪ in the breaks.** Intros and instrumental parts show a note, found automatically when the lyrics don't mark them.
- **Works with the phone locked**, and respects Android's "Remove animations".

### Lyrics you can fix

- **Timing.** A beat early or late? Shift a song in quarter-second steps from the car, or every song at once from the phone, for a car whose sound is delayed.
- **Other lyrics.** Wrong words or the wrong version? Step through every version found, or show none. Your choice is remembered for that song.
- **Sync it yourself.** For songs nobody has synced: press Start and tap once as each line begins. Pasted `.lrc` lyrics keep their timestamps, and single lines can be fixed later.
- **Share to LRCLIB.** Publish what you synced to the open lyrics database, so other people and other apps get it too. Nothing is sent unless you tap **Publish**.
- **Missing lyrics.** The songs you played that had no synced lyrics, most played first.

### On the phone

- **Home** says in one line whether your car is ready, and shows a live miniature of the car screen, drawn by the same code as in the car. Its buttons control the music, and the lyric tools for the song sit under it.
- **Settings** holds the look, lyrics size, karaoke highlight, moving background, cover as the side and floating card, with a small live preview that changes as you tap.
- **Updates inside the app.** A daily check, a notification and a one-tap update that keeps the app visible in your car.
- **Light or dark** with your phone.

### Experimental

- **Video.** A button beside the song opens a YouTube search for it on the car screen: an ad-free [Invidious](https://invidious.io) server first, and YouTube with ads muted and skipped as the fallback. The music pauses while you watch and resumes when you go back to the lyrics.
- **7x Browser.** The same install adds a second app to the car: a web browser that blocks ad and tracker domains, with a car keyboard in English, Arabic and Kurdish, voice search, and typing from your phone.

## Screenshots

**On the car screen**

<table>
  <tr>
    <td width="50%" valign="top"><img src="docs/screenshots/lyrics-view.png" alt="The dark look: lyrics on the left, the album cover filling the right side"><br><sub>The dark look, with the cover as the side</sub></td>
    <td width="50%" valign="top"><img src="docs/screenshots/day-look.png" alt="The light look for daytime: dark lyrics on a bright wash of the cover's colour"><br><sub>The light look, by day</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="docs/screenshots/rtl-arabic.png" alt="Arabic lyrics aligned to the right, with the song's name in Arabic"><br><sub>Right-to-left lyrics</sub></td>
    <td width="50%" valign="top"><img src="docs/screenshots/timing-adjust.png" alt="The karaoke highlight partway through a line, a small square cover, and a notice offering to adjust the timing"><br><sub>Karaoke highlight, the small square cover and the timing notice</sub></td>
  </tr>
</table>

<p align="center">
  <img src="docs/screenshots/demo.gif" width="640" alt="Lyrics scrolling in time with a song on an 800×480 car screen"><br>
  <sub>The lyrics in motion on an 800×480 screen, recorded on an earlier version with the small square cover</sub>
</p>

**On the phone**

<table>
  <tr>
    <td width="25%" valign="top"><img src="docs/screenshots/phone-home.png" alt="Home on the phone: Ready for your car, a live miniature of the car screen with a song playing, and tiles for Other version, Sync it yourself and Missing lyrics"><br><sub>Home, with the live miniature of the car screen</sub></td>
    <td width="25%" valign="top"><img src="docs/screenshots/phone-settings.png" alt="Settings on the phone: a live preview of the car screen above the Look, Lyrics size and Karaoke highlight settings"><br><sub>Settings, with a live preview</sub></td>
    <td width="25%" valign="top"><img src="docs/screenshots/phone-home-light.png" alt="Home in the light appearance, with the car screen's light look in the miniature"><br><sub>Light with your phone, and the light look</sub></td>
    <td width="25%" valign="top"><img src="docs/screenshots/phone-home-rtl.png" alt="Home while an Arabic song plays: right-to-left lyrics in the miniature, and the page tinted with the cover's colour"><br><sub>A right-to-left song, tinted by its cover</sub></td>
  </tr>
</table>

## Install

1. Download the **7x Lyrics** `.apk` from the [latest release](https://github.com/c9hama/7x-Lyrics/releases/latest) and install it on your phone (Android 8.0 or newer).
2. Open 7x Lyrics and tap **Allow notification access**. It's used only to see what YouTube Music or Spotify is playing.
3. Tap **Install for Android Auto**, then **Update** on Android's screen. Without this step your car hides the app.
4. In Android Auto's settings, tap **Version** about 10 times, then **⋮ → Developer settings**, and turn on **Unknown sources**.
5. Connect to the car and open **7x Lyrics** or **7x Browser** from the app grid.

After that 7x Lyrics keeps itself up to date: it checks GitHub once a day, notifies you, and **Update** installs the new version the same way as step 3, so the car keeps showing the app. You can also follow releases with [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/c9hama/7x-Lyrics); if you install a version by hand, repeat step 3.

### Car doesn't show 7x Lyrics

Real cars only show a sideloaded car app when Android recorded the **Play Store** as its installer. Step 3 asks Android for exactly that, but some phones ignore the request: reported so far on Samsung (Galaxy S24), Xiaomi HyperOS (Poco F6) and Pixel on Android 17. **Settings → Android Auto** in the phone app tells you which installer was recorded. If it isn't the Play Store, use one of these:

| Fix | What to do |
| --- | --- |
| Shizuku, no computer | Install [Shizuku](https://shizuku.rikka.app/) and start it with wireless debugging, then tap **Install for Android Auto** again and allow 7x Lyrics in Shizuku's prompt |
| adb, with a computer | `adb install -i com.android.vending -r 7x-Lyrics-0.0.11.apk` |

Then reconnect to the car. The full guide, with a third route and the other things to check, is in [Troubleshooting](docs/troubleshooting.md#car-doesnt-show-7x-lyrics).

## Where the lyrics come from

7x Lyrics tries these in order and takes the first that has the song:

| Order | Source | What it gives |
| --- | --- | --- |
| 1 | You | The lyrics you synced yourself, or the version you picked with **Other lyrics** |
| 2 | YouTube Music | Synced lyrics for the recording that's playing. The same song is often listed several times there, under other spellings, scripts or albums, and only some entries carry lyrics, so the others are checked too |
| 3 | [LRCLIB](https://lrclib.net) | Synced lyrics from the open lyrics database |
| 4 | Text without timing | From YouTube Music, LRCLIB or [Genius](https://genius.com), when nobody has synced the song. The car scrolls it along with the song, marked "Unsynced lyrics" |

- **The version follows the song's length** as it actually plays, so a live cut or a longer album version doesn't get another recording's timing.
- **Synced always wins over plain text.** When only another version is synced, its lyrics are used and a notice offers to adjust the timing.
- **Spotify gets the same sources.** Lyrics are looked up by title, artist and length, not taken from Spotify. Adverts and podcast episodes are skipped.

<a name="wide-screens-lyrics-next-to-your-map"></a>

## Car screens

Android Auto decides how much of the screen an app gets, and 7x Lyrics lays itself out to fit. A panel clearly wider than tall gets the lyrics on the left and the cover on the right; a panel close to square gets a stacked layout, with the song on top, the lyrics in the middle and the controls underneath.

| Screen | Typical cars | 7x Lyrics opens | Layout |
| --- | --- | --- | --- |
| 800×480 | Older 6 to 7 inch units | Full screen | Lyrics and cover |
| 1024×600 | 7 inch aftermarket | Full screen | Lyrics and cover |
| 1280×480 | Wide budget units | Beside the map | Lyrics and cover |
| 1280×720 | 7 to 9 inch factory screens | Beside the map | Stacked |
| 1920×720 | 10 to 12 inch wide screens, such as the 2024–25 Toyota Corolla | Beside the map | Lyrics and cover |
| 1920×1080 | 10 inch and larger, full HD | Beside the map | Stacked |

Measured with Google's Desktop Head Unit. Portrait screens and 2560×1080 couldn't be tested. Why a navigation app such as Waze can go full screen and 7x Lyrics can't, how the floating card works on Android Auto's newer look, and how much room the cover takes are in [Car screens](docs/car-screens.md).

## Permissions

| Permission | What it's for |
| --- | --- |
| Notification access | Seeing what YouTube Music or Spotify is playing: the song, its position and the player's buttons. 7x Lyrics doesn't read your notifications |
| Notifications | Telling you a new version is out, and the reply box for typing into 7x Browser from your phone |
| Install apps | **Install for Android Auto** and the one-tap update |
| Microphone | Voice search in 7x Browser. Asked the first time you use it |
| Internet | Looking up lyrics, checking for updates, Video and 7x Browser |
| Running while on the car screen | Keeping the lyrics responsive while they're shown in the car |
| Shizuku (optional) | Installing with the Play Store recorded as installer, on phones that ignore the normal request |

## Privacy

7x Lyrics has no account, no ads, no analytics and no crash reporting. Your settings, the lyrics you synced, the lyrics cache and the last error log stay on your phone. Only these leave it over the internet:

- **Lyric lookups.** The title, artist and length of the song that's playing and the next few in your queue go to YouTube Music's lyrics service, LRCLIB and, for plain text, Genius. No sign-in is involved. A LyricsTranslate page is fetched only when you paste its link.
- **Update checks** to GitHub, once a day. Switch them off in **Settings → Updates**.
- **Share to LRCLIB**, only for the lyrics you choose to publish.
- **Video and 7x Browser** load the pages you open, like any browser, and the video search goes to an Invidious server or YouTube.

## Good to know

- **Lyrics early or late?** On the car screen tap **Lyrics → Timing**. If every song is off by the same amount, set **Timing for all songs** on the phone instead.
- **Wrong lyrics?** On the car screen, **Lyrics → Other lyrics** steps through the other versions found.
- **Lyrics stay dark by day?** The **Auto** look follows Android Auto's own Day/Night setting. If that is fixed to Night, set it to Automatic, or choose **Light** in 7x Lyrics.
- **Black edges around the lyrics?** Turn off **Floating card** in the phone app's Settings.
- **Your car screen changed after an update?** From 0.0.11 the light look by day and the cover as the side are on by default. Both have a switch in Settings.
- **Spotify** was tested with Premium. Spotify Free and podcasts are untested.
- **Most testing happens on Google's Desktop Head Unit**, an emulator, so reports from real cars are very welcome in [Discussions](https://github.com/c9hama/7x-Lyrics/discussions).
- **7x Lyrics is independent.** It isn't affiliated with or endorsed by Google, YouTube, Spotify or any lyrics provider. YouTube Music's lyrics come from an unofficial API and the Android Auto SDK is unreleased, so a change on their side can break either. Android Auto and YouTube Music are trademarks of Google LLC, and Spotify is a trademark of Spotify AB.

## How it works

- **Now playing.** 7x Lyrics reads the playing app's media session through notification access: title, artist, position and controls.
- **Car screen.** Real cars hide sideloaded Car App Library apps, so the car screen runs as a legacy Android Auto projection app on the unreleased Android Auto SDK, the approach [Fermata Auto](https://github.com/AndreyPavlenko/Fermata) uses, and draws every frame itself.
- **Install for Android Auto** reinstalls the app's own APK with the Play Store recorded as installer, the method AAAD uses, which is what real cars check.

More detail, the code map and the measurements are in [Development](docs/development.md) and [Performance](docs/performance.md).

## iPhone and CarPlay (early, help wanted)

An iPhone version is in the [`ios`](ios/) folder: YouTube Music's web player with the same synced lyrics, and a full-screen lyrics view for CarPlay.

<p align="center">
  <img src="ios/docs/carplay-demo.gif" alt="The full-screen lyrics view on a simulated CarPlay screen, playing a made-up demo song" width="560">
</p>

That view runs in Xcode's simulator only. A real iPhone gives an app its own car screen only when Apple has granted it a CarPlay entitlement, and this app has none. If you use TrollStore with CarPlay, or know CarPlay entitlements, please say so in [this discussion](https://github.com/c9hama/7x-Lyrics/discussions/5).

## Build from source

You need JDK 17 or newer and the Android SDK.

```bash
git clone https://github.com/c9hama/7x-Lyrics.git
cd 7x-Lyrics
tools/fetch-aauto.sh        # downloads the Android Auto SDK (aauto.aar), which isn't stored in git
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

To test without a car, run Google's Desktop Head Unit at your car's resolution; the profiles are in `tools/dhu/`. It shows sideloaded apps that real cars hide, so always confirm in a car. See [Development](docs/development.md).

## Contributing

Bug reports, missing-lyrics reports and ideas are welcome in [Issues](https://github.com/c9hama/7x-Lyrics/issues) and [Discussions](https://github.com/c9hama/7x-Lyrics/discussions). Pull requests too; please open an issue first for bigger changes.

## Author

7x Lyrics is made by **[7X Devs](https://7xdevs.com)** ([@c9hama](https://github.com/c9hama)) · support@7xdevs.com

Thanks to [@deffan10](https://github.com/c9hama/7x-Lyrics/discussions/3) and [@4jchen](https://github.com/c9hama/7x-Lyrics/issues/4), who found the install routes that make the app appear on phones that ignore the normal request.

## License

7x Lyrics is released under the [GPL-3.0](LICENSE) license. The Android Auto SDK (`aauto.aar`) isn't part of this repository and keeps its own terms.
