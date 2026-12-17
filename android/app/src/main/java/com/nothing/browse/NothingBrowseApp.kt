package com.nothing.browse

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Process
import com.nothing.browse.browser.ExtensionManager
import com.nothing.browse.browser.PromptBridge
import com.nothing.browse.browser.TabManager
import com.nothing.browse.data.BookmarkStore
import com.nothing.browse.data.HistoryStore
import com.nothing.browse.data.Prefs
import com.nothing.browse.data.SecretVault
import com.nothing.browse.download.DownloadManager
import com.nothing.browse.download.MediaLibrary
import com.nothing.browse.download.Ytdlp
import com.nothing.browse.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import java.io.File

class NothingBrowseApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var prefs: Prefs
    lateinit var runtime: GeckoRuntime
    lateinit var history: HistoryStore
    lateinit var bookmarks: BookmarkStore
    lateinit var secretHistory: HistoryStore
    lateinit var secretBookmarks: BookmarkStore
    lateinit var vault: SecretVault
    lateinit var prompts: PromptBridge
    lateinit var extensions: ExtensionManager
    lateinit var tabs: TabManager
    lateinit var ytdlp: Ytdlp
    lateinit var downloads: DownloadManager
    lateinit var library: MediaLibrary
    lateinit var updater: Updater
    lateinit var logins: com.nothing.browse.data.LoginStorage
    lateinit var tools: com.nothing.browse.download.MediaTools
    lateinit var backup: com.nothing.browse.data.BackupManager

    override fun onCreate() {
        super.onCreate()
        // GeckoView lance ses processus de contenu avec cette même classe Application :
        // tout ce qui suit ne doit exister que dans le processus principal.
        if (!isMainProcess()) return
        instance = this

        prefs = Prefs(this)
        history = HistoryStore(this)
        bookmarks = BookmarkStore(this)
        secretHistory = HistoryStore(this, "secret-history.json")
        secretBookmarks = BookmarkStore(this, "secret-bookmarks.json")
        vault = SecretVault(this)
        prompts = PromptBridge()
        createChannels()

        runtime = GeckoRuntime.create(this, runtimeSettings())
        com.nothing.browse.browser.MediaHub.init(this)
        logins = com.nothing.browse.data.LoginStorage(this)
        runtime.setAutocompleteStorageDelegate(logins)
        extensions = ExtensionManager(this)
        tabs = TabManager(this)
        ytdlp = Ytdlp(this)
        library = MediaLibrary(this)
        downloads = DownloadManager(this)
        library.migrateFrom(downloads.jobs)
        tools = com.nothing.browse.download.MediaTools(this)
        backup = com.nothing.browse.data.BackupManager(this)
        updater = Updater(this)

        extensions.start()
        tabs.restore()
        ytdlp.start()
        scope.launch { com.nothing.browse.browser.Translations.load() }
    }

    fun historyFor(secret: Boolean) = if (secret) secretHistory else history
    fun bookmarksFor(secret: Boolean) = if (secret) secretBookmarks else bookmarks
    /** Historique / favoris de l'espace affiché. */
    val activeHistory get() = historyFor(tabs.secretMode)
    val activeBookmarks get() = bookmarksFor(tabs.secretMode)

    private fun runtimeSettings(): GeckoRuntimeSettings {
        val s = prefs.settings.value
        val anti = when (s.trackingProtection) {
            0 -> ContentBlocking.AntiTracking.NONE
            2 -> ContentBlocking.AntiTracking.STRICT
            else -> ContentBlocking.AntiTracking.DEFAULT
        }
        val etp = when (s.trackingProtection) {
            0 -> ContentBlocking.EtpLevel.NONE
            2 -> ContentBlocking.EtpLevel.STRICT
            else -> ContentBlocking.EtpLevel.DEFAULT
        }
        return GeckoRuntimeSettings.Builder()
            // navigator.mozAddonManager : le bouton « Ajouter à Firefox » d'addons.mozilla.org
            // fonctionne directement, sans compte.
            .extensionsWebAPIEnabled(true)
            .extensionsProcessEnabled(true)
            .aboutConfigEnabled(true)
            // Mots de passe : remplissage par le coffre de l'appli (pas de compte Firefox).
            .loginAutofillEnabled(true)
            .translationsOfferPopup(false)
            .javaScriptEnabled(s.javascript)
            .consoleOutput(BuildConfig.DEBUG)
            .locales(arrayOf("fr-FR", "fr", "en-US", "en"))
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM)
            .contentBlocking(
                ContentBlocking.Settings.Builder()
                    .antiTracking(anti)
                    .enhancedTrackingProtectionLevel(etp)
                    .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                    .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                    .build()
            )
            .build()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_DOWNLOADS, "Téléchargements", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progression des vidéos et fichiers en cours de téléchargement"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_DONE, "Téléchargements terminés", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_MEDIA, "Lecture en cours", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Commandes du son et des vidéos des pages (écran verrouillé, casque)"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_TOOLS, "Outils vidéo", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Découpe, extraction du son, compression"
            }
        )
    }

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) getProcessName() else runCatching {
            File("/proc/${Process.myPid()}/cmdline").readText().trim { it <= ' ' || it == '\u0000' }
        }.getOrNull()
        return name == null || name == packageName
    }

    companion object {
        const val CH_DOWNLOADS = "downloads"
        const val CH_DONE = "downloads_done"
        const val CH_MEDIA = "media"
        const val CH_TOOLS = "tools"
        lateinit var instance: NothingBrowseApp
            private set
    }
}

val app: NothingBrowseApp get() = NothingBrowseApp.instance
