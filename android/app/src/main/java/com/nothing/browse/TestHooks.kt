package com.nothing.browse

import android.content.Intent
import android.util.Log
import com.nothing.browse.download.Ytdlp
import com.nothing.browse.ui.Nav
import com.nothing.browse.ui.Screen
import kotlinx.coroutines.launch

/**
 * Commandes de test (version debug uniquement), utilisées par la CI sur émulateur :
 *   am start … --es nb_test_analyze URL    → fenêtre de choix de qualité
 *   am start … --es nb_test_download URL   → télécharge la plus petite qualité
 *   am start … --es nb_test_screen NOM     → ouvre un écran
 */
object TestHooks {
    private const val TAG = "NBTest"
    /** Accepte automatiquement l'installation d'extension (tests uniquement). */
    @Volatile var autoAcceptInstall = false

    fun handle(intent: Intent): Boolean {
        if (!BuildConfig.DEBUG) return false
        intent.getStringExtra("nb_test_analyze")?.let { url ->
            Log.i(TAG, "analyze $url")
            Nav.screen = Screen.BROWSER
            Nav.openDownloadForUrl(url, false)
            return true
        }
        intent.getStringExtra("nb_test_download")?.let { url ->
            Log.i(TAG, "download $url")
            Nav.closeDownload()
            app.scope.launch {
                try {
                    val info = app.ytdlp.analyze(url, null, null)
                    val opt = info.options.filter { it.height != null && it.key != "best" }.minByOrNull { it.height!! }
                        ?: info.options.first()
                    Log.i(TAG, "options=${info.options.map { it.label }} -> ${opt.label}")
                    app.downloads.enqueueMedia(info, opt, url, false, emptyList())
                } catch (e: Throwable) {
                    Log.e(TAG, "analyse impossible", e)
                    app.prompts.toast("Test : " + Ytdlp.readableError(e))
                }
                Nav.open(Screen.DOWNLOADS)
            }
            return true
        }
        if (intent.hasExtra("nb_test_sheet")) {
            Nav.screen = Screen.BROWSER
            app.tabs.current?.let { t ->
                Log.i(TAG, "sheet ${t.url} media=${t.media.map { it.kind + " " + it.url }}")
                Nav.openDownload(t)
            }
            return true
        }
        intent.getStringExtra("nb_test_install")?.let { url ->
            autoAcceptInstall = true
            app.extensions.install(url)
            Nav.open(Screen.EXTENSIONS)
            return true
        }
        if (intent.hasExtra("nb_test_menu")) {
            Nav.screen = Screen.BROWSER
            Nav.menuOpen = true
            return true
        }
        if (intent.hasExtra("nb_test_update")) {
            app.scope.launch { val m = app.ytdlp.update(); Log.i(TAG, "update: $m"); app.prompts.toast(m) }
            return true
        }
        intent.getStringExtra("nb_test_screen")?.let { name ->
            Nav.closeDownload()
            Nav.open(Screen.entries.firstOrNull { it.name.equals(name, true) } ?: Screen.BROWSER)
            return true
        }
        return false
    }
}
