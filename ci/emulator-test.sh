#!/usr/bin/env bash
# Scénario de fumée : démarrage, page web, analyse HLS + YouTube, téléchargement, écrans.
set -u
PKG=com.nothing.browse.debug
ACT=$PKG/com.nothing.browse.MainActivity
OUT=out-test
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png" || true; }
crashes() { adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null || true; }

adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk
adb logcat -c || true
adb shell settings put global window_animation_scale 0 || true

echo "== 1. démarrage"
adb shell am start -W -n "$ACT"
sleep 45
shot 01-accueil

echo "== 2. page web"
adb shell am start -W -a android.intent.action.VIEW -d "https://en.m.wikipedia.org/wiki/Web_browser" -n "$ACT"
sleep 30
shot 02-page

echo "== 2b. page avec une vidéo (détecteur de flux)"
adb shell am start -W -a android.intent.action.VIEW -d "https://www.w3schools.com/html/html5_video.asp" -n "$ACT"
sleep 40
shot 02b-page-video
adb shell am start -W -n "$ACT" --es nb_test_sheet 1
sleep 50
shot 02c-fenetre-video

echo "== 3. analyse flux HLS"
adb shell am start -W -n "$ACT" --es nb_test_analyze "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
sleep 50
shot 03-analyse-hls

echo "== 3b. mise à jour de yt-dlp"
adb shell am start -W -n "$ACT" --es nb_test_update 1
sleep 45

echo "== 4. analyse YouTube"
adb shell am start -W -n "$ACT" --es nb_test_analyze "https://www.youtube.com/watch?v=jNQXAC9IVRw"
sleep 90
shot 04-analyse-youtube

echo "== 5. téléchargement (plus petite qualité)"
adb shell am start -W -n "$ACT" --es nb_test_download "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
sleep 150
shot 05-telechargements

echo "== 6. écrans"
adb shell am start -W -n "$ACT" --es nb_test_screen extensions
sleep 6
shot 06-extensions
adb shell am start -W -n "$ACT" --es nb_test_screen settings
sleep 4
shot 07-parametres
adb shell am start -W -n "$ACT" --es nb_test_screen tabs
sleep 4
shot 08-onglets

echo "== 6b. installation d'uBlock Origin sans compte"
adb shell am start -W -n "$ACT" --es nb_test_install "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
sleep 40
shot 06b-extension-installee
adb shell am start -W -a android.intent.action.VIEW -d "https://www.lemonde.fr/" -n "$ACT"
sleep 35
adb shell am start -W -n "$ACT" --es nb_test_menu 1
sleep 5
shot 06c-menu-ublock

echo "== 7. catalogue d'extensions"
adb shell am start -W -a android.intent.action.VIEW -d "https://addons.mozilla.org/fr/android/addon/ublock-origin/" -n "$ACT"
sleep 35
shot 09-amo

adb shell 'ls -la "/sdcard/Movies/Nothing Browse/"' > "$OUT/films.txt" 2>&1 || true
adb logcat -d > "$OUT/logcat.txt" || true
adb logcat -d -s NBTest:V Ytdlp:V Extensions:V AndroidRuntime:E GeckoConsole:V youtubedl-android:V > "$OUT/logcat-app.txt" || true
adb logcat -d | grep -iE "nothing.browse|FATAL|NBTest|Ytdlp|yt-dlp|youtubedl|WebExtension|sniffer" | tail -400 > "$OUT/logcat-filtre.txt" || true
crashes
adb shell pidof "$PKG" > "$OUT/pid.txt" || echo "process mort" > "$OUT/pid.txt"
echo "terminé"
