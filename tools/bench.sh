#!/bin/bash
# Repeatable performance run for 7x Lyrics on a connected phone with the DEBUG build installed.
#   tools/bench.sh [seconds] [draw]   (default 60; "draw" skips the lookups; set ANDROID_SERIAL to pick a device)
#   DRIFT=1|2|4 tries the moving background at full, half or quarter resolution.
#   GRAIN=0 turns off the grain that hides colour steps in the background.
#   DEPTH=16 draws in 16-bit colour, as the car screen did up to 0.0.9.
#   LOOK=light|dark measures that look (it sets the app's Car screen look; set it back afterwards).
# Drawing: the debug preview draws the demo song for [seconds] at two car sizes and reports
# time per frame by layer (milliseconds), frames per second, CPU and memory.
# Lookups: plays four fixed songs (muted, cache cleared for them) and reports how long each
# lookup took, how many network requests it made, and when the lyrics were ready.
SEC=${1:-60}
MODE=${2:-}
a() { adb ${ANDROID_SERIAL:+-s $ANDROID_SERIAL} "$@"; }
PKG=com.aalyrics.view
ACT=$PKG/com.aalyrics.car.RendererPreviewActivity
# A connected car screen (or the head unit emulator) runs its own copy of the app in the same
# process, which would be measured too. Android Auto also restarts it after the force-stop below.
car_connected() { a shell dumpsys activity services $PKG | grep -q "LegacyCarService c:com.google.android.projection.gearhead"; }
if car_connected; then
  echo "A car screen or the head unit emulator is connected. Disconnect it and run again." >&2
  exit 1
fi
echo "== drawing ($SEC s each, demo song, karaoke on)"
for size in "800 400" "1920 720"; do
  set -- $size
  a shell "run-as $PKG sh -c 'mkdir -p files; echo en > files/demo; rm -f files/bench.txt'"
  echo "battery_temp=$(a shell dumpsys battery | grep -oE "temperature: [0-9]+" | grep -oE "[0-9]+")"
  a shell am force-stop $PKG
  a shell am start -n $ACT --ei w $1 --ei h $2 --ei dpi 160 --ei bench $SEC ${DRIFT:+--ei drift $DRIFT} ${GRAIN:+--ei grain $GRAIN} ${DEPTH:+--ei depth $DEPTH} ${LOOK:+--es theme $LOOK} >/dev/null
  sleep $((SEC + 6))
  a shell "run-as $PKG cat files/bench.txt"
  car_connected && echo "WARNING: a car screen connected during this run; its drawing is included above."
done
a shell "run-as $PKG rm -f files/demo files/bench.txt"
a shell am force-stop $PKG
[ "$MODE" = "draw" ] && exit 0

echo "== lookups (cold, muted)"
a shell "run-as $PKG sh -c 'cp files/missing_lyrics.json files/missing.benchbak 2>/dev/null'"
VOL=$(a shell cmd media_session volume --stream 3 --get 2>/dev/null | grep -oE "volume is [0-9]+" | grep -oE "[0-9]+")
a shell cmd media_session volume --stream 3 --set 0 >/dev/null 2>&1
a shell am start -n $PKG/com.aalyrics.MainActivity >/dev/null 2>&1
sleep 3
while IFS='|' read -r ID TITLE ARTIST; do
  KEY=$(python3 -c "import hashlib,sys; print(hashlib.sha1((sys.argv[1].lower()+'|'+sys.argv[2].lower()).encode()).hexdigest())" "$TITLE" "$ARTIST")
  a shell "run-as $PKG rm -f files/lyrics/$KEY.json files/lyrics/$KEY.yt.json files/lyrics/$KEY.gn.json" </dev/null
  a logcat -c </dev/null
  a shell "am start -a android.intent.action.VIEW -d 'https://music.youtube.com/watch?v=$ID' -p com.google.android.apps.youtube.music" >/dev/null 2>&1 </dev/null
  sleep 18
  echo "$TITLE: $(a logcat -d -s LyricsPerf </dev/null | grep -o 'lookup .*' | head -1)"
done <<'SONGS'
ALsvdSA9tOU|Viva La Vida|Coldplay
yctUAxOE5nk|Qadar - قەدەر|Zakaria Abdulla
bky_Rvu_AXA|Gul|Aziz Waisi
OwMg7vwpyXo|Hanasay Ashqan (feat. Tara Jaff)|Adnan Karim
SONGS
a shell input keyevent KEYCODE_MEDIA_PAUSE
a shell cmd media_session volume --stream 3 --set ${VOL:-10} >/dev/null 2>&1
# The test songs must not stay in the user's "songs without lyrics" list.
a shell "run-as $PKG sh -c 'if [ -f files/missing.benchbak ]; then mv -f files/missing.benchbak files/missing_lyrics.json; else rm -f files/missing_lyrics.json; fi'"
