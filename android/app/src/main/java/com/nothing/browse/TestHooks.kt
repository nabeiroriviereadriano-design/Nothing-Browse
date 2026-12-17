package com.nothing.browse

import android.content.Intent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nothing.browse.data.LockType
import com.nothing.browse.download.Ytdlp
import com.nothing.browse.ui.screens.SecretActions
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
    /** Autorise les captures d'écran de l'espace secret (tests uniquement). */
    var allowScreens by mutableStateOf(false)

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
                    app.downloads.enqueueMedia(info, opt, url, false, emptyList(), secret = app.tabs.secretMode)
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
        if (intent.hasExtra("nb_test_nosecure")) { allowScreens = true; return true }
        intent.getStringExtra("nb_test_download_file")?.let { url ->
            app.downloads.downloadLink(url, null, false, app.tabs.secretMode)
            return true
        }
        if (intent.hasExtra("nb_test_view")) {
            val list = app.library.visible(app.tabs.secretMode, null)
            val idx = intent.getStringExtra("nb_test_view")?.toIntOrNull() ?: 0
            list.getOrNull(idx)?.let { Nav.open(Screen.GALLERY); Nav.openViewer(it, list) }
            Log.i(TAG, "gallery=${list.map { it.kind.name + " " + it.title + " phone=" + it.inPhoneGallery }}")
            return true
        }
        if (intent.hasExtra("nb_test_to_phone")) {
            app.scope.launch {
                val item = app.library.visible(app.tabs.secretMode, null).firstOrNull { it.kind == com.nothing.browse.download.MediaKind.VIDEO }
                val m = if (item != null) app.library.toPhoneGallery(item) else "aucune vidéo"
                Log.i(TAG, "to_phone: $m"); app.prompts.toast(m)
            }
            return true
        }
        if (intent.hasExtra("nb_test_close_viewer")) { Nav.viewer = null; return true }
        intent.getStringExtra("nb_test_secret_setup")?.let { pin ->
            app.vault.setup(LockType.PIN, pin, false)
            SecretActions.onUnlocked()
            return true
        }
        intent.getStringExtra("nb_test_secret_url")?.let { url ->
            if (app.tabs.secretMode && app.vault.unlocked) app.tabs.newTab(url, secret = true)
            return true
        }
        if (intent.hasExtra("nb_test_secret_lock")) { SecretActions.lockNow(); return true }
        if (intent.hasExtra("nb_test_secret_leave")) { SecretActions.leave(); return true }
        intent.getStringExtra("nb_test_secret_unlock")?.let { pin ->
            val ok = app.vault.check(pin)
            Log.i(TAG, "unlock $pin -> $ok (fails=${app.vault.failures()})")
            if (ok) SecretActions.onUnlocked()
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
