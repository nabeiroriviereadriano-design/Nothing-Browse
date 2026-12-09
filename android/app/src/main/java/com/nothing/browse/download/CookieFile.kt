package com.nothing.browse.download

import com.nothing.browse.NothingBrowseApp
import org.json.JSONArray
import java.io.File

/**
 * Écrit les cookies du navigateur au format Netscape (cookies.txt) pour yt-dlp :
 * sites qui demandent d'être connecté, vérification d'âge, liens à jeton.
 * Fichier temporaire, supprimé après usage.
 */
object CookieFile {
    suspend fun create(app: NothingBrowseApp, urls: List<String>, private: Boolean, storeId: String? = null): File? {
        if (!app.prefs.settings.value.useBrowserCookies) return null
        val list = app.extensions.cookies(urls.distinct().filter { it.startsWith("http") }, private, storeId) ?: return null
        if (list.length() == 0) return null
        val dir = File(app.cacheDir, "cookies").apply { mkdirs() }
        val f = File(dir, "c-${System.nanoTime()}.txt")
        f.writeText(toNetscape(list))
        return f
    }

    fun toNetscape(list: JSONArray): String {
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        for (i in 0 until list.length()) {
            val c = list.optJSONObject(i) ?: continue
            val name = c.optString("name")
            if (name.isEmpty() || name.contains('\t') || name.contains('\n')) continue
            val hostOnly = c.optBoolean("hostOnly")
            var domain = c.optString("domain")
            if (!hostOnly && !domain.startsWith(".")) domain = ".$domain"
            if (hostOnly) domain = domain.removePrefix(".")
            val exp = c.optDouble("expirationDate", 0.0).toLong().let { if (it <= 0) 0 else it }
            sb.append(domain).append('\t')
                .append(if (hostOnly) "FALSE" else "TRUE").append('\t')
                .append(c.optString("path", "/")).append('\t')
                .append(if (c.optBoolean("secure")) "TRUE" else "FALSE").append('\t')
                .append(exp).append('\t')
                .append(name).append('\t')
                .append(c.optString("value").replace("\n", "")).append('\n')
        }
        return sb.toString()
    }

    fun cleanupAll(app: NothingBrowseApp) {
        File(app.cacheDir, "cookies").deleteRecursively()
    }
}
