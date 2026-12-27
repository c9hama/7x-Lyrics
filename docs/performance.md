# Performance

Measured with `tools/bench.sh` on a phone with the debug build (Galaxy S26 Ultra, Android 17).
The debug preview draws the built-in demo song for 60 seconds at two car sizes, with the karaoke
highlight and the moving background on, and reports time per frame by layer, CPU and memory.

**Close the head unit (or unplug the car) first.** While one is connected, Android Auto runs the
app's car screen in the same process and restarts it after a force-stop, so two copies draw and
both are counted. The script refuses to run in that case.

    tools/bench.sh 60 draw          # drawing only
    tools/bench.sh 60               # drawing, then four cold lyric lookups (plays four songs)
    DRIFT=1 tools/bench.sh 60 draw  # moving background at full (1), half (2) or quarter (4) resolution

## Drawing in 16-bit colour: 0.0.9 against the working tree (2026-12-26)

One 60-second run each, head unit closed. 0.0.9 was run twice, first and last, and its CPU figures
repeated within half a point (28.8 / 28.7 and 50.3 / 50.7), so differences of a point or more are real.

| 800×400 | 0.0.9 | Now, quarter | Now, half | Now, full |
| --- | --- | --- | --- | --- |
| CPU (share of one core) | 28.8% | 21.5% | 23.3% | 25.9% |
| Frame time, average | 7.16 ms | 2.58 ms | 2.50 ms | 2.39 ms |
| Frame time, slowest 5% | 17.46 ms | 4.03 ms | 3.94 ms | 3.86 ms |
| Frames drawn per second | 53.3 | 39.5 | 39.6 | 39.7 |
| Full redraws | 75% | 48% | 49% | 50% |
| Memory | 91 MB | 92 MB | 92 MB | 90 MB |
| Background composition (own thread) | on the drawing thread | 11.4 ms | 14.0 ms | 16.6 ms |

| 1920×720 | 0.0.9 | Now, quarter | Now, half | Now, full |
| --- | --- | --- | --- | --- |
| CPU (share of one core) | 50.3% | 37.6% | 40.1% | 39.9% |
| Frame time, average | 11.97 ms | 5.71 ms | 5.35 ms | 5.03 ms |
| Frame time, slowest 5% | 41.89 ms | 11.08 ms | 11.00 ms | 11.01 ms |
| Frames drawn per second | 44.0 | 35.6 | 37.9 | 38.2 |
| Full redraws | 80% | 48% | 45% | 45% |
| Memory | 100 MB | 105 MB | 105 MB | 103 MB |
| Background composition (own thread) | on the drawing thread | 30.0 ms | 36.6 ms | 39.1 ms |

"Quarter", "half" and "full" are the resolution the moving background is composed at. 0.0.9
composes it at quarter resolution on the drawing thread, 8 times a second.

Pictures taken straight from the app at 800×400 showed no visible difference between quarter,
half and full: the background is a heavily blurred 160-pixel copy of the cover, so it carries no
fine detail at any of them.

## Lyric lookups

Cold lookups (cache cleared) of four fixed songs, one run each, so network noise applies. These
were taken with the head unit connected; lookups are network-bound, so that should matter little.

| Lyrics ready after the song changed | 0.0.9 | Now |
| --- | --- | --- |
| Viva La Vida (first entry has lyrics) | 3.1 s, 3 requests | 1.7 s, 4 requests |
| Qadar - قەدەر (lyrics on a twin entry) | 4.7 s, 8 requests | 3.0 s, 16 requests |
| Gul (nothing found) | 9.2 s, 11 requests | 1.9 s, 11 requests |
| Hanasay Ashqan (text only) | 4.4 s, 6 requests | 1.1 s, 6 requests |

## What changed since 0.0.9

- Easing frames after a line change are paced to 60 a second instead of drawn back to back, and
  stop once the remaining movement is under 1%.
- The moving background is composed on its own thread; the drawing thread only copies the latest
  finished picture. Each new picture causes one full redraw.
- On screens above 600,000 pixels the background is recomposed 5 times a second instead of 8.
- Data updates that change nothing visible no longer force a full redraw.
- YouTube Music and LRCLIB are asked at the same time; a song's further YouTube Music entries are
  fetched three at a time; a complete song starts its lookup after 0.12 s instead of 0.4 s; queued
  songs fetch a second entry ahead.

## Discarded numbers

Every drawing figure recorded earlier on 2026-12-26 was taken with the head unit connected, so
two copies of the app were drawing. Those figures are not comparable with the tables above and
have been removed.

## Colour depth and grain

Up to 0.0.9 the legacy car screen drew in 16-bit colour, because a `SurfaceView` defaults to
RGB_565. In a dark, smooth background that left a handful of shades (3 of red, 6 of green and 6
of blue in one test patch), which showed as tinted patches. The working tree asks for 32-bit
colour (RGBX_8888) and adds 0 to 2 shades of fixed fine grain to the background; the same patch
then held 292 distinct colours instead of 17.

The tables above were all measured in 16-bit colour. Three more runs (60 seconds each, head unit
closed, background at quarter resolution, which is the setting kept):

| 800×400 | 16-bit, no grain | 32-bit, no grain | 32-bit with grain (kept) |
| --- | --- | --- | --- |
| CPU (share of one core) | 22.0% | 19.7% | 19.7% |
| Frame time, average | 2.57 ms | 1.97 ms | 1.95 ms |
| Frame time, slowest 5% | 3.97 ms | 2.94 ms | 2.91 ms |
| Background composition | 11.9 ms | 11.8 ms | 11.8 ms |
| Memory | 93 MB | 92 MB | 91 MB |

| 1920×720 | 16-bit, no grain | 32-bit, no grain | 32-bit with grain (kept) |
| --- | --- | --- | --- |
| CPU (share of one core) | 38.7% | 33.3% | 32.6% |
| Frame time, average | 5.75 ms | 3.72 ms | 3.70 ms |
| Frame time, slowest 5% | 11.06 ms | 7.03 ms | 7.07 ms |
| Background composition | 32.2 ms | 33.6 ms | 32.7 ms |
| Memory | 103 MB | 105 MB | 105 MB |

32-bit colour is cheaper than 16-bit here: every drawing step no longer converts to 16-bit. The
grain costs nothing measurable. The first column repeats the "Now, quarter" run above and landed
within about a point of it (21.5% and 37.6%).

## Result against 0.0.9

| | 0.0.9 | Working tree |
| --- | --- | --- |
| CPU, 800×400 | 28.8% | 19.7% |
| CPU, 1920×720 | 50.3% | 32.6% |
| Slowest 5% of frames, 800×400 | 17.5 ms | 2.9 ms |
| Slowest 5% of frames, 1920×720 | 41.9 ms | 7.1 ms |
| Memory, 800×400 | 91 MB | 91 MB |
| Memory, 1920×720 | 100 MB | 105 MB |

`DEPTH=16` and `GRAIN=0` on `tools/bench.sh` give the old behaviour to compare.

## Light look (after 0.0.10)

The light look draws the same way as the dark one (other colours, a white wash where the dark
look has a dark one), so it should cost the same. Measured on 2026-12-27, head unit closed:

| 60 s each, one run | Dark | Light |
| --- | --- | --- |
| CPU, 800x400 | 18.9% | 20.8% |
| CPU, 1920x720 | 34.7% | 34.9% |
| Slowest 5% of frames, 800x400 | 3.0 ms | 3.1 ms |
| Slowest 5% of frames, 1920x720 | 7.2 ms | 7.2 ms |

A repeat in the other order gave 20.3% and 20.4% at 800x400, and 34.7% and 33.8% at 1920x720.

Against 0.0.10 itself (dark look, 1920x720, 30 s runs, the two builds alternated three times):
0.0.10 used 28.6%, 31.8% and 32.4%; this build 27.7%, 29.4% and 32.7%. No difference that these
runs can show. Run-to-run variation that day was about 4 points, much more than the day before:
how long each background composition takes depends on which core the phone gives its thread
(16 to 32 ms for the same code), so compare builds by alternating them, never by single runs.

