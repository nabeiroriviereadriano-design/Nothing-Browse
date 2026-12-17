package com.nothing.browse.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.NothingBrowseApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.io.File

/** Conteneur GeckoView de l'espace secret : cookies, stockage et cache séparés. */
const val SECRET_CONTEXT = "nb-secret"

/**
 * Onglets ouverts, répartis en deux espaces : normal et secret (verrouillé).
 * Chaque onglet a sa GeckoSession, créée à la demande (les onglets restaurés
 * au démarrage ne chargent leur page que lorsqu'on les ouvre).
 */
class TabManager(private val app: NothingBrowseApp) {
    val tabs = mutableStateListOf<Tab>()
    var currentId by mutableLongStateOf(-1L)
        private set
    val current: Tab? get() = tabs.firstOrNull { it.id == currentId }

    /** Espace secret affiché (onglets, historique, favoris et téléchargements séparés). */
    var secretMode by mutableStateOf(false)
        private set

    private var nextId = 1L
    private val file = File(app.filesDir, "tabs.json")
    private val secretFile = File(app.filesDir, "secret-tabs.json")
    private var saveJob: Job? = null
    private var lastNormalId = -1L
    private var lastSecretId = -1L
    private var secretLoaded = false

    fun tabFor(session: GeckoSession): Tab? = tabs.firstOrNull { it.session === session }
    fun byId(id: Long): Tab? = tabs.firstOrNull { it.id == id }

    /** Onglets de l'espace affiché. */
    fun visible(private: Boolean): List<Tab> = tabs.filter { it.secret == secretMode && it.private == private }

    fun newTab(url: String? = null, private: Boolean = false, select: Boolean = true, parent: Tab? = null, secret: Boolean = secretMode): Tab {
        val tab = Tab(nextId++, private && !secret, url ?: HOME_URL, secret)
        tab.parentId = parent?.id
        insert(tab, parent)
        if (url != null && url != HOME_URL) {
            tab.showHome = false
            ensureSession(tab).loadUri(url)
        }
        if (select) select(tab)
        persistLater()
        return tab
    }

    /** Onglet dont GeckoView remplit lui-même la page (window.open, extensions). */
    fun newTabForGecko(parent: Tab?, private: Boolean, select: Boolean = true): Tab {
        val secret = parent?.secret ?: secretMode
        val tab = Tab(nextId++, private && !secret, "about:blank", secret)
        tab.showHome = false
        tab.homeBelow = false
        tab.parentId = parent?.id
        insert(tab, parent)
        // GeckoView ouvre lui-même cette session (elle doit être rendue non ouverte).
        ensureSession(tab, open = false)
        if (select) select(tab)
        return tab
    }

    private fun insert(tab: Tab, parent: Tab?) {
        val pi = if (parent != null) tabs.indexOf(parent) else -1
        if (pi >= 0) {
            var i = pi + 1
            while (i < tabs.size && tabs[i].parentId == parent!!.id) i++
            tabs.add(i, tab)
        } else tabs.add(tab)
    }

    fun ensureSession(tab: Tab, open: Boolean = true): GeckoSession {
        tab.session?.let { return it }
        val s = app.prefs.settings.value
        val desktop = tab.desktop || s.desktopDefault
        tab.desktop = desktop
        val builder = GeckoSessionSettings.Builder()
            .usePrivateMode(tab.private)
            .useTrackingProtection(s.trackingProtection > 0)
            .allowJavascript(s.javascript)
            .userAgentMode(if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            // Espace secret : le son s'arrête dès qu'on quitte l'onglet ou que l'espace se verrouille.
            .suspendMediaWhenInactive(tab.secret)
        if (tab.secret) builder.contextId(SECRET_CONTEXT)
        val session = GeckoSession(builder.build())
        SessionDelegates.attach(app, this, tab, session)
        tab.session = session
        app.extensions.onSessionCreated(session)
        if (!open) return session
        session.open(app.runtime)
        val state = tab.sessionState?.let { GeckoSession.SessionState.fromString(it) }
        if (state != null) session.restoreState(state)
        else if (!tab.showHome && tab.url != "about:blank" && tab.url != HOME_URL) session.loadUri(tab.url)
        if (tab.id != currentId) session.setActive(false)
        return session
    }

    fun select(tab: Tab) {
        // Jamais d'onglet secret visible sans déverrouillage, ni de mélange des espaces.
        if (tab.secret != secretMode) return
        if (tab.secret && !app.vault.unlocked) return
        val prev = current
        if (prev != null && prev !== tab) deactivate(prev)
        currentId = tab.id
        tab.lastUsed = System.currentTimeMillis()
        if (!tab.showHome || tab.session != null) {
            val s = ensureSession(tab)
            if (s.isOpen) {
                s.setActive(true)
                runCatching { app.runtime.webExtensionController.setTabActive(s, true) }
            }
        }
        persistLater()
    }

    private fun deactivate(t: Tab) {
        t.session?.takeIf { it.isOpen }?.let {
            it.setActive(false)
            runCatching { app.runtime.webExtensionController.setTabActive(it, false) }
        }
    }

    fun close(tab: Tab) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        val wasCurrent = tab.id == currentId
        tabs.removeAt(idx)
        MediaHub.forget(tab)
        tab.session?.let { detachAndClose(it) }
        tab.session = null
        if (wasCurrent) {
            val parent = tab.parentId?.let { byId(it) }?.takeIf { it.secret == tab.secret }
            val same = tabs.filter { it.secret == tab.secret && it.private == tab.private }
            val next = parent
                ?: same.lastOrNull { tabs.indexOf(it) < idx }
                ?: same.firstOrNull()
                ?: tabs.lastOrNull { it.secret == tab.secret }
            if (next != null) select(next) else newTab(secret = tab.secret)
        }
        persistLater()
    }

    fun closeAll(private: Boolean) {
        tabs.filter { it.private == private && it.secret == secretMode }.forEach { t ->
            tabs.remove(t); MediaHub.forget(t); t.session?.let { detachAndClose(it) }; t.session = null
        }
        if (current == null) {
            val other = tabs.lastOrNull { it.secret == secretMode }
            if (other != null) select(other) else newTab()
        }
        persistLater()
    }

    /** Charge une saisie (adresse ou recherche) dans l'onglet. */
    fun load(tab: Tab, input: String) {
        val url = toUrl(input, app.prefs.engine)
        if (url == HOME_URL) { goHome(tab); return }
        tab.showHome = false
        tab.url = url
        val s = ensureSession(tab)
        s.loadUri(url)
        if (tab.id == currentId) s.setActive(true)
    }

    fun goHome(tab: Tab) {
        tab.showHome = true
        tab.homeBelow = true
        tab.media.clear()
    }

    /** Bouton/geste retour : true si l'action a été consommée. */
    fun back(tab: Tab): Boolean {
        if (tab.fullscreen) { tab.session?.exitFullScreen(); return true }
        if (tab.showHome) {
            val parent = tab.parentId?.let { byId(it) }
            if (parent != null) { close(tab); return true }
            return false
        }
        if (tab.canGoBack) { tab.session?.goBack(); return true }
        if (tab.homeBelow) { goHome(tab); return true }
        val parent = tab.parentId?.let { byId(it) }
        if (parent != null) { close(tab); select(parent); return true }
        return false
    }

    // ---- Espace secret ----

    /** Entre dans l'espace secret (le coffre doit être déverrouillé). */
    fun enterSecret() {
        if (!app.vault.unlocked) return
        if (secretMode) { current?.let { select(it) }; return }
        lastNormalId = currentId
        current?.let { deactivate(it) }
        if (!secretLoaded) { restoreFile(secretFile, secret = true); secretLoaded = true }
        secretMode = true
        val target = byId(lastSecretId)?.takeIf { it.secret }
            ?: tabs.lastOrNull { it.secret }
        if (target != null) select(target) else newTab(secret = true)
    }

    /** Revient à l'espace normal ; les onglets secrets restent en mémoire, inactifs. */
    fun exitSecret() {
        if (!secretMode) return
        lastSecretId = currentId
        current?.let { deactivate(it) }
        persistNow()
        secretMode = false
        val target = byId(lastNormalId)?.takeIf { !it.secret }
            ?: tabs.lastOrNull { !it.secret && !it.private }
            ?: tabs.lastOrNull { !it.secret }
        if (target != null) select(target) else newTab(secret = false)
    }

    /** Verrouillage : l'onglet secret affiché est mis en pause (son coupé). */
    fun onSecretLocked() {
        if (secretMode) current?.let { deactivate(it) }
    }

    fun onSecretUnlocked() {
        if (secretMode) current?.let { select(it) }
    }

    /** Ferme et oublie tous les onglets secrets. */
    fun wipeSecret() {
        if (secretMode) exitSecret()
        tabs.filter { it.secret }.forEach { t -> tabs.remove(t); MediaHub.forget(t); t.session?.let { detachAndClose(it) }; t.session = null }
        lastSecretId = -1L
        secretLoaded = true
        secretFile.delete()
    }

    /** Détache la session de la vue Gecko avant de la fermer. */
    private fun detachAndClose(s: GeckoSession) {
        com.nothing.browse.ui.screens.BrowserView.view?.let { v -> if (v.session === s) runCatching { v.releaseSession() } }
        runCatching { s.close() }
    }

    fun setDesktop(tab: Tab, desktop: Boolean) {
        tab.desktop = desktop
        tab.session?.settings?.let {
            it.userAgentMode = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            it.viewportMode = if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        }
        tab.session?.reload()
    }

    /** Le processus de contenu a planté : nouvelle session, même page. */
    fun recover(tab: Tab) {
        val old = tab.session ?: return
        tab.session = null
        MediaHub.forget(tab)
        detachAndClose(old)
        tab.loading = false
        if (tab.id == currentId) select(tab)
        app.prompts.toast("La page a planté, elle a été rechargée.")
    }

    // ---- Sauvegarde / restauration (onglets privés jamais sauvegardés) ----

    fun persistLater() {
        saveJob?.cancel()
        saveJob = app.scope.launch {
            delay(1500)
            persistNow()
        }
    }

    fun persistNow() {
        if (!app.prefs.settings.value.restoreTabs) { file.delete() } else {
            write(file, tabs.filter { !it.private && !it.secret }, if (!secretMode) currentId else lastNormalId)
        }
        // Onglets secrets : toujours conservés (l'espace secret est persistant), sauf s'il n'a pas été ouvert.
        if (secretLoaded && app.vault.configured) {
            write(secretFile, tabs.filter { it.secret }, if (secretMode) currentId else lastSecretId)
        }
    }

    private fun write(f: File, list: List<Tab>, selected: Long) {
        val arr = JSONArray()
        var currentIndex = 0
        list.forEachIndexed { i, t ->
            if (t.id == selected) currentIndex = i
            arr.put(
                JSONObject()
                    .put("url", t.url)
                    .put("title", t.title)
                    .put("home", t.showHome)
                    .put("homeBelow", t.homeBelow)
                    .put("desktop", t.desktop)
                    .put("state", t.sessionState ?: JSONObject.NULL)
            )
        }
        val data = JSONObject().put("current", currentIndex).put("tabs", arr).toString()
        app.scope.launch(Dispatchers.IO) {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(data)
            tmp.renameTo(f)
        }
    }

    /** Recharge les onglets d'un fichier ; renvoie l'onglet sélectionné. */
    private fun restoreFile(f: File, secret: Boolean): Tab? {
        val json = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return null
        val arr = json.optJSONArray("tabs") ?: return null
        val added = ArrayList<Tab>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val t = Tab(nextId++, false, o.optString("url", HOME_URL), secret)
            t.title = o.optString("title")
            t.showHome = o.optBoolean("home", t.url == HOME_URL)
            t.homeBelow = o.optBoolean("homeBelow", false)
            t.desktop = o.optBoolean("desktop", false)
            t.sessionState = if (o.isNull("state")) null else o.optString("state").ifBlank { null }
            added += t
        }
        tabs += added
        val sel = added.getOrNull(json.optInt("current", 0).coerceIn(0, (added.size - 1).coerceAtLeast(0)))
        if (secret && sel != null) lastSecretId = sel.id
        return sel
    }

    /** Onglets d'un espace pour la sauvegarde chiffrée (adresse, titre, historique de l'onglet). */
    fun exportTabs(secret: Boolean): JSONArray {
        val arr = JSONArray()
        val list = if (secret && !secretLoaded) {
            // Espace secret pas encore ouvert depuis le démarrage : son fichier fait foi.
            return runCatching { JSONObject(secretFile.readText()).optJSONArray("tabs") }.getOrNull() ?: arr
        } else tabs.filter { it.secret == secret && !it.private }
        list.forEach { t ->
            arr.put(
                JSONObject().put("url", t.url).put("title", t.title).put("home", t.showHome)
                    .put("homeBelow", t.homeBelow).put("desktop", t.desktop).put("state", t.sessionState ?: JSONObject.NULL)
            )
        }
        return arr
    }

    /** Ajoute (sans les charger) les onglets d'une sauvegarde ; renvoie leur nombre. */
    fun importTabs(arr: JSONArray, secret: Boolean): Int {
        if (secret && !secretLoaded) {
            val json = runCatching { JSONObject(secretFile.readText()) }.getOrNull() ?: JSONObject().put("current", 0)
            val existing = json.optJSONArray("tabs") ?: JSONArray()
            for (i in 0 until arr.length()) existing.put(arr.get(i))
            json.put("tabs", existing)
            secretFile.writeText(json.toString())
            return arr.length()
        }
        val known = tabs.filter { it.secret == secret }.mapTo(HashSet()) { it.url }
        var n = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val url = o.optString("url", HOME_URL)
            if (url == HOME_URL || url in known) continue
            val t = Tab(nextId++, false, url, secret)
            t.title = o.optString("title")
            t.showHome = o.optBoolean("home", false)
            t.homeBelow = o.optBoolean("homeBelow", false)
            t.desktop = o.optBoolean("desktop", false)
            t.sessionState = if (o.isNull("state")) null else o.optString("state").ifBlank { null }
            tabs += t
            known += url
            n++
        }
        persistLater()
        return n
    }

    fun restore() {
        val sel = if (app.prefs.settings.value.restoreTabs) restoreFile(file, secret = false) else null
        if (sel != null) select(sel) else newTab(secret = false)
    }
}
