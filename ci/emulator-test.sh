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

echo "== 5c. outils vidéo (ffmpeg) : son MP3, découpe, compression"
A shell am start -W -n "$ACT" --es nb_test_tool audio
sleep 30
A shell am start -W -n "$ACT" --es nb_test_tool trim
sleep 20
A shell am start -W -n "$ACT" --es nb_test_tool 360
sleep 60
A shell am start -W -n "$ACT" --es nb_test_screen gallery
sleep 6
shot 05f-galerie-outils

echo "== 5d. sous-titres intégrés + lecteur"
A shell am start -W -n "$ACT" --es nb_test_download_sub "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8,en"
sleep 150
A shell am start -W -n "$ACT" --es nb_test_screen downloads
sleep 4
shot 05g-telechargement-sous-titres
A shell am start -W -n "$ACT" --es nb_test_view 0
sleep 12
shot 05h-lecteur-sous-titres
A shell am start -W -n "$ACT" --es nb_test_close_viewer 1

echo "== 5e. mots de passe : remplissage automatique"
A shell am start -W -n "$ACT" --es nb_test_login_add "https://the-internet.herokuapp.com,tomsmith,SuperSecretPassword!"
sleep 2
A shell am start -W -a android.intent.action.VIEW -d "https://the-internet.herokuapp.com/login" -n "$ACT"
sleep 25
shot 05i-connexion-remplie
A shell am start -W -n "$ACT" --es nb_test_screen passwords
sleep 5
shot 05j-mots-de-passe

echo "== 5f. sauvegarde chiffrée"
A shell am start -W -n "$ACT" --es nb_test_backup "motdepasse-test"
sleep 40
A shell am start -W -n "$ACT" --es nb_test_login_clear 1
sleep 2
A shell am start -W -n "$ACT" --es nb_test_restore "mauvais"
sleep 10
A shell am start -W -n "$ACT" --es nb_test_restore "motdepasse-test"
sleep 40
A shell am start -W -n "$ACT" --es nb_test_logins 1
A shell am start -W -n "$ACT" --es nb_test_screen backup
sleep 4
shot 05k-sauvegarde

echo "== 5g. traduction hors ligne"
A shell am start -W -a android.intent.action.VIEW -d "https://example.com/" -n "$ACT"
sleep 20
A shell am start -W -n "$ACT" --es nb_test_translate fr
sleep 90
shot 05l-traduite

echo "== 5h. gestes : tirer pour actualiser, glisser sur la barre"
SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
W=${SIZE%x*}; H=${SIZE#*x}
DENS=$(adb shell wm density | grep -oE '[0-9]+' | tail -1)
echo "écran ${W}x${H} densité $DENS"
A shell input swipe $((W/2)) $((H/5)) $((W/2)) $((H*3/5)) 700
sleep 5
A shell am start -W -n "$ACT" --es nb_test_tabs 1
# Barre d'adresse : juste au-dessus de la barre de navigation (gestes ou 3 boutons).
for DP in 28 76; do
  BAR=$((H - DP * DENS / 160))
  A shell input swipe $((W/6)) $BAR $((W*3/4)) $BAR 300
  sleep 3
  A shell am start -W -n "$ACT" --es nb_test_tabs 1
  sleep 1
done
A shell am start -W -n "$ACT" --es nb_test_tabs 1
shot 05m-apres-glisser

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

echo "== 6e. lecture en arrière-plan et image dans l'image"
for V in "https://download.blender.org/peach/bigbuckbunny_movies/BigBuckBunny_320x180.mp4" \
         "https://archive.org/download/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4" \
         "https://download.blender.org/demo/movies/BBB/bbb_sunflower_1080p_30fps_normal.mp4"; do
  A shell am start -W -a android.intent.action.VIEW -d "$V" -n "$ACT"
  sleep 25
  A shell am start -W -n "$ACT" --es nb_test_media_play 1
  sleep 6
  A shell am start -W -n "$ACT" --es nb_test_media 1
  sleep 2
  if adb logcat -d -s NBTest:V | grep "media:" | tail -1 | grep -q "playing=true"; then echo "vidéo en lecture : $V"; break; fi
done
shot 19-video-en-lecture
A shell input keyevent KEYCODE_HOME
sleep 10
shot 20-image-dans-image
adb shell dumpsys media_session > "$OUT/media1.txt" 2>&1 || true
sleep 15
adb shell dumpsys media_session > "$OUT/media2.txt" 2>&1 || true
adb shell dumpsys activity activities | grep -iE "pip|pinned|windowingMode" | head -20 > "$OUT/pip.txt" 2>&1 || true
A shell am start -W -n "$ACT" --es nb_test_pref pipAuto=false
sleep 3
A shell am start -W -n "$ACT" --es nb_test_media_play 1
sleep 5
A shell input keyevent KEYCODE_HOME
sleep 20
adb shell dumpsys media_session > "$OUT/media3.txt" 2>&1 || true
shot 21-arriere-plan
sleep 15
adb shell dumpsys media_session > "$OUT/media4.txt" 2>&1 || true
adb shell dumpsys notification --noredact | grep -iE "nothing.browse|android.title|android.text" | head -30 > "$OUT/notifs.txt" 2>&1 || true
A shell am start -W -n "$ACT" --es nb_test_media 1
A shell am start -W -n "$ACT" --es nb_test_media_stop 1
A shell am start -W -n "$ACT" --es nb_test_pref pipAuto=true

echo "== 7. catalogue d'extensions"
A shell am start -W -a android.intent.action.VIEW -d "https://addons.mozilla.org/fr/android/addon/ublock-origin/" -n "$ACT"
sleep 35
shot 09-amo

adb shell 'ls -la "/sdcard/Movies/Nothing Browse/"' > "$OUT/films.txt" 2>&1 || true
adb logcat -d > "$OUT/logcat.txt" || true
adb logcat -d -s NBTest:V Ytdlp:V Extensions:V MediaTools:V Backup:V AndroidRuntime:E GeckoConsole:V youtubedl-android:V > "$OUT/logcat-app.txt" || true
adb logcat -d | grep -iE "nothing.browse|FATAL|NBTest|Ytdlp|yt-dlp|youtubedl|WebExtension|sniffer" | tail -400 > "$OUT/logcat-filtre.txt" || true
crashes
adb shell pidof "$PKG" > "$OUT/pid.txt" || echo "process mort" > "$OUT/pid.txt"
echo "terminé"
