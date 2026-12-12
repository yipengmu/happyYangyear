#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -z "${JAVA_HOME:-}" ]] && [[ "$(uname)" == Darwin ]]; then
  export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"
case "${1:-build}" in
  build) ./gradlew :app:assembleDebug ;;
  check) ./gradlew :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest ;;
  emulator)
    "$ANDROID_HOME/emulator/emulator" -avd "${2:-Pixel_10}" -no-snapshot-save -camera-front emulated -camera-back emulated
    ;;
  install)
    ./gradlew :app:assembleDebug
    if [[ -n "${2:-}" ]]; then "$ADB" -s "$2" install -r app/build/outputs/apk/debug/app-debug.apk;
    else "$ADB" -d install -r app/build/outputs/apk/debug/app-debug.apk; fi
    ;;
  run)
    if [[ -n "${2:-}" ]]; then "$ADB" -s "$2" shell am start -n com.happyyangyear/.MainActivity;
    else "$ADB" -d shell am start -n com.happyyangyear/.MainActivity; fi
    ;;
  verify)
    ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
    device="${2:-emulator-5554}"
    "$ADB" -s "$device" install -r app/build/outputs/apk/debug/app-debug.apk
    "$ADB" -s "$device" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    result="$("$ADB" -s "$device" shell am instrument -w com.happyyangyear.test/com.happyyangyear.LocalVerification)"
    echo "$result"
    [[ "$result" =~ OK\ \([0-9]+\ checks\) ]]
    ;;
  *) echo 'Usage: scripts/android.sh {build|check|emulator [AVD]|install [serial]|run [serial]|verify [serial]}' >&2; exit 2 ;;
esac
