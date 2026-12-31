#!/bin/bash
# Builds the iPhone app and drives a development build from the Mac.
#
#   ./run.sh build                 build and sign for the connected iPhone
#   ./run.sh install               install the build on the connected iPhone
#   ./run.sh launch [actions]      open the app on the iPhone (it must be unlocked)
#   ./run.sh send <actions>        send actions to the running app
#   ./run.sh js <label> '<script>' run a script in the player's page; the result goes to the log
#   ./run.sh log [n]               copy the app's log off the iPhone and print its last n lines
#   ./run.sh sim-build [nav|audio|legacy]  build for Xcode's iPhone simulator, with a CarPlay permission
#                                  (the simulator does not check it; real iPhones do); legacy is the
#                                  TrollStore variant: no tiles, runs from iOS 15
#   ./run.sh car-device <bundle id> [team id]
#                                  for an Apple developer account that holds the CarPlay navigation entitlement:
#                                  build the app with the full-screen car view for the connected iPhone, under a
#                                  bundle identifier of that account, and install it
#   ./run.sh trollstore            make build/trollstore/7x-Lyrics-TrollStore.tipa: the app for iOS 15 to 17.0
#                                  with the full-screen car view switched on, for iPhones with TrollStore
#   ./run.sh sim-run [nav|audio] [actions]   boot the simulator, install that build and open it
#   ./run.sh sim-send | sim-js | sim-log | sim-shot <name> | sim-off   the same helpers for the simulator
#
# Needs Xcode, an "Apple Development" certificate in the keychain (Xcode > Settings > Accounts),
# and idevice_id from the libimobiledevice tools (brew install libimobiledevice) to find the iPhone.
# Actions are understood by development builds only; see App/Support/DebugBridge.swift.
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="${SEVENX_OUT:-$HERE/build}"
BUNDLE=com.sevenxdevs.lyrics
APP="$OUT/products/Debug-iphoneos/SevenXLyrics.app"
mkdir -p "$OUT"
team() { security find-certificate -c "Apple Development" -p 2>/dev/null | openssl x509 -noout -subject 2>/dev/null | sed -E 's/.*OU ?= ?([A-Z0-9]{10}).*/\1/'; }
phone() { idevice_id -l 2>/dev/null | head -1; }
report() { echo "exit $1"; grep -E "error:|BUILD (SUCCEEDED|FAILED)" "$2" | sed -E "s|$HERE/||; s/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+/(email hidden)/g" | sort -u | head -30; }
case "$1" in
  build)
    xcodebuild -project "$HERE/SevenXLyrics.xcodeproj" -scheme SevenXLyrics -configuration Debug -destination "id=$(phone)" \
      -allowProvisioningUpdates -allowProvisioningDeviceRegistration DEVELOPMENT_TEAM="$(team)" \
      SYMROOT="$OUT/products" OBJROOT="$OUT/intermediates" build > "$OUT/build.log" 2>&1
    report $? "$OUT/build.log" ;;
  sim-build)
    KIND="${2:-nav}"; ENT="Config/CarPlayNavigation.entitlements"; [ "$KIND" = "audio" ] && ENT="Config/CarPlayAudio.entitlements"
    if [ "$KIND" = "legacy" ]; then
      python3 "$HERE/tools/legacy-project.py" >/dev/null
      xcodebuild -project "$HERE/SevenXLyricsLegacy.xcodeproj" -target SevenXLyrics -configuration Debug -sdk iphonesimulator \
        SYMROOT="$OUT/sim-$KIND" OBJROOT="$OUT/sim-$KIND-intermediates" ONLY_ACTIVE_ARCH=NO SEVENX_SIM_ENTITLEMENTS="$ENT" \
        IPHONEOS_DEPLOYMENT_TARGET=15.0 SWIFT_ACTIVE_COMPILATION_CONDITIONS="DEBUG LEGACY" build > "$OUT/sim-build.log" 2>&1
    else
      xcodebuild -project "$HERE/SevenXLyrics.xcodeproj" -scheme SevenXLyrics -configuration Debug -sdk iphonesimulator \
        -destination "generic/platform=iOS Simulator" SYMROOT="$OUT/sim-$KIND" OBJROOT="$OUT/sim-$KIND-intermediates" \
        ONLY_ACTIVE_ARCH=NO SEVENX_SIM_ENTITLEMENTS="$ENT" build > "$OUT/sim-build.log" 2>&1
    fi
    report $? "$OUT/sim-build.log"; echo "app: $OUT/sim-$KIND/Debug-iphonesimulator/SevenXLyrics.app" ;;
  car-device)
    # The full-screen car view on a real iPhone. Only works with a developer account to which Apple has granted the
    # CarPlay navigation entitlement; any other account's signing leaves the entitlement out and the build stops there.
    BID="$2"; [ -z "$BID" ] && { echo "usage: ./run.sh car-device <a bundle identifier of your account> [team id]"; exit 1; }
    python3 "$HERE/tools/legacy-project.py" >/dev/null
    xcodebuild -project "$HERE/SevenXLyricsLegacy.xcodeproj" -target SevenXLyrics -configuration Release -sdk iphoneos \
      -allowProvisioningUpdates -allowProvisioningDeviceRegistration DEVELOPMENT_TEAM="${3:-$(team)}" CODE_SIGN_STYLE=Automatic \
      PRODUCT_BUNDLE_IDENTIFIER="$BID" CODE_SIGN_ENTITLEMENTS="Config/CarPlayDevice.entitlements" IPHONEOS_DEPLOYMENT_TARGET=15.0 \
      SWIFT_ACTIVE_COMPILATION_CONDITIONS="LEGACY" SYMROOT="$OUT/car-device" OBJROOT="$OUT/car-device-intermediates" build > "$OUT/car-device.log" 2>&1
    report $? "$OUT/car-device.log"
    [ -d "$OUT/car-device/Release-iphoneos/SevenXLyrics.app" ] || exit 1
    xcrun devicectl device install app --device "$(phone)" "$OUT/car-device/Release-iphoneos/SevenXLyrics.app" 2>&1 | grep -vE "^\s*$" | tail -3 | cut -c1-160 ;;
  trollstore)
    # The app without the tiles extension, for iOS 15 and up, unsigned; then the car-screen permission is put
    # into an ad-hoc signature. TrollStore keeps the permissions an app is signed with; a normal install refuses them.
    T="$OUT/trollstore"; rm -rf "$T"; mkdir -p "$T/Payload"
    python3 "$HERE/tools/legacy-project.py" >/dev/null
    xcodebuild -project "$HERE/SevenXLyricsLegacy.xcodeproj" -target SevenXLyrics -configuration Release -sdk iphoneos \
      CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" DEVELOPMENT_TEAM="" IPHONEOS_DEPLOYMENT_TARGET=15.0 \
      SWIFT_ACTIVE_COMPILATION_CONDITIONS="LEGACY" SYMROOT="$T/products" OBJROOT="$T/intermediates" build > "$T/build.log" 2>&1
    report $? "$T/build.log"
    APP_T="$T/products/Release-iphoneos/SevenXLyrics.app"; [ -d "$APP_T" ] || exit 1
    cp -R "$APP_T" "$T/Payload/" && rm -rf "$T/Payload/SevenXLyrics.app/PlugIns"
    cat > "$T/entitlements.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>com.apple.developer.carplay-maps</key>
	<true/>
</dict>
</plist>
PLIST
    codesign -f -s - --entitlements "$T/entitlements.plist" --generate-entitlement-der "$T/Payload/SevenXLyrics.app" 2>/dev/null \
      && (cd "$T" && zip -qry "7x-Lyrics-TrollStore.tipa" Payload && rm -rf Payload) && echo "made: $T/7x-Lyrics-TrollStore.tipa" ;;
  sim-run)
    # Boots the simulated iPhone if needed, installs the simulator build and opens it.
    KIND="${2:-nav}"; SIM="${SEVENX_SIM:-iPhone 16}"
    xcrun simctl boot "$SIM" 2>&1 | grep -v "current state: Booted"; open -g -a Simulator; xcrun simctl bootstatus "$SIM" >/dev/null 2>&1
    xcrun simctl install booted "$OUT/sim-$KIND/Debug-iphonesimulator/SevenXLyrics.app" && \
      xcrun simctl launch --terminate-running-process booted "$BUNDLE" ${3:+--auto "$3"} 2>&1 | tail -1 ;;
  sim-send)
    D="$(xcrun simctl get_app_container booted "$BUNDLE" data 2>/dev/null)"; [ -z "$D" ] && { echo "the app is not installed in a running simulator"; exit 1; }
    printf '%s' "$2" > "$D/Documents/command.txt"; echo "sent: ${2:0:60}" ;;
  sim-js)
    "$0" sim-send "js:$2:$(printf '%s' "$3" | base64 | tr -d '\n')" >/dev/null; echo "script sent: $2" ;;
  sim-log)
    tail -n "${2:-40}" "$(xcrun simctl get_app_container booted "$BUNDLE" data)/Documents/app.log" ;;
  sim-shot)
    xcrun simctl io booted screenshot "$OUT/$2.png" >/dev/null 2>&1 && echo "$OUT/$2.png" ;;
  sim-off)
    xcrun simctl shutdown all 2>/dev/null; osascript -e 'quit app "Simulator"' 2>/dev/null; echo "simulator off" ;;
  install)
    xcrun devicectl device install app --device "$(phone)" "$APP" 2>&1 | grep -vE "^\s*$" | tail -3 | cut -c1-160 ;;
  launch)
    if [ -n "$2" ]; then set -- launch -- --auto "$2"; else set -- launch; fi
    xcrun devicectl device process launch --device "$(phone)" --terminate-existing "$BUNDLE" "${@:2}" 2>&1 | tail -2 | cut -c1-200 ;;
  send)
    printf '%s' "$2" > "$OUT/command.txt"
    xcrun devicectl device copy to --device "$(phone)" --domain-type appDataContainer --domain-identifier "$BUNDLE" \
      --source "$OUT/command.txt" --destination Documents/command.txt >/dev/null 2>&1; echo "sent: ${2:0:60}" ;;
  js)
    "$0" send "js:$2:$(printf '%s' "$3" | base64 | tr -d '\n')" >/dev/null; echo "script sent: $2" ;;
  log)
    rm -f "$OUT/app.log"
    xcrun devicectl device copy from --device "$(phone)" --domain-type appDataContainer --domain-identifier "$BUNDLE" \
      --source Documents/app.log --destination "$OUT/app.log" >/dev/null 2>&1
    tail -n "${2:-40}" "$OUT/app.log" ;;
  *) sed -n '2,17p' "$0" ;;
esac
