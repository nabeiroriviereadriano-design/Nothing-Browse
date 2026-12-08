package com.nothing.browse.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import com.nothing.browse.NothingBrowseApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.io.File

/**
 * Onglets ouverts. Chaque onglet a sa GeckoSession, créée à la demande (les onglets
 * restaurés au démarrage ne chargent leur page que lorsqu'on les ouvre).
 */
class TabManager(private val app: NothingBrowseApp) {
    val tabs = mutableStateListOf<Tab>()
    var currentId by mutableLongStateOf(-1L)
        private set
    val current: Tab? get() = tabs.firstOrNull { it.id == currentId }

    private var nextId = 1L
    private val file = File(app.filesDir, "tabs.json")
    private var saveJob: Job? = null

    fun tabFor(session: GeckoSession): Tab? = tabs.firstOrNull { it.session === session }
    fun byId(id: Long): Tab? = tabs.firstOrNull { it.id == id }

    fun newTab(url: String? = null, private: Boolean = false, select: Boolean = true, parent: Tab? = null): Tab {
        val tab = Tab(nextId++, private, url ?: HOME_URL)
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
        val tab = Tab(nextId++, private, "about:blank")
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
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(tab.private)
            .useTrackingProtection(s.trackingProtection > 0)
            .allowJavascript(s.javascript)
            .userAgentMode(if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .suspendMediaWhenInactive(false)
            .build()
        val session = GeckoSession(settings)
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
        val prev = current
        if (prev != null && prev !== tab) {
            prev.session?.takeIf { it.isOpen }?.let {
                it.setActive(false)
                runCatching { app.runtime.webExtensionController.setTabActive(it, false) }
            }
        }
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

    fun close(tab: Tab) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        val wasCurrent = tab.id == currentId
        tabs.removeAt(idx)
        tab.session?.let { detachAndClose(it) }
        tab.session = null
        if (wasCurrent) {
            val parent = tab.parentId?.let { byId(it) }
            val next = parent
                ?: tabs.filter { it.private == tab.private }.getOrNull((idx - 1).coerceAtLeast(0))
                ?: tabs.lastOrNull()
            if (next != null) select(next) else newTab()
        }
        persistLater()
    }

    fun closeAll(private: Boolean) {
        tabs.filter { it.private == private }.forEach { t ->
            tabs.remove(t); t.session?.let { detachAndClose(it) }; t.session = null
        }
        if (current == null) {
            val other = tabs.lastOrNull()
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
        detachAndClose(old)
        tab.loading = false
        if (tab.id == currentId) select(tab)
        app.prompts.toast("La page a planté, elle a été rechargée.")
    }

    // ---- Sauvegarde / restauration (onglets non privés uniquement) ----

    fun persistLater() {
        saveJob?.cancel()
        saveJob = app.scope.launch {
            delay(1500)
            persistNow()
        }
    }

    fun persistNow() {
        if (!app.prefs.settings.value.restoreTabs) { file.delete(); return }
        val arr = JSONArray()
        var currentIndex = 0
        tabs.filter { !it.private }.forEachIndexed { i, t ->
            if (t.id == currentId) currentIndex = i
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
            val tmp = File(file.parentFile, "tabs.json.tmp")
            tmp.writeText(data)
            tmp.renameTo(file)
        }
    }

    fun restore() {
        val restoreOn = app.prefs.settings.value.restoreTabs
        val json = if (restoreOn) runCatching { JSONObject(file.readText()) }.getOrNull() else null
        val arr = json?.optJSONArray("tabs")
        if (arr != null && arr.length() > 0) {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val t = Tab(nextId++, false, o.optString("url", HOME_URL))
                t.title = o.optString("title")
                t.showHome = o.optBoolean("home", t.url == HOME_URL)
                t.homeBelow = o.optBoolean("homeBelow", false)
                t.desktop = o.optBoolean("desktop", false)
                t.sessionState = if (o.isNull("state")) null else o.optString("state").ifBlank { null }
                tabs += t
            }
            val cur = json.optInt("current", 0).coerceIn(0, tabs.lastIndex)
            select(tabs[cur])
        } else newTab()
    }

    suspend fun clearSavedTabs() = withContext(Dispatchers.IO) { file.delete() }
}
