#!/usr/bin/env bash
# Scénario ciblé : gestes (glisser sur la barre, tirer pour actualiser), barre en haut et en bas.
set -u
PKG=com.nothing.browse.debug
ACT=$PKG/com.nothing.browse.MainActivity
OUT=out-test
mkdir -p "$OUT"

shot() { timeout 40 adb exec-out screencap -p > "$OUT/$1.png" || echo "capture $1 impossible"; }
A() { timeout 90 adb "$@" || echo "adb $* : échec ou délai dépassé"; }

adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk
adb logcat -c || true

echo "== 1. démarrage et trois onglets"
A shell am start -W -n "$ACT"
sleep 40
for U in "https://example.com/" "https://example.org/" "https://www.iana.org/help/example-domains"; do
  A shell am start -W -a android.intent.action.VIEW -d "$U" -n "$ACT"
  sleep 12
done
SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
W=${SIZE%x*}; H=${SIZE#*x}
DENS=$(adb shell wm density | grep -oE '[0-9]+' | tail -1)
echo "écran ${W}x${H} densité $DENS"
adb shell dumpsys window | grep -iE "navigationBar|mCurrentFocus|systemGestureExclusion|NavigationMode|nav" | head -10 || true
A shell am start -W -n "$ACT" --es nb_test_tabs 1

echo "== 2. barre en haut : glisser vers la droite (onglet précédent)"
A shell am start -W -n "$ACT" --es nb_test_pref toolbarTop=true
sleep 4
shot 01-barre-en-haut
Y=$(( (24 + 34) * DENS / 160 ))
A shell input swipe $((W*3/10)) $Y $((W*9/10)) $Y 350
sleep 4
A shell am start -W -n "$ACT" --es nb_test_tabs 1
shot 02-apres-glisser-haut
A shell input swipe $((W*3/10)) $Y $((W*9/10)) $Y 350
sleep 4
A shell am start -W -n "$ACT" --es nb_test_tabs 1
echo "-- vers la gauche (onglet suivant)"
A shell input swipe $((W*8/10)) $Y $((W*2/10)) $Y 350
sleep 4
A shell am start -W -n "$ACT" --es nb_test_tabs 1

echo "== 3. tirer pour actualiser (barre en haut)"
A shell input swipe $((W/2)) $((H/4)) $((W/2)) $((H*3/4)) 700
sleep 5

echo "== 4. barre en bas : glisser au milieu de la barre"
A shell am start -W -n "$ACT" --es nb_test_pref toolbarTop=false
sleep 4
for DP in 28 44; do
  Y=$((H - DP * DENS / 160))
  A shell input swipe $((W*3/10)) $Y $((W*9/10)) $Y 350
  sleep 4
  A shell am start -W -n "$ACT" --es nb_test_tabs 1
done
shot 03-barre-en-bas

adb logcat -d > "$OUT/logcat.txt" || true
adb logcat -d -s NBTest:V AndroidRuntime:E > "$OUT/logcat-app.txt" || true
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null || true
adb shell pidof "$PKG" > "$OUT/pid.txt" || echo "process mort" > "$OUT/pid.txt"
echo "terminé"
