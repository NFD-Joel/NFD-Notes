#!/usr/bin/env bash
# Installiert App und Tests auf dem Emulator, führt sie aus und holt die Bildschirmfotos.
set -uo pipefail
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
# Hängt der Startbildschirm des Emulators, soll das keine Tests verdecken.
adb shell settings put global hide_error_dialogs 1
adb shell am instrument -w com.xaytag.notes.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt | sed 's/^/RESULT /'
mkdir -p shots
adb exec-out run-as com.xaytag.notes tar c -C files shots 2>/dev/null | tar x -C . || true
adb logcat -d -s AndroidRuntime:E NFD:E > shots/log.txt
sed "s/^/RESULT LOG /" shots/log.txt | head -60
cp result.txt shots/
# Tempo: Kaltstart und Scrollen mit 600 Notizen. Nur zum Vergleichen zwischen zwei Versionen gedacht.
APP=com.xaytag.notes
adb shell am instrument -w -e seed yes -e class com.xaytag.app.PerfSeed $APP.test/androidx.test.runner.AndroidJUnitRunner > /dev/null
{
  for i in 1 2 3 4 5 6 7 8 9 10 11; do
    adb shell am force-stop $APP; sleep 1
    adb shell am start -W -n $APP/com.xaytag.app.MainActivity | tr -d '\r' | grep TotalTime
    sleep 2
  done
  for round in 1 2 3; do
    adb shell dumpsys gfxinfo $APP reset > /dev/null
    for i in 1 2 3 4 5 6 7 8; do adb shell input swipe 500 1800 500 500 180; sleep 0.4; done
    for i in 1 2 3 4 5 6 7 8; do adb shell input swipe 500 700 500 1900 180; sleep 0.4; done
    adb shell dumpsys gfxinfo $APP | tr -d '\r' | grep -E 'Total frames|Janky frames:|50th percentile|90th percentile' | head -4
  done
} | tee shots/perf.txt | sed 's/^/PERF /'
adb exec-out screencap -p > shots/99-perf.png
grep -q '^OK (' result.txt
