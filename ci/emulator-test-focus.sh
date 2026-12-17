#!/usr/bin/env bash
# Scénario ciblé : mots de passe, gestes, lecture en arrière-plan et image dans l'image.
set -u
PKG=com.nothing.browse.debug
ACT=$PKG/com.nothing.browse.MainActivity
OUT=out-test
mkdir -p "$OUT"

shot() { timeout 40 adb exec-out screencap -p > "$OUT/$1.png" || echo "capture $1 impossible"; }
A() { timeout 90 adb "$@" || echo "adb $* : échec ou délai dépassé"; }
media() { A shell am start -W -n "$ACT" --es nb_test_media 1; sleep 2; adb logcat -d -s NBTest:V | grep -E "media:|page :" | tail -2; }

adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk
adb logcat -c || true

echo "== 1. démarrage"
A shell am start -W -n "$ACT"
sleep 40
shot 01-accueil

echo "== 2. mots de passe : remplissage automatique"
A shell am start -W -n "$ACT" --es nb_test_login_add "https://the-internet.herokuapp.com,tomsmith,SuperSecretPassword!"
sleep 2
A shell am start -W -n "$ACT" --es nb_test_logins 1
A shell am start -W -a android.intent.action.VIEW -d "https://the-internet.herokuapp.com/login" -n "$ACT"
sleep 25
shot 02-connexion-remplie
SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
W=${SIZE%x*}; H=${SIZE#*x}
echo "-- appui sur le champ identifiant"
A shell input tap $((W/2)) $((H*425/640))
sleep 5
shot 02b-choix-compte
A shell input keyevent KEYCODE_BACK
sleep 2
A shell am start -W -n "$ACT" --es nb_test_screen passwords
sleep 4
shot 03-mots-de-passe
A shell am start -W -n "$ACT" --es nb_test_screen browser

echo "== 3. gestes"
A shell am start -W -a android.intent.action.VIEW -d "https://example.com/" -n "$ACT"
sleep 15
SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
W=${SIZE%x*}; H=${SIZE#*x}
DENS=$(adb shell wm density | grep -oE '[0-9]+' | tail -1)
echo "écran ${W}x${H} densité $DENS"
A shell input swipe $((W/2)) $((H/5)) $((W/2)) $((H*3/5)) 700
sleep 5
A shell am start -W -n "$ACT" --es nb_test_tabs 1
for DP in 28 76; do
  BAR=$((H - DP * DENS / 160))
  A shell input swipe $((W/6)) $BAR $((W*3/4)) $BAR 300
  sleep 3
  A shell am start -W -n "$ACT" --es nb_test_tabs 1
  sleep 1
done
shot 04-apres-glisser

echo "== 4. lecture en arrière-plan et image dans l'image"
for V in "https://download.blender.org/peach/bigbuckbunny_movies/BigBuckBunny_320x180.mp4" \
         "https://archive.org/download/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4" \
         "https://download.blender.org/demo/movies/BBB/bbb_sunflower_1080p_30fps_normal.mp4"; do
  A shell am start -W -a android.intent.action.VIEW -d "$V" -n "$ACT"
  sleep 25
  A shell am start -W -n "$ACT" --es nb_test_media_play 1
  sleep 6
  if media | grep -q "playing=true"; then echo "vidéo en lecture : $V"; break; fi
done
shot 05-video-en-lecture
A shell input keyevent KEYCODE_HOME
sleep 8
shot 06-image-dans-image
adb shell dumpsys activity activities | grep -iE "pinned|windowingMode=2|mPictureInPicture" | head -10 > "$OUT/pip.txt" 2>&1 || true
adb shell dumpsys media_session | grep -A12 "NothingBrowse" > "$OUT/media1.txt" 2>&1 || true
sleep 20
adb shell dumpsys media_session | grep -A12 "NothingBrowse" > "$OUT/media2.txt" 2>&1 || true
shot 07-image-dans-image-apres
echo "-- retour dans l'appli"
media
sleep 3
shot 08-retour

echo "== 5. arrière-plan sans image dans l'image (son seul)"
A shell am start -W -n "$ACT" --es nb_test_pref pipAuto=false
sleep 2
A shell am start -W -n "$ACT" --es nb_test_media_play 1
sleep 4
media
A shell input keyevent KEYCODE_HOME
sleep 30
adb shell dumpsys media_session | grep -A12 "NothingBrowse" > "$OUT/media3.txt" 2>&1 || true
adb shell dumpsys notification --noredact | grep -iE "android.title|android.text|channel=media" | head -20 > "$OUT/notifs.txt" 2>&1 || true
shot 09-notification-ecran
A shell cmd statusbar expand-notifications
sleep 3
shot 10-volet-notifications
A shell cmd statusbar collapse
echo "-- retour dans l'appli après 30 s en arrière-plan"
media
A shell am start -W -n "$ACT" --es nb_test_media_stop 1
A shell am start -W -n "$ACT" --es nb_test_pref pipAuto=true

adb logcat -d > "$OUT/logcat.txt" || true
adb logcat -d -s NBTest:V MediaTools:V AndroidRuntime:E GeckoConsole:V > "$OUT/logcat-app.txt" || true
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null || true
adb shell pidof "$PKG" > "$OUT/pid.txt" || echo "process mort" > "$OUT/pid.txt"
echo "terminé"
