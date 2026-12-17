package com.nothing.browse.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nothing.browse.app
import com.nothing.browse.data.DefaultQuality
import com.nothing.browse.data.SEARCH_ENGINES
import com.nothing.browse.data.ThemeMode
import com.nothing.browse.download.Ytdlp
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import com.nothing.browse.ui.components.ChipRow
import com.nothing.browse.ui.components.NbIcons
import com.nothing.browse.ui.components.ScreenHeader
import com.nothing.browse.ui.components.SectionLabel
import com.nothing.browse.ui.components.SettingRow
import com.nothing.browse.ui.components.ToggleRow
import com.nothing.browse.ui.theme.Nb
import kotlinx.coroutines.launch
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.StorageController
import java.io.File

@Composable
fun SettingsScreen() {
    val c = Nb.c
    val ctx = LocalContext.current
    val s by app.prefs.settings.collectAsState()
    val ytState by app.ytdlp.state.collectAsState()
    val ytVersion by app.ytdlp.version.collectAsState()
    val scope = rememberCoroutineScope()
    var clearDialog by remember { mutableStateOf(false) }
    var uninstallDialog by remember { mutableStateOf(false) }
    val p = app.prefs

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Parametres", onBack = { Nav.screen = Screen.BROWSER })
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item { SectionLabel("Recherche") }
            item { ChipRow(SEARCH_ENGINES.map { it.id to it.name }, s.searchEngine) { v -> p.update { it.copy(searchEngine = v) } } }

            item { SectionLabel("Apparence") }
            item {
                ChipRow(
                    listOf(ThemeMode.DARK to "Sombre", ThemeMode.LIGHT to "Clair", ThemeMode.SYSTEM to "Système"),
                    s.theme,
                ) { v -> p.update { it.copy(theme = v) } }
            }
            item { ToggleRow("Accent rouge", "Couleur signature Nothing", s.redAccent) { v -> p.update { it.copy(redAccent = v) } } }

            item { SectionLabel("Navigation") }
            item { ToggleRow("Restaurer les onglets", "Rouvrir les onglets au démarrage", s.restoreTabs) { v -> p.update { it.copy(restoreTabs = v) } } }
            item { ToggleRow("Version ordinateur par défaut", "Pour les nouveaux onglets", s.desktopDefault) { v -> p.update { it.copy(desktopDefault = v) } } }
            item { ToggleRow("Bloquer les pop-ups", "Fenêtres ouvertes sans action de votre part", s.blockPopups) { v -> p.update { it.copy(blockPopups = v) } } }
            item {
                ToggleRow("JavaScript", "Désactiver casse la plupart des sites", s.javascript) { v ->
                    p.update { it.copy(javascript = v) }
                    app.tabs.tabs.forEach { t -> t.session?.settings?.setAllowJavascript(v) }
                }
            }
            item { ToggleRow("Indicateur de vidéos", "Pastille rouge quand une vidéo est repérée", s.showMediaBadge) { v -> p.update { it.copy(showMediaBadge = v) } } }
            item { ToggleRow("Barre d'adresse en haut", "Sinon en bas, à portée de pouce", s.toolbarTop) { v -> p.update { it.copy(toolbarTop = v) } } }
            item { ToggleRow("Glisser pour changer d'onglet", "Sur la barre d'adresse, vers la gauche ou la droite", s.swipeTabs) { v -> p.update { it.copy(swipeTabs = v) } } }
            item { ToggleRow("Tirer pour actualiser", "Tirer la page vers le bas quand elle est tout en haut", s.pullToRefresh) { v -> p.update { it.copy(pullToRefresh = v) } } }

            item { SectionLabel("Lecture des vidéos et du son") }
            item {
                ToggleRow("Lecture en arrière-plan", "Le son continue appli quittée ou écran éteint (YouTube, musique…)", s.backgroundPlay) { v ->
                    p.update { it.copy(backgroundPlay = v) }
                    com.nothing.browse.browser.MediaHub.refresh()
                }
            }
            item {
                ToggleRow("Image dans l'image", "La vidéo continue dans une petite fenêtre quand vous quittez l'appli", s.pipAuto) { v ->
                    p.update { it.copy(pipAuto = v) }
                    com.nothing.browse.browser.MediaHub.onChanged?.invoke()
                }
            }

            item { SectionLabel("Traduction") }
            item { ToggleRow("Proposer de traduire", "Icône dans la barre d'adresse quand la page est dans une autre langue", s.offerTranslate) { v -> p.update { it.copy(offerTranslate = v) } } }
            item { SettingRow("Langues téléchargées", "Traduction faite sur le téléphone, hors ligne", NbIcons.Translate) { Nav.translationModels = true } }

            item { SectionLabel("Confidentialité") }
            item {
                Text("Protection contre le pistage", color = c.text, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            item {
                ChipRow(listOf(0 to "Désactivée", 1 to "Standard", 2 to "Stricte"), s.trackingProtection) { v ->
                    p.update { it.copy(trackingProtection = v) }
                    val cb = app.runtime.settings.contentBlocking
                    cb.setAntiTracking(
                        when (v) { 0 -> ContentBlocking.AntiTracking.NONE; 2 -> ContentBlocking.AntiTracking.STRICT; else -> ContentBlocking.AntiTracking.DEFAULT }
                    )
                    cb.setEnhancedTrackingProtectionLevel(
                        when (v) { 0 -> ContentBlocking.EtpLevel.NONE; 2 -> ContentBlocking.EtpLevel.STRICT; else -> ContentBlocking.EtpLevel.DEFAULT }
                    )
                }
            }
            item { ToggleRow("Bloquer les captures en privé", "Écran masqué dans les applis récentes", s.securePrivate) { v -> p.update { it.copy(securePrivate = v) } } }
            item {
                val n = app.logins.normal.also { it.ensureLoaded() }.items.size
                SettingRow("Mots de passe", if (n > 0) "$n enregistrés · protégés par empreinte" else "Enregistrés et remplis automatiquement", NbIcons.Key) {
                    Nav.open(Screen.PASSWORDS)
                }
            }
            item { SettingRow("Effacer les données de navigation", "Cookies, cache, historique…", NbIcons.Trash) { clearDialog = true } }
            if (!app.vault.hideEntry || app.tabs.secretMode) item {
                SettingRow(
                    "Espace secret",
                    if (app.vault.configured) "Verrouillé par " + (if (app.vault.lockType == com.nothing.browse.data.LockType.PIN) "code" else "mot de passe") +
                        (if (app.vault.biometric) " + empreinte" else "")
                    else "Navigateur séparé, protégé par code ou empreinte",
                    NbIcons.Vault,
                ) {
                    if (app.tabs.secretMode) app.vault.showSettings = true else SecretActions.requestEnter()
                    Nav.screen = Screen.BROWSER
                }
            }

            item { SectionLabel("Téléchargement des vidéos") }
            item {
                Text("Qualité mise en avant", color = c.text, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            item { ChipRow(DefaultQuality.entries.map { it to it.label }, s.defaultQuality) { v -> p.update { it.copy(defaultQuality = v) } } }
            item {
                ToggleRow(
                    "Copier aussi dans la galerie du téléphone",
                    "Sinon, photos et vidéos restent dans la galerie de l'appli (bouton « Galerie du tél » pour les y mettre)",
                    s.autoPhoneGallery,
                ) { v -> p.update { it.copy(autoPhoneGallery = v) } }
            }
            item { ToggleRow("Préférer le H.264", "Vidéos lisibles partout (à qualité égale)", s.preferH264) { v -> p.update { it.copy(preferH264 = v) } } }
            item {
                ToggleRow("Utiliser les cookies du navigateur", "Sites où vous êtes connecté, vérification d'âge", s.useBrowserCookies) { v ->
                    p.update { it.copy(useBrowserCookies = v) }
                }
            }
            item { ToggleRow("Confirmer les fichiers", "Demander avant de télécharger un fichier", s.askFileDownload) { v -> p.update { it.copy(askFileDownload = v) } } }
            item {
                Text("Téléchargements simultanés (au prochain démarrage)", color = c.text, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            item { ChipRow(listOf(1 to "1", 2 to "2", 3 to "3", 4 to "4"), s.concurrentDownloads) { v -> p.update { it.copy(concurrentDownloads = v) } } }

            item { SectionLabel("Moteur yt-dlp") }
            item {
                val sub = when (ytState) {
                    Ytdlp.State.INIT -> "Démarrage…"
                    Ytdlp.State.UPDATING -> "Mise à jour en cours…"
                    Ytdlp.State.ERROR -> "Erreur : ${app.ytdlp.initError.orEmpty()}"
                    Ytdlp.State.READY -> "Version ${ytVersion ?: "?"} · YouTube et ~1 800 sites"
                }
                SettingRow("Mettre à jour yt-dlp", sub, NbIcons.Update) {
                    scope.launch { app.prompts.toast(app.ytdlp.update()) }
                }
            }
            item { ToggleRow("Mise à jour automatique", "Une fois par jour, au démarrage", s.ytdlpAutoUpdate) { v -> p.update { it.copy(ytdlpAutoUpdate = v) } } }
            item { ToggleRow("Version nightly", "Corrections plus rapides quand un site change", s.ytdlpNightly) { v -> p.update { it.copy(ytdlpNightly = v) } } }

            item { SectionLabel("Application") }
            item {
                SettingRow("Rechercher une mise à jour", "Version ${app.updater.currentVersion} · GitHub", NbIcons.Update) {
                    scope.launch { app.updater.check(silent = false) }
                }
            }
            item { ToggleRow("Vérifier au démarrage", "Nouvelles versions publiées sur GitHub", s.autoUpdateCheck) { v -> p.update { it.copy(autoUpdateCheck = v) } } }
            item {
                SettingRow("Sauvegarde chiffrée", "Favoris, mots de passe, extensions, réglages… dans un fichier protégé, sans compte", NbIcons.Archive) {
                    Nav.backupFromSecret = false
                    Nav.screen = Screen.BACKUP
                }
            }
            item {
                SettingRow("Navigateur par défaut", "Ouvrir les liens avec Nothing Browse", NbIcons.Globe) {
                    runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                }
            }
            item { SettingRow("Code source", "github.com/${com.nothing.browse.BuildConfig.GITHUB_REPO}", NbIcons.Info) {
                app.tabs.newTab("https://github.com/${com.nothing.browse.BuildConfig.GITHUB_REPO}"); Nav.screen = Screen.BROWSER
            } }
            item { SettingRow("Désinstaller Nothing Browse", "Efface les données de l'appli puis lance la désinstallation", NbIcons.Trash, danger = true) { uninstallDialog = true } }
            item { Spacer(Modifier.height(30.dp)) }
        }
    }

    if (clearDialog) ClearDataDialog { clearDialog = false }

    if (uninstallDialog) NbDialog(
        "Désinstaller Nothing Browse ?",
        "Les onglets, l'historique, les favoris, les mots de passe, les extensions, les cookies et la galerie de l'appli " +
            "seront supprimés. Mettez d'abord dans la galerie du téléphone les photos et vidéos à garder, ou faites une " +
            "sauvegarde chiffrée (Paramètres › Sauvegarde) : celles-ci, comme les fichiers de Téléchargements › Nothing Browse, " +
            "sont conservées.",
        confirm = "Désinstaller" to {
            uninstallDialog = false
            app.downloads.jobs.filter { it.active }.forEach { app.downloads.cancel(it) }
            com.nothing.browse.browser.MediaHub.stopAll()
            app.logins.normal.wipe(); app.logins.secret.wipe()
            File(ctx.cacheDir.path).deleteRecursively()
            ctx.getExternalFilesDir(null)?.deleteRecursively()
            ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
        dismiss = "Annuler" to { uninstallDialog = false },
        destructive = true,
        onDismiss = { uninstallDialog = false },
    )
}

@Composable
private fun ClearDataDialog(onClose: () -> Unit) {
    val c = Nb.c
    var cookies by remember { mutableStateOf(true) }
    var cache by remember { mutableStateOf(true) }
    var history by remember { mutableStateOf(false) }
    var tabs by remember { mutableStateOf(false) }
    var perms by remember { mutableStateOf(false) }
    NbDialog(
        "Effacer les données", "",
        confirm = "Effacer" to {
            var flags = 0L
            if (cookies) flags = flags or StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.DOM_STORAGES or StorageController.ClearFlags.AUTH_SESSIONS
            if (cache) flags = flags or StorageController.ClearFlags.ALL_CACHES
            if (perms) flags = flags or StorageController.ClearFlags.SITE_SETTINGS
            if (flags != 0L) app.runtime.storageController.clearData(flags)
            if (history) app.history.clear()
            if (tabs) app.tabs.closeAll(false)
            app.prompts.toast("Données effacées")
            onClose()
        },
        dismiss = "Annuler" to onClose,
        destructive = true,
        onDismiss = onClose,
    ) {
        @Composable
        fun line(label: String, v: Boolean, set: (Boolean) -> Unit) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(v, set, colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.textDim))
                Text(label, color = c.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        line("Cookies et données des sites (déconnexion)", cookies) { cookies = it }
        line("Cache (images, fichiers)", cache) { cache = it }
        line("Historique", history) { history = it }
        line("Onglets ouverts", tabs) { tabs = it }
        line("Autorisations des sites", perms) { perms = it }
    }
}
