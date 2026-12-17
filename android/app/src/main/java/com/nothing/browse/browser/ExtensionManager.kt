package com.nothing.browse.browser

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.NothingBrowseApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File

class ExtPopup(val extension: WebExtension, val session: GeckoSession)

/**
 * Extensions Firefox (addons.mozilla.org) — installables sans compte — et
 * extension intégrée « sniffer » qui repère les flux vidéo des pages.
 */
class ExtensionManager(private val app: NothingBrowseApp) {
    private val controller get() = app.runtime.webExtensionController

    /** Extensions installées par l'utilisateur. */
    val installed = mutableStateListOf<WebExtension>()
    /** Bouton par défaut de chaque extension (icône, badge). */
    val actions = mutableStateMapOf<String, WebExtension.Action>()
    val icons = mutableStateMapOf<String, Bitmap>()
    var popup by mutableStateOf<ExtPopup?>(null)
        private set

    private var sniffer: WebExtension? = null
    private var bgPort: WebExtension.Port? = null
    private val pending = HashMap<Int, CompletableDeferred<JSONArray>>()
    private var seq = 0

    fun start() {
        controller.setPromptDelegate(installPrompt)
        controller.setAddonManagerDelegate(addonDelegate)
        controller.ensureBuiltIn(SNIFFER_URL, SNIFFER_ID).accept({ ext ->
            if (ext == null) return@accept
            sniffer = ext
            ext.setMessageDelegate(backgroundDelegate, NATIVE_APP)
            controller.setAllowedInPrivateBrowsing(ext, true)
            app.tabs.tabs.forEach { t -> t.session?.let { attachSniffer(it) } }
        }, { e -> Log.e(TAG, "Extension intégrée indisponible", e) })
        refresh()
    }

    fun refresh() {
        controller.list().accept({ list ->
            val user = list.orEmpty().filter { !it.isBuiltIn }
            installed.clear()
            installed.addAll(user.sortedBy { it.metaData.name?.lowercase() ?: it.id })
            user.forEach { attach(it) }
        }, { e -> Log.e(TAG, "list", e) })
    }

    /** Délégués de chaque onglet : messages du sniffer + onglets ouverts/fermés par les extensions. */
    fun onSessionCreated(session: GeckoSession) {
        attachSniffer(session)
        installed.forEach { ext ->
            session.webExtensionController.setTabDelegate(ext, sessionTabDelegate)
            session.webExtensionController.setActionDelegate(ext, actionDelegate)
        }
    }

    private fun attachSniffer(session: GeckoSession) {
        val ext = sniffer ?: return
        session.webExtensionController.setMessageDelegate(ext, contentDelegate, NATIVE_APP)
    }

    private fun attach(ext: WebExtension) {
        ext.setActionDelegate(actionDelegate)
        ext.setTabDelegate(tabDelegate)
        app.tabs.tabs.forEach { t ->
            t.session?.webExtensionController?.let {
                it.setTabDelegate(ext, sessionTabDelegate)
                it.setActionDelegate(ext, actionDelegate)
            }
        }
        if (!icons.containsKey(ext.id)) {
            ext.metaData.icon?.getBitmap(96)?.accept({ bmp -> if (bmp != null) icons[ext.id] = bmp }, { })
        }
    }

    fun actionFor(ext: WebExtension, tab: Tab?): WebExtension.Action? {
        val def = actions[ext.id]
        val own = tab?.extActions?.get(ext.id)
        return when {
            own != null && def != null -> own.withDefault(def)
            else -> own ?: def
        }
    }

    // ---- Installation / gestion ----

    fun install(url: String) {
        app.prompts.toast("Installation de l'extension…")
        controller.install(url).accept({ ext ->
            if (ext != null) app.prompts.toast("« ${ext.metaData.name ?: ext.id} » est installée")
            refresh()
        }, { e -> app.prompts.toast(installError(e)) })
    }

    /** Extensions réinstallées depuis une sauvegarde : autorisations déjà accordées par le passé. */
    private val silentIds = HashSet<String>()

    fun installSilently(url: String, id: String) {
        silentIds += id
        controller.install(url).accept({ refresh() }, { e -> Log.w(TAG, "réinstallation $id", e) })
    }

    fun installFromFile(uri: Uri) {
        val ctx = app
        val dir = File(ctx.cacheDir, "xpi").apply { mkdirs() }
        val f = File(dir, "import-${System.currentTimeMillis()}.xpi")
        try {
            ctx.contentResolver.openInputStream(uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
        } catch (e: Exception) {
            app.prompts.toast("Fichier illisible"); return
        }
        controller.install(Uri.fromFile(f).toString(), WebExtensionController.INSTALLATION_METHOD_FROM_FILE).accept({ ext ->
            f.delete()
            if (ext != null) app.prompts.toast("« ${ext.metaData.name ?: ext.id} » est installée")
            refresh()
        }, { e -> f.delete(); app.prompts.toast(installError(e)) })
    }

    fun setEnabled(ext: WebExtension, enabled: Boolean) {
        val r = if (enabled) controller.enable(ext, WebExtensionController.EnableSource.USER)
        else controller.disable(ext, WebExtensionController.EnableSource.USER)
        r.accept({ refresh() }, { app.prompts.toast("Action impossible") })
    }

    fun setPrivate(ext: WebExtension, allowed: Boolean) {
        controller.setAllowedInPrivateBrowsing(ext, allowed).accept({ refresh() }, { app.prompts.toast("Action impossible") })
    }

    fun uninstall(ext: WebExtension) {
        controller.uninstall(ext).accept({
            actions.remove(ext.id); icons.remove(ext.id)
            refresh()
            app.prompts.toast("Extension supprimée")
        }, { app.prompts.toast("Suppression impossible") })
    }

    fun update(ext: WebExtension) {
        controller.update(ext).accept({ updated ->
            app.prompts.toast(if (updated == null) "Déjà à jour" else "Mise à jour installée")
            refresh()
        }, { app.prompts.toast("Pas de mise à jour disponible") })
    }

    fun openOptions(ext: WebExtension) {
        val url = ext.metaData.optionsPageUrl
        if (url.isNullOrBlank()) { app.prompts.toast("Pas de page de réglages"); return }
        app.tabs.newTab(url)
    }

    /** Clic sur le bouton d'une extension dans le menu. */
    fun click(ext: WebExtension, tab: Tab?) {
        val a = actionFor(ext, tab)
        if (a == null) { openOptions(ext); return }
        a.click()
    }

    fun closePopup() {
        popup?.session?.close()
        popup = null
    }

    private fun openPopup(ext: WebExtension): GeckoResult<GeckoSession> {
        closePopup()
        val s = GeckoSession(GeckoSessionSettings.Builder().build())
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) { closePopup() }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                closePopup()
                return GeckoResult.fromValue(app.tabs.newTabForGecko(app.tabs.current, private = false).session)
            }
        }
        s.promptDelegate = GeckoPrompts(app, null)
        s.open(app.runtime)
        popup = ExtPopup(ext, s)
        return GeckoResult.fromValue(s)
    }

    // ---- Cookies du navigateur pour yt-dlp (via l'extension intégrée) ----

    suspend fun cookies(urls: List<String>, private: Boolean, storeId: String? = null): JSONArray? = withContext(Dispatchers.Main) {
        val port = bgPort ?: return@withContext null
        val id = ++seq
        val d = CompletableDeferred<JSONArray>()
        pending[id] = d
        port.postMessage(
            JSONObject().put("type", "cookies").put("id", id).put("urls", JSONArray(urls)).put("private", private)
                .put("storeId", storeId ?: JSONObject.NULL)
        )
        val res = withTimeoutOrNull(3000) { d.await() }
        pending.remove(id)
        res
    }

    // ---- Délégués ----

    private val backgroundDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            bgPort = port
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    val o = message as? JSONObject ?: return
                    if (o.optString("type") == "cookies") {
                        pending[o.optInt("id")]?.complete(o.optJSONArray("cookies") ?: JSONArray())
                    }
                }

                override fun onDisconnect(port: WebExtension.Port) {
                    if (bgPort === port) bgPort = null
                }
            })
        }
    }

    private val contentDelegate = object : WebExtension.MessageDelegate {
        override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            val o = message as? JSONObject ?: return null
            val session = sender.session ?: return null
            val tab = app.tabs.tabFor(session) ?: return null
            onContentMessage(tab, o)
            return null
        }

        /** Canal permanent ouvert par le script de la page (commandes envoyées par l'appli). */
        override fun onConnect(port: WebExtension.Port) {
            val tab = port.sender.session?.let { app.tabs.tabFor(it) } ?: return
            tab.contentPort = port
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    (message as? JSONObject)?.let { onContentMessage(tab, it) }
                }

                override fun onDisconnect(port: WebExtension.Port) {
                    if (tab.contentPort === port) tab.contentPort = null
                }
            })
            if (MediaHub.inPip && tab === app.tabs.current && !tab.fullscreen) {
                port.postMessage(JSONObject().put("type", "pip").put("on", true))
            }
        }
    }

    private fun onContentMessage(tab: Tab, o: JSONObject) {
        when (o.optString("type")) {
            "media" -> addMedia(tab, o)
            "navigated" -> if (pageKey(o.optString("url")) != pageKey(tab.url)) tab.media.clear()
            "context" -> tab.cookieStore = o.optString("storeId").ifBlank { null }
            "video" -> {
                tab.videoPlaying = o.optBoolean("playing")
                o.optInt("w").takeIf { it > 0 }?.let { tab.videoW = it }
                o.optInt("h").takeIf { it > 0 }?.let { tab.videoH = it }
                MediaHub.onChanged?.invoke()
            }
            "probe" -> if (com.nothing.browse.BuildConfig.DEBUG) {
                android.util.Log.i("NBTest", "page : vidéo à ${o.optDouble("t")} s, pause=${o.optBoolean("paused")}, cachée=${o.optBoolean("hidden")}")
            }
        }
    }

    /** Envoie une commande au script de la page de l'onglet. */
    fun sendToTab(tab: Tab, message: JSONObject) {
        runCatching { tab.contentPort?.postMessage(message) }
    }

    private fun addMedia(tab: Tab, o: JSONObject) {
        val url = o.optString("url")
        if (!isWebUrl(url)) return
        if (tab.media.any { it.url == url }) return
        if (tab.media.size >= 40) return
        tab.media += DetectedMedia(
            url = url,
            kind = o.optString("kind", "file"),
            mime = o.optString("mime"),
            size = o.optLong("size", 0L),
            frameUrl = o.optString("frameUrl").ifBlank { tab.url },
            time = System.currentTimeMillis(),
        )
    }

    private val actionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            if (session == null) actions[extension.id] = action
            else app.tabs.tabFor(session)?.extActions?.put(extension.id, action)
        }

        override fun onPageAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            onBrowserAction(extension, session, action)
        }

        override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? {
            if (popup?.extension?.id == extension.id) { closePopup(); return null }
            return openPopup(extension)
        }

        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? =
            openPopup(extension)
    }

    private val tabDelegate = object : WebExtension.TabDelegate {
        override fun onNewTab(source: WebExtension, createDetails: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
            closePopup()
            val t = app.tabs.newTabForGecko(app.tabs.current, private = false, select = createDetails.active != false)
            return GeckoResult.fromValue(t.session)
        }

        override fun onOpenOptionsPage(source: WebExtension) { openOptions(source) }
    }

    private val sessionTabDelegate = object : WebExtension.SessionTabDelegate {
        override fun onCloseTab(source: WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> {
            val t = app.tabs.tabFor(session) ?: return GeckoResult.deny()
            app.tabs.close(t)
            return GeckoResult.allow()
        }

        override fun onUpdateTab(extension: WebExtension, session: GeckoSession, details: WebExtension.UpdateTabDetails): GeckoResult<AllowOrDeny> {
            if (details.active == true) app.tabs.tabFor(session)?.let { app.tabs.select(it) }
            return GeckoResult.allow()
        }
    }

    private val installPrompt = object : WebExtensionController.PromptDelegate {
        override fun onInstallPromptRequest(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
            dataCollectionPermissions: Array<String>,
        ): GeckoResult<WebExtension.PermissionPromptResponse>? {
            if (silentIds.remove(extension.id)) {
                return GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, false, false))
            }
            if (com.nothing.browse.BuildConfig.DEBUG && com.nothing.browse.TestHooks.autoAcceptInstall) {
                return GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, true, false))
            }
            val r = GeckoResult<WebExtension.PermissionPromptResponse>()
            val p = UiPrompt.ExtensionInstall(
                name = extension.metaData.name ?: extension.id,
                version = extension.metaData.version,
                permissions = permissions.map { describePermission(it) }.distinct(),
                origins = origins.toList(),
                update = false,
            ) { allow, priv ->
                r.complete(WebExtension.PermissionPromptResponse(allow, priv, false))
            }
            p.onCancelled = { r.complete(WebExtension.PermissionPromptResponse(false, false, false)) }
            app.prompts.show(p)
            return r
        }

        override fun onUpdatePrompt(
            extension: WebExtension,
            newPermissions: Array<String>,
            newOrigins: Array<String>,
            newDataCollectionPermissions: Array<String>,
        ): GeckoResult<AllowOrDeny>? = askAllow(
            "Mettre à jour « ${extension.metaData.name ?: extension.id} » ?",
            "La nouvelle version demande : " + (newPermissions.map { describePermission(it) } + newOrigins).joinToString(", "),
        )

        override fun onOptionalPrompt(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
            dataCollectionPermissions: Array<String>,
        ): GeckoResult<AllowOrDeny>? = askAllow(
            extension.metaData.name ?: extension.id,
            "demande une autorisation supplémentaire : " + (permissions.map { describePermission(it) } + origins).joinToString(", "),
        )
    }

    private fun askAllow(title: String, text: String): GeckoResult<AllowOrDeny> {
        val r = GeckoResult<AllowOrDeny>()
        val p = UiPrompt.Confirm(title, text, "Autoriser", "Refuser") { ok ->
            r.complete(if (ok == true) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        }
        p.onCancelled = { r.complete(AllowOrDeny.DENY) }
        app.prompts.show(p)
        return r
    }

    private val addonDelegate = object : WebExtensionController.AddonManagerDelegate {
        override fun onInstalled(extension: WebExtension) { refresh() }
        override fun onUninstalled(extension: WebExtension) { refresh() }
        override fun onEnabled(extension: WebExtension) { refresh() }
        override fun onDisabled(extension: WebExtension) { refresh() }
        override fun onInstallationFailed(extension: WebExtension?, installException: WebExtension.InstallException) {
            app.prompts.toast(installError(installException))
        }
    }

    private fun installError(e: Throwable?): String {
        val code = (e as? WebExtension.InstallException)?.code
        return when (code) {
            WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED -> "Installation annulée"
            WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE -> "Échec du téléchargement de l'extension"
            WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED -> "Extension non signée par Mozilla : refusée"
            WebExtension.InstallException.ErrorCodes.ERROR_CORRUPT_FILE -> "Fichier d'extension corrompu"
            WebExtension.InstallException.ErrorCodes.ERROR_INCOMPATIBLE -> "Extension incompatible avec cette version"
            WebExtension.InstallException.ErrorCodes.ERROR_BLOCKLISTED,
            WebExtension.InstallException.ErrorCodes.ERROR_SOFT_BLOCKED -> "Extension bloquée par Mozilla"
            else -> "Installation impossible" + (code?.let { " ($it)" } ?: "")
        }
    }

    companion object {
        private const val TAG = "Extensions"
        const val NATIVE_APP = "browser"
        const val SNIFFER_ID = "sniffer@nothingbrowse.app"
        const val SNIFFER_URL = "resource://android/assets/sniffer/"

        fun describePermission(p: String): String = when (p) {
            "<all_urls>", "*://*/*", "http://*/*", "https://*/*" -> "Lire et modifier vos données sur tous les sites"
            "tabs" -> "Accéder aux onglets"
            "webRequest", "webRequestBlocking", "webRequestFilterResponse", "declarativeNetRequest",
            "declarativeNetRequestWithHostAccess" -> "Filtrer le contenu des pages"
            "cookies" -> "Lire et modifier les cookies"
            "storage", "unlimitedStorage" -> "Stocker des données"
            "downloads", "downloads.open" -> "Gérer les téléchargements"
            "history" -> "Accéder à l'historique"
            "bookmarks" -> "Accéder aux favoris"
            "notifications" -> "Afficher des notifications"
            "privacy" -> "Modifier les réglages de confidentialité"
            "clipboardWrite", "clipboardRead" -> "Utiliser le presse-papiers"
            "scripting", "activeTab" -> "Agir sur la page affichée"
            "webNavigation" -> "Suivre la navigation"
            "proxy" -> "Contrôler le proxy"
            "browsingData" -> "Effacer les données de navigation"
            "geolocation" -> "Accéder à votre position"
            else -> p
        }
    }
}
