#!/usr/bin/env bash
# Uruchamia na emulatorze podane testy klasy DlugiTekstTest i zabiera zrzuty ekranu.
# Użycie: ci/emulator-test.sh <nazwa testu>...
set -u
wynik=0
mkdir -p zrzuty
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure show_ime_with_hard_keyboard 1

adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1

klasy=""
for t in "$@"; do klasy="$klasy,pl.klawiatura.DlugiTekstTest#$t"; done
adb shell am instrument -w -e class "${klasy#,}" \
  pl.klawiatura.test/androidx.test.runner.AndroidJUnitRunner | tee zrzuty/wynik.txt
# "am instrument" zawsze kończy się kodem 0, więc wynik trzeba odczytać z tekstu
grep -q "^OK ($# test" zrzuty/wynik.txt || wynik=1
for f in $(adb shell run-as pl.klawiatura ls cache/zrzuty | tr -d '\r'); do
  adb exec-out run-as pl.klawiatura cat "cache/zrzuty/$f" > "zrzuty/$f"
done

adb logcat -d -b crash > zrzuty/crash.txt
adb logcat -d -b events | grep am_anr > zrzuty/zawieszenia.txt
adb logcat -d | grep -iE "klawiatura|TransactionTooLarge|CursorWindow|InputConnection" | tail -300 > zrzuty/log.txt
if grep -q "pl.klawiatura" zrzuty/crash.txt zrzuty/zawieszenia.txt; then
  echo "Klawiatura się zawiesiła albo zakończyła błędem:"
  grep "pl.klawiatura" zrzuty/crash.txt zrzuty/zawieszenia.txt
  wynik=1
fi
exit $wynik
