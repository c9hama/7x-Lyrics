# Car screens

[← Back to the README](../README.md)

Android Auto decides how much of the screen an app gets. 7x Lyrics only receives that area and lays itself out to fit.

- [Two layouts](#two-layouts)
- [Wide screens: lyrics next to your map](#wide-screens-lyrics-next-to-your-map)
- [Android Auto's newer look: the floating card](#android-autos-newer-look-the-floating-card)
- [The cover as the side](#the-cover-as-the-side)
- [Why Waze can be full screen and 7x Lyrics can't](#why-waze-can-be-full-screen-and-7x-lyrics-cant)

## Two layouts

| Layout | When | What you see |
| --- | --- | --- |
| Lyrics and cover | The area is clearly wider than tall | Lyrics and controls on the left, the cover and the song's name on the right |
| Stacked | The area is close to square | The song on top, lyrics in the middle, controls underneath. The controls shrink a little rather than drop buttons, so like, dislike, shuffle and repeat stay available |

## Wide screens: lyrics next to your map

On a wide car screen, 7x Lyrics opens in a large panel with your navigation app (Waze, Google Maps) in a smaller panel beside it, so you can follow the road and the song at the same time.

This is Android Auto's own wide-screen layout, not something 7x Lyrics draws. When the screen is wide enough, Android Auto splits it: the app you open gets the main panel, and a column beside it keeps a card from your navigation app, and sometimes the media player.

Measured with Google's Desktop Head Unit:

| Screen | Typical cars | 7x Lyrics opens | Its area | Layout |
| --- | --- | --- | --- | --- |
| 800×480 | Older 6 to 7 inch units | Full screen | 800×400 | Lyrics and cover |
| 1024×600 | 7 inch aftermarket | Full screen | 1024×520 | Lyrics and cover |
| 1280×480 | Wide budget units | Split, next to the map | 770×460 | Lyrics and cover |
| 1280×720 | 7 to 9 inch factory screens | Split | 770×700 | Stacked |
| 1920×720 | 10 to 12 inch wide screens, such as the 2024–25 Toyota Corolla | Split | Wide panel | Lyrics and cover |
| 1920×1080 | 10 inch and larger, full HD | Split | 1155×1050 | Stacked |

Portrait screens and 2560×1080 couldn't be tested: the Desktop Head Unit either doesn't offer them or doesn't accept touches in portrait.

On narrower screens, about 1024 pixels wide or less, Android Auto shows one app at a time, so 7x Lyrics fills the screen.

## Android Auto's newer look: the floating card

Some phones have a newer Android Auto look that draws the map across the whole screen and floats apps over it. There 7x Lyrics becomes a floating card too: a margin, rounded corners like the app rail's, a soft shadow, and the map visible around it.

- It switches on by itself only where Android Auto shows the map behind apps. Everywhere else nothing changes.
- Having the newer look doesn't depend on the Android Auto version alone: in testing, two phones on the same version differed.
- Android Auto still decides the card's place and size. An app can't ask to be see-through over the map or to take more room.
- If a car shows black edges instead of the map, turn off **Floating card** in the phone app's Settings.

So far this has been checked on the Desktop Head Unit with one phone that has the newer look, not in a real car.

## The cover as the side

With **Cover as the side** on, the lyrics-and-cover layout fills its right side with the album cover from top to bottom and fades it into the cover-coloured background of the lyrics. The song's name and the **Video** and **Lyrics** buttons sit on it.

| Area's shape | Cover's share of the width | The picture has faded out by |
| --- | --- | --- |
| Up to about 1.7 times wider than tall, such as the Corolla's panel | A third | 57% of the width |
| 2 times wider than tall or more, such as 800×400 | 30% | 37% of the width |
| In between | Between the two | Between the two |

A short, wide area gets the smaller cover and the shorter fade so the lyrics keep a clean background.

- Between songs the old cover stays until the new one arrives, then the two mix.
- Black bars above and below a cover, as on covers taken from a video frame, are trimmed first.
- The stacked layout isn't affected.
- Turn the setting off for a small square cover instead.

## Why Waze can be full screen and 7x Lyrics can't

Android Auto treats navigation apps specially. A navigation app such as Waze or Google Maps owns the map: Android Auto can show it full screen, or shrink it into the side card while you use another app. Every other kind of app, including music, messaging and 7x Lyrics, gets the main panel, with the navigation card beside it on wide screens. Android Auto decides this from the app's category, and apps can't ask for more space.

7x Lyrics could only get the navigation treatment by declaring itself a navigation app, which it doesn't do on purpose:

- The legacy projection app type that real cars allow for sideloaded apps has no navigation category. The Car App Library's navigation category exists, but real cars hide sideloaded Car App Library apps.
- Android Auto keeps one active navigation app. As a navigation app, 7x Lyrics would compete with Waze or Google Maps instead of sitting next to them.

So on wide screens you get both at once: lyrics in the big panel, your map beside it.
