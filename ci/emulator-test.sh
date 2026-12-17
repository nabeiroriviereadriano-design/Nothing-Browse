#!/usr/bin/env bash
# Scénario de fumée : démarrage, page web, analyse HLS + YouTube, téléchargement, écrans.
set -u
PKG=com.nothing.browse.debug
ACT=$PKG/com.nothing.browse.MainActivity
OUT=out-test
mkdir -p "$OUT"

shot() { timeout 40 adb exec-out screencap -p > "$OUT/$1.png" || echo "capture $1 impossible"; }
# Chaque commande adb est bornée dans le temps : un émulateur figé ne bloque plus tout le test.
A() { timeout 90 adb "$@" || echo "adb $* : échec ou délai dépassé"; }
crashes() { adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null || true; }

adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk
adb logcat -c || true
adb shell settings put global window_animation_scale 0 || true

echo "== 1. démarrage"
A shell am start -W -n "$ACT"
sleep 45
shot 01-accueil

echo "== 2. page web"
A shell am start -W -a android.intent.action.VIEW -d "https://en.m.wikipedia.org/wiki/Web_browser" -n "$ACT"
sleep 30
shot 02-page

echo "== 2b. page avec une vidéo (détecteur de flux)"
A shell am start -W -a android.intent.action.VIEW -d "https://www.w3schools.com/html/html5_video.asp" -n "$ACT"
sleep 40
shot 02b-page-video
A shell am start -W -n "$ACT" --es nb_test_sheet 1
sleep 50
shot 02c-fenetre-video

echo "== 3. analyse flux HLS"
A shell am start -W -n "$ACT" --es nb_test_analyze "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
sleep 50
shot 03-analyse-hls

echo "== 3b. mise à jour de yt-dlp"
A shell am start -W -n "$ACT" --es nb_test_update 1
sleep 45

echo "== 4. analyse YouTube"
A shell am start -W -n "$ACT" --es nb_test_analyze "https://www.youtube.com/watch?v=jNQXAC9IVRw"
sleep 90
shot 04-analyse-youtube

echo "== 5. téléchargement (plus petite qualité)"
A shell am start -W -n "$ACT" --es nb_test_download "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
sleep 150
shot 05-telechargements

echo "== 5b. galerie : photo, visionneuse, galerie du téléphone"
A shell am start -W -n "$ACT" --es nb_test_download_file "https://upload.wikimedia.org/wikipedia/commons/a/a9/Example.jpg"
sleep 20
A shell am start -W -n "$ACT" --es nb_test_screen gallery
sleep 8
shot 05b-galerie
A shell am start -W -n "$ACT" --es nb_test_view 1
sleep 8
shot 05c-visionneuse-video
A shell am start -W -n "$ACT" --es nb_test_view 0
sleep 6
shot 05d-visionneuse-photo
A shell am start -W -n "$ACT" --es nb_test_to_phone 1
sleep 10
A shell am start -W -n "$ACT" --es nb_test_view 1
sleep 4
shot 05e-dans-galerie-tel
A shell am start -W -n "$ACT" --es nb_test_close_viewer 1
adb shell 'ls -la "/sdcard/Movies/Nothing Browse/" "/sdcard/Pictures/Nothing Browse/"' > "$OUT/galerie-tel.txt" 2>&1 || true

echo "== 6. écrans"
A shell am start -W -n "$ACT" --es nb_test_screen extensions
sleep 6
shot 06-extensions
A shell am start -W -n "$ACT" --es nb_test_screen settings
sleep 4
shot 07-parametres
A shell am start -W -n "$ACT" --es nb_test_screen tabs
sleep 4
shot 08-onglets

echo "== 6b. installation d'uBlock Origin sans compte"
A shell am start -W -n "$ACT" --es nb_test_install "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
sleep 40
shot 06b-extension-installee
A shell am start -W -a android.intent.action.VIEW -d "https://www.lemonde.fr/" -n "$ACT"
sleep 35
A shell am start -W -n "$ACT" --es nb_test_menu 1
sleep 5
shot 06c-menu-ublock

echo "== 6d. espace secret : isolation des cookies"
A shell am start -W -n "$ACT" --es nb_test_nosecure 1
A shell am start -W -a android.intent.action.VIEW -d "https://httpbin.org/cookies/set?espace=normal" -n "$ACT"
sleep 20
shot 10-normal-cookie
A shell am start -W -n "$ACT" --es nb_test_secret_setup 2580
sleep 6
shot 11-secret-accueil
A shell am start -W -n "$ACT" --es nb_test_secret_url "https://httpbin.org/cookies"
sleep 20
shot 12-secret-sans-cookie-normal
A shell am start -W -n "$ACT" --es nb_test_secret_url "https://httpbin.org/cookies/set?espace=secret"
sleep 20
shot 13-secret-cookie
A shell am start -W -n "$ACT" --es nb_test_download "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
sleep 120
shot 14-secret-telechargements
A shell am start -W -n "$ACT" --es nb_test_secret_lock 1
sleep 4
shot 15-verrou
A shell am start -W -n "$ACT" --es nb_test_secret_unlock 0000
sleep 4
shot 16-verrou-mauvais-code
A shell am start -W -n "$ACT" --es nb_test_secret_unlock 2580
sleep 6
shot 17-deverrouille
A shell am start -W -n "$ACT" --es nb_test_secret_leave 1
sleep 3
A shell am start -W -a android.intent.action.VIEW -d "https://httpbin.org/cookies" -n "$ACT"
sleep 20
shot 18-normal-apres
adb shell 'run-as com.nothing.browse.debug ls -la files/secret/downloads' > "$OUT/secret-files.txt" 2>&1 || true

echo "== 7. catalogue d'extensions"
A shell am start -W -a android.intent.action.VIEW -d "https://addons.mozilla.org/fr/android/addon/ublock-origin/" -n "$ACT"
sleep 35
shot 09-amo

adb shell 'ls -la "/sdcard/Movies/Nothing Browse/"' > "$OUT/films.txt" 2>&1 || true
adb logcat -d > "$OUT/logcat.txt" || true
adb logcat -d -s NBTest:V Ytdlp:V Extensions:V AndroidRuntime:E GeckoConsole:V youtubedl-android:V > "$OUT/logcat-app.txt" || true
adb logcat -d | grep -iE "nothing.browse|FATAL|NBTest|Ytdlp|yt-dlp|youtubedl|WebExtension|sniffer" | tail -400 > "$OUT/logcat-filtre.txt" || true
crashes
adb shell pidof "$PKG" > "$OUT/pid.txt" || echo "process mort" > "$OUT/pid.txt"
echo "terminé"
