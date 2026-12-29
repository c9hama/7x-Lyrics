# Troubleshooting

[← Back to the README](../README.md)

- [Car doesn't show 7x Lyrics](#car-doesnt-show-7x-lyrics)
- [Lyrics are early or late](#lyrics-are-early-or-late)
- [Wrong lyrics, or none](#wrong-lyrics-or-none)
- [The lyrics stay dark by day](#the-lyrics-stay-dark-by-day)
- [Black edges around the lyrics](#black-edges-around-the-lyrics)
- [Still stuck](#still-stuck)

## Car doesn't show 7x Lyrics

Real cars only show sideloaded car apps when Android records the **Play Store** as the app's installer. **Install for Android Auto** asks Android for exactly that, but some phones ignore the request. Reported so far: Samsung (Galaxy S24), Xiaomi HyperOS (Poco F6, Android 16) and Pixel on Android 17.

### Check which installer was recorded

In the phone app, **Settings → Android Auto** shows it under the **Install for Android Auto** button. Or, with a computer and `adb`:

```sh
adb shell dumpsys package com.aalyrics.view | grep installerPackageName
```

`installerPackageName=com.android.vending` is what the car needs. Anything else, usually `com.google.android.packageinstaller`, means the car will hide the app.

### Fix it

| Route | Needs | Steps |
| --- | --- | --- |
| Built in, with Shizuku | No computer. 7x Lyrics 0.0.8 or newer | Install [Shizuku](https://shizuku.rikka.app/) and start it with wireless debugging. Tap **Install for Android Auto** in 7x Lyrics and allow 7x Lyrics in Shizuku's prompt. The app reinstalls itself the way `adb` would, and its in-app updates do the same while Shizuku runs |
| Shizuku and KingInstaller | No computer | Install [Shizuku](https://shizuku.rikka.app/) and start it with wireless debugging. Install the 7x Lyrics APK with KingInstaller's **Shizuku** method, with the Play Store as installer. On a Galaxy S24 this worked where the classic method didn't (thanks to [@4jchen](https://github.com/c9hama/7x-Lyrics/issues/4)) |
| adb | A computer | Download the APK from [Releases](https://github.com/c9hama/7x-Lyrics/releases/latest), then run `adb install -i com.android.vending -r 7x-Lyrics-0.0.11.apk` with the name of the file you downloaded (thanks to [@deffan10](https://github.com/c9hama/7x-Lyrics/discussions/3)) |

Reconnect to the car afterwards.

**After an update.** Without Shizuku running, an update installed from inside the app goes through Android's installer again, so repeat the fix after updating. With Shizuku running, the built-in install handles it.

### Also check

- Android Auto's **Unknown sources** developer setting is on: Android Auto settings → tap **Version** about 10 times → **⋮ → Developer settings → Unknown sources**.
- On Samsung, **Auto Blocker** is off.

## Lyrics are early or late

- **One song.** On the car screen tap **Lyrics → Timing** and shift the lyrics in quarter-second steps. The shift is remembered for that song. A notice offers the same when the playing version's length doesn't match the lyrics.
- **Every song.** If all songs run early or late, for example because the car's sound is delayed, set **Timing for all songs** in the phone app's Settings, in tenths of a second. Each song can still be adjusted on its own.
- **The karaoke highlight** is estimated from each line's timing, so it can run slightly ahead of or behind the singing even when the lines are on time.

## Wrong lyrics, or none

- **Wrong words or wrong version.** On the car screen tap **Lyrics → Other lyrics**, or **Other version** on the phone's Home, to step through every version found on YouTube Music and LRCLIB, or to show none. Your choice is remembered for that song.
- **Text that scrolls but isn't timed.** Nobody has synced the song, so the car shows plain text marked "Unsynced lyrics".
- **Nothing found.** The song is added to **Missing lyrics** on the phone. Play it and use **Sync it yourself** to tap the lines in once.

## The lyrics stay dark by day

With the look on **Auto**, 7x Lyrics follows Android Auto's own day and night, the same signal the map uses. If Android Auto's **Day/Night mode for maps** is fixed to Night (or to Day), Auto stays with it. Set that to Automatic, or choose **Light** or **Dark** yourself: **Settings → Car screen → Look** on the phone, or **Lyrics → Look** on the car screen.

## Black edges around the lyrics

On Android Auto's newer look 7x Lyrics draws itself as a floating card with the map showing around it. If a car shows black edges around the card instead of the map, turn off **Floating card** in the phone app's Settings.

## Still stuck

Open a thread in [Discussions](https://github.com/c9hama/7x-Lyrics/discussions) or an [issue](https://github.com/c9hama/7x-Lyrics/issues), and include:

- your phone and its Android version
- your car, or head unit, and its screen size if you know it
- the 7x Lyrics version, shown under **Settings → Updates**
- for a missing app, the installer line from **Settings → Android Auto**
