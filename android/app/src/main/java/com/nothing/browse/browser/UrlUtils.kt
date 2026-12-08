package com.nothing.browse.browser

import android.net.Uri
import android.util.Patterns
import com.nothing.browse.data.SearchEngine
import java.net.URLEncoder

fun hostOf(url: String?): String =
    runCatching { Uri.parse(url ?: "").host.orEmpty().removePrefix("www.") }.getOrDefault("")

/** Adresse sans fragment, pour comparer deux pages. */
fun pageKey(url: String?): String = runCatching {
    val u = Uri.parse(url ?: "")
    (u.scheme ?: "") + "://" + (u.host ?: "") + (u.path ?: "")
}.getOrDefault(url ?: "")

private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

/** Transforme la saisie de la barre d'adresse en URL (ou recherche). */
fun toUrl(input: String, engine: SearchEngine): String {
    val t = input.trim()
    if (t.isEmpty()) return HOME_URL
    if (SCHEME.containsMatchIn(t) && !t.contains(' ')) {
        val scheme = t.substringBefore(':').lowercase()
        if (scheme in setOf("http", "https", "about", "file", "data", "view-source", "moz-extension", "resource", "blob")) return t
        // « localhost:8080 » ou « exemple.fr:8443/page »
        if (t.substringAfter(':').firstOrNull()?.isDigit() == true) return "http://$t"
        return t
    }
    if (!t.contains(' ')) {
        val local = t.startsWith("localhost") || Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?$").matches(t)
        if (local) return "http://$t"
        if (t.contains('.') && Patterns.WEB_URL.matcher(t).matches()) return "https://$t"
    }
    return engine.template.replace("%s", URLEncoder.encode(t, "UTF-8"))
}

/** Texte affiché dans la barre d'adresse : domaine seul, ou les termes de recherche. */
fun displayUrl(url: String, engine: SearchEngine): String {
    if (url == HOME_URL) return ""
    val u = runCatching { Uri.parse(url) }.getOrNull() ?: return url
    if (!u.isHierarchical) return if (url.startsWith("data:")) "Page d'erreur" else url.take(60)
    val q = runCatching { u.getQueryParameter("q") }.getOrNull()
    val searchHost = hostOf(engine.template.replace("%s", ""))
    if (q != null && hostOf(url) == searchHost) return q
    return hostOf(url).ifBlank { url }
}

fun isWebUrl(url: String?): Boolean = url != null && (url.startsWith("http://") || url.startsWith("https://"))

/** Nom court du site (« youtube » pour m.youtube.com), pour les pastilles. */
fun siteName(url: String?): String {
    val parts = hostOf(url).split('.').filter { it.isNotBlank() }
    val core = parts.dropWhile { it in setOf("m", "mobile", "www", "fr", "en", "de", "es", "it", "amp") && parts.size > 2 }
    return when {
        core.size >= 2 -> core[core.size - 2]
        core.isNotEmpty() -> core[0]
        else -> ""
    }
}
