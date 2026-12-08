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
  - file d'attente, progression en notification, reprise, fichiers dans **Films/Nothing Browse**,
    **Musique/Nothing Browse** et **Téléchargements/Nothing Browse** ;
  - yt-dlp se met à jour tout seul chaque jour (Paramètres → Moteur yt-dlp).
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
- `download/` — `Ytdlp` (analyse, téléchargement, mise à jour), `DownloadManager` (file, fichiers),
  `MediaExporter` (MediaStore), `CookieFile` (cookies Netscape), `Analysis` (fenêtre de choix).
- `assets/sniffer/` — extension intégrée qui détecte les flux (webRequest) et lit les cookies.
- `ui/` — Compose : navigateur, accueil, onglets, téléchargements, extensions, favoris, historique, paramètres.
