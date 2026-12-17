package com.nothing.browse.browser

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.nothing.browse.NothingBrowseApp
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ContentDelegate
import org.mozilla.geckoview.GeckoSession.HistoryDelegate
import org.mozilla.geckoview.GeckoSession.NavigationDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.ProgressDelegate
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse

/** Branche tous les délégués GeckoView d'un onglet. */
object SessionDelegates {

    private val WEB_SCHEMES = setOf(
        "http", "https", "about", "data", "blob", "file", "javascript",
        "moz-extension", "resource", "view-source", "chrome",
    )

    fun attach(app: NothingBrowseApp, tm: TabManager, tab: Tab, session: GeckoSession) {
        session.navigationDelegate = object : NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                // about:blank : page transitoire à l'ouverture d'une session, jamais affichée.
                if (url == null || url == "about:blank") return
                if (pageKey(url) != pageKey(tab.url)) { tab.media.clear(); Translations.reset(tab); tab.videoPlaying = false }
                tab.url = url
                tab.showHome = false
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tab.canGoBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tab.canGoForward = canGoForward }

            override fun onLoadRequest(session: GeckoSession, request: NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val uri = request.uri
                val scheme = uri.substringBefore(':').lowercase()
                // Extension Firefox (.xpi) : installation directe, sans compte.
                if ((scheme == "https" || scheme == "http") && isXpi(uri)) {
                    app.extensions.install(uri)
                    return GeckoResult.deny()
                }
                if (scheme in WEB_SCHEMES) return GeckoResult.allow()
                // intent:, market:, tel:, mailto:… → application externe (seulement sur action de l'utilisateur).
                if (request.hasUserGesture || request.isDirectNavigation) openExternal(app, session, uri)
                return GeckoResult.deny()
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val t = tm.newTabForGecko(parent = tab, private = tab.private)
                return GeckoResult.fromValue(t.session)
            }

            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                tab.loading = false
                return GeckoResult.fromValue(ErrorPage.dataUri(uri, error))
            }
        }

        session.progressDelegate = object : ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.loading = true
                tab.progress = 5
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false
                tab.progress = 100
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) { tab.progress = progress }

            override fun onSecurityChange(session: GeckoSession, securityInfo: ProgressDelegate.SecurityInformation) {
                tab.secure = securityInfo.isSecure
            }

            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
                if (!tab.private) {
                    tab.sessionState = sessionState.toString()
                    tm.persistLater()
                }
            }
        }

        session.contentDelegate = object : ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                tab.title = title.orEmpty()
                if (!tab.private && !title.isNullOrBlank()) app.historyFor(tab.secret).updateTitle(tab.url, title)
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                tab.fullscreen = fullScreen
                ActivityBridge.onFullscreen?.invoke(fullScreen)
            }

            override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: ContentDelegate.ContextElement) {
                if (element.linkUri == null && element.srcUri == null) return
                app.prompts.contextMenu = ContextMenuData(
                    tabId = tab.id,
                    private = tab.private,
                    secret = tab.secret,
                    pageUrl = tab.url,
                    linkUrl = element.linkUri,
                    linkText = element.linkText,
                    srcUrl = element.srcUri,
                    type = element.type,
                    title = element.title ?: element.altText,
                )
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                app.downloads.onExternalResponse(tab, response)
            }

            override fun onCloseRequest(session: GeckoSession) { tm.close(tab) }
            override fun onFocusRequest(session: GeckoSession) { tm.select(tab) }
            override fun onCrash(session: GeckoSession) { tm.recover(tab) }
            override fun onKill(session: GeckoSession) { tm.recover(tab) }
        }

        session.historyDelegate = object : HistoryDelegate {
            override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean>? {
                if (tab.private) return GeckoResult.fromValue(false)
                val top = flags and HistoryDelegate.VISIT_TOP_LEVEL != 0
                val skip = HistoryDelegate.VISIT_REDIRECT_SOURCE or HistoryDelegate.VISIT_REDIRECT_SOURCE_PERMANENT or
                    HistoryDelegate.VISIT_UNRECOVERABLE_ERROR
                if (!top || flags and skip != 0) return GeckoResult.fromValue(false)
                app.historyFor(tab.secret).add(url, tab.title.takeIf { tab.url == url })
                return GeckoResult.fromValue(true)
            }

            override fun getVisited(session: GeckoSession, urls: Array<String>): GeckoResult<BooleanArray>? {
                val seen = app.historyFor(tab.secret).items.mapTo(HashSet()) { it.url }
                return GeckoResult.fromValue(BooleanArray(urls.size) { urls[it] in seen })
            }
        }

        session.permissionDelegate = SitePermissions(app, tab)
        session.promptDelegate = GeckoPrompts(app, tab)
        MediaHub.attach(tab, session)
        Translations.attach(tab, session)
    }

    fun isXpi(uri: String): Boolean {
        val path = Uri.parse(uri).path.orEmpty().lowercase()
        return path.endsWith(".xpi")
    }

    private fun openExternal(app: NothingBrowseApp, session: GeckoSession, uri: String) {
        val ctx = ActivityBridge.activity ?: return
        try {
            val intent = if (uri.startsWith("intent:")) Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
            else Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            intent.component = null
            intent.selector = null
            try {
                ctx.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                val fallback = intent.getStringExtra("browser_fallback_url")
                if (fallback != null && (fallback.startsWith("http://") || fallback.startsWith("https://"))) session.loadUri(fallback)
                else app.prompts.toast("Aucune application pour ouvrir ce lien.")
            }
        } catch (e: Exception) {
            app.prompts.toast("Lien non pris en charge.")
        }
    }
}

/** Page d'erreur au style Nothing (fond noir, titre en points, accent rouge). */
object ErrorPage {
    fun dataUri(uri: String?, error: WebRequestError): String {
        val (title, text) = describe(error)
        val safeUri = (uri ?: "").replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
        val html = """
<!doctype html><html lang="fr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>$title</title>
<style>
:root{color-scheme:dark}
body{margin:0;min-height:100vh;background:#000;color:#f2f2f0;font-family:system-ui,sans-serif;
display:flex;flex-direction:column;justify-content:center;padding:32px;box-sizing:border-box;
background-image:radial-gradient(#1c1c1c 1px,transparent 1px);background-size:14px 14px}
.code{font-family:monospace;letter-spacing:3px;color:#d71921;font-size:13px}
h1{font-weight:400;font-size:28px;margin:14px 0 10px}
p{color:#9a9a98;line-height:1.5;margin:0 0 28px}
.u{font-family:monospace;font-size:12px;color:#5c5c5a;word-break:break-all;margin-bottom:28px}
a{display:inline-block;border:1px solid #f2f2f0;border-radius:999px;padding:12px 26px;color:#f2f2f0;text-decoration:none}
</style></head><body>
<div class="code">● ERREUR ${error.code}</div>
<h1>$title</h1><p>$text</p><div class="u">$safeUri</div>
<div><a href="$safeUri">Réessayer</a></div>
</body></html>""".trimIndent()
        return "data:text/html;charset=utf-8;base64," + Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP)
    }

    private fun describe(e: WebRequestError): Pair<String, String> = when (e.code) {
        WebRequestError.ERROR_UNKNOWN_HOST -> "Site introuvable" to "L'adresse n'existe pas ou la connexion Internet est coupée."
        WebRequestError.ERROR_OFFLINE, WebRequestError.ERROR_NET_INTERRUPT, WebRequestError.ERROR_NET_RESET ->
            "Pas de connexion" to "Vérifiez le Wi-Fi ou les données mobiles, puis réessayez."
        WebRequestError.ERROR_NET_TIMEOUT -> "Le site ne répond pas" to "Le serveur met trop de temps à répondre."
        WebRequestError.ERROR_CONNECTION_REFUSED -> "Connexion refusée" to "Le serveur a refusé la connexion."
        WebRequestError.ERROR_SECURITY_BAD_CERT, WebRequestError.ERROR_SECURITY_SSL, WebRequestError.ERROR_BAD_HSTS_CERT ->
            "Connexion non sécurisée" to "Le certificat de ce site n'est pas valide. Vos données pourraient être interceptées."
        WebRequestError.ERROR_REDIRECT_LOOP -> "Redirections en boucle" to "Le site redirige sans fin. Effacer ses cookies peut aider."
        WebRequestError.ERROR_SAFEBROWSING_MALWARE_URI, WebRequestError.ERROR_SAFEBROWSING_PHISHING_URI,
        WebRequestError.ERROR_SAFEBROWSING_UNWANTED_URI, WebRequestError.ERROR_SAFEBROWSING_HARMFUL_URI ->
            "Site dangereux bloqué" to "Ce site est signalé comme trompeur ou malveillant."
        WebRequestError.ERROR_MALFORMED_URI -> "Adresse invalide" to "Vérifiez l'adresse saisie."
        WebRequestError.ERROR_CONTENT_CRASHED -> "La page a planté" to "Rechargez la page."
        else -> "Page indisponible" to "Impossible de charger cette page."
    }
}
