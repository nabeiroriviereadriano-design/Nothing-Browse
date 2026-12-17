# NOTHING BROWSE

Navigateur Android au style Nothing OS, avec extensions Firefox **sans compte** et
**téléchargement de vidéos** en choisissant la qualité, sur YouTube comme sur la plupart des sites.

## Fonctions

- **Moteur GeckoView** (Firefox 161) : rendu moderne, protection contre le pistage, onglets privés.
- **Extensions Firefox** : installation directe depuis addons.mozilla.org (« Ajouter à Firefox »), sans
  compte Mozilla ni Google. Aussi depuis un fichier `.xpi`. Gestion : activer, mode privé, mise à jour, réglages, suppression.
  Les boutons des extensions (badge uBlock, etc.) sont dans le menu ⋮.
- **Téléchargement vidéo** (bouton ⬇ de la barre, ou pastille rouge « N vidéos ») :
  - **yt-dlp** embarqué (Python + QuickJS + ffmpeg) : YouTube et ~1 800 sites, avec la liste des qualités
    (2160p, 1440p, 1080p60, 720p…, MP3, M4A) et la taille estimée ;
  - **détecteur de flux** intégré (extension interne) : repère les vidéos MP4/WebM, HLS (`.m3u8`) et DASH (`.mpd`)
    chargées par n'importe quelle page, y compris dans les lecteurs intégrés ; chaque flux est analysé pour
    proposer ses qualités ;
  - cookies du navigateur transmis à yt-dlp (sites où l'on est connecté, vérification d'âge) ;
  - file d'attente, progression en notification, reprise ; photos, vidéos et sons dans la galerie de l'appli,
    autres fichiers dans **Téléchargements/Nothing Browse** ;
  - yt-dlp se met à jour tout seul chaque jour (Paramètres → Moteur yt-dlp).
  - **sous-titres** au choix (langues proposées par le site, auto-générés compris), intégrés à la vidéo.
- **Galerie** de l'appli (photos, vidéos, sons), copie possible vers la galerie du téléphone. Lecteur avec
  sous-titres, vitesse ×0,5 à ×2 et reprise là où on s'était arrêté.
- **Outils vidéo** (ffmpeg embarqué) : couper un passage, extraire le son en MP3, compresser (720p, 480p, 360p).
- **Lecture en arrière-plan** (son qui continue appli quittée ou écran éteint, commandes dans la notification et
  sur l'écran verrouillé) et **image dans l'image** (petite fenêtre en quittant l'appli pendant une vidéo).
- **Traduction des pages hors ligne** (moteur de Firefox, modèles de langue téléchargés une fois).
- **Mots de passe** : enregistrés et remplis automatiquement, chiffrés sur le téléphone, consultables avec
  l'empreinte ; coffre séparé pour l'espace secret.
- **Sauvegarde chiffrée sans compte** : favoris, historique, réglages, extensions, mots de passe, onglets,
  galerie (au choix) et espace secret dans un fichier protégé par mot de passe, à restaurer sur n'importe quel téléphone.
- **Espace secret** protégé par code, mot de passe ou empreinte (onglets, cookies, historique, galerie séparés).
- **Gestes** : glisser sur la barre d'adresse pour changer d'onglet, tirer la page pour l'actualiser ; barre
  en bas (par défaut) ou en haut.
- Appui long sur une vidéo, une image ou un lien : télécharger, ouvrir en onglet (privé), copier, partager.
- Accueil Nothing (horloge en points, raccourcis), onglets en grille, favoris, historique, recherche dans la page,
  version ordinateur, mode sombre/clair, accent rouge.
- **Mises à jour** depuis les releases GitHub (installées par-dessus, sans rien perdre).
- **Désinstalleur** intégré : Paramètres → Désinstaller Nothing Browse.

## Limites

- Les vidéos protégées par **DRM** (Netflix, Disney+, Prime Video, Canal+, Spotify…) ne sont pas téléchargeables.
- Certains lecteurs ne chargent la vidéo qu'à la lecture : lancer la vidéo puis rouvrir la fenêtre de téléchargement.
- Notifications web des sites : pas encore gérées.

## Compilation

CI GitHub Actions (`.github/workflows/build.yml`) : chaque push sur `main` publie une release `v1.0.<n>`
avec l'APK signé (arm64-v8a). Chaîne : AGP 9.4.1, Kotlin 2.4.21, compileSdk 37.2, Gradle 9.8.1, JDK 21.

```
cd android && ./gradlew assembleRelease
```

## Architecture

- `browser/` — onglets (`TabManager`), délégués GeckoView, boîtes de dialogue, autorisations, extensions.
- `browser/MediaHub` + `MediaPlaybackService` — lecture en arrière-plan, notification, image dans l'image ;
  `Translations` — traduction hors ligne.
- `download/` — `Ytdlp` (analyse, téléchargement, mise à jour), `DownloadManager` (file, fichiers),
  `MediaLibrary` (galerie), `MediaTools` (ffmpeg), `MediaExporter` (MediaStore), `CookieFile`, `Analysis`.
- `data/` — réglages, favoris/historique, `SecretVault`, `LoginStore` (mots de passe, Android Keystore),
  `Backup` (sauvegarde chiffrée PBKDF2 + AES-GCM).
- `assets/sniffer/` — extension intégrée qui détecte les flux (webRequest) et lit les cookies.
- `ui/` — Compose : navigateur, accueil, onglets, téléchargements, extensions, favoris, historique, paramètres.
